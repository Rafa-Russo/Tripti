package com.russo.tripti.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Textura procedural de película fotográfica 35 mm em ladrilhos periódicos de 270 px de largura.
 * 270 divide exatamente 1080 (4 ladrilhos por slide, 2 perfurações por ladrilho = 8 por slide),
 * garantindo emenda invisível entre slides, cantos arredondados suaves (SDF) e brilho de acetato.
 */
object Pelicula {
    private const val W = 270
    private const val PASSO = 135f
    private const val FW = 54f
    private const val FH = 76f
    private const val RAIO = 12f

    private val cache = HashMap<Pair<Int, Boolean>, IntArray>()

    internal fun desenhar(p: Pincel, altura: Int, slides: Int, negativo: Boolean) {
        val px = synchronized(cache) { cache.getOrPut(altura to negativo) { gerar(altura, negativo) } }
        p.estampa(px, W, altura, slides * LARGURA.toFloat(), altura.toFloat())
    }

    private fun gerar(altura: Int, negativo: Boolean): IntArray {
        val px = IntArray(W * altura)
        val yCima = 108f
        val yBaixo = altura - 108f
        val hw = FW / 2f - RAIO
        val hh = FH / 2f - RAIO
        val bordaFoto = Cartoes.BORDA_TIRA.toFloat()

        // micro-estrias longitudinais de enrolamento da película (uma por linha y)
        val estria = FloatArray(altura) { y ->
            (sin(y * 0.37) * 0.45 + sin(y * 1.13 + 1.2) * 0.35 + cos(y * 2.41 + 0.4) * 0.20).toFloat()
        }

        for (y in 0 until altura) {
            val yf = y + 0.5f
            val dyCima = yf - yCima
            val dyBaixo = yf - yBaixo
            val dyFuro = if (abs(dyCima) < abs(dyBaixo)) dyCima else dyBaixo
            val distBorda = minOf(yf, altura - yf)
            val distJanela = minOf(abs(yf - bordaFoto), abs(yf - (altura - bordaFoto)))
            val naTrilha = yf < bordaFoto || yf > altura - bordaFoto

            // perfil vertical de translucidez: mais luminoso nas trilhas de perfuração, mais denso nas bordas e na janela
            val luzTrilha = exp(-(dyFuro * dyFuro) / (2f * 52f * 52f))
            val sombraBorda = (1f - (distBorda / 20f).coerceIn(0f, 1f)).let { it * it }
            val sombraJanela = if (naTrilha) (1f - (distJanela / 16f).coerceIn(0f, 1f)).let { it * it } else 0f
            // brilho longitudinal bem sutil ao longo da faixa de acetato (sem manchas verticais repetidas)
            val brilhoFita = exp(-((abs(dyFuro) - 34f) * (abs(dyFuro) - 34f)) / (2f * 14f * 14f))
            val linha = estria[y]

            for (x in 0 until W) {
                val xf = x + 0.5f
                val ang = (2.0 * PI * xf / W).toFloat()
                // variação orgânica muito sutil de densidade da emulsão, periódica em W = 270
                val onda = sin(ang + yf * 0.004f) * 0.5f + cos(ang * 2f - yf * 0.007f) * 0.3f + sin(ang * 3f + yf * 0.002f) * 0.2f
                val grao = hash(x, y)

                var r: Float
                var g: Float
                var b: Float
                if (negativo) {
                    // máscara âmbar-marrom translúcida C-41 real (marrom-alaranjado rico contra luz, mogno nas bordas)
                    val t = (0.48f + 0.34f * luzTrilha - 0.28f * sombraBorda - 0.26f * sombraJanela + 0.025f * onda).coerceIn(0f, 1f)
                    r = 86f + 86f * t + 10f * brilhoFita + 2.2f * linha + 3.4f * grao
                    g = 31f + 45f * t + 6.5f * brilhoFita + 1.2f * linha + 2.2f * grao
                    b = 9f + 16f * t + 3.5f * brilhoFita + 0.6f * linha + 1.3f * grao
                } else {
                    // película escura P&B/cinema com leve acetinado longitudinal e micro-grão discreto
                    val v = 21f + 7f * luzTrilha - 5f * sombraBorda + 4.5f * brilhoFita + 0.6f * onda + 0.8f * linha + 1.8f * grao
                    r = v
                    g = v
                    b = v + 1.8f
                }

                // distância com sinal (SDF) para a perfuração mais próxima (centros em x = 67,5 e 202,5)
                val lx = (xf % PASSO) - PASSO / 2f
                val qx = abs(lx) - hw
                val qy = abs(dyFuro) - hh
                val sdf = hypot(max(qx, 0f), max(qy, 0f)) + minOf(max(qx, qy), 0f) - RAIO

                if (sdf < 4.0f) {
                    // reflexo bem fino na quina cortada da película (folha fina, sem relevo metálico)
                    val dir = ((-lx - dyFuro) / 60f).coerceIn(-0.4f, 1.0f)
                    if (sdf > 1.0f) {
                        val halo = (1f - (sdf - 1.0f) / 3.0f).coerceIn(0f, 1f).let { it * it }
                        val forca = halo * (0.4f + 0.6f * ((dir + 0.4f) / 1.4f))
                        if (negativo) {
                            r += 16f * forca; g += 11f * forca; b += 6f * forca
                        } else {
                            r += 14f * forca; g += 14f * forca; b += 16f * forca
                        }
                    }
                    // parede fina do corte da perfuração
                    if (sdf in -0.5f..1.4f) {
                        val parede = exp(-((sdf - 0.45f) * (sdf - 0.45f)) / (2f * 0.55f * 0.55f))
                        val esc = if (negativo) 0.45f else 0.45f
                        r *= 1f - (1f - esc) * parede
                        g *= 1f - (1f - esc) * parede
                        b *= 1f - (1f - esc) * parede
                    }
                    // interior branco limpo da perfuração (mesa de luz, sem textura/material) com anti-aliasing suave
                    if (sdf < 0.6f) {
                        val dentro = ((0.6f - sdf) / 1.2f).coerceIn(0f, 1f)
                        val fr = if (negativo) 246f else 244f
                        val fg = if (negativo) 244f else 244f
                        val fb = if (negativo) 240f else 244f
                        r += (fr - r) * dentro
                        g += (fg - g) * dentro
                        b += (fb - b) * dentro
                    }
                }

                px[y * W + x] = (255 shl 24) or
                    (r.toInt().coerceIn(0, 255) shl 16) or
                    (g.toInt().coerceIn(0, 255) shl 8) or
                    b.toInt().coerceIn(0, 255)
            }
        }
        return px
    }

    /** Ruído determinístico em [-1, 1] para micro-grão de emulsão. */
    private fun hash(x: Int, y: Int): Float {
        var n = x * 374761393 + y * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)) and 0xFFFF) / 32767.5f - 1f
    }
}
