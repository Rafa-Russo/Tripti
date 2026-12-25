package com.russo.tripti.core

import java.io.OutputStream
import java.util.Base64
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Codificador JPEG com cor completa (4:4:4) e perfil sRGB.
 *
 * Existe porque o codificador padrão do Android guarda a cor com metade da resolução (4:2:0),
 * o que borra contorno e letra colorida. Não grava EXIF: localização e série da câmera não vão junto.
 */
object Jpeg {
    const val QUALIDADE = 98

    private val ZZ = intArrayOf(
        0, 1, 8, 16, 9, 2, 3, 10, 17, 24, 32, 25, 18, 11, 4, 5, 12, 19, 26, 33, 40, 48, 41, 34, 27, 20, 13, 6, 7, 14, 21, 28,
        35, 42, 49, 56, 57, 50, 43, 36, 29, 22, 15, 23, 30, 37, 44, 51, 58, 59, 52, 45, 38, 31, 39, 46, 53, 60, 61, 54, 47, 55, 62, 63,
    )
    private val QL = intArrayOf(
        16, 11, 10, 16, 24, 40, 51, 61, 12, 12, 14, 19, 26, 58, 60, 55, 14, 13, 16, 24, 40, 57, 69, 56, 14, 17, 22, 29, 51, 87, 80, 62,
        18, 22, 37, 56, 68, 109, 103, 77, 24, 35, 55, 64, 81, 104, 113, 92, 49, 64, 78, 87, 103, 121, 120, 101, 72, 92, 95, 98, 112, 100, 103, 99,
    )
    private val QC = IntArray(64) { 99 }.also {
        intArrayOf(17, 18, 24, 47).copyInto(it, 0); intArrayOf(18, 21, 26, 66).copyInto(it, 8)
        intArrayOf(24, 26, 56).copyInto(it, 16); intArrayOf(47, 66).copyInto(it, 24)
    }

    // tabelas de Huffman do anexo K da norma
    private val DC_L = intArrayOf(0, 1, 5, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0)
    private val DC_C = intArrayOf(0, 3, 1, 1, 1, 1, 1, 1, 1, 1, 1, 0, 0, 0, 0, 0)
    private val DC_V = IntArray(12) { it }
    private val AC_L = intArrayOf(0, 2, 1, 3, 3, 2, 4, 3, 5, 5, 4, 4, 0, 0, 1, 0x7d)
    private val AC_C = intArrayOf(0, 2, 1, 2, 4, 4, 3, 4, 7, 5, 4, 4, 0, 1, 2, 0x77)
    private val AC_LV = hex(
        "01020300041105122131410613516107227114328191a1082342b1c11552d1f02433627282090a161718191a25262728292a3435363738393a" +
            "434445464748494a535455565758595a636465666768696a737475767778797a838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aa" +
            "b2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9cad2d3d4d5d6d7d8d9dae1e2e3e4e5e6e7e8e9eaf1f2f3f4f5f6f7f8f9fa",
    )
    private val AC_CV = hex(
        "0001020311040521310612415107617113223281081442 91a1b1c109233352f0156272d10a162434e125f11718191a262728292a35363738393a" +
            "434445464748494a535455565758595a636465666768696a737475767778797a82838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aa" +
            "b2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9cad2d3d4d5d6d7d8d9dae2e3e4e5e6e7e8e9eaf2f3f4f5f6f7f8f9fa",
    )

    private fun hex(s: String) = s.replace(" ", "").chunked(2).map { it.toInt(16) }.toIntArray()

    private class Huff(qtd: IntArray, val valores: IntArray) {
        val cod = IntArray(256); val tam = IntArray(256)
        init {
            var c = 0; var k = 0
            for (n in 1..16) { repeat(qtd[n - 1]) { cod[valores[k]] = c++; tam[valores[k]] = n; k++ }; c = c shl 1 }
            check(k == valores.size)
        }
    }

    private val hDcL = Huff(DC_L, DC_V); private val hDcC = Huff(DC_C, DC_V)
    private val hAcL = Huff(AC_L, AC_LV); private val hAcC = Huff(AC_C, AC_CV)

