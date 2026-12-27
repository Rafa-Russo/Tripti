package com.russo.tripti.core

enum class Fonte(val arquivo: String) {
    VISOR("B612Mono-Bold.ttf"),
    MAO("ReenieBeanie.ttf"),
    FORTE("BarlowCondensed-SemiBold.ttf"),
    MEDIA("BarlowCondensed-Medium.ttf"),
}

/** Superfície de desenho mínima. O app usa o Canvas do Android; os testes usam Java2D no computador. */
interface Pincel {
    fun retangulo(x: Float, y: Float, w: Float, h: Float, cor: Int)
    fun traco(xy: FloatArray, espessura: Float, cor: Int, fechado: Boolean = false)
    fun estampa(pixels: IntArray, w: Int, h: Int, largura: Float, altura: Float)
    fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int)
    fun largura(s: String, fonte: Fonte, tamanho: Float): Float
}

/**
 * Desenho dos estilos, em pixels finais e com origem no canto do bloco.
 *
 * Duas regras valem para qualquer estilo novo:
 * 1. texto pequeno é sempre neutro (branco, preto ou cinza), porque a compressão do Instagram
 *    borra letra pequena colorida;
 * 2. texto fica inteiro em um slide só, para nunca ser cortado ao passar.
 */
object Cartoes {
    const val BARRA_VISOR = 150
    /** Altura da faixa de perfurações e marcações acima e abaixo da foto no estilo Tira 35 mm. */
    const val BORDA_TIRA = 180
    /** Largura das informações quando ficam ao lado da foto, no estilo Mínima. */
    const val COLUNA = 286
    private const val BRANCO = 0xFFFFFFFF.toInt()
    private const val PRETO = 0xFF000000.toInt()

    /** Fundo, desenhado antes da foto. */
    fun fundo(p: Pincel, b: Bloco, altura: Int) {
        val w = (b.slides * LARGURA).toFloat()
        val h = altura.toFloat()
        if (b.liso) {
            p.retangulo(0f, 0f, w, h, b.fundo)
            if (b.papel.textura) Papeis.desenhar(p, b.papel, b.tingida, b.slides, altura)
            b.desenho?.let { Doodles.desenhar(p, it, b, altura) }
            return
        }
        val cheio = b.estilo == Estilo.VISOR || b.estilo == Estilo.CHEIA || b.estilo == Estilo.TIRA || b.estilo == Estilo.NEGATIVO
        p.retangulo(0f, 0f, w, h, if (cheio) PRETO else b.fundo)
        if (!cheio && b.papel.textura) Papeis.desenhar(p, b.papel, b.tingida, b.slides, altura)
        if (b.estilo == Estilo.POLAROID) {
            // o papel da polaroid é sempre branco; o fundo escolhido aparece em volta
            val q = Layout.quadro(b, altura)
            val m = 48f
            val borda = if (b.tingida != null) Cores.misturar(b.fundo, PRETO, 0.12) else when (b.papel) {
                Papel.BRANCO -> 0xFFDDDDDD.toInt()
                Papel.CINZA -> 0xFFBDBDBD.toInt()
                Papel.PRETO -> BRANCO
                else -> Cores.misturar(b.papel.cor, PRETO, 0.14)
            }
            p.retangulo(q.x - m - 2, q.y - m - 2, q.w + 2 * m + 4, q.h + m + 262 + 4, borda)
            p.retangulo(q.x - m, q.y - m, q.w + 2 * m, q.h + m + 262, BRANCO)
        } else if (b.estilo == Estilo.TIRA || b.estilo == Estilo.NEGATIVO) {
            tiraFundo(p, b, altura, negativo = b.estilo == Estilo.NEGATIVO)
        }
    }

    /** Marcas e textos, desenhados depois da foto. */
    fun frente(p: Pincel, b: Bloco, altura: Int) {
        if (b.liso) return
        when (b.estilo) {
            Estilo.VISOR -> visor(p, b, altura)
            Estilo.POLAROID -> polaroid(p, b, altura)
            Estilo.TIRA -> tiraFrente(p, b, altura, negativo = false)
            Estilo.NEGATIVO -> tiraFrente(p, b, altura, negativo = true)
            Estilo.MINIMA -> minima(p, b, altura)
            else -> Unit
        }
    }

    /** Borda de uma foto solta, desenhada antes dela. */
    fun borda(p: Pincel, s: Solta, q: Ret) {
        val m = Layout.borda(s)
        if (m > 0) p.retangulo((q.x - m).toFloat(), (q.y - m).toFloat(), (q.w + 2 * m).toFloat(), (q.h + 2 * m).toFloat(), s.borda.cor)
    }

