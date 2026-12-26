package com.russo.tripti.core

/** Foto ou vídeo que a pessoa escolheu para um modelo. */
data class FotoDoModelo(val uri: String, val w: Int, val h: Int, val ficha: Ficha = Ficha(), val cores: List<Int> = emptyList(), val video: Video? = null)

/** Lugar para uma foto: centro em slides (1,0 é o primeiro corte), altura de 0 a 1, largura em slides e forma do quadro em 3:4. Em 4:5 o quadro baixa na mesma medida do slide. */
class Vaga(val x: Double, val y: Double, val largura: Double, val forma: Double, val borda: Borda = Borda.SEM, val foto: Int, val centroX: Double = 0.5, val centroY: Double = 0.5, val zoom: Double = 1.0) {
    /** Fica inteira em um slide, então também pode receber um vídeo. */
    val emUmSlide get() = Math.floor(x - largura / 2 + 1e-9) == Math.floor(x + largura / 2 - 1e-9)
}

/** Parte do fundo: slides vazios ou uma foto em um dos estilos do app. */
class Base(val slides: Int, val foto: Int? = null, val estilo: Estilo = Estilo.CHEIA, val fundo: Tom = Tom.CLARO, val lado: Lado = Lado.BAIXO, val desenho: Desenho? = null)

/** Que cor o fundo usa, tirada das fotos escolhidas. */
enum class Tom { CLARO, ESCURO, MARCANTE, BRANCO, PRETO }

/**
 * Um carrossel já montado, à espera das fotos. Depois de aplicado, é um projeto comum: tudo pode ser movido, trocado ou apagado.
 * Uma mesma foto pode aparecer em mais de um lugar.
 */
class Modelo(val id: String, val nome: String, val explicacao: String, val bases: List<Base>, val vagas: List<Vaga>, val videos: Set<Int> = emptySet()) {
    /** Quantos lugares há, contando os de vídeo, que são os números em [videos]. */
    val lugares = (bases.mapNotNull { it.foto } + vagas.map { it.foto }).max() + 1
    val fotos = lugares - videos.size
    val slides = bases.sumOf { it.slides }

    private fun aceitaVideo(i: Int) = videos.isNotEmpty() && bases.none { it.foto == i && it.slides > 1 } && vagas.none { it.foto == i && !it.emUmSlide }

    /**
     * O que vai em cada lugar. Vídeos ocupam os lugares de vídeo e fotos, os de foto, na ordem em que foram escolhidos.
     * O que sobra completa os lugares vagos em que couber. Depois as fotos se repetem; vídeo não, para o slide não pesar.
     * Sem foto nenhuma, o lugar fica nulo.
     */
    fun distribuir(l: List<FotoDoModelo>): List<FotoDoModelo?> {
        val r = arrayOfNulls<FotoDoModelo>(lugares)
        val filmes = ArrayDeque(l.filter { it.video != null }); val fs = l.filter { it.video == null }; var k = 0
        for (i in videos.sorted()) r[i] = filmes.removeFirstOrNull()
        for (i in 0 until lugares) if (i !in videos && k < fs.size) r[i] = fs[k++]
        for (i in 0 until lugares) if (r[i] == null && aceitaVideo(i)) r[i] = filmes.removeFirstOrNull()
        for (i in 0 until lugares) if (r[i] == null && fs.isNotEmpty()) r[i] = fs[k++ % fs.size]
        return r.toList()
    }

    fun montar(f: List<FotoDoModelo>, formato: Formato, primeiroId: Long = 1): Projeto {
        require(f.isNotEmpty())
        var id = primeiroId
        val la = distribuir(f)
        val blocos = bases.map { b ->
            val meu = b.foto?.let { la[it] }; val cores = (meu ?: la.firstOrNull { it != null })?.cores.orEmpty()
            val cor = when (b.fundo) { Tom.CLARO -> cores.getOrNull(0); Tom.ESCURO -> cores.getOrNull(1); Tom.MARCANTE -> cores.getOrNull(2); else -> null }
            val papel = if (b.fundo == Tom.PRETO || b.fundo == Tom.ESCURO) Papel.PRETO else Papel.BRANCO
            (if (meu == null) Bloco.liso(id++, b.slides, papel, b.desenho) else Bloco(id++, meu.uri, meu.w, meu.h, b.slides, b.estilo, papel, ficha = meu.ficha, lado = b.lado, video = meu.video)).copy(cor = cor)
        }
        val p = Projeto(formato, blocos)
        // dois vídeos com fala no mesmo slide não se entendem: fica com som o primeiro que a pessoa escolheu
        return p.copy(soltas = vagas.mapNotNull { v ->
            val x = la[v.foto] ?: return@mapNotNull null
            p.posicionar(Solta(id++, x.uri, x.w, x.h, blocos[0].id, 0.0, 0.0, v.largura * LARGURA, v.borda, v.forma * Formato.F34.altura / formato.altura, v.centroX, v.centroY, v.zoom, x.video), v.x * LARGURA, v.y * formato.altura)
        }).umSom()
    }
}

object Modelos {
    private const val PAISAGEM = 3.0 / 2
    private const val RETRATO = 3.0 / 4

