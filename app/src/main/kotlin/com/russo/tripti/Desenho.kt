package com.russo.tripti

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.Cartoes
import com.russo.tripti.core.Fonte
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Layout
import com.russo.tripti.core.Montador
import com.russo.tripti.core.Pincel

/** Desenha no Canvas do Android as mesmas formas que os testes desenham no computador. */
open class PincelAndroid(assets: AssetManager) : Pincel {
    lateinit var canvas: Canvas
    private val forma = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letra = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val fontes = Fonte.entries.associateWith { Typeface.createFromAsset(assets, "fontes/${it.arquivo}") }

    override fun retangulo(x: Float, y: Float, w: Float, h: Float, cor: Int) {
        forma.color = cor
        canvas.drawRect(x, y, x + w, y + h, forma)
    }

    override fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int) {
        letra.typeface = fontes[fonte]; letra.textSize = tamanho; letra.color = cor
        canvas.drawText(s, x, base, letra)
    }

    override fun largura(s: String, fonte: Fonte, tamanho: Float): Float {
        letra.typeface = fontes[fonte]; letra.textSize = tamanho
        return letra.measureText(s)
    }
}

/** Um slide em tamanho final. Os pixels da foto entram prontos, sem passar pelo filtro do Canvas. */
class TelaAndroid(assets: AssetManager, altura: Int) : PincelAndroid(assets), Montador.Tela {
    val bitmap: Bitmap = Bitmap.createBitmap(LARGURA, altura, Bitmap.Config.ARGB_8888)
    private var deslocamento = 0

    fun preparar(parte: Int) {
        deslocamento = parte * LARGURA
        canvas = Canvas(bitmap).apply { translate(-deslocamento.toFloat(), 0f) }
    }

    override fun foto(pixels: IntArray, x: Int, y: Int, w: Int, h: Int) = bitmap.setPixels(pixels, 0, w, x - deslocamento, y, w, h)
}

/** Prévia de um bloco na tela. Com `leve`, usa só a miniatura, o bastante para capas pequenas. */
class PintorDePrevia(assets: AssetManager, private val fotos: Fotos) {
    private val pincel = PincelAndroid(assets)
    private val filtro = Paint(Paint.FILTER_BITMAP_FLAG)
    private val origem = Rect()
    private val destino = RectF()

    fun bloco(c: Canvas, b: Bloco, altura: Int, x: Float, y: Float, escala: Float, leve: Boolean = false) {
        c.save()
        c.translate(x, y)
        c.scale(escala, escala)
        c.clipRect(0f, 0f, (b.slides * LARGURA).toFloat(), altura.toFloat())
        pincel.canvas = c
        Cartoes.fundo(pincel, b, altura)
        val q = Layout.quadro(b, altura)
        val previa = (if (leve) null else fotos.previa(b.uri)) ?: fotos.miniatura(b.uri)
        if (previa != null) {
            val r = Layout.recorte(b, altura)
            val kx = previa.width.toDouble() / b.fotoW
            val ky = previa.height.toDouble() / b.fotoH
            origem.set((r.x * kx).toInt(), (r.y * ky).toInt(), Math.ceil((r.x + r.w) * kx).toInt(), Math.ceil((r.y + r.h) * ky).toInt())
            destino.set(q.x.toFloat(), q.y.toFloat(), (q.x + q.w).toFloat(), (q.y + q.h).toFloat())
            c.drawBitmap(previa, origem, destino, filtro)
        } else {
            pincel.retangulo(q.x.toFloat(), q.y.toFloat(), q.w.toFloat(), q.h.toFloat(), 0xFF4A4A4A.toInt())
            val s = if (fotos.falhou(b.uri)) "Foto não encontrada" else "Abrindo a foto"
            pincel.texto(s, q.x + 60f, q.y + q.h / 2f, Fonte.MEDIA, 64f, 0xFFFFFFFF.toInt())
        }
        Cartoes.frente(pincel, b, altura)
        c.restore()
    }
}