    private fun visor(p: Pincel, b: Bloco, altura: Int) {
        val q = Layout.quadro(b, altura)
        val m = 64f; val braco = 84f; val e = 5f
        val x1 = q.x + m; val y1 = q.y + m; val x2 = q.x + q.w - m; val y2 = q.y + q.h - m
        fun marca(x: Float, y: Float, w: Float, h: Float) {
            p.retangulo(x - 1.5f, y - 1.5f, w + 3, h + 3, 0x55000000) // contorno para ler sobre céu claro
            p.retangulo(x, y, w, h, BRANCO)
        }
        for ((cx, dx) in listOf(x1 to 1, x2 to -1)) for ((cy, dy) in listOf(y1 to 1, y2 to -1)) {
            marca(if (dx > 0) cx else cx - braco, if (dy > 0) cy else cy - e, braco, e)
            marca(if (dx > 0) cx else cx - e, if (dy > 0) cy else cy - braco, e, braco)
        }
        // barra de leitura, como a do visor de uma câmera: velocidade, abertura, régua e ISO
        val meio = altura - BARRA_VISOR / 2f
        val f = b.ficha
        val partes = listOfNotNull(f.velocidade, f.abertura?.uppercase(), f.focal).filter { it.isNotBlank() }
        val iso = f.iso?.takeIf { it.isNotBlank() }
        val m2 = 64f
        val larg = LARGURA - 2 * m2
        val regua = if (f.compensacao != null) 250f else 0f
        var tam = 40f
        fun total(t: Float) = (partes + listOfNotNull(iso)).sumOf { p.largura(it, Fonte.VISOR, t).toDouble() }.toFloat()
        val itens = partes.size + (if (iso != null) 1 else 0) + (if (regua > 0) 1 else 0)
        if (itens == 0) return
        while (tam > 20f && total(tam) + regua + 34f * (itens - 1) > larg) tam -= 1f
        val vao = if (itens > 1) ((larg - total(tam) - regua) / (itens - 1)) else 0f
        val base = meio + tam * 0.36f
        var x = m2
        for (s in partes) { p.texto(s, x, base, Fonte.VISOR, tam, BRANCO); x += p.largura(s, Fonte.VISOR, tam) + vao }
        f.compensacao?.let { ev ->
            for (i in -9..9) {
                val inteiro = i % 3 == 0
                val tx = x + regua / 2 + i * (regua - 8) / 18
                p.retangulo(tx - 1.5f, meio - (if (inteiro) 16f else 7f), 3f, if (inteiro) 20f else 11f, BRANCO)
            }
            val px = x + regua / 2 + ev.coerceIn(-3.0, 3.0).toFloat() * (regua - 8) / 6
            for (k in 0 until 9) p.retangulo(px - 1f - k, meio + 12f + k * 1.4f, 2f + 2f * k, 1.6f, BRANCO)
            x += regua + vao
        }
        if (iso != null) p.texto(iso, x, base, Fonte.VISOR, tam, BRANCO)
    }

    private fun polaroid(p: Pincel, b: Bloco, altura: Int) {
        val q = Layout.quadro(b, altura)
        val tinta = 0xFF23252B.toInt()
        val larg = (LARGURA - 2 * 120).toFloat()
        val (a, c) = b.linhas()
        val y = (q.y + q.h).toFloat()
        if (a.isNotEmpty()) cabe(p, a, q.x.toFloat(), y + (if (c.isEmpty()) 150f else 112f), Fonte.MAO, 96f, larg, tinta)
        if (c.isNotEmpty()) cabe(p, c, q.x.toFloat(), y + (if (a.isEmpty()) 150f else 202f), Fonte.MAO, 70f, larg, 0xFF4A4C52.toInt())
    }

