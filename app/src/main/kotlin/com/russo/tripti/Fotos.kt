package com.russo.tripti

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.LruCache
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.Cores
import com.russo.tripti.core.DadosDaFoto
import com.russo.tripti.core.Exif
import com.russo.tripti.core.Ficha
import com.russo.tripti.core.FonteDePixels
import com.russo.tripti.core.Nomes
import com.russo.tripti.core.Video
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

private val SRGB: ColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)

/** Abre as fotos. A tela usa uma cópia leve em memória; a exportação sempre volta ao arquivo original. */
class Fotos(private val cr: ContentResolver, private val filmador: Filmador, private val aoMudar: () -> Unit) {
    private val fila = Executors.newFixedThreadPool(2)
    private val principal = Handler(Looper.getMainLooper())
    private val pedidas = HashSet<String>()
    private val perdidas = HashSet<String>()
    private val minis = object : LruCache<String, Bitmap>(48 * 1024) {
        override fun sizeOf(k: String, v: Bitmap) = v.allocationByteCount / 1024
    }
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 3).toInt()) {
        override fun sizeOf(k: String, v: Bitmap) = v.allocationByteCount / 1024
    }

    fun falhou(uri: String) = uri in perdidas

    /** Prévia já na posição correta. Se ainda não abriu, pede a leitura e devolve nulo. Só na thread da tela. */
    fun previa(uri: String): Bitmap? = cache.get(uri) ?: pedir(uri, LADO_PREVIA) { cache.put(uri, it) }

    /**
     * Cópia pequena para o filme embaixo da tela e para as capas dos projetos. Fica guardada à parte: se dividisse o espaço com as prévias,
     * muitas fotos expulsariam umas às outras e o app ficaria relendo tudo sem parar.
     */
    fun miniatura(uri: String): Bitmap? = minis.get(uri) ?: pedir(uri, LADO_MINI) { minis.put(uri, it) }

    private fun pedir(uri: String, lado: Int, guardar: (Bitmap) -> Unit): Bitmap? {
        val chave = "$lado $uri"
        if (uri in perdidas || !pedidas.add(chave)) return null
        fila.execute {
            val b = try { decodificar(uri, lado) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }
            principal.post {
                pedidas -= chave
                if (b != null) guardar(b) else perdidas += uri
                aoMudar()
            }
        }
        return null
    }

    private val paletas = HashMap<String, List<Int>>()

    /** Cores de fundo tiradas da foto. Nulo enquanto calcula; quando fica pronto, chama [aoTerCores]. Só na thread da tela. */
    fun cores(uri: String): List<Int>? {
        paletas[uri]?.let { return it }
        if (!pedidas.add("cores $uri")) return null
        fila.execute { val c = paleta(uri); principal.post { pedidas -= "cores $uri"; paletas[uri] = c; aoTerCores() } }
        return null
    }

    var aoTerCores: () -> Unit = {}

    /** Fora da thread da tela. */
    fun paleta(uri: String): List<Int> = try {
        val b = decodificar(uri, 96, naMemoria = true)
        Cores.daFoto(IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }).also { b.recycle() }
    } catch (_: Exception) { emptyList() }

    fun esquecerFalhas() { perdidas.clear(); tiras.snapshot().forEach { (k, l) -> if (l.isEmpty()) tiras.remove(k) } }

    /** Lê tamanho e dados da câmera fora da thread da tela. Fotos que não abrem são contadas à parte. */
    fun importar(uris: List<Uri>, primeiroId: Long, comCores: Boolean = false, pronto: (List<Bloco>, Int, Int, Map<String, List<Int>>) -> Unit) {
        fila.execute {
            var erros = 0; var mudos = 0
            val blocos = uris.mapIndexedNotNull { i, u ->
                try {
                    if (ehVideo(u)) return@mapIndexedNotNull filmador.ler(u.toString()).let { if (it.somPerdido) mudos++; Bloco(primeiroId + i, u.toString(), it.largura, it.altura, video = it.video) }
                    val d = dados(u.toString())
                    val (w, h) = tamanho(u.toString(), d.orientacao)
                    Bloco(primeiroId + i, u.toString(), w, h, ficha = d.ficha)
                } catch (_: Exception) { erros++; null }
            }
            val c = if (comCores) blocos.associate { it.uri to paleta(capa(it.uri, it.video)) } else emptyMap()
            principal.post { paletas += c; pronto(blocos, erros, mudos, c) }
        }
    }

    fun dados(uri: String): DadosDaFoto {
        val ini = inicio(uri)
        if (ehJpeg(ini)) return Exif.ler(ini)
        // HEIC, PNG e WebP: o Android já entrega em pé, então só interessam os dados da câmera
        return try { DadosDaFoto(1, cr.openInputStream(Uri.parse(uri))!!.use { fichaDoSistema(ExifInterface(it)) }) }
        catch (_: Exception) { DadosDaFoto(1, Ficha()) }
    }

    private fun fichaDoSistema(e: ExifInterface): Ficha {
        fun n(t: String) = e.getAttributeDouble(t, 0.0).takeIf { it != 0.0 }
        return Ficha(
            camera = Nomes.camera(e.getAttribute(ExifInterface.TAG_MAKE), e.getAttribute(ExifInterface.TAG_MODEL)),
            focal = n(ExifInterface.TAG_FOCAL_LENGTH)?.let(Nomes::focal),
            abertura = n(ExifInterface.TAG_F_NUMBER)?.let(Nomes::abertura),
            velocidade = n(ExifInterface.TAG_EXPOSURE_TIME)?.let(Nomes::velocidade),
            iso = n(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let(Nomes::iso),
        )
    }

    private fun inicio(uri: String): ByteArray = abrir(uri).use { s ->
        val b = ByteArray(Exif.INICIO)
        var n = 0
        while (n < b.size) { val k = s.read(b, n, b.size - n); if (k < 0) break; n += k }
        b.copyOf(n)
    }

    private fun ehJpeg(b: ByteArray) = b.size > 2 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()

    private fun abrir(uri: String) = cr.openInputStream(Uri.parse(uri)) ?: throw IOException("Foto inacessível")

    private fun tamanho(uri: String, orientacao: Int): Pair<Int, Int> {
        if (ehJpeg(inicio(uri))) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            abrir(uri).use { BitmapFactory.decodeStream(it, null, o) }
            if (o.outWidth <= 0) throw IOException("Formato não reconhecido")
            return if (orientacao >= 5) o.outHeight to o.outWidth else o.outWidth to o.outHeight
        }
        var t = 0 to 0
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, Uri.parse(uri))) { d, info, _ ->
            t = info.size.width to info.size.height
            d.setTargetSampleSize(max(1, max(t.first, t.second) / 64))
        }
        return t
    }

    fun ehVideo(u: Uri) = cr.getType(u)?.startsWith("video/") == true

    private fun decodificar(uri: String, lado: Int, naMemoria: Boolean = false): Bitmap = if (uri.startsWith(QUADRO)) {
        val (ms, u) = uri.removePrefix(QUADRO).split(':', limit = 2)
        comQuadros(u) { it(ms.toLong(), lado, true) }
    } else
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, Uri.parse(uri))) { d, info, _ ->
            if (naMemoria) d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val m = max(info.size.width, info.size.height)
            if (m > lado) { val k = lado.toFloat() / m; d.setTargetSize(max(1, (info.size.width * k).toInt()), max(1, (info.size.height * k).toInt())) }
            d.setTargetColorSpace(SRGB)
        }

    /** Lê quadros parados de um vídeo. O primeiro número é o instante; o segundo, o lado maior da imagem. */
    private fun <T> comQuadros(uri: String, usar: ((Long, Int, Boolean) -> Bitmap) -> T): T {
        // o leitor do Android não desfaz o HDR em todo aparelho, e a imagem parada sairia mais escura que o vídeo
        if (filmador.corDe(uri) != CorDoVideo.SDR) try { return filmador.quadros(uri, usar) } catch (e: Exception) { Log.w("Tripti", "quadro HDR pelo caminho comum", e) }
        val r = MediaMetadataRetriever()
        try {
            cr.openFileDescriptor(Uri.parse(uri), "r")!!.use { r.setDataSource(it.fileDescriptor) }
            fun n(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
            val deitado = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            val w = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH); val h = n(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            return usar { ms, lado, exato ->
                val k = min(1f, lado / max(1, max(w, h)).toFloat())
                val a = max(1, (w * k).toInt()); val b = max(1, (h * k).toInt())
                r.getScaledFrameAtTime(ms * 1000, if (exato) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC, if (deitado) b else a, if (deitado) a else b)
                    ?: throw IOException("Vídeo ilegível")
            }
        } finally { runCatching { r.release() } }
    }

    private val tiras = LruCache<String, List<Bitmap>>(4)

    /** [n] quadros pequenos espalhados pelo vídeo, para a faixa de corte. Nulo enquanto lê e vazio se não abriu. Só na thread da tela. */
    fun tira(uri: String, duracao: Long, n: Int): List<Bitmap>? {
        val chave = "$n $uri"
        tiras.get(chave)?.let { return it }
        if (!pedidas.add("tira $chave")) return null
        fila.execute {
            val l = runCatching { comQuadros(uri) { q -> List(n) { i -> q(duracao * (2 * i + 1) / (2 * n), 200, false) } } }.getOrDefault(emptyList())
            principal.post { pedidas -= "tira $chave"; tiras.put(chave, l); aoMudar() }
        }
        return null
    }

    /** Abre o original para exportar. Quem chama fecha. */
    fun original(uri: String): Original {
        val ini = inicio(uri)
        if (ehJpeg(ini)) {
            @Suppress("DEPRECATION")
            val d = abrir(uri).use { BitmapRegionDecoder.newInstance(it, false) } ?: throw IOException("Foto ilegível")
            return Original(FonteJpeg(d), Exif.ler(ini).orientacao) { d.recycle() }
        }
        val b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, Uri.parse(uri))) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetColorSpace(SRGB)
        }
        return Original(FonteBitmap(b), 1) { b.recycle() }
    }

    fun fechar() = fila.shutdown()

    companion object { private const val LADO_PREVIA = 2048; private const val LADO_MINI = 640
        private const val QUADRO = "quadro:"

        /** Nome da imagem que representa o arquivo: ele mesmo ou, em um vídeo, o quadro em que o trecho começa. */
        fun capa(uri: String, v: Video?) = if (v == null) uri else "$QUADRO${v.inicio}:$uri"
    }
}

