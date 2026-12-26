package com.russo.tripti

import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.media.Image
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.Surface
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Montador
import com.russo.tripti.core.Redutor
import com.russo.tripti.core.TabelaDeCor
import java.io.Closeable
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** Como as cores do vídeo estão guardadas. HDR precisa virar SDR para casar com as fotos e não sair lavado. */
enum class CorDoVideo { SDR, HLG, PQ }

/**
 * Desenha quadros de vídeo em uma superfície, usando a placa de vídeo. Tudo na mesma thread.
 *
 * A redução é a mesma das fotos: Lanczos 3 em luz linear, primeiro na largura e depois na altura.
 */
class Vidro(saida: Surface) : Closeable {
    private val tela = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val contexto: android.opengl.EGLContext
    private val alvo: android.opengl.EGLSurface
    private val programas = HashMap<String, Programa>()
    private val camadas = ArrayList<Int>()
    private val flutuante: Boolean

    /** Onde o vídeo deve chegar na prévia e na [Prova]. */
    val textura: Int
    /** Correções medidas pela [Prova], por coluna. Nulas quando o aparelho não erra. */
    var aoGravar: FloatArray? = null
    var aoTocar: FloatArray? = null
    private val st = FloatArray(16)
    private val m = FloatArray(16)

    init {
        val v = IntArray(2)
        exige(EGL14.eglInitialize(tela, v, 0, v, 1), "EGL")
        val configs = arrayOfNulls<EGLConfig>(1)
        val pedido = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE,
        )
        exige(EGL14.eglChooseConfig(tela, pedido, 0, configs, 0, 1, v, 0) && v[0] > 0, "configuração")
        contexto = EGL14.eglCreateContext(tela, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        exige(contexto != EGL14.EGL_NO_CONTEXT, "contexto")
        alvo = EGL14.eglCreateWindowSurface(tela, configs[0], saida, intArrayOf(EGL14.EGL_NONE), 0)
        exige(alvo != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(tela, alvo, alvo, contexto), "superfície")
        val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
        flutuante = "GL_EXT_color_buffer_float" in ext || "GL_EXT_color_buffer_half_float" in ext
        textura = novaTextura(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_LINEAR)
        GLES30.glDisable(GLES30.GL_DITHER)
    }

    private fun exige(ok: Boolean, oque: String) { if (!ok) throw IOException("A placa de vídeo recusou: $oque (${EGL14.eglGetError()})") }

    private fun novaTextura(tipo: Int, filtro: Int): Int {
        val t = IntArray(1); GLES30.glGenTextures(1, t, 0)
        GLES30.glBindTexture(tipo, t[0])
        GLES30.glTexParameteri(tipo, GLES30.GL_TEXTURE_MIN_FILTER, filtro); GLES30.glTexParameteri(tipo, GLES30.GL_TEXTURE_MAG_FILTER, filtro)
        GLES30.glTexParameteri(tipo, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE); GLES30.glTexParameteri(tipo, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return t[0]
    }

    private fun textura(b: Bitmap) = novaTextura(GLES30.GL_TEXTURE_2D, GLES30.GL_NEAREST).also { GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, b, 0) }

    /** O que fica parado, de trás para a frente: a primeira camada fica atrás do primeiro vídeo, e cada uma das outras, na frente do vídeo de mesma ordem. */
    fun camadas(l: List<Bitmap>) { l.mapTo(camadas) { textura(it) } }

    private fun programa(nome: String, fragmento: String) = programas.getOrPut(nome) { Programa(fragmento) }

