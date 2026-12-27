package com.russo.tripti.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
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

    /** Lanczos 3 pronto em tabela, de -3 a 3. Na foto girada cada ponto tem os próprios pesos, e calcular o seno a cada um seria lento. */
    private const val FINO = 4096
    private const val FASES = 1024
    private val curva by lazy { FloatArray(6 * FINO + 2) { lanczos((it - 3.0 * FINO) / FINO).toFloat() } }

    /**
     * O [recorte] desenhado no quadro [q] e girado [graus] em volta do centro dele. Devolve só a [parte] pedida da tela, transparente fora da foto.
     *
     * Reduz e gira de uma vez, direto do original: cada linha do arquivo é filtrada nas colunas da tela, que nela caem inclinadas, e soma
     * nas linhas da tela que alcança. Como em [reduzir], cada pixel do arquivo pesa uma vez só e nada é arredondado no caminho.
     * As contas partem da posição na tela inteira, e não na [parte], para dois slides vizinhos encaixarem.
     */
    fun girado(f: FonteDePixels, orientacao: Int, recorte: Recorte, q: Ret, graus: Double, parte: Ret, fundo: Int = -1): IntArray {
        val o = orientacao.takeIf { it in 1..8 } ?: 1
        val t = Math.toRadians(graus); val cs = cos(t); val sn = sin(t)
        val meioX = q.x + q.w / 2.0; val meioY = q.y + q.h / 2.0
        // a mesma troca de eixos do EXIF vale para a foto e para a tela, então entre o arquivo e a tela trocada sobra só o giro pequeno
        fun trocar(x: Double, y: Double, w: Double, h: Double) = when (o) {
            2 -> w - x to y; 3 -> w - x to h - y; 4 -> x to h - y; 5 -> y to x; 6 -> y to h - x; 7 -> w - y to h - x; 8 -> w - y to x; else -> x to y
        }
        fun destrocar(x: Double, y: Double) = when (o) {
            2 -> -x to y; 3 -> -x to -y; 4 -> x to -y; 5 -> y to x; 6 -> -y to x; 7 -> -y to -x; 8 -> y to -x; else -> x to y
        }
        fun noArquivo(x: Double, y: Double): Pair<Double, Double> {
            val (tx, ty) = destrocar(x, y); val dx = tx - meioX; val dy = ty - meioY
            return trocar(recorte.x + recorte.w / 2 + (dx * cs + dy * sn) * recorte.w / q.w, recorte.y + recorte.h / 2 + (dy * cs - dx * sn) * recorte.h / q.h, f.largura.toDouble(), f.altura.toDouble())
        }
        val (cx, cy) = noArquivo(0.0, 0.0); val (x1, y1) = noArquivo(1.0, 0.0); val (x2, y2) = noArquivo(0.0, 1.0)
        val a = x1 - cx; val d = y1 - cy; val b = x2 - cx; val e = y2 - cy
        // a parte pedida, nos eixos trocados
        val (ax, ay) = trocar(parte.x.toDouble(), parte.y.toDouble(), 0.0, 0.0); val (bx, by) = trocar((parte.x + parte.w).toDouble(), (parte.y + parte.h).toDouble(), 0.0, 0.0)
        val px = min(ax, bx).toInt(); val py = min(ay, by).toInt(); val w = if (o >= 5) parte.h else parte.w; val h = if (o >= 5) parte.w else parte.h

        val passo = a - b * d / e; val fh = max(1.0, passo); val fv = max(1.0, e); val alcance = 3 * fv / e + 1
        val cantos = listOf(px.toDouble(), px + w.toDouble()).flatMap { x -> listOf(py - alcance, py + h + alcance).map { y -> a * x + b * y + cx } }
        val menor = floor(cantos.min() - 3 * fh - 1).toInt().coerceIn(0, f.largura - 1); val maior = ceil(cantos.max() + 3 * fh + 1).toInt().coerceIn(menor, f.largura - 1)
        val alturas = listOf(px.toDouble(), px + w.toDouble()).flatMap { x -> listOf(py.toDouble(), py + h.toDouble()).map { y -> d * x + e * y + cy } }
        val n = maior - menor + 1; val argb = IntArray(n); val r = FloatArray(n); val g = FloatArray(n); val bl = FloatArray(n)
        val curva = curva
        // vermelho, verde, azul e peso somado de cada ponto, coluna por coluna, que é como as linhas do arquivo chegam
        val acc = FloatArray(w * h * 4)
        // pesos ao longo da linha, prontos para mil posições entre um pixel do arquivo e o seguinte
        val toques = floor(6 * fh).toInt() + 2; val pronto = FloatArray((FASES + 1) * toques)
        for (k in 0..FASES) {
            val c = 3 * fh - 1 + k / FASES.toDouble(); var soma = 0.0
            for (j in 0 until toques) soma += lanczos((j - c) / fh)
            for (j in 0 until toques) pronto[k * toques + j] = (lanczos((j - c) / fh) / soma).toFloat()
        }
        val fim = n - toques
        var lida = -1
        // fora do arquivo vale o pixel da borda, repetido
        for (y in floor(alturas.min() - 3 * fv - 1).toInt()..ceil(alturas.max() + 3 * fv + 1).toInt()) {
            val l = y.coerceIn(0, f.altura - 1)
            for (xo in 0 until w) {
                val x = px + xo + 0.5; val centro = (y + 0.5 - cy - d * x) / e // altura, na tela, em que a coluna cruza esta linha do arquivo
                val de = max(0, ceil(centro - 3 * fv / e - 0.5 - py).toInt()); val ate = min(h - 1, floor(centro + 3 * fv / e - 0.5 - py).toInt())
                if (de > ate) continue
                if (l != lida) {
                    f.linha(l, menor, n, argb); lida = l
                    for (i in 0 until n) {
                        var p = argb[i]
                        if (p ushr 24 != 255) p = sobre(p, fundo)
                        r[i] = paraLinear[p shr 16 and 255]; g[i] = paraLinear[p shr 8 and 255]; bl[i] = paraLinear[p and 255]
                    }
                }
                val c = a * x + b * centro + cx - 0.5 - (3 * fh - 1); val j0 = floor(c).toInt(); val p0 = ((c - j0) * FASES + 0.5).toInt() * toques; val i0 = j0 - menor
                var sr = 0f; var sg = 0f; var sb = 0f
                if (i0 in 0..fim) for (j in 0 until toques) { val v = pronto[p0 + j]; sr += v * r[i0 + j]; sg += v * g[i0 + j]; sb += v * bl[i0 + j] }
                else for (j in 0 until toques) { val v = pronto[p0 + j]; val i = (i0 + j).coerceIn(0, n - 1); sr += v * r[i]; sg += v * g[i]; sb += v * bl[i] }
                var i = (xo * h + de) * 4
                for (yo in de..ate) {
                    val v = curva[((centro - (py + yo + 0.5)) * e / fv * FINO + 3 * FINO + 0.5).toInt()]
                    acc[i] += v * sr; acc[i + 1] += v * sg; acc[i + 2] += v * sb; acc[i + 3] += v; i += 4
                }
            }
        }
        f.soltar()
        val cru = IntArray(w * h) { n -> val i = (n % w * h + n / w) * 4; val v = acc[i + 3]; (byte(acc[i] / v) shl 16) or (byte(acc[i + 1] / v) shl 8) or byte(acc[i + 2] / v) }
        val saida = if (o == 1) cru else girar(cru, o, parte.w, parte.h)
        // na beirada, cada pixel é tão opaco quanto a parte dele que a foto cobre
        for (y in 0 until parte.h) for (x in 0 until parte.w) {
            val dx = parte.x + x + 0.5 - meioX; val dy = parte.y + y + 0.5 - meioY
            val cobre = (q.w / 2.0 + 0.5 - abs(dx * cs + dy * sn)).coerceIn(0.0, 1.0) * (q.h / 2.0 + 0.5 - abs(dy * cs - dx * sn)).coerceIn(0.0, 1.0)
            val i = y * parte.w + x; val opaco = Math.round(cobre * 255).toInt()
            saida[i] = if (opaco == 0) 0 else (opaco shl 24) or saida[i]
        }
        return saida
    }

    private fun byte(l: Float): Int = paraSrgb[(l * N + 0.5f).toInt().coerceIn(0, N)].toInt() and 255

    private fun sobre(p: Int, fundo: Int): Int {
        val a = p ushr 24
        fun m(d: Int) = ((p shr d and 255) * a + (fundo shr d and 255) * (255 - a) + 127) / 255
        return (255 shl 24) or (m(16) shl 16) or (m(8) shl 8) or m(0)
    }
}
