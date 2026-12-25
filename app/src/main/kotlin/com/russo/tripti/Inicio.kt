package com.russo.tripti

import android.annotation.SuppressLint
import android.app.Activity
import android.text.format.DateUtils
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView

/** Tela inicial: os projetos salvos, o botão de começar outro e o aviso de versão nova. */
@SuppressLint("ViewConstructor")
class Inicio(private val tela: Activity, private val p: Pecas, private val pintor: PintorDePrevia, private val at: Atualizador, private val acoes: Acoes) : LinearLayout(tela) {
    interface Acoes {
        fun novo()
        fun novoLiso()
        fun abrir(s: Salvo)
        fun renomear(s: Salvo)
        fun duplicar(s: Salvo)
        fun apagar(s: Salvo)
    }

    private val topo = p.linha().apply { setPadding(p.dp(16), p.dp(8), p.dp(12), p.dp(8)) }
    private val lista = p.coluna().apply { setPadding(p.dp(16), 0, p.dp(16), p.dp(16)) }
    private val recado = p.texto("", 13f, Pecas.FRACO).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
    private var salvos: List<Salvo> = emptyList()

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF000000.toInt())
        recado.text = "Versão ${at.instalada}"
        addView(topo, LayoutParams(-1, -2))
        addView(ScrollView(tela).apply { isFillViewport = true; addView(lista) }, LayoutParams(-1, 0, 1f))
    }

    fun mostrar(l: List<Salvo>) { salvos = l; montar() }

    fun redesenhar() { for (i in 0 until lista.childCount) (lista.getChildAt(i).tag as? Capa)?.invalidate() }

    private fun montar() {
        topo.removeAllViews(); lista.removeAllViews()
        if (salvos.isNotEmpty()) {
            topo.addView(p.titulo("Projetos", 28f)); topo.addView(p.folga()); 
            topo.addView(p.botao("Novo", cheio = true) {
                Folha.abrir(tela, p, "Como você quer começar?", listOf(Novidade.SLIDE_COM_FOTO to acoes::novo, Novidade.SLIDE_VAZIO to acoes::novoLiso))
            })
        }
        if (at.avisar) lista.addView(cartaoDeVersao())
        if (salvos.isEmpty()) lista.addView(vazio(), LayoutParams(-1, 0, 1f)) else salvos.forEach { lista.addView(item(it)) }
        lista.addView(p.linha().apply {
            (recado.parent as? android.view.ViewGroup)?.removeView(recado)
            addView(recado, LayoutParams(0, -2, 1f)); addView(p.botao("Buscar atualização", ativo = !at.ocupado) { buscar() })
        }, LayoutParams(-1, -2).apply { topMargin = p.dp(16) })
    }

    private fun vazio() = p.coluna().apply {
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding(p.dp(12), 0, p.dp(12), 0)
        addView(p.titulo("Monte um carrossel sem perder qualidade", 30f))
        addView(p.texto("Cada foto pode ocupar um ou vários slides seguidos. Os originais não são alterados.", 16f, Pecas.BRANCO).apply { setPadding(0, p.dp(12), 0, p.dp(24)) })
        addView(p.botao("Escolher fotos", cheio = true) { acoes.novo() })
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
                        menu.add("Apagar").setOnMenuItemClickListener { acoes.apagar(s); true }
                    }.show()
                })
            })
        }
    }

    // ---------- atualização ----------

    private fun cartaoDeVersao() = p.linha().apply {
        val n = at.nova!!
        layoutParams = LayoutParams(-1, -2).apply { topMargin = p.dp(4); bottomMargin = p.dp(8) }
        addView(p.texto("Versão ${n.versao} disponível", 15f, COR_FILME), LayoutParams(0, -2, 1f))
        addView(p.botao("Depois") { at.depois(); montar() })
        addView(p.botao("Atualizar", cheio = true, ativo = !at.ocupado) { instalar() })
    }

    fun buscarSozinho() = at.procurarSozinho { if (isAttachedToWindow) montar() }

    private fun buscar() {
        recado.text = "Procurando"
        at.procurar {
            if (tela.isDestroyed) return@procurar
            recado.text = when (it) {
                Atualizador.Busca.ACHOU -> "Versão ${at.nova?.versao} encontrada"
                Atualizador.Busca.EM_DIA -> "Você já está na versão mais recente, ${at.instalada}"
                Atualizador.Busca.ERRO -> "Não consegui consultar agora. Tente de novo mais tarde."
            }
            if (it == Atualizador.Busca.ACHOU) instalar()
        }
    }

    private fun instalar() {
        at.instalar({ if (!tela.isDestroyed) recado.text = it }) { erro ->
            if (!tela.isDestroyed) { recado.text = erro ?: "Confirme no instalador do Android"; montar() }
        }
        montar()
    }

    private companion object {
        val CANTOS = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, 14 * v.resources.displayMetrics.density)
        }
    }
}
