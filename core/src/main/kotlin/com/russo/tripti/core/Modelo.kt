package com.russo.tripti.core

import kotlin.math.max
import kotlin.math.min

/** Todo slide sai com 1080 px de largura, o máximo que o Instagram mantém no feed. */
const val LARGURA = 1080
const val MAX_SLIDES = 20

enum class Formato(val altura: Int, val rotulo: String) {
    F34(1440, "3:4"), F45(1350, "4:5"), F916(1920, "9:16");

    /** Tela inteira, para os stories. Cada slide vira um story. */
    val story get() = this == F916
}

enum class Estilo(val rotulo: String, val temFicha: Boolean) {
    CHEIA("Cheia", false),
    MOLDURA("Moldura", false),
    VISOR("Visor", true),
    POLAROID("Polaroid", true),
    TIRA("Tira 35 mm", false),
    NEGATIVO("Negativo 35 mm", false),
    MINIMA("Mínima", true),
}

/**
 * Fundo de um slide. Os três primeiros são lisos, só cor; os outros são materiais, com textura e uma cor de fábrica.
 * Um material que [tinge] aceita qualquer cor no lugar da dele.
 */
enum class Papel(val cor: Int, val tinta: Int, val tintaFraca: Int, val rotulo: String, val textura: Boolean = false, val tinge: Boolean = true) {
    BRANCO(0xFFFFFFFF.toInt(), 0xFF161616.toInt(), 0xFF6A6A6A.toInt(), "Branco"),
    PRETO(0xFF000000.toInt(), 0xFFF2F2F2.toInt(), 0xFFAAAAAA.toInt(), "Preto"),
    CINZA(0xFFD9D9D9.toInt(), 0xFF161616.toInt(), 0xFF555555.toInt(), "Cinza"),
    KRAFT(0xFFC8A782.toInt(), 0xFF2B1D12.toInt(), 0xFF5E4632.toInt(), "Kraft", true, tinge = false),
    CREME(0xFFF3EBDD.toInt(), 0xFF25201B.toInt(), 0xFF6B6258.toInt(), "Algodão", true),
    AREIA(0xFFE3D5BE.toInt(), 0xFF261F18.toInt(), 0xFF64584B.toInt(), "Linho", true),
    PONTILHADO(0xFFF6F2E9.toInt(), 0xFF23211E.toInt(), 0xFF6E6A63.toInt(), "Pontos", true),
    QUADRICULADO(0xFFF5F3EC.toInt(), 0xFF222428.toInt(), 0xFF6A6D73.toInt(), "Grade", true),
    CARTOLINA(0xFF252220.toInt(), 0xFFF0EAE2.toInt(), 0xFFA89F95.toInt(), "Cartolina", true),
}

/** Onde ficam as informações no estilo Mínima. */
enum class Lado(val rotulo: String) { TOPO("Topo"), BAIXO("Baixo"), ESQUERDA("Esquerda"), DIREITA("Direita") }

/** Desenho de fundo nos slides vazios. */
enum class Desenho(val rotulo: String) {
    PASSEIO("Passeio"),
    MAPA("Mapa"),
    FOTOGRAFIA("Fotografia"),
    CINEMA("Cinema"),
    CADERNO("Caderno"),
    SIMPLES("Simples"),
    FILME("Filme 35 mm"),
}

/** Força dos traços do desenho de fundo. [NORMAL] mantém exatamente os tons originais. */
enum class Intensidade(val rotulo: String, val fator: Double) {
    SUTIL("Sutil", 0.58),
    NORMAL("Normal", 1.0),
    FORTE("Forte", 1.65),
}

/** As duas linhas escritas à mão na Polaroid. */
data class Legenda(val cima: String, val baixo: String)

data class Ret(val x: Int, val y: Int, val w: Int, val h: Int)

/** Recorte em pixels da foto já na posição correta (depois da rotação do EXIF). */
data class Recorte(val x: Double, val y: Double, val w: Double, val h: Double)

