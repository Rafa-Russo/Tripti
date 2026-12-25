package com.russo.tripti

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.russo.tripti.core.TabelaDeCor
import java.io.IOException

/**
 * Alguns aparelhos convertem as cores do vídeo com a tabela errada, e o vermelho e a pele mudam de tom perto das fotos.
 * Aqui um quadro é aberto sem passar pela placa de vídeo, convertido com a tabela que o arquivo declara, e comparado com
 * o que a placa entregou. Se outra tabela explicar melhor a diferença, a correção dela vale para o vídeo todo.
 */
object Acerto {
    const val PONTOS = 48
    val NENHUM = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    class Certo(val tabela: TabelaDeCor, val cores: IntArray)

    /** Cores certas do primeiro quadro que o decodificador entrega a partir de [inicioUs]. Fecha o [c] no fim. */
    fun medir(e: MediaExtractor, original: MediaFormat, c: MediaCodec, inicioUs: Long): Certo {
        try {
            val f = MediaFormat(original).apply { setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible) }
            c.configure(f, null, null, 0); c.start()
            e.seekTo(inicioUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val info = MediaCodec.BufferInfo(); var fim = false; var espera = 0
            while (true) {
                if (!fim) c.dequeueInputBuffer(0).let { i ->
                    if (i >= 0) {
                        val n = e.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) { fim = true; c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM) } else { c.queueInputBuffer(i, 0, n, e.sampleTime, 0); e.advance() }
                    }
                }
                val i = c.dequeueOutputBuffer(info, 10_000)
                if (i < 0) { if (++espera > 300) throw IOException("sem quadro"); continue }
                val img = c.getOutputImage(i) ?: throw IOException("sem acesso aos pixels")
                val r = img.cropRect; val (y, u, v) = img.planes
                val saida = c.outputFormat
                // vale o que o arquivo declara: o que o decodificador diz na saída pode já ser o engano
                val tabela = when (original.getInteger(MediaFormat.KEY_COLOR_STANDARD, 0)) {
                    MediaFormat.COLOR_STANDARD_BT2020 -> TabelaDeCor.BT2020
                    MediaFormat.COLOR_STANDARD_BT601_NTSC, MediaFormat.COLOR_STANDARD_BT601_PAL -> TabelaDeCor.BT601
                    MediaFormat.COLOR_STANDARD_BT709 -> TabelaDeCor.BT709
                    else -> if (minOf(r.width(), r.height()) >= 720) TabelaDeCor.BT709 else TabelaDeCor.BT601
                }
                val cheio = saida.getInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED) == MediaFormat.COLOR_RANGE_FULL
                val cores = IntArray(PONTOS * PONTOS) { k ->
                    // mistura os quatro vizinhos, como a placa de vídeo faz, para a comparação não depender de detalhe fino
                    fun b(p: Image.Plane, d: Int): Double {
                        val w = r.width() / d; val h = r.height() / d
                        val fx = ((k % PONTOS + 0.5) / PONTOS * w - 0.5).coerceIn(0.0, w - 1.0); val fy = ((k / PONTOS + 0.5) / PONTOS * h - 0.5).coerceIn(0.0, h - 1.0)
                        val x0 = fx.toInt(); val y0 = fy.toInt(); val x1 = minOf(x0 + 1, w - 1); val y1 = minOf(y0 + 1, h - 1)
                        fun q(x: Int, l: Int) = (p.buffer.get((l + r.top / d) * p.rowStride + (x + r.left / d) * p.pixelStride).toInt() and 255).toDouble()
                        val cima = q(x0, y0) + (q(x1, y0) - q(x0, y0)) * (fx - x0); val baixo = q(x0, y1) + (q(x1, y1) - q(x0, y1)) * (fx - x0)
                        return cima + (baixo - cima) * (fy - y0)
                    }
                    tabela.paraRgb(b(y, 1), b(u, 2), b(v, 2), cheio)
                }
                Log.i("Tripti", "cor do vídeo: arquivo ${original.getInteger(MediaFormat.KEY_COLOR_STANDARD, 0)}, decodificador ${saida.getInteger(MediaFormat.KEY_COLOR_STANDARD, 0)}, vale $tabela")
                return Certo(tabela, cores)
            }
        } finally { runCatching { c.stop() }; c.release() }
    }

    /** Matriz por coluna para o filtro de vídeo. */
    fun escolher(certo: Certo, veio: IntArray): FloatArray {
        val m = certo.tabela.correcao(certo.cores, veio) ?: return NENHUM
        Log.i("Tripti", "o aparelho abriu o vídeo com a tabela de cor errada; corrigindo para ${certo.tabela}")
        return FloatArray(9) { m[it % 3 * 3 + it / 3].toFloat() }
    }
}
