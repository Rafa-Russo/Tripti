package com.russo.tripti

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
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
import android.system.Os
import android.system.OsConstants
import android.util.Log
import android.view.Surface
import com.russo.tripti.core.Arquivo
import com.russo.tripti.core.Filme
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Montador
import com.russo.tripti.core.PcmDoMp4
import com.russo.tripti.core.TabelaDeCor
import com.russo.tripti.core.Video
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** Tamanho já em pé, duração e som de um arquivo de vídeo. [somPerdido] avisa que há som, mas em um formato que ninguém abre. */
class DadosDoVideo(val largura: Int, val altura: Int, val video: Video, val somPerdido: Boolean)

/** Menos que isto de som no trecho, em microssegundos, conta como nenhum. */
private const val SOM_MINIMO = 100_000L

/**
 * Grava um slide com vídeo em MP4: abre o original, reduz cada quadro para o lugar dele e junta com as camadas paradas.
 * O som em AAC passa sem recomprimir, e o resto é convertido. Usa só os codificadores do próprio Android.
 */
class Filmador(private val ctx: Context) {
    val prova = Prova(ctx, this)

    private fun abrir(uri: String) = MediaExtractor().apply { setDataSource(ctx, Uri.parse(uri), null) }

    private fun MediaExtractor.trilha(tipo: String) = (0 until trackCount).firstOrNull { getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(tipo) == true }

    private fun giro(f: MediaFormat) = Math.floorMod(f.getInteger(MediaFormat.KEY_ROTATION, 0), 360).let { if (it % 90 == 0) it else 0 }

    private fun cor(f: MediaFormat) = when (f.getInteger(MediaFormat.KEY_COLOR_TRANSFER, 0)) {
        MediaFormat.COLOR_TRANSFER_HLG -> CorDoVideo.HLG; MediaFormat.COLOR_TRANSFER_ST2084 -> CorDoVideo.PQ; else -> CorDoVideo.SDR
    }

    /** Procura som sem compressão no arquivo e o usa enquanto ele está aberto. Nulo se não houver. */
    private fun <T> comPcm(uri: String, usar: (PcmDoMp4) -> T): T? = ctx.contentResolver.openFileDescriptor(Uri.parse(uri), "r")?.use { d ->
        FileInputStream(d.fileDescriptor).channel.let { c ->
            PcmDoMp4.abrir(object : Arquivo {
                override val tamanho = c.size()
                override fun ler(pos: Long, destino: ByteArray, n: Int) { val b = ByteBuffer.wrap(destino, 0, n); while (b.hasRemaining()) if (c.read(b, pos + b.position()) < 0) throw IOException("fim do arquivo") }
            })?.let(usar)
        }
    }

    fun ler(uri: String): DadosDoVideo {
        val e = abrir(uri)
        try {
            val f = e.getTrackFormat(e.trilha("video/") ?: throw IOException("Sem imagem"))
            leitor(f).release()
            val w = f.getInteger(MediaFormat.KEY_WIDTH); val h = f.getInteger(MediaFormat.KEY_HEIGHT)
            val ms = f.getLong(MediaFormat.KEY_DURATION) / 1000
            if (w <= 0 || h <= 0 || ms <= 0) throw IOException("Vídeo vazio")
            val som = Sonoplasta.trilha(e) != null || comPcm(uri) { true } == true
            val perdido = !som && e.trilha("audio/") != null
            return if (giro(f) % 180 == 0) DadosDoVideo(w, h, Video(ms, temSom = som), perdido) else DadosDoVideo(h, w, Video(ms, temSom = som), perdido)
        } finally { e.release() }
    }

    fun corDe(uri: String): CorDoVideo = try { val e = abrir(uri); try { cor(e.getTrackFormat(e.trilha("video/")!!)) } finally { e.release() } } catch (_: Exception) { CorDoVideo.SDR }