/** Dados da câmera. Campo nulo ou vazio simplesmente não aparece na ficha. */
data class Ficha(
    val camera: String? = null,
    val lente: String? = null,
    val focal: String? = null,
    val abertura: String? = null,
    val velocidade: String? = null,
    val iso: String? = null,
    /** Compensação de exposição em EV, para a régua do visor. */
    val compensacao: Double? = null,
) {
    fun ajustes(): List<String> = listOfNotNull(focal, abertura, velocidade, iso).filter { it.isNotBlank() }
    fun textoDosAjustes() = ajustes().joinToString(", ")
    fun textoDoEquipamento() = listOfNotNull(camera, lente).filter { it.isNotBlank() }.joinToString(" + ")
    fun vazia() = ajustes().isEmpty() && camera.isNullOrBlank() && lente.isNullOrBlank()
}

/**
 * O que um vídeo tem a mais que uma foto: o trecho usado e o som. Tempos em milissegundos do arquivo original.
 * No carrossel, cada slide é um arquivo e começa a tocar sozinho, então um vídeo nunca passa de um slide para outro.
 */
data class Video(val duracao: Long, val inicio: Long = 0, val fim: Long = minOf(duracao, MAX), val som: Boolean = true, val temSom: Boolean = true) {
    val trecho get() = fim - inicio
    val comSom get() = som && temSom

    /** Muda o começo do trecho e, se for preciso, empurra o fim para respeitar o mínimo e o máximo. */
    fun comecarEm(t: Long): Video { val i = t.coerceIn(0, maxOf(0, duracao - MIN)); return copy(inicio = i, fim = fim.coerceIn(minOf(duracao, i + MIN), minOf(duracao, i + MAX))) }
    fun terminarEm(t: Long): Video { val f = t.coerceIn(minOf(duracao, MIN), duracao); return copy(fim = f, inicio = inicio.coerceIn(maxOf(0, f - MAX), maxOf(0, f - MIN))) }

    /** Leva o trecho inteiro para outro ponto do vídeo, com a mesma duração. */
    fun andarPara(t: Long): Video { val d = trecho; val i = t.coerceIn(0, duracao - d); return copy(inicio = i, fim = i + d) }

    companion object {
        const val MIN = 3_000L; const val MAX = 60_000L
        /** Quantos cabem em um slide. Mais que isso, quase nenhum celular abre ao mesmo tempo. */
        const val POR_SLIDE = 4
    }
}

/** Um vídeo e onde ele está: o [id] é do bloco ou da foto solta. */
class VideoNoSlide(val id: Long, val uri: String, val largura: Int, val altura: Int, val video: Video)

