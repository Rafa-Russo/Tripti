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

    /** Matriz por linha que leva o valor guardado, de 0 a 1 e já sem o [zero], para RGB. */
    fun matriz(cheio: Boolean) = DoubleArray(9) { rgb[it] * if (cheio) 1.0 else 255.0 / if (it % 3 == 0) 219.0 else 224.0 }
    fun zero(cheio: Boolean) = doubleArrayOf(if (cheio) 0.0 else 16 / 255.0, 128 / 255.0, 128 / 255.0)

    /**
     * Compara as cores [certas], desta tabela, com as que [vieram] de um aparelho que pode ter usado outra, para ler ou
     * para gravar. Devolve a matriz (por linha) que desfaz o engano, ou nulo quando não há o que corrigir.
     * Serve para uma cartela de cores fortes, em que o engano é grande e não se confunde com arredondamento.
     */
    fun correcao(certas: IntArray, vieram: IntArray): DoubleArray? {
        fun erro(m: DoubleArray?) = certas.indices.maxOf { i ->
            val v = if (m == null) vieram[i] else aplicar(m, vieram[i])
            intArrayOf(0, 8, 16).maxOf { d -> abs((v shr d and 255) - (certas[i] shr d and 255)) }
        }
        val (m, melhor) = entries.filter { it != this }.flatMap { listOf(vezes(rgb, it.yuv), vezes(it.rgb, yuv)) }.map { it to erro(it) }.minBy { it.second }
        return m.takeIf { erro(null) >= 6 && melhor <= 5 }
    }

    companion object {
        private inline fun juntar(f: (Int) -> Double): Int { var o = 0; for (l in 0..2) o = o shl 8 or Math.round(f(l).coerceIn(0.0, 1.0) * 255).toInt(); return o }
        fun aplicar(m: DoubleArray, c: Int) = juntar { l -> (m[l * 3] * (c shr 16 and 255) + m[l * 3 + 1] * (c shr 8 and 255) + m[l * 3 + 2] * (c and 255)) / 255 }
        private fun vezes(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i -> (0..2).sumOf { k -> a[i / 3 * 3 + k] * b[k * 3 + i % 3] } }
    }
}
