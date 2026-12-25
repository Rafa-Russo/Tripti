package com.russo.tripti.core

enum class Fonte(val arquivo: String) {
    VISOR("B612Mono-Bold.ttf"),
    MAO("ReenieBeanie.ttf"),
    FORTE("BarlowCondensed-SemiBold.ttf"),
    MEDIA("BarlowCondensed-Medium.ttf"),
}

/** Superfície de desenho mínima. O app usa o Canvas do Android; os testes usam Java2D no computador. */
interface Pincel {
    fun retangulo(x: Float, y: Float, w: Float, h: Float, cor: Int)
    fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int)
    fun largura(s: String, fonte: Fonte, tamanho: Float): Float
}

/**
 * Desenho dos estilos, em pixels finais e com origem no canto do bloco.
 *
 * Duas regras valem para qualquer estilo novo:
 * 1. texto pequeno é sempre neutro (branco, preto ou cinza), porque a compressão do Instagram
 *    borra letra pequena colorida;
 * 2. texto fica inteiro no primeiro slide do bloco, para nunca ser cortado ao passar.
 */
object Cartoes {
    const val BARRA_VISOR = 150
    private const val BRANCO = 0xFFFFFFFF.toInt()
    private const val PRETO = 0xFF000000.toInt()

    /** Fundo, desenhado antes da foto. */
    fun fundo(p: Pincel, b: Bloco, altura: Int) {
        val w = (b.slides * LARGURA).toFloat()
        val h = altura.toFloat()
        if (b.liso) { p.retangulo(0f, 0f, w, h, b.papel.cor); return }
        p.retangulo(0f, 0f, w, h, if (b.estilo == Estilo.VISOR || b.estilo == Estilo.CHEIA) PRETO else b.papel.cor)
        if (b.estilo == Estilo.POLAROID) {
            // o papel da polaroid é sempre branco; o fundo escolhido aparece em volta
            val q = Layout.quadro(b, altura)
            val m = 48f
            val borda = when (b.papel) { Papel.BRANCO -> 0xFFDDDDDD.toInt(); Papel.CINZA -> 0xFFBDBDBD.toInt(); Papel.PRETO -> BRANCO }
            p.retangulo(q.x - m - 2, q.y - m - 2, q.w + 2 * m + 4, q.h + m + 262 + 4, borda)
            p.retangulo(q.x - m, q.y - m, q.w + 2 * m, q.h + m + 262, BRANCO)
        }
    }

    /** Marcas e textos, desenhados depois da foto. */
    fun frente(p: Pincel, b: Bloco, altura: Int) {
        if (b.liso) return
        when (b.estilo) {
            Estilo.VISOR -> visor(p, b, altura)
            Estilo.POLAROID -> polaroid(p, b, altura)
            Estilo.MINIMA -> minima(p, b, altura)
            else -> Unit
        }
    }

    /** Borda de uma foto solta, desenhada antes dela. */
    fun borda(p: Pincel, s: Solta, q: Ret) {
        val m = Layout.borda(s)
        if (m > 0) p.retangulo((q.x - m).toFloat(), (q.y - m).toFloat(), (q.w + 2 * m).toFloat(), (q.h + 2 * m).toFloat(), s.borda.cor)
    }

