package com.russo.tripti.core

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.TexturePaint
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.IdentityHashMap
import javax.imageio.ImageIO

/** A mesma tela do app, desenhada com Java2D para rodar no computador. */
class TelaJava(altura: Int, deslocamento: Int, transparente: Boolean = false, largura: Int = LARGURA) : Montador.Tela {
    val img = BufferedImage(largura, altura, if (transparente) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
    private val g: Graphics2D = img.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        translate(-deslocamento, 0)
    }
    private var desl = deslocamento
    private var deslY = 0

    fun origem(x: Int, y: Int = 0) { g.translate(desl - x, deslY - y); desl = x; deslY = y }

    override fun retangulo(x: Float, y: Float, w: Float, h: Float, cor: Int) { g.color = Color(cor, true); g.fill(Rectangle2D.Float(x, y, w, h)) }
    override fun traco(xy: FloatArray, espessura: Float, cor: Int, fechado: Boolean) {
        if (xy.size < 4) return
        val c = Path2D.Float()
        c.moveTo(xy[0], xy[1])
        var i = 2
        while (i + 1 < xy.size) { c.lineTo(xy[i], xy[i + 1]); i += 2 }
        if (fechado) c.closePath()
        g.color = Color(cor, true)
        g.stroke = BasicStroke(espessura, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.draw(c)
    }
    override fun poligono(xy: FloatArray, cor: Int) {
        val c = Path2D.Float(); c.moveTo(xy[0], xy[1]); for (i in 2 until xy.size step 2) c.lineTo(xy[i], xy[i + 1]); c.closePath()
        g.color = Color(cor, true); g.fill(c)
    }
    override fun sombra(x: Float, y: Float, w: Float, h: Float, raio: Float) {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
        for ((o, d) in Acabamento.pedacos(x, y, w, h, raio)) {
            val r = d.map { Math.round(it) }; g.drawImage(sombra, r[0], r[1], r[2], r[3], o[0], o[1], o[2], o[3], null)
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    }
    override fun estampa(pixels: IntArray, w: Int, h: Int, largura: Float, altura: Float) {
        val tex = estampas.getOrPut(pixels) {
            BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, w, h, pixels, 0, w) }
        }
        g.paint = TexturePaint(tex, Rectangle2D.Float(0f, 0f, w.toFloat(), h.toFloat()))
        g.fill(Rectangle2D.Float(0f, 0f, largura, altura))
    }

    override fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int) {
        g.color = Color(cor, true); g.font = fonte(fonte, tamanho); g.drawString(s, x, base)
    }
    override fun largura(s: String, fonte: Fonte, tamanho: Float) = fonte(fonte, tamanho).getStringBounds(s, g.fontRenderContext).width.toFloat()
    override fun foto(pixels: IntArray, x: Int, y: Int, w: Int, h: Int) = img.setRGB(x - desl, y - deslY, w, h, pixels, 0, w)
    override fun colar(pixels: IntArray, x: Int, y: Int, w: Int, h: Int) {
        g.drawImage(BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, w, h, pixels, 0, w) }, x, y, null)
    }
    override fun girado(graus: Double, cx: Float, cy: Float, desenho: () -> Unit) {
        val antes = g.transform; g.rotate(Math.toRadians(graus), cx.toDouble(), cy.toDouble())
        try { desenho() } finally { g.transform = antes }
    }

    companion object {
        private val sombra by lazy { BufferedImage(Acabamento.LADO, Acabamento.LADO, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, width, height, Acabamento.SOMBRA, 0, width) } }
        private val fontes = Fonte.entries.associateWith { Font.createFont(Font.TRUETYPE_FONT, File(raiz, "app/src/main/assets/fontes/${it.arquivo}")) }
        private val estampas = IdentityHashMap<IntArray, BufferedImage>()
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
