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

    /** Um slide com vários vídeos dura o que dura o mais longo. Os outros recomeçam. */
    fun duracao(videos: List<Video>) = videos.maxOf { it.trecho }

    /**
     * Qual vídeo dita os quadros do slide: o de mais quadros por segundo, e entre iguais o mais longo. Assim nenhum
     * perde quadro, e o que marca o passo sai com o ritmo original.
     */
    fun guia(fps: List<Double>, videos: List<Video>) = videos.indices.maxWith(compareBy<Int>({ Math.round(fps[it]) }, { videos[it].trecho }, { -it }))

    /**
     * Instante em que o último quadro sai da tela, em microssegundos. Quem manda é o [guia], porque os quadros gravados são
     * os dele: se ele dura o slide inteiro, o fim desconta o que faltava para o primeiro quadro dele ([base]); se ele
     * recomeça, vai até o fim do slide.
     */
    fun fim(guia: Video, base: Long, totalUs: Long) = if (guia.trecho * 1000 < totalUs) totalUs else totalUs - (base - guia.inicio * 1000)

    /**
     * Escolhe os quadros que entram: do trecho pedido e no máximo 60 por segundo, para câmera lenta gravada a 120 ou 240.
     * Depois de [recomecar], os instantes continuam de onde a volta anterior terminou.
     */
    class Ritmo(private val inicioUs: Long, private val fimUs: Long) {
        private var ultimo = -1L
        private var volta = 0
        /** Instante do primeiro quadro aceito no original. O som começa junto com ele. */
        var base = -1L; private set
        /** Instante do quadro no arquivo novo, ou -1 para pular. */
        fun aceitar(us: Long): Long {
            if (us < inicioUs || us >= fimUs) return -1
            val t = us - (if (base < 0) us else base) + inicioDaVolta()
            if (ultimo >= 0 && t - ultimo < 15_000) return -1
            if (base < 0) base = us
            ultimo = t
            return t
        }
        fun acabou(us: Long) = us >= fimUs
        fun recomecar() { volta++ }
        fun inicioDaVolta(qual: Int = volta) = qual * (fimUs - inicioUs)
        /** A próxima volta ainda teria o que mostrar em um slide desta duração? */
        fun precisaRecomecar(totalUs: Long) = inicioDaVolta(volta + 1) < totalUs
    }
}