    val todos = listOf(
        Modelo("passeio", "Passeio", "Fotos de tamanhos diferentes que atravessam os cortes", listOf(Base(3, desenho = Desenho.PASSEIO)), listOf(
            Vaga(0.36, 0.60, 0.50, RETRATO, foto = 0), Vaga(1.02, 0.30, 0.64, PAISAGEM, foto = 1), Vaga(1.13, 0.73, 0.46, 1.0, foto = 2),
            Vaga(1.93, 0.52, 0.86, 0.8, foto = 3), Vaga(2.68, 0.33, 0.42, RETRATO, foto = 4), Vaga(2.68, 0.76, 0.42, PAISAGEM, foto = 5),
        )),
        Modelo("contato", "Folha de contato", "Uma sequência inteira, como filme revelado", listOf(Base(3, fundo = Tom.PRETO)),
            (0..2).flatMap { l -> (0..4).map { c -> Vaga(0.32 + c * 0.59, 0.19 + l * 0.31, 0.55, PAISAGEM * 0.96, foto = l * 5 + c) } }),
        Modelo("revista", "Revista", "Uma foto grande que invade o slide seguinte, com detalhes ao lado", listOf(Base(3, fundo = Tom.ESCURO)), listOf(
            Vaga(0.65, 0.5, 1.30, 1.30 * 0.75, foto = 0), Vaga(1.66, 0.27, 0.52, 1.0 * 0.92, foto = 1), Vaga(1.66, 0.735, 0.52, 0.92, foto = 2), Vaga(2.5, 0.5, 0.86, 0.86 * 0.75 / 0.88, foto = 3),
        )),
        Modelo("horizonte", "Horizonte", "Uma faixa larga cruza tudo, com respiro em volta", listOf(Base(3, fundo = Tom.BRANCO)), listOf(
            Vaga(1.5, 0.5, 2.76, 2.76 / 0.52, foto = 0), Vaga(0.30, 0.155, 0.36, PAISAGEM, foto = 1), Vaga(2.0, 0.845, 0.36, PAISAGEM, foto = 2), Vaga(2.70, 0.155, 0.36, PAISAGEM, foto = 3),
        )),
        Modelo("postais", "Postais", "Polaroids com texto, cada uma no tom da própria foto", (0..2).map { Base(1, it, Estilo.POLAROID, Tom.MARCANTE) }, emptyList()),
        Modelo("ficha", "Foto e ficha", "A foto, os detalhes dela de perto e os dados da câmera", listOf(Base(1, 0), Base(1, fundo = Tom.ESCURO), Base(1, 0, Estilo.MINIMA, Tom.CLARO)), listOf(
            Vaga(1.5, 0.265, 0.84, 0.84 * 0.75 / 0.445, foto = 0, centroX = 0.5, centroY = 0.42, zoom = 2.2), Vaga(1.5, 0.735, 0.84, 0.84 * 0.75 / 0.445, foto = 0, centroX = 0.38, centroY = 0.8, zoom = 2.2),
        )),
        // Com vídeo. Nenhuma foto entra pela esquerda em um slide de vídeo: o Instagram dá um pulo nessa emenda.
        Modelo("bastidores", "Bastidores", "A foto pronta, o vídeo de como ela foi feita e os detalhes", listOf(Base(1, 1), Base(2)), listOf(
            Vaga(1.41, 0.5, 0.66, 9.0 / 16, foto = 0), Vaga(2.35, 0.2725, 1.14, 1.14 * 0.75 / 0.425, foto = 2),
            Vaga(2.015, 0.7275, 0.47, 0.47 * 0.75 / 0.425, foto = 3), Vaga(2.605, 0.7275, 0.63, 0.63 * 0.75 / 0.425, foto = 4),
        ), videos = setOf(0)),
        Modelo("cinema", "Cinema", "Um vídeo deitado abre, e as fotos seguem em tela larga", listOf(Base(3, fundo = Tom.PRETO)), listOf(
            Vaga(0.5, 0.291, 0.92, 16.0 / 9, foto = 0), Vaga(0.5, 0.709, 0.92, 16.0 / 9, foto = 1),
            Vaga(2.0, 0.347, 1.92, 1.92 * 0.75 / 0.5, foto = 2), Vaga(1.51, 0.765, 0.94, 0.94 * 0.75 / 0.276, foto = 3), Vaga(2.49, 0.765, 0.94, 0.94 * 0.75 / 0.276, foto = 4),
        ), videos = setOf(0)),
        Modelo("cenas", "Quatro cenas", "Quatro vídeos tocando juntos e, depois, as fotos", listOf(Base(3)), listOf(
            Vaga(0.265, 0.265, 0.45, 0.45 * 0.75 / 0.45, foto = 0), Vaga(0.735, 0.265, 0.45, 0.45 * 0.75 / 0.45, foto = 1), Vaga(0.265, 0.735, 0.45, 0.45 * 0.75 / 0.45, foto = 2), Vaga(0.735, 0.735, 0.45, 0.45 * 0.75 / 0.45, foto = 3),
            Vaga(1.60, 0.5, 1.12, 1.12 * 0.75 / 0.92, foto = 4), Vaga(2.57, 0.265, 0.76, 0.76 * 0.75 / 0.45, foto = 5), Vaga(2.57, 0.735, 0.76, 0.76 * 0.75 / 0.45, foto = 6),
        ), videos = setOf(0, 1, 2, 3)),
    )
}