    private fun visor(p: Pincel, b: Bloco, altura: Int) {
        val q = Layout.quadro(b, altura)
        val m = 64f; val braco = 84f; val e = 5f
        val x1 = q.x + m; val y1 = q.y + m; val x2 = q.x + q.w - m; val y2 = q.y + q.h - m
        fun marca(x: Float, y: Float, w: Float, h: Float) {
            p.retangulo(x - 1.5f, y - 1.5f, w + 3, h + 3, 0x55000000) // contorno para ler sobre céu claro
            p.retangulo(x, y, w, h, BRANCO)
        }
        for ((cx, dx) in listOf(x1 to 1, x2 to -1)) for ((cy, dy) in listOf(y1 to 1, y2 to -1)) {
            marca(if (dx > 0) cx else cx - braco, if (dy > 0) cy else cy - e, braco, e)
            marca(if (dx > 0) cx else cx - e, if (dy > 0) cy else cy - braco, e, braco)
        }
        // barra de leitura, como a do visor de uma câmera: velocidade, abertura, régua e ISO
        val meio = altura - BARRA_VISOR / 2f
        val f = b.ficha
        val partes = listOfNotNull(f.velocidade, f.abertura?.uppercase(), f.focal).filter { it.isNotBlank() }
        val iso = f.iso?.takeIf { it.isNotBlank() }
        val m2 = 64f
        val larg = LARGURA - 2 * m2
        val regua = if (f.compensacao != null) 250f else 0f
        var tam = 40f
        fun total(t: Float) = (partes + listOfNotNull(iso)).sumOf { p.largura(it, Fonte.VISOR, t).toDouble() }.toFloat()
        val itens = partes.size + (if (iso != null) 1 else 0) + (if (regua > 0) 1 else 0)
        if (itens == 0) return
        while (tam > 20f && total(tam) + regua + 34f * (itens - 1) > larg) tam -= 1f
        val vao = if (itens > 1) ((larg - total(tam) - regua) / (itens - 1)) else 0f
        val base = meio + tam * 0.36f
        var x = m2
        for (s in partes) { p.texto(s, x, base, Fonte.VISOR, tam, BRANCO); x += p.largura(s, Fonte.VISOR, tam) + vao }
        f.compensacao?.let { ev ->
            for (i in -9..9) {
                val inteiro = i % 3 == 0
                val tx = x + regua / 2 + i * (regua - 8) / 18
                p.retangulo(tx - 1.5f, meio - (if (inteiro) 16f else 7f), 3f, if (inteiro) 20f else 11f, BRANCO)
            }
            val px = x + regua / 2 + ev.coerceIn(-3.0, 3.0).toFloat() * (regua - 8) / 6
            for (k in 0 until 9) p.retangulo(px - 1f - k, meio + 12f + k * 1.4f, 2f + 2f * k, 1.6f, BRANCO)
            x += regua + vao
        }
        if (iso != null) p.texto(iso, x, base, Fonte.VISOR, tam, BRANCO)
    }

    private fun polaroid(p: Pincel, b: Bloco, altura: Int) {
        val q = Layout.quadro(b, altura)
        val tinta = 0xFF23252B.toInt()
        val larg = (LARGURA - 2 * 120).toFloat()
        val a = b.ficha.ajustes().joinToString(", ")
        val c = listOfNotNull(b.ficha.camera, b.ficha.lente).filter { it.isNotBlank() }.joinToString(" + ")
        val y = (q.y + q.h).toFloat()
        if (a.isNotEmpty()) cabe(p, a, q.x.toFloat(), y + (if (c.isEmpty()) 150f else 112f), Fonte.MAO, 96f, larg, tinta)
        if (c.isNotEmpty()) cabe(p, c, q.x.toFloat(), y + (if (a.isEmpty()) 150f else 202f), Fonte.MAO, 70f, larg, 0xFF4A4C52.toInt())
    }

    private fun minima(p: Pincel, b: Bloco, altura: Int) {
        val q = Layout.quadro(b, altura)
        val x = minOf(q.x, LARGURA / 2).toFloat() // alinhado à borda da foto
        val larg = LARGURA - 72 - x
        val f = b.ficha
        var y = minOf(q.y + q.h + 92f, altura - 158f)
        f.camera?.takeIf { it.isNotBlank() }?.let { cabe(p, it, x, y, Fonte.FORTE, 60f, larg, b.papel.tinta); y += 54f }
        f.lente?.takeIf { it.isNotBlank() }?.let { cabe(p, it, x, y, Fonte.MEDIA, 38f, larg, b.papel.tintaFraca); y += 54f }
        val a = f.ajustes()
        if (a.isNotEmpty()) cabe(p, a.joinToString("   "), x, y, Fonte.MEDIA, 42f, larg, b.papel.tinta)
    }

    /** Escreve reduzindo a letra até caber na largura. */
    private fun cabe(p: Pincel, s: String, x: Float, base: Float, f: Fonte, tam: Float, larg: Float, cor: Int) {
        val w = p.largura(s, f, tam)
        p.texto(s, x, base, f, if (w > larg) tam * larg / w else tam, cor)
    }
}
