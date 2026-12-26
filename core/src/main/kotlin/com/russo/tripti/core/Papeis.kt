package com.russo.tripti.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Texturas realistas de papel sintetizadas em ladrilhos periódicos de 540x540 pixels em código puro.
 * 540 divide exatamente 1080 (2 ladrilhos por slide) e 45 divide 540, 1080, 1440 e 1350, sem emenda nos cortes.
 * Cada ladrilho é calculado uma vez e reaproveitado em prévia e exportação via [Pincel.estampa].
 * Para mudar a cor, só o relevo do ladrilho é aproveitado e somado à cor nova, o que é bem mais rápido que gerar outro.
 */
object Papeis {
    private const val N = 540

    // um para cada material, para quem desenha um não esperar os outros
    private val deFabrica = Papel.entries.filter { it.textura }.associateWith { lazy { gerar(it) } }
    private val relevos = Papel.entries.filter { it.textura && it.tinge }.associateWith { lazy { relevoDe(it) } }

    /** Quantos ladrilhos tingidos ficam guardados. Cada um ocupa pouco mais de 1 MB. */
    const val GUARDADOS = 8
    private val tingidos = object : LinkedHashMap<Pair<Papel, Int>, IntArray>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<Pair<Papel, Int>, IntArray>) = size > GUARDADOS
    }

    private fun ladrilho(papel: Papel, cor: Int?): IntArray =
        if (cor == null || !papel.tinge) deFabrica.getValue(papel).value
        else synchronized(tingidos) { tingidos.getOrPut(papel to cor) { tingir(papel, cor, N) } }

    /** Pedaço quadrado do material, de [lado] pixels, para mostrar na escolha. Pode ser chamado fora da thread da tela. */
    fun amostra(papel: Papel, cor: Int?, lado: Int): IntArray {
        if (cor != null && papel.tinge) return tingir(papel, cor, lado)
        val px = deFabrica.getValue(papel).value
        return IntArray(lado * lado) { px[it / lado * N + it % lado] }
    }

    /** Quanto cada pixel é mais claro ou mais escuro que a cor do papel, sem os pontos e as linhas. */
    private fun relevoDe(papel: Papel): ByteArray {
        val px = when (papel) { Papel.PONTILHADO -> baseDosPontos(); Papel.QUADRICULADO -> baseDaGrade(); else -> deFabrica.getValue(papel).value }
        fun luz(c: Int) = (c shr 16 and 255) * 0.30 + (c shr 8 and 255) * 0.59 + (c and 255) * 0.11
        val media = px.sumOf { luz(it) } / px.size
        return ByteArray(px.size) { Math.round(luz(px[it]) - media).toInt().coerceIn(-127, 127).toByte() }
    }

    private fun tingir(papel: Papel, cor: Int, lado: Int): IntArray {
        val d = relevos.getValue(papel).value
        // em cor viva o relevo aparece menos, e sem este reforço o algodão se confunde com a cartolina
        val ganho = when (papel) { Papel.CREME -> 1.8f; Papel.AREIA -> 1.5f; else -> 1f }
        // uma folga nas pontas, senão o relevo some no branco e no preto puros
        val r = (cor shr 16 and 255).coerceIn(12, 246); val g = (cor shr 8 and 255).coerceIn(12, 246); val b = (cor and 255).coerceIn(12, 246)
        val px = IntArray(lado * lado) { i -> val v = (d[i / lado * N + i % lado] * ganho).toInt(); (255 shl 24) or ((r + v).coerceIn(0, 255) shl 16) or ((g + v).coerceIn(0, 255) shl 8) or (b + v).coerceIn(0, 255) }
        val tinta = Cores.tintaSobre(cor)
        if (papel == Papel.PONTILHADO) pontos(px, tinta, 0.40f, lado) else if (papel == Papel.QUADRICULADO) linhas(px, tinta, 0.17f, lado)
        return px
    }

    internal fun desenhar(p: Pincel, papel: Papel, cor: Int?, slides: Int, altura: Int) {
        if (!papel.textura) return
        val px = ladrilho(papel, cor)
        p.estampa(px, N, N, slides * LARGURA.toFloat(), altura.toFloat())
    }

    private fun gerar(papel: Papel): IntArray = when (papel) {
        Papel.KRAFT -> kraft()
        Papel.CREME -> algodao(0xF3, 0xEB, 0xDC, forcaRelevo = 13f, forcaGrao = 7.5f, pintas = 260, seed = 23)
        Papel.AREIA -> linho()
        Papel.PONTILHADO -> pontilhado()
        Papel.QUADRICULADO -> quadriculado()
        Papel.CARTOLINA -> cartolina()
        else -> IntArray(N * N) { papel.cor }
    }

    /** Papel kraft / pardo real: polpa reciclada em múltiplas escalas, prensa horizontal, relevo e micro-grãos de lignina. */
    private fun kraft(): IntArray {
        val r0 = 194f; val g0 = 158f; val b0 = 117f
        val macro = fbm(intArrayOf(3, 6, 12), floatArrayOf(0.50f, 0.32f, 0.18f), seed = 101)
        val prensaH = aniso(15, 108, seed = 107) // fibras prensadas na direção da máquina
        val prensaV = aniso(108, 15, seed = 109) // leve trama transversal de polpa
        val dente = fbm(intArrayOf(27, 54, 108, 270), floatArrayOf(0.24f, 0.30f, 0.28f, 0.18f), seed = 113)
        val fino = ruidoPixel(seed = 127)
        val px = IntArray(N * N)
        for (y in 0 until N) for (x in 0 until N) {
            val i = y * N + x
            val m = macro[i] - 0.5f
            val pr = (prensaH[i] - 0.5f) * 11f + (prensaV[i] - 0.5f) * 5.5f
            val luz = relevo(dente, x, y) * 18f + (dente[i] - 0.5f) * 14f + (fino[i] - 0.5f) * 8.5f
            val d = m * 22f + pr + luz
            px[i] = rgb(r0 + d * 1.04f, g0 + d * 0.93f - m * 4f, b0 + d * 0.76f - m * 7f)
        }
        // milhares de micro-pintinhas orgânicas de lignina e celulose clara (sem fios escuros repetitivos)
        espalharPintinhas(px, 2400, escura = 0xFF472A12.toInt(), clara = 0xFFEFD9B8.toInt(), alfaEsc = 0.22f, alfaCla = 0.18f, raioMax = 1.05f, seed = 131)
        espalharMicroFibras(px, 900, escura = 0xFF563418.toInt(), clara = 0xFFF4E2C6.toInt(), alfaEsc = 0.11f, alfaCla = 0.11f, compMin = 4f, compMax = 11f, seed = 139)
        return px
    }

    /** Papel algodão / aquarela (prensa a frio): textura granulada de relevo real com iluminação suave. */
    private fun algodao(r0: Int, g0: Int, b0: Int, forcaRelevo: Float, forcaGrao: Float, pintas: Int, seed: Int): IntArray {
        val macro = fbm(intArrayOf(3, 6, 15), floatArrayOf(0.50f, 0.30f, 0.20f), seed = seed)
        val dente = fbm(intArrayOf(27, 54, 108, 270), floatArrayOf(0.22f, 0.32f, 0.28f, 0.18f), seed = seed + 7)
        val fino = ruidoPixel(seed = seed + 13)
        val px = IntArray(N * N)
        for (y in 0 until N) for (x in 0 until N) {
            val i = y * N + x
            val d = (macro[i] - 0.5f) * 9f + relevo(dente, x, y) * forcaRelevo + (dente[i] - 0.5f) * forcaGrao + (fino[i] - 0.5f) * 5f
            px[i] = rgb(r0 + d, g0 + d * 0.98f, b0 + d * 0.93f)
        }
        espalharPintinhas(px, pintas, escura = 0xFF7A6A55.toInt(), clara = 0xFFFFFFFF.toInt(), alfaEsc = 0.10f, alfaCla = 0.18f, raioMax = 0.85f, seed = seed + 19)
        return px
    }

    /** Papel linho real: trama microscópica de fios horizontais e verticais com relevo iluminado. */
    private fun linho(): IntArray {
        val r0 = 225f; val g0 = 211f; val b0 = 188f
        val macro = fbm(intArrayOf(3, 6, 15), floatArrayOf(0.50f, 0.30f, 0.20f), seed = 211)
        val fiosH = aniso(9, 108, seed = 223)
        val fiosV = aniso(108, 9, seed = 227)
        val fino = ruidoPixel(seed = 233)
        val altura = FloatArray(N * N)
        val freq = (2.0 * PI / 6.0).toFloat()
        for (y in 0 until N) for (x in 0 until N) {
            val i = y * N + x
            val tx = cos(x * freq)
            val ty = cos(y * freq)
            val entre = cos(x * freq * 0.5f) * cos(y * freq * 0.5f)
            val trama = (tx * (0.55f + 0.35f * entre) + ty * (0.55f - 0.35f * entre)) * 0.5f
            altura[i] = 0.5f + trama * 0.34f + (fiosH[i] - 0.5f) * 0.22f + (fiosV[i] - 0.5f) * 0.22f
        }
        val px = IntArray(N * N)
        for (y in 0 until N) for (x in 0 until N) {
            val i = y * N + x
            val d = (macro[i] - 0.5f) * 12f + relevo(altura, x, y) * 18f + (altura[i] - 0.5f) * 17f + (fino[i] - 0.5f) * 5.5f
            px[i] = rgb(r0 + d, g0 + d * 0.96f, b0 + d * 0.88f)
        }
        espalharPintinhas(px, 420, escura = 0xFF7B674E.toInt(), clara = 0xFFFAF3E6.toInt(), alfaEsc = 0.11f, alfaCla = 0.16f, raioMax = 0.85f, seed = 239)
        return px
    }

    /** Papel pontilhado (bullet journal): papel algodão limpo e quente com pontos nítidos a cada 45 px. */
    private fun pontilhado(): IntArray {
        val px = baseDosPontos()
        pontos(px, 0xFF6B6358.toInt(), 0.50f, N)
        return px
    }

    private fun baseDosPontos() = algodao(0xF6, 0xF1, 0xE7, forcaRelevo = 8f, forcaGrao = 5f, pintas = 140, seed = 311)

    // 45 divide exatamente 540 (12 pontos), 1080 (24), 1440 (32) e 1350 (30)
    private const val PASSO = 45

    private fun pontos(px: IntArray, cor: Int, alfa: Float, lado: Int) {
        for (gy in 0..(lado - 1) / PASSO) for (gx in 0..(lado - 1) / PASSO) pontoSuave(px, gx * PASSO + PASSO / 2f, gy * PASSO + PASSO / 2f, raio = 2.0f, cor = cor, alfa = alfa, lado = lado)
    }

    /** Papel quadriculado de caderno: papel algodão com grade fina azul-acinzentada a cada 45 px. */
    private fun quadriculado(): IntArray {
        val px = baseDaGrade()
        linhas(px, 0xFF6B82A0.toInt(), 0.24f, N)
        return px
    }

    private fun baseDaGrade() = algodao(0xF5, 0xF2, 0xEB, forcaRelevo = 7.5f, forcaGrao = 4.5f, pintas = 120, seed = 401)

    /** Linhas de 1 px, com um segundo pixel bem mais fraco para suavizar. */
    private fun linhas(px: IntArray, cor: Int, alfa: Float, lado: Int) {
        for (k in 0..(lado - 1) / PASSO) {
            val pos = k * PASSO + PASSO / 2
            for (u in 0 until lado) for ((onde, a) in arrayOf(pos to alfa, pos + 1 to alfa / 3)) if (onde < lado) {
                misturarPixel(px, onde, u, cor, a, lado)
                misturarPixel(px, u, onde, cor, a, lado)
            }
        }
    }

    /** Cartolina artesanal escura: textura fosca de papel grafite/preto reciclado com grão mineral sutil. */
    private fun cartolina(): IntArray {
        val r0 = 38f; val g0 = 35f; val b0 = 33f
        val macro = fbm(intArrayOf(3, 6, 15), floatArrayOf(0.50f, 0.30f, 0.20f), seed = 503)
        val dente = fbm(intArrayOf(27, 54, 108, 270), floatArrayOf(0.24f, 0.30f, 0.28f, 0.18f), seed = 509)
        val fino = ruidoPixel(seed = 521)
        val px = IntArray(N * N)
        for (y in 0 until N) for (x in 0 until N) {
            val i = y * N + x
            val d = (macro[i] - 0.5f) * 11f + relevo(dente, x, y) * 13f + (dente[i] - 0.5f) * 10f + (fino[i] - 0.5f) * 6f
            px[i] = rgb(r0 + d, g0 + d * 0.97f, b0 + d * 0.94f)
        }
        espalharPintinhas(px, 1100, escura = 0xFF0A0908.toInt(), clara = 0xFFD4CABD.toInt(), alfaEsc = 0.24f, alfaCla = 0.11f, raioMax = 0.95f, seed = 541)
        espalharMicroFibras(px, 420, escura = 0xFF0A0908.toInt(), clara = 0xFFDAD0C3.toInt(), alfaEsc = 0.12f, alfaCla = 0.08f, compMin = 4f, compMax = 10f, seed = 547)
        return px
    }

    // ---------- síntese de ruído periódico (toroidal) e desenho em pixel ----------

    private fun fbm(freqs: IntArray, pesos: FloatArray, seed: Int): FloatArray {
        val out = FloatArray(N * N)
        for (k in freqs.indices) {
            val f = freqs[k]; val p = pesos[k]
            val camada = ruidoGrade(f, f, seed + k * 31)
            for (i in out.indices) out[i] += camada[i] * p
        }
        return out
    }

    private fun aniso(fx: Int, fy: Int, seed: Int): FloatArray = ruidoGrade(fx, fy, seed)

    /** Ruído de valor periódico em grade [fx] x [fy] (divisores de [N]), interpolado com curva quíntica C2. */
    private fun ruidoGrade(fx: Int, fy: Int, seed: Int): FloatArray {
        val g = FloatArray(fx * fy) { i -> frac(hash(i % fx, i / fx, seed)) }
        val sx = N.toFloat() / fx
        val sy = N.toFloat() / fy
        val out = FloatArray(N * N)
        for (y in 0 until N) {
            val fyPos = y / sy
            val iy0 = fyPos.toInt() % fy
            val iy1 = (iy0 + 1) % fy
            val ty = suave(fyPos - fyPos.toInt())
            val row0 = iy0 * fx; val row1 = iy1 * fx
            for (x in 0 until N) {
                val fxPos = x / sx
                val ix0 = fxPos.toInt() % fx
                val ix1 = (ix0 + 1) % fx
                val tx = suave(fxPos - fxPos.toInt())
                val a = g[row0 + ix0] + (g[row0 + ix1] - g[row0 + ix0]) * tx
                val b = g[row1 + ix0] + (g[row1 + ix1] - g[row1 + ix0]) * tx
                out[y * N + x] = a + (b - a) * ty
            }
        }
        return out
    }

    private fun ruidoPixel(seed: Int): FloatArray = FloatArray(N * N) { i -> frac(hash(i % N, i / N, seed)) }

    /** Derivada direcional (luz vinda do alto-esquerda) que dá relevo real de superfície ao papel. */
    private fun relevo(h: FloatArray, x: Int, y: Int): Float {
        val xl = if (x == 0) N - 1 else x - 1
        val xr = if (x == N - 1) 0 else x + 1
        val yu = if (y == 0) N - 1 else y - 1
        val yd = if (y == N - 1) 0 else y + 1
        return (h[y * N + xr] - h[y * N + xl]) * 0.55f + (h[yd * N + x] - h[yu * N + x]) * 0.55f
    }

    private fun espalharPintinhas(px: IntArray, qtd: Int, escura: Int, clara: Int, alfaEsc: Float, alfaCla: Float, raioMax: Float, seed: Int) {
        for (i in 0 until qtd) {
            val h = hash(i, seed, 17)
            val x = frac(h) * N
            val y = frac(h * 1664525 + 1013904223) * N
            val r = 0.45f + (raioMax - 0.45f) * frac(h xor 0x517CC1B7)
            val ehEscura = (h and 3) != 0
            val a = (if (ehEscura) alfaEsc else alfaCla) * (0.4f + 0.6f * frac(h xor 0x27D4EB2D))
            pontoSuave(px, x, y, r, if (ehEscura) escura else clara, a)
        }
    }

    /** Micro-fibras curtinhas de 1 px de largura e baixa opacidade, sem acumular traço escuro. */
    private fun espalharMicroFibras(px: IntArray, qtd: Int, escura: Int, clara: Int, alfaEsc: Float, alfaCla: Float, compMin: Float, compMax: Float, seed: Int) {
        for (i in 0 until qtd) {
            val h = hash(i, seed, 43)
            val x0 = frac(h) * N
            val y0 = frac(h * 2246822519L.toInt()) * N
            val ang = frac(h xor 0x27D4EB2D) * 6.283185f
            val comp = compMin + (compMax - compMin) * frac(h * 3266489917L.toInt())
            val ca = cos(ang); val sa = sin(ang)
            val ehEscura = (h and 1) == 0
            val cor = if (ehEscura) escura else clara
            val alfa = (if (ehEscura) alfaEsc else alfaCla) * (0.45f + 0.55f * frac(h xor 0x9E3779B9.toInt()))
            val passos = maxOf(4, comp.toInt())
            for (k in 0..passos) {
                val t = k.toFloat() / passos
                val x = mod(Math.round(x0 + comp * t * ca))
                val y = mod(Math.round(y0 + comp * t * sa))
                misturarPixel(px, x, y, cor, alfa * (0.35f + 0.65f * sin(PI * t).toFloat()))
            }
        }
    }

    private fun pontoSuave(px: IntArray, cx: Float, cy: Float, raio: Float, cor: Int, alfa: Float, lado: Int = N) {
        val rInt = (raio + 1f).toInt()
        val ix0 = Math.floor(cx.toDouble()).toInt()
        val iy0 = Math.floor(cy.toDouble()).toInt()
        for (dy in -rInt..rInt) for (dx in -rInt..rInt) {
            val d = hypot((ix0 + dx + 0.5f - cx).toDouble(), (iy0 + dy + 0.5f - cy).toDouble()).toFloat()
            if (d < raio + 0.7f) {
                val w = ((raio + 0.7f - d) / 1.2f).coerceIn(0f, 1f)
                if (lado == N) misturarPixel(px, mod(ix0 + dx), mod(iy0 + dy), cor, alfa * w)
                else if (ix0 + dx in 0 until lado && iy0 + dy in 0 until lado) misturarPixel(px, ix0 + dx, iy0 + dy, cor, alfa * w, lado)
            }
        }
    }

    private fun misturarPixel(px: IntArray, x: Int, y: Int, cor: Int, a: Float, lado: Int = N) {
        if (a <= 0.002f) return
        val i = y * lado + x
        val d = px[i]
        val dr = d shr 16 and 255; val dg = d shr 8 and 255; val db = d and 255
        val sr = cor shr 16 and 255; val sg = cor shr 8 and 255; val sb = cor and 255
        val r = (dr + (sr - dr) * a).toInt().coerceIn(0, 255)
        val g = (dg + (sg - dg) * a).toInt().coerceIn(0, 255)
        val b = (db + (sb - db) * a).toInt().coerceIn(0, 255)
        px[i] = (255 shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun mod(v: Int): Int { val m = v % N; return if (m < 0) m + N else m }
    private fun suave(t: Float) = t * t * t * (t * (t * 6f - 15f) + 10f)
    private fun rgb(r: Float, g: Float, b: Float): Int =
        (255 shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)

    private fun hash(x: Int, y: Int, seed: Int): Int {
        var v = x * 374761393 + y * 668265263 + seed * 1442695041
        v = (v xor (v ushr 13)) * 1274126177
        return v xor (v ushr 16)
    }

    private fun frac(h: Int): Float = ((h ushr 8) and 0xFFFFFF) / 16777216f
}