    /**
     * Base da tira 35 mm cobrindo o slide inteiro, com 8 perfurações brancas limpas por slide (passo exato de 135 px).
     * Em [negativo], simula a base marrom/âmbar translúcida do filme negativo colorido contra mesa de luz.
     */
    private fun tiraFundo(p: Pincel, b: Bloco, altura: Int, negativo: Boolean) {
        val w = (b.slides * LARGURA).toFloat()
        val h = altura.toFloat()
        if (negativo) {
            // película marrom/âmbar translúcida com luz suave vazando pelas trilhas das perfurações
            val base = 0xFF64391B.toInt()
            val borda = 0xFF4B2811.toInt()
            val luz = 0xFF88552C.toInt()
            p.retangulo(0f, 0f, w, h, base)
            // sombra suave nas bordas superior e inferior da película
            for (i in 0 until 12) {
                val t = (1.0 - i / 12.0).let { it * it }
                val c = Cores.misturar(base, borda, t)
                val y = i * 2f
                p.retangulo(0f, y, w, 2.5f, c)
                p.retangulo(0f, h - y - 2.5f, w, 2.5f, c)
            }
            // halo translúcido suave ao longo das duas trilhas de perfurações
            val centro = 108f
            val raio = 58f
            val passoFaixa = 3f
            var dy = centro - raio
            while (dy < centro + raio) {
                val d = kotlin.math.abs(dy + passoFaixa / 2f - centro) / raio
                val t = ((1.0 - d * d).coerceAtLeast(0.0)).let { it * it }
                val c = Cores.misturar(base, luz, t)
                p.retangulo(0f, dy, w, passoFaixa + 0.5f, c)
                p.retangulo(0f, h - dy - passoFaixa - 0.5f, w, passoFaixa + 0.5f, c)
                dy += passoFaixa
            }
        } else {
            p.retangulo(0f, 0f, w, h, 0xFF161618.toInt())
        }

        // perfurações: 8 por slide (1080 / 8 = 135 px), afastadas 40,5 px das emendas para não partir nenhum furo
        val furo = if (negativo) 0xFFF5F3EE.toInt() else 0xFFF2F2F2.toInt()
        val sombra = if (negativo) 0xFF3E1F0C.toInt() else 0xFF0B0B0D.toInt()
        val brilho = 0xFF935E33.toInt()
        val fw = 54f; val fh = 76f; val passo = 135f
        val yCima = 70f
        val yBaixo = altura - 70f - fh
        fun perfuracao(x: Float, y: Float) {
            if (negativo) {
                // brilho quente na borda cortada da película translúcida
                p.retangulo(x + 7f, y - 3f, fw - 14f, fh + 6f, brilho)
                p.retangulo(x - 3f, y + 7f, fw + 6f, fh - 14f, brilho)
            }
            // cantos suavizados com degraus simétricos de 3 e 8 px, idênticos em Android e Java2D
            p.retangulo(x + 8f, y - 1f, fw - 16f, fh + 2f, sombra)
            p.retangulo(x - 1f, y + 8f, fw + 2f, fh - 16f, sombra)
            p.retangulo(x + 3f, y + 2f, fw - 6f, fh - 4f, sombra)
            p.retangulo(x + 8f, y, fw - 16f, fh, furo)
            p.retangulo(x, y + 8f, fw, fh - 16f, furo)
            p.retangulo(x + 3f, y + 3f, fw - 6f, fh - 6f, furo)
        }
        val total = b.slides * 8
        for (k in 0 until total) {
            val fx = k * passo + (passo - fw) / 2f
            perfuracao(fx, yCima)
            perfuracao(fx, yBaixo)
        }
        // respiro fino em volta da janela do fotograma
        val q = Layout.quadro(b, altura)
        if (negativo) {
            p.retangulo(q.x - 10f, q.y - 10f, q.w + 20f, q.h + 20f, 0xFF4C2A12.toInt())
            p.retangulo(q.x - 2f, q.y - 2f, q.w + 4f, q.h + 4f, 0xFF351B0A.toInt())
        } else {
            p.retangulo(q.x - 2f, q.y - 2f, q.w + 4f, q.h + 4f, 0xFF26262A.toInt())
        }
    }

