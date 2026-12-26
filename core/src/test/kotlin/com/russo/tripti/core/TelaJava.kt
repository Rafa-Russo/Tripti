package com.russo.tripti.core

import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/** A mesma tela do app, desenhada com Java2D para rodar no computador. */
class TelaJava(altura: Int, deslocamento: Int, transparente: Boolean = false) : Montador.Tela {
    val img = BufferedImage(LARGURA, altura, if (transparente) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
    private val g: Graphics2D = img.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        translate(-deslocamento, 0)
    }
    private var desl = deslocamento

    fun origem(x: Int) { g.translate(desl - x, 0); desl = x }

    override fun retangulo(x: Float, y: Float, w: Float, h: Float, cor: Int) { g.color = Color(cor, true); g.fill(Rectangle2D.Float(x, y, w, h)) }
    override fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int) {
        g.color = Color(cor, true); g.font = fonte(fonte, tamanho); g.drawString(s, x, base)
    }
    override fun largura(s: String, fonte: Fonte, tamanho: Float) = fonte(fonte, tamanho).getStringBounds(s, g.fontRenderContext).width.toFloat()
    override fun foto(pixels: IntArray, x: Int, y: Int, w: Int, h: Int) = img.setRGB(x - desl, y, w, h, pixels, 0, w)

    companion object {
        private val fontes = Fonte.entries.associateWith { Font.createFont(Font.TRUETYPE_FONT, File(raiz, "app/src/main/assets/fontes/${it.arquivo}")) }
        private fun fonte(f: Fonte, t: Float) = fontes.getValue(f).deriveFont(t)
    }
}

val raiz: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "app/src/main/assets/fontes").exists() }

class FonteMemoria(val px: IntArray, override val largura: Int, override val altura: Int) : FonteDePixels {
    constructor(i: BufferedImage) : this(i.getRGB(0, 0, i.width, i.height, null, 0, i.width), i.width, i.height)
    override fun linha(y: Int, x0: Int, n: Int, destino: IntArray) = System.arraycopy(px, y * largura + x0, destino, 0, n)
}

fun pixels(i: BufferedImage): IntArray = i.getRGB(0, 0, i.width, i.height, null, 0, i.width)
fun jpeg(px: IntArray, w: Int, h: Int, q: Int = Jpeg.QUALIDADE): ByteArray = ByteArrayOutputStream().also { Jpeg.gravar(px, w, h, it, q) }.toByteArray()
fun abrir(b: ByteArray): BufferedImage = ImageIO.read(ByteArrayInputStream(b))
