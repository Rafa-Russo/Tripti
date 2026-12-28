package com.russo.tripti.core

/** Junta fundo, foto e textos de um slide. Cada slide é montado sozinho, direto do original. */
object Montador {
    /** Tela de um slide: o desenho já vem deslocado, e [foto] grava pixels prontos sem reamostrar. */
    interface Tela : Pincel {
        fun foto(pixels: IntArray, x: Int, y: Int, w: Int, h: Int)
        /** Como [foto], mas o que já está na tela aparece por trás do que for transparente. */
        fun colar(pixels: IntArray, x: Int, y: Int, w: Int, h: Int) { error("esta tela não cola") }
    }

    /** [parte] é a posição do slide dentro do bloco. A [tela] deve ter origem em -[parte] * 1080. */
    fun slide(b: Bloco, parte: Int, altura: Int, fonte: FonteDePixels, orientacao: Int, tela: Tela, nitidez: Boolean = false) {
        Cartoes.fundo(tela, b, altura)
        if (b.liso) return
        val q = Layout.quadro(b, altura)
        val x0 = maxOf(q.x, parte * LARGURA)
        val x1 = minOf(q.x + q.w, (parte + 1) * LARGURA)
        if (x1 > x0) {
            val r = Layout.recorte(b, altura)
            val s = r.w / q.w
            if (nitidez && Nitidez.precisa(r, q.w, q.h)) {
                val esq = minOf(Nitidez.RAIO, x0 - q.x)
                val dir = minOf(Nitidez.RAIO, q.x + q.w - x1)
                val wExt = x1 - x0 + esq + dir
                val rec = Recorte(r.x + (x0 - esq - q.x) * s, r.y, wExt * s, r.h)
                val px = Nitidez.aplicar(Redutor.reduzir(fonte, orientacao, rec, wExt, q.h), wExt, q.h, esq, 0, x1 - x0, q.h)
                tela.foto(px, x0, q.y, x1 - x0, q.h)
            } else {
                val rec = Recorte(r.x + (x0 - q.x) * s, r.y, (x1 - x0) * s, r.h)
                tela.foto(Redutor.reduzir(fonte, orientacao, rec, x1 - x0, q.h), x0, q.y, x1 - x0, q.h)
            }
        }
        Cartoes.frente(tela, b, altura)
    }

    /** Foto pronta para ler: pixels do arquivo e a rotação do EXIF. */
    class Aberta(val fonte: FonteDePixels, val orientacao: Int)

    /** Fotos de que o slide [n] precisa. */
    fun fotosDoSlide(p: Projeto, n: Int): Set<String> =
        (listOfNotNull(p.noSlide(n).first.takeIf { !it.liso && it.video == null }?.uri) + p.soltas.filter { it.video == null && it.texto == null && cobre(p, it, n) }.map { it.uri }).toSet()

    fun temVideo(p: Projeto, n: Int) = p.noSlide(n).first.video != null || p.soltas.any { it.video != null && cobre(p, it, n) }

    /** A foto por cima, com a borda e mais [folga], aparece no slide [n]? */
    private fun cobre(p: Projeto, s: Solta, n: Int, folga: Int = 0): Boolean {
        val q = Layout.caixa(s, Layout.quadro(p, s), Layout.borda(s) + folga)
        return q.x < (n + 1) * LARGURA && q.x + q.w > n * LARGURA && q.y < p.formato.altura && q.y + q.h > 0
    }

    /** Lugar de um vídeo no slide: [destino] contado do canto do slide e [recorte] em pixels do vídeo já em pé. */
    class Lugar(val uri: String, val video: Video, val recorte: Recorte, val destino: Ret, val largura: Int, val altura: Int)

    private fun lugar(uri: String, v: Video, w: Int, h: Int, r: Recorte, q: Ret, x: Int, altura: Int): Lugar {
        val x0 = maxOf(q.x, x); val x1 = minOf(q.x + q.w, x + LARGURA); val y0 = maxOf(q.y, 0); val y1 = minOf(q.y + q.h, altura)
        val sx = r.w / q.w; val sy = r.h / q.h
        return Lugar(uri, v, Recorte(r.x + (x0 - q.x) * sx, r.y + (y0 - q.y) * sy, (x1 - x0) * sx, (y1 - y0) * sy), Ret(x0 - x, y0, x1 - x0, y1 - y0), w, h)
    }

