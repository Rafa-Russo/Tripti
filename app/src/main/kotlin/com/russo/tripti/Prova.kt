package com.russo.tripti

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageFormat
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.hardware.HardwareBuffer
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.TabelaDeCor
import java.io.IOException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Alguns aparelhos trocam a tabela de cor ao gravar ou ao mostrar um vídeo, e o vermelho e a pele mudam de tom.
 * Em vez de confiar, o app grava uma cartela de cores fortes, lê de volta os números gravados e compara. Se houver
 * engano, a correção entra em tudo que for gravado ou tocado. Leva um instante e só se repete quando o Android muda.
 */
class Prova(ctx: Context, private val filmador: Filmador) {
    class Resultado(val aoGravar: FloatArray?, val aoTocar: FloatArray?)

    private val prefs = Preferencias(ctx)
    private var pronto: Resultado? = null

    /** Fora da thread da tela. */
    @Synchronized fun fazer(): Resultado {
        pronto?.let { return it }
        val quem = "$VERSAO ${Build.FINGERPRINT}"
        prefs.prova?.split('\n')?.takeIf { it.size == 3 && it[0] == quem }?.let { l -> return Resultado(ler(l[1]), ler(l[2])).also { pronto = it } }
        return try {
            medir().also { r -> prefs.prova = listOf(quem, escrever(r.aoGravar), escrever(r.aoTocar)).joinToString("\n") }
        } catch (e: Exception) { Log.w("Tripti", "prova de cor não terminou", e); Resultado(null, null) }.also { pronto = it }
    }

