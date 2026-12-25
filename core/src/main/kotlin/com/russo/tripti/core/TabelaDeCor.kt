package com.russo.tripti.core

import kotlin.math.abs

/** As três formas de guardar cor em vídeo. Abrir com a tabela errada muda principalmente vermelho, verde e pele. */
enum class TabelaDeCor(private val kr: Double, private val kb: Double) {
    BT601(0.299, 0.114), BT709(0.2126, 0.0722), BT2020(0.2627, 0.0593);

    /** De luminosidade e diferenças de cor para RGB, por linha. */
    private val rgb = (1 - kr - kb).let { kg -> doubleArrayOf(1.0, 0.0, 2 * (1 - kr), 1.0, -2 * kb * (1 - kb) / kg, -2 * kr * (1 - kr) / kg, 1.0, 2 * (1 - kb), 0.0) }
    private val yuv = (1 - kr - kb).let { kg -> doubleArrayOf(kr, kg, kb, -kr / (2 * (1 - kb)), -kg / (2 * (1 - kb)), 0.5, 0.5, -kg / (2 * (1 - kr)), -kb / (2 * (1 - kr))) }

    fun paraRgb(y: Double, u: Double, v: Double, cheio: Boolean): Int {
        val a = if (cheio) y / 255.0 else (y - 16) / 219.0
        val b = (u - 128) / if (cheio) 255.0 else 224.0; val c = (v - 128) / if (cheio) 255.0 else 224.0
        return juntar { l -> rgb[l * 3] * a + rgb[l * 3 + 1] * b + rgb[l * 3 + 2] * c }
    }

    /**
     * Compara as cores [certas], desta tabela, com as que [vieram]. Se outra tabela explicar bem a diferença,
     * devolve a matriz (por linha) que desfaz o engano. Nulo quando não há o que corrigir.
     */
    fun correcao(certas: IntArray, vieram: IntArray): DoubleArray? {
        fun erro(m: DoubleArray?) = certas.indices.sumOf { i ->
            val v = if (m == null) vieram[i] else aplicar(m, vieram[i])
            // só a diferença entre os canais: detalhe fino muda os três juntos e esconderia o engano de cor
            fun rg(c: Int) = (c shr 16 and 255) - (c shr 8 and 255)
            fun bg(c: Int) = (c and 255) - (c shr 8 and 255)
            abs(rg(v) - rg(certas[i])) + abs(bg(v) - bg(certas[i]))
        } / (2.0 * certas.size)
        val agora = erro(null)
        val (m, melhor) = entries.filter { it != this }.map { x -> vezes(rgb, x.yuv).let { it to erro(it) } }.minBy { it.second }
        // em um vídeo aberto certo, qualquer troca de tabela só aumenta o erro; por isso o limite pode ser baixo
        return m.takeIf { agora > 0.6 && melhor < agora * 0.6 }
    }

    companion object {
        private inline fun juntar(f: (Int) -> Double): Int { var o = 0; for (l in 0..2) o = o shl 8 or Math.round(f(l).coerceIn(0.0, 1.0) * 255).toInt(); return o }
        fun aplicar(m: DoubleArray, c: Int) = juntar { l -> (m[l * 3] * (c shr 16 and 255) + m[l * 3 + 1] * (c shr 8 and 255) + m[l * 3 + 2] * (c and 255)) / 255 }
        private fun vezes(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i -> (0..2).sumOf { k -> a[i / 3 * 3 + k] * b[k * 3 + i % 3] } }
    }
}
