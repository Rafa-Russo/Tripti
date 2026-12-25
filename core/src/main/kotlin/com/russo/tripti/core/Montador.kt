package com.russo.tripti.core

/** Junta fundo, foto e textos de um slide. Cada slide é montado sozinho, direto do original. */
object Montador {
    /** Tela de um slide: o desenho já vem deslocado, e [foto] grava pixels prontos sem reamostrar. */
    interface Tela : Pincel {
        fun foto(pixels: IntArray, x: Int, y: Int, w: Int, h: Int)
    }

    /** [parte] é a posição do slide dentro do bloco. A [tela] deve ter origem em -[parte] * 1080. */
    fun slide(b: Bloco, parte: Int, altura: Int, fonte: FonteDePixels, orientacao: Int, tela: Tela) {
        Cartoes.fundo(tela, b, altura)
        if (b.liso) return
        val q = Layout.quadro(b, altura)
        val x0 = maxOf(q.x, parte * LARGURA)
        val x1 = minOf(q.x + q.w, (parte + 1) * LARGURA)
        if (x1 > x0) {
            val r = Layout.recorte(b, altura)
            val s = r.w / q.w
            val rec = Recorte(r.x + (x0 - q.x) * s, r.y, (x1 - x0) * s, r.h)
            tela.foto(Redutor.reduzir(fonte, orientacao, rec, x1 - x0, q.h), x0, q.y, x1 - x0, q.h)
        }
        Cartoes.frente(tela, b, altura)
    }

    /** Foto pronta para ler: pixels do arquivo e a rotação do EXIF. */
    class Aberta(val fonte: FonteDePixels, val orientacao: Int)

    /** Fotos de que o slide [n] precisa. */
    fun fotosDoSlide(p: Projeto, n: Int): Set<String> =
        (listOfNotNull(p.noSlide(n).first.uri.ifEmpty { null }) + p.soltas.filter { cobre(p, it, n) }.map { it.uri }).toSet()

    private fun cobre(p: Projeto, s: Solta, n: Int): Boolean {
        val q = Layout.quadro(p, s); val m = Layout.borda(s)
        return q.x - m < (n + 1) * LARGURA && q.x + q.w + m > n * LARGURA && q.y - m < p.formato.altura && q.y + q.h + m > 0
    }

    /** Slide [n] do carrossel completo, com as fotos soltas por cima. [origem] recebe onde o desenho começa. */
    fun slide(p: Projeto, n: Int, abrir: (String) -> Aberta, tela: Tela, origem: (Int) -> Unit) {
        val altura = p.formato.altura
        val (b, parte) = p.noSlide(n)
        origem(parte * LARGURA)
        if (b.liso) Cartoes.fundo(tela, b, altura)
        else abrir(b.uri).let { slide(b, parte, altura, it.fonte, it.orientacao, tela) }
        origem(n * LARGURA)
        for (s in p.soltas) {
            if (!cobre(p, s, n)) continue
            val q = Layout.quadro(p, s)
            Cartoes.borda(tela, s, q)
            val x0 = maxOf(q.x, n * LARGURA); val x1 = minOf(q.x + q.w, (n + 1) * LARGURA)
            val y0 = maxOf(q.y, 0); val y1 = minOf(q.y + q.h, altura)
            if (x1 <= x0 || y1 <= y0) continue
            val c = Layout.recorte(s, q)
            val sx = c.w / q.w; val sy = c.h / q.h
            val f = abrir(s.uri)
            val r = Recorte(c.x + (x0 - q.x) * sx, c.y + (y0 - q.y) * sy, (x1 - x0) * sx, (y1 - y0) * sy)
            tela.foto(Redutor.reduzir(f.fonte, f.orientacao, r, x1 - x0, y1 - y0), x0, y0, x1 - x0, y1 - y0)
        }
    }
}
