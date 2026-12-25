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
}