    /**
     * Slide [n] do carrossel completo, com as fotos soltas por cima. [origem] recebe onde o desenho começa.
     * Um vídeo não é desenhado: [aoVideo] recebe o lugar dele, e o que vier depois fica por cima do vídeo.
     * Com [nitidez], aplica nitidez leve só às fotos reduzidas, e nunca quando o slide tem vídeo.
     */
    fun slide(p: Projeto, n: Int, abrir: (String) -> Aberta, tela: Tela, origem: (Int) -> Unit, nitidez: Boolean = false, aoVideo: (Lugar) -> Unit = { error("vídeo em um slide de foto") }) {
        val altura = p.formato.altura
        val aplicarNitidez = nitidez && !temVideo(p, n)
        val (b, parte) = p.noSlide(n)
        origem(parte * LARGURA)
        if (b.liso) Cartoes.fundo(tela, b, altura)
        else if (b.video != null) {
            Cartoes.fundo(tela, b, altura)
            aoVideo(lugar(b.uri, b.video, b.fotoW, b.fotoH, Layout.recorte(b, altura), Layout.quadro(b, altura), parte * LARGURA, altura))
            origem(parte * LARGURA)
            Cartoes.frente(tela, b, altura)
        } else abrir(b.uri).let { slide(b, parte, altura, it.fonte, it.orientacao, tela, aplicarNitidez) }
        origem(n * LARGURA)
        for (s in p.soltas) {
            val q = Layout.quadro(p, s)
            if (!cobre(p, s, n, Acabamento.sobra(s, q))) continue // a sombra e a fita podem entrar em um slide em que a foto não está
            if (s.texto != null) { Letreiro.desenhar(tela, s, q); continue }
            if (s.inclinacao != 0.0) { girada(s, q, n, altura, abrir, tela, aplicarNitidez); continue }
            Acabamento.atras(tela, s, q)
            val x0 = maxOf(q.x, n * LARGURA); val x1 = minOf(q.x + q.w, (n + 1) * LARGURA)
            val y0 = maxOf(q.y, 0); val y1 = minOf(q.y + q.h, altura)
            if (x1 <= x0 || y1 <= y0) { Acabamento.naFrente(tela, s, q); continue }
            val c = Layout.recorte(s, q)
            if (s.video != null) { aoVideo(lugar(s.uri, s.video, s.fotoW, s.fotoH, c, q, n * LARGURA, altura)); origem(n * LARGURA); Acabamento.naFrente(tela, s, q); continue }
            val sx = c.w / q.w; val sy = c.h / q.h
            val f = abrir(s.uri)
            if (aplicarNitidez && Nitidez.precisa(c, q.w, q.h)) {
                val esq = minOf(Nitidez.RAIO, x0 - q.x); val dir = minOf(Nitidez.RAIO, q.x + q.w - x1)
                val cima = minOf(Nitidez.RAIO, y0 - q.y); val baixo = minOf(Nitidez.RAIO, q.y + q.h - y1)
                val wExt = x1 - x0 + esq + dir; val hExt = y1 - y0 + cima + baixo
                val r = Recorte(c.x + (x0 - esq - q.x) * sx, c.y + (y0 - cima - q.y) * sy, wExt * sx, hExt * sy)
                val px = Nitidez.aplicar(Redutor.reduzir(f.fonte, f.orientacao, r, wExt, hExt), wExt, hExt, esq, cima, x1 - x0, y1 - y0)
                tela.foto(px, x0, y0, x1 - x0, y1 - y0)
            } else {
                val r = Recorte(c.x + (x0 - q.x) * sx, c.y + (y0 - q.y) * sy, (x1 - x0) * sx, (y1 - y0) * sy)
                tela.foto(Redutor.reduzir(f.fonte, f.orientacao, r, x1 - x0, y1 - y0), x0, y0, x1 - x0, y1 - y0)
            }
            Acabamento.naFrente(tela, s, q)
        }
    }

    /** Foto por cima inclinada: os acabamentos giram com a tela, e a foto sai do original já reduzida e girada, em uma conta só. */
    private fun girada(s: Solta, q: Ret, n: Int, altura: Int, abrir: (String) -> Aberta, tela: Tela, nitidez: Boolean = false) {
        val cx = q.x + q.w / 2f; val cy = q.y + q.h / 2f; val c = Layout.caixa(s, q)
        tela.girado(s.inclinacao, cx, cy) { Acabamento.atras(tela, s, q) }
        val x0 = maxOf(c.x, n * LARGURA); val x1 = minOf(c.x + c.w, (n + 1) * LARGURA); val y0 = maxOf(c.y, 0); val y1 = minOf(c.y + c.h, altura)
        if (x1 > x0 && y1 > y0) {
            val f = abrir(s.uri); val parte = Ret(x0, y0, x1 - x0, y1 - y0); val rec = Layout.recorte(s, q)
            if (nitidez && Nitidez.precisa(rec, q.w, q.h)) {
                val esq = minOf(Nitidez.RAIO, x0 - c.x); val dir = minOf(Nitidez.RAIO, c.x + c.w - x1)
                val cima = minOf(Nitidez.RAIO, y0 - c.y); val baixo = minOf(Nitidez.RAIO, c.y + c.h - y1)
                val parteExt = Ret(x0 - esq, y0 - cima, parte.w + esq + dir, parte.h + cima + baixo)
                val px = Nitidez.aplicar(Redutor.girado(f.fonte, f.orientacao, rec, q, s.inclinacao, parteExt), parteExt.w, parteExt.h, esq, cima, parte.w, parte.h)
                tela.colar(px, x0, y0, parte.w, parte.h)
            } else {
                tela.colar(Redutor.girado(f.fonte, f.orientacao, rec, q, s.inclinacao, parte), x0, y0, parte.w, parte.h)
            }
        }
        tela.girado(s.inclinacao, cx, cy) { Acabamento.naFrente(tela, s, q) }
    }
}
