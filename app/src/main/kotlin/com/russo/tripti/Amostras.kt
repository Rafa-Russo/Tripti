package com.russo.tripti

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import com.russo.tripti.core.Papeis
import com.russo.tripti.core.Papel
import java.util.concurrent.Executors

/** Pedaços dos materiais para mostrar na escolha. A primeira textura de cada um demora, então é feita fora da thread da tela. */
class Amostras {
    private val fila = Executors.newSingleThreadExecutor()
    private val principal = Handler(Looper.getMainLooper())
    private val prontas = LruCache<Pair<Papel, Int?>, Bitmap>(48)
    private val pedidas = HashSet<Pair<Papel, Int?>>()

    /** Nulo enquanto não fica pronta; aí chama [aoFicar]. Só na thread da tela. */
    fun de(papel: Papel, cor: Int?, aoFicar: () -> Unit): Bitmap? {
        val k = papel to cor.takeIf { papel.tinge }
        prontas.get(k)?.let { return it }
        if (!pedidas.add(k)) { principal.postDelayed(aoFicar, 120); return null }
        fila.execute {
            val b = Bitmap.createBitmap(Papeis.amostra(papel, k.second, LADO), LADO, LADO, Bitmap.Config.ARGB_8888)
            principal.post { pedidas -= k; prontas.put(k, b); aoFicar() }
        }
        return null
    }

    fun fechar() { fila.shutdownNow() }

    companion object { const val LADO = 112 }
}

/** Quadradinho de um material, com a textura de verdade. [papel] nulo é o fundo liso, só a cor. */
@SuppressLint("ViewConstructor")
class Quadradinho(ctx: Context, private val amostras: Amostras, private val papel: Papel?, private val cor: Int?) : View(ctx) {
    private val dp = resources.displayMetrics.density
    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val borda = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * dp; color = 0xFF5A5A5A.toInt() }

    override fun onDraw(c: Canvas) {
        val b = papel?.let { amostras.de(it, cor) { invalidate() } }
        tinta.shader = b?.let { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(width / it.width.toFloat(), height / it.height.toFloat()) }) } }
        tinta.color = if (b != null) -1 else (cor.takeIf { papel?.tinge != false } ?: papel?.cor ?: -1)
        val m = borda.strokeWidth / 2; val r = 7 * dp
        c.drawRoundRect(m, m, width - m, height - m, r, r, tinta); c.drawRoundRect(m, m, width - m, height - m, r, r, borda)
    }
}
