package com.russo.tripti

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextUtils
import android.view.DragEvent
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.Borda
import com.russo.tripti.core.Cartela
import com.russo.tripti.core.Desenho
import com.russo.tripti.core.Estilo
import com.russo.tripti.core.Divisao
import com.russo.tripti.core.Filme
import com.russo.tripti.core.Fonte
import com.russo.tripti.core.Intensidade
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Lado
import com.russo.tripti.core.Layout
import com.russo.tripti.core.MAX_SLIDES
import com.russo.tripti.core.Papel
import com.russo.tripti.core.Projeto
import com.russo.tripti.core.Solta
import com.russo.tripti.core.Texto
import com.russo.tripti.core.Vao
import com.russo.tripti.core.Video
import com.russo.tripti.core.celulasDe
import com.russo.tripti.core.gradeDe
import com.russo.tripti.core.vagos
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Um bloco em miniatura, desenhado como vai sair. Serve para a fila de fotos e para mostrar cada estilo com a própria foto. */
@SuppressLint("ViewConstructor")
class MiniBloco(ctx: Context, private val pintor: PintorDePrevia, private val b: Bloco, private val altura: Int, private val marcado: Boolean, raio: Float, private val comLixo: Boolean = false, private val comSelo: Boolean = true) : View(ctx) {
    private val dp = resources.displayMetrics.density
    private val r = raio * dp
    private val borda = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * dp; color = COR_FILME }

    private val lixo = if (comLixo) ctx.getDrawable(R.drawable.ic_lixo)!!.mutate().apply { setTint(0xFFFFFFFF.toInt()) } else null

    init {
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, r) }
    }

    override fun onDraw(c: Canvas) {
        // cobre a área toda e centraliza, porque a miniatura de um bloco comprido é mais curta que ele
        val e = maxOf(height / altura.toFloat(), width / (b.slides * LARGURA).toFloat())
        pintor.bloco(c, b, altura, (width - b.slides * LARGURA * e) / 2, (height - altura * e) / 2, e, leve = true, comSelo = comSelo)
        lixo?.let {
            c.drawColor(0xB3000000.toInt())
            val m = (12 * dp).toInt(); it.setBounds(width / 2 - m, height / 2 - m, width / 2 + m, height / 2 + m); it.draw(c)
        }
        if (marcado) { val m = borda.strokeWidth / 2; c.drawRoundRect(RectF(m, m, width - m, height - m), r - m, r - m, borda) }
    }
}

/**
 * Parte de baixo do editor: a fila de fotos, as opções da aba aberta e as abas.
 * Na fila, segurar e arrastar muda a ordem. O primeiro toque mostra a lixeira e o segundo apaga.
 * As abas mudam conforme o que está escolhido, e a altura é sempre a mesma para a foto não pular de tamanho.
 */
@SuppressLint("ViewConstructor")
class Painel(ctx: Context, private val p: Pecas, private val pintor: PintorDePrevia, private val fotos: Fotos, private val tocador: Tocador, private val acoes: Acoes) : LinearLayout(ctx) {
    interface Acoes {
        fun escolher(i: Int)
        fun adicionar()
        fun mudarBloco(f: (Bloco) -> Bloco)
        fun fundoEmTodos()
        fun mudarSolta(f: (Solta) -> Solta)
        fun mudarCamada(frente: Boolean)
        /** Inclina a foto por cima [id]; [soltou] fecha o passo do Desfazer. */
        fun girar(id: Long, graus: Double, soltou: Boolean)
        fun escreverTexto()
        fun mudarTexto(f: (Texto) -> Texto)
        fun editarFicha()
        fun editarLegenda(emCima: Boolean)
        fun reordenar(de: Int, para: Int)
        fun apagar(i: Int)
        fun trocarFoto()
        /** Abre o seletor para o espaço vazio escolhido. */
        fun preencher()
        fun preencherVarios()
        fun tirarEspaco()
        /** Muda a divisão ou o espaço da grade do slide do bloco [bloco]. */
        fun mudarGrade(bloco: Long, g: Divisao, vao: Vao)
        fun enquadrar(ligado: Boolean)
        fun mudarVideo(f: (Video) -> Video)
        /** O dedo está em um dos lados do corte: mostra o [instante] dele. */
        fun verInstante(instante: Long)
        fun tocar()
    }

    private enum class Aba(val rotulo: String, val icone: Int) {
        ESPACO("Espaços", R.drawable.ic_adicionar), GRADE("Grade", R.drawable.ic_grade),
        ESTILO("Estilo", R.drawable.ic_estilo), FUNDO("Fundo", R.drawable.ic_fundo), DESENHO("Desenho", R.drawable.ic_desenho), DADOS("Dados", R.drawable.ic_camera),
        TEXTO("Texto", R.drawable.ic_lapis), SLIDES("Slides", R.drawable.ic_slides), BORDA("Acabamento", R.drawable.ic_estilo), FOTO("Foto", R.drawable.ic_foto), FORMA("Formato", R.drawable.ic_forma), GIRO("Girar", R.drawable.ic_girar),
        VIDEO("Vídeo", R.drawable.ic_video), QUADRO("Quadro", R.drawable.ic_enquadrar),
        LETRA("Letra", R.drawable.ic_texto), COR("Cor", R.drawable.ic_fundo),
    }

    private val filme = p.linha()
    private val rolo = faixa(filme)
    private val conteudo = FrameLayout(ctx)
    private val abas = p.linha()
    private var aba = Aba.ESTILO
    private var ultimo: Triple<Projeto, Int, Long?>? = null
    /** Bloco que mostra a lixeira na fila. Só depois de um toque nele, nunca por ter sido escolhido na mesa. */
    private var comLixeira: Long? = null
    private var tocouAgora = false
    private var ultimaSolta: Long? = null
    /** A pessoa está mexendo na foto por dentro do quadro. */
    var enquadrando = false; private set
    private val meta = p.dp(6)