    private fun ler(s: String) = s.split(' ').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 9 }?.toFloatArray()
    private fun escrever(m: FloatArray?) = m?.joinToString(" ") ?: "-"
    private fun porColuna(m: DoubleArray?) = m?.let { FloatArray(9) { i -> m[i % 3 * 3 + i / 3].toFloat() } }

    private fun medir(): Resultado {
        val (formato, pacotes) = gravarCartela()
        val gravado = lerPixels(formato, pacotes)
        val gravar = TabelaDeCor.BT709.correcao(CARTELA, gravado)
        val mostrado = lerPelaTela(formato, pacotes)
        val tocar = TabelaDeCor.BT709.correcao(gravado, mostrado)
        fun t(c: IntArray) = c.joinToString(" ") { "%06x".format(it) }
        Log.i("Tripti", "prova de cor: certo ${t(CARTELA)}; gravado ${t(gravado)}${if (gravar != null) " (corrigir)" else ""}; mostrado ${t(mostrado)}${if (tocar != null) " (corrigir)" else ""}")
        return Resultado(porColuna(gravar), porColuna(tocar))
    }

    private fun gravarCartela(): Pair<MediaFormat, List<ByteArray>> {
        val b = Bitmap.createBitmap(LARGURA, ALTURA, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint()
        CARTELA.forEachIndexed { i, cor -> p.color = cor or (255 shl 24); c.drawRect(i % 2 * LARGURA / 2f, i / 2 * ALTURA / 4f, (i % 2 + 1) * LARGURA / 2f, (i / 2 + 1) * ALTURA / 4f, p) }
        val g = filmador.gravador(ALTURA, 30.0); var entrada: Surface? = null
        try {
            val s = g.createInputSurface().also { entrada = it }
            g.start()
            val v = Vidro(s)
            try { for (n in 0 until 4) { v.imagem(b); v.entregar(n * 33_333_333L) }; g.signalEndOfInputStream() } finally { v.close() }
            val info = MediaCodec.BufferInfo(); val l = ArrayList<ByteArray>(); var f: MediaFormat? = null; var espera = 0
            while (true) {
                val i = g.dequeueOutputBuffer(info, 10_000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { f = g.outputFormat; continue }
                if (i < 0) { if (++espera > 500) throw IOException("gravação"); continue }
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) l += ByteArray(info.size).also { d -> g.getOutputBuffer(i)!!.apply { position(info.offset); get(d) } }
                g.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            return f!! to l
        } finally { runCatching { g.stop() }; g.release(); entrada?.release(); b.recycle() }
    }

    /** Abre a cartela e chama [aoSair] com o primeiro quadro. */
    private fun abrir(formato: MediaFormat, pacotes: List<ByteArray>, saida: Surface?, aoSair: (MediaCodec, Int) -> Unit) {
        val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, LARGURA, ALTURA).apply {
            for (k in listOf("csd-0", "csd-1")) formato.getByteBuffer(k)?.let { setByteBuffer(k, it.duplicate()) }
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709); setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED); setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            if (saida == null) setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        }
        val c = filmador.leitor(f)
        try {
            c.configure(f, saida, null, 0); c.start()
            val info = MediaCodec.BufferInfo(); var n = 0; var espera = 0
            while (true) {
                if (n <= pacotes.size) c.dequeueInputBuffer(0).let { i ->
                    if (i >= 0) {
                        if (n == pacotes.size) c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        else { c.getInputBuffer(i)!!.put(pacotes[n]); c.queueInputBuffer(i, 0, pacotes[n].size, n * 33_333L, 0) }
                        n++
                    }
                }
                val i = c.dequeueOutputBuffer(info, 10_000)
                if (i < 0) { if (++espera > 500) throw IOException("leitura"); continue }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 && info.size == 0) throw IOException("cartela vazia")
                aoSair(c, i); return
            }
        } finally { runCatching { c.stop() }; c.release() }
    }

    private fun lerPixels(formato: MediaFormat, pacotes: List<ByteArray>): IntArray {
        val r = IntArray(CARTELA.size)
        abrir(formato, pacotes, null) { c, i ->
            val img = c.getOutputImage(i) ?: throw IOException("sem pixels")
            // a imagem precisa ser devolvida mesmo se algo falhar, senão o decodificador não consegue fechar
            try {
                if (img.format != ImageFormat.YUV_420_888) throw IOException("sem pixels")
                for (k in r.indices) {
                    // média de um pedaço do meio de cada cor
                    val s = DoubleArray(3)
                    for (q in 0..2) {
                        val d = if (q == 0) 1 else 2; val p = img.planes[q]
                        val x = (img.cropRect.left + (k % 2 * 2 + 1) * LARGURA / 4) / d; val y = (img.cropRect.top + (k / 2 * 2 + 1) * ALTURA / 8) / d
                        for (a in -8..8) for (b in -8..8) s[q] += (p.buffer.get((y + a) * p.rowStride + (x + b) * p.pixelStride).toInt() and 255) / 289.0
                    }
                    r[k] = TabelaDeCor.BT709.paraRgb(s[0], s[1], s[2], c.getOutputFormat(i).getInteger(MediaFormat.KEY_COLOR_RANGE, 0) == MediaFormat.COLOR_RANGE_FULL)
                }
            } finally { img.close(); c.releaseOutputBuffer(i, false) }
        }
        return r
    }

    private fun lerPelaTela(formato: MediaFormat, pacotes: List<ByteArray>): IntArray {
        val leitor = ImageReader.newInstance(16, 16, PixelFormat.RGBA_8888, 2, HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE)
        val avisos = HandlerThread("prova").apply { start() }
        try {
            val v = Vidro(leitor.surface)
            try {
                val chegou = Semaphore(0)
                val t = SurfaceTexture(v.textura).apply { setOnFrameAvailableListener({ chegou.release() }, Handler(avisos.looper)) }
                val s = Surface(t)
                try {
                    val r = IntArray(CARTELA.size)
                    abrir(formato, pacotes, s) { c, i ->
                        c.releaseOutputBuffer(i, true)
                        if (!chegou.tryAcquire(5, TimeUnit.SECONDS)) throw IOException("quadro")
                        t.updateTexImage()
                        val g = v.amostra(t, 16)
                        for (k in r.indices) r[k] = g[(k / 2 * 4 + 2) * 16 + k % 2 * 8 + 4]
                    }
                    return r
                } finally { s.release(); t.release() }
            } finally { v.close() }
        } finally { leitor.close(); avisos.quit() }
    }

    private companion object {
        const val VERSAO = 1
        const val ALTURA = 1440
        val CARTELA = intArrayOf(0xC81E1E, 0x28A03C, 0x283CBE, 0xE0AC8A, 0xD2B428, 0xAA328C, 0x808080, 0x28AAAA)
    }
}
