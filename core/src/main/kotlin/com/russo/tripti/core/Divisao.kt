package com.russo.tripti.core

/** Espaço entre as fotos de uma grade, igual em volta dela. */
enum class Vao(val rotulo: String, val px: Int) { JUNTAS("Juntas", 0), FINO("Fino", 12), LARGO("Largo", 36) }

/** Uma parte da grade: começa na coluna [x] e na linha [y] e ocupa [w] colunas e [h] linhas. */
data class Celula(val colunas: Int, val linhas: Int, val x: Int, val y: Int, val w: Int = 1, val h: Int = 1, val vao: Vao = Vao.JUNTAS) {
    /** Lugar no slide, em pixels inteiros. Duas vizinhas dividem a mesma beirada, então juntas não deixam fresta. */
    fun quadro(altura: Int): Ret {
        fun beira(i: Int, n: Int, total: Int, fim: Boolean) = Math.round(vao.px + i * (total - vao.px).toDouble() / n - if (fim) vao.px else 0).toInt()
        val x0 = beira(x, colunas, LARGURA, false); val y0 = beira(y, linhas, altura, false)
        return Ret(x0, y0, beira(x + w, colunas, LARGURA, true) - x0, beira(y + h, linhas, altura, true) - y0)
    }
}

/** Divisões prontas de um slide. */
enum class Divisao(val rotulo: String, private val colunas: Int, private val linhas: Int) {
    DUAS_LINHAS("2 em pilha", 1, 2), DUAS_COLUNAS("2 ao lado", 2, 1), TRES("3 em pilha", 1, 3), UMA_E_DUAS("1 e 2", 2, 2), QUATRO("4", 2, 2), SEIS("6", 2, 3), NOVE("9", 3, 3);

    /** Da esquerda para a direita e de cima para baixo, que é a ordem em que as fotos entram. */
    fun celulas(vao: Vao): List<Celula> =
        if (this == UMA_E_DUAS) listOf(Celula(2, 2, 0, 0, w = 2, vao = vao), Celula(2, 2, 0, 1, vao = vao), Celula(2, 2, 1, 1, vao = vao))
        else (0 until linhas).flatMap { y -> (0 until colunas).map { x -> Celula(colunas, linhas, x, y, vao = vao) } }

    val partes get() = celulas(Vao.JUNTAS).size
}

/** As partes da grade que está no bloco [bloco], na ordem. Vazia quando ele não tem grade. */
fun Projeto.celulasDe(bloco: Long) = soltas.filter { it.fixa && it.ancora == bloco }.sortedBy { it.espaco!!.n }

/** A divisão e o espaço da grade do bloco [bloco]. */
fun Projeto.gradeDe(bloco: Long): Pair<Divisao, Vao>? {
    val l = celulasDe(bloco).map { it.espaco!!.celula!! }; val v = l.firstOrNull()?.vao ?: return null
    return Divisao.entries.firstOrNull { it.celulas(v) == l }?.let { it to v }
}

/** Devolve a foto [s] para o lugar da parte dela, na altura de slide [altura]. */
fun Solta.naCelula(altura: Int): Solta {
    val q = espaco?.celula?.quadro(altura) ?: return this
    return copy(x = q.x + q.w / 2.0, y = q.y + q.h / 2.0, largura = q.w.toDouble(), proporcao = q.w.toDouble() / q.h)
}

/**
 * Divide o slide do bloco [bloco] em partes iguais ou, se ele já tem grade, muda a divisão. As fotos que já entraram ficam, na mesma ordem.
 * Nulo quando elas não cabem na divisão nova, para nenhuma sumir. Partes novas usam ids a partir de [primeiroId].
 */
fun Projeto.comGrade(bloco: Long, g: Divisao, vao: Vao, primeiroId: Long): Projeto? {
    val antes = celulasDe(bloco); val cheias = antes.filter { it.temFoto }
    if (cheias.size > g.partes) return null
    // com lugar para todas, cada uma continua na sua parte; senão, as vazias saem e as fotos se juntam
    val ficam = if (antes.size <= g.partes) antes else cheias
    var id = primeiroId
    // o número não pode repetir em outro slide: espaços de mesmo número recebem a mesma foto
    val outros = (blocos.mapNotNull { it.espaco?.n } + soltas.filter { it !in antes }.mapNotNull { it.espaco?.n }).maxOrNull() ?: -1
    val n0 = antes.firstOrNull()?.espaco?.n?.takeIf { n -> (n until n + g.partes).none { k -> blocos.any { it.espaco?.n == k } || soltas.any { it !in antes && it.espaco?.n == k } } } ?: (outros + 1)
    val novas = g.celulas(vao).mapIndexed { k, c ->
        val s = ficam.getOrNull(k) ?: Solta(id++, "", 1000, 1000, bloco, 0.0, 0.0, 1.0)
        s.copy(espaco = Espaco(n0 + k, celula = c)).naCelula(formato.altura)
    }
    // no mesmo lugar da pilha, para um texto por cima continuar por cima
    val onde = soltas.indexOfFirst { it in antes }.let { if (it < 0) soltas.size else it }
    return copy(soltas = soltas.take(onde) + novas + soltas.drop(onde).filter { it !in antes })
}
