package com.russo.tripti

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.russo.tripti.core.Filme
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Montador
import com.russo.tripti.core.Video
import java.io.FileDescriptor
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** Tamanho já em pé, duração e som de um arquivo de vídeo. */
class DadosDoVideo(val largura: Int, val altura: Int, val video: Video)

/**
 * Grava um slide com vídeo em MP4: abre o original, reduz cada quadro para o lugar dele e junta com as camadas paradas.
 * O som passa sem recomprimir. Usa só os codificadores do próprio Android.
 */
class Filmador(private val ctx: Context) {
    private fun abrir(uri: String) = MediaExtractor().apply { setDataSource(ctx, Uri.parse(uri), null) }

    private fun MediaExtractor.trilha(tipo: String) = (0 until trackCount).firstOrNull { getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(tipo) == true }

    private fun giro(f: MediaFormat) = Math.floorMod(f.getInteger(MediaFormat.KEY_ROTATION, 0), 360).let { if (it % 90 == 0) it else 0 }

    private fun cor(f: MediaFormat) = when (f.getInteger(MediaFormat.KEY_COLOR_TRANSFER, 0)) {
        MediaFormat.COLOR_TRANSFER_HLG -> CorDoVideo.HLG; MediaFormat.COLOR_TRANSFER_ST2084 -> CorDoVideo.PQ; else -> CorDoVideo.SDR
    }

