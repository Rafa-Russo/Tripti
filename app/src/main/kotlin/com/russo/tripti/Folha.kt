package com.russo.tripti

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout

/** O que dá para adicionar. O desenho mostra o resultado: cinza é o que já existe, amarelo é o que entra. */
enum class Novidade(val titulo: String, val explicacao: String) {
    SLIDE_COM_FOTO("Slide com foto ou vídeo", "A foto ocupa um slide ou vários; o vídeo, um só"),
    FOTO_POR_CIMA("Foto ou vídeo por cima", "Menor e em qualquer lugar. Foto cabe até entre dois slides"),
    TEXTO("Texto", "Título, data ou lugar, com letra e cor à escolha"),
    GRADE("Grade", "Divide o slide em partes iguais, para você preencher"),
    SLIDE_VAZIO("Slide vazio", "Só a cor de fundo, para montar com fotos por cima"),
    MODELO("Modelo pronto", "Um layout com espaços para você preencher um a um"),
    STORY("Story", "Tela inteira, em 9:16"),
    POST_ALTO("Post 3:4", "O mais alto que o feed aceita"),
    POST_BAIXO("Post 4:5", "Um pouco mais baixo"),
}

private class Ilustracao(ctx: Context, private val n: Novidade) : View(ctx) {
    private val t = Paint(Paint.ANTI_ALIAS_FLAG)
    private val caminho = Path()

    override fun onDraw(c: Canvas) {
        val e = width / 104f
        c.scale(e, e)
        when (n) {
            Novidade.SLIDE_COM_FOTO -> { slide(c, 4f); foto(c, 55f, 8f, 42f, 56f, 7f) }
            Novidade.MODELO -> {
                slide(c, 9f); slide(c, 54f)
                foto(c, 14f, 14f, 27f, 36f, 4f); foto(c, 46f, 14f, 30f, 20f, 4f); foto(c, 46f, 38f, 20f, 20f, 4f); foto(c, 71f, 38f, 20f, 20f, 4f)
            }
            Novidade.STORY -> { foto(c, 34f, 4f, 36f, 64f, 7f); t.color = 0xFF1C1C1C.toInt(); c.drawRoundRect(39f, 8f, 65f, 10f, 1f, 1f, t); c.drawRoundRect(39f, 60f, 58f, 64f, 2f, 2f, t) }
            Novidade.POST_ALTO -> foto(c, 29f, 5f, 46.5f, 62f, 7f)
            Novidade.POST_BAIXO -> foto(c, 29f, 7f, 46.5f, 58f, 7f)
            Novidade.FOTO_POR_CIMA -> { slide(c, 9f); slide(c, 54f); foto(c, 29f, 21f, 48f, 32f, 6f) }
            Novidade.GRADE -> for (k in 0..3) foto(c, 30f + k % 2 * 23f, 6f + k / 2 * 31f, 21f, 29f, 3f)
            Novidade.TEXTO -> {
                slide(c, 9f); slide(c, 54f)
                t.color = COR_FILME; c.drawRoundRect(15f, 23f, 45f, 49f, 4f, 4f, t)
                t.color = 0xFF1C1C1C.toInt(); t.textSize = 20f; t.textAlign = Paint.Align.CENTER; t.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); c.drawText("Aa", 30f, 43f, t)
            }
            Novidade.SLIDE_VAZIO -> {
                slide(c, 4f)
                t.color = COR_FILME; t.style = Paint.Style.STROKE; t.strokeWidth = 2.6f; t.strokeCap = Paint.Cap.ROUND
                c.drawRoundRect(56.3f, 9.3f, 95.7f, 62.7f, 6f, 6f, t)
                c.drawLine(76f, 29f, 76f, 43f, t); c.drawLine(69f, 36f, 83f, 36f, t)
                t.style = Paint.Style.FILL
            }
        }
    }

    private fun slide(c: Canvas, x: Float) { t.color = 0xFF666666.toInt(); c.drawRoundRect(x, 8f, x + 42f, 64f, 7f, 7f, t) }

    private fun foto(c: Canvas, x: Float, y: Float, w: Float, h: Float, r: Float) {
        c.save(); c.translate(x, y)
        caminho.reset(); caminho.addRoundRect(RectF(0f, 0f, w, h), r, r, Path.Direction.CW); c.clipPath(caminho)
        t.color = COR_FILME; c.drawRoundRect(0f, 0f, w, h, r, r, t)
        t.color = 0xFF1C1C1C.toInt(); c.drawCircle(w * .7f, h * .29f, minOf(w, h) * .11f, t)
        t.color = 0xD91C1C1C.toInt()
        caminho.reset(); caminho.moveTo(-w * .1f, h * 1.05f); caminho.lineTo(w * .3f, h * .5f); caminho.quadTo(w * .36f, h * .42f, w * .42f, h * .5f)
        caminho.lineTo(w * .58f, h * .72f); caminho.lineTo(w * .67f, h * .62f); caminho.quadTo(w * .72f, h * .56f, w * .77f, h * .62f); caminho.lineTo(w * 1.1f, h * 1.05f); caminho.close()
        c.drawPath(caminho, t)
        c.restore()
    }
}

/** Painel que sobe de baixo com opções explicadas por desenho, nome e uma frase. */
object Folha {
    fun abrir(tela: Activity, p: Pecas, titulo: String, opcoes: List<Pair<Novidade, () -> Unit>>) {
        val d = Dialog(tela)
        val corpo = p.coluna().apply {
            background = GradientDrawable().apply { setColor(0xFF1C1C1C.toInt()); val r = p.dp(28).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
            setPadding(p.dp(20), p.dp(24), p.dp(20), p.dp(20))
            addView(p.titulo(titulo, 28f).apply { setPadding(0, 0, 0, p.dp(8)) })
            for ((n, acao) in opcoes) addView(p.linha().apply {
                contentDescription = "${n.titulo}. ${n.explicacao}"
                background = p.fundo(0, 18)
                setPadding(0, p.dp(9), 0, p.dp(9))
                addView(FrameLayout(tela).apply {
                    background = GradientDrawable().apply { cornerRadius = p.dp(16).toFloat(); setColor(0xFF2A2A2A.toInt()) }
                    setPadding(p.dp(8), p.dp(10), p.dp(8), p.dp(10))
                    addView(Ilustracao(tela, n), FrameLayout.LayoutParams(p.dp(88), p.dp(61)))
                })
                addView(p.coluna().apply {
                    setPadding(p.dp(16), 0, 0, 0)
                    addView(p.texto(n.titulo, 17f, Pecas.BRANCO).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) })
                    addView(p.texto(n.explicacao, 14f, Pecas.FRACO).apply { setPadding(0, p.dp(3), 0, 0) })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                setOnClickListener { d.dismiss(); acao() }
            })
            val baixo = paddingBottom
            setOnApplyWindowInsetsListener { v, i ->
                @Suppress("DEPRECATION")
                val n = if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.navigationBars()).bottom else i.systemWindowInsetBottom
                v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, baixo + n)
                i
            }
        }
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setContentView(corpo)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(0))
            setLayout(-1, -2); setGravity(Gravity.BOTTOM)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
        d.show()
    }
}