    /** Um slide completo: a camada de trás e, para cada vídeo, o último quadro que ele recebeu e a camada que fica na frente dele. */
    fun slide(videos: List<Fonte>, altura: Int) {
        val destino = if (aoGravar == null) 0 else folha(altura)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, destino)
        GLES30.glViewport(0, 0, LARGURA, altura); GLES30.glDisable(GLES30.GL_BLEND)
        programa("camada", CAMADA_FS).usar { textura("t", camadas[0]); f("alt", altura.toDouble()) }
        videos.forEachIndexed { k, v ->
            v.desenhar(altura)
            GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            programa("camada", CAMADA_FS).usar { textura("t", camadas[k + 1]); f("alt", altura.toDouble()) }
            GLES30.glDisable(GLES30.GL_BLEND)
        }
        aoGravar?.let { a ->
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            programa("ajuste", AJUSTE_FS).usar { textura("t", folha); m3("ajuste", a) }
        }
        conferir()
    }

    private var folha = 0
    private var quadroDaFolha = 0

    /** Slide inteiro fora da tela, para corrigir a cor de tudo antes de gravar. */
    private fun folha(altura: Int): Int {
        if (folha == 0) {
            folha = novaTextura(GLES30.GL_TEXTURE_2D, GLES30.GL_NEAREST); GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, LARGURA, altura)
            val f = IntArray(1); GLES30.glGenFramebuffers(1, f, 0); quadroDaFolha = f[0]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, quadroDaFolha)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, folha, 0)
        }
        return quadroDaFolha
    }

    private var copia: ByteBuffer? = null

    /** Um dos vídeos do slide, no lugar [l]. Guarda o último quadro já com a largura final, porque os vídeos não trocam de quadro todos ao mesmo tempo. */
    inner class Fonte(private val l: Montador.Lugar, private val giro: Int) {
        /** Onde este vídeo chega quando a conversão é do aparelho. */
        val textura = novaTextura(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_LINEAR)
        private val q = l.destino; private val r = l.recorte
        private val fy = max(1.0, r.h / q.h)
        // a primeira passada só faz as linhas que a segunda vai usar
        private val l0 = max(0, floor(r.y - 3 * fy).toInt() - 1); private val linhas = min(l.altura, ceil(r.y + r.h + 3 * fy).toInt() + 1) - l0
        // tudo criado antes de desenhar: uma textura nova no meio do desenho tomaria o lugar da imagem
        private val pesosX = pesos(r.x, r.w, q.w, l.largura); private val pesosY = pesos(r.y - l0, r.h, q.h, linhas)
        private val meio = novaTextura(GLES30.GL_TEXTURE_2D, GLES30.GL_NEAREST)
        private val quadroDoMeio: Int

        init {
            // sem ponto flutuante, o formato sRGB guarda luz linear com precisão parecida com a do olho
            GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, if (flutuante) GLES30.GL_RGBA16F else GLES30.GL_SRGB8_ALPHA8, q.w, linhas)
            val f = IntArray(1); GLES30.glGenFramebuffers(1, f, 0); quadroDoMeio = f[0]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, quadroDoMeio)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, meio, 0)
            val e = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
            if (e != GLES30.GL_FRAMEBUFFER_COMPLETE) throw IOException("A placa de vídeo recusou o tamanho ${q.w} x $linhas ($e)")
        }

        private val planos = IntArray(3)
        private val larguraDoPlano = IntArray(3)
        private val passoDoPlano = IntArray(3)
        private var tamanhoDosPlanos = 0 to 0
        private val rgb = FloatArray(9)
        private val zero = FloatArray(3)
        /** Como juntar os dois bytes de cada número. Em 8 bits só há um. */
        private var baixo = 1f; private var alto = 0f

        /**
         * Recebe um quadro como o decodificador entregou, sem conversão de cor: a luminosidade inteira e as duas cores pela metade.
         * A conversão é feita aqui, com a tabela que o arquivo declara, e por isso sai igual em qualquer aparelho.
         * Em 10 bits (P010), cada número ocupa dois bytes: o alto vale tanto quanto o de 8 bits, e o baixo são as frações dele.
         */
        fun pixels(img: Image, tabela: TabelaDeCor, cheio: Boolean) {
            val c = img.cropRect; val w = c.width(); val h = c.height()
            val p = img.planes; val largo = if (img.format == ImageFormat.YCBCR_P010) 2 else 1
            if (largo == 1) { baixo = 1f; alto = 0f } else { alto = if (cheio) 65280f / 65472f else 1f; baixo = alto / 256f }
            if (tamanhoDosPlanos != w to h) { if (planos[0] != 0) GLES30.glDeleteTextures(3, planos, 0); planos.fill(0); tamanhoDosPlanos = w to h }
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            for (k in 0..2) {
                val d = if (k == 0) 1 else 2; val ph = (h + d - 1) / d
                val passo = p[k].pixelStride; val linha = p[k].rowStride
                if (passo != largo && passo != 2 * largo || linha % passo != 0) throw SemPixels()
                // a textura tem a largura da memória, com a sobra no fim de cada linha; o filtro só lê a parte que vale
                val largura = linha / passo
                if (planos[k] == 0) {
                    planos[k] = novaTextura(GLES30.GL_TEXTURE_2D, if (k == 0) GLES30.GL_NEAREST else GLES30.GL_LINEAR); larguraDoPlano[k] = largura; passoDoPlano[k] = passo
                    GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, when (passo) { 1 -> GLES30.GL_R8; 2 -> GLES30.GL_RG8; else -> GLES30.GL_RGBA8 }, largura, ph)
                } else GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, planos[k])
                if (larguraDoPlano[k] != largura || passoDoPlano[k] != passo) throw SemPixels()
                val b = p[k].buffer.duplicate(); val ini = c.top / d * linha + c.left / d * passo; val total = linha * ph
                b.position(ini)
                // sempre por uma cópia: a memória do decodificador pode ser de um tipo que a placa não lê, e a última linha costuma vir incompleta
                val u = copia?.takeIf { it.capacity() >= total } ?: ByteBuffer.allocateDirect(total).also { copia = it }
                u.clear(); if (b.remaining() > total) b.limit(ini + total); u.put(b); u.clear()
                GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, largura, ph, when (passo) { 1 -> GLES30.GL_RED; 2 -> GLES30.GL_RG; else -> GLES30.GL_RGBA }, GLES30.GL_UNSIGNED_BYTE, u)
            }
            val a = tabela.matriz(cheio); for (i in 0..8) rgb[i] = a[i % 3 * 3 + i / 3].toFloat()
            val z = tabela.zero(cheio); for (i in 0..2) zero[i] = z[i].toFloat()
            conferir()
        }

        /** Leva o quadro recém-chegado para a largura final. Sem [quadro], vale o que [pixels] recebeu. */
        fun reduzir(quadro: SurfaceTexture?, cor: CorDoVideo) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, quadroDoMeio)
            GLES30.glViewport(0, 0, q.w, linhas); GLES30.glDisable(GLES30.GL_BLEND)
            if (quadro != null) {
                quadro.getTransformMatrix(st); preparar(l.largura, l.altura, giro)
                programa("largura-pronta", LARGURA_FS(LER_PRONTO)).usar { externa("video", textura); largura(cor) }
            } else {
                Matrix.multiplyMM(m, 0, giros.getValue(0), 0, giros.getValue(giro), 0)
                programa("largura-pixels", LARGURA_FS(LER_PIXELS)).usar { planos(); largura(cor) }
            }
            conferir()
        }

        private fun Programa.largura(cor: CorDoVideo) {
            matriz("m", m); v2("tam", l.largura.toFloat(), l.altura.toFloat()); textura("pesos", pesosX); f("linha0", l0.toDouble()); i("cor", cor.ordinal)
        }

        private fun Programa.planos() {
            textura("py", planos[0]); textura("pu", planos[1]); textura("pv", planos[2])
            m3("rgb", rgb); v3("zero", zero); v2("junta", baixo, alto); v2("cod", tamanhoDosPlanos.first.toFloat(), tamanhoDosPlanos.second.toFloat())
        }

        /** Segunda passada, na altura final e no lugar certo do slide. */
        fun desenhar(altura: Int) {
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST); GLES30.glScissor(q.x, altura - q.y - q.h, q.w, q.h)
            programa("altura", ALTURA_FS).usar { textura("meio", meio); f("alt", altura.toDouble()); v2("canto", q.x.toFloat(), q.y.toFloat()); textura("pesos", pesosY) }
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        }
    }

    class SemPixels(causa: Exception? = null) : IOException("O decodificador não deu acesso aos pixels", causa)

    /** O último quadro de [v], que ocupa [w] x [h], como imagem. */
    fun foto(v: Fonte, w: Int, h: Int): Bitmap {
        val b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        foraDaTela(w, h) {
            GLES30.glViewport(0, 0, w, h); GLES30.glDisable(GLES30.GL_BLEND)
            v.desenhar(h)
            GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, b)
        }
        // a leitura começa pela linha de baixo
        val linha = w * 4; val de = ByteArray(linha); val para = ByteArray(linha)
        for (y in 0 until h / 2) {
            val a = y * linha; val z = (h - 1 - y) * linha
            b.position(a); b.get(de); b.position(z); b.get(para); b.position(a); b.put(para); b.position(z); b.put(de)
        }
        b.rewind()
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(b) }
    }

    /** Desenha e lê em uma textura de [w] x [h], sem passar pela superfície de saída. */
    private fun foraDaTela(w: Int, h: Int, acao: () -> Unit) {
        val t = novaTextura(GLES30.GL_TEXTURE_2D, GLES30.GL_NEAREST); val f = IntArray(1)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, w, h)
        GLES30.glGenFramebuffers(1, f, 0); GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, f[0])
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, t, 0)
        acao()
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0); GLES30.glDeleteFramebuffers(1, f, 0); GLES30.glDeleteTextures(1, intArrayOf(t), 0)
        conferir()
    }

    /** Uma imagem parada, para a [Prova]. */
    fun imagem(b: Bitmap) {
        if (camadas.isEmpty()) camadas(listOf(b))
        GLES30.glViewport(0, 0, b.width, b.height); GLES30.glDisable(GLES30.GL_BLEND)
        programa("camada", CAMADA_FS).usar { textura("t", camadas[0]); f("alt", b.height.toDouble()) }
        conferir()
    }

    private fun preparar(l: Int, a: Int, giro: Int) {
        val (cw, ch) = if (giro % 180 == 0) l to a else a to l
        semMargem(st, 0, 12, cw); semMargem(st, 5, 13, ch)
        Matrix.multiplyMM(m, 0, st, 0, giros.getValue(giro), 0)
    }

    /** Cores que a placa de vídeo entrega em uma grade de [n] x [n] pontos do quadro, com o vídeo como foi gravado. */
    fun amostra(quadro: SurfaceTexture, n: Int): IntArray {
        val b = ByteBuffer.allocateDirect(n * n * 4).order(ByteOrder.nativeOrder())
        foraDaTela(n, n) { simples(quadro, n, n, CorDoVideo.SDR); GLES30.glReadPixels(0, 0, n, n, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, b) }
        return IntArray(n * n) { i -> val j = ((n - 1 - i / n) * n + i % n) * 4; // a leitura começa pela linha de baixo
             (b[j].toInt() and 255 shl 16) or (b[j + 1].toInt() and 255 shl 8) or (b[j + 2].toInt() and 255) }
    }

    /** O vídeo sozinho em [w] x [h], para a prévia. O giro já vem na matriz, porque quem toca é o MediaPlayer. */
    fun simples(quadro: SurfaceTexture, w: Int, h: Int, cor: CorDoVideo) {
        quadro.getTransformMatrix(st)
        Matrix.multiplyMM(m, 0, st, 0, giros.getValue(0), 0)
        GLES30.glViewport(0, 0, w, h); GLES30.glDisable(GLES30.GL_BLEND)
        programa("simples", SIMPLES_FS).usar { externa("video", textura); matriz("m", m); v2("tam", w.toFloat(), h.toFloat()); i("cor", cor.ordinal); m3("acerto", aoTocar ?: NENHUM) }
        conferir()
    }

    /** Pesos do filtro em uma textura, calculados uma vez por vídeo: em cada linha, o primeiro pixel lido, quantos são e os pesos. */
    private fun pesos(ini: Double, tam: Double, saida: Int, limite: Int): Int {
        val p = Redutor.Pesos(ini, tam, saida, limite); val w = p.passo + 2
        val b = ByteBuffer.allocateDirect(w * saida * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in 0 until saida) { b.put(p.inicio[i].toFloat()); b.put(p.qtd[i].toFloat()); b.put(p.peso, i * p.passo, p.passo) }
        b.rewind()
        return novaTextura(GLES30.GL_TEXTURE_2D, GLES30.GL_NEAREST).also { GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R32F, w, saida, 0, GLES30.GL_RED, GLES30.GL_FLOAT, b) }
    }

    fun entregar(ns: Long) {
        EGLExt.eglPresentationTimeANDROID(tela, alvo, ns)
        exige(EGL14.eglSwapBuffers(tela, alvo), "entrega do quadro")
    }

    private fun conferir() { val e = GLES30.glGetError(); if (e != GLES30.GL_NO_ERROR) throw IOException("Erro da placa de vídeo: $e") }

    /**
     * O Android encolhe a área lida em um pixel de cada lado quando o quadro tem sobra. Aqui, cada leitura cai no centro
     * exato de um pixel, então essa folga só deslocaria a imagem. Se der para descobrir o tamanho real, ela é desfeita.
     */
    private fun semMargem(t: FloatArray, escala: Int, desvio: Int, visivel: Int) {
        val s = abs(t[escala]).toDouble()
        if (s >= 1 || s < 0.5) return
        for (folga in doubleArrayOf(1.0, 0.5)) {
            val total = (visivel - 2 * folga) / s; val certo = total.roundToLong()
            if (abs(total - certo) > 0.02 || certo % 2 != 0L || certo < visivel) continue
            val sinal = if (t[escala] < 0) -1 else 1
            t[escala] = (sinal * visivel.toDouble() / certo).toFloat(); t[desvio] -= (sinal * folga / certo).toFloat()
            return
        }
    }

    override fun close() {
        EGL14.eglMakeCurrent(tela, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(tela, alvo); EGL14.eglDestroyContext(tela, contexto); EGL14.eglReleaseThread()
    }

    private class Programa(fragmento: String) {
        private val id = GLES30.glCreateProgram()
        private val lugares = HashMap<String, Int>()
        private var unidade = 0

        init {
            for ((tipo, fonte) in listOf(GLES30.GL_VERTEX_SHADER to VERTICES, GLES30.GL_FRAGMENT_SHADER to fragmento)) {
                val s = GLES30.glCreateShader(tipo); GLES30.glShaderSource(s, fonte); GLES30.glCompileShader(s)
                val ok = IntArray(1); GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
                if (ok[0] == 0) throw IOException("Filtro de vídeo: ${GLES30.glGetShaderInfoLog(s)}")
                GLES30.glAttachShader(id, s); GLES30.glDeleteShader(s)
            }
            GLES30.glLinkProgram(id)
            val ok = IntArray(1); GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0)
            if (ok[0] == 0) throw IOException("Filtro de vídeo: ${GLES30.glGetProgramInfoLog(id)}")
        }

        private fun lugar(n: String) = lugares.getOrPut(n) { GLES30.glGetUniformLocation(id, n) }
        fun f(n: String, v: Double) = GLES30.glUniform1f(lugar(n), v.toFloat())
        fun i(n: String, v: Int) = GLES30.glUniform1i(lugar(n), v)
        fun v2(n: String, a: Float, b: Float) = GLES30.glUniform2f(lugar(n), a, b)
        fun matriz(n: String, v: FloatArray) = GLES30.glUniformMatrix4fv(lugar(n), 1, false, v, 0)
        fun v3(n: String, v: FloatArray) = GLES30.glUniform3fv(lugar(n), 1, v, 0)
        fun m3(n: String, v: FloatArray) = GLES30.glUniformMatrix3fv(lugar(n), 1, false, v, 0)
        fun textura(n: String, t: Int) = ligar(n, GLES30.GL_TEXTURE_2D, t)
        fun externa(n: String, t: Int) = ligar(n, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t)
        private fun ligar(n: String, tipo: Int, t: Int) { GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unidade); GLES30.glBindTexture(tipo, t); i(n, unidade++) }

        fun usar(valores: Programa.() -> Unit) {
            GLES30.glUseProgram(id); unidade = 0; valores()
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }
    }

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
        val NENHUM = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

        /** Do vídeo em pé, contado do canto de cima, para o quadro como foi gravado, contado do canto de baixo. Matrizes por coluna. */
        fun giro(ux: Float, uy: Float, vx: Float, vy: Float, dx: Float, dy: Float) = floatArrayOf(ux, uy, 0f, 0f, vx, vy, 0f, 0f, 0f, 0f, 1f, 0f, dx, dy, 0f, 1f)
        val giros = mapOf(
            0 to giro(1f, 0f, 0f, -1f, 0f, 1f), 90 to giro(0f, 1f, 1f, 0f, 0f, 0f),
            180 to giro(-1f, 0f, 0f, 1f, 1f, 0f), 270 to giro(0f, -1f, -1f, 0f, 1f, 1f),
        )

        const val VERTICES = """#version 300 es
void main() { gl_Position = vec4(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0, 0.0, 1.0); }"""

        const val CABECALHO = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
