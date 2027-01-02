package com.russo.tripti

import android.annotation.SuppressLint
import android.app.Activity
import android.text.format.DateUtils
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView

/** Tela inicial: os projetos salvos, o botão de começar outro e a entrada das configurações, com um ponto quando há versão nova. */
@SuppressLint("ViewConstructor")
class Inicio(private val tela: Activity, private val p: Pecas, private val pintor: PintorDePrevia, private val at: Atualizador, private val acoes: Acoes) : LinearLayout(tela) {
    interface Acoes {
        fun novo()
        fun novoLiso()
        fun modelos()
        fun novoStory()
        fun abrir(s: Salvo)
        fun renomear(s: Salvo)
        fun duplicar(s: Salvo)
        /** Começa outro post com o mesmo visual e os espaços vazios. */
        fun usarComoModelo(s: Salvo)
        fun apagar(s: Salvo)
        fun configurar()
    }

    private val topo = p.linha().apply { setPadding(p.dp(16), p.dp(8), p.dp(12), p.dp(8)) }
    private val lista = p.coluna().apply { setPadding(p.dp(16), 0, p.dp(16), p.dp(16)) }
    private var salvos: List<Salvo> = emptyList()

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF000000.toInt())
        addView(topo, LayoutParams(-1, -2))
        addView(ScrollView(tela).apply { isFillViewport = true; addView(lista) }, LayoutParams(-1, 0, 1f))
    }

    fun mostrar(l: List<Salvo>) { salvos = l; montar() }

    fun redesenhar() { for (i in 0 until lista.childCount) (lista.getChildAt(i).tag as? Capa)?.invalidate() }

    private fun montar() {
        topo.removeAllViews(); lista.removeAllViews()
        topo.addView(p.titulo(if (salvos.isEmpty()) "Tripti" else "Projetos", 28f)); topo.addView(p.folga())
        topo.addView(FrameLayout(tela).apply {
            addView(p.icone(R.drawable.ic_ajustes, if (at.nova != null) "Configurações, há uma versão nova" else "Configurações") { acoes.configurar() }, FrameLayout.LayoutParams(p.dp(48), p.dp(48)))
            if (at.nova != null) addView(View(tela).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(COR_FILME); setStroke(p.dp(2), 0xFF000000.toInt()) } },
                FrameLayout.LayoutParams(p.dp(14), p.dp(14), Gravity.TOP or Gravity.END).apply { setMargins(0, p.dp(7), p.dp(6), 0) })
        })
        if (salvos.isEmpty()) { lista.addView(vazio(), LayoutParams(-1, 0, 1f)); return }
        topo.addView(p.botao("Novo", cheio = true) {
            Folha.abrir(tela, p, "Como você quer começar?", listOf(Novidade.MODELO to acoes::modelos, Novidade.SLIDE_COM_FOTO to acoes::novo, Novidade.SLIDE_VAZIO to acoes::novoLiso, Novidade.STORY to acoes::novoStory))
        }.apply { (layoutParams as LayoutParams).marginStart = p.dp(6) })
        salvos.forEach { lista.addView(item(it)) }
    }

    private fun vazio() = p.coluna().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(p.dp(12), 0, p.dp(12), 0)
        addView(p.titulo("Monte um carrossel sem perder qualidade", 30f))
        addView(p.texto("Cada foto pode ocupar um ou vários slides seguidos. Os originais não são alterados.", 16f, Pecas.BRANCO).apply { setPadding(0, p.dp(12), 0, p.dp(24)) })
        addView(p.botao("Escolher fotos", cheio = true) { acoes.novo() })
        addView(p.botao("Usar um modelo pronto") { acoes.modelos() }.apply { setPadding(0, 0, p.dp(14), 0) }, LayoutParams(-2, p.dp(48)).apply { topMargin = p.dp(6) })
        addView(p.botao("Começar com slides vazios") { acoes.novoLiso() }.apply { setPadding(0, 0, p.dp(14), 0) })
    }

    private fun item(s: Salvo): View {
        val capa = Capa(tela, pintor, s.projeto)
        val n = s.projeto.slides
        val quando = if (System.currentTimeMillis() - s.mudou < DateUtils.MINUTE_IN_MILLIS) "agora" else DateUtils.getRelativeTimeSpanString(s.mudou, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
        return p.coluna().apply {
            tag = capa
            layoutParams = LayoutParams(-1, -2).apply { topMargin = p.dp(12) }
            addView(capa.apply { clipToOutline = true; outlineProvider = CANTOS; contentDescription = "Abrir ${s.nome}"; setOnClickListener { acoes.abrir(s) } }, LayoutParams(-1, p.dp(148)))
            addView(p.linha().apply {
                addView(p.coluna().apply {
                    setPadding(0, p.dp(8), 0, p.dp(8)); setOnClickListener { acoes.abrir(s) }
                    addView(p.texto(s.nome, 16f, Pecas.BRANCO).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                    addView(p.texto((when (n) { 0 -> "Sem fotos"; 1 -> "1 slide"; else -> "$n slides" }) + ", $quando", 13f, Pecas.FRACO))
                }, LayoutParams(0, -2, 1f))
                addView(p.icone(R.drawable.ic_mais, "Opções de ${s.nome}") { v ->
                    PopupMenu(tela, v).apply {
                        menu.add("Renomear").setOnMenuItemClickListener { acoes.renomear(s); true }
                        menu.add("Duplicar").setOnMenuItemClickListener { acoes.duplicar(s); true }
                        if (n > 0) menu.add("Usar como modelo").setOnMenuItemClickListener { acoes.usarComoModelo(s); true }
                        menu.add("Apagar").setOnMenuItemClickListener { acoes.apagar(s); true }
                    }.show()
                })
            })
        }
    }

    fun buscarVersao() = at.procurarSozinho { if (isAttachedToWindow) montar() }

    companion object {
        val CANTOS = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, 14 * v.resources.displayMetrics.density)
        }
    }
}