/** Um bloco é uma foto que ocupa um ou mais slides seguidos. A sequência de blocos é o carrossel. */
data class Bloco(
    val id: Long,
    val uri: String,
    val fotoW: Int,
    val fotoH: Int,
    val slides: Int = 1,
    val estilo: Estilo = Estilo.CHEIA,
    val papel: Papel = Papel.BRANCO,
    val zoom: Double = 1.0,
    val centroX: Double = 0.5,
    val centroY: Double = 0.5,
    val ficha: Ficha = Ficha(),
    val lado: Lado = Lado.BAIXO,
    /** Cor escolhida para o fundo ou para tingir o material. Nula quando vale a do [papel]. */
    val cor: Int? = null,
    /** Texto da Polaroid. Nulo enquanto a pessoa não mexe: aí valem os dados da câmera. */
    val legenda: Legenda? = null,
    /** Preenchido quando o arquivo é um vídeo. Aí o bloco ocupa sempre um slide só. */
    val video: Video? = null,
    /** Desenho no fundo de slides vazios. Nulo para fundo liso. */
    val desenho: Desenho? = null,
    /** Força dos traços do desenho de fundo. */
    val intensidade: Intensidade = Intensidade.NORMAL,
    /** Lugar que o bloco ocupa em um modelo pronto. Continua aqui depois de preenchido, para a foto poder sair e o espaço ficar. */
    val espaco: Espaco? = null,
    /** Cor que o fundo do modelo vai tirar da primeira foto. Nulo depois de tirada, ou se a pessoa escolher outra. */
    val tom: Tom? = null,
) {
    /** A cor escolhida, se o material aceitar. Ela continua guardada mesmo quando não vale, para voltar ao trocar de material. */
    val tingida get() = cor.takeIf { papel.tinge }
    val fundo get() = tingida ?: papel.cor
    val tinta get() = tingida?.let(Cores::tintaSobre) ?: papel.tinta
    val tintaFraca get() = tingida?.let { Cores.misturar(it, Cores.tintaSobre(it), 0.68) } ?: papel.tintaFraca

    fun linhas(): Legenda = legenda ?: Legenda(ficha.textoDosAjustes(), ficha.textoDoEquipamento())

    /** Bloco sem foto: só a cor de fundo, para receber fotos soltas. */
    val liso get() = uri.isEmpty() && espaco == null

    /** Espaço de um modelo que ainda espera a foto ou o vídeo. */
    val vago get() = uri.isEmpty() && espaco != null
    val temFoto get() = uri.isNotEmpty()

    /** Falso quando a foto cobre o bloco inteiro e o fundo não aparece. */
    val mostraFundo get() = liso || estilo != Estilo.CHEIA && estilo != Estilo.VISOR && estilo != Estilo.TIRA && estilo != Estilo.NEGATIVO

    /** Troca o material e mantém a cor. Nulo é fundo liso. */
    fun comMaterial(m: Papel?): Bloco = when {
        m == null -> copy(papel = Papel.BRANCO, cor = null).let { b -> cor?.let { b.comCor(it).copy(tom = tom) } ?: b }
        papel.textura -> copy(papel = m)
        // branco é o começo de tudo, então o material entra com a cor de fábrica; qualquer outra cor foi escolha da pessoa
        else -> copy(papel = m, cor = cor ?: papel.cor.takeIf { papel != Papel.BRANCO })
    }

    /** Troca a cor e mantém o material. Nulo volta para a cor de fábrica. */
    fun comCor(c: Int?): Bloco {
        if (papel.textura) return copy(cor = c, tom = null)
        val liso = Papel.entries.firstOrNull { !it.textura && it.cor == (c ?: Papel.BRANCO.cor) }
        return if (liso != null) copy(papel = liso, cor = null, tom = null) else copy(cor = c, tom = null)
    }

    companion object {
        fun liso(id: Long, slides: Int, papel: Papel = Papel.BRANCO, desenho: Desenho? = null) = Bloco(id, "", 1, 1, slides, Estilo.MOLDURA, papel, desenho = desenho)
    }
}

enum class Borda(val rotulo: String, val cor: Int) { SEM("Sem borda", 0), BRANCA("Branca", 0xFFFFFFFF.toInt()), PRETA("Preta", 0xFF000000.toInt()) }

/**
 * Foto solta por cima do carrossel, inteira e em tamanho livre. Pode ficar sobre um corte e continuar no slide seguinte.
 * O centro é contado a partir do bloco [ancora], para ela acompanhar esse bloco quando a ordem muda.
 */
data class Solta(
    val id: Long, val uri: String, val fotoW: Int, val fotoH: Int,
    val ancora: Long, val x: Double, val y: Double, val largura: Double, val borda: Borda = Borda.SEM,
    /** Largura dividida pela altura do quadro. Nula mostra a foto inteira; com valor, ela preenche o quadro. */
    val proporcao: Double? = null, val centroX: Double = 0.5, val centroY: Double = 0.5, val zoom: Double = 1.0,
    /** Preenchido quando o arquivo é um vídeo. Aí o quadro fica inteiro dentro de um slide. */
    val video: Video? = null,
    /** O mesmo que em [Bloco.espaco]. */
    val espaco: Espaco? = null,
    /** Preenchido quando é um texto, e não uma foto. Ver [Letreiro]. */
    val texto: Texto? = null,
    /** Acabamentos de colagem. Ver [Acabamento]. */
    val sombra: Boolean = false, val fita: Boolean = false,
    /** Graus que a foto gira em volta do centro, positivo para a direita. Quem desenha usa [inclinacao]. */
    val giro: Double = 0.0,
    /** Papel rasgado em volta, no lugar da borda. Quem desenha usa [comRasgo]. Ver [Rasgo]. */
    val rasgado: Boolean = false,
) {
    /** Girar e rasgar valem só para foto: vídeo, texto e espaço de vídeo ficam retos e com a borda de sempre. */
    val soFoto get() = !(emUmSlide || vaga && espaco?.video == true)
    val inclinacao get() = if (soFoto) giro.coerceIn(-Layout.GIRO_MAX, Layout.GIRO_MAX) else 0.0
    val comRasgo get() = rasgado && soFoto
    val vaga get() = uri.isEmpty() && texto == null

    /** Parte de uma [Divisao]: o quadro não se move, e os gestos mexem na foto dentro dele. */
    val fixa get() = espaco?.celula != null
    val temFoto get() = uri.isNotEmpty()

    /** Vídeo e texto ficam sempre inteiros em um slide: um é um arquivo por slide, e o outro seria cortado ao passar. */
    val emUmSlide get() = video != null || texto != null
    val formaDoQuadro get() = proporcao ?: (fotoW.toDouble() / fotoH)
}

