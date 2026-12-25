package com.russo.tripti

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.Borda
import com.russo.tripti.core.Estilo
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Layout
import com.russo.tripti.core.MAX_SLIDES
import com.russo.tripti.core.Papel
import com.russo.tripti.core.Projeto
import com.russo.tripti.core.Solta
import kotlin.math.min

/** Um bloco em miniatura, desenhado como vai sair. Serve para a fila de fotos e para mostrar cada estilo com a própria foto. */
@SuppressLint("ViewConstructor")
class MiniBloco(ctx: Context, private val pintor: PintorDePrevia, private val b: Bloco, private val altura: Int, private val marcado: Boolean, raio: Float) : View(ctx) {
    private val dp = resources.displayMetrics.density
    private val r = raio * dp
    private val borda = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * dp; color = COR_FILME }

    init {
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, r) }
    }

    override fun onDraw(c: Canvas) {
        // cobre a área toda e centraliza, porque a miniatura de um bloco comprido é mais curta que ele
        val e = maxOf(height / altura.toFloat(), width / (b.slides * LARGURA).toFloat())
        pintor.bloco(c, b, altura, (width - b.slides * LARGURA * e) / 2, (height - altura * e) / 2, e, leve = true)
        if (marcado) { val m = borda.strokeWidth / 2; c.drawRoundRect(RectF(m, m, width - m, height - m), r - m, r - m, borda) }
    }
}

/**
 * Parte de baixo do editor: a fila de fotos, as opções da aba aberta e as abas.
 * As abas mudam conforme o que está escolhido, e a altura é sempre a mesma para a foto não pular de tamanho.
 */
@SuppressLint("ViewConstructor")
class Painel(ctx: Context, private val p: Pecas, private val pintor: PintorDePrevia, private val acoes: Acoes) : LinearLayout(ctx) {
    interface Acoes {
        fun escolher(i: Int)
        fun adicionar()
        fun mudarBloco(f: (Bloco) -> Bloco)
        fun mudarSolta(f: (Solta) -> Solta)
        fun editarFicha()
        fun trocarLugar(d: Int)
        fun irAoCorte(direcao: Int)
        fun mudarOrdem(frente: Boolean)
        fun remover()
    }

    private enum class Aba(val rotulo: String, val icone: Int) {
        ESTILO("Estilo", R.drawable.ic_estilo), FUNDO("Fundo", R.drawable.ic_fundo), DADOS("Dados", R.drawable.ic_camera),
        SLIDES("Slides", R.drawable.ic_slides), BORDA("Borda", R.drawable.ic_estilo), POSICAO("Posição", R.drawable.ic_posicao),
    }

    private val filme = p.linha()
    private val rolo = faixa(filme)
    private val conteudo = FrameLayout(ctx)
    private val abas = p.linha()
    private var aba = Aba.ESTILO
    private var ultimo: Triple<Projeto, Int, Long?>? = null

    init {
        orientation = VERTICAL
        setPadding(0, p.dp(8), 0, p.dp(4))
        addView(rolo, LayoutParams(-1, p.dp(58)))
        addView(conteudo, LayoutParams(-1, p.dp(126)))
        addView(abas.apply { gravity = Gravity.CENTER; setPadding(p.dp(8), 0, p.dp(8), 0) }, LayoutParams(-1, p.dp(60)))
    }

