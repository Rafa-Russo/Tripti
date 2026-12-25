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
    fun bloco(i: Int, n: Int, e: Estilo, p: Papel = Papel.BRANCO, f: Ficha = Ficha()) = foto(i).let { Bloco(i.toLong(), "", it.largura, it.altura, n, e, p, ficha = f) }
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
    fun tira(l: List<BufferedImage>, vao: Int, nome: String) {
        val w = 400; val hh = w * h / LARGURA
        val t = BufferedImage(l.size * (w + vao) + vao, hh + 2 * vao, BufferedImage.TYPE_INT_RGB); val g = t.createGraphics()
        g.color = java.awt.Color(0x70, 0x70, 0x70); g.fillRect(0, 0, t.width, t.height); g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        l.forEachIndexed { i, s ->
            val m = FonteMemoria(s); val r = Redutor.reduzir(m, 1, Recorte(0.0, 0.0, LARGURA.toDouble(), h.toDouble()), w, hh)
            val p = BufferedImage(w, hh, BufferedImage.TYPE_INT_RGB); p.setRGB(0, 0, w, hh, r, 0, w); g.drawImage(p, vao + i * (w + vao), vao, null)
        }
        File(saida, nome).writeBytes(jpeg(pixels(t), t.width, t.height, 92))
    }
    tira(slides.take(3), 14, "continuo.jpg")
    tira(slides.drop(3), 14, "estilos.jpg")
}
