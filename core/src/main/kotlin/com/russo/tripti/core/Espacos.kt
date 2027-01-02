package com.russo.tripti.core

/** Lugar de um modelo pronto. Espaços com o mesmo [n] mostram a mesma foto. [video] diz que ele foi pensado para vídeo. Com [celula], ele é parte de uma [Divisao] e não sai do lugar. */
data class Espaco(val n: Int, val video: Boolean = false, val celula: Celula? = null)

/** Um espaço que ainda espera a foto. O [id] é do bloco ou da foto solta. Vídeo só cabe se ele estiver inteiro [emUmSlide]. */
class Vago(val id: Long, val espaco: Espaco, val emUmSlide: Boolean)

/** Espaços vazios, na ordem do modelo. */
fun Projeto.vagos(): List<Vago> = (blocos.filter { it.vago }.map { Vago(it.id, it.espaco!!, it.slides == 1) } +
    soltas.filter { it.vaga }.map { s -> val q = Layout.quadro(this, s); Vago(s.id, s.espaco ?: Espaco(-1), Math.floorDiv(q.x, LARGURA) == Math.floorDiv(q.x + q.w - 1, LARGURA)) }).sortedBy { it.espaco.n }

fun Projeto.temFoto() = blocos.any { it.temFoto } || soltas.any { !it.vaga }

/**
 * Põe [f] no espaço vazio [id]. Uma foto entra também nos outros espaços vazios de mesmo número; um vídeo, só neste.
 * O fundo que esperava uma cor passa a usar a dela.
 */
fun Projeto.por(id: Long, f: FotoDoModelo): Projeto {
    val e = (blocos.firstOrNull { it.id == id && it.vago }?.espaco ?: soltas.firstOrNull { it.id == id && it.vaga }?.espaco) ?: return this
    fun entra(outro: Long, x: Espaco?) = outro == id || f.video == null && x?.n == e.n
    fun Bloco.colorir(): Bloco {
        val c = when (tom) { Tom.CLARO -> f.cores.getOrNull(0); Tom.ESCURO -> f.cores.getOrNull(1); Tom.MARCANTE -> f.cores.getOrNull(2) ?: f.cores.getOrNull(0); else -> null }
        return if (c == null) this else copy(cor = c, tom = null)
    }
    val p = copy(blocos = blocos.map { b ->
        when {
            b.vago && entra(b.id, b.espaco) -> b.copy(uri = f.uri, fotoW = f.w, fotoH = f.h, ficha = f.ficha, video = f.video).colorir()
            b.vago -> b // o fundo dele vem da foto dele
            else -> b.colorir()
        }
    })
    return p.copy(soltas = p.soltas.map { s -> if (s.vaga && entra(s.id, s.espaco)) p.encaixar(s.copy(uri = f.uri, fotoW = f.w, fotoH = f.h, video = f.video)) else s })
}

/**
 * Distribui [l] nos espaços vazios, na ordem em que foram escolhidos: vídeos nos de vídeo e fotos nos de foto. O que sobra
 * vai para os outros em que couber. Em uma grade, todo espaço serve para os dois. Nada se repete. Devolve também o que ficou sem lugar.
 */
fun Projeto.preencher(l: List<FotoDoModelo>): Pair<Projeto, List<FotoDoModelo>> {
    var p = this; var faltam = l
    for (noDele in listOf(true, false)) faltam = faltam.filter { f ->
        val v = p.vagos().firstOrNull { (it.espaco.celula != null || it.espaco.video == (f.video != null)) == noDele && (f.video == null || it.emUmSlide) }
        if (v != null) p = p.por(v.id, f)
        v == null
    }
    return p to faltam
}

