package com.russo.tripti

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.Surface
import com.russo.tripti.core.Video
import com.russo.tripti.core.VideoNoSlide
import java.io.IOException
import kotlin.math.max

/**
 * Toca os vídeos de um slide e entrega cada quadro como imagem, para a tela desenhar no lugar certo: atrás do texto,
 * dentro da Polaroid ou embaixo de outra foto. Nada roda quando não há vídeo tocando.
 *
 * Cada vídeo tem a própria thread. Como na exportação, o mais longo manda: quando ele recomeça, todos recomeçam.
 */
class Tocador(private val ctx: Context, private val filmador: Filmador, private val aoFalhar: (e: Exception, outrosSeguem: Boolean) -> Unit, private val aoMudar: () -> Unit) {
    private val principal = Handler(Looper.getMainLooper())

    // só na thread da tela
    private val abertos = LinkedHashMap<Long, Aberto>()
    var tocando = false; private set
    /** Muda a cada pedido, para uma largada atrasada não valer depois de uma pausa. */
    private var vez = 0
    /** Avisa a largada em curso que um vídeo não falta mais: ficou pronto ou falhou. */
    private var naoFalta: (Long) -> Unit = {}

    private inner class Aberto(val id: Long, val uri: String, val w: Int, val h: Int, val lado: Float) {
        val linha = HandlerThread("video").apply { start() }
        val fio = Handler(linha.looper)
        var quadro: Bitmap? = null
        var posicao = 0L
        var fechado = false
        @Volatile var aoRecomecar: (() -> Unit)? = null
        // só na thread do vídeo
        var sessao: Sessao? = null

        fun pedir(acao: (Sessao) -> Unit) {
            fio.post {
                val s = sessao ?: try { Sessao(this).also { sessao = it } } catch (e: Exception) { falhou(this, e); return@post }
                try { acao(s) } catch (e: Exception) { falhou(this, e) }
            }
        }

        fun fechar() { fechado = true; quadro = null; aoRecomecar = null; fio.post { sessao?.close(); sessao = null; linha.quitSafely() } }
    }

    /** O arquivo conta junto com o [id]: ao trocar um vídeo por outro, o lugar no slide continua com o mesmo número. */
    fun aberto(id: Long, uri: String) = abertos[id]?.uri == uri

    /** Estão abertos exatamente estes vídeos? */
    fun abertos(l: List<VideoNoSlide>) = l.size == abertos.size && l.all { aberto(it.id, it.uri) }

    /** Quadro atual do vídeo, ou nulo se ele não está aberto. */
    fun quadroDe(id: Long, uri: String): Bitmap? = if (aberto(id, uri)) abertos[id]?.quadro else null

    fun posicaoDe(id: Long): Long = abertos[id]?.posicao ?: -1

    /** Toca juntos os vídeos de um slide e fecha os que não estão na lista. */
    fun tocar(l: List<VideoNoSlide>) {
        manter(l)
        tocando = l.isNotEmpty()
        val minha = ++vez; val faltam = l.map { it.id }.toMutableSet(); var partiu = false
        fun partir(ids: List<Long>) { if (minha == vez) ids.forEach { id -> abertos[id]?.let { a -> a.fio.post { a.sessao?.partir() } } } }
        // todos se preparam e largam juntos; quem demorar demais entra depois, sem prender os outros
        fun armou(id: Long) { faltam -= id; if (partiu) partir(listOf(id)) else if (faltam.isEmpty()) { partiu = true; partir(l.map { it.id }) } }
        naoFalta = ::armou
        if (l.size > 1) principal.postDelayed({ if (!partiu) { partiu = true; partir(l.map { it.id } - faltam) } }, LARGADA)
        val longo = l.maxByOrNull { it.video.trecho }
        for (v in l) {
            val a = abertos.getValue(v.id)
            // fechado, um vídeo não recebe mais pedidos: a thread dele já terminou
            a.aoRecomecar = if (v === longo && l.size > 1) l.filter { it !== v }.mapNotNull { abertos[it.id] }.let { outros -> { outros.forEach { o -> o.fio.post { o.sessao?.recomecar() } } } } else null
            a.pedir { it.armar(v.video, v.video.comSom) { principal.post { armou(v.id) } } }
        }
        aoMudar()
    }

    /** Para em um instante de um vídeo, para escolher o corte vendo a imagem. */
    fun mostrar(v: VideoNoSlide, ms: Long) {
        if (!aberto(v.id, v.uri)) manter(listOf(v))
        tocando = false; vez++
        abertos.forEach { (id, a) -> if (id != v.id) a.fio.post { a.sessao?.pausar() } }
        abertos.getValue(v.id).let { it.posicao = ms; it.pedir { s -> s.mostrar(ms) } }
        aoMudar()
    }

    fun pausar() { if (!tocando) return; tocando = false; vez++; abertos.values.forEach { a -> a.fio.post { a.sessao?.pausar() } }; aoMudar() }

    /** Fecha tudo e libera a placa de vídeo. */
    fun parar() {
        if (abertos.isEmpty()) return
        abertos.values.forEach { it.fechar() }; abertos.clear(); tocando = false; vez++
        aoMudar()
    }

    private fun manter(l: List<VideoNoSlide>) {
        abertos.values.filter { a -> l.none { it.id == a.id && it.uri == a.uri } }.forEach { it.fechar(); abertos -= it.id }
        // vários na tela são menores, e quadros menores poupam memória e bateria
        for (v in l) abertos.getOrPut(v.id) { Aberto(v.id, v.uri, v.largura, v.altura, if (l.size > 1) 960f else 1280f) }
    }

