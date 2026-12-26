package com.russo.tripti

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import com.russo.tripti.core.PcmDoMp4
import com.russo.tripti.core.Som
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException

/** Som pronto para o MP4: pacotes AAC com o instante de cada um, contado do começo do trecho. */
class SomPronto(val formato: MediaFormat, val pacotes: List<Pacote>) { class Pacote(val us: Long, val dados: ByteArray) }

/**
 * Transforma o som de um vídeo em AAC estéreo ou mono de até 48 kHz, o que o Instagram recebe.
 * Serve para tudo que o celular consegue abrir: MP3, Opus, Vorbis, FLAC, PCM de câmera, AC-3, 5.1 e outros.
 */
object Sonoplasta {
    /** Folga do gravador AAC do Android, em amostras, quando ele não a declara. Medida nos testes. */
    private const val FOLGA = 2048

    /** AAC que já serve passa sem ser recomprimido. */
    fun passaDireto(f: MediaFormat) = f.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC &&
        f.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 2) <= 2 && f.getInteger(MediaFormat.KEY_SAMPLE_RATE, 48000) <= 48000

    private fun leitor(f: MediaFormat): String? = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(f) }.getOrNull()

    /** A trilha de som a usar: a primeira que passa direto ou, sem ela, a primeira que o celular abre. */
    fun trilha(e: MediaExtractor): Int? {
        val l = (0 until e.trackCount).filter { e.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
        return l.firstOrNull { passaDireto(e.getTrackFormat(it)) } ?: l.firstOrNull { leitor(e.getTrackFormat(it)) != null }
    }

    /** O [e] já tem a trilha escolhida selecionada. Nulo quando não há som no trecho, porque ele acaba antes da imagem. */
    fun converter(e: MediaExtractor, f: MediaFormat, inicioUs: Long, fimUs: Long, totalUs: Long, pontas: Som.Pontas, cancelado: () -> Boolean): SomPronto? {
        val pedacos = ArrayList<ShortArray>(); var taxa = 0; var canais = 0
        abrir(e, f, inicioUs, fimUs, cancelado) { t, c, x -> taxa = t; canais = c; pedacos += Som.para16(x) }
        return if (pedacos.isEmpty()) null else comprimir(acabar(pedacos, taxa, canais, fimUs - inicioUs, totalUs, pontas), taxa, canais, cancelado)
    }

    /** Som sem compressão que o Android não reconhece no arquivo, lido pelo próprio app. */
    fun converter(p: PcmDoMp4, inicioUs: Long, fimUs: Long, totalUs: Long, pontas: Som.Pontas, cancelado: () -> Boolean): SomPronto {
        val taxa = Som.taxaDeSaida(p.taxa); val pedacos = ArrayList<ShortArray>()
        val c = Som.Conversor(p.canais, p.taxa, taxa) { pedacos += Som.para16(it) }
        var q = inicioUs * p.taxa / 1_000_000; val fim = fimUs * p.taxa / 1_000_000
        while (q < fim) { if (cancelado()) throw CancellationException(); val n = minOf(fim - q, 65536L).toInt(); c.receber(p.ler(q, n)); q += n }
        c.terminar()
        return comprimir(acabar(pedacos, taxa, c.canaisDeSaida, fimUs - inicioUs, totalUs, pontas), taxa, c.canaisDeSaida, cancelado)
    }

    /** Repete o som até o fim do slide, se for preciso, e suaviza as pontas que foram cortadas no meio. */
    private fun acabar(pedacos: List<ShortArray>, taxa: Int, canais: Int, trechoUs: Long, totalUs: Long, pontas: Som.Pontas): List<ShortArray> =
        repetir(pedacos, taxa, canais, trechoUs, totalUs).also { if (pontas.alguma) Som.suavizar(it, canais, taxa, (totalUs * taxa / 1_000_000).toInt(), pontas) }

    /** O slide pode durar mais que este vídeo, por causa de outro. Aí o som recomeça junto com a imagem. */
    private fun repetir(pedacos: List<ShortArray>, taxa: Int, canais: Int, trechoUs: Long, totalUs: Long): List<ShortArray> {
        if (totalUs <= trechoUs) return pedacos
        val x = ShortArray(pedacos.sumOf { it.size }); var i = 0; for (p in pedacos) { p.copyInto(x, i); i += p.size }
        return listOf(Som.repetir(x, canais, (trechoUs * taxa / 1_000_000).toInt(), (totalUs * taxa / 1_000_000).toInt(), taxa))
    }

    private fun abrir(e: MediaExtractor, f: MediaFormat, inicioUs: Long, fimUs: Long, cancelado: () -> Boolean, entregar: (Int, Int, FloatArray) -> Unit) {
        val c = MediaCodec.createByCodecName(leitor(f) ?: throw IOException("Som em formato desconhecido"))
        try {
            c.configure(f, null, null, 0); c.start()
            e.seekTo(inicioUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val info = MediaCodec.BufferInfo(); var leuTudo = false; var espera = 0
            var conversor: Som.Conversor? = null; var saida = c.outputFormat
            var usados = 0L // quadros de som já aproveitados, na taxa de entrada
            while (true) {
                if (cancelado()) throw CancellationException()
                if (!leuTudo) c.dequeueInputBuffer(5_000).let { i ->
                    if (i >= 0) {
                        val n = e.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); leuTudo = true } else { c.queueInputBuffer(i, 0, n, e.sampleTime, 0); e.advance() }
                    }
                }
                val i = c.dequeueOutputBuffer(info, 5_000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { saida = c.outputFormat; continue }
                if (i < 0) { if (++espera > 2000) throw IOException("O som parou de responder"); continue }
                espera = 0
                val fim = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                if (info.size > 0) {
                    val canais = saida.getInteger(MediaFormat.KEY_CHANNEL_COUNT); val taxa = saida.getInteger(MediaFormat.KEY_SAMPLE_RATE); val novaTaxa = Som.taxaDeSaida(taxa)
                    var x = amostras(c.getOutputBuffer(i)!!, info, saida.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT))
                    var n = x.size / canais
                    // corta o que vem antes do trecho e, se o som começar depois, completa com silêncio
                    val lugar = (info.presentationTimeUs - inicioUs) * taxa / 1_000_000
                    if (usados == 0L && lugar < 0) { val pular = minOf(n.toLong(), -lugar).toInt(); x = x.copyOfRange(pular * canais, x.size); n -= pular }
                    val co = conversor ?: Som.Conversor(canais, taxa, novaTaxa) { p -> entregar(novaTaxa, minOf(canais, 2), p) }.also { conversor = it }
                    val buraco = lugar - usados
                    // no começo vale cada milissegundo, porque o decodificador descarta a folga do arquivo e pula esse tempo; depois, só falhas de verdade
                    if (n > 0 && buraco > (if (usados < taxa / 4) taxa / 500 else taxa / 20)) { val s = minOf(buraco, (fimUs - inicioUs) * taxa / 1_000_000 - usados).coerceAtLeast(0).toInt(); co.receber(FloatArray(s * canais)); usados += s }
                    val cabem = minOf(n.toLong(), (fimUs - inicioUs) * taxa / 1_000_000 - usados).toInt()
                    if (cabem > 0) { co.receber(x, cabem); usados += cabem }
                }
                val passou = info.presentationTimeUs >= fimUs
                c.releaseOutputBuffer(i, false)
                if (fim || passou) break
            }
            conversor?.terminar()
        } finally { runCatching { c.stop() }; c.release() }
    }

    private fun amostras(b: ByteBuffer, info: MediaCodec.BufferInfo, tipo: Int): FloatArray {
        val d = b.duplicate().order(ByteOrder.nativeOrder()); d.position(info.offset); d.limit(info.offset + info.size)
        return when (tipo) {
            AudioFormat.ENCODING_PCM_FLOAT -> d.asFloatBuffer().let { f -> FloatArray(f.remaining()).also(f::get) }
            AudioFormat.ENCODING_PCM_8BIT -> FloatArray(info.size) { ((d.get().toInt() and 255) - 128) / 128f }
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> FloatArray(info.size / 3) { val a = d.get().toInt() and 255; val m = d.get().toInt() and 255; (a or (m shl 8) or (d.get().toInt() shl 16)) / 8388608f }
            AudioFormat.ENCODING_PCM_32BIT -> d.asIntBuffer().let { f -> FloatArray(f.remaining()) { f.get() / 2147483648f } }
            else -> d.asShortBuffer().let { f -> FloatArray(f.remaining()) { f.get() / 32768f } }
        }
    }

    private fun comprimir(pedacos: List<ShortArray>, taxa: Int, canais: Int, cancelado: () -> Boolean): SomPronto {
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            c.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, taxa, canais).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, if (canais == 2) 192_000 else 128_000)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
            val pcm = ByteArrayOutputStream((pedacos.sumOf { it.size } + 2 * FOLGA * canais) * 2).also { o ->
                for (p in pedacos) o.write(ByteBuffer.allocate(p.size * 2).order(ByteOrder.nativeOrder()).also { it.asShortBuffer().put(p) }.array())
                o.write(ByteArray(2 * FOLGA * canais * 2)) // silêncio no fim, para empurrar para fora o que o gravador ainda segura
            }.toByteArray()
            val duracaoUs = pedacos.sumOf { it.size } / canais * 1_000_000L / taxa
            val info = MediaCodec.BufferInfo(); val l = ArrayList<SomPronto.Pacote>(); var formato: MediaFormat? = null
            var lido = 0; var acabou = false; var espera = 0
            while (true) {
                if (cancelado()) throw CancellationException()
                if (!acabou) c.dequeueInputBuffer(5_000).let { i ->
                    if (i >= 0) {
                        val b = c.getInputBuffer(i)!!; val n = minOf(b.capacity(), pcm.size - lido) / (2 * canais) * (2 * canais)
                        b.clear(); b.put(pcm, lido, n)
                        acabou = lido + n >= pcm.size
                        c.queueInputBuffer(i, 0, n, lido / (2L * canais) * 1_000_000 / taxa, if (acabou) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        lido += n
                    }
                }
                val i = c.dequeueOutputBuffer(info, 5_000)
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { formato = c.outputFormat; continue }
                if (i < 0) { if (++espera > 2000) throw IOException("O gravador de som parou de responder"); continue }
                espera = 0
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    val d = ByteArray(info.size); c.getOutputBuffer(i)!!.apply { position(info.offset); get(d) }
                    l += SomPronto.Pacote(info.presentationTimeUs, d)
                }
                val fim = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                c.releaseOutputBuffer(i, false)
                if (fim) break
            }
            // o gravador AAC põe uma folga antes do som, e sem descontá-la a fala chegaria uns 40 ms depois da boca
            val f = formato ?: throw IOException("O gravador de som não respondeu")
            val folga = f.getInteger(MediaFormat.KEY_ENCODER_DELAY, 0).takeIf { it > 0 } ?: FOLGA
            return SomPronto(f, l.mapIndexedNotNull { i, p -> ((i * 1024L - folga) * 1_000_000 / taxa).takeIf { it in 0 until duracaoUs }?.let { SomPronto.Pacote(it, p.dados) } })
        } finally { runCatching { c.stop() }; c.release() }
    }
}
