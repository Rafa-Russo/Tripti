package com.russo.tripti

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.hardware.HardwareBuffer
import android.media.ImageReader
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
import com.russo.tripti.core.Recorte
import com.russo.tripti.core.Ret
import com.russo.tripti.core.Som
import com.russo.tripti.core.TabelaDeCor
import com.russo.tripti.core.Video
import java.io.Closeable
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** Tamanho já em pé, duração e som de um arquivo de vídeo. [somPerdido] avisa que há som, mas em um formato que ninguém abre. */
class DadosDoVideo(val largura: Int, val altura: Int, val video: Video, val somPerdido: Boolean)

/** Menos que isto de som no trecho, em microssegundos, conta como nenhum. */
private const val SOM_MINIMO = 100_000L

/** Quadros de vídeos diferentes com até esta diferença, em microssegundos, entram no mesmo quadro do slide. */
private const val JUNTOS = 4_000L

/**
 * Grava um slide com um ou mais vídeos em MP4: abre os originais, reduz cada quadro para o lugar dele e junta com as camadas paradas.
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

    private val cores = ConcurrentHashMap<String, CorDoVideo>()
    fun corDe(uri: String): CorDoVideo = cores[uri] ?: try { val e = abrir(uri); try { cor(e.getTrackFormat(e.trilha("video/")!!)).also { cores[uri] = it } } finally { e.release() } } catch (_: Exception) { CorDoVideo.SDR }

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

    /** Vídeo HDR de verdade tem 10 bits. */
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

    /**
     * Grava um slide com os vídeos [lugares], de trás para a frente. [camadas] é o que fica parado: uma atrás de tudo e uma na frente de cada vídeo.
     * [progresso] vai de 0 a 1. Se [cancelado] ficar verdadeiro, para na hora com [CancellationException].
     */
    fun gravar(lugares: List<Montador.Lugar>, camadas: List<Bitmap>, altura: Int, destino: FileDescriptor, progresso: (Float) -> Unit, cancelado: () -> Boolean) {
        val correcao = prova.fazer().aoGravar
        var comPixels = true; var noProcessador = false
        while (true) {
            try { gravar(lugares, camadas, altura, destino, comPixels, noProcessador, correcao, progresso, cancelado); return }
            catch (e: CancellationException) { throw e }
            catch (e: Vidro.SemPixels) {
                // o aparelho não entrega os pixels deste formato: recomeça com a conversão dele
                if (!comPixels) throw e
                Log.w("Tripti", "sem acesso aos pixels", e); comPixels = false
            } catch (e: IllegalStateException) {
                // o chip de vídeo desistiu no meio, em geral por ter vídeos demais abertos: recomeça com só um nele
                if (lugares.size == 1 || noProcessador) throw IOException(if (lugares.size == 1) "O vídeo parou de abrir" else "Este celular não conseguiu abrir ${lugares.size} vídeos ao mesmo tempo. Deixe menos vídeos no slide", e)
                Log.w("Tripti", "vídeos demais para o chip", e); noProcessador = true
            }
            Os.ftruncate(destino, 0); Os.lseek(destino, 0, OsConstants.SEEK_SET)
        }
    }

    private fun gravar(lugares: List<Montador.Lugar>, camadas: List<Bitmap>, altura: Int, destino: FileDescriptor, comPixels: Boolean, noProcessador: Boolean, correcao: FloatArray?, progresso: (Float) -> Unit, cancelado: () -> Boolean) {
        val limpar = ArrayList<() -> Unit>()
        try {
            val totalUs = Filme.duracao(lugares.map { it.video }) * 1000
            val rolos = lugares.map { l -> Rolo(l, comPixels, lugares.size > 1).also { limpar += it::fechar } }
            val guia = rolos[Filme.guia(rolos.map { it.fps }, lugares.map { it.video })]
            val fala = rolos.firstOrNull { it.l.video.comSom }
            val som = fala?.l?.let { l -> SomDoTrecho(l.uri, l.video.inicio * 1000, l.video.fim * 1000, totalUs, Som.pontas(l.video.inicio * 1000, l.video.fim * 1000, l.video.duracao * 1000, totalUs), cancelado).also { limpar += it::fechar }.takeIf { !it.vazio } }

            val grava = gravador(altura, guia.fps.coerceAtLeast(24.0)); limpar += { runCatching { grava.stop() }; grava.release() }
            val entrada = grava.createInputSurface(); limpar += entrada::release
            grava.start()
            val vidro = Vidro(entrada); limpar += vidro::close
            vidro.camadas(camadas); vidro.aoGravar = correcao
            val avisos = HandlerThread("quadros").apply { start() }; limpar += { avisos.quit() }
            // na lista de novo, para cada decodificador fechar antes da placa de vídeo em que ele desenha
            rolos.forEach { limpar += it::fechar }
            rolos.forEachIndexed { i, r -> r.ligar(vidro, Handler(avisos.looper), lugares.size > 1, noProcessador && i > 0) }

            val mux = Juntador(destino, som, { fala!!.ritmo.base }, { Filme.fim(guia.l.video, guia.ritmo.base, totalUs) }); limpar += mux::fechar
            val esperar = { if (cancelado()) throw CancellationException(); mux.escoar(grava, false) }
            rolos.forEach { it.buscar(totalUs, esperar) }
            while (guia.proximo < totalUs) {
                val t = guia.proximo
                // cada vídeo avança até o instante deste quadro; quem não tem quadro novo repete o último
                for (r in rolos) while (r.proximo <= t + JUNTOS) { r.carregar(); r.buscar(totalUs, esperar) }
                vidro.slide(rolos.map { it.fonte }, altura)
                vidro.entregar(t * 1000)
                progresso((t.toFloat() / totalUs).coerceIn(0f, 1f))
                esperar()
            }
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

    /** Quadros parados pelo mesmo caminho da exportação, para a imagem na tela ter a cor do arquivo. O leitor recebe o instante, o lado maior e se precisa ser exato. */
    fun <T> quadros(uri: String, usar: ((Long, Int, Boolean) -> Bitmap) -> T): T =
        try { Parado(uri, true).use { usar(it::ler) } } catch (_: Vidro.SemPixels) { Parado(uri, false).use { usar(it::ler) } }

    /** Um vídeo aberto só para tirar quadros. Tudo na mesma thread. */
    private inner class Parado(private val uri: String, private val comPixels: Boolean) : Closeable {
        private val limpar = ArrayList<() -> Unit>()
        private val largura: Int; private val altura: Int; private val duracao: Long
        private var aberto: Triple<Int, Rolo, Vidro>? = null

        init {
            val e = abrir(uri)
            try {
                val f = e.getTrackFormat(e.trilha("video/") ?: throw IOException("Sem imagem"))
                val w = f.getInteger(MediaFormat.KEY_WIDTH); val h = f.getInteger(MediaFormat.KEY_HEIGHT); val emPe = giro(f) % 180 != 0
                largura = if (emPe) h else w; altura = if (emPe) w else h; duracao = f.getLong(MediaFormat.KEY_DURATION) / 1000
            } finally { e.release() }
        }

        private fun preparar(lado: Int): Triple<Int, Rolo, Vidro> {
            aberto?.takeIf { it.first == lado }?.let { return it }
            close()
            val k = minOf(1.0, lado.toDouble() / maxOf(largura, altura))
            val q = Ret(0, 0, maxOf(1, (largura * k).toInt()), maxOf(1, (altura * k).toInt()))
            val rolo = Rolo(Montador.Lugar(uri, Video(duracao), Recorte(0.0, 0.0, largura.toDouble(), altura.toDouble()), q, largura, altura), comPixels, false); limpar += rolo::fechar
            // a placa de vídeo pede uma superfície, mas nada é entregue nela
            val sobra = ImageReader.newInstance(16, 16, PixelFormat.RGBA_8888, 1, HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE); limpar += sobra::close
            val vidro = Vidro(sobra.surface); limpar += vidro::close
            val avisos = HandlerThread("parado").apply { start() }; limpar += { avisos.quit() }
            limpar += rolo::fechar // de novo, para o decodificador fechar antes da placa de vídeo em que ele desenha
            rolo.ligar(vidro, Handler(avisos.looper), false, false)
            return Triple(lado, rolo, vidro).also { aberto = it }
        }

        fun ler(ms: Long, lado: Int, exato: Boolean): Bitmap {
            val (_, rolo, vidro) = preparar(lado)
            fun tirar(certo: Boolean) { rolo.irPara(ms * 1000, certo); rolo.buscar(Long.MAX_VALUE) {}; rolo.carregar() }
            // depois do último quadro não há outro: aí vale o mais perto
            if (exato) try { tirar(true) } catch (e: Vidro.SemPixels) { throw e } catch (_: IOException) { tirar(false) } else tirar(false)
            return vidro.foto(rolo.fonte, rolo.l.destino.w, rolo.l.destino.h)
        }

        override fun close() { limpar.asReversed().forEach { runCatching(it) }; limpar.clear(); aberto = null }
    }

    /** Decodificadores que não usam o chip de vídeo. São mais lentos, mas a imagem é a mesma e não há limite de quantos abrem. */
    private fun leitoresNoProcessador(f: MediaFormat): List<String> = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { c ->
        val tipo = f.getString(MediaFormat.KEY_MIME)!!
        !c.isEncoder && c.isSoftwareOnly && c.supportedTypes.any { it.equals(tipo, true) } &&
            runCatching { c.getCapabilitiesForType(tipo).videoCapabilities.isSizeSupported(f.getInteger(MediaFormat.KEY_WIDTH), f.getInteger(MediaFormat.KEY_HEIGHT)) }.getOrDefault(false)
    }.map { it.name }

    /** Um dos vídeos do slide sendo lido. Decodifica um quadro adiante e, quando o trecho acaba, volta ao começo dele. */
    private inner class Rolo(val l: Montador.Lugar, comPixels: Boolean, varios: Boolean) {
        private val emDezBits: Boolean
        private val inicioUs = l.video.inicio * 1000
        private val e = abrir(l.uri)
        private val f: MediaFormat
        private val porPixels: Boolean
        private val cor: CorDoVideo
        val fps: Double
        var ritmo = Filme.Ritmo(inicioUs, l.video.fim * 1000); private set
        /** Instante, no slide, do quadro que está pronto para entrar. */
        var proximo = -1L; private set
        lateinit var fonte: Vidro.Fonte; private set

        private var le: MediaCodec? = null
        private var quadro: SurfaceTexture? = null
        private var saida: Surface? = null
        private val chegou = Semaphore(0)
        private val info = MediaCodec.BufferInfo()
        private var pronto = -1
        private var instante = 0L
        private var temInstante: Boolean? = null
        private var leuTudo = false
        private var acabou = false
        private var naVolta = 0

        init {
            try {
                val t = e.trilha("video/") ?: throw IOException("Sem imagem")
                e.selectTrack(t); f = e.getTrackFormat(t); cor = cor(f); emDezBits = dezBits(f)
                // os pixels de 10 bits só chegaram ao Android 13. Antes dele, a placa de vídeo entrega a cor e o HDR é desfeito depois
                porPixels = comPixels && (!emDezBits || Build.VERSION.SDK_INT >= 33)
                // com vários, a conta certa importa: ela decide qual vídeo marca o passo, e nem todo arquivo diz a taxa
                fps = ((if (varios) medida() else null) ?: runCatching { f.getInteger(MediaFormat.KEY_FRAME_RATE).toDouble() }.recoverCatching { f.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble() }.getOrDefault(30.0)).coerceAtMost(60.0)
            } catch (x: Exception) { e.release(); throw x }
        }

        /** Quadros por segundo no começo do trecho. Nulo se houver poucos para contar. */
        private fun medida(): Double? {
            e.seekTo(inicioUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val l = ArrayList<Long>(); while (l.size < 90 && e.sampleTime >= 0) { l += e.sampleTime; if (!e.advance()) break }
            val vao = (l.maxOrNull() ?: 0) - (l.minOrNull() ?: 0)
            return if (l.size < 5 || vao <= 0) null else (l.size - 1) * 1e6 / vao
        }

        fun ligar(vidro: Vidro, avisos: Handler, varios: Boolean, noProcessador: Boolean) {
            fonte = vidro.Fonte(l, giro(f))
            if (!porPixels) {
                quadro = SurfaceTexture(fonte.textura).apply { setOnFrameAvailableListener({ chegou.release() }, avisos) }
                saida = Surface(quadro)
            }
            f.setInteger("allow-frame-drop", 0)
            val giroDoArquivo = f.getInteger(MediaFormat.KEY_ROTATION, 0)
            fun tentar(criar: () -> MediaCodec) {
                val c = criar()
                try {
                    f.setInteger(MediaFormat.KEY_ROTATION, 0) // o giro é feito aqui, junto com a redução
                    // o HDR não é pedido já convertido: cada fabricante converte de um jeito, e o arquivo sairia diferente da prévia
                    if (porPixels) f.setInteger(MediaFormat.KEY_COLOR_FORMAT, if (emDezBits) MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP010 else MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                    try { c.configure(f, saida, null, 0) } catch (x: Exception) { throw if (porPixels) Vidro.SemPixels(x) else x }
                    c.start(); le = c
                } catch (x: Exception) { c.release(); f.setInteger(MediaFormat.KEY_ROTATION, giroDoArquivo); throw x }
            }
            // Com mais de um vídeo, o chip pode não ter lugar para todos: aí este abre no processador. Se o motivo for a falta
            // de acesso aos pixels, também: demora mais, mas a cor sai certa. A conversão do chip fica só para o último caso.
            var erro: Exception? = null
            if (!noProcessador) try { tentar { leitor(f) } } catch (x: Exception) { if (!varios) throw x; Log.w("Tripti", if (x is Vidro.SemPixels) "o chip não abriu o vídeo com acesso aos pixels" else "sem lugar no chip de vídeo", x); erro = x }
            if (le == null) for (n in leitoresNoProcessador(f)) try { tentar { MediaCodec.createByCodecName(n) }; break } catch (x: Exception) { erro = x }
            // sem decodificador no processador para este formato, resta insistir no chip
            if (le == null && noProcessador) try { tentar { leitor(f) } } catch (x: Exception) { erro = x }
            if (le == null) throw erro as? Vidro.SemPixels ?: IllegalStateException("nenhum decodificador livre", erro)
            e.seekTo(inicioUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        }

        private var andou = false

        /** Vai para outro ponto do vídeo, para tirar só um quadro. Sem [exato], serve o quadro completo mais perto, que é bem mais rápido. */
        fun irPara(us: Long, exato: Boolean) {
            if (andou) le!!.flush() // antes do primeiro quadro, isto apagaria os dados de abertura do decodificador
            e.seekTo(us, if (exato) MediaExtractor.SEEK_TO_PREVIOUS_SYNC else MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            ritmo = Filme.Ritmo(if (exato) us else 0, Long.MAX_VALUE / 4)
            acabou = false; leuTudo = false; naVolta = 0
        }

        /** Decodifica até o próximo quadro que entra no slide e guarda o instante dele em [proximo], ou um instante sem fim quando não há mais. */
        fun buscar(totalUs: Long, esperar: () -> Unit) {
            // há decodificador que aceita o pedido de entregar os pixels de 10 bits e só quebra no primeiro quadro
            try { decodificar(totalUs, esperar) } catch (x: IllegalStateException) { throw if (porPixels && emDezBits && !andou && x !is CancellationException) Vidro.SemPixels(x) else x }
        }

        private fun decodificar(totalUs: Long, esperar: () -> Unit) {
            val le = le!!; var parado = 0
            while (true) {
                if (acabou) {
                    if (naVolta == 0) throw IOException("Nenhum quadro no trecho escolhido")
                    if (!ritmo.precisaRecomecar(totalUs)) { proximo = Long.MAX_VALUE; return }
                    le.flush(); e.seekTo(inicioUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    acabou = false; leuTudo = false; naVolta = 0; ritmo.recomecar()
                }
                while (!leuTudo) {
                    val i = le.dequeueInputBuffer(0); if (i < 0) break
                    val n = e.readSampleData(le.getInputBuffer(i)!!, 0)
                    if (n < 0) { le.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); leuTudo = true }
                    else { le.queueInputBuffer(i, 0, n, e.sampleTime, 0); e.advance() }
                }
                val i = le.dequeueOutputBuffer(info, 10_000)
                if (i < 0) { if (++parado > 1500) throw IOException("O vídeo parou de responder"); esperar(); continue }
                parado = 0; andou = true
                val fim = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                val vale = !(fim && info.size == 0)
                acabou = fim || vale && ritmo.acabou(info.presentationTimeUs)
                val t = if (vale) ritmo.aceitar(info.presentationTimeUs) else -1
                if (t >= 0) { pronto = i; instante = info.presentationTimeUs; proximo = t; naVolta++; return }
                le.releaseOutputBuffer(i, false)
            }
        }

        /** Leva o quadro que estava pronto para a placa de vídeo. */
        fun carregar() {
            val le = le!!; val i = pronto; pronto = -1
            if (porPixels) {
                val sai = le.getOutputFormat(i)
                val img = le.getOutputImage(i) ?: throw Vidro.SemPixels()
                // a imagem precisa ser devolvida mesmo se algo falhar, senão o decodificador não consegue fechar
                try {
                    if (img.format != ImageFormat.YUV_420_888 && img.format != ImageFormat.YCBCR_P010) throw Vidro.SemPixels()
                    fonte.pixels(img, tabela(f, sai), faixaCheia(f, sai))
                } finally { img.close(); le.releaseOutputBuffer(i, false) }
                fonte.reduzir(null, cor)
                return
            }
            le.releaseOutputBuffer(i, true)
            // o aviso de quadro novo pode vir repetido; o que vale é o instante gravado nele
            val q = quadro!!; val esperado = instante * 1000
            do {
                if (!chegou.tryAcquire(5, TimeUnit.SECONDS)) throw IOException("Um quadro do vídeo não chegou")
                q.updateTexImage()
                if (temInstante == null) temInstante = q.timestamp == esperado
            } while (temInstante == true && q.timestamp != esperado)
            fonte.reduzir(q, cor)
        }

        /** Fecha o que abriu. Pode ser chamado mais de uma vez. */
        fun fechar() { le?.let { runCatching { it.stop() }; it.release() }; le = null; saida?.release(); saida = null; quadro?.release(); quadro = null; e.release() }
    }

    /** O som do trecho, direto do arquivo quando já serve ou convertido antes de a imagem começar. */
    private inner class SomDoTrecho(uri: String, private val inicioUs: Long, private val fimUs: Long, totalUs: Long, pontas: Som.Pontas, cancelado: () -> Boolean) {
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
                // som que se repete é sempre convertido: emendar pacotes prontos estalaria a cada volta. E o de um vídeo cortado também, para as pontas saírem suaves
                val direto = f != null && Sonoplasta.passaDireto(f) && totalUs <= fimUs - inicioUs && !pontas.alguma
                if (f == null) pronto = comPcm(uri) { Sonoplasta.converter(it, inicioUs, fimUs, totalUs, pontas, cancelado) } ?: throw IOException("formato desconhecido")
                else if (!direto) pronto = Sonoplasta.converter(e, f, inicioUs, fimUs, totalUs, pontas, cancelado)
                formato = pronto?.formato ?: f!!
                if (!direto) vazio = pronto?.pacotes.orEmpty().none { it.us >= SOM_MINIMO }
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
    private class Juntador(destino: FileDescriptor, private val audio: SomDoTrecho?, private val baseDoSom: () -> Long, private val duracaoUs: () -> Long) {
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
            if (trilhaDoSom >= 0) audio?.passar(baseDoSom(), ate) { b, n, t -> infoSom.set(0, n, t, MediaCodec.BUFFER_FLAG_KEY_FRAME); mux.writeSampleData(trilhaDoSom, b, infoSom) }
        }

        fun terminar() {
            som(Long.MAX_VALUE)
            // a duração do último quadro: sem isso, ele herda a do penúltimo
            runCatching { info.set(0, 0, duracaoUs(), MediaCodec.BUFFER_FLAG_END_OF_STREAM); mux.writeSampleData(video, vazio, info) }
            mux.stop(); comecou = false
        }

        fun fechar() { if (comecou) runCatching { mux.stop() }; mux.release() }
    }
}
