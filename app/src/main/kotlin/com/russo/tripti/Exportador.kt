package com.russo.tripti

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.russo.tripti.core.Jpeg
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Montador
import com.russo.tripti.core.Projeto
import java.io.BufferedOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Monta e salva os slides, um por vez, direto dos arquivos originais. */
object Exportador {
    const val PASTA = "Tripti"

    /** Devolve os endereços na ordem dos slides. Se algo falhar, apaga o que já tinha salvo. */
    fun exportar(ctx: Context, fotos: Fotos, p: Projeto, progresso: (Int, Int) -> Unit): List<Uri> {
        val cr = ctx.contentResolver
        val altura = p.formato.altura
        val total = p.slides
        val nome = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val agora = System.currentTimeMillis()
        val salvos = arrayOfNulls<Uri>(total)
        val tela = TelaAndroid(ctx.assets, altura)
        val px = IntArray(LARGURA * altura)
        try {
            var feitos = 0
            // do último para o primeiro: a galeria mostra o mais novo antes, então o slide 1 aparece primeiro
            for (i in p.blocos.indices.reversed()) {
                val b = p.blocos[i]
                fotos.original(b.uri).use { o ->
                    for (parte in b.slides - 1 downTo 0) {
                        val n = p.inicio(i) + parte
                        progresso(++feitos, total)
                        tela.preparar(parte)
                        Montador.slide(b, parte, altura, o.fonte, o.orientacao, tela)
                        tela.bitmap.getPixels(px, 0, LARGURA, 0, 0, LARGURA, altura)
                        val v = ContentValues().apply {
                            put(MediaStore.Images.Media.DISPLAY_NAME, "tripti-$nome-%02d.jpg".format(Locale.US, n + 1))
                            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$PASTA")
                            put(MediaStore.Images.Media.DATE_TAKEN, agora - n * 1000L)
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                        val uri = cr.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v)
                            ?: throw IOException("A galeria recusou o arquivo")
                        salvos[n] = uri
                        BufferedOutputStream(cr.openOutputStream(uri) ?: throw IOException("Sem espaço ou sem acesso à galeria")).use {
                            Jpeg.gravar(px, LARGURA, altura, it)
                        }
                        cr.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
                    }
                }
            }
            return salvos.map { it!! }
        } catch (e: Throwable) {
            salvos.filterNotNull().forEach { runCatching { cr.delete(it, null, null) } }
            throw e
        } finally {
            tela.bitmap.recycle()
        }
    }

    /** Manda os slides, em ordem, para o Instagram. Sem ele instalado, abre a lista de apps. */
    fun enviar(ctx: Context, uris: List<Uri>) {
        val i = (if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))).apply {
            type = "image/jpeg"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri(null, uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }
        }
        try { ctx.startActivity(Intent(i).setPackage("com.instagram.android")) }
        catch (_: ActivityNotFoundException) { ctx.startActivity(Intent.createChooser(i, "Enviar slides")) }
    }
}
