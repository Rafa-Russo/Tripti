package com.russo.tripti.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Desenhos de fundo feitos à mão em código, para modelos com slides vazios.
 * Tudo é desenhado em coordenadas do bloco inteiro, então a emenda entre slides encaixa sem quebra.
 */
object Doodles {
    private data class Chave(val qual: Desenho, val altura: Int, val slides: Int)
    private class Traco(val xy: FloatArray, val espessura: Float, val tom: Int, val fechado: Boolean)
    private class Quadro(val x: Float, val y: Float, val w: Float, val h: Float, val tom: Int)
    private class Cena(val itens: List<Any>, val tons: DoubleArray)

    private class Gravador : Pincel {
        val itens = ArrayList<Any>()
        override fun retangulo(x: Float, y: Float, w: Float, h: Float, cor: Int) { itens += Quadro(x, y, w, h, cor) }
        override fun traco(xy: FloatArray, espessura: Float, cor: Int, fechado: Boolean) { itens += Traco(xy, espessura, cor, fechado) }
        override fun estampa(pixels: IntArray, w: Int, h: Int, largura: Float, altura: Float) {}
        override fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int) {}
        override fun largura(s: String, fonte: Fonte, tamanho: Float) = 0f
    }

    private const val MAX_CACHE = 12
    private val cache = object : LinkedHashMap<Chave, Cena>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Chave, Cena>) = size > MAX_CACHE
    }
    /** Quantas vezes os traços precisaram ser calculados (usado em teste para provar o cache). */
    internal var calculos = 0; private set

    internal fun limparCache() = synchronized(cache) { cache.clear(); calculos = 0 }

    private fun cena(qual: Desenho, slides: Int, altura: Int): Cena = synchronized(cache) {
        val chave = Chave(qual, altura, slides)
        cache[chave]?.let { return it }
        val g = Gravador()
        val tons = when (qual) {
            Desenho.PASSEIO -> { PapelDeParede.passeio(g, slides, altura); doubleArrayOf(0.25, 0.20) }
            Desenho.MAPA -> { PapelDeParede.mapa(g, slides, altura); doubleArrayOf(0.16, 0.25, 0.42) }
            Desenho.FOTOGRAFIA -> { PapelDeParede.fotografia(g, slides, altura); doubleArrayOf(0.25, 0.20) }
            Desenho.CINEMA -> { PapelDeParede.cinema(g, slides, altura); doubleArrayOf(0.25, 0.20) }
            Desenho.CADERNO -> { caderno(g, slides, altura); doubleArrayOf(0.36, 0.25) }
            Desenho.SIMPLES -> { simples(g, slides, altura); doubleArrayOf(0.30, 0.23) }
            Desenho.FILME -> { filme(g, slides, altura); doubleArrayOf(0.24, 0.36, 0.92, 0.66) }
        }
        calculos++
        Cena(g.itens, tons).also { cache[chave] = it }
    }

    fun desenhar(p: Pincel, qual: Desenho, b: Bloco, altura: Int) {
        val c = cena(qual, b.slides, altura)
        // em fundos escuros, OKLab comprime tons perto de L=0; compensamos no Sutil para não sumir no preto
        val escuro = (b.tinta and 0xFF) > 128
        val f = when {
            b.intensidade == Intensidade.NORMAL -> 1.0
            b.intensidade == Intensidade.SUTIL && escuro -> 0.82
            else -> b.intensidade.fator
        }
        val cores = IntArray(c.tons.size) {
            val t = if (f == 1.0) c.tons[it] else (c.tons[it] * f).coerceIn(0.08, 0.96)
            Cores.misturar(b.fundo, b.tinta, t)
        }
        for (it in c.itens) when (it) {
            is Traco -> p.traco(it.xy, it.espessura, cores[it.tom], it.fechado)
            is Quadro -> p.retangulo(it.x, it.y, it.w, it.h, cores[it.tom])
        }
    }

    /**
     * Três tiras horizontais de filme 35 mm para a Folha de contato (ou qualquer fundo vazio),
     * com 16 perfurações por slide (passo exato de 67,5 px, sem corte nas emendas) e numeração neutra em traço.
     */
    private fun filme(p: Pincel, slides: Int, altura: Int) {
        val s = altura / Formato.F34.altura.toFloat()
        val w = (slides * LARGURA).toFloat()
        val stripH = 0.314f * altura
        val passo = LARGURA / 16f // 67,5 px exatos: nenhum furo parte na emenda
        val fw = 26f
        val fh = 30f * s
        val espTrilho = 2f * s
        val espLetra = 1.8f * s
        val cw = 7.4f * s
        val ch = 10.6f * s
        val avanco = 10.5f * s

        fun perfuracao(x: Float, y: Float) {
            p.retangulo(x + 4f, y, fw - 8f, fh, 2)
            p.retangulo(x, y + 4f * s, fw, fh - 8f * s, 2)
            p.retangulo(x + 2f, y + 2f * s, fw - 4f, fh - 4f * s, 2)
        }

        fun palavra(texto: String, x0: Float, y0: Float) {
            var x = x0
            for (chAtual in texto) {
                fun l(vararg pts: Float) {
                    val out = FloatArray(pts.size)
                    for (i in pts.indices step 2) { out[i] = x + pts[i] * cw; out[i + 1] = y0 + pts[i + 1] * ch }
                    p.traco(out, espLetra, 3, false)
                }
                when (chAtual) {
                    '0' -> p.traco(floatArrayOf(x + 0.15f * cw, y0, x + 0.85f * cw, y0, x + cw, y0 + 0.2f * ch, x + cw, y0 + 0.8f * ch, x + 0.85f * cw, y0 + ch, x + 0.15f * cw, y0 + ch, x, y0 + 0.8f * ch, x, y0 + 0.2f * ch), espLetra, 3, true)
                    '1' -> { l(0.2f, 0.2f, 0.55f, 0f, 0.55f, 1f); l(0.15f, 1f, 0.9f, 1f) }
                    '2' -> l(0.05f, 0.2f, 0.25f, 0f, 0.8f, 0f, 1f, 0.2f, 1f, 0.4f, 0f, 1f, 1f, 1f)
                    '3' -> { l(0.05f, 0.15f, 0.25f, 0f, 0.8f, 0f, 1f, 0.2f, 0.8f, 0.48f, 0.35f, 0.48f); l(0.8f, 0.48f, 1f, 0.72f, 0.8f, 1f, 0.2f, 1f, 0.05f, 0.82f) }
                    '4' -> { l(0.8f, 1f, 0.8f, 0f, 0f, 0.68f, 1f, 0.68f) }
                    '5' -> l(0.95f, 0f, 0.1f, 0f, 0.05f, 0.45f, 0.8f, 0.45f, 1f, 0.68f, 0.8f, 1f, 0.2f, 1f, 0.05f, 0.84f)
                    '6' -> l(0.85f, 0.12f, 0.7f, 0f, 0.25f, 0f, 0.05f, 0.25f, 0.05f, 0.8f, 0.25f, 1f, 0.8f, 1f, 1f, 0.78f, 1f, 0.56f, 0.8f, 0.44f, 0.1f, 0.44f)
                    '7' -> l(0f, 0f, 1f, 0f, 0.35f, 1f)
                    '8' -> { p.traco(floatArrayOf(x + 0.15f * cw, y0, x + 0.85f * cw, y0, x + 0.95f * cw, y0 + 0.25f * ch, x + 0.85f * cw, y0 + 0.48f * ch, x + 0.15f * cw, y0 + 0.48f * ch, x + 0.05f * cw, y0 + 0.25f * ch), espLetra, 3, true); p.traco(floatArrayOf(x + 0.15f * cw, y0 + 0.48f * ch, x + 0.85f * cw, y0 + 0.48f * ch, x + cw, y0 + 0.74f * ch, x + 0.85f * cw, y0 + ch, x + 0.15f * cw, y0 + ch, x, y0 + 0.74f * ch), espLetra, 3, true) }
                    '9' -> l(0.95f, 0.54f, 0.2f, 0.54f, 0f, 0.38f, 0f, 0.18f, 0.2f, 0f, 0.8f, 0f, 0.95f, 0.2f, 0.95f, 0.78f, 0.75f, 1f, 0.2f, 1f)
                    'A' -> { l(0f, 1f, 0.5f, 0f, 1f, 1f); l(0.22f, 0.64f, 0.78f, 0.64f) }
                    'M' -> l(0f, 1f, 0f, 0f, 0.5f, 0.58f, 1f, 0f, 1f, 1f)
                    '>' -> p.traco(floatArrayOf(x + 0.1f * cw, y0 + 0.15f * ch, x + 0.9f * cw, y0 + 0.5f * ch, x + 0.1f * cw, y0 + 0.85f * ch), espLetra, 3, true)
                }
                x += avanco
            }
        }

        for (l in 0..2) {
            val cy = (0.172f + l * 0.328f) * altura
            val y0 = cy - stripH / 2f
            val y1 = cy + stripH / 2f
            // corpo da tira e fios discretos nas bordas superior e inferior
            p.retangulo(0f, y0, w, stripH, 0)
            p.traco(floatArrayOf(0f, y0 + 1f, w, y0 + 1f), espTrilho, 1, false)
            p.traco(floatArrayOf(0f, y1 - 1f, w, y1 - 1f), espTrilho, 1, false)

            // 16 perfurações por slide, em cima e embaixo da tira
            val yCima = y0 + 27f * s
            val yBaixo = y1 - 27f * s - fh
            for (k in 0 until slides * 16) {
                val fx = k * passo + (passo - fw) / 2f
                perfuracao(fx, yCima)
                perfuracao(fx, yBaixo)
            }

            // marcações técnicas neutras dentro de cada slide (nunca cortadas nas emendas)
            val tyCima = y0 + 9f * s
            val tyBaixo = y1 - 19.6f * s
            val dxY = tyBaixo + 5.5f * s
            for (sl in 0 until slides) {
                val ox = sl * LARGURA.toFloat()
                val num = "%02d".format(l * 5 + sl * 2 + 1)
                palavra("35MM", ox + 52f, tyCima)
                palavra(">${num}A", ox + LARGURA / 2f - 2f * avanco, tyCima)
                palavra(num, ox + LARGURA - 52f - 2f * avanco, tyCima)

                palavra(num, ox + 52f, tyBaixo)
                val bx = ox + LARGURA / 2f - 34f
                for ((dx, bw) in listOf(0f to 14f, 20f to 5f, 32f to 18f, 56f to 5f, 66f to 8f)) {
                    p.retangulo(bx + dx, dxY, bw, 2.5f * s, 3)
                }
                palavra("${num}A", ox + LARGURA - 52f - 3f * avanco, tyBaixo)
            }
        }
    }

    /** Versão de caderno de viagem: ilustrações maiores e com hachuras nos espaços livres. */
    private fun caderno(p: Pincel, slides: Int, altura: Int) {
        val s = altura / Formato.F34.altura.toFloat()
        val caneta = Lapis(p, 0, 4.1f * s, s)
        val fino = Lapis(p, 1, 2.5f * s, s)
        val rastro = Lapis(p, 1, 3.1f * s, s)
        val ciclos = (slides + 2) / 3
        for (c in 0 until ciclos) {
            val ox = c * 3f * LARGURA
            fun px(u: Float) = ox + u * LARGURA
            fun py(v: Float) = v * altura

            // Slide 1 — céu: sol expressivo, nuvem cheia com sombreado leve e gaivotas
            solCaderno(caneta, fino, px(0.215f), py(0.155f), 50f * s)
            nuvemCaderno(caneta, fino, px(0.465f), py(0.242f), 1.24f)
            passaro(caneta, px(0.365f), py(0.118f), 16f * s, -0.10f, 1.3f)
            passaro(fino, px(0.425f), py(0.095f), 11f * s, 0.08f, 3.7f)
            passaro(fino, px(0.585f), py(0.180f), 12f * s, -0.18f, 5.1f)
            estrelinha(fino, px(0.115f), py(0.078f), 9f * s, 2.4f)

            // Rastro com volta grande no céu cruzando o corte 1 até o avião de papel no slide 2
            val rotaAviao = juntar(listOf(
                curva(px(0.575f), py(0.195f), px(0.635f), py(0.115f), px(0.755f), py(0.115f), px(0.830f), py(0.082f), 32),
                curva(px(0.830f), py(0.082f), px(0.892f), py(0.042f), px(0.788f), py(0.020f), px(0.750f), py(0.062f), 28),
                curva(px(0.750f), py(0.062f), px(0.715f), py(0.102f), px(0.845f), py(0.114f), px(0.960f), py(0.082f), 30),
                curva(px(0.960f), py(0.082f), px(1.045f), py(0.056f), px(1.095f), py(0.084f), px(1.160f), py(0.077f), 26),
            ))
            rastro.tracejado(rotaAviao, 17f * s, 13f * s, 1.4f, cruzarX = px(1f))
            aviaoCaderno(caneta, fino, px(1.238f), py(0.070f), -0.15f, 1.30f)

            // Slide 1 — meio: rosa dos ventos detalhada com hachura e anel duplo
            bussolaCaderno(caneta, fino, px(0.755f), py(0.680f), 82f * s)

            // Slide 1 — base: cordilheira larga com neve, hachura nas encostas e pinheiros
            cordilheira(caneta, fino, px(0.415f), py(0.934f), 1.0f)

            // Rota contínua do meio do corte 1, subindo pelo corredor do slide 2 até a nuvem do corte 2
            val rotaMeio = juntar(listOf(
                curva(px(0.730f), py(0.525f), px(0.795f), py(0.492f), px(0.915f), py(0.522f), px(1.040f), py(0.506f), 34),
                curva(px(1.040f), py(0.506f), px(1.185f), py(0.488f), px(1.360f), py(0.530f), px(1.425f), py(0.455f), 38),
                curva(px(1.425f), py(0.455f), px(1.470f), py(0.355f), px(1.390f), py(0.240f), px(1.435f), py(0.145f), 38),
                curva(px(1.435f), py(0.145f), px(1.460f), py(0.074f), px(1.565f), py(0.052f), px(1.725f), py(0.064f), 32),
                curva(px(1.725f), py(0.064f), px(1.795f), py(0.069f), px(1.835f), py(0.056f), px(1.882f), py(0.063f), 20),
            ))
            rastro.tracejado(rotaMeio, 16f * s, 14f * s, 4.2f, cruzarX = px(1f))
            // pequenos marcos ao longo da trilha no corredor do slide 2
            caneta.desenhar(circulo(px(1.432f), py(0.310f), 6.5f * s, 6.5f * s, 14), 2.1f, amp = 0.5f, fechado = true, esp = fino.espessura)
            estrelinha(fino, px(1.428f), py(0.745f), 9f * s, 6.7f)

            // Corte 2 — nuvem atravessando do slide 2 para o slide 3 e continuação do caminho
            nuvemCaderno(caneta, fino, px(2.000f), py(0.065f), 0.90f)
            val rotaTopo3 = juntar(listOf(
                curva(px(2.125f), py(0.064f), px(2.245f), py(0.078f), px(2.380f), py(0.044f), px(2.555f), py(0.066f), 34),
                curva(px(2.555f), py(0.066f), px(2.690f), py(0.082f), px(2.790f), py(0.048f), px(2.890f), py(0.064f), 26),
            ))
            rastro.tracejado(rotaTopo3, 15f * s, 13f * s, 6.4f)
            passaro(fino, px(2.465f), py(0.048f), 11f * s, 0.12f, 2.9f)

            // Slide 3 — meio: alfinete ilustrado, trilha com ponto intermediário e X de destino
            alfineteCaderno(caneta, fino, px(2.548f), py(0.593f), 1.04f)
            val caminhoPin = juntar(listOf(
                curva(px(2.592f), py(0.625f), px(2.655f), py(0.635f), px(2.690f), py(0.576f), px(2.742f), py(0.592f), 22),
                curva(px(2.742f), py(0.592f), px(2.785f), py(0.606f), px(2.815f), py(0.614f), px(2.845f), py(0.600f), 18),
            ))
            rastro.tracejado(caminhoPin, 12f * s, 10f * s, 7.3f)
            caneta.desenhar(circulo(px(2.728f), py(0.590f), 5.5f * s, 5.5f * s, 14), 5.8f, amp = 0.4f, fechado = true, esp = fino.espessura)
            xisCaderno(caneta, fino, px(2.872f), py(0.598f), 14f * s)

            // Slide 3 — base: serra complementar com pinheiros e estradinha
            serraMenor(caneta, fino, px(2.675f), py(0.935f), 0.96f)
            estrelinha(fino, px(2.410f), py(0.916f), 8.5f * s, 8.2f)
        }
    }

    /** Versão minimalista: traços simples e bem discretos. */
    private fun simples(p: Pincel, slides: Int, altura: Int) {
        val s = altura / Formato.F34.altura.toFloat()
        val lapis = Lapis(p, 0, 3.6f * s, s)
        val rastro = Lapis(p, 1, 2.9f * s, s)
        val ciclos = (slides + 2) / 3
        for (c in 0 until ciclos) {
            val ox = c * 3f * LARGURA
            fun px(u: Float) = ox + u * LARGURA
            fun py(v: Float) = v * altura

            solSimples(lapis, px(0.21f), py(0.16f), 34f * s)
            nuvemSimples(lapis, px(0.48f), py(0.21f), 1.0f)
            estrelinha(rastro, px(0.35f), py(0.095f), 8.5f * s, 1f)
            bussolaSimples(lapis, px(0.755f), py(0.675f), 56f * s)
            montanhaSimples(lapis, px(0.41f), py(0.928f), 1.0f)

            val rotaAviao = juntar(listOf(
                curva(px(0.57f), py(0.155f), px(0.67f), py(0.115f), px(0.76f), py(0.125f), px(0.82f), py(0.088f), 28),
                curva(px(0.82f), py(0.088f), px(0.87f), py(0.056f), px(0.79f), py(0.036f), px(0.76f), py(0.068f), 24),
                curva(px(0.76f), py(0.068f), px(0.73f), py(0.100f), px(0.85f), py(0.115f), px(0.96f), py(0.086f), 28),
                curva(px(0.96f), py(0.086f), px(1.04f), py(0.068f), px(1.10f), py(0.086f), px(1.175f), py(0.079f), 24),
            ))
            rastro.tracejado(rotaAviao, 15f * s, 13f * s, 1.1f, cruzarX = px(1f))
            aviaoSimples(lapis, px(1.235f), py(0.072f), -0.16f, 0.96f)

            val rotaViagem = juntar(listOf(
                curva(px(0.76f), py(0.555f), px(0.80f), py(0.500f), px(0.92f), py(0.518f), px(1.04f), py(0.506f), 32),
                curva(px(1.04f), py(0.506f), px(1.18f), py(0.492f), px(1.36f), py(0.525f), px(1.425f), py(0.455f), 36),
                curva(px(1.425f), py(0.455f), px(1.465f), py(0.365f), px(1.395f), py(0.245f), px(1.435f), py(0.145f), 36),
                curva(px(1.435f), py(0.145f), px(1.460f), py(0.075f), px(1.560f), py(0.056f), px(1.740f), py(0.064f), 32),
                curva(px(1.740f), py(0.064f), px(1.810f), py(0.067f), px(1.860f), py(0.058f), px(1.905f), py(0.062f), 20),
            ))
            rastro.tracejado(rotaViagem, 14f * s, 14f * s, 4.3f, cruzarX = px(1f))
            nuvemSimples(lapis, px(2.00f), py(0.063f), 0.70f)
            val rotaFinal = juntar(listOf(
                curva(px(2.10f), py(0.062f), px(2.22f), py(0.072f), px(2.36f), py(0.048f), px(2.54f), py(0.066f), 32),
                curva(px(2.54f), py(0.066f), px(2.68f), py(0.078f), px(2.77f), py(0.052f), px(2.86f), py(0.065f), 24),
            ))
            rastro.tracejado(rotaFinal, 14f * s, 14f * s, 6.1f)

            alfineteSimples(lapis, px(2.555f), py(0.594f), 0.90f)
            val caminhoPin = curva(px(2.595f), py(0.622f), px(2.665f), py(0.630f), px(2.715f), py(0.578f), px(2.790f), py(0.600f), 26)
            rastro.tracejado(caminhoPin, 11f * s, 10f * s, 7.1f)
            xis(lapis, px(2.830f), py(0.602f), 11f * s)
            montanhaSimples(lapis, px(2.685f), py(0.930f), 0.76f)
            estrelinha(rastro, px(2.42f), py(0.915f), 8f * s, 5.2f)
        }
    }

    // ---------- ferramentas de traço à mão ----------

    private class Lapis(val p: Pincel, val cor: Int, val espessura: Float, val s: Float) {
        fun linha(x0: Float, y0: Float, x1: Float, y1: Float, semente: Float, amp: Float = 1.3f, esp: Float = espessura) {
            val d = hypot(x1 - x0, y1 - y0)
            val n = maxOf(4, (d / (9f * s)).toInt())
            val pts = List(n + 1) { i -> val t = i.toFloat() / n; (x0 + (x1 - x0) * t) to (y0 + (y1 - y0) * t) }
            desenhar(pts, semente, amp, fechado = false, esp = esp)
        }

        fun desenhar(pts: List<Pair<Float, Float>>, semente: Float, amp: Float = 1.4f, fechado: Boolean = false, esp: Float = espessura) {
            if (pts.size < 2) return
            val n = pts.size
            val out = FloatArray(n * 2)
            var dist = 0f
            for (i in 0 until n) {
                if (i > 0) dist += hypot(pts[i].first - pts[i - 1].first, pts[i].second - pts[i - 1].second)
                val (ax, ay) = pts[if (i == 0) (if (fechado) n - 1 else 0) else i - 1]
                val (bx, by) = pts[if (i == n - 1) (if (fechado) 0 else n - 1) else i + 1]
                val tx = bx - ax; val ty = by - ay
                val tl = hypot(tx, ty).coerceAtLeast(1e-4f)
                val nx = -ty / tl; val ny = tx / tl
                val peso = if (fechado) 1f else sin(PI * i / (n - 1)).toFloat()
                val fase = if (fechado) (2.0 * PI * i / n).toFloat() else dist * 0.040f / s
                val tremor = if (fechado) {
                    0.62f * sin(fase * 3f + semente) + 0.38f * sin(fase * 5f + semente * 2.1f)
                } else {
                    0.62f * sin(fase + semente) + 0.38f * sin(fase * 2.3f + semente * 1.9f)
                }
                val desloc = amp * s * peso * tremor
                out[i * 2] = pts[i].first + nx * desloc
                out[i * 2 + 1] = pts[i].second + ny * desloc
            }
            p.traco(out, esp, cor, fechado)
        }

        /** Anel desenhado à mão com leve transpasse no fechamento, como caneta no papel. */
        fun anelSolto(cx: Float, cy: Float, rx: Float, ry: Float, semente: Float, amp: Float = 1.8f, esp: Float = espessura) {
            val n = 44
            val inicio = semente * 0.7f
            val arco = (2.0 * PI + 0.32).toFloat()
            val pts = List(n + 1) { i ->
                val t = i.toFloat() / n
                val a = inicio + arco * t
                val dr = (0.55f * sin(a * 2f + semente) + 0.45f * cos(a * 3f - semente * 1.3f)) * amp * s
                val aberto = if (i > n - 6) (i - (n - 6)) * 0.55f * s else 0f
                (cx + (rx + dr + aberto) * cos(a)) to (cy + (ry + dr - aberto * 0.4f) * sin(a))
            }
            desenhar(pts, semente + 1.1f, amp = 0.6f, fechado = false, esp = esp)
        }

        fun tracejado(pts: List<Pair<Float, Float>>, traco: Float, vao: Float, semente: Float, cruzarX: Float? = null) {
            if (pts.size < 2) return
            val passo = traco + vao
            val dist = FloatArray(pts.size)
            for (i in 1 until pts.size) dist[i] = dist[i - 1] + hypot(pts[i].first - pts[i - 1].first, pts[i].second - pts[i - 1].second)
            val total = dist.last()
            if (total < traco) return
            var pos = 0f
            if (cruzarX != null) {
                for (i in 1 until pts.size) {
                    val x0 = pts[i - 1].first; val x1 = pts[i].first
                    if ((x0 <= cruzarX && x1 >= cruzarX) || (x1 <= cruzarX && x0 >= cruzarX)) {
                        val t = if (x1 == x0) 0f else (cruzarX - x0) / (x1 - x0)
                        val d = dist[i - 1] + (dist[i] - dist[i - 1]) * t
                        pos = ((d - traco / 2f) % passo + passo) % passo
                        break
                    }
                }
            }
            var k = 0
            while (pos < total - 4f * s) {
                val fim = minOf(pos + traco, total)
                val seg = ArrayList<Pair<Float, Float>>(6)
                val sub = maxOf(3, ((fim - pos) / (5f * s)).toInt())
                for (j in 0..sub) seg += pontoEm(pts, dist, pos + (fim - pos) * j / sub)
                desenhar(seg, semente + k * 1.37f, amp = 0.8f, fechado = false)
                pos += passo
                k++
            }
        }
    }

    private fun pontoEm(pts: List<Pair<Float, Float>>, dist: FloatArray, d: Float): Pair<Float, Float> {
        var i = 0
        while (i < dist.size - 2 && dist[i + 1] < d) i++
        val span = (dist[i + 1] - dist[i]).coerceAtLeast(1e-4f)
        val t = ((d - dist[i]) / span).coerceIn(0f, 1f)
        return (pts[i].first + (pts[i + 1].first - pts[i].first) * t) to (pts[i].second + (pts[i + 1].second - pts[i].second) * t)
    }

    private fun curva(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, n: Int): List<Pair<Float, Float>> =
        List(n + 1) { i ->
            val t = i.toFloat() / n; val u = 1f - t
            val x = u * u * u * x0 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x3
            val y = u * u * u * y0 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y3
            x to y
        }

    private fun juntar(partes: List<List<Pair<Float, Float>>>): List<Pair<Float, Float>> {
        val r = ArrayList<Pair<Float, Float>>()
        for (parte in partes) if (r.isEmpty()) r.addAll(parte) else r.addAll(parte.drop(1))
        return r
    }

    private fun circulo(cx: Float, cy: Float, rx: Float, ry: Float = rx, n: Int = 32): List<Pair<Float, Float>> =
        List(n) { i -> val a = (2.0 * PI * i / n).toFloat(); (cx + rx * cos(a)) to (cy + ry * sin(a)) }

    private fun arco(cx: Float, cy: Float, rx: Float, ry: Float, a0: Float, a1: Float, n: Int): List<Pair<Float, Float>> =
        List(n + 1) { i -> val a = a0 + (a1 - a0) * i / n; (cx + rx * cos(a)) to (cy + ry * sin(a)) }

    private fun lerp(a: Pair<Float, Float>, b: Pair<Float, Float>, t: Float) =
        (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)

    // ---------- ilustrações do estilo Caderno (Passeio principal) ----------

    private fun solCaderno(l: Lapis, fino: Lapis, cx: Float, cy: Float, r: Float) {
        l.anelSolto(cx, cy, r, r * 0.96f, semente = 0.9f, amp = 2.1f)
        // leve anel interno parcial para dar calor de desenho à mão
        fino.desenhar(arco(cx, cy, r * 0.76f, r * 0.74f, 0.4f, 2.5f, 18), semente = 2.1f, amp = 1.1f)
        fino.desenhar(arco(cx, cy, r * 0.76f, r * 0.74f, 3.6f, 5.2f, 14), semente = 4.3f, amp = 1.0f)
        val raios = 12
        for (i in 0 until raios) {
            val a = (2.0 * PI * i / raios - 0.22 + 0.05 * sin(i * 2.1)).toFloat()
            val longo = i % 2 == 0
            val d0 = r + (if (longo) 12f else 13f) * l.s
            val d1 = r + (if (longo) 38f else 24f) * l.s
            val x0 = cx + d0 * cos(a); val y0 = cy + d0 * sin(a)
            val x1 = cx + d1 * cos(a); val y1 = cy + d1 * sin(a)
            if (longo) {
                // raios maiores levemente ondulados à mão
                val nx = -sin(a); val ny = cos(a)
                val mid = ((d0 + d1) / 2f)
                val onda = (if (i % 4 == 0) 5.5f else -5.5f) * l.s
                val pts = curva(x0, y0, cx + (d0 + (d1 - d0) * 0.35f) * cos(a) + nx * onda, cy + (d0 + (d1 - d0) * 0.35f) * sin(a) + ny * onda,
                    cx + mid * cos(a) - nx * onda * 0.7f, cy + mid * sin(a) - ny * onda * 0.7f, x1, y1, 10)
                l.desenhar(pts, semente = 1.5f + i * 1.3f, amp = 0.7f)
            } else {
                l.linha(x0, y0, x1, y1, semente = 3.1f + i * 1.7f, amp = 0.9f, esp = l.espessura * 0.85f)
            }
        }
    }

    private fun nuvemCaderno(l: Lapis, fino: Lapis, cx: Float, cy: Float, tam: Float) {
        val k = l.s * tam
        fun c(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) =
            curva(cx + x0 * k, cy + y0 * k, cx + x1 * k, cy + y1 * k, cx + x2 * k, cy + y2 * k, cx + x3 * k, cy + y3 * k, 18)
        val contorno = juntar(listOf(
            c(-72f, 24f, -26f, 29f, 26f, 28f, 70f, 22f),
            c(70f, 22f, 94f, 17f, 92f, -12f, 64f, -14f),
            c(64f, -14f, 62f, -44f, 26f, -48f, 10f, -28f),
            c(10f, -28f, -4f, -58f, -50f, -52f, -52f, -16f),
            c(-52f, -16f, -88f, -16f, -92f, 20f, -72f, 24f),
        )).dropLast(1)
        l.desenhar(contorno, semente = 2.7f + tam, amp = 1.5f * tam, fechado = true)
        // dobras internas fofas
        l.desenhar(c(10f, -28f, 2f, -18f, 0f, -11f, -8f, -7f), semente = 5.1f + tam, amp = 0.8f * tam, esp = l.espessura * 0.82f)
        l.desenhar(c(-52f, -16f, -44f, -10f, -42f, -4f, -46f, 2f), semente = 7.3f + tam, amp = 0.7f * tam, esp = l.espessura * 0.78f)
        // hachura suave na barriga da nuvem, sempre contida dentro do contorno
        fino.desenhar(c(-56f, 15f, -18f, 19f, 20f, 18f, 54f, 13f), semente = 4.4f + tam, amp = 0.8f * tam)
        for (i in 0..6) {
            val bx = -48f + i * 15.5f
            fino.linha(cx + bx * k, cy + 16.5f * k, cx + (bx + 5f) * k, cy + 21.5f * k, semente = 1.1f + i, amp = 0.35f * tam)
        }
    }

    private fun aviaoCaderno(l: Lapis, fino: Lapis, cx: Float, cy: Float, angulo: Float, tam: Float) {
        val k = l.s * tam
        val ca = cos(angulo); val sa = sin(angulo)
        fun t(x: Float, y: Float): Pair<Float, Float> = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val bico = t(58f, 0f)
        val asaCima = t(-48f, -31f)
        val vincoCima = t(-22f, -2f)
        val quilha = t(-25f, 23f)
        val vincoBaixo = t(-11f, 8f)
        val asaBaixo = t(-10f, 30f)

        fun seg(a: Pair<Float, Float>, b: Pair<Float, Float>, sem: Float) = l.linha(a.first, a.second, b.first, b.second, sem, amp = 1.0f * tam)
        seg(asaCima, bico, 1.1f)
        seg(asaCima, vincoCima, 1.9f)
        seg(bico, vincoCima, 2.7f)
        seg(vincoCima, quilha, 3.5f)
        seg(quilha, vincoBaixo, 4.3f)
        seg(bico, vincoBaixo, 5.1f)
        seg(bico, asaBaixo, 5.9f)
        seg(asaBaixo, vincoBaixo, 6.7f)
        // hachura fina na dobra de sombra debaixo do avião
        for (i in 1..4) {
            val f = i / 5.2f
            val a = lerp(bico, vincoCima, 0.35f + f * 0.58f)
            val b = lerp(bico, quilha, 0.38f + f * 0.55f)
            fino.linha(a.first, a.second, b.first, b.second, semente = 2.2f + i, amp = 0.4f * tam)
        }
    }

    private fun bussolaCaderno(l: Lapis, fino: Lapis, cx: Float, cy: Float, r: Float) {
        // argolinha superior de bússola de bolso
        l.desenhar(arco(cx, cy - r - 6.5f * l.s, 8.5f * l.s, 8f * l.s, -3.55f, 0.42f, 18), semente = 1.7f, amp = 0.6f)
        // anel externo solto + anel interno delicado
        l.anelSolto(cx, cy, r, r * 0.99f, semente = 2.4f, amp = 1.6f)
        fino.desenhar(circulo(cx, cy, r * 0.86f, r * 0.85f, 44), semente = 5.1f, amp = 1.1f, fechado = true)
        // 16 risquinhos de mostrador entre os dois anéis
        for (i in 0 until 16) {
            val a = (i * PI / 8.0).toFloat()
            val principal = i % 4 == 0
            val r0 = r * (if (principal) 0.76f else if (i % 2 == 0) 0.81f else 0.86f)
            val r1 = r * 0.97f
            (if (principal) l else fino).linha(cx + r0 * cos(a), cy + r0 * sin(a), cx + r1 * cos(a), cy + r1 * sin(a), 1.3f + i, amp = 0.35f)
        }
        // estrela de 4 pontas diagonais menores (NE, SE, SO, NO)
        val diag = r * 0.44f
        val dBase = r * 0.12f
        for (i in 0 until 4) {
            val a = (PI / 4.0 + i * PI / 2.0).toFloat()
            val tip = (cx + diag * cos(a)) to (cy + diag * sin(a))
            val p1 = (cx + dBase * cos(a - 0.65f)) to (cy + dBase * sin(a - 0.65f))
            val p2 = (cx + dBase * cos(a + 0.65f)) to (cy + dBase * sin(a + 0.65f))
            fino.linha(p1.first, p1.second, tip.first, tip.second, 3.1f + i, amp = 0.5f)
            fino.linha(tip.first, tip.second, p2.first, p2.second, 4.7f + i, amp = 0.5f)
        }
        // rosa principal de 4 pontas (N, S, L, O) com metade direita hachurada
        val ponta = r * 0.70f
        val base = r * 0.17f
        val centro = cx to cy
        for (i in 0 until 4) {
            val a = (-PI / 2.0 + i * PI / 2.0).toFloat()
            val tip = (cx + ponta * cos(a)) to (cy + ponta * sin(a))
            val esq = (cx + base * cos(a - PI.toFloat() / 4f)) to (cy + base * sin(a - PI.toFloat() / 4f))
            val dir = (cx + base * cos(a + PI.toFloat() / 4f)) to (cy + base * sin(a + PI.toFloat() / 4f))
            l.linha(esq.first, esq.second, tip.first, tip.second, 1.8f + i, amp = 0.6f)
            l.linha(tip.first, tip.second, dir.first, dir.second, 2.9f + i, amp = 0.6f)
            fino.linha(cx, cy, tip.first, tip.second, 5.2f + i, amp = 0.4f)
            // hachura na metade sombreada de cada ponta
            for (h in 1..4) {
                val f = h / 5.4f
                val a1 = lerp(centro, tip, f)
                val a2 = lerp(dir, tip, f)
                fino.linha(a1.first, a1.second, a2.first, a2.second, 6.1f + i + h * 0.5f, amp = 0.3f)
            }
        }
        // miolo
        l.desenhar(circulo(cx, cy, r * 0.08f, r * 0.08f, 16), semente = 4.2f, amp = 0.3f, fechado = true)
        // letra N feita à mão acima da argola, com respiro limpo
        val ny = cy - r - 34f * l.s
        val nw = 7.5f * l.s; val nh = 9.5f * l.s
        l.desenhar(listOf((cx - nw) to (ny + nh), (cx - nw) to (ny - nh), (cx + nw) to (ny + nh), (cx + nw) to (ny - nh)),
            semente = 3.3f, amp = 0.6f, fechado = false, esp = l.espessura * 0.85f)
    }

    private fun cordilheira(l: Lapis, fino: Lapis, cx: Float, cy: Float, tam: Float) {
        val k = l.s * tam
        fun x(v: Float) = cx + v * k
        fun y(v: Float) = cy + v * k
        val baseY = y(34f)

        // pico central alto (curvas orgânicas em vez de retas rígidas)
        val p1Topo = x(-28f) to y(-58f)
        val p1Esq = curva(x(-128f), baseY, x(-94f), y(10f), x(-58f), y(-28f), p1Topo.first, p1Topo.second, 18)
        val p1Dir = curva(p1Topo.first, p1Topo.second, x(-2f), y(-28f), x(34f), y(4f), x(68f), baseY, 18)
        l.desenhar(p1Esq, 1.4f, amp = 1.6f * tam)
        l.desenhar(p1Dir, 2.3f, amp = 1.6f * tam)
        // aresta central da sombra no pico principal
        val crista1 = curva(p1Topo.first, p1Topo.second, x(-34f), y(-24f), x(-16f), y(2f), x(-22f), baseY, 14)
        fino.desenhar(crista1, 3.1f, amp = 1.2f * tam)
        // hachura diagonal na encosta sombreada direita do pico principal
        for (i in 1..7) {
            val t = 0.18f + i * 0.10f
            val a = crista1[(t * (crista1.size - 1)).toInt().coerceIn(0, crista1.lastIndex)]
            val b = p1Dir[((t + 0.06f) * (p1Dir.size - 1)).toInt().coerceIn(0, p1Dir.lastIndex)]
            val meio = lerp(a, b, 0.76f)
            fino.linha(a.first, a.second, meio.first, meio.second, 4.1f + i, amp = 0.6f * tam)
        }
        // neve no pico principal
        l.desenhar(listOf(x(-58f) to y(-28f), x(-44f) to y(-19f), x(-30f) to y(-28f), x(-16f) to y(-17f), x(-2f) to y(-26f)),
            semente = 6.2f, amp = 0.8f * tam, esp = l.espessura * 0.78f)

        // pico direito saindo de trás do principal
        val p2Topo = x(92f) to y(-40f)
        val p2Esq = curva(x(34f), y(-2f), x(54f), y(-14f), x(74f), y(-28f), p2Topo.first, p2Topo.second, 12)
        val p2Dir = curva(p2Topo.first, p2Topo.second, x(120f), y(-14f), x(150f), y(10f), x(182f), baseY, 16)
        l.desenhar(p2Esq, 5.1f, amp = 1.3f * tam)
        l.desenhar(p2Dir, 6.4f, amp = 1.5f * tam)
        val crista2 = curva(p2Topo.first, p2Topo.second, x(86f), y(-10f), x(98f), y(12f), x(94f), baseY, 12)
        fino.desenhar(crista2, 7.2f, amp = 1.0f * tam)
        for (i in 1..5) {
            val t = 0.20f + i * 0.13f
            val a = crista2[(t * (crista2.size - 1)).toInt().coerceIn(0, crista2.lastIndex)]
            val b = p2Dir[((t + 0.07f) * (p2Dir.size - 1)).toInt().coerceIn(0, p2Dir.lastIndex)]
            val meio = lerp(a, b, 0.72f)
            fino.linha(a.first, a.second, meio.first, meio.second, 8.1f + i, amp = 0.5f * tam)
        }
        l.desenhar(listOf(x(70f) to y(-24f), x(82f) to y(-17f), x(94f) to y(-24f), x(108f) to y(-15f), x(116f) to y(-20f)),
            semente = 8.9f, amp = 0.7f * tam, esp = l.espessura * 0.75f)

        // morro suave à esquerda
        l.desenhar(curva(x(-228f), baseY, x(-196f), y(4f), x(-168f), y(-16f), x(-144f), y(-18f), 14), 3.7f, amp = 1.2f * tam)
        l.desenhar(curva(x(-144f), y(-18f), x(-128f), y(-16f), x(-114f), y(-6f), x(-102f), y(6f), 10), 4.6f, amp = 1.0f * tam)

        // pinheiros desenhados à mão no pé da serra
        pinheiro(l, fino, x(-198f), baseY, 26f * k, 1.2f)
        pinheiro(l, fino, x(-174f), baseY, 34f * k, 2.7f)
        pinheiro(l, fino, x(198f), baseY, 30f * k, 4.1f)
        pinheiro(l, fino, x(218f), baseY, 22f * k, 5.5f)

        // traço de chão irregular que vai sumindo nas pontas
        l.desenhar(curva(x(-248f), baseY, x(-90f), y(37f), x(80f), y(32f), x(242f), baseY, 28), 2.9f, amp = 1.2f * tam)
        fino.linha(x(-160f), y(43f), x(-40f), y(42f), 5.3f, amp = 0.9f * tam)
        fino.linha(x(52f), y(43f), x(148f), y(41f), 6.8f, amp = 0.9f * tam)
    }

    private fun serraMenor(l: Lapis, fino: Lapis, cx: Float, cy: Float, tam: Float) {
        val k = l.s * tam
        fun x(v: Float) = cx + v * k
        fun y(v: Float) = cy + v * k
        val baseY = y(30f)

        // dois picos suaves com hachura e uma estradinha sinuosa
        val p1 = x(-44f) to y(-44f)
        val e1 = curva(x(-128f), baseY, x(-98f), y(6f), x(-68f), y(-22f), p1.first, p1.second, 16)
        val d1 = curva(p1.first, p1.second, x(-18f), y(-18f), x(10f), y(8f), x(38f), baseY, 16)
        l.desenhar(e1, 2.1f, amp = 1.4f * tam)
        l.desenhar(d1, 3.4f, amp = 1.4f * tam)
        val c1 = curva(p1.first, p1.second, x(-48f), y(-16f), x(-36f), y(8f), x(-40f), baseY, 12)
        fino.desenhar(c1, 4.2f, amp = 0.9f * tam)
        for (i in 1..5) {
            val t = 0.20f + i * 0.13f
            val a = c1[(t * (c1.size - 1)).toInt().coerceIn(0, c1.lastIndex)]
            val b = d1[((t + 0.07f) * (d1.size - 1)).toInt().coerceIn(0, d1.lastIndex)]
            val meio = lerp(a, b, 0.72f)
            fino.linha(a.first, a.second, meio.first, meio.second, 5.1f + i, amp = 0.5f * tam)
        }
        l.desenhar(listOf(x(-68f) to y(-20f), x(-55f) to y(-14f), x(-44f) to y(-21f), x(-31f) to y(-13f), x(-22f) to y(-18f)),
            semente = 6.7f, amp = 0.7f * tam, esp = l.espessura * 0.75f)

        val p2 = x(62f) to y(-32f)
        l.desenhar(curva(x(16f), y(4f), x(34f), y(-10f), x(48f), y(-22f), p2.first, p2.second, 12), 5.6f, amp = 1.2f * tam)
        val d2 = curva(p2.first, p2.second, x(86f), y(-10f), x(110f), y(10f), x(134f), baseY, 14)
        l.desenhar(d2, 6.8f, amp = 1.3f * tam)
        val c2 = curva(p2.first, p2.second, x(58f), y(-8f), x(66f), y(12f), x(62f), baseY, 10)
        fino.desenhar(c2, 7.5f, amp = 0.8f * tam)
        for (i in 1..4) {
            val t = 0.22f + i * 0.16f
            val a = c2[(t * (c2.size - 1)).toInt().coerceIn(0, c2.lastIndex)]
            val b = d2[((t + 0.08f) * (d2.size - 1)).toInt().coerceIn(0, d2.lastIndex)]
            val meio = lerp(a, b, 0.70f)
            fino.linha(a.first, a.second, meio.first, meio.second, 8.3f + i, amp = 0.4f * tam)
        }

        pinheiro(l, fino, x(-144f), baseY, 26f * k, 3.1f)
        pinheiro(l, fino, x(150f), baseY, 28f * k, 6.2f)
        l.desenhar(curva(x(-168f), baseY, x(-40f), y(33f), x(50f), y(28f), x(174f), baseY, 24), 4.1f, amp = 1.1f * tam)
        fino.linha(x(-84f), y(38f), x(78f), y(37f), 7.9f, amp = 0.8f * tam)
    }

    private fun pinheiro(l: Lapis, fino: Lapis, x: Float, baseY: Float, h: Float, semente: Float) {
        val w = h * 0.38f
        // tronco
        l.linha(x, baseY, x, baseY - h * 0.24f, semente, amp = 0.4f, esp = l.espessura * 0.78f)
        // três camadas soltas de galhos
        val topo = baseY - h
        for (i in 0..2) {
            val y1 = baseY - h * (0.22f + i * 0.24f)
            val y0 = baseY - h * (0.58f + i * 0.21f)
            val lar = w * (1.0f - i * 0.24f)
            l.desenhar(listOf((x - lar) to y1, x to maxOf(topo, y0), (x + lar) to y1), semente + i * 1.3f, amp = 0.5f, esp = l.espessura * 0.78f)
        }
        fino.linha(x, baseY - h * 0.22f, x, topo + h * 0.14f, semente + 4.1f, amp = 0.4f)
    }

    private fun alfineteCaderno(l: Lapis, fino: Lapis, cx: Float, cy: Float, tam: Float) {
        val k = l.s * tam
        val r = 28f * k
        val hy = cy - 12f * k
        val pontaY = cy + 44f * k
        val nArc = 28
        val aIni = (20.0 * PI / 180.0).toFloat()
        val aFim = (-200.0 * PI / 180.0).toFloat()
        val cabeca = List(nArc + 1) { i -> val a = aIni + (aFim - aIni) * i / nArc; (cx + r * cos(a)) to (hy + r * sin(a)) }
        val esq = cabeca.last(); val dir = cabeca.first()
        val desceEsq = curva(esq.first, esq.second, cx - 23f * k, cy + 12f * k, cx - 8f * k, cy + 29f * k, cx, pontaY, 14)
        val sobeDir = curva(cx, pontaY, cx + 8f * k, cy + 29f * k, cx + 23f * k, cy + 12f * k, dir.first, dir.second, 14)
        l.desenhar(juntar(listOf(cabeca, desceEsq, sobeDir)).dropLast(1), semente = 4.4f, amp = 1.2f * tam, fechado = true)
        // furo central solto
        l.anelSolto(cx, hy, 10.5f * k, 10.5f * k, semente = 7.2f, amp = 0.8f * tam, esp = l.espessura * 0.85f)
        // leve sombra riscada na borda direita do alfinete
        fino.desenhar(arco(cx, hy, r * 0.78f, r * 0.78f, -0.85f, 0.35f, 14), semente = 3.2f, amp = 0.6f * tam)
        for (i in 0..3) {
            val yy = cy + (4f + i * 7.5f) * k
            val xr = (17f - i * 3.8f) * k
            fino.linha(cx + xr * 0.55f, yy, cx + xr, yy - 2f * k, 5.1f + i, amp = 0.3f * tam)
        }
        // dois anéis discretos no chão sob a ponta
        fino.desenhar(arco(cx, pontaY + 2f * k, 16f * k, 5f * k, -0.35f, (2.0 * PI - 0.55).toFloat(), 20), semente = 9.1f, amp = 0.5f * tam)
        fino.desenhar(arco(cx, pontaY + 2.5f * k, 26f * k, 8f * k, 0.25f, 2.85f, 18), semente = 2.6f, amp = 0.6f * tam)
    }

    private fun passaro(l: Lapis, cx: Float, cy: Float, tam: Float, ang: Float, semente: Float) {
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa)) to (cy + (x * sa + y * ca))
        val esq = curva(t(-tam, 0.1f * tam).first, t(-tam, 0.1f * tam).second,
            t(-0.55f * tam, -0.55f * tam).first, t(-0.55f * tam, -0.55f * tam).second,
            t(-0.18f * tam, -0.30f * tam).first, t(-0.18f * tam, -0.30f * tam).second, cx, cy, 10)
        val dir = curva(cx, cy,
            t(0.18f * tam, -0.32f * tam).first, t(0.18f * tam, -0.32f * tam).second,
            t(0.55f * tam, -0.52f * tam).first, t(0.55f * tam, -0.52f * tam).second,
            t(tam, 0.08f * tam).first, t(tam, 0.08f * tam).second, 10)
        l.desenhar(juntar(listOf(esq, dir)), semente, amp = 0.6f, esp = l.espessura * 0.78f)
    }

    private fun xisCaderno(l: Lapis, fino: Lapis, cx: Float, cy: Float, r: Float) {
        l.linha(cx - r, cy - r * 0.92f, cx + r, cy + r * 0.95f, 5.1f, amp = 0.9f)
        l.linha(cx + r * 0.95f, cy - r, cx - r * 0.92f, cy + r, 6.4f, amp = 0.9f)
        fino.desenhar(circulo(cx, cy, r * 1.45f, r * 1.38f, 24), semente = 2.9f, amp = 0.9f, fechado = true)
    }

    // ---------- ilustrações da opção Simples ----------

    private fun solSimples(l: Lapis, cx: Float, cy: Float, r: Float) {
        l.desenhar(circulo(cx, cy, r, r * 0.96f, 34), semente = 0.8f, amp = 1.7f, fechado = true)
        val raios = 9
        for (i in 0 until raios) {
            val a = (2.0 * PI * i / raios - 0.35 + 0.06 * sin(i * 2.3)).toFloat()
            val d0 = r + 11f * l.s
            val d1 = r + (if (i % 2 == 0) 29f else 20f) * l.s
            l.linha(cx + d0 * cos(a), cy + d0 * sin(a), cx + d1 * cos(a), cy + d1 * sin(a), semente = 2f + i * 1.7f, amp = 1.0f)
        }
    }

    private fun nuvemSimples(l: Lapis, cx: Float, cy: Float, tam: Float) {
        val k = l.s * tam
        fun c(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) =
            curva(cx + x0 * k, cy + y0 * k, cx + x1 * k, cy + y1 * k, cx + x2 * k, cy + y2 * k, cx + x3 * k, cy + y3 * k, 16)
        val contorno = juntar(listOf(
            c(-64f, 24f, -20f, 28f, 24f, 26f, 64f, 22f),
            c(64f, 22f, 84f, 18f, 82f, -10f, 56f, -12f),
            c(56f, -12f, 54f, -38f, 22f, -44f, 6f, -26f),
            c(6f, -26f, -6f, -52f, -46f, -46f, -48f, -14f),
            c(-48f, -14f, -80f, -12f, -82f, 20f, -64f, 24f),
        )).dropLast(1)
        l.desenhar(contorno, semente = 3.1f + tam, amp = 1.2f * tam, fechado = true)
        l.desenhar(c(6f, -26f, 0f, -18f, -2f, -12f, -8f, -8f), semente = 6.2f + tam, amp = 0.7f * tam, fechado = false)
    }

    private fun aviaoSimples(l: Lapis, cx: Float, cy: Float, angulo: Float, tam: Float) {
        val k = l.s * tam
        val ca = cos(angulo); val sa = sin(angulo)
        fun t(x: Float, y: Float): Pair<Float, Float> = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val bico = t(56f, 0f)
        val asaCima = t(-46f, -30f)
        val vincoCima = t(-22f, -2f)
        val quilha = t(-24f, 22f)
        val vincoBaixo = t(-12f, 8f)
        val asaBaixo = t(-12f, 29f)
        fun seg(a: Pair<Float, Float>, b: Pair<Float, Float>, sem: Float) = l.linha(a.first, a.second, b.first, b.second, sem, amp = 1.0f * tam)
        seg(asaCima, bico, 1.1f); seg(asaCima, vincoCima, 1.9f); seg(bico, vincoCima, 2.7f)
        seg(vincoCima, quilha, 3.5f); seg(quilha, vincoBaixo, 4.3f)
        seg(bico, vincoBaixo, 5.1f); seg(bico, asaBaixo, 5.9f); seg(asaBaixo, vincoBaixo, 6.7f)
    }

    private fun alfineteSimples(l: Lapis, cx: Float, cy: Float, tam: Float) {
        val k = l.s * tam
        val r = 27f * k; val hy = cy - 12f * k; val pontaY = cy + 43f * k
        val nArc = 26; val aIni = (20.0 * PI / 180.0).toFloat(); val aFim = (-200.0 * PI / 180.0).toFloat()
        val cabeca = List(nArc + 1) { i -> val a = aIni + (aFim - aIni) * i / nArc; (cx + r * cos(a)) to (hy + r * sin(a)) }
        val esq = cabeca.last(); val dir = cabeca.first()
        val desceEsq = curva(esq.first, esq.second, cx - 22f * k, cy + 12f * k, cx - 8f * k, cy + 28f * k, cx, pontaY, 14)
        val sobeDir = curva(cx, pontaY, cx + 8f * k, cy + 28f * k, cx + 22f * k, cy + 12f * k, dir.first, dir.second, 14)
        l.desenhar(juntar(listOf(cabeca, desceEsq, sobeDir)).dropLast(1), semente = 4.4f, amp = 1.0f * tam, fechado = true)
        l.desenhar(circulo(cx, hy, 10.5f * k, 10.5f * k, 22), semente = 7.2f, amp = 0.8f * tam, fechado = true)
        val chao = List(20) { i -> val a = (-0.25f + (2.0 * PI - 0.5).toFloat() * i / 19); (cx + 18f * k * cos(a)) to (pontaY + 2f * k + 5.5f * k * sin(a)) }
        l.desenhar(chao, semente = 9.1f, amp = 0.6f * tam, fechado = false, esp = l.espessura * 0.82f)
    }

    private fun montanhaSimples(l: Lapis, cx: Float, cy: Float, tam: Float) {
        val k = l.s * tam
        fun x(v: Float) = cx + v * k
        fun y(v: Float) = cy + v * k
        l.linha(x(-88f), y(34f), x(-16f), y(-42f), 1.4f, 1.3f * tam)
        l.linha(x(-16f), y(-42f), x(52f), y(34f), 2.8f, 1.3f * tam)
        l.linha(x(18f), y(-4f), x(56f), y(-26f), 4.1f, 1.1f * tam)
        l.linha(x(56f), y(-26f), x(102f), y(34f), 5.3f, 1.1f * tam)
        l.linha(x(-114f), y(34f), x(-82f), y(4f), 6.2f, 1.0f * tam)
        l.linha(x(-82f), y(4f), x(-64f), y(15f), 7.1f, 0.9f * tam)
        l.desenhar(listOf(x(-39f) to y(-18f), x(-27f) to y(-11f), x(-17f) to y(-19f), x(-6f) to y(-10f), x(5f) to y(-17f)),
            semente = 8.4f, amp = 0.7f * tam, fechado = false, esp = l.espessura * 0.85f)
        l.desenhar(listOf(x(42f) to y(-16f), x(52f) to y(-11f), x(60f) to y(-16f), x(69f) to y(-10f)),
            semente = 9.6f, amp = 0.6f * tam, fechado = false, esp = l.espessura * 0.85f)
        l.linha(x(-124f), y(34f), x(114f), y(34f), 3.7f, 1.1f * tam)
    }

    private fun bussolaSimples(l: Lapis, cx: Float, cy: Float, r: Float) {
        l.desenhar(circulo(cx, cy, r, r * 0.98f, 40), semente = 2.2f, amp = 1.5f, fechado = true)
        for (i in 0 until 8) {
            val a = (i * PI / 4.0).toFloat()
            val r0 = r * (if (i % 2 == 0) 0.82f else 0.90f); val r1 = r * 0.98f
            l.linha(cx + r0 * cos(a), cy + r0 * sin(a), cx + r1 * cos(a), cy + r1 * sin(a), 1.5f + i, amp = 0.4f)
        }
        val ang = -0.68f; val ca = cos(ang); val sa = sin(ang)
        fun pt(u: Float, v: Float) = (cx + (u * ca - v * sa)) to (cy + (u * sa + v * ca))
        val n = pt(r * 0.66f, 0f); val s = pt(-r * 0.66f, 0f); val e = pt(0f, r * 0.17f); val o = pt(0f, -r * 0.17f)
        l.desenhar(listOf(n, e, s, o), semente = 5.5f, amp = 0.8f, fechado = true)
        l.linha(e.first, e.second, o.first, o.second, 6.8f, amp = 0.4f)
        val h1 = pt(r * 0.24f, -r * 0.10f); val h2 = pt(r * 0.24f, r * 0.10f)
        l.linha(h1.first, h1.second, h2.first, h2.second, 7.4f, amp = 0.3f)
        val h3 = pt(r * 0.42f, -r * 0.06f); val h4 = pt(r * 0.42f, r * 0.06f)
        l.linha(h3.first, h3.second, h4.first, h4.second, 8.1f, amp = 0.3f)
        l.desenhar(circulo(cx, cy, r * 0.08f, r * 0.08f, 14), semente = 4.2f, amp = 0.3f, fechado = true)
        val ny = cy - r - 18f * l.s; val nw = 6.5f * l.s; val nh = 8.5f * l.s
        l.desenhar(listOf((cx - nw) to (ny + nh), (cx - nw) to (ny - nh), (cx + nw) to (ny + nh), (cx + nw) to (ny - nh)),
            semente = 3.3f, amp = 0.5f, fechado = false, esp = l.espessura * 0.85f)
    }

    private fun estrelinha(l: Lapis, cx: Float, cy: Float, r: Float, semente: Float) {
        l.linha(cx - r, cy, cx + r, cy, semente, amp = 0.5f)
        l.linha(cx, cy - r * 1.15f, cx, cy + r * 1.15f, semente + 1.1f, amp = 0.5f)
    }

    private fun xis(l: Lapis, cx: Float, cy: Float, r: Float) {
        l.linha(cx - r, cy - r, cx + r, cy + r, 5.1f, amp = 0.6f)
        l.linha(cx + r, cy - r, cx - r, cy + r, 6.4f, amp = 0.6f)
    }
}
