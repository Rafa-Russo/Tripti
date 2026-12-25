package com.russo.tripti

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.russo.tripti.core.Lancamento
import com.russo.tripti.core.Nova
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Procura versão nova na página de Releases do GitHub e só entrega ao instalador do Android um APK que passou em tudo:
 * hash, tamanho, pacote, versão maior e anunciada, e a mesma assinatura do app instalado.
 * É a única coisa no app que usa a internet.
 */
class Atualizador(private val tela: Activity) {
    enum class Busca { ACHOU, EM_DIA, ERRO }

    private class Recusa(m: String) : Exception(m)

    private val fila = Executors.newSingleThreadExecutor()
    private val principal = Handler(Looper.getMainLooper())
    private val prefs = tela.getSharedPreferences("atualizacao", Context.MODE_PRIVATE)
    private val pasta = File(tela.cacheDir, "atualizacao")
    private var ouvinte: BroadcastReceiver? = null
    val instalada: String = info(tela.packageName).versionName ?: "0.0.0"
    var nova: Nova? = null; private set
    var ocupado = false; private set

    /** Há versão nova e a pessoa não pediu para deixar para depois. */
    val avisar get() = nova.let { it != null && it.versao != prefs.getString("pular", null) }

    fun depois() { prefs.edit().putString("pular", nova?.versao).apply() }

    /** Busca silenciosa, no máximo uma vez a cada 20 horas. */
    fun procurarSozinho(pronto: () -> Unit) {
        if (System.currentTimeMillis() - prefs.getLong("ultima", 0) in 0 until ESPERA) return
        procurar { if (it == Busca.ACHOU) pronto() }
    }

    fun procurar(pronto: (Busca) -> Unit) {
        fila.execute {
            val r = try {
                val achada = consultar()
                prefs.edit().putLong("ultima", System.currentTimeMillis()).apply()
                achada?.takeIf { Lancamento.comparar(it.versao, instalada) > 0 } to true
            } catch (_: Exception) { null to false }
            principal.post {
                if (r.second) nova = r.first
                pronto(if (!r.second) Busca.ERRO else if (r.first != null) Busca.ACHOU else Busca.EM_DIA)
            }
        }
    }

    private fun consultar(): Nova? {
        val c = conectar("https://api.github.com/repos/${Lancamento.REPO}/releases/latest")
        try {
            c.setRequestProperty("Accept", "application/vnd.github+json")
            if (c.responseCode == 404) return null
            if (c.responseCode != 200) throw IOException("resposta ${c.responseCode}")
            val b = c.inputStream.use { s ->
                val o = java.io.ByteArrayOutputStream(); val t = ByteArray(16384)
                while (true) { val n = s.read(t); if (n < 0) break; o.write(t, 0, n); if (o.size() > 1 shl 20) throw IOException("resposta grande demais") }
                o.toString("UTF-8")
            }
            val j = JSONObject(b)
            val tag = j.getString("tag_name"); val nome = Lancamento.arquivo(tag) ?: return null
            val l = j.getJSONArray("assets")
            val a = (0 until l.length()).map { l.getJSONObject(it) }.firstOrNull { it.optString("name") == nome } ?: return null
            return Lancamento.avaliar(tag, a.optString("browser_download_url"), a.optLong("size"), a.optString("digest"), j.optString("body"))
        } finally { c.disconnect() }
    }

    private fun conectar(u: String) = (URL(u).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000; readTimeout = 30000; setRequestProperty("User-Agent", "Tripti/$instalada")
    }

    /** Baixa, confere e abre o instalador. [fim] recebe a explicação quando algo impede, ou nulo se o instalador abriu. */
    fun instalar(progresso: (String) -> Unit, fim: (String?) -> Unit) {
        val n = nova ?: return // guardada aqui: uma busca no meio não troca o link nem o hash desta instalação
        if (ocupado) return
        ocupado = true
        fila.execute {
            var apk: File? = null
            val erro = try {
                pasta.deleteRecursively(); pasta.mkdirs()
                apk = File(pasta, "tripti.apk")
                baixar(n, apk) { p -> principal.post { progresso("Baixando, $p%") } }
                principal.post { progresso("Conferindo") }
                conferir(n, apk)
                entregar(apk, fim)
                null
            } catch (e: Recusa) { e.message
            } catch (_: IOException) { "Não consegui baixar a atualização. Tente de novo mais tarde."
            } catch (_: Exception) { "Não consegui abrir o instalador do Android. Tente de novo." }
            apk?.delete()
            principal.post { ocupado = false; fim(erro) }
        }
    }