    private fun faixa(l: LinearLayout) = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false; clipToPadding = false; setPadding(p.dp(14), 0, p.dp(14), 0); addView(l, LayoutParams(-2, -1))
    }

    fun mostrar(projeto: Projeto, escolhido: Int, solta: Long?) {
        val mudouEscolha = ultimo?.second != escolhido || ultimo?.first?.blocos?.size != projeto.blocos.size
        ultimo = Triple(projeto, escolhido, solta)
        montarFilme(projeto, escolhido, solta, mudouEscolha)
        val s = projeto.soltas.firstOrNull { it.id == solta }
        val b = projeto.blocos.getOrNull(escolhido)
        val lista = when {
            s != null -> listOf(Aba.BORDA, Aba.POSICAO)
            b == null -> emptyList()
            b.liso -> listOf(Aba.FUNDO, Aba.SLIDES, Aba.POSICAO)
            else -> listOf(Aba.ESTILO, Aba.FUNDO, Aba.DADOS, Aba.SLIDES, Aba.POSICAO)
        }
        val atual = if (aba in lista) aba else lista.firstOrNull() ?: return
        abas.removeAllViews()
        for (a in lista) abas.addView(p.aba(a.icone, a.rotulo, a == atual) { aba = a; ultimo?.let { mostrar(it.first, it.second, it.third) } }, if (lista.size > 3) LayoutParams(0, -1, 1f) else LayoutParams(p.dp(92), -1))
        conteudo.removeAllViews()
        val v = when {
            s != null && atual == Aba.BORDA -> bordas(s)
            s != null -> posicaoDaSolta(projeto, s)
            else -> when (atual) {
                Aba.ESTILO -> estilos(projeto, b!!)
                Aba.FUNDO -> fundos(b!!)
                Aba.DADOS -> dados(b!!)
                Aba.SLIDES -> slides(projeto, b!!)
                else -> posicao(projeto, escolhido)
            }
        }
        conteudo.addView(v, FrameLayout.LayoutParams(-1, -1))
    }

    fun redesenhar() { fun v(g: android.view.ViewGroup) { for (i in 0 until g.childCount) g.getChildAt(i).let { if (it is MiniBloco) it.invalidate() else if (it is android.view.ViewGroup) v(it) } }; v(this) }

    private fun montarFilme(projeto: Projeto, escolhido: Int, solta: Long?, mostrarEscolhido: Boolean) {
        filme.removeAllViews()
        val h = p.dp(54)
        var alvo: View? = null
        projeto.blocos.forEachIndexed { i, b ->
            val m = i == escolhido && solta == null
            val v = MiniBloco(context, pintor, b, projeto.formato.altura, m, 9f).apply {
                contentDescription = "${if (b.liso) "Slide vazio" else "Foto"} ${i + 1}, ${contar(b.slides)}"
                isSelected = m
                setOnClickListener { acoes.escolher(i) }
            }
            if (i == escolhido) alvo = v
            filme.addView(v, LayoutParams(h * LARGURA * min(b.slides, 3) / projeto.formato.altura, h).apply { marginEnd = p.dp(6) })
        }
        filme.addView(p.icone(R.drawable.ic_adicionar, "Adicionar") { acoes.adicionar() }.apply { background = p.fundo(CAIXA, 9) }, LayoutParams(h, h))
        if (mostrarEscolhido) alvo?.let { a -> rolo.post { rolo.smoothScrollTo(a.left - (rolo.width - a.width) / 2, 0) } }
    }

    private fun contar(n: Int) = if (n == 1) "1 slide" else "$n slides"

    private fun centro(vararg v: View) = p.linha().apply { gravity = Gravity.CENTER; setPadding(p.dp(14), 0, p.dp(14), 0); v.forEach { addView(it) } }

    private fun estilos(projeto: Projeto, b: Bloco): View {
        val l = p.linha()
        val w = p.dp(69)
        for (e in Estilo.entries) {
            val m = e == b.estilo
            l.addView(p.coluna().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                contentDescription = "Estilo ${e.rotulo}"; isSelected = m
                addView(MiniBloco(context, pintor, b.copy(estilo = e, slides = 1), projeto.formato.altura, m, 9f), LayoutParams(w, w * projeto.formato.altura / LARGURA))
                addView(p.texto(e.rotulo, 12.5f, if (m) COR_FILME else 0xFFC4C4C4.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, p.dp(4), 0, 0) })
                setOnClickListener { acoes.mudarBloco { it.copy(estilo = e) } }
            }, LayoutParams(-2, -2).apply { marginEnd = p.dp(9) })
        }
        return faixa(l)
    }

    private fun fundos(b: Bloco): View {
        if (!b.liso && (b.estilo == Estilo.CHEIA || b.estilo == Estilo.VISOR)) return recado("No estilo ${b.estilo.rotulo} a foto cobre o fundo. Ele aparece em Moldura, Polaroid e Mínima.")
        return centro(*Papel.entries.map { c -> p.cor(c.cor, c.rotulo, c == b.papel) { acoes.mudarBloco { it.copy(papel = c) } } }.toTypedArray())
    }

    private fun dados(b: Bloco): View = p.coluna().apply {
        gravity = Gravity.CENTER
        val f = b.ficha
        val linhas = listOf(listOfNotNull(f.camera, f.lente).joinToString(" + "), f.ajustes().joinToString("   ")).filter { it.isNotBlank() }
        val s = if (linhas.isEmpty()) "Esta foto veio sem os dados da câmera." else linhas.joinToString("\n")
        addView(p.texto(s, 14f, if (linhas.isEmpty()) Pecas.FRACO else Pecas.BRANCO).apply { gravity = Gravity.CENTER; maxLines = 3; setPadding(p.dp(20), 0, p.dp(20), p.dp(2)) })
        if (!b.estilo.temFicha) addView(p.texto("Aparecem em Visor, Polaroid e Mínima.", 12.5f, Pecas.FRACO).apply { gravity = Gravity.CENTER })
        addView(p.botao(if (linhas.isEmpty()) "Preencher" else "Editar") { acoes.editarFicha() }.apply { background = p.fundo(CAIXA, 24); contentDescription = "Editar dados da câmera" }, LayoutParams(-2, p.dp(44)).apply { topMargin = p.dp(8) })
    }

    private fun slides(projeto: Projeto, b: Bloco): View = p.coluna().apply {
        gravity = Gravity.CENTER
        addView(p.linha().apply {
            background = p.fundo(CAIXA, 26)
            addView(p.icone(R.drawable.ic_menos, "Ocupar um slide a menos", ativo = b.slides > 1) { acoes.mudarBloco { it.copy(slides = it.slides - 1) } })
            addView(p.texto(contar(b.slides), 16f, Pecas.BRANCO).apply { gravity = Gravity.CENTER; minWidth = p.dp(84) })
            addView(p.icone(R.drawable.ic_mais_um, "Ocupar um slide a mais", ativo = projeto.slides < MAX_SLIDES) { acoes.mudarBloco { it.copy(slides = it.slides + 1) } })
        }, LayoutParams(-2, p.dp(52)))
        val n = if (b.liso) 0 else Layout.slidesSemAmpliar(b, projeto.formato.altura)
        val s = when {
            b.liso -> "Um fundo só, contínuo"
            n == 0 -> "${b.fotoW} × ${b.fotoH}, menor que um slide neste estilo"
            else -> "${b.fotoW} × ${b.fotoH}, enche até ${contar(n)} sem ampliar"
        }
        addView(p.texto(s, 13f, Pecas.FRACO).apply { gravity = Gravity.CENTER; setPadding(0, p.dp(10), 0, 0) })
    }

    private fun posicao(projeto: Projeto, i: Int) = centro(
        p.azulejo(R.drawable.ic_antes, "Antes", i > 0) { acoes.trocarLugar(-1) },
        p.azulejo(R.drawable.ic_depois, "Depois", i < projeto.blocos.lastIndex) { acoes.trocarLugar(1) },
        p.azulejo(R.drawable.ic_lixo, "Remover", cor = PERIGO) { acoes.remover() },
    )

    private fun bordas(s: Solta) = centro(*Borda.entries.map { b ->
        p.cor(if (b == Borda.SEM) null else b.cor, b.rotulo, b == s.borda) { acoes.mudarSolta { it.copy(borda = b) } }
    }.toTypedArray())

    private fun posicaoDaSolta(projeto: Projeto, s: Solta): View {
        val x = projeto.centro(s)
        val i = projeto.soltas.indexOfFirst { it.id == s.id }
        return centro(
            p.azulejo(R.drawable.ic_antes, "Corte antes", projeto.corteVizinho(x, -1) != null) { acoes.irAoCorte(-1) },
            p.azulejo(R.drawable.ic_depois, "Corte depois", projeto.corteVizinho(x, 1) != null) { acoes.irAoCorte(1) },
            p.azulejo(R.drawable.ic_frente, "Frente", i < projeto.soltas.lastIndex) { acoes.mudarOrdem(true) },
            p.azulejo(R.drawable.ic_tras, "Trás", i > 0) { acoes.mudarOrdem(false) },
            p.azulejo(R.drawable.ic_lixo, "Remover", cor = PERIGO) { acoes.remover() },
        )
    }

    private fun recado(s: String) = p.texto(s, 14f, Pecas.FRACO).apply { gravity = Gravity.CENTER; setPadding(p.dp(28), 0, p.dp(28), 0) }

    companion object { const val CAIXA = 0xFF232323.toInt(); const val PERIGO = 0xFFFF8A7A.toInt() }
}