data class Projeto(val formato: Formato = Formato.F34, val blocos: List<Bloco> = emptyList(), val soltas: List<Solta> = emptyList()) {
    val slides get() = blocos.sumOf { it.slides }
    val larguraTotal get() = slides * LARGURA

    /** Centro da foto solta contado do começo do carrossel. */
    fun centro(s: Solta): Double = inicio(blocos.indexOfFirst { it.id == s.ancora }.coerceAtLeast(0)) * LARGURA + s.x

    /** Leva o centro para a posição pedida, sempre dentro do carrossel, e prende ao bloco que está embaixo. Vídeo e texto nunca passam da largura de um slide. */
    fun posicionar(solta: Solta, cx: Double, cy: Double): Solta {
        if (blocos.isEmpty()) return solta
        val s = if (!solta.emUmSlide) solta else solta.copy(largura = minOf(solta.largura, LARGURA - 2.0 * Layout.borda(solta)))
        val x = if (!s.emUmSlide) cx.coerceIn(0.0, larguraTotal.toDouble()) else {
            val meia = s.largura / 2 + Layout.borda(s)
            val n = (cx / LARGURA).toInt().coerceIn(0, slides - 1) * LARGURA
            if (meia * 2 >= LARGURA) n + LARGURA / 2.0 else cx.coerceIn(n + meia, n + LARGURA - meia)
        }
        var ini = 0
        val b = blocos.firstOrNull { b -> (x < ini + b.slides * LARGURA).also { if (!it) ini += b.slides * LARGURA } }
            ?: blocos.last().also { ini -= it.slides * LARGURA }
        return s.copy(ancora = b.id, x = x - ini, y = cy.coerceIn(0.0, formato.altura.toDouble()))
    }

    /** Troca os blocos e mantém cada foto solta no lugar que faz sentido: junto do bloco dela ou, se ele saiu, onde estava. */
    fun comBlocos(novos: List<Bloco>): Projeto {
        val p = copy(blocos = novos)
        if (novos.isEmpty()) return p.copy(soltas = emptyList())
        // a grade é do slide: se ele sai, ela sai junto
        return p.copy(soltas = soltas.filter { s -> !s.fixa || novos.any { it.id == s.ancora } }.map { s -> p.posicionar(s, if (novos.any { it.id == s.ancora }) p.centro(s) else centro(s), s.y) })
    }

    /** Põe em todos os slides o material e a cor do bloco [i]. O desenho de cada um continua como está. */
    fun fundoEmTodos(i: Int): Projeto { val m = blocos[i]; return copy(blocos = blocos.map { it.copy(papel = m.papel, cor = m.cor, tom = m.tom) }) }

    /** Há outro slide à vista com material ou cor diferente do bloco [i]. */
    fun fundoDiferente(i: Int): Boolean { val m = blocos[i]; return blocos.any { it.mostraFundo && (it.papel != m.papel || it.tingida != m.tingida) } }

    fun comFormato(f: Formato): Projeto = copy(formato = f, soltas = soltas.map { if (it.fixa) it.naCelula(f.altura) else it.copy(y = it.y * f.altura / formato.altura) })

    /** Fotos do carrossel, na ordem em que aparecem, sem repetir e sem os vídeos. */
    fun fotos(): List<String> = (blocos.filter { it.temFoto && it.video == null }.map { it.uri } + soltas.filter { it.temFoto && it.video == null }.map { it.uri }).distinct()