    /** Decodificador para o formato. Dolby Vision de celular traz HEVC comum por dentro, que quase todo aparelho abre. */
    fun leitor(f: MediaFormat): MediaCodec {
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

    /** Tabela de cor que o arquivo declara. Sem declaração, vale o que o decodificador achou e, por fim, o costume: HD usa BT.709. */
    private fun tabela(arquivo: MediaFormat, saida: MediaFormat): TabelaDeCor {
        for (f in listOf(arquivo, saida)) when (f.getInteger(MediaFormat.KEY_COLOR_STANDARD, 0)) {
            MediaFormat.COLOR_STANDARD_BT709 -> return TabelaDeCor.BT709
            MediaFormat.COLOR_STANDARD_BT601_NTSC, MediaFormat.COLOR_STANDARD_BT601_PAL -> return TabelaDeCor.BT601
            MediaFormat.COLOR_STANDARD_BT2020 -> return TabelaDeCor.BT2020
        }
        return if (minOf(arquivo.getInteger(MediaFormat.KEY_WIDTH), arquivo.getInteger(MediaFormat.KEY_HEIGHT)) >= 720) TabelaDeCor.BT709 else TabelaDeCor.BT601
    }

    private fun faixaCheia(arquivo: MediaFormat, saida: MediaFormat) =
        (arquivo.getInteger(MediaFormat.KEY_COLOR_RANGE, 0).takeIf { it != 0 } ?: saida.getInteger(MediaFormat.KEY_COLOR_RANGE, 0)) == MediaFormat.COLOR_RANGE_FULL

    /** Vídeo HDR de verdade tem 10 bits, e aí quem converte melhor é o decodificador. */
    private fun dezBits(f: MediaFormat) = cor(f) != CorDoVideo.SDR && f.getString(MediaFormat.KEY_MIME) != MediaFormat.MIMETYPE_VIDEO_AVC

    /** O vídeo pode ser corrigido na prévia: a [Prova] mediu este caso, que é o de quase todo vídeo. */
    fun comum(uri: String): Boolean = try { val e = abrir(uri); try { val f = e.getTrackFormat(e.trilha("video/")!!); cor(f) == CorDoVideo.SDR && tabela(f, f) == TabelaDeCor.BT709 } finally { e.release() } } catch (_: Exception) { false }

    fun gravador(altura: Int, fps: Double): MediaCodec {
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
        val correcao = prova.fazer().aoGravar
        try { gravar(l, baixo, cima, altura, destino, true, correcao, progresso, cancelado) } catch (e: Vidro.SemPixels) {
            // o aparelho não entrega os pixels deste formato: recomeça com a conversão dele
            Log.w("Tripti", "sem acesso aos pixels", e)
            Os.ftruncate(destino, 0); Os.lseek(destino, 0, OsConstants.SEEK_SET)
            gravar(l, baixo, cima, altura, destino, false, correcao, progresso, cancelado)
        }
    }

    private fun gravar(l: Montador.Lugar, baixo: Bitmap, cima: Bitmap, altura: Int, destino: FileDescriptor, comPixels: Boolean, correcao: FloatArray?, progresso: (Float) -> Unit, cancelado: () -> Boolean) {
        val limpar = ArrayList<() -> Unit>()
        try {
            val v = l.video
            val inicioUs = v.inicio * 1000; val fimUs = v.fim * 1000
            val imagem = abrir(l.uri); limpar += imagem::release
            val trilha = imagem.trilha("video/") ?: throw IOException("Sem imagem")
            imagem.selectTrack(trilha)
            val f = imagem.getTrackFormat(trilha)
            val giro = giro(f); var cor = cor(f)
            val porPixels = comPixels && !dezBits(f)
            val som = if (v.comSom) SomDoTrecho(l.uri, inicioUs, fimUs, cancelado).also { limpar += it::fechar }.takeIf { !it.vazio } else null
            val fps = runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }.recoverCatching { f.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }.getOrDefault(30.0).coerceIn(24.0, 60.0)

            val grava = gravador(altura, fps); limpar += { runCatching { grava.stop() }; grava.release() }
            val entrada = grava.createInputSurface(); limpar += entrada::release
            grava.start()
            val vidro = Vidro(entrada); limpar += vidro::close
            vidro.camadas(baixo, cima); vidro.aoGravar = correcao

            val avisos = HandlerThread("quadros").apply { start() }; limpar += { avisos.quit() }
            val chegou = Semaphore(0)
            val quadro = SurfaceTexture(vidro.textura); limpar += quadro::release
            quadro.setOnFrameAvailableListener({ chegou.release() }, Handler(avisos.looper))
            val saida = Surface(quadro); limpar += saida::release

            val le = leitor(f); limpar += { runCatching { le.stop() }; le.release() }
            f.setInteger(MediaFormat.KEY_ROTATION, 0) // o giro é feito aqui, junto com a redução
            f.setInteger("allow-frame-drop", 0)
            if (porPixels) f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            else if (cor != CorDoVideo.SDR && Build.VERSION.SDK_INT >= 31) f.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            try { le.configure(f, if (porPixels) null else saida, null, 0) } catch (e: Exception) { throw if (porPixels) Vidro.SemPixels() else e }
            // se o decodificador aceitar o pedido, ele mesmo entrega SDR, e com mais qualidade que a conversão daqui
            if (!porPixels && cor != CorDoVideo.SDR && Build.VERSION.SDK_INT >= 31 && le.inputFormat.getInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, -1) == MediaFormat.COLOR_TRANSFER_SDR_VIDEO) cor = CorDoVideo.SDR
            le.start()
            imagem.seekTo(inicioUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val ritmo = Filme.Ritmo(inicioUs, fimUs)
            val mux = Juntador(destino, som, fimUs, ritmo); limpar += mux::fechar
            val info = MediaCodec.BufferInfo()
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
                if (t >= 0 && porPixels) {
                    val sai = le.getOutputFormat(i)
                    val img = le.getOutputImage(i) ?: throw Vidro.SemPixels()
                    // a imagem precisa ser devolvida mesmo se algo falhar, senão o decodificador não consegue fechar
                    try {
                        if (img.format != ImageFormat.YUV_420_888) throw Vidro.SemPixels()
                        vidro.pixels(img, tabela(f, sai), faixaCheia(f, sai))
                    } finally { img.close(); le.releaseOutputBuffer(i, false) }
                } else le.releaseOutputBuffer(i, t >= 0)
                if (t >= 0) {
                    if (!porPixels) {
                        // o aviso de quadro novo pode vir repetido; o que vale é o instante gravado nele
                        val esperado = info.presentationTimeUs * 1000
                        do {
                            if (!chegou.tryAcquire(5, TimeUnit.SECONDS)) throw IOException("Um quadro do vídeo não chegou")
                            quadro.updateTexImage()
                            if (temInstante == null) temInstante = quadro.timestamp == esperado
                        } while (temInstante == true && quadro.timestamp != esperado)
                    }
                    vidro.slide(l, if (porPixels) null else quadro, giro, cor, altura)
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
        } catch (e: Exception) {
            if (e !is CancellationException) Log.w("Tripti", "exportação de vídeo parou", e)
            throw e
        } finally {
            limpar.asReversed().forEach { runCatching(it) }
        }
    }

    /** O som do trecho, direto do arquivo quando já serve ou convertido antes de a imagem começar. */
    private inner class SomDoTrecho(uri: String, private val inicioUs: Long, private val fimUs: Long, cancelado: () -> Boolean) {
        private val e = abrir(uri)
        private val balde: ByteBuffer
        private var pronto: SomPronto? = null
        private var vez = 0
        val formato: MediaFormat
        /** O som do arquivo acaba antes deste trecho. Aí o vídeo sai sem trilha de som: o gravador do Android recusa uma vazia. */
        val vazio: Boolean

        init {
            try {
                val t = Sonoplasta.trilha(e)
                val f = t?.let { e.selectTrack(it); e.getTrackFormat(it) }
                if (f == null) pronto = comPcm(uri) { Sonoplasta.converter(it, inicioUs, fimUs, cancelado) } ?: throw IOException("formato desconhecido")
                else if (!Sonoplasta.passaDireto(f)) pronto = Sonoplasta.converter(e, f, inicioUs, fimUs, cancelado)
                formato = pronto?.formato ?: f!!
                if (f == null || !Sonoplasta.passaDireto(f)) vazio = pronto?.pacotes.orEmpty().none { it.us >= SOM_MINIMO }
                else {
                    e.seekTo(inicioUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    while (e.sampleTime in 0 until inicioUs + SOM_MINIMO && e.advance()) Unit
                    vazio = e.sampleTime !in inicioUs + SOM_MINIMO until fimUs
                    e.seekTo(inicioUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                }
                balde = ByteBuffer.allocateDirect(maxOf(65536, f?.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 0) ?: 0))
            } catch (x: CancellationException) { e.release(); throw x }
            catch (x: Exception) { e.release(); throw IOException("O som deste vídeo não abriu. Desligue o som dele na aba Vídeo e exporte de novo. (${x.message})", x) }
        }

        /** Passa os pacotes até o instante [ate], contando o tempo a partir de [base], o primeiro quadro do vídeo. */
        fun passar(base: Long, ate: Long, escrever: (ByteBuffer, Int, Long) -> Unit) {
            val p = pronto
            if (p != null) {
                while (vez < p.pacotes.size) {
                    val k = p.pacotes[vez]; val t = k.us + inicioUs - base
                    if (t > ate) return
                    if (t >= 0) escrever(ByteBuffer.wrap(k.dados), k.dados.size, t)
                    vez++
                }
            } else while (e.sampleTime in 0 until fimUs && e.sampleTime - base <= ate) {
                val t = e.sampleTime - base
                if (t >= 0) { val n = e.readSampleData(balde, 0); if (n < 0) return; escrever(balde, n, t) }
                if (!e.advance()) return
            }
        }

        fun fechar() = e.release()
    }

    /** Escreve o MP4 com a imagem recém-gravada e o som original do mesmo trecho, intercalados. */
    private class Juntador(destino: FileDescriptor, private val audio: SomDoTrecho?, private val fimUs: Long, private val ritmo: Filme.Ritmo) {
        private val mux = MediaMuxer(destino, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private var video = -1; private var trilhaDoSom = -1
        private var comecou = false
        private val vazio = ByteBuffer.allocateDirect(16)
        private val info = MediaCodec.BufferInfo(); private val infoSom = MediaCodec.BufferInfo()

        fun escoar(c: MediaCodec, ateOFim: Boolean) {
            var espera = 0
            while (true) {
                val i = c.dequeueOutputBuffer(info, if (ateOFim) 10_000 else 0)
                if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!ateOFim) return; if (++espera > 1500) throw IOException("O gravador parou de responder"); continue }
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    video = mux.addTrack(c.outputFormat); audio?.let { trilhaDoSom = mux.addTrack(it.formato) }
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

        private fun som(ate: Long) {
            if (trilhaDoSom >= 0) audio?.passar(ritmo.base, ate) { b, n, t -> infoSom.set(0, n, t, MediaCodec.BUFFER_FLAG_KEY_FRAME); mux.writeSampleData(trilhaDoSom, b, infoSom) }
        }

        fun terminar() {
            som(Long.MAX_VALUE)
            // a duração do último quadro: sem isso, ele herda a do penúltimo
            runCatching { info.set(0, 0, fimUs - ritmo.base, MediaCodec.BUFFER_FLAG_END_OF_STREAM); mux.writeSampleData(video, vazio, info) }
            mux.stop(); comecou = false
        }

        fun fechar() { if (comecou) runCatching { mux.stop() }; mux.release() }
    }
}