class Original(val fonte: FonteDePixels, val orientacao: Int, private val fechar: () -> Unit) : Closeable {
    override fun close() = fechar()
}

private class FonteBitmap(private val b: Bitmap) : FonteDePixels {
    override val largura = b.width
    override val altura = b.height
    override fun linha(y: Int, x0: Int, n: Int, destino: IntArray) = b.getPixels(destino, 0, n, x0, y, n, 1)
}

/**
 * Lê o JPEG em faixas, só na área necessária. Uma foto de 200 MP não precisa caber inteira na memória.
 * Cada faixa é lida com sobra nas bordas, porque o decodificador aproxima a cor no limite da região.
 */
private class FonteJpeg(private val d: BitmapRegionDecoder) : FonteDePixels {
    override val largura = d.width
    override val altura = d.height
    private var faixa: Bitmap? = null
    private var esquerda = 0
    private var topo = 0
    private var de = 0
    private var ate = -1
    private val op = BitmapFactory.Options().apply {
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inPreferredColorSpace = SRGB
    }

    override fun linha(y: Int, x0: Int, n: Int, destino: IntArray) {
        var b = faixa
        if (b == null || y !in de..ate || x0 < esquerda || x0 + n > esquerda + b.width) {
            b?.recycle()
            esquerda = max(0, x0 - SOBRA)
            val direita = min(largura, x0 + n + SOBRA)
            val linhas = max(64, MAX_PIXELS / (direita - esquerda))
            de = y
            ate = min(altura - 1, y + linhas - 1)
            topo = max(0, y - SOBRA)
            b = d.decodeRegion(Rect(esquerda, topo, direita, min(altura, ate + 1 + SOBRA)), op) ?: throw IOException("Foto ilegível")
            faixa = b
        }
        b.getPixels(destino, 0, n, x0 - esquerda, y - topo, n, 1)
    }

    override fun soltar() { faixa?.recycle(); faixa = null; ate = -1 }

    private companion object { const val SOBRA = 16; const val MAX_PIXELS = 25_000_000 }
}
