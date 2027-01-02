package com.russo.tripti

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.russo.tripti.core.Instagram
import com.russo.tripti.core.Jpeg
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Montador
import com.russo.tripti.core.Projeto
import java.io.BufferedOutputStream
import java.io.FileDescriptor
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CancellationException

/** Monta e salva os slides, um por vez, direto dos arquivos originais. */
object Exportador {
    const val PASTA = "Tripti"

    /** Exporta os slides [quais] e devolve os endereços na ordem deles. Se algo falhar, apaga o que já tinha salvo. */
    fun exportar(ctx: Context, fotos: Fotos, filmador: Filmador, projeto: Projeto, quais: List<Int>, cancelado: () -> Boolean, progresso: (slide: Int, de: Int, parte: Float?) -> Unit): List<Uri> {
        val cr = ctx.contentResolver
        val p = projeto.umSom()
        val altura = p.formato.altura
        val total = quais.size
        val prefixo = if (p.formato.story) "tripti-story-" else "tripti-"
        val nome = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val agora = System.currentTimeMillis()
        val salvos = arrayOfNulls<Uri>(total)
        // sozinho, o arquivo leva o número que o slide tem no carrossel
        fun numero(k: Int) = if (total == 1) quais[0] + 1 else k + 1
        val tela = TelaAndroid(ctx.assets, altura)
        val px = IntArray(LARGURA * altura)
        val abertas = HashMap<String, Original>()
        try {
            // do último para o primeiro: a galeria mostra o mais novo antes, então o slide 1 aparece primeiro
            for (k in total - 1 downTo 0) {
                val n = quais[k]
                if (cancelado()) throw CancellationException()
                val comVideo = Montador.temVideo(p, n)
                progresso(total - k, total, if (comVideo) 0f else null)
                // fotos que o slide anterior já tinha aberto e este também usa continuam abertas
                val precisa = Montador.fotosDoSlide(p, n)
                abertas.keys.filter { it !in precisa }.forEach { abertas.remove(it)?.close() }
                val abrir = { u: String -> abertas.getOrPut(u) { fotos.original(u) }.let { Montador.Aberta(it.fonte, it.orientacao) } }
                if (comVideo) {
                    // a folha de sempre recebe o que fica atrás; cada vídeo abre uma nova para o que vem na frente dele
                    val folhas = arrayListOf(tela.bitmap); val lugares = ArrayList<Montador.Lugar>()
                    try {
                        Montador.slide(p, n, abrir, tela, tela::origem) { lugares += it; folhas += Bitmap.createBitmap(LARGURA, altura, Bitmap.Config.ARGB_8888); tela.trocar(folhas.last()) }
                        gravarVideo(cr, "$prefixo$nome-%02d.mp4".format(Locale.US, numero(k)), agora - k * 1000L, { salvos[k] = it }) { fd ->
                            filmador.gravar(lugares, folhas, altura, fd, { progresso(total - k, total, it) }, cancelado)
                        }
                    } finally { tela.trocar(folhas[0]); folhas.drop(1).forEach { it.recycle() } }
                    continue
                }
                Montador.slide(p, n, abrir, tela, tela::origem)
                tela.bitmap.getPixels(px, 0, LARGURA, 0, 0, LARGURA, altura)
                salvos[k] = gravar(cr, px, altura, "$prefixo$nome-%02d.jpg".format(Locale.US, numero(k)), agora - k * 1000L) { salvos[k] = it }
            }
            return salvos.map { it!! }
        } catch (e: Throwable) {
            salvos.filterNotNull().forEach { runCatching { cr.delete(it, null, null) } }
            throw e
        } finally {
            abertas.values.forEach { it.close() }
            tela.bitmap.recycle()
        }
    }