    /** Depois de mudar tamanho, borda ou arquivo, devolve o vídeo ou o texto para dentro de um slide. Fotos passam como estão. */
    fun encaixar(s: Solta): Solta = if (!s.emUmSlide) s else posicionar(s, centro(s), s.y)

    fun trocar(s: Solta) = copy(soltas = soltas.map { if (it.id == s.id) s else it })

    /** Área que uma foto por cima ocupa, com a borda. */
    private fun area(s: Solta) = Layout.caixa(s, Layout.quadro(this, s), Layout.borda(s))

    /**
     * Passa a foto por cima [id] para a [frente] ou para trás da próxima que encosta nela, para cada toque mudar algo na tela.
     * Nulo quando não há nenhuma nessa direção.
     */
    fun mudarCamada(id: Long, frente: Boolean): Projeto? {
        val i = soltas.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return null
        val a = area(soltas[i])
        fun encosta(s: Solta) = area(s).let { it.x < a.x + a.w && a.x < it.x + it.w && it.y < a.y + a.h && a.y < it.y + it.h }
        val j = (if (frente) i + 1..soltas.lastIndex else i - 1 downTo 0).firstOrNull { encosta(soltas[it]) } ?: return null
        return copy(soltas = soltas.toMutableList().also { it.add(j, it.removeAt(i)) })
    }

    /** O vídeo por cima [id] mudou de lugar: se o slide em que ele parou já tem um com som, é o que chegou que fica mudo. */
    fun umSomSemTirarDe(id: Long?): Projeto = umSom(soltas.firstOrNull { it.id == id && it.video != null }?.let { s -> videosDe(slideDo(s)).firstOrNull { it.video.comSom && it.id != id }?.id })

    /** Slide em que está um vídeo por cima. */
    fun slideDo(s: Solta) = (centro(s) / LARGURA).toInt().coerceIn(0, maxOf(0, slides - 1))

    /** Vídeos do slide [n], de trás para a frente. */
    fun videosDe(n: Int): List<VideoNoSlide> {
        val b = noSlide(n).first
        return listOfNotNull(b.video?.let { VideoNoSlide(b.id, b.uri, b.fotoW, b.fotoH, it) }) +
            soltas.filter { it.video != null && slideDo(it) == n }.map { VideoNoSlide(it.id, it.uri, it.fotoW, it.fotoH, it.video!!) }
    }

    /** Quantos vídeos há em cada slide. */
    fun videosPorSlide() = IntArray(slides) { videosDe(it).size }

    /**
     * Em cada slide, no máximo um vídeo com som: duas falas juntas não se entendem. Fica com o som o [preferido], que
     * é o que a pessoa acabou de ligar, ou o que está mais atrás.
     */
    fun umSom(preferido: Long? = null): Projeto {
        val mudos = (0 until slides).flatMap { n ->
            val l = videosDe(n).filter { it.video.comSom }.map { it.id }
            l - setOfNotNull(l.firstOrNull { it == preferido } ?: l.firstOrNull())
        }.toSet()
        if (mudos.isEmpty()) return this
        return copy(blocos = blocos.map { if (it.id in mudos) it.copy(video = it.video!!.copy(som = false)) else it },
            soltas = soltas.map { if (it.id in mudos) it.copy(video = it.video!!.copy(som = false)) else it })
    }

    /**
     * Slides com vídeo em que uma foto entra vinda do slide anterior. Até o vídeo carregar, o Instagram mostra
     * o meio dele esticado, e nesse instante a foto que atravessa dá um pulo. Testado no aparelho em 25/12/2026.
     */
    fun emendasComVideo(): List<Int> {
        if (formato.story) return emptyList() // um story não desliza colado no outro
        val v = videosPorSlide()
        return (1 until slides).filter { n ->
            val corte = n * LARGURA
            v[n] > 0 && (noSlide(n).let { (b, parte) -> parte > 0 && b.temFoto } ||
                soltas.any { s -> val q = area(s); !s.vaga && q.x < corte && q.x + q.w > corte })
        }
    }

