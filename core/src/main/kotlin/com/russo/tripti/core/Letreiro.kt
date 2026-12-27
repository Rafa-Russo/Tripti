package com.russo.tripti.core

/**
 * Texto por cima de um slide. Com [etiqueta], a [cor] é a do papel atrás e a letra fica clara ou escura conforme o contraste;
 * sem ela, a [cor] é a da letra.
 */
data class Texto(val letras: String, val fonte: Fonte = Fonte.FORTE, val cor: Int = 0xFFFFFFFF.toInt(), val etiqueta: Boolean = false) {
    val linhas get() = letras.split('\n')
    val tinta get() = if (etiqueta) Cores.tintaSobre(cor) else cor

    companion object {
        const val MAX_LETRAS = 80; const val MAX_LINHAS = 3

        /** Tira espaços à toa e linhas vazias. O que passa do limite de linhas continua na última. */
        fun arrumar(s: String): String {
            val l = s.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            return (if (l.size <= MAX_LINHAS) l else l.take(MAX_LINHAS - 1) + l.drop(MAX_LINHAS - 1).joinToString(" ")).joinToString("\n")
        }
    }
}

/**
 * Medidas e desenho do texto por cima. Ele é uma [Solta] sem foto: a largura e a altura guardadas nela são as do texto na letra [BASE],
 * então mover, mudar o tamanho e trocar a ordem funcionam como em uma foto. É desenhado como letra, no tamanho final, e nunca perde nitidez.
 */
object Letreiro {
    const val BASE = 200
    private const val INICIAL = 120.0; private const val MENOR = 30.0; private const val MAIOR = 420.0
    private const val LADO = 0.34f; private const val VAO = 0.30f

    /** Altura da maiúscula e distância entre linhas, em partes do tamanho da letra. */
    private fun maiuscula(f: Fonte) = when (f) { Fonte.VISOR -> 0.76f; Fonte.MAO -> 0.58f; else -> 0.70f }
    private fun avanco(f: Fonte) = when (f) { Fonte.VISOR -> 1.25f; Fonte.MAO -> 0.88f; else -> 1.02f }

    /** Põe o texto [t] em [s] e mantém o tamanho da letra que ela tinha. */
    fun por(p: Pincel, s: Solta, t: Texto): Solta {
        val letra = if (s.texto == null) INICIAL else tamanho(s)
        val w = Math.ceil(t.linhas.maxOf { p.largura(it, t.fonte, BASE.toFloat()) } + 2.0 * LADO * BASE).toInt()
        val h = Math.round((2 * VAO + maiuscula(t.fonte) + (t.linhas.size - 1) * avanco(t.fonte)) * BASE)
        return s.copy(uri = "", texto = t, fotoW = w, fotoH = h, largura = largura(w, letra))
    }

    fun tamanho(s: Solta) = BASE * s.largura / s.fotoW

    /** Largura para a letra pedida, sem passar de um slide nem ficar pequena demais para ler. */
    private fun largura(w: Int, letra: Double) = (w * letra.coerceIn(MENOR, MAIOR) / BASE).coerceAtMost(LARGURA.toDouble())

    fun redimensionar(s: Solta, fator: Double) = s.copy(largura = largura(s.fotoW, tamanho(s) * fator))

    /** Letra pequena e colorida: a compressão do Instagram guarda a cor com menos detalhe e borra. */
    fun borra(s: Solta): Boolean {
        val c = s.texto?.takeIf { !it.etiqueta }?.cor ?: return false
        val l = listOf(c shr 16 and 255, c shr 8 and 255, c and 255)
        return l.max() - l.min() > 60 && tamanho(s) < 64
    }

    fun desenhar(p: Pincel, s: Solta, q: Ret) {
        val t = s.texto ?: return
        val letra = BASE * q.w.toFloat() / s.fotoW
        if (t.etiqueta) p.retangulo(q.x.toFloat(), q.y.toFloat(), q.w.toFloat(), q.h.toFloat(), t.cor)
        t.linhas.forEachIndexed { i, l ->
            p.texto(l, q.x + (q.w - p.largura(l, t.fonte, letra)) / 2, q.y + (VAO + maiuscula(t.fonte) + i * avanco(t.fonte)) * letra, t.fonte, letra, t.tinta)
        }
    }
}