    /** O Instagram aceita AAC de até 48 kHz e dois canais, que é o que os celulares gravam. */
    private fun somServe(f: MediaFormat) = f.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC &&
        f.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 2) <= 2 && f.getInteger(MediaFormat.KEY_SAMPLE_RATE, 48000) <= 48000

    fun ler(uri: String): DadosDoVideo {
        val e = abrir(uri)
        try {
            val f = e.getTrackFormat(e.trilha("video/") ?: throw IOException("Sem imagem"))
            leitor(f).release()
            val w = f.getInteger(MediaFormat.KEY_WIDTH); val h = f.getInteger(MediaFormat.KEY_HEIGHT)
            val ms = f.getLong(MediaFormat.KEY_DURATION) / 1000
            if (w <= 0 || h <= 0 || ms <= 0) throw IOException("Vídeo vazio")
            val som = e.trilha("audio/")?.let { somServe(e.getTrackFormat(it)) } ?: false
            return if (giro(f) % 180 == 0) DadosDoVideo(w, h, Video(ms, temSom = som)) else DadosDoVideo(h, w, Video(ms, temSom = som))
        } finally { e.release() }
    }

    fun corDe(uri: String): CorDoVideo = try { val e = abrir(uri); try { cor(e.getTrackFormat(e.trilha("video/")!!)) } finally { e.release() } } catch (_: Exception) { CorDoVideo.SDR }

    /** Decodificador para o formato. Dolby Vision de celular traz HEVC comum por dentro, que quase todo aparelho abre. */
    private fun leitor(f: MediaFormat): MediaCodec {
        val lista = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val simples = MediaFormat.createVideoFormat(f.getString(MediaFormat.KEY_MIME)!!, f.getInteger(MediaFormat.KEY_WIDTH), f.getInteger(MediaFormat.KEY_HEIGHT))
        // com o perfil junto, para não cair em um decodificador que só abre 8 bits
        var nome = if (f.containsKey(MediaFormat.KEY_PROFILE)) lista.findDecoderForFormat(MediaFormat(simples).apply { setInteger(MediaFormat.KEY_PROFILE, f.getInteger(MediaFormat.KEY_PROFILE)) }) else null
        if (nome == null) nome = lista.findDecoderForFormat(simples)
        if (nome == null && f.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION) {
            f.setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_HEVC); simples.setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_HEVC)
            f.removeKey(MediaFormat.KEY_PROFILE); f.removeKey(MediaFormat.KEY_LEVEL)
            nome = lista.findDecoderForFormat(simples)
        }
        return MediaCodec.createByCodecName(nome ?: throw IOException("Este celular não abre vídeo ${f.getString(MediaFormat.KEY_MIME)}"))
    }

    /** Para ler os pixels sem a placa de vídeo, o decodificador em software é o mais confiável. */
    private fun leitorNaMemoria(f: MediaFormat): MediaCodec {
        val tipo = f.getString(MediaFormat.KEY_MIME)!!
        val nome = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { !it.isEncoder && it.isSoftwareOnly && tipo in it.supportedTypes }?.name
        return if (nome != null) MediaCodec.createByCodecName(nome) else leitor(MediaFormat(f))
    }

    private fun gravador(altura: Int, fps: Double): MediaCodec {
        val base = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, LARGURA, altura).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, Filme.taxa(altura, fps))
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
            setFloat(MediaFormat.KEY_FRAME_RATE, fps.toFloat())
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            setInteger(MediaFormat.KEY_PRIORITY, 1)
        }
        // o perfil High comprime melhor; se o aparelho recusar o pedido, ele escolhe
        for (alto in listOf(true, false)) {
            val f = MediaFormat(base)
            if (alto) { f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh); f.setInteger(MediaFormat.KEY_LEVEL, MediaCodecInfo.CodecProfileLevel.AVCLevel42) }
            val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            try { c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); return c } catch (e: Exception) { c.release(); if (!alto) throw IOException("O celular não conseguiu gravar vídeo neste tamanho", e) }
        }
        error("inalcançável")
    }

    /** [progresso] vai de 0 a 1. Se [cancelado] ficar verdadeiro, para na hora com [CancellationException]. */
    fun gravar(l: Montador.Lugar, baixo: Bitmap, cima: Bitmap, altura: Int, destino: FileDescriptor, progresso: (Float) -> Unit, cancelado: () -> Boolean) {
        val limpar = ArrayList<() -> Unit>()
        try {
            val v = l.video
            val inicioUs = v.inicio * 1000; val fimUs = v.fim * 1000
            val imagem = abrir(l.uri); limpar += imagem::release
            val trilha = imagem.trilha("video/") ?: throw IOException("Sem imagem")
            imagem.selectTrack(trilha)
            val f = imagem.getTrackFormat(trilha)
            val giro = giro(f); var cor = cor(f)
            val fps = runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }.recoverCatching { f.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }.getOrDefault(30.0).coerceIn(24.0, 60.0)

            val grava = gravador(altura, fps); limpar += { runCatching { grava.stop() }; grava.release() }
            val entrada = grava.createInputSurface(); limpar += entrada::release
            grava.start()
            val vidro = Vidro(entrada); limpar += vidro::close
            vidro.camadas(baixo, cima)
            val certo = runCatching { Acerto.medir(imagem, f, leitorNaMemoria(f), inicioUs) }.onFailure { Log.w("Tripti", "cor não medida", it) }.getOrNull()

            val avisos = HandlerThread("quadros").apply { start() }; limpar += { avisos.quit() }
            val chegou = Semaphore(0)
            val quadro = SurfaceTexture(vidro.textura); limpar += quadro::release
            quadro.setOnFrameAvailableListener({ chegou.release() }, Handler(avisos.looper))
            val saida = Surface(quadro); limpar += saida::release

            val le = leitor(f); limpar += { runCatching { le.stop() }; le.release() }
            f.setInteger(MediaFormat.KEY_ROTATION, 0) // o giro é feito aqui, junto com a redução
            f.setInteger("allow-frame-drop", 0)
            if (cor != CorDoVideo.SDR && Build.VERSION.SDK_INT >= 31) f.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            le.configure(f, saida, null, 0)
            // se o decodificador aceitar o pedido, ele mesmo entrega SDR, e com mais qualidade que a conversão daqui
            if (cor != CorDoVideo.SDR && Build.VERSION.SDK_INT >= 31 && le.inputFormat.getInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, -1) == MediaFormat.COLOR_TRANSFER_SDR_VIDEO) cor = CorDoVideo.SDR
            le.start()
            imagem.seekTo(inicioUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val ritmo = Filme.Ritmo(inicioUs, fimUs)
            val mux = Juntador(destino, if (v.comSom) l.uri else null, inicioUs, fimUs, ritmo); limpar += mux::fechar
            val info = MediaCodec.BufferInfo()
            var conferiuCor = certo == null || cor == CorDoVideo.SDR && cor(f) != CorDoVideo.SDR // convertido pelo decodificador: não há com o que comparar
            var temInstante: Boolean? = null
            var leuTudo = false; var quadros = 0; var parado = 0
            while (true) {
                if (cancelado()) throw CancellationException()
                while (!leuTudo) {
                    val i = le.dequeueInputBuffer(0); if (i < 0) break
                    val n = imagem.readSampleData(le.getInputBuffer(i)!!, 0)
                    if (n < 0) { le.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); leuTudo = true }
                    else { le.queueInputBuffer(i, 0, n, imagem.sampleTime, 0); imagem.advance() }
                }
                val i = le.dequeueOutputBuffer(info, 10_000)
                if (i < 0) { if (++parado > 1500) throw IOException("O vídeo parou de responder"); mux.escoar(grava, false); continue }
                parado = 0
                val fim = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                val vale = !(fim && info.size == 0)
                val t = if (vale) ritmo.aceitar(info.presentationTimeUs) else -1
                val medir = vale && !conferiuCor
                le.releaseOutputBuffer(i, t >= 0 || medir)
                if (t >= 0 || medir) {
                    // o aviso de quadro novo pode vir repetido; o que vale é o instante gravado nele
                    val esperado = info.presentationTimeUs * 1000
                    do {
                        if (!chegou.tryAcquire(5, TimeUnit.SECONDS)) throw IOException("Um quadro do vídeo não chegou")
                        quadro.updateTexImage()
                        if (temInstante == null) temInstante = quadro.timestamp == esperado
                    } while (temInstante == true && quadro.timestamp != esperado)
                }
                if (medir) { conferiuCor = true; vidro.acerto = Acerto.escolher(certo!!, vidro.amostra(quadro, Acerto.PONTOS)) }
                if (t >= 0) {
                    vidro.slide(l, quadro, giro, cor, altura)
                    vidro.entregar(t * 1000)
                    quadros++; progresso((t.toFloat() / (fimUs - inicioUs)).coerceIn(0f, 1f))
                    mux.escoar(grava, false)
                }
                if (fim || vale && ritmo.acabou(info.presentationTimeUs)) break
            }
            if (quadros == 0) throw IOException("Nenhum quadro no trecho escolhido")
            grava.signalEndOfInputStream()
            mux.escoar(grava, true)
            mux.terminar()
        } finally {
            limpar.asReversed().forEach { runCatching(it) }
        }
    }

    /** Escreve o MP4 com a imagem recém-gravada e o som original do mesmo trecho, intercalados. */
    private inner class Juntador(destino: FileDescriptor, som: String?, inicioUs: Long, private val fimUs: Long, private val ritmo: Filme.Ritmo) {
        private val mux = MediaMuxer(destino, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private val audio = som?.let(::abrir)
        private val formatoDoSom = audio?.trilha("audio/")?.let { t -> audio.getTrackFormat(t).takeIf(::somServe)?.also { audio.selectTrack(t); audio.seekTo(inicioUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC) } }
        private var video = -1; private var trilhaDoSom = -1
        private var comecou = false
        private val balde = ByteBuffer.allocateDirect(maxOf(65536, formatoDoSom?.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 0) ?: 0))
        private val info = MediaCodec.BufferInfo(); private val infoSom = MediaCodec.BufferInfo()

        fun escoar(c: MediaCodec, ateOFim: Boolean) {
            var espera = 0
            while (true) {
                val i = c.dequeueOutputBuffer(info, if (ateOFim) 10_000 else 0)
                if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!ateOFim) return; if (++espera > 1500) throw IOException("O gravador parou de responder"); continue }
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    video = mux.addTrack(c.outputFormat); formatoDoSom?.let { trilhaDoSom = mux.addTrack(it) }
                    mux.start(); comecou = true; continue
                }
                if (i < 0) continue
                espera = 0
                val fim = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0) { mux.writeSampleData(video, c.getOutputBuffer(i)!!, info); som(info.presentationTimeUs) }
                c.releaseOutputBuffer(i, false)
                if (fim) return
            }
        }

        /** Passa o som até o instante [ate], contado do começo do trecho. */
        private fun som(ate: Long) {
            val a = audio ?: return
            if (trilhaDoSom < 0) return
            while (a.sampleTime in 0 until fimUs && a.sampleTime - ritmo.base <= ate) {
                val t = a.sampleTime - ritmo.base
                if (t >= 0) {
                    val n = a.readSampleData(balde, 0); if (n < 0) return
                    infoSom.set(0, n, t, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    mux.writeSampleData(trilhaDoSom, balde, infoSom)
                }
                if (!a.advance()) return
            }
        }

        fun terminar() {
            som(Long.MAX_VALUE)
            // a duração do último quadro: sem isso, ele herda a do penúltimo
            runCatching { info.set(0, 0, fimUs - ritmo.base, MediaCodec.BUFFER_FLAG_END_OF_STREAM); mux.writeSampleData(video, balde, info) }
            mux.stop(); comecou = false
        }

        fun fechar() { if (comecou) runCatching { mux.stop() }; mux.release(); audio?.release() }
    }
}
