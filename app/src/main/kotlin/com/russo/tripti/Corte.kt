package com.russo.tripti

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.russo.tripti.core.Filme
import com.russo.tripti.core.Video
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * O vídeo inteiro em quadrinhos, com o trecho usado entre duas alças. Arrastar uma alça corta; arrastar o meio leva o trecho.
 * Em vídeo longo as alças andam mais devagar que o dedo, senão um milímetro seriam vários segundos.
 */
@SuppressLint("ViewConstructor")
class FaixaDeCorte(ctx: Context, private var v: Video, private val quadros: (Int) -> List<Bitmap>?, private val aoMudar: (Video, Long, Boolean) -> Unit) : View(ctx) {
    private val dp = resources.displayMetrics.density
    private val margem = 34 * dp
    private val alca = 14 * dp
    private val filtro = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG)
    private val traco = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 2 * dp; color = 0xFF000000.toInt() }
    private val forma = Path()
    private val de = Rect(); private val para = RectF()
    private enum class Parte { INICIO, FIM, MEIO }
    private var parte: Parte? = null
    private var x0 = 0f
    private var antes = v

    /** Onde o vídeo está tocando, em milissegundos, ou -1. */
    var agulha = -1L
        set(n) { if (field != n) { field = n; invalidate() } }

    init { descrever() }

    private fun descrever() { contentDescription = "Corte do vídeo, de ${Filme.tempo(v.inicio, true)} a ${Filme.tempo(v.fim, true)}" }
    private fun util() = width - 2 * margem
    private fun x(ms: Long) = margem + util() * ms / v.duracao

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        // nas pontas da tela, o gesto de voltar do Android roubaria o arrasto da alça
        systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
    }

    override fun onDraw(c: Canvas) {
        val t = 4 * dp; val b = height - 4 * dp; val r = 8 * dp
        c.save()
        forma.reset(); forma.addRoundRect(margem, t, width - margem, b, r, r, Path.Direction.CW); c.clipPath(forma)
        c.drawColor(0xFF2A2A2A.toInt())
        val n = max(1, (util() / (b - t) / 0.8f).toInt()); val l = util() / n
        quadros(n)?.forEachIndexed { i, q ->
            // cada quadrinho cobre o espaço dele, cortando o que sobra
            val k = min(q.width / l, q.height / (b - t)); val w = (l * k).toInt(); val h = ((b - t) * k).toInt()
            de.set((q.width - w) / 2, (q.height - h) / 2, (q.width + w) / 2, (q.height + h) / 2); para.set(margem + i * l, t, margem + (i + 1) * l, b)
            c.drawBitmap(q, de, para, filtro)
        }
        tinta.color = 0xB3000000.toInt()
        c.drawRect(margem, t, x(v.inicio), b, tinta); c.drawRect(x(v.fim), t, width - margem, b, tinta)
        c.restore()
        // as alças ficam por fora do trecho, para nunca se juntarem
        val i = x(v.inicio); val f = x(v.fim)
        tinta.color = COR_FILME
        forma.reset(); forma.addRoundRect(i - alca, t - 2 * dp, f + alca, b + 2 * dp, r, r, Path.Direction.CW)
        forma.addRect(i, t + dp, f, b - dp, Path.Direction.CCW); c.drawPath(forma, tinta)
        val m = height / 2f
        c.drawLine(i - alca / 2, m - 7 * dp, i - alca / 2, m + 7 * dp, traco); c.drawLine(f + alca / 2, m - 7 * dp, f + alca / 2, m + 7 * dp, traco)
        if (agulha in v.inicio..v.fim) { tinta.color = -1; val a = x(agulha); c.drawRect(a - dp, t, a + dp, b, tinta) }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                val i = x(v.inicio) - alca / 2; val f = x(v.fim) + alca / 2
                val di = abs(e.x - i); val df = abs(e.x - f); val perto = 26 * dp
                // com o trecho estreito, o lado em que o dedo caiu decide
                parte = when { min(di, df) > perto && e.x > i && e.x < f -> Parte.MEIO; min(di, df) > perto -> null; di < df -> Parte.INICIO; else -> Parte.FIM }
                if (v.trecho >= v.duracao && parte == Parte.MEIO) parte = null
                x0 = e.x; antes = v
                if (parte != null) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            MotionEvent.ACTION_MOVE -> {
                val p = parte ?: return true
                val porPixel = (if (p == Parte.MEIO) v.duracao else min(v.duracao, 90_000L)) / util()
                val d = ((e.x - x0) * porPixel).toLong()
                val n = when (p) { Parte.INICIO -> antes.comecarEm(antes.inicio + d); Parte.FIM -> antes.terminarEm(antes.fim + d); Parte.MEIO -> antes.andarPara(antes.inicio + d) }
                if (n != v) { v = n; invalidate(); aoMudar(v, if (p == Parte.FIM) v.fim else v.inicio, false) }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val mudou = parte != null && v != antes
                parte = null
                // depois do toque: quem recebe refaz a aba, e esta faixa não pode sair da tela no meio do próprio gesto
                if (mudou) { descrever(); val n = v; post { aoMudar(n, n.inicio, true) } }
            }
        }
        return true
    }
}
