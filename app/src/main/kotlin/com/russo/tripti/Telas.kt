package com.russo.tripti

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.OverScroller
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Layout
import com.russo.tripti.core.Projeto
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Cinza neutro médio: não puxa a percepção de cor da foto e deixa ver tanto papel branco quanto preto. */
const val COR_MESA = 0xFF707070.toInt()
const val COR_FILME = 0xFFFFC533.toInt()

/**
 * O carrossel aberto sobre a mesa. Arrastar o fundo passa pelas fotos, e a que ficar no meio vira a escolhida,
 * sem puxar a tela de volta. Na escolhida, arrastar e pinçar enquadram. Toque centraliza.
 */
@SuppressLint("ViewConstructor")
class Mesa(ctx: Context, private val pintor: PintorDePrevia) : View(ctx) {
    var projeto = Projeto(); private set
    var escolhido = -1; private set
    var aoEscolher: (Int) -> Unit = {}
    /** Chamado a cada movimento; o segundo valor avisa quando o dedo soltou. */
    var aoEnquadrar: (Bloco, Boolean) -> Unit = { _, _ -> }

    private val dp = resources.displayMetrics.density
    private val vao = 8 * dp
    private var escala = 0.1f
    private var rolagem = 0f
    private var animacao: ValueAnimator? = null
    private val inercia = OverScroller(ctx)
    private val borda = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * dp; color = COR_FILME }
    private val corte = Paint().apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * dp; color = 0xFFFFFFFF.toInt(); pathEffect = DashPathEffect(floatArrayOf(6 * dp, 6 * dp), 0f) }
    private val corteSombra = Paint(corte).apply { color = 0xFF000000.toInt(); pathEffect = DashPathEffect(floatArrayOf(6 * dp, 6 * dp), 6 * dp) }
    private var enquadrando = false
    private var mexeu = false
    private var rolou = false
    private var voando = false
    private var tocouFoto = false

    fun mostrar(p: Projeto, i: Int) {
        val mudouLugar = i != escolhido || p.formato != projeto.formato || p.blocos.map { it.id to it.slides } != projeto.blocos.map { it.id to it.slides }
        projeto = p; escolhido = i
        if (mudouLugar) centralizar(animar = isLaidOut)
        invalidate()
    }

    private fun largura(b: Bloco, e: Float = escala) = b.slides * LARGURA * e
    private fun inicio(i: Int, e: Float = escala): Float { var x = 0f; for (k in 0 until i) x += largura(projeto.blocos[k], e) + vao; return x }
    private fun total(e: Float = escala) = inicio(projeto.blocos.size, e) - vao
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

    /** A rolagem parou: a foto no meio da tela vira a escolhida e nada se move. */
    private fun parou() {
        voando = false
        val c = rolagem + width / 2f
        val i = projeto.blocos.indices.minByOrNull { val a = inicio(it); max(0f, max(a - c, c - a - largura(projeto.blocos[it]))) } ?: return
        if (i != escolhido) { escolhido = i; invalidate(); aoEscolher(i) }
    }

    private fun centralizar(animar: Boolean) {
        if (width == 0 || projeto.blocos.isEmpty()) return
        inercia.forceFinished(true); animacao?.cancel()
        val e1 = escalaIdeal()
        val i = escolhido.coerceIn(0, projeto.blocos.lastIndex)
        val r1 = meio(i, e1)
        if (!animar || !ValueAnimator.areAnimatorsEnabled()) { escala = e1; rolagem = r1; invalidate(); return }
        val e0 = escala; val r0 = rolagem
        animacao = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220; interpolator = DecelerateInterpolator()
            addUpdateListener { val t = it.animatedValue as Float; escala = e0 + (e1 - e0) * t; rolagem = r0 + (r1 - r0) * t; invalidate() }
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = centralizar(animar = false)

    override fun computeScroll() {
        if (projeto.blocos.isEmpty()) return
        if (inercia.computeScrollOffset()) { rolagem = limitar(inercia.currX.toFloat(), escala); postInvalidateOnAnimation() }
        else if (voando) parou()
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(COR_MESA)
        val h = projeto.formato.altura; val y = topo()
        var x = -rolagem
        projeto.blocos.forEachIndexed { i, b ->
            val w = largura(b)
            if (x + w > 0 && x < width) {
                pintor.bloco(c, b, h, x, y, escala)
                for (k in 1 until b.slides) {
                    val cx = x + k * LARGURA * escala
                    c.drawLine(cx, y, cx, y + h * escala, corteSombra); c.drawLine(cx, y, cx, y + h * escala, corte)
                }
                if (i == escolhido) { val m = borda.strokeWidth / 2; c.drawRect(x - m, y - m, x + w + m, y + h * escala + m, borda) }
            }
            x += w + vao
        }
    }

    private fun em(x: Float, y: Float): Int {
        if (y < topo() || y > topo() + projeto.formato.altura * escala) return -1
        return projeto.blocos.indices.firstOrNull { val a = inicio(it) - rolagem; x >= a && x <= a + largura(projeto.blocos[it]) } ?: -1
    }

    private fun mover(dx: Float, dy: Float, fator: Float = 1f) {
        val b = projeto.blocos.getOrNull(escolhido) ?: return
        val n = Layout.mover(b, projeto.formato.altura, (dx / escala).toDouble(), (dy / escala).toDouble(), fator.toDouble())
        mexeu = true
        projeto = projeto.copy(blocos = projeto.blocos.toMutableList().also { it[escolhido] = n })
        aoEnquadrar(n, false)
        invalidate()
    }

    private val gestos = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            // end() em uma animação já terminada a executa de novo, e a tela pularia de volta a cada toque
            animacao?.let { if (it.isRunning) it.end() }
            animacao = null
            rolou = voando; voando = false; tocouFoto = false
            inercia.forceFinished(true)
            enquadrando = escolhido >= 0 && em(e.x, e.y) == escolhido
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val i = em(e.x, e.y)
            if (i < 0) return true
            tocouFoto = true
            if (i != escolhido) aoEscolher(i) else centralizar(animar = true)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (pinca.isInProgress) return true
            val b = projeto.blocos.getOrNull(escolhido)
            if (enquadrando && b != null && !mexeu) {
                // sem folga na direção do dedo, o gesto rola o carrossel em vez de não fazer nada
                val r = Layout.recorte(b, projeto.formato.altura)
                val folgaX = b.fotoW - r.w > 1; val folgaY = b.fotoH - r.h > 1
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
    })

    private val pinca: ScaleGestureDetector = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        private var fx = 0f; private var fy = 0f
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean { fx = d.focusX; fy = d.focusY; return escolhido >= 0 }
        override fun onScale(d: ScaleGestureDetector): Boolean { mover(d.focusX - fx, d.focusY - fy, d.scaleFactor); fx = d.focusX; fy = d.focusY; return true }
    }).apply { isQuickScaleEnabled = false }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (projeto.blocos.isEmpty()) return false
        pinca.onTouchEvent(e)
        gestos.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (mexeu) projeto.blocos.getOrNull(escolhido)?.let { aoEnquadrar(it, true) }
            else if (rolou && !voando && !tocouFoto) parou()
            mexeu = false; rolou = false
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
    private var partida = 0
    private val bola = Paint(Paint.ANTI_ALIAS_FLAG)
    private val conta = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 14 * dp; textAlign = Paint.Align.CENTER }

    private fun descrever() { contentDescription = "Prévia, slide ${posicao.roundToInt() + 1} de ${projeto.slides}" }

    private fun ir(n: Int) {
        val alvo = n.coerceIn(0, max(0, projeto.slides - 1)) * width
        val x = (posicao * width).roundToInt()
        rolo.startScroll(x, 0, alvo - x, 0, 280); postInvalidateOnAnimation()
    }

    private val gestos = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { rolo.forceFinished(true); partida = posicao.roundToInt(); return true }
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

    override fun computeScroll() { if (rolo.computeScrollOffset()) { posicao = rolo.currX / width.toFloat(); postInvalidateOnAnimation() } }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF000000.toInt())
        if (projeto.blocos.isEmpty()) return
        val h = projeto.formato.altura
        val e = width / LARGURA.toFloat()
        val y = max(0f, (height - h * e) / 2 - 12 * dp)
        var x = -posicao * width
        for (b in projeto.blocos) {
            val w = b.slides * width.toFloat()
            if (x + w > 0 && x < width) pintor.bloco(c, b, h, x, y, e)
            x += w
        }
        val n = projeto.slides; val atual = posicao.roundToInt()
        bola.color = 0xB3000000.toInt()
        c.drawRoundRect(width - 60 * dp, y + 12 * dp, width - 12 * dp, y + 40 * dp, 14 * dp, 14 * dp, bola)
        c.drawText("${atual + 1}/$n", width - 36 * dp, y + 31 * dp, conta)
        if (n > 1) for (i in 0 until n) {
            bola.color = if (i == atual) COR_FILME else 0xFF6A6A6A.toInt()
            c.drawCircle(width / 2f + (i - (n - 1) / 2f) * 12 * dp, y + h * e + 18 * dp, 3 * dp, bola)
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
        val v = resources.displayMetrics.density * 2
        var x = 0f
        for (b in projeto.blocos) {
            if (x >= width) break
            pintor.bloco(c, b, projeto.formato.altura, x, 0f, e, leve = true)
            x += b.slides * LARGURA * e
            c.drawRect(x, 0f, x + v, height.toFloat(), corte)
            x += v
        }
    }
}
