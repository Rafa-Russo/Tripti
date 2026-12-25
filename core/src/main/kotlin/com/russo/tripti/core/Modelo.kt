package com.russo.tripti.core

import kotlin.math.max
import kotlin.math.min

/** Todo slide sai com 1080 px de largura, o máximo que o Instagram mantém no feed. */
const val LARGURA = 1080
const val MAX_SLIDES = 20

enum class Formato(val altura: Int, val rotulo: String) { F34(1440, "3:4"), F45(1350, "4:5") }

enum class Estilo(val rotulo: String, val temFicha: Boolean) {
    CHEIA("Cheia", false),
    MOLDURA("Moldura", false),
    VISOR("Visor", true),
    POLAROID("Polaroid", true),
    MINIMA("Mínima", true),
}

enum class Papel(val cor: Int, val tinta: Int, val tintaFraca: Int, val rotulo: String) {
    BRANCO(0xFFFFFFFF.toInt(), 0xFF161616.toInt(), 0xFF6A6A6A.toInt(), "Branco"),
    PRETO(0xFF000000.toInt(), 0xFFF2F2F2.toInt(), 0xFFAAAAAA.toInt(), "Preto"),
    CINZA(0xFFD9D9D9.toInt(), 0xFF161616.toInt(), 0xFF555555.toInt(), "Cinza"),
}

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
    fun vazia() = ajustes().isEmpty() && camera.isNullOrBlank() && lente.isNullOrBlank()
}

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
)

data class Projeto(val formato: Formato = Formato.F34, val blocos: List<Bloco> = emptyList()) {
    val slides get() = blocos.sumOf { it.slides }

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

    /** Área máxima da foto dentro do bloco, em pixels finais. */
    private fun area(b: Bloco, altura: Int): Ret {
        val w = b.slides * LARGURA
        return when (b.estilo) {
            Estilo.CHEIA -> Ret(0, 0, w, altura)
            Estilo.MOLDURA -> Ret(72, 72, w - 144, altura - 144)
            Estilo.VISOR -> Ret(0, 0, w, altura - Cartoes.BARRA_VISOR)
            Estilo.POLAROID -> Ret(120, 120, w - 240, altura - 120 - 330)
            Estilo.MINIMA -> Ret(72, 72, w - 144, altura - 72 - 250)
        }
    }

    /** Onde a foto aparece. Moldura e Mínima seguem a proporção da foto, então nada é cortado sem zoom. */
    fun quadro(b: Bloco, altura: Int): Ret {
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

    fun faltaPixel(b: Bloco, altura: Int) = ampliacao(b, altura) > 1.005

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
}