    /** Numeração sequencial neutra (01A, 02A...) e marcações técnicas discretas, sem marcas de filme ou câmera. */
    private fun tiraFrente(p: Pincel, b: Bloco, altura: Int, negativo: Boolean) {
        // texto pequeno sempre neutro (cinza/branco) para não borrar na compressão do Instagram
        val marca = if (negativo) 0xFFEAEAEA.toInt() else 0xFFB4B4B8.toInt()
        val fraca = if (negativo) 0xFFC6C6C6.toInt() else 0xFF7E7E84.toInt()
        val tam = 22f
        val baseCima = 50f
        val baseBaixo = altura - 28f
        val tracoY = baseBaixo - 9f
        val inicio = b.espaco?.n ?: 0
        for (s in 0 until b.slides) {
            val ox = s * LARGURA.toFloat()
            val num = "%02d".format(inicio + s + 1)
            val letra = "${num}A"
            // faixa superior: 35MM à esquerda, triângulo + 01A no centro, 01 à direita
            p.texto("35MM", ox + 48f, baseCima, Fonte.VISOR, tam, fraca)
            val wA = p.largura(letra, Fonte.VISOR, tam)
            val cx = ox + LARGURA / 2f - wA / 2f
            // setinha triangular desenhada em código à esquerda da numeração
            for (k in 0 until 6) p.retangulo(cx - 22f + k * 2f, baseCima - 13f + k * 0.9f, 2f, 12f - k * 1.8f, marca)
            p.texto(letra, cx, baseCima, Fonte.VISOR, tam, marca)
            val wN = p.largura(num, Fonte.VISOR, tam)
            p.texto(num, ox + LARGURA - 48f - wN, baseCima, Fonte.VISOR, tam, fraca)

            // faixa inferior: número à esquerda, barrinhas de índice ao centro, 01A à direita
            p.texto(num, ox + 48f, baseBaixo, Fonte.VISOR, tam, fraca)
            val bx = ox + LARGURA / 2f - 42f
            for ((dx, bw) in listOf(0f to 16f, 24f to 6f, 38f to 22f, 68f to 6f, 80f to 10f)) {
                p.retangulo(bx + dx, tracoY, bw, 4f, fraca)
            }
            p.texto(letra, ox + LARGURA - 48f - wA, baseBaixo, Fonte.VISOR, tam, marca)
        }
    }

    private class Linha(val texto: String, val fonte: Fonte, val tamanho: Float, val avanco: Float, val cor: Int)

    private fun minima(p: Pincel, b: Bloco, altura: Int) {
        val q = Layout.quadro(b, altura)
        val f = b.ficha
        val tinta = b.tinta; val fraca = b.tintaFraca
        val camera = f.camera.orEmpty(); val lente = f.lente.orEmpty()
        if (b.lado == Lado.TOPO || b.lado == Lado.BAIXO) {
            val l = listOf(
                Linha(camera, Fonte.FORTE, 60f, 54f, tinta), Linha(lente, Fonte.MEDIA, 38f, 54f, fraca), Linha(f.ajustes().joinToString("   "), Fonte.MEDIA, 42f, 54f, tinta),
            ).filter { it.texto.isNotBlank() }
            if (l.isEmpty()) return
            val x = minOf(q.x, LARGURA / 2).toFloat() // alinhado à borda da foto
            var y = if (b.lado == Lado.BAIXO) minOf(q.y + q.h + 92f, altura - 158f) else q.y - 44f - l.drop(1).sumOf { it.avanco.toDouble() }.toFloat()
            for (i in l) { cabe(p, i.texto, x, y, i.fonte, i.tamanho, LARGURA - 72 - x, i.cor); y += i.avanco }
            return
        }
        // ao lado: uma informação por linha, terminando na altura da base da foto
        val larg = COLUNA.toFloat()
        val l = quebrar(p, camera, Fonte.FORTE, 54f, larg).map { Linha(it, Fonte.FORTE, 54f, 54f, tinta) } +
            quebrar(p, lente, Fonte.MEDIA, 34f, larg).map { Linha(it, Fonte.MEDIA, 34f, 40f, fraca) } +
            f.ajustes().mapIndexed { i, t -> Linha(t, Fonte.MEDIA, 42f, if (i == 0) 66f else 50f, tinta) }
        if (l.isEmpty()) return
        val total = l.drop(1).sumOf { it.avanco.toDouble() }.toFloat()
        var y = minOf(maxOf(q.y + q.h - 4f - total, 116f), altura - 60f - total)
        val x = if (b.lado == Lado.ESQUERDA) 72f else (b.slides * LARGURA - 72 - COLUNA).toFloat()
        l.forEachIndexed { i, n -> if (i > 0) y += n.avanco; cabe(p, n.texto, x, y, n.fonte, n.tamanho, larg, n.cor) }
    }

    private fun quebrar(p: Pincel, s: String, f: Fonte, tam: Float, larg: Float): List<String> {
        val linhas = ArrayList<String>()
        for (palavra in s.split(' ').filter { it.isNotBlank() }) {
            val junto = if (linhas.isEmpty()) palavra else linhas.last() + " " + palavra
            if (linhas.isEmpty() || p.largura(junto, f, tam) > larg) linhas += palavra else linhas[linhas.lastIndex] = junto
        }
        return linhas
    }

    /** Escreve reduzindo a letra até caber na largura. */
    private fun cabe(p: Pincel, s: String, x: Float, base: Float, f: Fonte, tam: Float, larg: Float, cor: Int) {
        val w = p.largura(s, f, tam)
        p.texto(s, x, base, f, if (w > larg) tam * larg / w else tam, cor)
    }
}
