package com.russo.tripti.core

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Gera imagens de exemplo para a documentação: `./gradlew :core:vitrine --args="saida foto1 foto2 foto3"`. */
fun main(a: Array<String>) {
    val saida = File(a[0]).apply { mkdirs() }
    val fotos = a.drop(1).map { FonteMemoria(ImageIO.read(File(it))) }
    fun foto(i: Int) = fotos[i % fotos.size]
    fun bloco(i: Int, n: Int, e: Estilo, p: Papel = Papel.BRANCO, f: Ficha = Ficha()) = foto(i).let { Bloco(i.toLong(), "$i", it.largura, it.altura, n, e, p, ficha = f) }
    val f1 = Ficha("Sony a6400", "Sigma 30mm F1.4 DC DN", "30mm", "f/1.8", "1/250s", "ISO 400", -0.7)
    val blocos = listOf(
        bloco(0, 3, Estilo.CHEIA), bloco(1, 1, Estilo.MINIMA, f = f1), bloco(2, 1, Estilo.VISOR, f = f1),
        bloco(1, 1, Estilo.POLAROID, Papel.CINZA, f1), bloco(2, 1, Estilo.MOLDURA, Papel.PRETO), bloco(2, 1, Estilo.MINIMA, Papel.PRETO, f1),
    )
    val h = 1440
    val slides = blocos.flatMap { b -> (0 until b.slides).map { k ->
        TelaJava(h, k * LARGURA).also { Montador.slide(b, k, h, foto(b.id.toInt()), 1, it) }.img
    } }
    slides.forEachIndexed { i, s -> File(saida, "slide-${i + 1}.jpg").writeBytes(jpeg(pixels(s), LARGURA, h)) }
    fun tira(l: List<BufferedImage>, vao: Int, nome: String, altura: Int = h, w: Int = 400) {
        val hh = w * altura / LARGURA
        val t = BufferedImage(l.size * (w + vao) + vao, hh + 2 * vao, BufferedImage.TYPE_INT_RGB); val g = t.createGraphics()
        g.color = java.awt.Color(0x70, 0x70, 0x70); g.fillRect(0, 0, t.width, t.height); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        l.forEachIndexed { i, s ->
            val m = FonteMemoria(s); val r = Redutor.reduzir(m, 1, Recorte(0.0, 0.0, LARGURA.toDouble(), altura.toDouble()), w, hh)
            val p = BufferedImage(w, hh, BufferedImage.TYPE_INT_RGB); p.setRGB(0, 0, w, hh, r, 0, w); g.drawImage(p, vao + i * (w + vao), vao, null)
        }
        File(saida, nome).writeBytes(jpeg(pixels(t), t.width, t.height, 92))
    }
    tira(slides.take(3), 14, "continuo.jpg")
    tira(slides.drop(3), 14, "estilos.jpg")
    // fotos soltas sobre os cortes de um fundo liso
    var p = Projeto(blocos = listOf(Bloco.liso(1, 3, Papel.CINZA)))
    fun solta(i: Int, x: Double, y: Double, w: Double) = p.posicionar(Solta(10L + i, "$i", foto(i).largura, foto(i).altura, 1, 0.0, 0.0, w, Borda.BRANCA), x, y)
    p = p.copy(soltas = listOf(solta(1, 1080.0, 460.0, 980.0), solta(2, 2160.0, 860.0, 700.0), solta(2, 330.0, 960.0, 420.0), solta(0, 2830.0, 330.0, 620.0)))
    tira((0..2).map { n -> TelaJava(h, 0).also { t -> Montador.slide(p, n, { Montador.Aberta(foto(it.toInt()), 1) }, t, t::origem) }.img }, 14, "soltas.jpg")
    // as mesmas fotos inclinadas, com sombra e fita, em papel claro e escuro
    val tortas = p.soltas.mapIndexed { i, s -> s.copy(giro = listOf(-6.0, 4.5, -11.0, 15.0)[i], sombra = true, fita = i % 2 == 0, borda = if (i == 1) Borda.SEM else Borda.BRANCA) }
    for (papel in listOf(Papel.KRAFT, Papel.PRETO)) { val t = p.copy(blocos = listOf(Bloco.liso(1, 3, papel)), soltas = tortas)
        val l = (0..2).map { n -> TelaJava(h, 0).also { t0 -> Montador.slide(t, n, { Montador.Aberta(foto(it.toInt()), 1) }, t0, t0::origem) }.img }
        tira(l, 0, "giro-${papel.name.lowercase()}.jpg"); File(saida, "giro-${papel.name.lowercase()}-slide.jpg").writeBytes(jpeg(pixels(l[0]), LARGURA, h)) }
    // papel rasgado, com e sem sombra, em papel claro e escuro
    val rasgadas = tortas.mapIndexed { i, s -> s.copy(rasgado = true, sombra = i != 1, fita = i == 2, giro = if (i == 0) 0.0 else s.giro / 2) }
    for (papel in listOf(Papel.KRAFT, Papel.PRETO, Papel.BRANCO)) { val t = p.copy(blocos = listOf(Bloco.liso(1, 3, papel)), soltas = rasgadas)
        val l = (0..2).map { n -> TelaJava(h, 0).also { t0 -> Montador.slide(t, n, { Montador.Aberta(foto(it.toInt()), 1) }, t0, t0::origem) }.img }
        tira(l, 0, "rasgado-${papel.name.lowercase()}.jpg"); File(saida, "rasgado-${papel.name.lowercase()}-slide.jpg").writeBytes(jpeg(pixels(l[0]), LARGURA, h)) }
    // modelo Passeio nos dois formatos e em fundo claro e escuro
    val passeio = Modelos.todos.first { it.id == "passeio" }
    val cores = fotos.map { f -> Cores.daFoto(Redutor.reduzir(f, 1, Recorte(0.0, 0.0, f.largura.toDouble(), f.altura.toDouble()), 64, 64)) }
    val fotosModelo = List(passeio.lugares) { k -> val i = k % fotos.size; FotoDoModelo("$i", fotos[i].largura, fotos[i].altura, cores = cores[i]) }
    for (f in Formato.entries) {
        val base = passeio.montar(fotosModelo, f)
        val claro = base
        val escuro = base.copy(blocos = listOf(base.blocos[0].copy(papel = Papel.PRETO, cor = cores[0].getOrNull(1))))
        for ((rotulo, proj) in listOf("claro" to claro, "escuro" to escuro)) {
            val s = (0 until proj.slides).map { n -> TelaJava(f.altura, 0).also { t -> Montador.slide(proj, n, { Montador.Aberta(foto(it.toInt()), 1) }, t, t::origem) }.img }
            tira(s, 16, "passeio-${f.rotulo.replace(":", "")}-$rotulo.jpg", f.altura, 540)
        }
    }
    for (d in listOf(Desenho.MAPA, Desenho.FOTOGRAFIA, Desenho.CINEMA, Desenho.CADERNO, Desenho.SIMPLES)) {
        val op = passeio.montar(fotosModelo, Formato.F34).let { it.copy(blocos = listOf(it.blocos[0].copy(desenho = d))) }
        tira((0 until op.slides).map { n -> TelaJava(Formato.F34.altura, 0).also { t -> Montador.slide(op, n, { Montador.Aberta(foto(it.toInt()), 1) }, t, t::origem) }.img }, 16, "passeio-34-${d.name.lowercase()}.jpg", Formato.F34.altura, 540)
    }
    // todos os modelos prontos com o fundo padrão de cada um (3:4 e 4:5)
    for (m in Modelos.todos) {
        val fm = List(m.lugares) { k -> val i = k % fotos.size; FotoDoModelo("$i", fotos[i].largura, fotos[i].altura, f1, cores[i]) }
        for (f in Formato.entries) {
            val proj = m.montar(fm, f)
            val ss = (0 until proj.slides).map { n -> TelaJava(f.altura, 0).also { t -> Montador.slide(proj, n, { Montador.Aberta(foto(it.toInt()), 1) }, t, t::origem) }.img }
            tira(ss, 16, "modelo-${m.id}-${f.rotulo.replace(":", "")}.jpg", f.altura, 540)
        }
    }
    val mapaEscuro = passeio.montar(fotosModelo, Formato.F34).let { it.copy(blocos = listOf(it.blocos[0].copy(papel = Papel.CARTOLINA, cor = null, desenho = Desenho.MAPA))) }
    tira((0 until mapaEscuro.slides).map { n -> TelaJava(Formato.F34.altura, 0).also { t -> Montador.slide(mapaEscuro, n, { Montador.Aberta(foto(it.toInt()), 1) }, t, t::origem) }.img }, 16, "passeio-34-mapa-escuro.jpg", Formato.F34.altura, 540)
    // papéis de colagem (kraft, algodão creme, linho, pontilhado limpo, quadriculado, cartolina) com o modelo Passeio
    for ((nome, papel, desenho) in listOf(
        Triple("kraft", Papel.KRAFT, Desenho.PASSEIO),
        Triple("kraft-liso", Papel.KRAFT, null),
        Triple("creme", Papel.CREME, null),
        Triple("linho", Papel.AREIA, null),
        Triple("pontos", Papel.PONTILHADO, null),
        Triple("grade", Papel.QUADRICULADO, Desenho.MAPA),
        Triple("cartolina", Papel.CARTOLINA, Desenho.PASSEIO),
    )) {
        val op = passeio.montar(fotosModelo, Formato.F34).let { it.copy(blocos = listOf(it.blocos[0].copy(papel = papel, cor = null, desenho = desenho))) }
        tira((0 until op.slides).map { n -> TelaJava(Formato.F34.altura, 0).also { t -> Montador.slide(op, n, { Montador.Aberta(foto(it.toInt()), 1) }, t, t::origem) }.img }, 16, "papel-$nome.jpg", Formato.F34.altura, 540)
    }
    // estilos Tira 35 mm e Negativo 35 mm: 1 slide e 3 slides contínuos em 3:4 e 4:5
    for ((prefixo, estilo) in listOf("tira-35mm" to Estilo.TIRA, "negativo-35mm" to Estilo.NEGATIVO)) {
        val tiras1 = (0..2).map { i ->
            val b = Bloco(i.toLong(), "$i", foto(i).largura, foto(i).altura, 1, estilo)
            TelaJava(h, 0).also { Montador.slide(b, 0, h, foto(i), 1, it) }.img
        }
        tira(tiras1, 16, "$prefixo-1slide.jpg", h, 540)
        for (f in Formato.entries) {
            val b = Bloco(0, "0", foto(0).largura, foto(0).altura, 3, estilo)
            val ss = (0 until 3).map { k -> TelaJava(f.altura, k * LARGURA).also { Montador.slide(b, k, f.altura, foto(0), 1, it) }.img }
            tira(ss, 16, "$prefixo-3slides-${f.rotulo.replace(":", "")}.jpg", f.altura, 540)
        }
    }
    // modelos com 35 mm: Folha de contato (3 fitas) e Tira 35 mm (3 slides numerados)
    for (id in listOf("contato", "tira")) {
        val m = Modelos.todos.first { it.id == id }
        val fm = List(m.lugares) { i -> val f = foto(i % 3); FotoDoModelo("${i % 3}", f.largura, f.altura) }
        for (f in Formato.entries) {
            val p = m.montar(fm, f)
            val ss = (0 until p.slides).map { n -> TelaJava(f.altura, 0).also { t -> Montador.slide(p, n, { Montador.Aberta(foto(it.toInt()), 1) }, t, t::origem) }.img }
            tira(ss, 16, "modelo-$id-35mm-${f.rotulo.replace(":", "")}.jpg", f.altura, 540)
        }
    }
    // intensidade do desenho: Sutil, Normal e Forte lado a lado em fundo claro e escuro
    for ((nome, papel, desenho) in listOf(
        Triple("passeio-claro", Papel.BRANCO, Desenho.PASSEIO),
        Triple("mapa-escuro", Papel.PRETO, Desenho.MAPA),
        Triple("fotografia-claro", Papel.CREME, Desenho.FOTOGRAFIA),
    )) {
        val ss = Intensidade.entries.map { i ->
            val b = Bloco.liso(0, 1, papel, desenho).copy(intensidade = i)
            TelaJava(h, 0).also { Cartoes.fundo(it, b, h) }.img
        }
        tira(ss, 16, "intensidade-$nome.jpg", h, 540)
    }
    // story 9:16 (1080 x 1920) em 3:4 e 4:5
    val stories = listOf(Formato.F34, Formato.F45).map { f ->
        val p = Projeto(f, listOf(Bloco(1, "0", foto(0).largura, foto(0).altura, 1, Estilo.POLAROID, Papel.KRAFT)))
        val ts = TelaJava(f.altura, 0); val st = TelaJava(Montador.ALTURA_STORY, 0)
        Montador.story(p, 0, { Montador.Aberta(foto(0), 1) }, ts, ts::origem, { pixels(ts.img) }, st, st::origem)
        st.img
    }
    tira(stories, 16, "story-916.jpg", Montador.ALTURA_STORY, 540)
}