    private fun baixar(n: Nova, destino: File, progresso: (Int) -> Unit) {
        val c = conectar(n.url)
        try {
            if (c.responseCode != 200 || c.url.protocol != "https") throw IOException("resposta ${c.responseCode}")
            var lidos = 0L; var ultimo = -1
            c.inputStream.use { s -> destino.outputStream().use { o ->
                val t = ByteArray(65536)
                while (true) {
                    val k = s.read(t); if (k < 0) break
                    lidos += k
                    if (lidos > n.tamanho) throw Recusa(HASH)
                    o.write(t, 0, k)
                    val p = (lidos * 100 / n.tamanho).toInt(); if (p != ultimo) { ultimo = p; progresso(p) }
                }
            } }
        } finally { c.disconnect() }
    }

    private fun conferir(n: Nova, apk: File) {
        val md = MessageDigest.getInstance("SHA-256")
        apk.inputStream().use { s -> val t = ByteArray(65536); while (true) { val k = s.read(t); if (k < 0) break; md.update(t, 0, k) } }
        if (apk.length() != n.tamanho || !MessageDigest.isEqual(hex(md.digest()).toByteArray(), n.sha256.toByteArray())) throw Recusa(HASH)
        // no Android 10, getPackageArchiveInfo só lê os certificados quando GET_SIGNATURES também é pedido
        @Suppress("DEPRECATION")
        val nova = tela.packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES)
            ?: throw Recusa("O arquivo baixado não é um app válido. Foi descartado.")
        val atual = info(tela.packageName)
        if (nova.packageName != atual.packageName) throw Recusa("O arquivo baixado é de outro app. Foi descartado.")
        if (nova.longVersionCode <= atual.longVersionCode || nova.versionName != n.versao) throw Recusa("O arquivo baixado não é a versão anunciada. Foi descartado.")
        if (!mesmaChave(atual, nova)) throw Recusa("A atualização não foi assinada pela mesma chave do app. Foi descartada.")
    }

    private fun info(pacote: String): PackageInfo = tela.packageManager.getPackageInfo(pacote, PackageManager.GET_SIGNING_CERTIFICATES)

    /** Mesmos assinantes, ou troca de chave legítima: a chave instalada aparece no histórico que a nova versão carrega. */
    private fun mesmaChave(atual: PackageInfo, nova: PackageInfo): Boolean {
        val a = digitais(atual.signingInfo?.apkContentsSigners); val b = digitais(nova.signingInfo?.apkContentsSigners)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val s = nova.signingInfo ?: return false
        if (a.size != 1 || s.hasMultipleSigners() || !s.hasPastSigningCertificates()) return false
        val h = digitais(s.signingCertificateHistory)
        return h.containsAll(a) && h.containsAll(b)
    }

    private fun digitais(s: Array<Signature>?) = s.orEmpty().map { hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray())) }.toSet()

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun entregar(apk: File, fim: (String?) -> Unit) {
        val pi = tela.packageManager.packageInstaller
        val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(tela.packageName); setSize(apk.length())
        })
        try {
            pi.openSession(id).use { s ->
                s.openWrite("tripti", 0, apk.length()).use { o -> apk.inputStream().use { it.copyTo(o) }; s.fsync(o) }
                val i = Intent(RESPOSTA).setPackage(tela.packageName)
                val marca = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                ouvir(fim)
                s.commit(PendingIntent.getBroadcast(tela, id, i, marca).intentSender)
            }
        } catch (e: Exception) { runCatching { pi.abandonSession(id) }; throw e }
    }

    @Suppress("DEPRECATION")
    private fun ouvir(fim: (String?) -> Unit) {
        parar()
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> (i.getParcelableExtra(Intent.EXTRA_INTENT) as? Intent)?.let { tela.startActivity(it) }
                    PackageInstaller.STATUS_SUCCESS -> parar()
                    PackageInstaller.STATUS_FAILURE_ABORTED -> { parar(); fim("Atualização cancelada.") }
                    else -> { parar(); fim("O Android recusou a instalação. Tente de novo mais tarde.") }
                }
            }
        }
        ouvinte = r
        val f = IntentFilter(RESPOSTA)
        if (Build.VERSION.SDK_INT >= 33) tela.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED)
        else tela.registerReceiver(r, f)
    }

    private fun parar() { ouvinte?.let { runCatching { tela.unregisterReceiver(it) } }; ouvinte = null }

    fun fechar() { parar(); fila.shutdown() }

    private companion object {
        const val ESPERA = 20 * 3600 * 1000L
        const val RESPOSTA = "com.russo.tripti.INSTALACAO"
        const val HASH = "O arquivo baixado não bate com o da versão oficial. Foi descartado; tente de novo mais tarde."
    }
}
