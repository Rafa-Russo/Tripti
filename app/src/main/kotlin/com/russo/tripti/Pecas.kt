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

    private fun fundo(cor: Int): Drawable {
        fun forma(c: Int) = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(c) }
        return RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), forma(cor), forma(-1))
    }

    private val papelDeBotao = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(v: View, n: AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(v, n); n.className = "android.widget.Button" }
    }

    fun botao(s: String, cheio: Boolean = false, marcado: Boolean = false, ativo: Boolean = true, acao: () -> Unit) = TextView(ctx).apply {
        text = s; textSize = 15f; gravity = Gravity.CENTER; minHeight = dp(48); minWidth = dp(48); setPadding(dp(14), 0, dp(14), 0)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(when { cheio -> 0xFF000000.toInt(); !ativo -> 0xFF5E5E5E.toInt(); marcado -> COR_FILME; else -> BRANCO })
        background = fundo(if (cheio) COR_FILME else 0)
        isEnabled = ativo; isSelected = marcado; accessibilityDelegate = papelDeBotao
        setOnClickListener { acao() }
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48))
    }

    fun icone(desenho: Int, nome: String, acao: (View) -> Unit) = ImageView(ctx).apply {
        setImageResource(desenho); contentDescription = nome; scaleType = ImageView.ScaleType.CENTER; background = fundo(0)
        accessibilityDelegate = papelDeBotao
        setOnClickListener { acao(it) }
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
    }

    companion object { const val BRANCO = 0xFFF4F4F4.toInt(); const val FRACO = 0xFFB0B0B0.toInt() }
}