/** Tira a foto do espaço [id] e o deixa vazio, no mesmo lugar e tamanho. Fora de um modelo, não muda nada. */
fun Projeto.esvaziar(id: Long) = copy(
    blocos = blocos.map { if (it.id == id && it.espaco != null) it.copy(uri = "", fotoW = 3, fotoH = 4, zoom = 1.0, centroX = 0.5, centroY = 0.5, ficha = Ficha(), legenda = null, video = null) else it },
    soltas = soltas.map { if (it.id == id && it.espaco != null) it.copy(uri = "", fotoW = 1000, fotoH = 1000, proporcao = it.formaDoQuadro, zoom = 1.0, centroX = 0.5, centroY = 0.5, video = null) else it },
)

/**
 * O mesmo visual, à espera de outras fotos: cada foto ou vídeo vira um espaço no mesmo lugar e tamanho. Fundos, estilos, acabamentos e textos ficam.
 * Saem os dados da câmera e as legendas, que eram daquelas fotos. Uma foto repetida, como um detalhe ampliado, vira espaços que se preenchem juntos.
 */
fun Projeto.comoModelo(): Projeto {
    // os espaços são numerados da esquerda para a direita e de cima para baixo, que é a ordem em que as fotos escolhidas entram
    fun chave(uri: String, e: Espaco?) = uri.ifEmpty { "espaço ${e?.n}" }
    val lugares = blocos.mapIndexedNotNull { i, b -> if (b.temFoto || b.vago) Triple(chave(b.uri, b.espaco), inicio(i), 0.0) else null } +
        soltas.filter { it.temFoto || it.vaga }.map { Triple(chave(it.uri, it.espaco), slideDo(it), it.y) }
    val ordem = lugares.sortedWith(compareBy({ it.second }, { it.third })).map { it.first }.distinct()
    val vezes = lugares.groupingBy { it.first }.eachCount()
    fun espaco(uri: String, e: Espaco?, v: Video?) = Espaco(ordem.indexOf(chave(uri, e)), v != null || uri.isEmpty() && e?.video == true, e?.celula)
    return copy(
        blocos = blocos.map { b ->
            if (!b.temFoto && !b.vago) b
            else b.copy(uri = "", espaco = espaco(b.uri, b.espaco, b.video), ficha = Ficha(), legenda = null, video = null).let { if (b.vago || vezes.getValue(chave(b.uri, b.espaco)) > 1) it else it.copy(zoom = 1.0, centroX = 0.5, centroY = 0.5) }
        },
        soltas = soltas.map { s ->
            if (!s.temFoto && !s.vaga) s
            else s.copy(uri = "", espaco = espaco(s.uri, s.espaco, s.video), proporcao = s.formaDoQuadro, video = null).let { if (s.vaga || vezes.getValue(chave(s.uri, s.espaco)) > 1) it else it.copy(zoom = 1.0, centroX = 0.5, centroY = 0.5) }
        },
    )
}

/** Como vai ficar no post: os espaços vazios somem e deixam só o fundo. */
fun Projeto.semVagos() = copy(blocos = blocos.map { if (it.vago) Bloco.liso(it.id, it.slides, it.papel).copy(cor = it.cor) else it }, soltas = soltas.filter { !it.vaga })

/** Slides que vão para o post. Fica de fora aquele que só tem espaços vazios; um slide vazio de propósito, sem espaço nenhum, vai. */
fun Projeto.slidesDoPost(): List<Int> = (0 until slides).filter { n ->
    val aqui = soltasDoSlide(n)
    val b = noSlide(n).first
    b.temFoto || aqui.any { !it.vaga } || !b.vago && aqui.isEmpty()
}

private fun Projeto.soltasDoSlide(n: Int) = soltas.filter { s -> val q = Layout.quadro(this, s); q.x < (n + 1) * LARGURA && q.x + q.w > n * LARGURA }

/** Tudo o que aparece no slide [n]: o bloco dele e as fotos por cima, mesmo as que entram pela metade. */
fun Projeto.idsDoSlide(n: Int): Set<Long> = (soltasDoSlide(n).map { it.id } + noSlide(n).first.id).toSet()
