package com.russo.tripti

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Layout
import com.russo.tripti.core.Projeto
import com.russo.tripti.core.Ret
import com.russo.tripti.core.Solta
import com.russo.tripti.core.Video
import com.russo.tripti.core.slidesDoPost
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Cinza neutro médio: não puxa a percepção de cor da foto e deixa ver tanto papel branco quanto preto. */
const val COR_MESA = 0xFF707070.toInt()
const val COR_FILME = 0xFFFFC533.toInt()

/**
 * O carrossel aberto sobre a mesa. Arrastar o fundo passa pelas fotos, e a que ficar no meio vira a escolhida,
 * sem puxar a tela de volta. Na escolhida, arrastar e pinçar enquadram. Toque centraliza.
 * Com uma foto solta escolhida, arrastar move, pinçar muda o tamanho e a lixeira no canto apaga.
 * Perto da borda da tela o carrossel rola sozinho, para levar a foto a outro slide.
 */
@SuppressLint("ViewConstructor")
class Mesa(ctx: Context, private val pintor: PintorDePrevia) : View(ctx) {
    var projeto = Projeto(); private set
    var escolhido = -1; private set
    /** Foto solta escolhida, ou nulo quando a escolhida é um bloco. */
    var solta: Long? = null; private set
    var aoEscolher: (Int) -> Unit = {}
    var aoEscolherSolta: (Long) -> Unit = {}
    var aoApagarSolta: (Long) -> Unit = {}
    /** Tocaram em um espaço vazio de um modelo, já escolhido. */
    var aoPreencher: (Long) -> Unit = {}
    /** Tocaram de novo em um texto já escolhido. */
    var aoEscrever: (Long) -> Unit = {}
    /** Toca ou pausa o vídeo escolhido. */
    var aoTocar: () -> Unit = {}
    /** Ligado, os gestos na foto solta mexem na foto dentro do quadro, e não no quadro. */
    var dentroDoQuadro = false
        set(v) { field = v; invalidate() }
    /** Chamado a cada movimento; o segundo valor avisa quando o dedo soltou. */
    var aoMudar: (Projeto, Boolean) -> Unit = { _, _ -> }