precision highp int;
precision highp samplerExternalOES;
out vec4 saida;
"""

        /** HDR: volta para a luz da cena, leva o branco comum (203 nits) para o branco da tela e comprime só o que passa dele. */
        const val CORES = """
vec3 paraSrgb(vec3 c) { c = clamp(c, 0.0, 1.0); return mix(1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, c * 12.92, lessThanEqual(c, vec3(0.0031308))); }
vec3 paraLinear(vec3 c, int cor) {
  if (cor == 0) return mix(pow((c + 0.055) / 1.055, vec3(2.4)), c / 12.92, lessThanEqual(c, vec3(0.04045)));
  c = clamp(c, 0.0, 1.0);
  vec3 l;
  if (cor == 1) {
    l = mix((exp((c - 0.55991073) / 0.17883277) + 0.28466892) / 12.0, c * c / 3.0, lessThanEqual(c, vec3(0.5)));
    l *= pow(max(dot(l, vec3(0.2627, 0.6780, 0.0593)), 1e-6), 0.2) * 1000.0 / 203.0;
  } else {
    vec3 p = pow(c, vec3(1.0 / 78.84375));
    l = pow(max(p - 0.8359375, 0.0) / (18.8515625 - 18.6875 * p), vec3(1.0 / 0.1593017578125)) * 10000.0 / 203.0;
  }
  const float joelho = 0.7;
  float topo = max(l.r, max(l.g, l.b));
  if (topo > joelho) { float e = (topo - joelho) / (1.0 - joelho); l *= (joelho + (1.0 - joelho) * e / (1.0 + e)) / topo; }
  return clamp(mat3(1.6605, -0.1246, -0.0182, -0.5876, 1.1329, -0.1006, -0.0728, -0.0083, 1.1187) * l, 0.0, 1.0);
}
"""

        /** Cor já convertida pelo aparelho. */
        const val LER_PRONTO = """