    init {
        orientation = VERTICAL
        setPadding(0, p.dp(8), 0, p.dp(4))
        rolo.setOnDragListener { v, e -> aoArrastar.onDrag(v, e) }
        addView(rolo, LayoutParams(-1, p.dp(58)))
        addView(conteudo, LayoutParams(-1, p.dp(126)))
        addView(abas.apply { gravity = Gravity.CENTER; setPadding(p.dp(8), 0, p.dp(8), 0) }, LayoutParams(-1, p.dp(60)))
    }

    /** Onde cada lista do painel parou. A aba é refeita a cada escolha, e sem isto a lista voltaria para o começo. */
    private val paradas = HashMap<String, Int>()
    private val amostras = Amostras()
    fun fechar() = amostras.fechar()

    /** Lista que rola de lado. Com [nome], ela reaparece onde estava enquanto a mesma foto continuar escolhida. */
    private fun faixa(l: LinearLayout, nome: String? = null): HorizontalScrollView = object : HorizontalScrollView(context) {
        private var chegou = nome == null
        override fun onLayout(mudou: Boolean, a: Int, b: Int, c: Int, d: Int) {
            super.onLayout(mudou, a, b, c, d)
            if (!chegou && width > 0) { chegou = true; paradas[nome]?.let { scrollTo(it, 0) } }
        }
        override fun onScrollChanged(x: Int, y: Int, antesX: Int, antesY: Int) { super.onScrollChanged(x, y, antesX, antesY); if (nome != null && chegou) paradas[nome] = x }
    }.apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; setPadding(p.dp(14), 0, p.dp(14), 0); addView(l, LayoutParams(-2, -1)) }

    fun mostrar(projeto: Projeto, escolhido: Int, solta: Long?) {
        val mudouEscolha = ultimo?.second != escolhido || ultimo?.first?.blocos?.size != projeto.blocos.size
        if (mudouEscolha || ultimo?.third != solta) paradas.clear()
        ultimo = Triple(projeto, escolhido, solta)
        if (!tocouAgora) comLixeira = null
        tocouAgora = false
        montarFilme(projeto, escolhido, solta, mudouEscolha)
        if (enquadrando && (solta == null || solta != ultimaSolta)) { enquadrando = false; acoes.enquadrar(false) }
        ultimaSolta = solta
        val s = projeto.soltas.firstOrNull { it.id == solta }
        val b = projeto.blocos.getOrNull(escolhido)
        val lista = when {
            s?.fixa == true -> listOf(if (s.vaga) Aba.ESPACO else if (s.video != null) Aba.VIDEO else Aba.FOTO, Aba.GRADE)
            s?.vaga == true -> listOf(Aba.ESPACO, Aba.FORMA, Aba.BORDA)
            s?.texto != null -> listOf(Aba.TEXTO, Aba.LETRA, Aba.COR)
            s?.video != null -> listOf(Aba.VIDEO, Aba.QUADRO, Aba.FORMA, Aba.BORDA)
            s != null -> listOf(Aba.FOTO, Aba.FORMA, Aba.GIRO, Aba.BORDA)
            b == null -> emptyList()
            b.vago -> listOf(Aba.ESPACO, Aba.ESTILO, Aba.FUNDO)
            // a grade é de um slide só, então ele não cresce
            b.liso -> projeto.celulasDe(b.id).isNotEmpty().let { g -> listOfNotNull(Aba.ESPACO.takeIf { projeto.vagos().isNotEmpty() }, Aba.GRADE.takeIf { g }, Aba.FUNDO, Aba.DESENHO, Aba.SLIDES.takeIf { !g }) }
            b.video != null -> listOf(Aba.VIDEO, Aba.ESTILO, Aba.FUNDO, if (b.estilo == Estilo.POLAROID) Aba.TEXTO else Aba.DADOS)
            else -> listOf(Aba.ESTILO, Aba.FUNDO, if (b.estilo == Estilo.POLAROID) Aba.TEXTO else Aba.DADOS, Aba.SLIDES)
        }
        val atual = if (aba in lista) aba else lista.firstOrNull() ?: return
        abas.removeAllViews()
        for (a in lista) abas.addView(p.aba(a.icone, a.rotulo, a == atual) { aba = a; ultimo?.let { mostrar(it.first, it.second, it.third) } }, if (lista.size > 3) LayoutParams(0, -1, 1f) else LayoutParams(p.dp(92), -1))
        conteudo.removeAllViews()
        controles = null
        val v = when {
            atual == Aba.ESPACO -> espacos(projeto, s?.vaga == true || s == null && b!!.vago, s?.fixa == true)
            atual == Aba.GRADE -> grade(projeto, s?.ancora ?: b!!.id)
            atual == Aba.VIDEO -> video(s?.id ?: b!!.id, s?.uri ?: b!!.uri, (s?.video ?: b!!.video)!!)
            s?.texto != null -> when (atual) { Aba.LETRA -> letras(s.texto!!); Aba.COR -> cores(projeto, projeto.blocos.first { it.id == s.ancora }, s.texto!!.cor) { c -> acoes.mudarTexto { it.copy(cor = c!!) } }; else -> textoSolto(projeto, s, s.texto!!) }
            s != null -> when (atual) { Aba.FOTO, Aba.QUADRO -> fotoSolta(projeto, s); Aba.FORMA -> formas(s); Aba.GIRO -> giro(s); else -> acabamento(s) }
            else -> when (atual) {
                Aba.ESTILO -> estilos(projeto, b!!)
                Aba.FUNDO -> fundos(projeto, b!!)
                Aba.DESENHO -> desenho(b!!)
                Aba.DADOS -> dados(b!!)
                Aba.TEXTO -> textos(b!!)
                else -> slides(projeto, b!!)
            }
        }
        conteudo.addView(v, FrameLayout.LayoutParams(-1, -1))
    }

    fun redesenhar() { fun v(g: android.view.ViewGroup) { for (i in 0 until g.childCount) g.getChildAt(i).let { if (it is MiniBloco || it is FaixaDeCorte) it.invalidate() else if (it is android.view.ViewGroup) v(it) } }; v(this) }

    private fun montarFilme(projeto: Projeto, escolhido: Int, solta: Long?, mostrarEscolhido: Boolean) {
        filme.removeAllViews()
        val h = p.dp(54)
        var alvo: View? = null
        projeto.blocos.forEachIndexed { i, b ->
            val m = i == escolhido && solta == null
            val lixeira = b.id == comLixeira
            val v = MiniBloco(context, pintor, b, projeto.formato.altura, m, 9f, lixeira).apply {
                val nome = "${if (b.liso) "Slide vazio" else if (b.vago) "Espaço" else if (b.video != null) "Vídeo" else "Foto"} ${i + 1}"
                contentDescription = if (lixeira) "Apagar $nome" else "$nome, ${contar(b.slides)}"
                isSelected = m
                setOnClickListener { if (lixeira) acoes.apagar(i) else { comLixeira = b.id; tocouAgora = true; acoes.escolher(i) } }
                setOnLongClickListener { arrastar(it, i); true }
            }
            if (i == escolhido) alvo = v
            filme.addView(v, LayoutParams(h * LARGURA * min(b.slides, 3) / projeto.formato.altura, h).apply { marginEnd = meta })
        }
        filme.addView(p.icone(R.drawable.ic_adicionar, "Adicionar") { acoes.adicionar() }.apply { background = p.fundo(CAIXA, 9) }, LayoutParams(h, h))
        if (mostrarEscolhido) alvo?.let { a -> rolo.post { rolo.smoothScrollTo(a.left - (rolo.width - a.width) / 2, 0) } }
    }

    private fun arrastar(v: View, de: Int) {
        if ((ultimo?.first?.blocos?.size ?: 0) < 2) return
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        v.startDragAndDrop(null, View.DragShadowBuilder(v), Arrasto(de), 0)
    }

    private class Arrasto(val de: Int) { var para = de }

    /** Enquanto o dedo anda, as outras fotos abrem espaço onde ela vai cair. A ordem só muda ao soltar. */
    private val aoArrastar = OnDragListener { _, e ->
        val a = e.localState as? Arrasto ?: return@OnDragListener false
        val total = ultimo?.first?.blocos?.size ?: 0
        val movida = filme.getChildAt(a.de) ?: return@OnDragListener false
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> movida.alpha = 0.25f
            DragEvent.ACTION_DRAG_LOCATION -> {
                val x = e.x + rolo.scrollX - rolo.paddingLeft
                if (e.x < p.dp(48)) rolo.smoothScrollBy(-p.dp(28), 0) else if (e.x > rolo.width - p.dp(48)) rolo.smoothScrollBy(p.dp(28), 0)
                var n = 0
                for (i in 0 until total) if (i != a.de) { val c = filme.getChildAt(i); if (x > c.left + c.width / 2f) n++ }
                if (n != a.para) {
                    a.para = n
                    val passo = (movida.width + meta).toFloat()
                    var andou = 0f
                    for (i in 0 until total) {
                        if (i == a.de) continue
                        val c = filme.getChildAt(i)
                        val d = when { i > a.de && i <= n -> -passo; i < a.de && i >= n -> passo; else -> 0f }
                        if (d < 0) andou += c.width + meta else if (d > 0) andou -= c.width + meta
                        c.animate().translationX(d).setDuration(130).start()
                    }
                    movida.animate().translationX(andou).setDuration(130).start()
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                for (i in 0 until filme.childCount) filme.getChildAt(i).apply { animate().cancel(); translationX = 0f; alpha = 1f }
                // vale onde o espaço estava aberto, mesmo se o dedo escapar um pouco para fora da fila
                if (a.para != a.de) post { acoes.reordenar(a.de, a.para) }
            }
        }
        true
    }

    private fun contar(n: Int) = if (n == 1) "1 slide" else "$n slides"

    private fun centro(vararg v: View) = p.linha().apply { gravity = Gravity.CENTER; setPadding(p.dp(14), 0, p.dp(14), 0); v.forEach { addView(it) } }

    private fun estilos(projeto: Projeto, b: Bloco): View {
        val l = p.linha()
        val w = p.dp(if (projeto.formato.story) 52 else 69) // a mesma altura de miniatura, para a mesa não encolher
        for (e in Estilo.entries) {
            val m = e == b.estilo
            l.addView(p.coluna().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                contentDescription = "Estilo ${e.rotulo}"; isSelected = m
                addView(MiniBloco(context, pintor, b.copy(estilo = e, slides = 1), projeto.formato.altura, m, 9f, comSelo = false), LayoutParams(w, w * projeto.formato.altura / LARGURA))
                addView(p.texto(e.rotulo, 12.5f, if (m) COR_FILME else 0xFFC4C4C4.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, p.dp(4), 0, 0) })
                setOnClickListener { acoes.mudarBloco { it.copy(estilo = e) } }
            }, LayoutParams(-2, -2).apply { marginEnd = p.dp(9) })
        }
        return faixa(l, "estilos")
    }

    /** Refaz a aba aberta quando as cores de uma foto ficam prontas. */
    fun coresProntas() { if (aba == Aba.FUNDO || aba == Aba.COR) ultimo?.let { mostrar(it.first, it.second, it.third) } }

    /** Materiais em cima, em quadrados, e cores embaixo, em bolinhas. Os dois combinam, e cada material já aparece na cor escolhida. */
    private fun fundos(projeto: Projeto, b: Bloco): View {
        if (!b.mostraFundo) return recado("No estilo ${b.estilo.rotulo} a foto cobre o fundo. Ele aparece em Moldura, Polaroid e Mínima.")
        val material = b.papel.takeIf { it.textura }
        val atual = b.cor ?: b.papel.cor.takeIf { material == null }

        val materiais = p.linha()
        materiais.addView(p.opcao(Quadradinho(context, amostras, null, atual), "Liso", "Material Liso", material == null, redonda = false) { acoes.mudarBloco { it.comMaterial(null) } })
        for (m in listOf(Papel.CARTOLINA, Papel.CREME, Papel.AREIA, Papel.PONTILHADO, Papel.QUADRICULADO, Papel.KRAFT))
            // no liso branco, que é o começo de tudo, os materiais aparecem na cor de fábrica: é assim que eles entram
            materiais.addView(p.opcao(Quadradinho(context, amostras, m, b.comMaterial(m).tingida), m.rotulo, "Material ${m.rotulo}", m == material, redonda = false) { acoes.mudarBloco { it.comMaterial(m) } })

        val cores: View = if (material?.tinge == false) p.texto("O ${material.rotulo} tem a cor dele. Para mudar a cor, escolha outro material.", 13f, Pecas.FRACO).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(p.dp(18), 0, p.dp(18), 0) }
        else cores(projeto, b, atual, material?.cor) { c -> acoes.mudarBloco { it.comCor(c) } }
        // fica parado ao lado da lista, para não se perder no fim dela, e some quando todos já estão iguais
        val emCima = p.linha().apply { addView(faixa(materiais, "materiais"), LayoutParams(0, -1, 1f)) }
        if (projeto.fundoDiferente(projeto.blocos.indexOfFirst { it.id == b.id })) {
            emCima.addView(View(context).apply { setBackgroundColor(0xFF3A3A3A.toInt()) }, LayoutParams(p.dp(1), p.dp(38)).apply { bottomMargin = p.dp(14) })
            emCima.addView(p.opcao(ImageView(context).apply { setImageResource(R.drawable.ic_slides); scaleType = ImageView.ScaleType.CENTER; background = p.fundo(CAIXA, 9) }, "Em todos", "Usar este fundo em todos os slides", false, redonda = false) { acoes.fundoEmTodos() })
        }
        return p.coluna().apply { addView(emCima, LayoutParams(-1, 0, 1f)); addView(cores, LayoutParams(-1, 0, 1f)) }
    }

    /** Lisas, as das fotos e as de papelaria. [original] é a cor de fábrica do material, que devolve nulo ao ser escolhida. */
    private fun cores(projeto: Projeto, b: Bloco, atual: Int?, original: Int? = null, escolher: (Int?) -> Unit): View {
        val l = p.linha()
        fun por(c: Int, nome: String, marcada: Boolean = atual == c, valor: Int? = c) = l.addView(p.opcao(p.bolinha(c), nome, nome, marcada, redonda = true) { escolher(valor) })
        fun divisor() = l.addView(View(context).apply { setBackgroundColor(0xFF3A3A3A.toInt()) }, LayoutParams(p.dp(1), p.dp(38)).apply { setMargins(p.dp(4), 0, p.dp(4), p.dp(14)) })
        if (original != null) por(original, "Original", atual == null, null)
        for (c in Papel.entries.filter { !it.textura }) por(c.cor, c.rotulo)
        divisor()
        // um slide com foto usa as cores dela; um vazio, as das fotos que estão por cima dele e, se não houver, as do carrossel
        val origem = if (b.temFoto) listOf(Fotos.capa(b.uri, b.video)) else projeto.soltas.filter { it.temFoto && it.ancora == b.id }.map { Fotos.capa(it.uri, it.video) }.distinct().ifEmpty { projeto.fotos() }.take(3)
        val prontas = origem.map { fotos.cores(it) }
        if (prontas.any { it == null }) l.addView(p.texto("Lendo as cores\nda foto", 12f, Pecas.FRACO).apply { setPadding(p.dp(8), 0, p.dp(8), p.dp(12)) })
        else {
            val nomes = listOf("Claro", "Escuro", "Cor 1", "Cor 2", "Cor 3", "Cor 4")
            val porFoto = if (origem.size == 1) 6 else 4
            prontas.filterNotNull().flatMap { it.take(porFoto).mapIndexed { i, c -> c to nomes[i] } }.distinctBy { it.first }.forEach { (c, nome) -> por(c, nome) }
        }
        if (origem.isNotEmpty()) divisor()
        for ((nome, c) in Cartela.cores) por(c, nome)
        return faixa(l, "cores")
    }

    /** Mostra a aba Espaços na próxima vez que o painel for montado, para quem acabou de abrir um modelo. */
    fun irParaEspacos() { aba = Aba.ESPACO }

    /** O mesmo com a aba Grade, para quem acabou de pôr uma. */
    fun irParaGrade() { aba = Aba.GRADE }

    /** As divisões, desenhadas na forma do slide, e o espaço entre as fotos. Fica apagada a que não tem lugar para as fotos que já entraram. */
    private fun grade(projeto: Projeto, bloco: Long): View {
        val (agora, vao) = projeto.gradeDe(bloco) ?: (null to (projeto.celulasDe(bloco).firstOrNull()?.espaco?.celula?.vao ?: Vao.JUNTAS))
        val cheias = projeto.celulasDe(bloco).count { it.temFoto }
        val l = p.linha().apply { gravity = Gravity.CENTER }
        val h = p.dp(54)
        for (g in Divisao.entries) {
            val m = g == agora; val ativo = g.partes >= cheias
            l.addView(p.coluna().apply {
                gravity = Gravity.CENTER; contentDescription = "Grade de ${g.rotulo}"; isSelected = m; isEnabled = ativo; alpha = if (ativo) 1f else 0.35f
                addView(MiniGrade(context, g, projeto.formato.altura, if (m) COR_FILME else 0xFFD0D0D0.toInt()), LayoutParams(h * LARGURA / projeto.formato.altura, h))
                addView(p.texto(g.rotulo, 11.5f, if (m) COR_FILME else 0xFFC4C4C4.toInt()).apply { gravity = Gravity.CENTER; maxLines = 1; includeFontPadding = false; setPadding(0, p.dp(4), 0, 0) })
                setOnClickListener { acoes.mudarGrade(bloco, g, vao) }
            }, LayoutParams(p.dp(64), -1))
        }
        return p.coluna().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(faixa(l, "grades").apply { isFillViewport = true }, LayoutParams(-1, 0, 1f))
            addView(p.linha().apply {
                background = p.fundo(CAIXA, 24); setPadding(p.dp(3), p.dp(3), p.dp(3), p.dp(3))
                for (v in Vao.entries) addView(p.botao(v.rotulo, marcado = v == vao) { agora?.let { acoes.mudarGrade(bloco, it, v) } }.apply {
                    textSize = 14f; minHeight = 0; minWidth = p.dp(82); setPadding(p.dp(16), 0, p.dp(16), 0)
                    background = p.fundo(if (v == vao) 0xFF343434.toInt() else 0, 21); contentDescription = "Espaço ${v.rotulo}"
                }, LayoutParams(-2, p.dp(42)))
            }, LayoutParams(-2, p.dp(48)).apply { topMargin = p.dp(2) })
        }
    }


    /** Quantos espaços do modelo faltam e o que fazer com eles. [escolhido] diz se um deles está escolhido na mesa. */
    private fun espacos(projeto: Projeto, escolhido: Boolean, naGrade: Boolean): View {
        val n = projeto.vagos().size
        fun varios(nome: String) = p.botao(nome) { acoes.preencherVarios() }.apply { background = p.fundo(CAIXA, 24); contentDescription = "Escolher várias" }
        if (escolhido) return centro(
            p.azulejo(R.drawable.ic_foto, "Escolher") { acoes.preencher() },
            *(if (n > 1) arrayOf(p.azulejo(R.drawable.ic_slides, "Várias") { acoes.preencherVarios() }.apply { contentDescription = "Escolher várias" }) else emptyArray()),
            // tirar uma parte deixaria um buraco: na grade, quem muda a quantidade é a divisão
            *(if (naGrade) emptyArray() else arrayOf(p.azulejo(R.drawable.ic_lixo, "Apagar") { acoes.tirarEspaco() }.apply { contentDescription = "Apagar espaço" })),
        )
        return p.coluna().apply {
            gravity = Gravity.CENTER
            addView(p.texto(if (n == 1) "Falta 1 espaço. Toque nele para escolher." else "Faltam $n espaços. Toque em cada um para escolher.", 14f, Pecas.BRANCO).apply { gravity = Gravity.CENTER; setPadding(p.dp(20), 0, p.dp(20), p.dp(10)) })
            addView(varios(if (n == 1) "Escolher" else "Escolher várias de uma vez"), LayoutParams(-2, p.dp(48)))
        }
    }

    private fun fotoSolta(projeto: Projeto, s: Solta) = centro(
        p.azulejo(R.drawable.ic_trocar, "Trocar") { acoes.trocarFoto() }.apply { contentDescription = if (s.video != null) "Trocar vídeo" else "Trocar foto" },
        *(if (s.fixa) arrayOf(p.azulejo(R.drawable.ic_lixo, "Tirar") { acoes.tirarEspaco() }.apply { contentDescription = "Tirar foto" })
        else arrayOf(p.azulejo(R.drawable.ic_enquadrar, "Enquadrar", marcado = enquadrando) { enquadrando = !enquadrando; acoes.enquadrar(enquadrando); ultimo?.let { mostrar(it.first, it.second, it.third) } }, *camadas(projeto, s))),
    )

    private fun camadas(projeto: Projeto, s: Solta): Array<View> = if (projeto.soltas.size < 2) emptyArray() else arrayOf(
        p.azulejo(R.drawable.ic_frente, "Para frente", ativo = projeto.mudarCamada(s.id, true) != null) { acoes.mudarCamada(true) },
        p.azulejo(R.drawable.ic_tras, "Para trás", ativo = projeto.mudarCamada(s.id, false) != null) { acoes.mudarCamada(false) },
    )

    private fun textoSolto(projeto: Projeto, s: Solta, t: Texto) = centro(
        p.azulejo(R.drawable.ic_lapis, "Escrever") { acoes.escreverTexto() },
        p.azulejo(R.drawable.ic_etiqueta, "Etiqueta", marcado = t.etiqueta) { acoes.mudarTexto { it.copy(etiqueta = !it.etiqueta) } },
        *camadas(projeto, s),
    )

    private val tipos by lazy { Fonte.entries.associateWith { Typeface.createFromAsset(context.assets, "fontes/${it.arquivo}") } }

    /** Cada letra aparece nela mesma. */
    private fun letras(t: Texto) = centro(*listOf(Fonte.FORTE to "Forte", Fonte.MEDIA to "Leve", Fonte.MAO to "À mão", Fonte.VISOR to "Visor").map { (f, nome) ->
        val m = f == t.fonte; val cor = if (m) COR_FILME else Pecas.BRANCO
        p.coluna().apply {
            gravity = Gravity.CENTER; contentDescription = "Letra $nome"; isSelected = m
            addView(p.texto("Aa", if (f == Fonte.MAO) 34f else 25f, cor).apply { typeface = tipos[f]; gravity = Gravity.CENTER; includeFontPadding = false; background = p.fundo(CAIXA, 18); isClickable = false }, LayoutParams(p.dp(64), p.dp(56)))
            addView(p.texto(nome, 12f, if (m) COR_FILME else 0xFFC4C4C4.toInt()).apply { gravity = Gravity.CENTER; setPadding(0, p.dp(6), 0, 0) })
            setOnClickListener { acoes.mudarTexto { it.copy(fonte = f) } }
            layoutParams = LayoutParams(p.dp(80), -2)
        }
    }.toTypedArray())

    /** Botão de tocar e texto do tempo, atualizados enquanto o vídeo anda sem refazer a aba. */
    private var controles: (() -> Unit)? = null
    fun andouOVideo() { controles?.invoke() }

    /** Faixa de corte em cima; tocar, duração, som e troca embaixo. */
    private fun video(id: Long, uri: String, v: Video): View = p.coluna().apply {
        gravity = Gravity.CENTER_VERTICAL
        val tempo = p.texto("", 15f, Pecas.BRANCO).apply { gravity = Gravity.CENTER; fontFeatureSettings = "tnum" }
        fun escrever(t: Video) { tempo.text = "${Filme.tempo(t.inicio, true)} a ${Filme.tempo(t.fim, true)}"; tempo.contentDescription = "Trecho de ${Filme.tempo(t.trecho, true)}" }
        escrever(v)
        val faixa = FaixaDeCorte(context, v, { fotos.tira(uri, v.duracao, it) }) { novo, instante, soltou ->
            escrever(novo)
            if (soltou) acoes.mudarVideo { it.copy(inicio = novo.inicio, fim = novo.fim) } else acoes.verInstante(instante)
        }
        addView(faixa, LayoutParams(-1, p.dp(60)))
        val tocar = p.icone(R.drawable.ic_tocar, "Tocar") { acoes.tocar() }.apply { background = p.fundo(CAIXA, 24) }
        addView(p.linha().apply {
            setPadding(p.dp(20), 0, p.dp(20), 0)
            addView(tocar, LayoutParams(p.dp(56), p.dp(48)))
            addView(tempo, LayoutParams(0, -2, 1f))
            addView(p.icone(if (v.comSom) R.drawable.ic_som else R.drawable.ic_mudo, if (!v.temSom) "Vídeo sem som" else if (v.som) "Som ligado" else "Som desligado", ativo = v.temSom) { acoes.mudarVideo { it.copy(som = !it.som) } }.apply { background = p.fundo(CAIXA, 24) }, LayoutParams(p.dp(56), p.dp(48)).apply { marginEnd = p.dp(8) })
            addView(p.icone(R.drawable.ic_trocar, "Trocar vídeo") { acoes.trocarFoto() }.apply { background = p.fundo(CAIXA, 24) }, LayoutParams(p.dp(56), p.dp(48)))
        }, LayoutParams(-1, -2).apply { topMargin = p.dp(8) })
        var tocava: Boolean? = null
        controles = {
            faixa.agulha = if (tocador.tocando) tocador.posicaoDe(id) else -1
            if (tocava != tocador.tocando) { tocava = tocador.tocando; tocar.setImageResource(if (tocador.tocando) R.drawable.ic_pausa else R.drawable.ic_tocar); tocar.contentDescription = if (tocador.tocando) "Pausar" else "Tocar" }
        }
        andouOVideo()
    }

    private fun formas(s: Solta): View {
        val l = p.linha()
        for ((nome, r) in listOf<Pair<String, Double?>>("Inteira" to null).filter { !s.vaga } + listOf<Pair<String, Double?>>("1:1" to 1.0, "4:5" to 0.8, "3:4" to 0.75, "3:2" to 1.5, "16:9" to 16 / 9.0)) {
            val m = if (r == null) s.proporcao == null else s.proporcao != null && kotlin.math.abs(s.proporcao!! - r) < 0.02
            l.addView(p.forma(r ?: (s.fotoW.toFloat() / s.fotoH).toDouble(), nome, m) {
                // a área do quadro fica parecida, para a foto não crescer de repente
                acoes.mudarSolta { val nova = r ?: (it.fotoW.toDouble() / it.fotoH); it.copy(proporcao = r, zoom = if (r == null) 1.0 else it.zoom, largura = (it.largura * kotlin.math.sqrt(nova / it.formaDoQuadro)).coerceIn(Layout.SOLTA_MIN, Layout.SOLTA_MAX)) }
            }, LayoutParams(p.dp(68), -2))
        }
        return faixa(l.apply { gravity = Gravity.CENTER_VERTICAL }, "formas")
    }

    /** Régua de -15° a 15°, de meio em meio grau. Perto do meio ela prende em 0°, para a foto não ficar torta sem querer. */
    private fun giro(s: Solta): View = p.coluna().apply {
        gravity = Gravity.CENTER
        fun nome(g: Double) = if (g == 0.0) "Reta" else "${"${abs(g)}".removeSuffix(".0").replace('.', ',')}° para a ${if (g > 0) "direita" else "esquerda"}"
        val quanto = p.texto(nome(s.giro), 15f, Pecas.BRANCO).apply { fontFeatureSettings = "tnum" }
        addView(p.linha().apply {
            setPadding(p.dp(24), 0, p.dp(20), 0)
            addView(quanto, LayoutParams(0, -2, 1f))
            addView(p.botao("Endireitar", ativo = s.giro != 0.0) { acoes.girar(s.id, 0.0, true) }.apply { background = p.fundo(CAIXA, 24) }, LayoutParams(-2, p.dp(48)))
        }, LayoutParams(-1, -2))
        val lado = (Layout.GIRO_MAX * 2).toInt()
        val regua = SeekBar(context).apply {
            max = lado * 2; progress = lado + (s.giro * 2).roundToInt()
            progressTintList = ColorStateList.valueOf(0xFF5A5A5A.toInt()); progressBackgroundTintList = progressTintList; thumbTintList = ColorStateList.valueOf(COR_FILME)
            contentDescription = "Giro da foto: ${nome(s.giro)}"
            setPadding(p.dp(24), 0, p.dp(24), 0)
        }
        regua.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            private var agora = s.giro
            private var arrastando = false
            override fun onProgressChanged(b: SeekBar, n: Int, daPessoa: Boolean) {
                if (!daPessoa) return
                val g = ((n - lado) / 2.0).let { if (abs(it) <= 1.0) 0.0 else it }
                if (g == agora) return
                if (g == 0.0) b.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                agora = g; quanto.text = nome(g)
                if (arrastando) acoes.girar(s.id, g, false) else soltar()
            }
            override fun onStartTrackingTouch(b: SeekBar) { arrastando = true }
            override fun onStopTrackingTouch(b: SeekBar) { arrastando = false; soltar() }
            // depois do toque: a aba é refeita, e a régua não pode sair da tela no meio do próprio gesto
            private fun soltar() { val g = agora; this@Painel.post { acoes.girar(s.id, g, true) } }
        })
        addView(FrameLayout(context).apply {
            addView(View(context).apply { background = p.fundo(0xFF8A8A8A.toInt(), 1) }, FrameLayout.LayoutParams(p.dp(2), p.dp(18), Gravity.CENTER))
            addView(regua, FrameLayout.LayoutParams(-1, -1))
        }, LayoutParams(-1, p.dp(52)).apply { topMargin = p.dp(4) })
    }

    /** As duas linhas da Polaroid. Tocar em uma abre a escrita, com textos prontos. */
    private fun textos(b: Bloco): View = p.coluna().apply {
        gravity = Gravity.CENTER; setPadding(p.dp(14), 0, p.dp(14), 0)
        val l = b.linhas()
        for ((emCima, s) in listOf(true to l.cima, false to l.baixo)) addView(p.linha().apply {
            background = p.fundo(CAIXA, 18); setPadding(p.dp(18), 0, p.dp(14), 0)
            contentDescription = "Editar linha de ${if (emCima) "cima" else "baixo"}: ${s.ifBlank { "vazia" }}"
            addView(p.texto(s.ifBlank { if (emCima) "Escreva algo" else "Segunda linha" }, 15f, if (s.isBlank()) 0xFF8A8A8A.toInt() else Pecas.BRANCO).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LayoutParams(0, -2, 1f))
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_lapis); imageAlpha = 170 }, LayoutParams(p.dp(20), p.dp(20)))
            setOnClickListener { acoes.editarLegenda(emCima) }
        }, LayoutParams(-1, p.dp(50)).apply { topMargin = p.dp(4); bottomMargin = p.dp(4) })
    }

    private fun ladoDasInformacoes(b: Bloco): View = centro(*(Lado.entries.map { l ->
        val desenho = when (l) { Lado.TOPO -> R.drawable.ic_topo; Lado.BAIXO -> R.drawable.ic_baixo; Lado.ESQUERDA -> R.drawable.ic_esquerda; Lado.DIREITA -> R.drawable.ic_direita }
        p.azulejo(desenho, l.rotulo, marcado = l == b.lado) { acoes.mudarBloco { it.copy(lado = l) } }
    } + p.azulejo(R.drawable.ic_lapis, "Editar") { acoes.editarFicha() }.apply { contentDescription = "Editar dados da câmera" }).toTypedArray())

    private fun dados(b: Bloco): View = if (b.estilo == Estilo.MINIMA) ladoDasInformacoes(b) else p.coluna().apply {
        gravity = Gravity.CENTER
        val f = b.ficha
        val linhas = listOf(listOfNotNull(f.camera, f.lente).joinToString(" + "), f.ajustes().joinToString("   ")).filter { it.isNotBlank() }
        val s = if (linhas.isEmpty()) if (b.video != null) "Vídeos não guardam os dados da câmera." else "Esta foto veio sem os dados da câmera." else linhas.joinToString("\n")
        addView(p.texto(s, 14f, if (linhas.isEmpty()) Pecas.FRACO else Pecas.BRANCO).apply { gravity = Gravity.CENTER; maxLines = 3; setPadding(p.dp(20), 0, p.dp(20), p.dp(2)) })
        if (!b.estilo.temFicha) addView(p.texto("Aparecem em Visor, Polaroid e Mínima.", 12.5f, Pecas.FRACO).apply { gravity = Gravity.CENTER })
        addView(p.botao(if (linhas.isEmpty()) "Preencher" else "Editar") { acoes.editarFicha() }.apply { background = p.fundo(CAIXA, 24); contentDescription = "Editar dados da câmera" }, LayoutParams(-2, p.dp(44)).apply { topMargin = p.dp(8) })
    }

    private fun slides(projeto: Projeto, b: Bloco): View = p.coluna().apply {
        gravity = Gravity.CENTER
        val linha = p.linha()
        addView(linha, LayoutParams(-2, -2))
        linha.addView(p.linha().apply {
            background = p.fundo(CAIXA, 26)
            addView(p.icone(R.drawable.ic_menos, "Ocupar um slide a menos", ativo = b.slides > 1) { acoes.mudarBloco { it.copy(slides = it.slides - 1) } })
            addView(p.texto(contar(b.slides), 16f, Pecas.BRANCO).apply { gravity = Gravity.CENTER; minWidth = p.dp(84) })
            addView(p.icone(R.drawable.ic_mais_um, "Ocupar um slide a mais", ativo = projeto.slides < MAX_SLIDES) { acoes.mudarBloco { it.copy(slides = it.slides + 1) } })
        }, LayoutParams(-2, p.dp(52)))
        if (!b.liso) linha.addView(p.botao("Trocar foto") { acoes.trocarFoto() }.apply { background = p.fundo(CAIXA, 26) }, LayoutParams(-2, p.dp(52)).apply { marginStart = p.dp(10) })
        val n = if (b.liso) 0 else Layout.slidesSemAmpliar(b, projeto.formato.altura)
        val s = when {
            b.liso -> "Um fundo só, contínuo"
            n == 0 -> "${b.fotoW} × ${b.fotoH}, menor que um slide neste estilo"
            else -> "${b.fotoW} × ${b.fotoH}, enche até ${contar(n)} sem ampliar"
        }
        addView(p.texto(s, 13f, Pecas.FRACO).apply { gravity = Gravity.CENTER; setPadding(0, p.dp(10), 0, 0) })
    }

    private fun desenho(b: Bloco): View {
        val l = p.linha().apply { gravity = Gravity.CENTER_VERTICAL }
        fun icone(d: Desenho) = when (d) {
            Desenho.PASSEIO -> R.drawable.ic_passeio
            Desenho.MAPA -> R.drawable.ic_mapa
            Desenho.FOTOGRAFIA -> R.drawable.ic_camera
            Desenho.CINEMA -> R.drawable.ic_video
            Desenho.CADERNO -> R.drawable.ic_caderno
            Desenho.SIMPLES -> R.drawable.ic_lapis
            Desenho.FILME -> R.drawable.ic_camera
        }
        // ícones de 44 dp (como na aba Fundo) deixam folga para nomes com fonte aumentada e botões de 42 dp embaixo
        fun item(res: Int, nome: String, marcado: Boolean, acao: () -> Unit) = p.coluna().apply {
            val cor = if (marcado) COR_FILME else Pecas.BRANCO
            gravity = Gravity.CENTER; contentDescription = nome; isSelected = marcado; minimumWidth = p.dp(64); setPadding(p.dp(6), 0, p.dp(6), 0)
            addView(ImageView(context).apply {
                setImageResource(res); setColorFilter(cor); background = p.fundo(CAIXA, 14); scaleType = ImageView.ScaleType.CENTER; isClickable = false
            }, LayoutParams(p.dp(44), p.dp(44)))
            addView(p.texto(nome, 11.5f, if (marcado) COR_FILME else 0xFFC4C4C4.toInt()).apply {
                gravity = Gravity.CENTER; maxLines = 1; includeFontPadding = false; setPadding(0, p.dp(3), 0, 0)
            })
            setOnClickListener { acao() }
            layoutParams = LayoutParams(-2, -2)
        }
        l.addView(item(R.drawable.ic_sem, "Sem", b.desenho == null) { acoes.mudarBloco { it.copy(desenho = null) } })
        for (d in Desenho.entries) l.addView(item(icone(d), d.rotulo, b.desenho == d) { acoes.mudarBloco { it.copy(desenho = d) } })
        val ativo = b.desenho != null
        val forca = p.linha().apply {
            background = p.fundo(CAIXA, 24)
            setPadding(p.dp(3), p.dp(3), p.dp(3), p.dp(3))
            for (i in Intensidade.entries) {
                val m = ativo && i == b.intensidade
                addView(p.botao(i.rotulo, marcado = m, ativo = ativo) { acoes.mudarBloco { it.copy(intensidade = i) } }.apply {
                    textSize = 14f; minHeight = 0; minWidth = p.dp(82); setPadding(p.dp(16), 0, p.dp(16), 0)
                    background = p.fundo(if (m) 0xFF343434.toInt() else 0, 21)
                    contentDescription = "Intensidade ${i.rotulo}"
                }, LayoutParams(-2, p.dp(42)))
            }
        }
        return p.coluna().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(faixa(l, "desenhos"), LayoutParams(-1, 0, 1f))
            addView(forca, LayoutParams(-2, p.dp(48)).apply { topMargin = p.dp(2) })
        }
    }

    /** Em volta da foto, uma borda ou o papel rasgado; depois, sombra e fita, que ligam e desligam em separado. */
    private fun acabamento(s: Solta): View {
        val l = p.linha().apply { gravity = Gravity.CENTER }
        for (b in Borda.entries) l.addView(p.cor(if (b == Borda.SEM) null else b.cor, b.rotulo, b == s.borda && !s.comRasgo) { acoes.mudarSolta { it.copy(borda = b, rasgado = false) } }, LayoutParams(p.dp(60), -2))
        if (s.soFoto) l.addView(p.azulejo(R.drawable.ic_rasgado, "Rasgado", marcado = s.rasgado) { acoes.mudarSolta { it.copy(rasgado = !it.rasgado) } }, LayoutParams(p.dp(62), -2))
        l.addView(View(context).apply { setBackgroundColor(0xFF3A3A3A.toInt()) }, LayoutParams(p.dp(1), p.dp(44)).apply { setMargins(p.dp(4), 0, p.dp(4), p.dp(18)) })
        l.addView(p.azulejo(R.drawable.ic_sombra, "Sombra", marcado = s.sombra) { acoes.mudarSolta { it.copy(sombra = !it.sombra) } }, LayoutParams(p.dp(62), -2))
        l.addView(p.azulejo(R.drawable.ic_fita, "Fita", marcado = s.fita) { acoes.mudarSolta { it.copy(fita = !it.fita) } }, LayoutParams(p.dp(62), -2))
        return faixa(l, "acabamentos").apply { isFillViewport = true }
    }

    private fun recado(s: String) = p.texto(s, 14f, Pecas.FRACO).apply { gravity = Gravity.CENTER; setPadding(p.dp(28), 0, p.dp(28), 0) }

    /** Uma divisão em miniatura. */
    private class MiniGrade(ctx: Context, private val g: Divisao, private val altura: Int, cor: Int) : View(ctx) {
        private val tinta = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = cor }
        override fun onDraw(c: android.graphics.Canvas) {
            val e = height / altura.toFloat(); val v = resources.displayMetrics.density; val r = 2 * v
            for (q in g.celulas(Vao.JUNTAS).map { it.quadro(altura) }) c.drawRoundRect(q.x * e + v, q.y * e + v, (q.x + q.w) * e - v, (q.y + q.h) * e - v, r, r, tinta)
        }
    }

    companion object { const val CAIXA = 0xFF232323.toInt() }
}
