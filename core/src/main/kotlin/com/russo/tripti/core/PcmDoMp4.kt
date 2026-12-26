package com.russo.tripti.core

import java.io.IOException

/** Acesso a qualquer ponto de um arquivo. */
interface Arquivo {
    val tamanho: Long
    /** Enche [destino] a partir de [pos], ou lança [IOException]. */
    fun ler(pos: Long, destino: ByteArray, n: Int = destino.size)
}

/**
 * Lê som sem compressão de dentro de um MP4 ou MOV. É o que muitas câmeras gravam, e o Android só abre alguns tipos.
 * Entende twos, sowt, in24, in32, fl32, fl64, lpcm, ipcm, fpcm e raw.
 */
class PcmDoMp4 private constructor(
    private val a: Arquivo, val canais: Int, val taxa: Int, private val bits: Int, private val real: Boolean, private val grande: Boolean, private val semSinal: Boolean,
    private val lugares: LongArray, private val comeca: LongArray,
    /** Quanto o som está atrasado em relação à imagem, em amostras. Negativo quando o começo do som não vale. */
    private val atraso: Long,
) {
    private val porQuadro = canais * bits / 8
    private val total = comeca.last()

    /** Som de [n] amostras por canal a partir do instante [de] do vídeo, em amostras. Onde não há som, vem silêncio. */
    fun ler(de: Long, n: Int): FloatArray {
        val o = FloatArray(n * canais)
        var q = maxOf(0, de - atraso); val fim = minOf(total, de - atraso + n)
        while (q < fim) {
            var p = comeca.binarySearch(q); if (p < 0) p = -p - 2
            while (comeca[p + 1] <= q) p++ // pedaço vazio: começa e termina no mesmo ponto
            val k = minOf(fim, comeca[p + 1], q + 65536).minus(q).toInt()
            val b = ByteArray(k * porQuadro); a.ler(lugares[p] + (q - comeca[p]) * porQuadro, b)
            val ini = ((q + atraso - de) * canais).toInt(); val passo = bits / 8
            for (i in 0 until k * canais) o[ini + i] = amostra(b, i * passo)
            q += k
        }
        return o
    }

    private fun amostra(b: ByteArray, i: Int): Float {
        val n = bits / 8; var v = 0L
        for (k in 0 until n) v = v shl 8 or (b[if (grande) i + k else i + n - 1 - k].toLong() and 255)
        if (real) return if (bits == 32) Float.fromBits(v.toInt()) else Double.fromBits(v).toFloat()
        if (semSinal) return ((v - (1L shl (bits - 1))) / (1L shl (bits - 1)).toDouble()).toFloat()
        return ((v shl (64 - bits)) / 9.223372036854775807E18).toFloat()
    }

    private class Atomo(val tipo: String, val ini: Int, val fim: Int)

    /** Leitura dentro do índice do arquivo, que cabe na memória. Todo acesso fora dos limites vira erro de formato. */
    private class Indice(val b: ByteArray) {
        fun u8(i: Int) = b[i].toInt() and 255
        fun u16(i: Int) = u8(i) shl 8 or u8(i + 1)
        fun u32(i: Int) = (u16(i).toLong() shl 16) or u16(i + 2).toLong()
        fun u64(i: Int) = (u32(i) shl 32) or u32(i + 4)
        fun tipo(i: Int) = String(b, i, 4, Charsets.ISO_8859_1)
        fun filhos(ini: Int, fim: Int): List<Atomo> {
            val l = ArrayList<Atomo>(); var i = ini
            while (i + 8 <= fim) {
                var t = u32(i); var c = 8
                if (t == 1L) { t = u64(i + 8); c = 16 } else if (t == 0L) t = (fim - i).toLong()
                if (t < c || t > fim - i) break
                l += Atomo(tipo(i + 4), i + c, i + t.toInt()); i += t.toInt()
            }
            return l
        }
        fun filho(p: Atomo, vararg nomes: String): Atomo? = nomes.fold(p as Atomo?) { a, n -> a?.let { x -> filhos(x.ini, x.fim).firstOrNull { it.tipo == n } } }
    }

    companion object {
        private const val INDICE_MAX = 64L shl 20

        /** Nulo quando o arquivo não é MP4 ou MOV, ou não tem som sem compressão. */
        fun abrir(a: Arquivo): PcmDoMp4? = try { procurar(a) } catch (_: IOException) { null } catch (_: IndexOutOfBoundsException) { null } catch (_: ArithmeticException) { null }

        private fun procurar(a: Arquivo): PcmDoMp4? {
            var pos = 0L; val c = ByteArray(16)
            while (pos + 16 <= a.tamanho) {
                a.ler(pos, c); val i = Indice(c)
                var t = i.u32(0); var cab = 8
                if (t == 1L) { t = i.u64(8); cab = 16 } else if (t == 0L) t = a.tamanho - pos
                if (t < cab || t > a.tamanho - pos || !i.tipo(4).all { it.code in 32..126 || it.code == 0xA9 }) return null
                if (i.tipo(4) == "moov") {
                    if (t - cab > INDICE_MAX) return null
                    val m = ByteArray((t - cab).toInt()); a.ler(pos + cab, m)
                    val x = Indice(m); val moov = Atomo("moov", 0, m.size)
                    val escala = x.filho(moov, "mvhd")?.let { x.u32(it.ini + if (x.u8(it.ini) == 1) 20 else 12) } ?: 1
                    return x.filhos(0, m.size).filter { it.tipo == "trak" }.firstNotNullOfOrNull { faixa(a, x, it, escala) }
                }
                pos += t
            }
            return null
        }

        private fun faixa(a: Arquivo, x: Indice, trak: Atomo, escalaGeral: Long): PcmDoMp4? {
            val mdia = x.filho(trak, "mdia") ?: return null
            if (x.filho(mdia, "hdlr")?.let { x.tipo(it.ini + 8) } != "soun") return null
            val mdhd = x.filho(mdia, "mdhd") ?: return null
            val escala = x.u32(mdhd.ini + if (x.u8(mdhd.ini) == 1) 20 else 12)
            val stbl = x.filho(mdia, "minf", "stbl") ?: return null
            val e = x.filho(stbl, "stsd")?.let { x.filhos(it.ini + 8, it.fim).firstOrNull() } ?: return null

            // descrição do som
            val versao = x.u16(e.ini + 8)
            var canais = x.u16(e.ini + 16); var bits = x.u16(e.ini + 18); var taxa = (x.u32(e.ini + 24) shr 16).toInt()
            var real = false; var grande = true; var semSinal = false
            var extras = e.ini + 28
            if (versao == 1) extras += 16
            if (versao == 2) {
                taxa = Double.fromBits(x.u64(e.ini + 32)).toInt(); canais = x.u32(e.ini + 40).toInt(); bits = x.u32(e.ini + 48).toInt()
                val f = x.u32(e.ini + 52).toInt(); real = f and 1 != 0; grande = f and 2 != 0; semSinal = !real && f and 4 == 0
                extras = e.ini + x.u32(e.ini + 28).toInt().coerceAtLeast(64) - 8
            }
            fun dentro(nome: String): Atomo? { for (f in x.filhos(extras, e.fim)) { if (f.tipo == nome) return f; if (f.tipo == "wave") x.filho(f, nome)?.let { return it } }; return null }
            when (e.tipo) {
                "sowt" -> grande = false
                "twos" -> Unit
                "in24" -> bits = 24
                "in32" -> bits = 32
                "fl32" -> { bits = 32; real = true }
                "fl64" -> { bits = 64; real = true }
                "raw " -> semSinal = bits == 8
                "lpcm" -> if (versao != 2) return null
                "ipcm", "fpcm" -> { val p = dentro("pcmC") ?: return null; grande = x.u8(p.ini + 4) and 1 == 0; bits = x.u8(p.ini + 5); real = e.tipo == "fpcm" }
                else -> return null
            }
            if (e.tipo in setOf("in24", "in32", "fl32", "fl64")) dentro("enda")?.let { grande = x.u16(it.ini) == 0 }
            if (taxa == 0) taxa = escala.toInt()
            if (canais !in 1..32 || taxa !in 4000..768_000 || bits !in setOf(8, 16, 24, 32, 64) || real && bits < 32) return null
            val porQuadro = canais * bits / 8

            // onde estão os pedaços
            val co = x.filho(stbl, "stco"); val co64 = x.filho(stbl, "co64")
            val pedacos = (co ?: co64 ?: return null).let { x.u32(it.ini + 4).toInt() }
            if (pedacos <= 0 || pedacos.toLong() * (if (co != null) 4 else 8) > x.b.size) return null
            val stsc = x.filho(stbl, "stsc") ?: return null; val regras = x.u32(stsc.ini + 4).toInt()
            val stsz = x.filho(stbl, "stsz") ?: return null; val igual = x.u32(stsz.ini + 4)
            val lugares = LongArray(pedacos) { if (co != null) x.u32(co.ini + 8 + it * 4) else x.u64(co64!!.ini + 8 + it * 8) }
            val comeca = LongArray(pedacos + 1); var r = 0; var amostra = 0
            for (p in 0 until pedacos) {
                while (r + 1 < regras && x.u32(stsc.ini + 8 + (r + 1) * 12) <= p + 1) r++
                val n = x.u32(stsc.ini + 8 + r * 12 + 4)
                // em arquivos antigos, o tamanho declarado é 1 e não vale; aí cada amostra é um quadro de som
                val bytes = if (igual == 0L) { var s = 0L; repeat(n.toInt()) { s += x.u32(stsz.ini + 12 + amostra++ * 4) }; s } else if (igual % porQuadro == 0L) n * igual else n * porQuadro
                val cabe = minOf(bytes, maxOf(0, a.tamanho - lugares[p]))
                comeca[p + 1] = comeca[p] + cabe / porQuadro
            }

            // ajuste de começo entre som e imagem
            var atraso = 0L
            x.filho(trak, "edts", "elst")?.let { l ->
                val v1 = x.u8(l.ini) == 1; val passo = if (v1) 20 else 12
                for (k in 0 until minOf(2, x.u32(l.ini + 4).toInt())) {
                    val o = l.ini + 8 + k * passo
                    val dur = if (v1) x.u64(o) else x.u32(o); val onde = if (v1) x.u64(o + 8) else x.u32(o + 4).toInt().toLong()
                    if (onde == -1L) { if (escalaGeral > 0) atraso += dur * taxa / escalaGeral } else { atraso -= onde * taxa / maxOf(1, escala); break }
                }
            }
            return PcmDoMp4(a, canais, taxa, bits, real, grande, semSinal, lugares, comeca, atraso)
        }
    }
}
