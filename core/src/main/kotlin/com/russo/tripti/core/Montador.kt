package com.russo.tripti.core

/** Junta fundo, foto e textos de um slide. Cada slide é montado sozinho, direto do original. */
object Montador {
    /** Altura de um story (9:16), sempre com 1080 px de largura. */
    const val ALTURA_STORY = 1920

    /** Posição vertical do slide dentro do story (centralizado). */
    fun margemDoStory(altura: Int) = (ALTURA_STORY - altura) / 2

    /** Tela de um slide: o desenho já vem deslocado, e [foto] grava pixels prontos sem reamostrar. */
    interface Tela : Pincel {
        fun foto(pixels: IntArray, x: Int, y: Int, w: Int, h: Int)
        /** Como [foto], mas o que já está na tela aparece por trás do que for transparente. */
        fun colar(pixels: IntArray, x: Int, y: Int, w: Int, h: Int) { error("esta tela não cola") }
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
     */
    fun slide(p: Projeto, n: Int, abrir: (String) -> Aberta, tela: Tela, origem: (Int) -> Unit, aoVideo: (Lugar) -> Unit = { error("vídeo em um slide de foto") }) {
        val altura = p.formato.altura
        val (b, parte) = p.noSlide(n)
        origem(parte * LARGURA)
        if (b.liso) Cartoes.fundo(tela, b, altura)
        else if (b.video != null) {
            Cartoes.fundo(tela, b, altura)
            aoVideo(lugar(b.uri, b.video, b.fotoW, b.fotoH, Layout.recorte(b, altura), Layout.quadro(b, altura), parte * LARGURA, altura))
            origem(parte * LARGURA)
            Cartoes.frente(tela, b, altura)
        } else abrir(b.uri).let { slide(b, parte, altura, it.fonte, it.orientacao, tela) }
        origem(n * LARGURA)
        for (s in p.soltas) {
            val q = Layout.quadro(p, s)
            if (!cobre(p, s, n, Acabamento.sobra(s, q))) continue // a sombra e a fita podem entrar em um slide em que a foto não está
            if (s.texto != null) { Letreiro.desenhar(tela, s, q); continue }
            if (s.inclinacao != 0.0) { girada(s, q, n, altura, abrir, tela); continue }
            Acabamento.atras(tela, s, q)
            val x0 = maxOf(q.x, n * LARGURA); val x1 = minOf(q.x + q.w, (n + 1) * LARGURA)
            val y0 = maxOf(q.y, 0); val y1 = minOf(q.y + q.h, altura)
            if (x1 <= x0 || y1 <= y0) { Acabamento.naFrente(tela, s, q); continue }
            val c = Layout.recorte(s, q)
            if (s.video != null) { aoVideo(lugar(s.uri, s.video, s.fotoW, s.fotoH, c, q, n * LARGURA, altura)); origem(n * LARGURA); Acabamento.naFrente(tela, s, q); continue }
            val sx = c.w / q.w; val sy = c.h / q.h
            val f = abrir(s.uri)
            val r = Recorte(c.x + (x0 - q.x) * sx, c.y + (y0 - q.y) * sy, (x1 - x0) * sx, (y1 - y0) * sy)
            tela.foto(Redutor.reduzir(f.fonte, f.orientacao, r, x1 - x0, y1 - y0), x0, y0, x1 - x0, y1 - y0)
            Acabamento.naFrente(tela, s, q)
        }
    }

    /** Período vertical de cada desenho repetível, para continuar nas sobras do story sem corte. */
    private fun periodoVertical(d: Desenho, altura: Int): Int? = when (d) {
        Desenho.PASSEIO, Desenho.FOTOGRAFIA, Desenho.CINEMA -> Math.round(altura * 0.625).toInt()
        Desenho.MAPA -> altura
        Desenho.FILME -> Math.round(altura * 0.984).toInt()
        Desenho.CADERNO, Desenho.SIMPLES -> null
    }

    /**
     * Monta o slide [n] como story em 1080 × 1920, centralizado e sem reamostrar o slide:
     * os pixels do slide entram idênticos aos da exportação normal, e a sobra em cima e embaixo
     * leva o fundo (material, cor e desenho repetível) do próprio slide, alinhado sem degrau.
     */
    fun story(
        p: Projeto,
        n: Int,
        abrir: (String) -> Aberta,
        telaSlide: Tela,
        origemSlide: (Int) -> Unit,
        lerSlide: () -> IntArray,
        telaStory: Tela,
        origemStory: (Int, Int) -> Unit,
    ) {
        fundoDoStory(p, n, telaStory, origemStory)
        slide(p, n, abrir, telaSlide, origemSlide)
        origemStory(0, 0)
        telaStory.foto(lerSlide(), 0, margemDoStory(p.formato.altura), LARGURA, p.formato.altura)
    }

    /** O fundo do slide [n] na tela inteira do story, alinhado com o slide que vai por cima dele. */
    fun fundoDoStory(p: Projeto, n: Int, telaStory: Tela, origemStory: (Int, Int) -> Unit) {
        val altura = p.formato.altura
        val margem = margemDoStory(altura)
        val (b, parte) = p.noSlide(n)
        // desloca em 540 - margem para o ladrilho de 540 px do material encaixar sem degrau nas bordas do slide
        val passo = 540
        origemStory(0, passo - margem)
        telaStory.retangulo(0f, 0f, LARGURA.toFloat(), (ALTURA_STORY + passo).toFloat(), if (b.mostraFundo) b.fundo else 0xFF000000.toInt())
        if (b.mostraFundo && b.papel.textura) Papeis.desenhar(telaStory, b.papel, b.tingida, 1, ALTURA_STORY + passo)
        if (b.liso) {
            val d = b.desenho
            val periodo = d?.let { periodoVertical(it, altura) }
            if (d != null && periodo != null) {
                val ox = parte * LARGURA
                origemStory(ox, periodo - margem)
                Doodles.desenhar(telaStory, d, b, altura)
                origemStory(ox, -margem - periodo)
                Doodles.desenhar(telaStory, d, b, altura)
            }
        }
    }

    /** O mesmo lugar de vídeo, contado do canto do story em vez do canto do slide de altura [altura]. */
    fun noStory(l: Lugar, altura: Int) = Lugar(l.uri, l.video, l.recorte, l.destino.copy(y = l.destino.y + margemDoStory(altura)), l.largura, l.altura)

    /** Foto por cima inclinada: os acabamentos giram com a tela, e a foto sai do original já reduzida e girada, em uma conta só. */
    private fun girada(s: Solta, q: Ret, n: Int, altura: Int, abrir: (String) -> Aberta, tela: Tela) {
        val cx = q.x + q.w / 2f; val cy = q.y + q.h / 2f; val c = Layout.caixa(s, q)
        tela.girado(s.inclinacao, cx, cy) { Acabamento.atras(tela, s, q) }
        val x0 = maxOf(c.x, n * LARGURA); val x1 = minOf(c.x + c.w, (n + 1) * LARGURA); val y0 = maxOf(c.y, 0); val y1 = minOf(c.y + c.h, altura)
        if (x1 > x0 && y1 > y0) {
            val f = abrir(s.uri); val parte = Ret(x0, y0, x1 - x0, y1 - y0)
            tela.colar(Redutor.girado(f.fonte, f.orientacao, Layout.recorte(s, q), q, s.inclinacao, parte), x0, y0, parte.w, parte.h)
        }
        tela.girado(s.inclinacao, cx, cy) { Acabamento.naFrente(tela, s, q) }
    }
}
