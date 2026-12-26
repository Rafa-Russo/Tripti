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
import java.io.IOException
import kotlin.math.max

/**
 * Toca um vídeo por vez e entrega cada quadro como imagem, para a tela desenhar no lugar certo: atrás do texto,
 * dentro da Polaroid ou embaixo de outra foto. Nada roda quando não há vídeo tocando.
 */
class Tocador(private val ctx: Context, private val filmador: Filmador, private val aoFalhar: (Exception) -> Unit, private val aoMudar: () -> Unit) {
    private val principal = Handler(Looper.getMainLooper())
    private var linha: HandlerThread? = null
    private var fio: Handler? = null

    // só na thread da tela
    private var uri: String? = null
    private var quadro: Bitmap? = null
    private var vez = 0
    var tocando = false; private set
    var posicao = 0L; private set

    // só na thread do vídeo
    private var sessao: Sessao? = null

    fun aberto(u: String) = u == uri

    /** Quadro atual do vídeo, ou nulo se não é ele que está aberto. */
    fun quadroDe(u: String): Bitmap? = if (u == uri) quadro else null

    fun tocar(u: String, w: Int, h: Int, v: Video, som: Boolean = v.comSom) = pedir(u, w, h, true) { it.tocar(v, som) }

    /** Para em um instante do vídeo, para escolher o corte vendo a imagem. */
    fun mostrar(u: String, w: Int, h: Int, ms: Long) { posicao = ms; pedir(u, w, h, false) { it.mostrar(ms) } }

    fun pausar() { if (!tocando) return; tocando = false; fio?.post { sessao?.pausar() }; aoMudar() }

    /** Fecha o vídeo e libera tudo. */
    fun parar() {
        if (uri == null) return
        uri = null; quadro = null; tocando = false; vez++
        val l = linha; fio?.post { sessao?.close(); sessao = null; l?.quitSafely() }
        linha = null; fio = null
        aoMudar()
    }

    /** De qualquer thread. Fecha o vídeo e avisa, a não ser que a pessoa já tenha ido para outro. */
    private fun falhou(minha: Int, e: Exception) {
        Log.w("Tripti", "o vídeo não tocou", e)
        principal.post { if (minha == vez) { parar(); aoFalhar(e) } }
    }

    private fun pedir(u: String, w: Int, h: Int, toca: Boolean, acao: (Sessao) -> Unit) {
        if (u != uri) { parar(); uri = u }
        tocando = toca
        val f = fio ?: HandlerThread("video").apply { start() }.let { linha = it; Handler(it.looper).also { f -> fio = f } }
        val minha = vez
        f.post {
            val s = sessao ?: try { Sessao(u, w, h, f, minha).also { sessao = it } } catch (e: Exception) { falhou(minha, e); return@post }
            try { acao(s) } catch (e: Exception) { falhou(minha, e) }
        }
        aoMudar()
    }

    private inner class Sessao(u: String, w: Int, h: Int, fio: Handler, private val minha: Int) {
        private val k = minOf(1f, LADO / max(w, h).toFloat())
        private val lw = max(2, (w * k).toInt()); private val lh = max(2, (h * k).toInt())
        // antes de abrir a placa de vídeo aqui: a prova usa a mesma thread
        private val acerto = if (filmador.comum(u)) filmador.prova.fazer().aoTocar else null
        private val leitor = ImageReader.newInstance(lw, lh, PixelFormat.RGBA_8888, 4, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        private val vidro = try { Vidro(leitor.surface).also { it.aoTocar = acerto } } catch (e: Exception) { leitor.close(); throw e }
        private val cor = filmador.corDe(u)
        private val textura = SurfaceTexture(vidro.textura)
        private val saida = Surface(textura)
        private val player = MediaPlayer()
        private val usadas = ArrayDeque<Image>()
        private var pronto = false
        private var pendente: (() -> Unit)? = null
        private var trecho: Video? = null
        private var buscando = false
        private var depois = -1L
        private var desenhou = false
        /** O fim do vídeo chega atrasado: sem isto, quem pausasse bem no fim veria ele recomeçar. */
        private var querTocar = false

        init {
            textura.setOnFrameAvailableListener({ desenhar() }, fio)
            player.setSurface(saida)
            player.setOnPreparedListener { pronto = true; pendente?.invoke(); pendente = null }
            player.setOnCompletionListener { trecho?.let { t -> buscar(t.inicio); if (querTocar) player.start() } }
            player.setOnSeekCompleteListener { buscando = false; if (depois >= 0) { val t = depois; depois = -1; buscar(t) } }
            player.setOnErrorListener { _, a, b -> falhou(minha, IOException("player $a, $b")); true }
            // o arquivo pode ter sido apagado: sem fechar aqui, cada tentativa deixaria a placa de vídeo e o player presos
            try { player.setDataSource(ctx, Uri.parse(u)); player.prepareAsync() } catch (e: Exception) { close(); throw e }
            fio.postDelayed({ if (sessao === this && !desenhou) falhou(minha, IOException("nenhuma imagem em ${ESPERA / 1000} s")) }, ESPERA)
        }

        private fun quandoPronto(f: () -> Unit) { if (pronto) f() else pendente = f }

        fun tocar(v: Video, som: Boolean) = quandoPronto {
            val mesmo = trecho?.inicio == v.inicio && player.currentPosition in v.inicio until v.fim
            trecho = v
            val volume = if (som) 1f else 0f; player.setVolume(volume, volume)
            depois = -1
            if (!mesmo) buscar(v.inicio)
            querTocar = true; player.start()
        }

        fun mostrar(ms: Long) = quandoPronto { trecho = null; querTocar = false; if (player.isPlaying) player.pause(); buscar(ms) }

        /** Uma busca por vez: enquanto o dedo anda, só a última posição interessa. */
        private fun buscar(ms: Long) { if (buscando) depois = ms else { buscando = true; player.seekTo(ms, MediaPlayer.SEEK_CLOSEST) } }

        fun pausar() = quandoPronto { querTocar = false; if (player.isPlaying) player.pause() }

        private fun desenhar() {
            if (sessao !== this) return
            textura.updateTexImage()
            val agora = if (pronto) player.currentPosition.toLong() else 0L
            trecho?.let { if (player.isPlaying && !buscando && agora >= it.fim) buscar(it.inicio) }
            try { vidro.simples(textura, lw, lh, cor); vidro.entregar(textura.timestamp) } catch (e: Exception) { falhou(minha, e); return }
            val i = leitor.acquireLatestImage() ?: return
            val b = i.hardwareBuffer?.let { h -> Bitmap.wrapHardwareBuffer(h, ColorSpace.get(ColorSpace.Named.SRGB)).also { h.close() } }
            usadas.addLast(i)
            // a tela ainda pode estar desenhando o quadro anterior, então ele só é devolvido depois
            while (usadas.size > 2) usadas.removeFirst().close()
            if (b != null) desenhou = true
            if (b != null) principal.post { if (minha == vez) { quadro = b; if (tocando) posicao = agora; aoMudar() } }
        }

        fun close() {
            runCatching { player.release() }
            saida.release(); textura.release(); vidro.close()
            usadas.forEach { it.close() }; leitor.close()
        }
    }

    private companion object { const val LADO = 1280f; const val ESPERA = 15_000L }
}
