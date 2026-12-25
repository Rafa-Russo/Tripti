package com.russo.tripti.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Pixels originais da foto, como estão no arquivo (antes da rotação do EXIF), em ARGB sRGB. */
interface FonteDePixels {
    val largura: Int
    val altura: Int
    /** Copia a linha [y], colunas [x0] até [x0]+[n], para [destino]. As linhas são pedidas em ordem crescente. */
    fun linha(y: Int, x0: Int, n: Int, destino: IntArray)
    /** Avisa que a leitura acabou, para liberar memória temporária. */
    fun soltar() {}
}

/**
 * Redução com Lanczos 3 em luz linear, uma linha por vez.
 *
 * O filtro alarga conforme a redução, então nenhum detalhe fino vira padrão falso (moiré, serrilhado).
 * Só as linhas dentro do alcance do filtro ficam na memória, e não a foto inteira.
 */
object Redutor {
    private val paraLinear = FloatArray(256) { i ->
        val c = i / 255.0
        (if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)).toFloat()
    }
    private const val N = 65535
    private val paraSrgb = ByteArray(N + 1) { i ->
        val l = i / N.toDouble()
        val c = if (l <= 0.0031308) l * 12.92 else 1.055 * l.pow(1 / 2.4) - 0.055
        Math.round(c * 255).toInt().toByte()
    }

    private fun lanczos(x: Double): Double {
        val a = abs(x)
        if (a < 1e-9) return 1.0
        if (a >= 3) return 0.0
        val p = PI * a
        return 3 * sin(p) * sin(p / 3) / (p * p)
    }

    /** Pesos de cada pixel de saída: início na origem, quantidade fixa por pixel. O filtro de vídeo usa os mesmos. */
    class Pesos(ini: Double, tam: Double, saida: Int, limite: Int) {
        val inicio = IntArray(saida)
        val qtd = IntArray(saida)
        val passo: Int
        val peso: FloatArray
        val menor: Int
        val maior: Int
        init {
            val s = tam / saida
            val f = max(1.0, s)
            passo = ceil(6 * f).toInt() + 2
            peso = FloatArray(saida * passo)
            var mn = Int.MAX_VALUE; var mx = 0
            for (i in 0 until saida) {
                val c = ini + (i + 0.5) * s - 0.5
                val a = max(0, ceil(c - 3 * f - 1e-9).toInt())
                val b = min(limite - 1, floor(c + 3 * f + 1e-9).toInt())
                var soma = 0.0
                for (j in a..b) soma += lanczos((j - c) / f)
                for (j in a..b) peso[i * passo + j - a] = (lanczos((j - c) / f) / soma).toFloat()
                inicio[i] = a; qtd[i] = b - a + 1
                mn = min(mn, a); mx = max(mx, b)
            }
            menor = mn; maior = mx
        }
    }

    /**
     * Devolve o [recorte] (na posição correta) em [w] x [h] pixels.
     * [orientacao] é o valor do EXIF, de 1 a 8. [fundo] aparece atrás de imagens com transparência.
     */
    fun reduzir(f: FonteDePixels, orientacao: Int, recorte: Recorte, w: Int, h: Int, fundo: Int = -1): IntArray {
        val o = orientacao.takeIf { it in 1..8 } ?: 1
        val troca = o >= 5
        val c = paraArquivo(recorte, o, f.largura, f.altura)
        val cru = bruto(f, c, if (troca) h else w, if (troca) w else h, fundo)
        return if (o == 1) cru else girar(cru, o, w, h)
    }

    private fun paraArquivo(r: Recorte, o: Int, fw: Int, fh: Int): Recorte = when (o) {
        2 -> Recorte(fw - r.x - r.w, r.y, r.w, r.h)
        3 -> Recorte(fw - r.x - r.w, fh - r.y - r.h, r.w, r.h)
        4 -> Recorte(r.x, fh - r.y - r.h, r.w, r.h)
        5 -> Recorte(r.y, r.x, r.h, r.w)
        6 -> Recorte(r.y, fh - r.x - r.w, r.h, r.w)
        7 -> Recorte(fw - r.y - r.h, fh - r.x - r.w, r.h, r.w)
        8 -> Recorte(fw - r.y - r.h, r.x, r.h, r.w)
        else -> r
    }

    /** Troca pixels de lugar sem recalcular nenhum: girar não custa qualidade. */
    private fun girar(a: IntArray, o: Int, w: Int, h: Int): IntArray {
        val s = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            s[y * w + x] = when (o) {
                2 -> a[y * w + (w - 1 - x)]
                3 -> a[(h - 1 - y) * w + (w - 1 - x)]
                4 -> a[(h - 1 - y) * w + x]
                5 -> a[x * h + y]
                6 -> a[(w - 1 - x) * h + y]
                7 -> a[(w - 1 - x) * h + (h - 1 - y)]
                else -> a[x * h + (h - 1 - y)]
            }
        }
        return s
    }

    private fun bruto(f: FonteDePixels, c: Recorte, w: Int, h: Int, fundo: Int): IntArray {
        val px = Pesos(c.x, c.w, w, f.largura)
        val py = Pesos(c.y, c.h, h, f.altura)
        val n = px.maior - px.menor + 1
        val argb = IntArray(n)
        val r = FloatArray(n); val g = FloatArray(n); val b = FloatArray(n)
        val anel = Array(py.passo) { FloatArray(w * 3) }
        val dona = IntArray(py.passo) { -1 }
        val saida = IntArray(w * h)
        val acc = FloatArray(w * 3)
        var proxima = py.menor
        for (yo in 0 until h) {
            val ini = py.inicio[yo]; val fim = ini + py.qtd[yo] - 1
            while (proxima <= fim) {
                f.linha(proxima, px.menor, n, argb)
                for (i in 0 until n) {
                    var p = argb[i]
                    if (p ushr 24 != 255) p = sobre(p, fundo)
                    r[i] = paraLinear[p shr 16 and 255]; g[i] = paraLinear[p shr 8 and 255]; b[i] = paraLinear[p and 255]
                }
                val k = proxima % py.passo
                val l = anel[k]; dona[k] = proxima
                for (xo in 0 until w) {
                    val i0 = px.inicio[xo] - px.menor; val q = px.qtd[xo]; val p0 = xo * px.passo
                    var sr = 0f; var sg = 0f; var sb = 0f
                    for (j in 0 until q) { val v = px.peso[p0 + j]; sr += v * r[i0 + j]; sg += v * g[i0 + j]; sb += v * b[i0 + j] }
                    l[xo * 3] = sr; l[xo * 3 + 1] = sg; l[xo * 3 + 2] = sb
                }
                proxima++
            }
            acc.fill(0f)
            for (y in ini..fim) {
                val l = anel[y % py.passo]
                check(dona[y % py.passo] == y)
                val v = py.peso[yo * py.passo + y - ini]
                if (v != 0f) for (i in acc.indices) acc[i] += v * l[i]
            }
            for (x in 0 until w) saida[yo * w + x] =
                (255 shl 24) or (byte(acc[x * 3]) shl 16) or (byte(acc[x * 3 + 1]) shl 8) or byte(acc[x * 3 + 2])
        }
        f.soltar()
        return saida
    }

    private fun byte(l: Float): Int = paraSrgb[(l * N + 0.5f).toInt().coerceIn(0, N)].toInt() and 255

    private fun sobre(p: Int, fundo: Int): Int {
        val a = p ushr 24
        fun m(d: Int) = ((p shr d and 255) * a + (fundo shr d and 255) * (255 - a) + 127) / 255
        return (255 shl 24) or (m(16) shl 16) or (m(8) shl 8) or m(0)
    }
}
