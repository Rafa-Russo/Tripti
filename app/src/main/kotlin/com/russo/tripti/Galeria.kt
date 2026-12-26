package com.russo.tripti

import android.annotation.SuppressLint
import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import com.russo.tripti.core.Formato
import com.russo.tripti.core.Modelo
import com.russo.tripti.core.Modelos

/** Os modelos prontos, desenhados como vão sair. */
@SuppressLint("ViewConstructor")
class Galeria(tela: Activity, p: Pecas, pintor: PintorDePrevia, voltar: () -> Unit, escolher: (Modelo) -> Unit) : LinearLayout(tela) {
    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF000000.toInt())
        isClickable = true // não deixa o toque passar para a tela de trás
        addView(p.linha().apply {
            setPadding(p.dp(8), p.dp(8), p.dp(16), p.dp(4))
            addView(p.icone(R.drawable.ic_voltar, "Voltar aos projetos") { voltar() })
            addView(p.titulo("Modelos", 28f).apply { setPadding(p.dp(8), 0, 0, 0) })
        })
        val lista = p.coluna().apply { setPadding(p.dp(16), 0, p.dp(16), p.dp(24)) }
        for (m in Modelos.todos) lista.addView(p.coluna().apply {
            setPadding(0, p.dp(12), 0, p.dp(8))
            contentDescription = "Usar modelo ${m.nome}, ${conta(m)}. ${m.explicacao}"
            val largura = resources.displayMetrics.widthPixels - p.dp(32)
            addView(Capa(tela, pintor, m.montar(Exemplo.fotos(m), Formato.F34)).apply { clipToOutline = true; outlineProvider = Inicio.CANTOS; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
                LayoutParams(-1, largura * Formato.F34.altura / (m.slides * com.russo.tripti.core.LARGURA)))
            addView(p.texto(m.nome, 17f, Pecas.BRANCO).apply { setPadding(0, p.dp(8), 0, 0); typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) })
            addView(p.texto("${conta(m)}. ${m.explicacao}", 14f, Pecas.FRACO).apply { setPadding(0, p.dp(2), 0, 0) })
            setOnClickListener { escolher(m) }
        })
        addView(ScrollView(tela).apply { addView(lista) }, LayoutParams(-1, 0, 1f))
    }

    /** "1 vídeo e 4 fotos". */
    private fun conta(m: Modelo) = listOf(m.videos.size to "vídeo", m.fotos to "foto").filter { it.first > 0 }.joinToString(" e ") { (n, s) -> if (n == 1) "1 $s" else "$n ${s}s" }
}
