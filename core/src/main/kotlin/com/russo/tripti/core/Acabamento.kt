package com.russo.tripti.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Sombra e fita adesiva de uma foto ou vídeo por cima. As duas passam um pouco da área da foto, inclusive para o slide vizinho. */
object Acabamento {
    /** Pixels do canto da sombra, em [SOMBRA]. */
    const val CANTO = 64
    const val LADO = 2 * CANTO + 4

    /**
     * A sombra inteira em uma imagem pequena: quatro cantos de [CANTO] pixels e, no meio, uma faixa que se repete e pode ser esticada.
     * Vai como imagem, e não como degradê, porque o degradê de vários tons derrubou a placa de vídeo do Android emulado (27/12/2026).
     */
    val SOMBRA: IntArray by lazy {
        fun fora(i: Int) = maxOf(CANTO - i - 0.5, i + 0.5 - (LADO - CANTO), 0.0)
        IntArray(LADO * LADO) { n ->
            val t = (1 - hypot(fora(n % LADO), fora(n / LADO)) / CANTO).coerceAtLeast(0.0)
            Math.round(0.40 * t * t * (3 - 2 * t) * 255).toInt() shl 24
        }
    }

    /** Pedaços de [SOMBRA] e onde cada um vai: quatro números de origem e quatro de destino. O miolo fica de fora, porque a foto o cobre. */
    fun pedacos(x: Float, y: Float, w: Float, h: Float, raio: Float): List<Pair<IntArray, FloatArray>> {
        val a = intArrayOf(0, CANTO, LADO - CANTO, LADO)
        val xs = floatArrayOf(x - raio, x + raio, x + w - raio, x + w + raio); val ys = floatArrayOf(y - raio, y + raio, y + h - raio, y + h + raio)
        return (0..8).filter { it != 4 }.map { n -> val c = n % 3; val l = n / 3; intArrayOf(a[c], a[l], a[c + 1], a[l + 1]) to floatArrayOf(xs[c], ys[l], xs[c + 1], ys[l + 1]) }
    }

    private const val FITA = 0xD9EADBA9.toInt()
    private const val FITA_CLARA = 0x40FFFFFF
    private const val FITA_SOMBRA = 0x2E000000

    private fun raio(q: Ret) = (minOf(q.w, q.h) * 0.055f).coerceIn(9f, 40f)
    private fun comprimento(q: Ret) = (q.w * 0.36f).coerceIn(70f, 280f)

    /** Quanto o acabamento passa da borda da foto, para cada lado. */
    fun sobra(s: Solta, q: Ret): Int = maxOf(if (s.sombra) Math.ceil(raio(q) * 1.6).toInt() else 0, if (s.fita) Math.ceil(comprimento(q) * 0.24).toInt() else 0)

    /** Antes da foto: sombra e borda, ou o papel rasgado. */
    fun atras(p: Pincel, s: Solta, q: Ret) {
        if (s.comRasgo) return Rasgo.desenhar(p, s, q, raio(q))
        val m = Layout.borda(s)
        if (s.sombra) { val r = raio(q); p.sombra((q.x - m).toFloat(), q.y - m + r * 0.55f, (q.w + 2 * m).toFloat(), (q.h + 2 * m).toFloat(), r) }
        Cartoes.borda(p, s, q)
    }

    /** Depois da foto: a fita, presa no meio da borda de cima e um pouco torta, sempre do mesmo jeito para a mesma foto. */
    fun naFrente(p: Pincel, s: Solta, q: Ret) {
        if (!s.fita) return
        val w = comprimento(q); val h = w * 0.31f
        val a = doubleArrayOf(-4.0, 2.5, -2.0, 5.0, -5.5, 3.5)[(s.id % 6).toInt()] * PI / 180; val c = cos(a).toFloat(); val k = sin(a).toFloat()
        val cx = q.x + q.w / 2f; val cy = q.y - Layout.borda(s) + h * 0.08f
        fun girar(xy: FloatArray, dy: Float = 0f) = FloatArray(xy.size) { i -> val x = xy[i and 1.inv()]; val y = xy[i or 1]; if (i % 2 == 0) cx + x * c - y * k else cy + x * k + y * c + dy }
        // as pontas são serrilhadas, como as de uma fita cortada no suporte
        val dentes = 6; val d = h / dentes; val l = ArrayList<Float>()
        for (i in 0..2 * dentes) { l += w / 2 - (if (i % 2 == 0) 0f else d * 0.55f); l += -h / 2 + i * d / 2 }
        for (i in 2 * dentes downTo 0) { l += -w / 2 + (if (i % 2 == 0) 0f else d * 0.55f); l += -h / 2 + i * d / 2 }
        val fita = l.toFloatArray()
        p.poligono(girar(fita, h * 0.06f), FITA_SOMBRA)
        p.poligono(girar(fita), FITA)
        val faixa = h * 0.14f; val x = w / 2 - d
        p.poligono(girar(floatArrayOf(-x, -h * 0.30f, x, -h * 0.30f, x, -h * 0.30f + faixa, -x, -h * 0.30f + faixa)), FITA_CLARA)
    }
}
