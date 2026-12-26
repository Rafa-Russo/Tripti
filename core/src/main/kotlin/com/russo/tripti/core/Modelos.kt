package com.russo.tripti.core

/** Foto escolhida para um modelo. */
data class FotoDoModelo(val uri: String, val w: Int, val h: Int, val ficha: Ficha = Ficha(), val cores: List<Int> = emptyList())

/** Lugar para uma foto: centro em slides (1,0 é o primeiro corte), altura de 0 a 1, largura em slides e forma do quadro em 3:4. Em 4:5 o quadro baixa na mesma medida do slide. */
class Vaga(val x: Double, val y: Double, val largura: Double, val forma: Double, val borda: Borda = Borda.SEM, val foto: Int, val centroX: Double = 0.5, val centroY: Double = 0.5, val zoom: Double = 1.0)

/** Parte do fundo: slides vazios ou uma foto em um dos estilos do app. */
class Base(val slides: Int, val foto: Int? = null, val estilo: Estilo = Estilo.CHEIA, val fundo: Tom = Tom.CLARO, val lado: Lado = Lado.BAIXO, val desenho: Desenho? = null)

/** Que cor o fundo usa, tirada das fotos escolhidas. */
enum class Tom { CLARO, ESCURO, MARCANTE, BRANCO, PRETO }

/**
 * Um carrossel já montado, à espera das fotos. Depois de aplicado, é um projeto comum: tudo pode ser movido, trocado ou apagado.
 * Uma mesma foto pode aparecer em mais de um lugar.
 */
class Modelo(val id: String, val nome: String, val explicacao: String, val bases: List<Base>, val vagas: List<Vaga>) {
    val fotos = (bases.mapNotNull { it.foto } + vagas.map { it.foto }).max() + 1
    val slides = bases.sumOf { it.slides }

    fun montar(f: List<FotoDoModelo>, formato: Formato, primeiroId: Long = 1): Projeto {
        require(f.isNotEmpty())
        var id = primeiroId
        fun foto(i: Int) = f[i % f.size] // com menos fotos que lugares, elas se repetem
        val blocos = bases.map { b ->
            val x = foto(b.foto ?: 0)
            val cor = when (b.fundo) { Tom.CLARO -> x.cores.getOrNull(0); Tom.ESCURO -> x.cores.getOrNull(1); Tom.MARCANTE -> x.cores.getOrNull(2); else -> null }
            val papel = if (b.fundo == Tom.PRETO || b.fundo == Tom.ESCURO) Papel.PRETO else Papel.BRANCO
            (if (b.foto == null) Bloco.liso(id++, b.slides, papel, b.desenho) else Bloco(id++, x.uri, x.w, x.h, b.slides, b.estilo, papel, ficha = x.ficha, lado = b.lado)).copy(cor = cor)
        }
        val p = Projeto(formato, blocos)
        return p.copy(soltas = vagas.map { v ->
            val x = foto(v.foto)
            p.posicionar(Solta(id++, x.uri, x.w, x.h, blocos[0].id, 0.0, 0.0, v.largura * LARGURA, v.borda, v.forma * Formato.F34.altura / formato.altura, v.centroX, v.centroY, v.zoom), v.x * LARGURA, v.y * formato.altura)
        })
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
    )
}