    private val dp = resources.displayMetrics.density
    private var escala = 0.1f
    private var rolagem = 0f
    private var animacao: ValueAnimator? = null
    private val inercia = OverScroller(ctx)
    private val borda = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * dp; color = COR_FILME }
    private val corte = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * dp; color = 0xFFFFFFFF.toInt(); pathEffect = DashPathEffect(floatArrayOf(6 * dp, 6 * dp), 0f) }
    private val corteSombra = Paint(corte).apply { color = 0xFF000000.toInt(); pathEffect = DashPathEffect(floatArrayOf(6 * dp, 6 * dp), 6 * dp) }
    // amarelo com contorno escuro: aparece sobre qualquer foto ou papel
    private val guia = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * dp; color = COR_FILME }
    private val guiaSombra = Paint(guia).apply { strokeWidth = 4 * dp; color = 0xB3000000.toInt() }
    private val etiqueta = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = COR_FILME }
    private val letra = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt(); textSize = 12 * dp; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private var enquadrando = false
    private var mexeu = false
    private var rolou = false
    private var voando = false
    private var tocouFoto = false
    private var livreX = 0.0
    private var livreY = 0.0
    private var ima = false to false
    private var dedoX = 0f
    private val lixo = ctx.getDrawable(R.drawable.ic_lixo)!!.mutate().apply { setTint(0xFFFFFFFF.toInt()) }
    private val fundoDoLixo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD23B2E.toInt() }

    fun mostrar(p: Projeto, i: Int, s: Long? = null) {
        val mudouLugar = i != escolhido || p.formato != projeto.formato || p.blocos.map { it.id to it.slides } != projeto.blocos.map { it.id to it.slides }
        projeto = p; escolhido = i; solta = s
        if (mudouLugar) centralizar(animar = isLaidOut)
        invalidate()
    }

    private fun largura(b: Bloco, e: Float = escala) = b.slides * LARGURA * e
    private fun inicio(i: Int, e: Float = escala): Float { var x = 0f; for (k in 0 until i) x += largura(projeto.blocos[k], e); return x }
    private fun total(e: Float = escala) = inicio(projeto.blocos.size, e)
    private fun topo() = (height - projeto.formato.altura * escala) / 2

    /** Escala em que a foto escolhida cabe inteira, por mais slides que ela ocupe. */
    private fun escalaIdeal(): Float {
        val h = (height - 32 * dp) / projeto.formato.altura
        val n = projeto.blocos.getOrNull(escolhido)?.slides ?: 1
        return max(0.01f, min(h, min(width * 0.72f / LARGURA, (width - 40 * dp) / (n * LARGURA))))
    }

    private fun meio(i: Int, e: Float) = inicio(i, e) + largura(projeto.blocos[i], e) / 2 - width / 2f

    /** De onde até onde dá para rolar: a primeira e a última foto sempre conseguem chegar ao meio da tela. */
    private fun limites(e: Float): Pair<Float, Float> {
        val m = 20 * dp
        return min(meio(0, e), -m) to max(meio(projeto.blocos.lastIndex, e), total(e) + m - width)
    }

    private fun limitar(x: Float, e: Float): Float { val (a, b) = limites(e); return x.coerceIn(a, max(a, b)) }

    /** Centro do que está à vista, em pixels finais contados do começo do carrossel. */
    fun centroVisivel(): Double = if (escala <= 0) 0.0 else ((rolagem + width / 2f) / escala).toDouble()

    /** Chega perto da posição pedida, em pixels finais, mostrando um slide e meio: bom tamanho para mexer com o dedo. */
    fun irPara(x: Double) {
        if (width == 0 || projeto.blocos.isEmpty()) return
        val e = min((height - 32 * dp) / projeto.formato.altura, width * 0.66f / LARGURA)
        animarPara(e, limitar((x * e).toFloat() - width / 2f, e), true)
    }

    private fun animarPara(e1: Float, r1: Float, animar: Boolean) {
        inercia.forceFinished(true); animacao?.cancel(); voando = false
        if (!animar || !ValueAnimator.areAnimatorsEnabled()) { escala = e1; rolagem = r1; invalidate(); return }
        val e0 = escala; val r0 = rolagem
        animacao = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220; interpolator = DecelerateInterpolator()
            addUpdateListener { val t = it.animatedValue as Float; escala = e0 + (e1 - e0) * t; rolagem = r0 + (r1 - r0) * t; invalidate() }
            start()
        }
    }

    /** A rolagem parou: a foto no meio da tela vira a escolhida e nada se move. */
    private fun parou() {
        voando = false
        val c = rolagem + width / 2f
        val i = projeto.blocos.indices.minByOrNull { val a = inicio(it); max(0f, max(a - c, c - a - largura(projeto.blocos[it]))) } ?: return
        if (i != escolhido) { escolhido = i; solta = null; invalidate(); aoEscolher(i) }
    }

    /** Volta a mostrar o bloco escolhido inteiro. */
    fun verInteiro() = centralizar(animar = isLaidOut)

    private fun centralizar(animar: Boolean) {
        if (width == 0 || projeto.blocos.isEmpty()) return
        val e = escalaIdeal()
        animarPara(e, meio(escolhido.coerceIn(0, projeto.blocos.lastIndex), e), animar)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = centralizar(animar = false)

    override fun computeScroll() {
        if (projeto.blocos.isEmpty()) return
        if (inercia.computeScrollOffset()) { rolagem = limitar(inercia.currX.toFloat(), escala); postInvalidateOnAnimation() }
        else if (voando) parou()
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(COR_MESA)
        val h = projeto.formato.altura * escala; val y = topo()
        pintor.carrossel(c, projeto, -rolagem, y, escala, width.toFloat(), pausa = true)
        for (k in 1 until projeto.slides) {
            val cx = k * LARGURA * escala - rolagem
            if (cx < 0 || cx > width) continue
            c.drawLine(cx, y, cx, y + h, corteSombra); c.drawLine(cx, y, cx, y + h, corte)
        }
        if (projeto.formato.story) for (k in 0 until projeto.slides) {
            val x = k * LARGURA * escala - rolagem
            if (x < width && x + LARGURA * escala > 0) pintor.telaDoInstagram(c, x, y, escala, k, projeto.slides)
        }
        val m = borda.strokeWidth / 2
        val s = projeto.soltas.firstOrNull { it.id == solta }
        if (s != null) {
            val r = naTela(s)
            c.save(); c.rotate(s.inclinacao.toFloat(), r.centerX(), r.centerY())
            c.drawRoundRect(r.left - m, r.top - m, r.right + m, r.bottom + m, 5 * dp, 5 * dp, borda)
            c.restore()
            if (!mexeu && !dentroDoQuadro && !(s.fixa && s.vaga)) desenharLixo(c, s)
            if (mexeu) desenharGuias(c, r, y, h)
        } else projeto.blocos.getOrNull(escolhido)?.let { b ->
            val x = inicio(escolhido) - rolagem
            c.drawRoundRect(x - m, y - m, x + largura(b) + m, y + h + m, 5 * dp, 5 * dp, borda)
        }
    }

    /** Enquanto o dedo arrasta, mostra onde o ímã prendeu a foto. O nome fica na ponta da linha, longe do dedo. */
    private fun desenharGuias(c: Canvas, r: RectF, y: Float, h: Float) {
        val x = r.centerX(); val m = r.centerY()
        val a = max(0f, -rolagem); val b = min(width.toFloat(), total() - rolagem)
        for (p in arrayOf(guiaSombra, guia)) {
            if (ima.first) c.drawLine(x, y, x, y + h, p)
            if (ima.second) c.drawLine(a, m, b, m, p)
        }
        fun nome(s: String, cx: Float, cy: Float) {
            val l = letra.measureText(s) / 2 + 8 * dp; val px = cx.coerceIn(l + 4 * dp, max(l + 4 * dp, width - l - 4 * dp))
            c.drawRoundRect(px - l, cy - 11 * dp, px + l, cy + 11 * dp, 11 * dp, 11 * dp, etiqueta)
            c.drawText(s, px, cy - (letra.ascent() + letra.descent()) / 2, letra)
        }
        if (ima.first) nome(Layout.guia(projeto, ((x + rolagem) / escala).toDouble()), x, y + 16 * dp)
        if (ima.second) nome("Meio da altura", a, m)
    }

    /** Lugar da foto na tela com a borda, antes de girar. */
    private fun naTela(s: Solta): RectF {
        val q = Layout.quadro(projeto, s); val m = Layout.borda(s); val y = topo()
        return RectF((q.x - m) * escala - rolagem, (q.y - m) * escala + y, (q.x + q.w + m) * escala - rolagem, (q.y + q.h + m) * escala + y)
    }

    private fun contem(s: Solta, x: Float, y: Float): Boolean {
        val r = naTela(s); val (dx, dy) = Layout.naFoto(s, (x - r.centerX()).toDouble(), (y - r.centerY()).toDouble())
        return abs(dx) <= r.width() / 2 && abs(dy) <= r.height() / 2
    }

    /** Canto de cima, à direita, da foto solta, sempre dentro da tela. Nulo quando ela está fora de vista. */
    private fun lugarDoLixo(s: Solta): Pair<Float, Float>? {
        val r = naTela(s); if (r.right < 0 || r.left > width) return null
        val a = Math.toRadians(s.inclinacao); val w = r.width() / 2; val h = r.height() / 2
        val x = r.centerX() + (w * cos(a) + h * sin(a)).toFloat(); val y = r.centerY() + (w * sin(a) - h * cos(a)).toFloat()
        return min(max(x, 24 * dp), width - 24 * dp) to min(max(y, 24 * dp), height - 24 * dp)
    }

    private fun desenharLixo(c: Canvas, s: Solta) {
        val (x, y) = lugarDoLixo(s) ?: return; val m = (10 * dp).toInt()
        c.drawCircle(x, y, 17 * dp, fundoDoLixo)
        lixo.setBounds(x.toInt() - m, y.toInt() - m, x.toInt() + m, y.toInt() + m); lixo.draw(c)
    }

    private fun noLixo(x: Float, y: Float): Boolean {
        if (dentroDoQuadro) return false
        val s = projeto.soltas.firstOrNull { it.id == solta }?.takeIf { !(it.fixa && it.vaga) } ?: return false
        val (lx, ly) = lugarDoLixo(s) ?: return false
        return hypot(x - lx, y - ly) <= 26 * dp
    }

    /** Foto solta sob o dedo, da mais da frente para a mais de trás. */
    private fun soltaEm(x: Float, y: Float): Solta? = projeto.soltas.lastOrNull { contem(it, x, y) }

    /** A que um toque escolhe. Tocar de novo no mesmo lugar passa para a de trás, senão uma foto coberta nunca mais seria alcançada. */
    private fun soltaDoToque(x: Float, y: Float): Solta? {
        val l = projeto.soltas.filter { contem(it, x, y) }.asReversed()
        val i = l.indexOfFirst { it.id == solta }
        // na da frente, um segundo toque já serve para tocar o vídeo, preencher o espaço ou escrever o texto
        return if (i < 0 || i == 0 && (l[0].video != null || l[0].vaga || l[0].texto != null)) l.firstOrNull() else l[(i + 1) % l.size]
    }

    private fun em(x: Float, y: Float): Int {
        if (y < topo() || y > topo() + projeto.formato.altura * escala) return -1
        return projeto.blocos.indices.firstOrNull { val a = inicio(it) - rolagem; x >= a && x <= a + largura(projeto.blocos[it]) } ?: -1
    }

    /** O botão no canto toca e pausa. Com o vídeo passando, tocar em qualquer parte dele também pausa. [ini] é o começo do bloco, em pixels da tela. */
    private fun pedeVideo(id: Long, uri: String, v: Video?, q: Ret, ini: Float, e: MotionEvent) =
        v != null && (pintor.tocando(id, uri) || pintor.noSelo(q, (e.x + rolagem - ini) / escala, (e.y - topo()) / escala, escala))

    private val rolarNaBorda = object : Runnable {
        override fun run() {
            val s = projeto.soltas.firstOrNull { it.id == solta }
            if (!mexeu || !enquadrando || s == null) return
            val m = 44 * dp
            val v = when { dedoX < m -> -(m - dedoX) / m; dedoX > width - m -> (dedoX - width + m) / m; else -> 0f } * 9 * dp
            val antes = rolagem
            if (v != 0f) rolagem = limitar(rolagem + v, escala)
            if (rolagem != antes) moverSolta(s, rolagem - antes, 0f, 1f)
            postOnAnimation(this)
        }
    }

    private fun moverSolta(s: Solta, dx: Float, dy: Float, fator: Float) {
        if (s.fixa && s.vaga) return
        if (dentroDoQuadro || s.fixa) {
            mexeu = true
            projeto = projeto.trocar(Layout.enquadrar(s, Layout.quadro(projeto, s), (dx / escala).toDouble(), (dy / escala).toDouble(), fator.toDouble()))
            aoMudar(projeto, false); invalidate()
            return
        }
        if (!mexeu) {
            livreX = projeto.centro(s); livreY = s.y
            postOnAnimation(rolarNaBorda)
        }
        // a posição livre do dedo é guardada à parte: sem isso o ímã nunca mais soltaria a foto
        livreX = (livreX + dx / escala).coerceIn(0.0, projeto.larguraTotal.toDouble())
        livreY = (livreY + dy / escala).coerceIn(0.0, projeto.formato.altura.toDouble())
        val (x, y) = Layout.ima(projeto, livreX, livreY, (9 * dp / escala).toDouble())
        val agora = (x != livreX) to (y != livreY)
        if ((agora.first && !ima.first) || (agora.second && !ima.second)) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        ima = agora; mexeu = true
        projeto = projeto.trocar(projeto.posicionar(Layout.redimensionar(s, fator.toDouble()), x, y))
        aoMudar(projeto, false)
        invalidate()
    }

    private fun mover(dx: Float, dy: Float, fator: Float = 1f) {
        projeto.soltas.firstOrNull { it.id == solta }?.let { moverSolta(it, dx, dy, fator); return }
        val b = projeto.blocos.getOrNull(escolhido)?.takeIf { it.temFoto } ?: return
        val n = Layout.mover(b, projeto.formato.altura, (dx / escala).toDouble(), (dy / escala).toDouble(), fator.toDouble())
        mexeu = true
        projeto = projeto.copy(blocos = projeto.blocos.toMutableList().also { it[escolhido] = n })
        aoMudar(projeto, false)
        invalidate()
    }

    private val gestos = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            // end() em uma animação já terminada a executa de novo, e a tela pularia de volta a cada toque
            animacao?.let { if (it.isRunning) it.end() }
            animacao = null
            rolou = voando; voando = false; tocouFoto = false
            inercia.forceFinished(true)
            val s = soltaEm(e.x, e.y)
            // a escolhida obedece ao dedo mesmo quando está atrás de outra
            enquadrando = if (noLixo(e.x, e.y)) false else if (solta != null) projeto.soltas.any { it.id == solta && !(it.fixa && it.vaga) && contem(it, e.x, e.y) } else s == null && escolhido >= 0 && em(e.x, e.y) == escolhido
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (noLixo(e.x, e.y)) { tocouFoto = true; solta?.let(aoApagarSolta); return true }
            soltaDoToque(e.x, e.y)?.let {
                tocouFoto = true
                val video = pedeVideo(it.id, it.uri, it.video, Layout.quadro(projeto, it), 0f, e)
                val ja = it.id == solta
                if (!ja) aoEscolherSolta(it.id)
                if (it.vaga) aoPreencher(it.id) else if (video) aoTocar() else if (ja && it.texto != null) aoEscrever(it.id)
                return true
            }
            val i = em(e.x, e.y)
            if (i < 0) return true
            tocouFoto = true
            val b = projeto.blocos[i]
            val q = Layout.quadro(b, projeto.formato.altura)
            val video = pedeVideo(b.id, b.uri, b.video, q, inicio(i), e)
            val preencher = b.vago && (e.x + rolagem - inicio(i)) / escala in q.x.toFloat()..(q.x + q.w).toFloat() && (e.y - topo()) / escala in q.y.toFloat()..(q.y + q.h).toFloat()
            if (i != escolhido || solta != null) aoEscolher(i) else if (!video && !preencher) centralizar(animar = true)
            if (preencher) aoPreencher(b.id) else if (video) aoTocar()
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (pinca.isInProgress) return true
            val b = projeto.blocos.getOrNull(escolhido)
            if (enquadrando && solta == null && b != null && !mexeu) {
                // sem folga na direção do dedo, o gesto rola o carrossel em vez de não fazer nada
                val r = Layout.recorte(b, projeto.formato.altura)
                val folgaX = b.temFoto && b.fotoW - r.w > 1; val folgaY = b.temFoto && b.fotoH - r.h > 1
                if (if (abs(dx) > abs(dy)) !folgaX else !folgaY) enquadrando = false
            }
            if (enquadrando) mover(-dx, -dy) else { rolou = true; rolagem = limitar(rolagem + dx, escala); invalidate() }
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (enquadrando || mexeu) return true
            val (a, b) = limites(escala)
            voando = true
            inercia.fling(rolagem.roundToInt(), 0, -vx.roundToInt(), 0, a.roundToInt(), max(a, b).roundToInt(), 0, 0)
            postInvalidateOnAnimation()
            return true
        }
    }).apply { setIsLongpressEnabled(false) } // sem isto, quem segura um instante antes de arrastar não move nada

    private val pinca: ScaleGestureDetector = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        private var fx = 0f; private var fy = 0f
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean { fx = d.focusX; fy = d.focusY; return escolhido >= 0 || solta != null }
        override fun onScale(d: ScaleGestureDetector): Boolean { mover(d.focusX - fx, d.focusY - fy, d.scaleFactor); fx = d.focusX; fy = d.focusY; return true }
    }).apply { isQuickScaleEnabled = false }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (projeto.blocos.isEmpty()) return false
        dedoX = e.x
        pinca.onTouchEvent(e)
        gestos.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (mexeu) { mexeu = false; aoMudar(projeto, true); invalidate() }
            else if (rolou && !voando && !tocouFoto) parou()
            mexeu = false; rolou = false; ima = false to false
        }
        return true
    }
}

