package com.russo.tripti.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * Tira cores de fundo de uma foto. Trabalha em OKLab, um espaço em que distância numérica acompanha a diferença que o olho vê,
 * então as cores escolhidas são de fato diferentes entre si e os tons claros e escuros mantêm o matiz.
 */
object Cores {
    private class Lab(val l: Double, val a: Double, val b: Double) {
        val croma get() = hypot(a, b)
        fun longe(o: Lab) = hypot(hypot(a - o.a, b - o.b), (l - o.l) * 0.7)
    }

    private fun linear(c: Int): Double { val v = c / 255.0; return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4) }
    private fun gama(v: Double): Int { val x = v.coerceIn(0.0, 1.0); return Math.round(255 * (if (x <= 0.0031308) x * 12.92 else 1.055 * x.pow(1 / 2.4) - 0.055)).toInt() }

    private fun lab(c: Int): Lab {
        val r = linear(c shr 16 and 255); val g = linear(c shr 8 and 255); val b = linear(c and 255)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return Lab(0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s, 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s, 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
    }

    private fun rgb(c: Lab): Int {
        val l = (c.l + 0.3963377774 * c.a + 0.2158037573 * c.b).pow(3)
        val m = (c.l - 0.1055613458 * c.a - 0.0638541728 * c.b).pow(3)
        val s = (c.l - 0.0894841775 * c.a - 1.2914855480 * c.b).pow(3)
        return (255 shl 24) or (gama(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s) shl 16) or
            (gama(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s) shl 8) or gama(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s)
    }

    private fun tom(c: Lab, l: Double, croma: Double): Int { val h = atan2(c.b, c.a); val k = minOf(c.croma, croma); return rgb(Lab(l, k * cos(h), k * sin(h))) }

    fun misturar(a: Int, b: Int, quanto: Double): Int {
        val x = lab(a); val y = lab(b)
        return rgb(Lab(x.l + (y.l - x.l) * quanto, x.a + (y.a - x.a) * quanto, x.b + (y.b - x.b) * quanto))
    }

    /** Quase preto ou quase branco, o que der mais contraste. */
    fun tintaSobre(fundo: Int): Int {
        fun luz(c: Int) = 0.2126 * linear(c shr 16 and 255) + 0.7152 * linear(c shr 8 and 255) + 0.0722 * linear(c and 255)
        val l = luz(fundo)
        val claro = 0xFFF6F6F6.toInt(); val escuro = 0xFF161616.toInt()
        return if ((luz(claro) + 0.05) / (l + 0.05) >= (l + 0.05) / (luz(escuro) + 0.05)) claro else escuro
    }

    /**
     * Até seis fundos: um tom bem claro e um bem escuro puxados para a cor da foto, e as cores mais marcantes dela.
     * [pixels] pode ser uma miniatura; a mesma foto devolve sempre as mesmas cores.
     */
    fun daFoto(pixels: IntArray): List<Int> {
        if (pixels.isEmpty()) return emptyList()
        val passo = maxOf(1, pixels.size / 4096)
        val p = (pixels.indices step passo).map { lab(pixels[it]) }
        // sementes bem afastadas umas das outras, depois k-médias
        val c = arrayListOf(p.minByOrNull { x -> abs(x.l - p.sumOf { it.l } / p.size) }!!)
        while (c.size < 8) c += p.maxByOrNull { x -> c.minOf { x.longe(it) } }!!
        var dono = IntArray(p.size)
        repeat(12) {
            dono = IntArray(p.size) { i -> c.indices.minByOrNull { k -> p[i].longe(c[k]) }!! }
            for (k in c.indices) { val g = p.filterIndexed { i, _ -> dono[i] == k }; if (g.isNotEmpty()) c[k] = Lab(g.sumOf { it.l } / g.size, g.sumOf { it.a } / g.size, g.sumOf { it.b } / g.size) }
        }
        val peso = DoubleArray(c.size) { k -> dono.count { it == k } / p.size.toDouble() }
        val ordem = c.indices.filter { peso[it] > 0.01 }.sortedByDescending { peso[it].pow(0.5) * (0.03 + c[it].croma) }.map { c[it] }
        // o claro segue o matiz da parte clara da foto e o escuro o da sombra: assim nenhum dos dois parece de outra imagem
        val claro = ordem.filter { it.croma > 0.02 }.maxByOrNull { it.l - abs(it.croma - 0.08) } ?: ordem.first()
        val sombra = ordem.filter { it.croma > 0.02 }.minByOrNull { it.l } ?: ordem.first()
        val r = arrayListOf(tom(claro, 0.94, 0.025), tom(sombra, 0.26, 0.05))
        for (x in ordem) {
            if (r.size == 6) break
            val cor = tom(x, x.l.coerceIn(0.35, 0.85), 0.14)
            if (r.all { lab(it).longe(lab(cor)) > 0.09 }) r += cor
        }
        return r
    }
}

/** Cores de papelaria, para quando a da foto não serve. */
object Cartela {
    val cores = listOf(
        "Vermelho" to 0xFFC23B30, "Laranja" to 0xFFE0803C, "Amarelo" to 0xFFEFC445, "Verde" to 0xFF43905F, "Musgo" to 0xFF69774A, "Água" to 0xFF86C7BC,
        "Céu" to 0xFF92C1E2, "Azul" to 0xFF3262A8, "Marinho" to 0xFF202D4B, "Lilás" to 0xFFB9A6D8, "Rosa" to 0xFFEDAAB8, "Pink" to 0xFFD64C7F,
        "Vinho" to 0xFF6C2638, "Terra" to 0xFFA3643F, "Areia" to 0xFFE2D3B9,
    ).map { (nome, c) -> nome to c.toInt() }
}