    fun inicio(indice: Int) = blocos.take(indice).sumOf { it.slides }

    /** Bloco que ocupa o slide e a posição do slide dentro dele. */
    fun noSlide(slide: Int): Pair<Bloco, Int> {
        var s = slide
        for (b in blocos) { if (s < b.slides) return b to s; s -= b.slides }
        error("slide $slide fora do carrossel")
    }
}

object Layout {
    const val ZOOM_MAX = 6.0

    /** Faixa em cima e embaixo de um story que o Instagram cobre com o nome da conta e a caixa de resposta. */
    const val RESERVA = 250

    /** Quanto as fichas se afastam das pontas do slide. Só em story, para nenhum texto delas ficar coberto. */
    fun recuo(altura: Int) = if (altura == Formato.F916.altura) RESERVA else 0

    /** O texto [s] entra em uma das faixas que o Instagram cobre no story. */
    fun coberto(p: Projeto, s: Solta): Boolean {
        if (!p.formato.story || s.texto == null) return false
        val q = quadro(p, s)
        return q.y < RESERVA || q.y + q.h > p.formato.altura - RESERVA
    }

    /** Área máxima da foto dentro do bloco, em pixels finais. */
    private fun area(b: Bloco, altura: Int): Ret {
        val w = b.slides * LARGURA
        val r = recuo(altura)
        return when (b.estilo) {
            Estilo.CHEIA -> Ret(0, 0, w, altura)
            Estilo.MOLDURA -> Ret(72, 72, w - 144, altura - 144)
            Estilo.VISOR -> Ret(0, r, w, altura - Cartoes.BARRA_VISOR - 2 * r)
            Estilo.POLAROID -> (if (r > 0) 50 else 120).let { Ret(120, r + it, w - 240, altura - 2 * r - it - (if (r > 0) 270 else 330)) }
            Estilo.TIRA, Estilo.NEGATIVO -> Ret(36, Cartoes.BORDA_TIRA, w - 72, altura - 2 * Cartoes.BORDA_TIRA)
            Estilo.MINIMA -> when (b.lado) {
                Lado.BAIXO -> Ret(72, 72 + r, w - 144, altura - 72 - 250 - 2 * r)
                Lado.TOPO -> Ret(72, 250 + r, w - 144, altura - 72 - 250 - 2 * r)
                Lado.ESQUERDA -> Ret(72 + Cartoes.COLUNA + 40, 72 + r, w - 144 - Cartoes.COLUNA - 40, altura - 144 - 2 * r)
                Lado.DIREITA -> Ret(72, 72 + r, w - 144 - Cartoes.COLUNA - 40, altura - 144 - 2 * r)
            }
        }
    }

    /** Onde a foto aparece. Moldura e Mínima seguem a proporção da foto, então nada é cortado sem zoom. */
    fun quadro(b: Bloco, altura: Int): Ret {
        if (b.liso) return Ret(0, 0, b.slides * LARGURA, altura)
        val a = area(b, altura)
        if (b.estilo != Estilo.MOLDURA && b.estilo != Estilo.MINIMA) return a
        val s = min(a.w.toDouble() / b.fotoW, a.h.toDouble() / b.fotoH)
        val w = Math.round(b.fotoW * s).toInt().coerceIn(1, a.w)
        val h = Math.round(b.fotoH * s).toInt().coerceIn(1, a.h)
        return Ret(a.x + (a.w - w) / 2, a.y + (a.h - h) / 2, w, h)
    }

    fun recorte(b: Bloco, altura: Int): Recorte {
        val q = quadro(b, altura)
        val s = min(b.fotoW.toDouble() / q.w, b.fotoH.toDouble() / q.h) / b.zoom.coerceIn(1.0, ZOOM_MAX)
        val w = q.w * s
        val h = q.h * s
        val x = (b.centroX * b.fotoW - w / 2).coerceIn(0.0, max(0.0, b.fotoW - w))
        val y = (b.centroY * b.fotoH - h / 2).coerceIn(0.0, max(0.0, b.fotoH - h))
        return Recorte(x, y, w, h)
    }

    /** Quantas vezes a foto precisa ser ampliada. Até 1 há pixel de sobra; acima disso ela perde nitidez. */
    fun ampliacao(b: Bloco, altura: Int): Double = quadro(b, altura).w / recorte(b, altura).w