/** Passa os slides como no feed: um por vez, na largura da tela, sem linha de corte. */
@SuppressLint("ViewConstructor")
class Passador(ctx: Context, private val pintor: PintorDePrevia) : View(ctx) {
    var projeto = Projeto()
        set(v) { field = v; posicao = posicao.coerceIn(0f, max(0, v.slides - 1).toFloat()); invalidate() }
    var posicao = 0f
        set(v) { field = v; descrever(); invalidate() }
    private val dp = resources.displayMetrics.density
    private val rolo = OverScroller(ctx, DecelerateInterpolator(1.6f))
    /** Chamado quando a tela para em um slide. */
    var aoPousar: (Int) -> Unit = {}
    private var indo = false
    private var partida = 0
    private val bola = Paint(Paint.ANTI_ALIAS_FLAG)
    private val conta = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 14 * dp; textAlign = Paint.Align.CENTER }

    private fun descrever() { contentDescription = "Prévia, slide ${posicao.roundToInt() + 1} de ${projeto.slides}" }

    private fun ir(n: Int) {
        val alvo = n.coerceIn(0, max(0, projeto.slides - 1)) * width
        val x = (posicao * width).roundToInt()
        rolo.startScroll(x, 0, alvo - x, 0, 280); indo = true; postInvalidateOnAnimation()
    }

    private val gestos = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { rolo.forceFinished(true); indo = false; partida = posicao.roundToInt(); return true }
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            posicao = (posicao + dx / width).coerceIn(0f, max(0, projeto.slides - 1).toFloat()); return true
        }
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (abs(vx) > 300 * dp) { ir(if (vx < 0) partida + 1 else partida - 1); solto = true }
            return true
        }
    })
    private var solto = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        solto = false
        gestos.onTouchEvent(e)
        if ((e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) && !solto) ir(posicao.roundToInt())
        return true
    }

    override fun computeScroll() {
        if (rolo.computeScrollOffset()) { posicao = rolo.currX / width.toFloat(); postInvalidateOnAnimation() }
        else if (indo) { indo = false; aoPousar(posicao.roundToInt()) }
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF000000.toInt())
        if (projeto.blocos.isEmpty()) return
        val h = projeto.formato.altura
        if (projeto.formato.story) { desenharStory(c); return }
        val e = width / LARGURA.toFloat()
        val y = max(0f, (height - h * e) / 2 - 12 * dp)
        pintor.carrossel(c, projeto, -posicao * width, y, e, width.toFloat())
        val n = projeto.slides; val atual = posicao.roundToInt()
        bola.color = 0xB3000000.toInt()
        c.drawRoundRect(width - 60 * dp, y + 12 * dp, width - 12 * dp, y + 40 * dp, 14 * dp, 14 * dp, bola)
        c.drawText("${atual + 1}/$n", width - 36 * dp, y + 31 * dp, conta)
        if (n > 1) for (i in 0 until n) {
            bola.color = if (i == atual) COR_FILME else 0xFF6A6A6A.toInt()
            c.drawCircle(width / 2f + (i - (n - 1) / 2f) * 12 * dp, y + h * e + 18 * dp, 3 * dp, bola)
        }
    }

    /** Um story por vez, inteiro na tela e com os botões do Instagram por cima. */
    private fun desenharStory(c: Canvas) {
        val h = projeto.formato.altura
        val e = min(width / LARGURA.toFloat(), height / h.toFloat()); val l = LARGURA * e
        val x = (width - l) / 2; val y = (height - h * e) / 2
        c.save(); c.clipRect(x, y, x + l, y + h * e)
        pintor.carrossel(c, projeto, x - posicao * l, y, e, x + l)
        pintor.telaDoInstagram(c, x, y, e, posicao.roundToInt(), projeto.slides)
        c.restore()
    }
}