uniform samplerExternalOES video;
vec3 ler(vec2 p) { return texture(video, p).rgb; }
"""

        /** Cor convertida aqui. Nos vídeos, cada ponto de cor fica junto da coluna par da luminosidade e entre duas linhas. */
        const val LER_PIXELS = """
uniform highp sampler2D py, pu, pv;
uniform mat3 rgb;
uniform vec3 zero;
uniform vec2 cod;
uniform vec2 junta;
vec3 ler(vec2 p) {
  vec2 c = min(p * cod * 0.5 + vec2(0.25, 0.0), ceil(cod * 0.5) - 0.5);
  vec3 v = vec3(dot(texelFetch(py, ivec2(p * cod), 0).rg, junta), dot(texture(pu, c / vec2(textureSize(pu, 0))).rg, junta), dot(texture(pv, c / vec2(textureSize(pv, 0))).rg, junta));
  return clamp(rgb * (v - zero), 0.0, 1.0);
}
"""

        fun LARGURA_FS(ler: String) = CABECALHO + CORES + ler + """
uniform mat4 m;
uniform vec2 tam;
uniform highp sampler2D pesos;
uniform float linha0;
uniform int cor;
void main() {
  int i = int(gl_FragCoord.x), a = int(texelFetch(pesos, ivec2(0, i), 0).r), n = int(texelFetch(pesos, ivec2(1, i), 0).r);
  float y = (linha0 + gl_FragCoord.y) / tam.y;
  vec3 s = vec3(0.0);
  for (int k = 0; k < n; k++)
    s += texelFetch(pesos, ivec2(k + 2, i), 0).r * paraLinear(ler((m * vec4((float(a + k) + 0.5) / tam.x, y, 0.0, 1.0)).xy), cor);
  saida = vec4(s, 1.0);
}"""

        const val AJUSTE_FS = CABECALHO + """
