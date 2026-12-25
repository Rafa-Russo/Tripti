package com.russo.tripti.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class DadosDaFoto(val orientacao: Int, val ficha: Ficha)

/** Lê rotação e dados da câmera do começo de um JPEG. Arquivo sem dados ou corrompido devolve ficha vazia. */
object Exif {
    /** Quanto do arquivo basta ler: os dados ficam nos primeiros blocos. */
    const val INICIO = 256 * 1024

    fun ler(a: ByteArray): DadosDaFoto = try { bloco(a)?.let { tiff(it) } } catch (_: RuntimeException) { null }
        ?: DadosDaFoto(1, Ficha())

    private fun bloco(a: ByteArray): ByteBuffer? {
        fun u(i: Int) = a[i].toInt() and 255
        if (a.size < 4 || u(0) != 255 || u(1) != 0xD8) return null
        var i = 2
        while (i + 10 < a.size) {
            if (u(i) != 255) return null
            val m = u(i + 1)
            if (m == 255) { i++; continue }
            if (m == 0xDA) return null
            val n = u(i + 2) * 256 + u(i + 3)
            if (m == 0xE1 && String(a, i + 4, 4, Charsets.ISO_8859_1) == "Exif") {
                val ini = i + 10
                return ByteBuffer.wrap(a, ini, minOf(n - 8, a.size - ini)).slice()
            }
            i += 2 + n
        }
        return null
    }

    private class Campo(val tipo: Int, val qtd: Int, val pos: Int)

    private fun tiff(b: ByteBuffer): DadosDaFoto {
        b.order(if (b.get(0) == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        fun ifd(pos: Int): Map<Int, Campo> {
            if (pos <= 0 || pos + 2 > b.limit()) return emptyMap()
            val m = HashMap<Int, Campo>()
            val n = b.getShort(pos).toInt() and 0xFFFF
            for (k in 0 until n) {
                val p = pos + 2 + k * 12
                if (p + 12 > b.limit()) break
                val tipo = b.getShort(p + 2).toInt(); val q = b.getInt(p + 4)
                val tam = when (tipo) { 1, 2, 7 -> 1; 3 -> 2; 4, 9 -> 4; 5, 10 -> 8; else -> continue }
                if (q < 0 || q > 1 shl 20) continue
                m[b.getShort(p).toInt() and 0xFFFF] = Campo(tipo, q, if (q * tam <= 4) p + 8 else b.getInt(p + 8))
            }
            return m
        }
        fun texto(c: Campo?): String? {
            if (c == null || c.tipo != 2 || c.pos < 0 || c.pos + c.qtd > b.limit()) return null
            val s = ByteArray(c.qtd) { b.get(c.pos + it) }
            return String(s, Charsets.UTF_8).substringBefore('\u0000').trim().ifEmpty { null }
        }
        fun numero(c: Campo?): Double? {
            if (c == null || c.pos < 0 || c.qtd < 1) return null
            return when (c.tipo) {
                3 -> (b.getShort(c.pos).toInt() and 0xFFFF).toDouble()
                4 -> (b.getInt(c.pos).toLong() and 0xFFFFFFFFL).toDouble()
                5 -> { val d = b.getInt(c.pos + 4).toLong() and 0xFFFFFFFFL; if (d == 0L) null else (b.getInt(c.pos).toLong() and 0xFFFFFFFFL).toDouble() / d }
                10 -> { val d = b.getInt(c.pos + 4); if (d == 0) null else b.getInt(c.pos).toDouble() / d }
                else -> null
            }
        }
        val i0 = ifd(b.getInt(4))
        val e = ifd(numero(i0[0x8769])?.toInt() ?: 0)
        val ficha = Ficha(
            camera = Nomes.camera(texto(i0[0x010F]), texto(i0[0x0110])),
            lente = Nomes.lente(texto(e[0xA434])),
            focal = numero(e[0x920A])?.let(Nomes::focal),
            abertura = numero(e[0x829D])?.let(Nomes::abertura),
            velocidade = numero(e[0x829A])?.let(Nomes::velocidade),
            iso = numero(e[0x8827])?.let(Nomes::iso),
            compensacao = numero(e[0x9204])?.takeIf { abs(it) <= 10 },
        )
        return DadosDaFoto(numero(i0[0x0112])?.toInt()?.takeIf { it in 1..8 } ?: 1, ficha)
    }
}

/** Transforma os valores crus do arquivo no jeito que fotógrafo escreve. */
object Nomes {
    private fun curto(v: Double): String =
        if (abs(v - v.roundToInt()) < 0.05) v.roundToInt().toString() else String.format(Locale.US, "%.1f", v)

    fun focal(v: Double) = if (v > 0) curto(v) + "mm" else null
    fun abertura(v: Double) = if (v > 0) "f/" + curto(v) else null
    fun iso(v: Double) = if (v > 0) "ISO " + v.roundToInt() else null
    fun velocidade(v: Double): String? = when {
        v <= 0 -> null
        v >= 0.3 -> curto(v) + "s"
        else -> "1/" + (1 / v).roundToInt() + "s"
    }

    // a Sigma põe a linha do produto depois de uma barra: "30mm F1.4 DC DN | Contemporary 016"
    fun lente(s: String?): String? = s?.substringBefore('|')?.trim()?.takeIf { it.any(Char::isLetterOrDigit) && it.trim('-', ' ').isNotEmpty() }

    // nomes de fábrica que ninguém reconhece
    private val conhecidos = mapOf(
        "ILCE-7M3" to "Sony a7 III", "ILCE-7M4" to "Sony a7 IV", "ILCE-7M5" to "Sony a7 V", "ILCE-7C" to "Sony a7C", "ILCE-7CM2" to "Sony a7C II",
        "ILCE-7RM4" to "Sony a7R IV", "ILCE-7RM5" to "Sony a7R V", "ILCE-7SM3" to "Sony a7S III",
        "ZV-E10" to "Sony ZV-E10", "ZV-E10M2" to "Sony ZV-E10 II",
        "SM-S928B" to "Galaxy S24 Ultra", "SM-S918B" to "Galaxy S23 Ultra", "SM-S938B" to "Galaxy S25 Ultra",
    )

    fun camera(marca: String?, modelo: String?): String? {
        val m = modelo?.trim()?.ifEmpty { null } ?: return marca?.trim()?.ifEmpty { null }
        conhecidos[m]?.let { return it }
        Regex("ILCE-(\\d{4})").matchEntire(m)?.let { return "Sony a" + it.groupValues[1] }
        val f = marca?.trim()?.split(' ')?.firstOrNull()?.lowercase()?.replaceFirstChar { it.uppercase() } ?: return m
        return if (m.lowercase().startsWith(f.lowercase())) f + m.drop(f.length) else "$f $m"
    }
}