    private val COS = FloatArray(64) { i -> // linha u, coluna x
        val u = i / 8; val x = i % 8
        ((if (u == 0) sqrt(0.125) else 0.5) * cos((2 * x + 1) * u * PI / 16)).toFloat()
    }

    private class Bits(val o: OutputStream) {
        private val buf = ByteArray(1 shl 16); private var n = 0
        private var acc = 0L; private var q = 0
        fun por(v: Int, bits: Int) {
            acc = (acc shl bits) or (v.toLong() and ((1L shl bits) - 1)); q += bits
            while (q >= 8) {
                val b = (acc shr (q - 8)).toInt() and 255
                byte(b); if (b == 255) byte(0)
                q -= 8
            }
        }
        private fun byte(b: Int) { if (n == buf.size) { o.write(buf); n = 0 }; buf[n++] = b.toByte() }
        fun fim() { if (q > 0) por((1 shl (8 - q)) - 1, 8 - q); o.write(buf, 0, n); n = 0 }
    }

    fun gravar(argb: IntArray, w: Int, h: Int, o: OutputStream, qualidade: Int = QUALIDADE) {
        val esc = if (qualidade < 50) 5000 / qualidade else 200 - 2 * qualidade
        val ql = IntArray(64) { ((QL[it] * esc + 50) / 100).coerceIn(1, 255) }
        val qc = IntArray(64) { ((QC[it] * esc + 50) / 100).coerceIn(1, 255) }
        cabecalho(o, w, h, ql, qc)
        val bits = Bits(o)
        val il = FloatArray(64) { 1f / ql[it] }; val ic = FloatArray(64) { 1f / qc[it] }
        val comp = Array(3) { FloatArray(64) }
        val tmp = FloatArray(64); val co = IntArray(64); val dc = IntArray(3)
        var by = 0
        while (by < h) {
            var bx = 0
            while (bx < w) {
                for (y in 0 until 8) {
                    val l = minOf(by + y, h - 1) * w
                    for (x in 0 until 8) {
                        val p = argb[l + minOf(bx + x, w - 1)]
                        val r = (p shr 16 and 255).toFloat(); val g = (p shr 8 and 255).toFloat(); val b = (p and 255).toFloat()
                        val i = y * 8 + x
                        comp[0][i] = 0.299f * r + 0.587f * g + 0.114f * b - 128f
                        comp[1][i] = -0.168735892f * r - 0.331264108f * g + 0.5f * b
                        comp[2][i] = 0.5f * r - 0.418687589f * g - 0.081312411f * b
                    }
                }
                for (c in 0..2) {
                    dct(comp[c], tmp, if (c == 0) il else ic, co)
                    dc[c] = bloco(bits, co, dc[c], if (c == 0) hDcL else hDcC, if (c == 0) hAcL else hAcC)
                }
                bx += 8
            }
            by += 8
        }
        bits.fim()
        o.write(255); o.write(0xD9)
    }

    private fun dct(a: FloatArray, t: FloatArray, inv: FloatArray, co: IntArray) {
        for (y in 0 until 8) for (u in 0 until 8) {
            var s = 0f
            for (x in 0 until 8) s += COS[u * 8 + x] * a[y * 8 + x]
            t[y * 8 + u] = s
        }
        for (v in 0 until 8) for (u in 0 until 8) {
            var s = 0f
            for (y in 0 until 8) s += COS[v * 8 + y] * t[y * 8 + u]
            val z = s * inv[v * 8 + u]
            co[v * 8 + u] = if (z >= 0) (z + 0.5f).toInt() else -(0.5f - z).toInt()
        }
    }

    private fun tamanho(v: Int) = 32 - Integer.numberOfLeadingZeros(if (v < 0) -v else v)