    fun faltaPixel(b: Bloco, altura: Int) = b.temFoto && ampliacao(b, altura) > 1.005

    /** Maior número de slides que a foto preenche no estilo atual sem ampliar. Zero se nem um. */
    fun slidesSemAmpliar(b: Bloco, altura: Int): Int =
        (MAX_SLIDES downTo 1).firstOrNull { !faltaPixel(b.copy(slides = it, zoom = 1.0), altura) } ?: 0

    /** Move ou amplia a foto dentro do quadro e já devolve o centro dentro dos limites. */
    fun mover(b: Bloco, altura: Int, dx: Double, dy: Double, fator: Double = 1.0): Bloco {
        val z = (b.zoom * fator).coerceIn(1.0, ZOOM_MAX)
        val n = b.copy(zoom = z)
        val r0 = recorte(b, altura)
        val r = recorte(n, altura)
        val s = r.w / quadro(n, altura).w
        val cx = (r0.x + r0.w / 2 - dx * s).coerceIn(r.w / 2, max(r.w / 2, b.fotoW - r.w / 2))
        val cy = (r0.y + r0.h / 2 - dy * s).coerceIn(r.h / 2, max(r.h / 2, b.fotoH - r.h / 2))
        return n.copy(centroX = cx / b.fotoW, centroY = cy / b.fotoH)
    }

    const val SOLTA_MIN = 160.0
    const val SOLTA_MAX = 3.0 * LARGURA

    /** Lugar da foto solta em pixels inteiros, contado do começo do carrossel, sem a borda. */
    fun quadro(p: Projeto, s: Solta): Ret {
        val w = Math.round(s.largura).toInt().coerceAtLeast(1)
        val h = Math.round(w / s.formaDoQuadro).toInt().coerceAtLeast(1)
        return Ret(Math.round(p.centro(s) - w / 2.0).toInt(), Math.round(s.y - h / 2.0).toInt(), w, h)
    }

    /** Maior inclinação de uma foto por cima, em graus, para cada lado. */
    const val GIRO_MAX = 15.0

    /** Menor retângulo reto em volta do quadro [q] já girado, com [folga] a mais de cada lado. */
    fun caixa(s: Solta, q: Ret, folga: Int = 0): Ret {
        val w = q.w + 2 * folga; val h = q.h + 2 * folga
        if (s.inclinacao == 0.0) return Ret(q.x - folga, q.y - folga, w, h)
        val a = Math.toRadians(kotlin.math.abs(s.inclinacao)); val c = kotlin.math.cos(a); val k = kotlin.math.sin(a)
        val cx = q.x + q.w / 2.0; val cy = q.y + q.h / 2.0; val mx = (w * c + h * k) / 2; val my = (w * k + h * c) / 2
        val x = kotlin.math.floor(cx - mx).toInt(); val y = kotlin.math.floor(cy - my).toInt()
        return Ret(x, y, kotlin.math.ceil(cx + mx).toInt() - x, kotlin.math.ceil(cy + my).toInt() - y)
    }

    /** Leva uma distância medida na tela para os eixos da foto, que pode estar girada. */
    fun naFoto(s: Solta, dx: Double, dy: Double): Pair<Double, Double> {
        if (s.inclinacao == 0.0) return dx to dy
        val a = Math.toRadians(s.inclinacao); val c = kotlin.math.cos(a); val k = kotlin.math.sin(a)
        return dx * c + dy * k to dy * c - dx * k
    }

    /** Quanto a borda, ou o papel rasgado, passa da foto. */
    fun borda(s: Solta): Int = if (s.comRasgo) Rasgo.margem(s.largura, s.largura / s.formaDoQuadro) else if (s.borda == Borda.SEM) 0 else (minOf(s.largura, s.largura / s.formaDoQuadro) * 0.035).toInt().coerceIn(8, 48)

    fun redimensionar(s: Solta, fator: Double) = if (s.texto != null) Letreiro.redimensionar(s, fator) else s.copy(largura = (s.largura * fator).coerceIn(SOLTA_MIN, SOLTA_MAX))

