package com.russo.tripti.core

import kotlin.math.abs

/**
 * Nitidez leve para tela, aplicada uma única vez depois da redução e antes do JPEG.
 *
 * Atua só na luminosidade (Rec. 709) para preservar matiz e croma, ignora variações pequenas
 * para não realçar ruído em céu e pele, e limita o ganho de forma suave (mais firme no claro
 * que no escuro) para não criar halo visível em contornos fortes.
 */
object Nitidez {
    /** Alcance do desfoque gaussiano (sigma = 0,75 px). Slides vizinhos leem esta margem para encaixar sem emenda. */
    const val RAIO = 2

    // pesos gaussianos 1D para sigma = 0,75 px (normalizados, soma = 1)
    private const val W0 = 0.5320094f
    private const val W1 = 0.2187714f
    private const val W2 = 0.0152239f

    /** Abaixo desta diferença de luminosidade (de 255) nada muda: áreas lisas e ruído fino ficam intactos. */
    private const val LIMIAR = 3.0f
    private const val GANHO = 0.65f
    /** Teto suave de realce por lado (de 255): halo claro chama mais atenção que escuro. */
    private const val TETO_CLARO = 10.0f
    private const val TETO_ESCURO = 14.0f

    /** Só faz sentido aplicar nitidez quando a foto foi realmente reduzida. */
    fun precisa(recorte: Recorte, w: Int, h: Int): Boolean =
        w > 0 && h > 0 && (recorte.w > w * 1.005 || recorte.h > h * 1.005)

    /**
     * Aplica nitidez aos pixels [pixels] ([w] × [h]) e devolve o recorte [outW] × [outH] a partir de ([x0], [y0]).
     * Pixels transparentes (alfa = 0, como fora de uma foto girada) não entram no desfoque nem mudam.
     */
    fun aplicar(pixels: IntArray, w: Int, h: Int, x0: Int = 0, y0: Int = 0, outW: Int = w, outH: Int = h): IntArray {
        if (outW <= 0 || outH <= 0) return IntArray(0)
        val yMin = maxOf(0, y0 - RAIO)
        val yMax = minOf(h - 1, y0 + outH - 1 + RAIO)
        val xMin = maxOf(0, x0 - RAIO)
        val xMax = minOf(w - 1, x0 + outW - 1 + RAIO)

        val luma = FloatArray(w * h)
        var temAlfa = false
        for (y in yMin..yMax) {
            val base = y * w
            for (x in xMin..xMax) {
                val p = pixels[base + x]
                if (p ushr 24 != 255) temAlfa = true
                val r = p shr 16 and 255
                val g = p shr 8 and 255
                val b = p and 255
                luma[base + x] = 0.2126f * r + 0.7152f * g + 0.0722f * b
            }
        }

        // passo horizontal (5 pontos separáveis), ponderado pelo alfa se houver transparência
        val tmpY = FloatArray(w * h)
        val tmpW = if (temAlfa) FloatArray(w * h) else null
        if (!temAlfa) {
            for (y in yMin..yMax) {
                val base = y * w
                for (x in x0 until x0 + outW) {
                    val xm2 = (x - 2).coerceIn(0, w - 1)
                    val xm1 = (x - 1).coerceIn(0, w - 1)
                    val xp1 = (x + 1).coerceIn(0, w - 1)
                    val xp2 = (x + 2).coerceIn(0, w - 1)
                    tmpY[base + x] = W2 * (luma[base + xm2] + luma[base + xp2]) +
                        W1 * (luma[base + xm1] + luma[base + xp1]) +
                        W0 * luma[base + x]
                }
            }
        } else {
            val tw = tmpW!!
            for (y in yMin..yMax) {
                val base = y * w
                for (x in x0 until x0 + outW) {
                    var sy = 0f; var sw = 0f
                    for (d in -2..2) {
                        val nx = (x + d).coerceIn(0, w - 1)
                        val a = (pixels[base + nx] ushr 24) / 255f
                        if (a > 0f) {
                            val k = peso(d) * a
                            sy += k * luma[base + nx]; sw += k
                        }
                    }
                    tmpY[base + x] = sy; tw[base + x] = sw
                }
            }
        }

        // passo vertical + realce suave só na luminosidade
        val saida = IntArray(outW * outH)
        for (oy in 0 until outH) {
            val y = y0 + oy
            val base = y * w
            val outBase = oy * outW
            val ym2 = (y - 2).coerceIn(0, h - 1) * w
            val ym1 = (y - 1).coerceIn(0, h - 1) * w
            val yp1 = (y + 1).coerceIn(0, h - 1) * w
            val yp2 = (y + 2).coerceIn(0, h - 1) * w
            for (ox in 0 until outW) {
                val x = x0 + ox
                val p = pixels[base + x]
                val a = p ushr 24
                if (a == 0) { saida[outBase + ox] = 0; continue }
                val borrado = if (!temAlfa) {
                    W2 * (tmpY[ym2 + x] + tmpY[yp2 + x]) +
                        W1 * (tmpY[ym1 + x] + tmpY[yp1 + x]) +
                        W0 * tmpY[base + x]
                } else {
                    val tw = tmpW!!
                    val sy = W2 * (tmpY[ym2 + x] + tmpY[yp2 + x]) + W1 * (tmpY[ym1 + x] + tmpY[yp1 + x]) + W0 * tmpY[base + x]
                    val sw = W2 * (tw[ym2 + x] + tw[yp2 + x]) + W1 * (tw[ym1 + x] + tw[yp1 + x]) + W0 * tw[base + x]
                    if (sw > 1e-6f) sy / sw else luma[base + x]
                }
                val diff = luma[base + x] - borrado
                val ad = abs(diff)
                if (ad <= LIMIAR) { saida[outBase + ox] = p; continue }
                val bruto = GANHO * (ad - LIMIAR)
                val teto = if (diff > 0f) TETO_CLARO else TETO_ESCURO
                var delta = (bruto * teto) / (bruto + teto)
                if (diff < 0f) delta = -delta
                if (a < 255) delta *= a / 255f
                val r = p shr 16 and 255
                val g = p shr 8 and 255
                val b = p and 255
                // mantém R-G, G-B e R-B iguais: nenhum canal estoura sozinho nem desloca o matiz
                val menor = minOf(r, g, b)
                val maior = maxOf(r, g, b)
                val d = Math.round(delta.coerceIn(-menor.toFloat(), (255 - maior).toFloat()))
                saida[outBase + ox] = if (d == 0) p else (a shl 24) or ((r + d) shl 16) or ((g + d) shl 8) or (b + d)
            }
        }
        return saida
    }

    private fun peso(d: Int) = when (abs(d)) {
        0 -> W0
        1 -> W1
        else -> W2
    }
}