    private fun bloco(o: Bits, co: IntArray, dcAnt: Int, hd: Huff, ha: Huff): Int {
        val d = co[0] - dcAnt
        val nd = tamanho(d)
        o.por(hd.cod[nd], hd.tam[nd])
        if (nd > 0) o.por(if (d < 0) d - 1 else d, nd)
        var zeros = 0
        for (k in 1..63) {
            // 1023 é o maior coeficiente AC que o JPEG comum aceita
            val v = co[ZZ[k]].coerceIn(-1023, 1023)
            if (v == 0) { zeros++; continue }
            while (zeros > 15) { o.por(ha.cod[0xF0], ha.tam[0xF0]); zeros -= 16 }
            val n = tamanho(v)
            val s = zeros shl 4 or n
            o.por(ha.cod[s], ha.tam[s]); o.por(if (v < 0) v - 1 else v, n)
            zeros = 0
        }
        if (zeros > 0) o.por(ha.cod[0], ha.tam[0])
        return co[0]
    }

    private fun cabecalho(o: OutputStream, w: Int, h: Int, ql: IntArray, qc: IntArray) {
        fun b(vararg v: Int) = v.forEach { o.write(it) }
        fun u16(v: Int) = b(v shr 8 and 255, v and 255)
        b(255, 0xD8)
        b(255, 0xE0); u16(16); o.write("JFIF".toByteArray()); b(0, 1, 1, 0, 0, 1, 0, 1, 0, 0)
        val icc = Base64.getDecoder().decode(SRGB)
        b(255, 0xE2); u16(2 + 14 + icc.size); o.write("ICC_PROFILE".toByteArray()); b(0, 1, 1); o.write(icc)
        b(255, 0xDB); u16(132); b(0); for (k in 0..63) b(ql[ZZ[k]]); b(1); for (k in 0..63) b(qc[ZZ[k]])
        b(255, 0xC0); u16(17); b(8); u16(h); u16(w); b(3, 1, 0x11, 0, 2, 0x11, 1, 3, 0x11, 1)
        for ((id, q, v) in listOf(Triple(0, DC_L, DC_V), Triple(0x10, AC_L, AC_LV), Triple(1, DC_C, DC_V), Triple(0x11, AC_C, AC_CV))) {
            b(255, 0xC4); u16(19 + v.size); b(id); q.forEach { b(it) }; v.forEach { b(it) }
        }
        b(255, 0xDA); u16(12); b(3, 1, 0, 2, 0x11, 3, 0x11, 0, 63, 0)
    }

    private const val SRGB =
        "AAACTGxjbXMEQAAAbW50clJHQiBYWVogB+oADAAZAAAALAANYWNzcEFQUEwAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAPbWAAEAAAAA0y1sY2" +
        "1zAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAALZGVzYwAAAQgAAAA2Y3BydAAAAUAAAABMd3RwdAAAAYwA" +
        "AAAUY2hhZAAAAaAAAAAsclhZWgAAAcwAAAAUYlhZWgAAAeAAAAAUZ1hZWgAAAfQAAAAUclRSQwAAAggAAAAgZ1RSQwAAAggAAAAgYlRSQwAAAg" +
        "gAAAAgY2hybQAAAigAAAAkbWx1YwAAAAAAAAABAAAADGVuVVMAAAAaAAAAHABzAFIARwBCACAAYgB1AGkAbAB0AC0AaQBuAABtbHVjAAAAAAAA" +
        "AAEAAAAMZW5VUwAAADAAAAAcAE4AbwAgAGMAbwBwAHkAcgBpAGcAaAB0ACwAIAB1AHMAZQAgAGYAcgBlAGUAbAB5WFlaIAAAAAAAAPbWAAEAAA" +
        "AA0y1zZjMyAAAAAAABDEIAAAXe///zJQAAB5MAAP2Q///7of///aIAAAPcAADAblhZWiAAAAAAAABvoAAAOPUAAAOQWFlaIAAAAAAAACSfAAAP" +
        "hAAAtsNYWVogAAAAAAAAYpcAALeHAAAY2XBhcmEAAAAAAAMAAAACZmYAAPKnAAANWQAAE9AAAApbY2hybQAAAAAAAwAAAACj1wAAVHsAAEzNAA" +
        "CZmgAAJmYAAA9c"
}