    /** Parte da foto que aparece no quadro [q]. */
    fun recorte(s: Solta, q: Ret): Recorte {
        if (s.proporcao == null) return Recorte(0.0, 0.0, s.fotoW.toDouble(), s.fotoH.toDouble())
        val e = min(s.fotoW.toDouble() / q.w, s.fotoH.toDouble() / q.h) / s.zoom
        val w = q.w * e; val h = q.h * e
        return Recorte((s.centroX * s.fotoW - w / 2).coerceIn(0.0, max(0.0, s.fotoW - w)), (s.centroY * s.fotoH - h / 2).coerceIn(0.0, max(0.0, s.fotoH - h)), w, h)
    }

    /** Move ou amplia a foto dentro do quadro, sem mexer no quadro. */
    fun enquadrar(s: Solta, q: Ret, dx: Double, dy: Double, fator: Double): Solta {
        val n = s.copy(proporcao = s.formaDoQuadro, zoom = (s.zoom * fator).coerceIn(1.0, ZOOM_MAX))
        val r0 = recorte(s, q); val r = recorte(n, q); val e = r.w / q.w; val (fx, fy) = naFoto(s, dx, dy)
        val cx = (r0.x + r0.w / 2 - fx * e).coerceIn(r.w / 2, max(r.w / 2, s.fotoW - r.w / 2))
        val cy = (r0.y + r0.h / 2 - fy * e).coerceIn(r.h / 2, max(r.h / 2, s.fotoH - r.h / 2))
        return n.copy(centroX = cx / s.fotoW, centroY = cy / s.fotoH)
    }

    fun ampliacao(s: Solta) = s.largura * s.zoom / min(s.fotoW.toDouble(), s.fotoH * s.formaDoQuadro)
    fun faltaPixel(s: Solta) = s.temFoto && ampliacao(s) > 1.005

    /** Prende o centro ao corte, ao meio do slide ou ao meio da altura quando ele passa perto. */
    fun ima(p: Projeto, cx: Double, cy: Double, alcance: Double): Pair<Double, Double> {
        val x = Math.round(cx / (LARGURA / 2.0)) * (LARGURA / 2.0)
        val y = p.formato.altura / 2.0
        return (if (kotlin.math.abs(x - cx) <= alcance) x else cx) to (if (kotlin.math.abs(y - cy) <= alcance) y else cy)
    }

    /** Nome do lugar em que o ímã prendeu o centro na horizontal, para a linha-guia dizer o que está alinhado. */
    fun guia(p: Projeto, x: Double): String {
        val meios = Math.round(x / (LARGURA / 2.0)).toInt()
        return if (meios % 2 != 0) "Meio do slide" else if (meios in 1 until p.slides * 2) "Corte" else "Borda"
    }

    /** Lugares para vários vídeos em um slide, inteiros e sem um cobrir o outro: dois deitados ficam empilhados e o resto, em duas colunas. */
    fun grade(formas: List<Double>, altura: Int): List<Ret> {
        val margem = 48; val vao = 24
        val colunas = if (formas.size == 1 || formas.size == 2 && formas.all { it >= 1 }) 1 else 2; val linhas = (formas.size + colunas - 1) / colunas
        val cw = (LARGURA - 2 * margem - (colunas - 1) * vao) / colunas; val ch = (altura - 2 * margem - (linhas - 1) * vao) / linhas
        return formas.mapIndexed { i, f ->
            val w = min(cw.toDouble(), ch * f).toInt(); val h = (w / f).toInt()
            // sozinho na última linha, fica no meio
            val x = if (colunas == 2 && i == formas.lastIndex && i % 2 == 0) LARGURA / 2 else margem + i % colunas * (cw + vao) + cw / 2
            Ret(x - w / 2, margem + i / colunas * (ch + vao) + (ch - h) / 2, w, h)
        }
    }

    /** Tamanho inicial: confortável sobre um corte e, quando dá, sem ampliar a foto. */
    fun larguraInicial(fotoW: Int, fotoH: Int): Double = min(if (fotoW >= fotoH) 760.0 else 560.0, fotoW.toDouble()).coerceAtLeast(SOLTA_MIN)
}
