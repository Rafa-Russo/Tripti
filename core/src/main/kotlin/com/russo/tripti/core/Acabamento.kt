package com.russo.tripti.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Sombra e fita adesiva de uma foto ou vídeo por cima. As duas passam um pouco da área da foto, inclusive para o slide vizinho. */
object Acabamento {
    /** Escuro da sombra, de dentro para fora, em passos iguais. A curva é suave nas duas pontas, para não aparecer onde ela começa. */
    val SOMBRA = IntArray(9) { i -> val t = 1 - i / 8.0; Math.round(0.40 * t * t * (3 - 2 * t) * 255).toInt() shl 24 }

    private const val FITA = 0xD9EADBA9.toInt()
    private const val FITA_CLARA = 0x40FFFFFF
    private const val FITA_SOMBRA = 0x2E000000

    private fun raio(q: Ret) = (minOf(q.w, q.h) * 0.055f).coerceIn(9f, 40f)
    private fun comprimento(q: Ret) = (q.w * 0.36f).coerceIn(70f, 280f)

    /** Quanto o acabamento passa da borda da foto, para cada lado. */
    fun sobra(s: Solta, q: Ret): Int = maxOf(if (s.sombra) Math.ceil(raio(q) * 1.6).toInt() else 0, if (s.fita) Math.ceil(comprimento(q) * 0.24).toInt() else 0)

    /** Antes da foto: sombra e borda. */
    fun atras(p: Pincel, s: Solta, q: Ret) {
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