/**
 * Como a capa aparece na grade do perfil: três por linha, em 3:4. Um post em 4:5 perde um pouco dos lados, como lá.
 * O primeiro é o post aberto, e os outros são os projetos mais recentes, para ver se combinam.
 */
@SuppressLint("ViewConstructor")
class Grade(ctx: Context, private val pintor: PintorDePrevia) : View(ctx) {
    var posts: List<Projeto> = emptyList()
        set(v) { field = v.take(9); invalidate() }
    private val vazio = Paint().apply { color = 0xFF1E1E1E.toInt() }

    override fun onDraw(c: Canvas) {
        val vao = resources.displayMetrics.density
        val w = min((width - 2 * vao) / 3, ((height - 2 * vao) / 3) * 3 / 4); val h = w * 4 / 3
        val x0 = (width - 3 * w - 2 * vao) / 2; val y0 = (height - 3 * h - 2 * vao) / 2
        for (i in 0 until 9) {
            val x = x0 + i % 3 * (w + vao); val y = y0 + i / 3 * (h + vao)
            val p = posts.getOrNull(i)
            if (p == null) { c.drawRect(x, y, x + w, y + h, vazio); continue }
            val e = max(w / LARGURA, h / p.formato.altura)
            c.save(); c.clipRect(x, y, x + w, y + h)
            // cobre a célula pelo meio, e só o primeiro slide que vai para o post aparece
            pintor.carrossel(c, p, x + (w - LARGURA * e) / 2 - (p.slidesDoPost().firstOrNull() ?: 0) * LARGURA * e, y + (h - p.formato.altura * e) / 2, e, x + w, leve = i > 0)
            c.restore()
        }
    }
}

/** Capa de um projeto: o começo do carrossel, slide atrás de slide. */
@SuppressLint("ViewConstructor")
class Capa(ctx: Context, private val pintor: PintorDePrevia, private val projeto: Projeto) : View(ctx) {
    private val corte = Paint().apply { color = 0xFF000000.toInt() }
    override fun onDraw(c: Canvas) {
        c.drawColor(COR_MESA)
        val e = height / projeto.formato.altura.toFloat()
        pintor.carrossel(c, projeto, 0f, 0f, e, width.toFloat(), leve = true)
        val v = resources.displayMetrics.density * 2
        for (k in 1..projeto.slides) { val x = k * LARGURA * e; if (x < width) c.drawRect(x - v / 2, 0f, x + v / 2, height.toFloat(), corte) }
    }
}
