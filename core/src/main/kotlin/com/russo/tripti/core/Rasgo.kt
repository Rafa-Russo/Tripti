package com.russo.tripti.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Papel rasgado em volta de uma foto por cima. O rasgo fica só no papel: a foto entra depois, inteira, por cima do miolo dele.
 * O contorno sai do número da foto, então é o mesmo na prévia e no arquivo, e cresce junto quando ela muda de tamanho.
 */
object Rasgo {
    /** Borda branca de fibras, na beira do rasgo, e o papel, um pouco mais escuro, por dentro dela. */
    private const val FIBRA = 0xFFFFFFFF.toInt()
    private const val DEGRAU = 0x1F3A2E1E
    private const val PAPEL = 0xFFF4F0E8.toInt()
    /** Sombra que repete o contorno: quanto desce, em partes do alcance, e a força. São fracas e somam, para não deixar degrau. */
    private val JUNTO = listOf(0.34f to 0x0D000000, 0.25f to 0x0F000000, 0.17f to 0x11000000, 0.09f to 0x14000000)

    /** Contornos contados a partir do centro da foto, em x e y alternados: a beira do rasgo e onde a fibra termina. */
    class Contorno(val beira: FloatArray, val papel: FloatArray)

    /** Quanto o papel passa da foto, no ponto em que passa mais. */
    fun margem(w: Double, h: Double) = (min(w, h) * 0.075).toInt().coerceIn(14, 84)

    private data class Chave(val id: Long, val w: Int, val h: Int)
    private val prontos = object : LinkedHashMap<Chave, Contorno>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Chave, Contorno>) = size > 32
    }

    /** Calculado uma vez por foto e tamanho. A prévia e a exportação podem pedir ao mesmo tempo. */
    fun contorno(id: Long, w: Int, h: Int): Contorno = synchronized(prontos) { prontos.getOrPut(Chave(id, w, h)) { calcular(id, w, h) } }

    private fun sorte(semente: Long, i: Int): Double {
        var z = semente * -0x61c8864680b583ebL + i * -0x4b47d0c5e3b1a7b5L
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L; z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return ((z xor (z ushr 31)) ushr 11) / (1L shl 53).toDouble()
    }

    /** Sobe e desce sem salto, uma vez a cada [passo] pontos mais ou menos, e fecha a volta de [total] pontos sem emenda. De 0 a 1. */
    private fun onda(semente: Long, i: Int, passo: Int, total: Int): Double {
        val n = maxOf(1, total / passo); val x = i * n / total.toDouble(); val k = floor(x).toInt(); val t = x - k; val s = t * t * (3 - 2 * t)
        return sorte(semente, k % n) * (1 - s) + sorte(semente, (k + 1) % n) * s
    }

    private fun calcular(id: Long, w: Int, h: Int): Contorno {
        val m = margem(w.toDouble(), h.toDouble()); val passo = min(w, h) / 170.0
        val nx = (w / passo).roundToInt().coerceIn(8, 1200); val ny = (h / passo).roundToInt().coerceIn(8, 1200); val canto = 8
        val total = 2 * (nx + ny) + 4 * canto
        val beira = ArrayList<Float>(total * 3); val papel = ArrayList<Float>(total * 2)
        var i = 0
        /** Um ponto do contorno: [x] e [y] na beira da foto e [a], a direção para fora. */
        fun ponto(x: Double, y: Double, a: Double) {
            val c = cos(a); val k = sin(a)
            val fora = 0.36 + 0.30 * onda(id * 4, i, 52, total) + 0.16 * onda(id * 4 + 1, i, 13, total) + 0.05 * onda(id * 4 + 1, i, 4, total) + 0.05 * sorte(id * 4 + 2, i)
            val dentro = fora - 0.10 - 0.24 * onda(id * 4 + 3, i, 19, total) - 0.04 * sorte(id * 4 + 3, -i - 1)
            fun por(l: ArrayList<Float>, d: Double, lado: Double = 0.0) { l += (x + c * d * m - k * lado).toFloat(); l += (y + k * d * m + c * lado).toFloat() }
            por(beira, fora)
            // de vez em quando uma fibra solta, curta e torta, sai da beira
            if (sorte(id * 4 + 2, -i - 1) < 0.12) {
                val z = sorte(id * 4, -i - 1)
                por(beira, fora, passo * 0.2); por(beira, min(1.0, fora + 0.03 + 0.07 * z), passo * (sorte(id * 4 + 1, -i - 1) * 5 - 2)); por(beira, fora, passo * 0.6)
            }
            por(papel, maxOf(0.08, dentro)); i++
        }
        val a = w / 2.0; val b = h / 2.0
        for (k in 0 until nx) ponto(-a + w * k / nx.toDouble(), -b, -PI / 2)
        for (k in 0 until canto) ponto(a, -b, -PI / 2 + PI / 2 * k / canto)
        for (k in 0 until ny) ponto(a, -b + h * k / ny.toDouble(), 0.0)
        for (k in 0 until canto) ponto(a, b, PI / 2 * k / canto)
        for (k in 0 until nx) ponto(a - w * k / nx.toDouble(), b, PI / 2)
        for (k in 0 until canto) ponto(-a, b, PI / 2 + PI / 2 * k / canto)
        for (k in 0 until ny) ponto(-a, b - h * k / ny.toDouble(), PI)
        for (k in 0 until canto) ponto(-a, -b, PI + PI / 2 * k / canto)
        return Contorno(beira.toFloatArray(), papel.toFloatArray())
    }

    /** Sombra, se houver, e papel, antes da foto. [raio] é o alcance da sombra. */
    fun desenhar(p: Pincel, s: Solta, q: Ret, raio: Float) {
        val c = contorno(s.id, q.w, q.h); val cx = q.x + q.w / 2f; val cy = q.y + q.h / 2f
        fun em(l: FloatArray, dy: Float = 0f) = FloatArray(l.size) { l[it] + if (it % 2 == 0) cx else cy + dy }
        if (s.sombra) {
            // a parte esfumada parte do meio do rasgo; as de junto do papel repetem o contorno dele
            val m = Layout.borda(s) * 0.55f
            p.sombra(q.x - m, q.y - m + raio * 0.55f, q.w + 2 * m, q.h + 2 * m, raio)
            for ((desce, cor) in JUNTO) p.poligono(em(c.beira, raio * desce), cor)
        }
        p.poligono(em(c.beira), FIBRA)
        p.poligono(em(c.papel, maxOf(1f, Layout.borda(s) * 0.03f)), DEGRAU)
        p.poligono(em(c.papel), PAPEL)
    }
}
