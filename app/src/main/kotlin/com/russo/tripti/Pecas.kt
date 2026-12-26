package com.russo.tripti

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Botões e textos usados nas duas telas. */
class Pecas(private val ctx: Context) {
    fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    fun linha() = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    fun coluna() = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    fun folga() = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }

    fun texto(s: String, tamanho: Float, cor: Int) = TextView(ctx).apply { text = s; textSize = tamanho; setTextColor(cor) }
    fun titulo(s: String, tamanho: Float) = texto(s, tamanho, -1).apply { typeface = Typeface.createFromAsset(ctx.assets, "fontes/BarlowCondensed-SemiBold.ttf") }

    fun fundo(cor: Int, raio: Int = 24): Drawable {
        fun forma(c: Int) = GradientDrawable().apply { cornerRadius = dp(raio).toFloat(); setColor(c) }
        return RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), forma(cor), forma(-1))
    }

    private val papelDeBotao = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(v: View, n: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(v, n); n.className = "android.widget.Button" }
    }

    fun botao(s: String, cheio: Boolean = false, marcado: Boolean = false, ativo: Boolean = true, acao: () -> Unit) = TextView(ctx).apply {
        text = s; textSize = 15f; gravity = Gravity.CENTER; minHeight = dp(48); minWidth = dp(48); setPadding(dp(if (cheio) 20 else 14), 0, dp(if (cheio) 20 else 14), 0)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(when { cheio -> 0xFF000000.toInt(); !ativo -> 0xFF5E5E5E.toInt(); marcado -> COR_FILME; else -> BRANCO })
        background = fundo(if (cheio) COR_FILME else 0)
        isEnabled = ativo; isSelected = marcado; accessibilityDelegate = papelDeBotao
        setOnClickListener { acao() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48))
    }

    fun icone(desenho: Int, nome: String, ativo: Boolean = true, acao: (View) -> Unit) = ImageView(ctx).apply {
        isEnabled = ativo; imageAlpha = if (ativo) 255 else 90
        setImageResource(desenho); contentDescription = nome; scaleType = ImageView.ScaleType.CENTER; background = fundo(0)
        accessibilityDelegate = papelDeBotao
        setOnClickListener { acao(it) }
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
    }

    private fun figura(desenho: Int, cor: Int, ativo: Boolean = true) = ImageView(ctx).apply { setImageResource(desenho); setColorFilter(cor); imageAlpha = if (ativo) 255 else 90 }

    /** Aba do editor: ícone com nome embaixo. */
    fun aba(desenho: Int, nome: String, aberta: Boolean, acao: () -> Unit) = coluna().apply {
        gravity = Gravity.CENTER
        val cor = if (aberta) COR_FILME else 0xFFD0D0D0.toInt()
        background = fundo(if (aberta) 0xFF1F1F1F.toInt() else 0, 16)
        contentDescription = "Aba $nome"; isSelected = aberta; accessibilityDelegate = papelDeBotao
        addView(figura(desenho, cor)); addView(texto(nome, 12f, cor).apply { gravity = Gravity.CENTER; setPadding(0, dp(3), 0, 0) })
        setOnClickListener { acao() }
    }

    /** Ação com ícone grande e nome embaixo. */
    fun azulejo(desenho: Int, nome: String, ativo: Boolean = true, marcado: Boolean = false, acao: () -> Unit) = coluna().apply {
        val cor = if (marcado) COR_FILME else BRANCO
        isSelected = marcado
        gravity = Gravity.CENTER
        isEnabled = ativo; contentDescription = nome; accessibilityDelegate = papelDeBotao
        addView(figura(desenho, cor, ativo).apply { background = fundo(Painel.CAIXA, 18); scaleType = ImageView.ScaleType.CENTER; isClickable = false }, LinearLayout.LayoutParams(dp(56), dp(56)))
        addView(texto(nome, 12f, if (marcado) COR_FILME else if (ativo) 0xFFC4C4C4.toInt() else 0xFF6A6A6A.toInt()).apply { gravity = Gravity.CENTER; maxLines = 1; setPadding(0, dp(6), 0, 0) })
        setOnClickListener { acao() }
        layoutParams = LinearLayout.LayoutParams(dp(72), LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    /** Bolinha de cor com nome embaixo. [cor] nula desenha um círculo riscado, para "sem". */
    fun cor(cor: Int?, nome: String, marcada: Boolean, acao: () -> Unit) = coluna().apply {
        gravity = Gravity.CENTER
        contentDescription = nome; isSelected = marcada; accessibilityDelegate = papelDeBotao
        val miolo: View = if (cor == null) figura(R.drawable.ic_sem, 0xFFB8B8B8.toInt()).apply { scaleType = ImageView.ScaleType.FIT_CENTER } else View(ctx).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(cor); setStroke(dp(2), 0xFF5A5A5A.toInt()) } }
        addView(android.widget.FrameLayout(ctx).apply {
            if (marcada) background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(dp(3), COR_FILME) }
            setPadding(dp(6), dp(6), dp(6), dp(6)); addView(miolo)
        }, LinearLayout.LayoutParams(dp(56), dp(56)))
        addView(texto(nome, 12f, if (marcada) COR_FILME else 0xFFC4C4C4.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
        setOnClickListener { acao() }
        layoutParams = LinearLayout.LayoutParams(dp(84), LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    /** Opção pequena, para caber duas listas na tela: [miolo] com nome embaixo e um anel amarelo quando escolhida. */
    fun opcao(miolo: View, nome: String, descricao: String, marcada: Boolean, redonda: Boolean, acao: () -> Unit) = coluna().apply {
        gravity = Gravity.CENTER
        contentDescription = descricao; isSelected = marcada; accessibilityDelegate = papelDeBotao
        addView(android.widget.FrameLayout(ctx).apply {
            if (marcada) background = GradientDrawable().apply { if (redonda) shape = GradientDrawable.OVAL else cornerRadius = dp(11).toFloat(); setStroke(dp(2) + 1, COR_FILME) }
            setPadding(dp(4), dp(4), dp(4), dp(4)); addView(miolo)
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        addView(texto(nome, 11.5f, if (marcada) COR_FILME else 0xFFC4C4C4.toInt()).apply { gravity = Gravity.CENTER; maxLines = 1; includeFontPadding = false; setPadding(0, dp(2), 0, 0) })
        setOnClickListener { acao() }
        layoutParams = LinearLayout.LayoutParams(dp(60), LinearLayout.LayoutParams.MATCH_PARENT)
    }

    fun bolinha(cor: Int) = View(ctx).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(cor); setStroke(dp(1) + 1, 0xFF5A5A5A.toInt()) } }

    /** Retângulo na proporção do quadro, com nome embaixo. */
    fun forma(proporcao: Double, nome: String, marcada: Boolean, acao: () -> Unit) = coluna().apply {
        gravity = Gravity.CENTER
        contentDescription = "Formato $nome"; isSelected = marcada; accessibilityDelegate = papelDeBotao
        val cor = if (marcada) COR_FILME else 0xFFD0D0D0.toInt()
        val lado = dp(34); val w = if (proporcao >= 1) lado else (lado * proporcao).toInt(); val h = if (proporcao >= 1) (lado / proporcao).toInt() else lado
        addView(android.widget.FrameLayout(ctx).apply {
            addView(View(ctx).apply { background = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setStroke(dp(2), cor) } }, android.widget.FrameLayout.LayoutParams(w, h, Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(56), dp(48)))
        addView(texto(nome, 12f, cor).apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) })
        setOnClickListener { acao() }
    }

    companion object { const val BRANCO = 0xFFF4F4F4.toInt(); const val FRACO = 0xFFB0B0B0.toInt() }
}
