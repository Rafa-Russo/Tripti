package com.russo.tripti

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.russo.tripti.core.Ficha
import com.russo.tripti.core.FotoDoModelo
import com.russo.tripti.core.Modelo
import com.russo.tripti.core.Ret
import com.russo.tripti.core.Video

/** Fotos de mentira, desenhadas na hora, para mostrar os modelos antes de a pessoa escolher as dela. */
class Exemplo {
    private val t = Paint(Paint.ANTI_ALIAS_FLAG)
    private val serra = Path()

    fun desenhar(c: Canvas, uri: String, q: Ret) {
        val n = uri.removePrefix(PREFIXO).toInt()
        val (ceu, longe, perto) = CENAS[n % CENAS.size]
        val x = q.x.toFloat(); val y = q.y.toFloat(); val w = q.w.toFloat(); val h = q.h.toFloat()
        c.save(); c.clipRect(x, y, x + w, y + h)
        t.color = ceu; c.drawRect(x, y, x + w, y + h, t)
        t.color = 0xFFFFF3DC.toInt(); c.drawCircle(x + w * (0.3f + 0.13f * (n % 4)), y + h * 0.33f, minOf(w, h) * 0.09f, t)
        fun morro(cor: Int, topo: Float, fase: Float) {
            serra.reset(); serra.moveTo(x, y + h)
            for (i in 0..24) { val u = i / 24f; serra.lineTo(x + w * u, y + h * (topo - 0.09f * kotlin.math.sin(u * 6.5f * maxOf(1f, w / h / 1.5f) + fase + n))) }
            serra.lineTo(x + w, y + h); serra.close(); t.color = cor; c.drawPath(serra, t)
        }
        morro(longe, 0.60f, 0f); morro(perto, 0.78f, 2.1f)
        c.restore()
    }

    companion object {
        const val PREFIXO = "modelo:"
        private fun k(v: Long) = v.toInt()
        private val CENAS = listOf(
            Triple(k(0xFFF2A678), k(0xFFB57F6E), k(0xFF5E3340)), Triple(k(0xFF8EC1CC), k(0xFF6E9A8E), k(0xFF24504B)), Triple(k(0xFF5B4B86), k(0xFF8A5C8C), k(0xFF241F45)),
            Triple(k(0xFFF5CF8E), k(0xFFCC9A5E), k(0xFF7A4B2C)), Triple(k(0xFFD77A6A), k(0xFF7F4658), k(0xFF2F1E33)), Triple(k(0xFFBFD6C4), k(0xFF86A68F), k(0xFF3E5E50)),
        )

        /** Mesma ideia das fotos de verdade: claro, escuro e a cor mais marcante. */
        fun fotos(m: Modelo) = List(m.lugares) { i ->
            val (ceu, _, perto) = CENAS[i % CENAS.size]
            FotoDoModelo("$PREFIXO$i", 3000, 3000, Ficha("Sua câmera", null, "35mm", "f/2", "1/250s", "ISO 200"), listOf(com.russo.tripti.core.Cores.misturar(ceu, -1, 0.82), perto, ceu), if (i in m.videos) Video(10_000) else null)
        }
    }
}
