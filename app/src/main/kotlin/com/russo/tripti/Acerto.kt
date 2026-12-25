package com.russo.tripti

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
                val tabela = when (saida.getInteger(MediaFormat.KEY_COLOR_STANDARD, 0)) {
                    MediaFormat.COLOR_STANDARD_BT2020 -> TabelaDeCor.BT2020
                    MediaFormat.COLOR_STANDARD_BT601_NTSC, MediaFormat.COLOR_STANDARD_BT601_PAL -> TabelaDeCor.BT601
                    MediaFormat.COLOR_STANDARD_BT709 -> TabelaDeCor.BT709
                    else -> if (minOf(r.width(), r.height()) >= 720) TabelaDeCor.BT709 else TabelaDeCor.BT601
                }
                val cheio = saida.getInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED) == MediaFormat.COLOR_RANGE_FULL
                val cores = IntArray(PONTOS * PONTOS) { k ->
                    val px = r.left + ((k % PONTOS + 0.5) / PONTOS * r.width()).toInt(); val py = r.top + ((k / PONTOS + 0.5) / PONTOS * r.height()).toInt()
                    fun b(p: android.media.Image.Plane, x: Int, l: Int) = p.buffer.get(l * p.rowStride + x * p.pixelStride).toInt() and 255
                    tabela.paraRgb(b(y, px, py), b(u, px / 2, py / 2), b(v, px / 2, py / 2), cheio)
                }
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