uniform highp sampler2D t;
uniform mat3 ajuste;
void main() { saida = vec4(clamp(ajuste * texelFetch(t, ivec2(gl_FragCoord.xy), 0).rgb, 0.0, 1.0), 1.0); }"""

        const val ALTURA_FS = CABECALHO + CORES + """
uniform highp sampler2D meio;
uniform highp sampler2D pesos;
uniform float alt;
uniform vec2 canto;
void main() {
  int x = int(gl_FragCoord.x - canto.x), i = int(alt - gl_FragCoord.y - canto.y);
  int a = int(texelFetch(pesos, ivec2(0, i), 0).r), n = int(texelFetch(pesos, ivec2(1, i), 0).r);
  vec3 s = vec3(0.0);
  for (int k = 0; k < n; k++) s += texelFetch(pesos, ivec2(k + 2, i), 0).r * texelFetch(meio, ivec2(x, a + k), 0).rgb;
  saida = vec4(paraSrgb(s), 1.0);
}"""

        const val CAMADA_FS = CABECALHO + """
uniform highp sampler2D t;
uniform float alt;
void main() { saida = texelFetch(t, ivec2(int(gl_FragCoord.x), int(alt - gl_FragCoord.y)), 0); }"""

        const val SIMPLES_FS = CABECALHO + CORES + """
uniform samplerExternalOES video;
uniform mat4 m;
uniform vec2 tam;
uniform int cor;
uniform mat3 acerto;
void main() {
  vec3 c = clamp(acerto * texture(video, (m * vec4(gl_FragCoord.x / tam.x, 1.0 - gl_FragCoord.y / tam.y, 0.0, 1.0)).xy).rgb, 0.0, 1.0);
  saida = vec4(cor == 0 ? c : paraSrgb(paraLinear(c, cor)), 1.0);
}"""
    }
}
