package com.russo.tripti.core

import kotlin.math.roundToInt

/** Decisões da exportação de vídeo que não dependem do Android. */
object Filme {
    /** O Instagram recebe até 25 Mbps e recomprime tudo. Quanto mais limpo o arquivo que chega, menos sobra defeito. */
    const val TAXA_MAX = 25_000_000
    const val FPS_MAX = 60

    fun taxa(altura: Int, fps: Double): Int = (LARGURA * altura * fps.coerceIn(24.0, FPS_MAX.toDouble()) * 0.35).roundToInt().coerceIn(12_000_000, TAXA_MAX)

    /** "0:07", "1:23". Com [decimo], "0:07,4". */
    fun tempo(ms: Long, decimo: Boolean = false): String {
        val d = (ms + if (decimo) 50 else 500) / if (decimo) 100 else 1000
        val s = if (decimo) d / 10 else d
        return "${s / 60}:${"%02d".format(s % 60)}" + if (decimo) ",${d % 10}" else ""
    }

    /** Escolhe os quadros que entram: do trecho pedido e no máximo 60 por segundo, para câmera lenta gravada a 120 ou 240. */
    class Ritmo(private val inicioUs: Long, private val fimUs: Long) {
        private var ultimo = -1L
        /** Instante do primeiro quadro aceito no original. O som começa junto com ele. */
        var base = -1L; private set
        /** Instante do quadro no arquivo novo, ou -1 para pular. */
        fun aceitar(us: Long): Long {
            if (us < inicioUs || us >= fimUs) return -1
            if (ultimo >= 0 && us - ultimo < 15_000) return -1
            if (base < 0) base = us
            ultimo = us
            return us - base
        }
        fun acabou(us: Long) = us >= fimUs
    }
}