    /** Salva o slide [n] como story (1080 × 1920), direto dos originais e comprimido uma única vez. Com vídeo, sai em MP4. */
    fun exportarStory(ctx: Context, fotos: Fotos, filmador: Filmador, original: Projeto, n: Int, cancelado: () -> Boolean, progresso: (Float) -> Unit): Uri {
        val cr = ctx.contentResolver
        val projeto = original.umSom()
        val altura = projeto.formato.altura
        val nome = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val agora = System.currentTimeMillis()
        var salvo: Uri? = null
        val telaSlide = TelaAndroid(ctx.assets, altura)
        val telaStory = TelaAndroid(ctx.assets, Montador.ALTURA_STORY)
        val pxSlide = IntArray(LARGURA * altura)
        val pxStory = IntArray(LARGURA * Montador.ALTURA_STORY)
        val abertas = HashMap<String, Original>()
        val folhas = arrayListOf(telaSlide.bitmap); val altas = arrayListOf(telaStory.bitmap)
        try {
            if (cancelado()) throw CancellationException()
            val abrir = { u: String -> abertas.getOrPut(u) { fotos.original(u) }.let { Montador.Aberta(it.fonte, it.orientacao) } }
            if (Montador.temVideo(projeto, n)) {
                val lugares = ArrayList<Montador.Lugar>()
                Montador.slide(projeto, n, abrir, telaSlide, telaSlide::origem) {
                    lugares += Montador.noStory(it, altura); folhas += Bitmap.createBitmap(LARGURA, altura, Bitmap.Config.ARGB_8888); telaSlide.trocar(folhas.last())
                }
                Montador.fundoDoStory(projeto, n, telaStory, telaStory::origem)
                // cada folha do slide vai, sem reamostrar, para o meio de uma do tamanho do story
                folhas.forEachIndexed { k, f ->
                    if (k > 0) altas += Bitmap.createBitmap(LARGURA, Montador.ALTURA_STORY, Bitmap.Config.ARGB_8888)
                    Canvas(altas[k]).drawBitmap(f, 0f, Montador.margemDoStory(altura).toFloat(), null)
                    f.recycle()
                }
                gravarVideo(cr, "tripti-story-$nome-%02d.mp4".format(Locale.US, n + 1), agora, { salvo = it }) { fd ->
                    filmador.gravar(lugares, altas, Montador.ALTURA_STORY, fd, progresso, cancelado)
                }
                return salvo!!
            }
            Montador.story(
                projeto, n, abrir,
                telaSlide, { telaSlide.origem(it) },
                { telaSlide.bitmap.getPixels(pxSlide, 0, LARGURA, 0, 0, LARGURA, altura); pxSlide },
                telaStory, telaStory::origem,
            )
            if (cancelado()) throw CancellationException()
            telaStory.bitmap.getPixels(pxStory, 0, LARGURA, 0, 0, LARGURA, Montador.ALTURA_STORY)
            return gravar(cr, pxStory, Montador.ALTURA_STORY, "tripti-story-$nome-%02d.jpg".format(Locale.US, n + 1), agora) { salvo = it }
        } catch (e: Throwable) {
            salvo?.let { runCatching { cr.delete(it, null, null) } }
            throw e
        } finally {
            abertas.values.forEach { it.close() }
            (folhas + altas).forEach { it.recycle() }
        }
    }

    /** [criado] recebe o endereço assim que o arquivo existe, para poder ser apagado se a gravação falhar. */
    private fun gravar(cr: ContentResolver, px: IntArray, altura: Int, nome: String, quando: Long, criado: (Uri) -> Unit): Uri {
        val v = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, nome)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$PASTA")
            put(MediaStore.Images.Media.DATE_TAKEN, quando)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = cr.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v) ?: throw IOException("A galeria recusou o arquivo")
        criado(uri)
        BufferedOutputStream(cr.openOutputStream(uri) ?: throw IOException("Sem espaço ou sem acesso à galeria")).use { Jpeg.gravar(px, LARGURA, altura, it) }
        cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        return uri
    }

    private fun gravarVideo(cr: ContentResolver, nome: String, quando: Long, criado: (Uri) -> Unit, escrever: (FileDescriptor) -> Unit) {
        fun valores(pasta: String) = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, nome)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "$pasta/$PASTA")
            put(MediaStore.Video.Media.DATE_TAKEN, quando)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val onde = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        // junto das fotos do mesmo carrossel; se o aparelho não deixar, na pasta de vídeos
        val uri = runCatching { cr.insert(onde, valores(Environment.DIRECTORY_PICTURES)) }.getOrNull() ?: cr.insert(onde, valores(Environment.DIRECTORY_MOVIES)) ?: throw IOException("A galeria recusou o arquivo")
        criado(uri)
        (cr.openFileDescriptor(uri, "rw") ?: throw IOException("Sem espaço ou sem acesso à galeria")).use { escrever(it.fileDescriptor) }
        cr.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
    }

    /**
     * Manda os slides, em ordem, para um post novo. Com uma foto só, o Instagram também oferece mensagem e story,
     * então o app abre a porta do post pelo nome; se não a reconhecer, usa o envio múltiplo, que cai no post.
     */
    fun enviar(ctx: Context, uris: List<Uri>) {
        fun montar(varios: Boolean) = envio(ctx, uris, varios)
        val tentativas = ArrayList<Intent>()
        if (uris.size == 1) {
            val portas = ctx.packageManager.queryIntentActivities(montar(false).setPackage(INSTAGRAM), 0).map { it.activityInfo.name }
            Instagram.portaDoPost(portas)?.let { tentativas += montar(false).setClassName(INSTAGRAM, it) }
        }
        tentativas += montar(true).setPackage(INSTAGRAM)
        tentativas += Intent.createChooser(montar(uris.size > 1), "Enviar slides")
        for (i in tentativas) {
            try { ctx.startActivity(i); return } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
        }
    }

    /** Abre o menu de compartilhamento do Android para os stories salvos. */
    fun compartilhar(ctx: Context, uris: List<Uri>) {
        runCatching { ctx.startActivity(Intent.createChooser(envio(ctx, uris, uris.size > 1), if (uris.size == 1) "Compartilhar story" else "Compartilhar stories")) }
    }

    private fun envio(ctx: Context, uris: List<Uri>, varios: Boolean): Intent {
        val videos = uris.count { ctx.contentResolver.getType(it)?.startsWith("video/") == true }
        return Intent(if (varios) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
            type = if (videos == 0) "image/jpeg" else if (videos == uris.size) "video/mp4" else "*/*"
            if (varios) putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris)) else putExtra(Intent.EXTRA_STREAM, uris[0])
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri(null, uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }
        }
    }

    private const val INSTAGRAM = "com.instagram.android"
}