    /** De qualquer thread. Fecha o vídeo e avisa, a não ser que a pessoa já tenha ido para outro. */
    private fun falhou(a: Aberto, e: Exception) {
        Log.w("Tripti", "o vídeo não tocou", e)
        principal.post {
            if (a.fechado) return@post
            a.fechar(); abertos -= a.id
            if (abertos.isEmpty()) tocando = false
            naoFalta(a.id) // os outros não esperam por ele
            aoMudar(); aoFalhar(e, abertos.isNotEmpty())
        }
    }

    private inner class Sessao(private val a: Aberto) {
        private val k = minOf(1f, a.lado / max(a.w, a.h).toFloat())
        private val lw = max(2, (a.w * k).toInt()); private val lh = max(2, (a.h * k).toInt())
        // antes de abrir a placa de vídeo aqui: a prova usa a mesma thread
        private val acerto = if (filmador.comum(a.uri)) filmador.prova.fazer().aoTocar else null
        private val leitor = ImageReader.newInstance(lw, lh, PixelFormat.RGBA_8888, 4, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        private val vidro = try { Vidro(leitor.surface).also { it.aoTocar = acerto } } catch (e: Exception) { leitor.close(); throw e }
        private val cor = filmador.corDe(a.uri)
        private val textura = SurfaceTexture(vidro.textura)
        private val saida = Surface(textura)
        private val player = MediaPlayer()
        private val usadas = ArrayDeque<Image>()
        private var pronto = false
        private var pendente: (() -> Unit)? = null
        private var trecho: Video? = null
        private var buscando = false
        private var depois = -1L
        private var aoBuscar: (() -> Unit)? = null
        private var desenhou = false
        /** O fim do vídeo chega atrasado: sem isto, quem pausasse bem no fim veria ele recomeçar. */
        private var querTocar = false

        init {
            textura.setOnFrameAvailableListener({ desenhar() }, a.fio)
            player.setSurface(saida)
            player.setOnPreparedListener { pronto = true; pendente?.invoke(); pendente = null }
            player.setOnCompletionListener { if (trecho != null) { voltar(); if (querTocar) player.start() } }
            player.setOnSeekCompleteListener { buscando = false; if (depois >= 0) { val t = depois; depois = -1; buscar(t) } else { aoBuscar?.invoke(); aoBuscar = null } }
            player.setOnErrorListener { _, x, y -> falhou(a, IOException("player $x, $y")); true }
            // o arquivo pode ter sido apagado: sem fechar aqui, cada tentativa deixaria a placa de vídeo e o player presos
            try { player.setDataSource(ctx, Uri.parse(a.uri)); player.prepareAsync() } catch (e: Exception) { close(); throw e }
            a.fio.postDelayed({ if (a.sessao === this && !desenhou) falhou(a, IOException("nenhuma imagem em ${ESPERA / 1000} s")) }, ESPERA)
        }

        private fun quandoPronto(f: () -> Unit) { if (pronto) f() else pendente = f }

        /** Vai para o começo do trecho, se não estiver no meio dele, e avisa quando dá para largar. */
        fun armar(v: Video, som: Boolean, armou: () -> Unit) = quandoPronto {
            val mesmo = trecho?.inicio == v.inicio && player.currentPosition in v.inicio until v.fim
            trecho = v
            val volume = if (som) 1f else 0f; player.setVolume(volume, volume)
            depois = -1
            if (!mesmo) buscar(v.inicio)
            if (buscando) aoBuscar = armou else armou()
        }

        fun partir() { if (trecho != null) { querTocar = true; player.start() } }

        fun mostrar(ms: Long) = quandoPronto { trecho = null; querTocar = false; aoBuscar = null; if (player.isPlaying) player.pause(); buscar(ms) }

        /** O trecho acabou: volta ao começo dele e, se este é o mais longo do slide, leva os outros junto. */
        private fun voltar() { trecho?.let { buscar(it.inicio) }; if (querTocar) a.aoRecomecar?.invoke() }

        /** O vídeo mais longo do slide recomeçou. */
        fun recomecar() { if (pronto && querTocar) trecho?.let { buscar(it.inicio); if (!player.isPlaying) player.start() } }

        /** Uma busca por vez: enquanto o dedo anda, só a última posição interessa. */
        private fun buscar(ms: Long) { if (buscando) depois = ms else { buscando = true; player.seekTo(ms, MediaPlayer.SEEK_CLOSEST) } }

        fun pausar() = quandoPronto { querTocar = false; aoBuscar = null; if (player.isPlaying) player.pause() }

        private fun desenhar() {
            if (a.sessao !== this) return
            textura.updateTexImage()
            val agora = if (pronto) player.currentPosition.toLong() else 0L
            trecho?.let { if (player.isPlaying && !buscando && agora >= it.fim) voltar() }
            try { vidro.simples(textura, lw, lh, cor); vidro.entregar(textura.timestamp) } catch (e: Exception) { falhou(a, e); return }
            val i = leitor.acquireLatestImage() ?: return
            val b = i.hardwareBuffer?.let { h -> Bitmap.wrapHardwareBuffer(h, ColorSpace.get(ColorSpace.Named.SRGB)).also { h.close() } }
            usadas.addLast(i)
            // a tela ainda pode estar desenhando o quadro anterior, então ele só é devolvido depois
            while (usadas.size > 2) usadas.removeFirst().close()
            if (b != null) desenhou = true
            if (b != null) principal.post { if (!a.fechado) { a.quadro = b; if (tocando) a.posicao = agora; aoMudar() } }
        }

        fun close() {
            runCatching { player.release() }
            saida.release(); textura.release(); vidro.close()
            usadas.forEach { it.close() }; leitor.close()
        }
    }

    private companion object { const val ESPERA = 15_000L; const val LARGADA = 3_000L }
}
