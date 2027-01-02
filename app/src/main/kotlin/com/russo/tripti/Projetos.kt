package com.russo.tripti

import android.content.Context
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.Borda
import com.russo.tripti.core.Desenho
import com.russo.tripti.core.Celula
import com.russo.tripti.core.Espaco
import com.russo.tripti.core.Estilo
import com.russo.tripti.core.Ficha
import com.russo.tripti.core.Fonte
import com.russo.tripti.core.Formato
import com.russo.tripti.core.Intensidade
import com.russo.tripti.core.Lado
import com.russo.tripti.core.Legenda
import com.russo.tripti.core.Nomeador
import com.russo.tripti.core.Papel
import com.russo.tripti.core.Projeto
import com.russo.tripti.core.Solta
import com.russo.tripti.core.Texto
import com.russo.tripti.core.Tom
import com.russo.tripti.core.Vao
import com.russo.tripti.core.Video
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar

data class Salvo(val id: String, val nome: String, val mudou: Long, val projeto: Projeto)

/** Os projetos do aparelho, um arquivo por projeto. Guardam instruções e o endereço das fotos, nunca uma cópia delas. */
class Projetos(ctx: Context) {
    private val pasta = File(ctx.filesDir, "projetos").apply { mkdirs() }

    init {
        // até a 0.1.0 existia um rascunho só: ele vira o primeiro projeto
        val antigo = File(ctx.filesDir, "rascunho.json")
        if (antigo.exists()) {
            val p = runCatching { lerProjeto(JSONObject(antigo.readText())) }.getOrNull()
            if (p == null || p.blocos.isEmpty() || salvar(novo(emptyList()).copy(projeto = p, mudou = antigo.lastModified()))) antigo.delete()
        }
    }

    /** Do mais recente para o mais antigo. Arquivo ilegível é ignorado, sem derrubar os outros. */
    fun listar(): List<Salvo> = pasta.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { abrir(it.nameWithoutExtension) }.sortedByDescending { it.mudou }

    fun abrir(id: String): Salvo? = runCatching {
        val j = JSONObject(File(pasta, "$id.json").readText())
        Salvo(id, j.getString("nome"), j.getLong("mudou"), lerProjeto(j))
    }.getOrNull()

    fun novo(existentes: Collection<String>): Salvo {
        val c = Calendar.getInstance()
        var id = System.currentTimeMillis()
        while (File(pasta, "$id.json").exists()) id++
        return Salvo("$id", Nomeador.novo(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1, existentes), System.currentTimeMillis(), Projeto())
    }

    /** Grava ao lado e só depois troca, para uma queda no meio não estragar o projeto. */
    fun salvar(s: Salvo): Boolean = runCatching {
        val p = s.projeto
        val j = JSONObject().put("versao", 9).put("nome", s.nome).put("mudou", s.mudou).put("formato", p.formato.name)
            .put("blocos", JSONArray().apply { p.blocos.forEach { put(gravar(it)) } })
            .put("soltas", JSONArray().apply { p.soltas.forEach { put(gravar(it)) } })
        val tmp = File(pasta, "${s.id}.tmp")
        tmp.writeText(j.toString())
        tmp.renameTo(File(pasta, "${s.id}.json"))
    }.getOrDefault(false)

    fun existe(id: String) = File(pasta, "$id.json").exists()

    fun apagar(id: String) { File(pasta, "$id.json").delete() }

    fun duplicar(s: Salvo, existentes: Collection<String>) {
        salvar(novo(existentes).copy(nome = Nomeador.copia(s.nome, existentes), projeto = s.projeto))
    }

    private fun lerProjeto(j: JSONObject): Projeto {
        val a = j.getJSONArray("blocos")
        val s = j.optJSONArray("soltas") ?: JSONArray() // projetos até a 0.2.0 não tinham
        // até a versão 8, escolher uma cor desligava a textura: esses fundos continuam lisos
        fun bloco(b: Bloco) = if (j.optInt("versao") < 9 && b.cor != null && b.papel.textura) b.copy(papel = Papel.BRANCO) else b
        return Projeto(Formato.valueOf(j.getString("formato")), List(a.length()) { bloco(ler(a.getJSONObject(it))) }, List(s.length()) { lerSolta(s.getJSONObject(it)) })
    }

    private fun gravar(s: Solta) = JSONObject()
        .put("id", s.id).put("uri", s.uri).put("w", s.fotoW).put("h", s.fotoH).put("ancora", s.ancora)
        .put("x", s.x).put("y", s.y).put("largura", s.largura).put("borda", s.borda.name)
        .put("proporcao", s.proporcao).put("cx", s.centroX).put("cy", s.centroY).put("zoom", s.zoom).put("video", gravar(s.video)).put("espaco", gravar(s.espaco)).put("texto", gravar(s.texto)).put("sombra", s.sombra).put("fita", s.fita).put("giro", s.giro).put("rasgado", s.rasgado)

    private fun gravar(t: Texto?) = t?.let { JSONObject().put("letras", it.letras).put("fonte", it.fonte.name).put("cor", it.cor).put("etiqueta", it.etiqueta) }

    private fun lerTexto(j: JSONObject) = j.optJSONObject("texto")?.let { Texto(it.getString("letras"), runCatching { Fonte.valueOf(it.getString("fonte")) }.getOrDefault(Fonte.FORTE), it.getInt("cor"), it.optBoolean("etiqueta")) }

    private fun gravar(e: Espaco?) = e?.let { JSONObject().put("n", it.n).put("video", it.video).put("celula", it.celula?.let { c ->
        JSONObject().put("colunas", c.colunas).put("linhas", c.linhas).put("x", c.x).put("y", c.y).put("w", c.w).put("h", c.h).put("vao", c.vao.name)
    }) }

    private fun lerEspaco(j: JSONObject) = j.optJSONObject("espaco")?.let { Espaco(it.getInt("n"), it.optBoolean("video"), it.optJSONObject("celula")?.let { c ->
        Celula(c.getInt("colunas"), c.getInt("linhas"), c.getInt("x"), c.getInt("y"), c.getInt("w"), c.getInt("h"), runCatching { Vao.valueOf(c.getString("vao")) }.getOrDefault(Vao.JUNTAS))
    }) }

    private fun gravar(v: Video?) = v?.let { JSONObject().put("duracao", it.duracao).put("inicio", it.inicio).put("fim", it.fim).put("som", it.som).put("temSom", it.temSom) }

    private fun lerVideo(j: JSONObject) = j.optJSONObject("video")?.let { Video(it.getLong("duracao"), it.getLong("inicio"), it.getLong("fim"), it.getBoolean("som"), it.getBoolean("temSom")) }

    private fun lerSolta(j: JSONObject) = Solta(
        j.getLong("id"), j.getString("uri"), j.getInt("w"), j.getInt("h"), j.getLong("ancora"),
        j.getDouble("x"), j.getDouble("y"), j.getDouble("largura"), Borda.valueOf(j.getString("borda")),
        if (j.has("proporcao")) j.getDouble("proporcao") else null, j.optDouble("cx", 0.5), j.optDouble("cy", 0.5), j.optDouble("zoom", 1.0), lerVideo(j), lerEspaco(j), lerTexto(j), j.optBoolean("sombra"), j.optBoolean("fita"), j.optDouble("giro", 0.0), j.optBoolean("rasgado"),
    )

    private fun gravar(b: Bloco) = JSONObject()
        .put("id", b.id).put("uri", b.uri).put("w", b.fotoW).put("h", b.fotoH).put("slides", b.slides)
        .put("estilo", b.estilo.name).put("papel", b.papel.name).put("zoom", b.zoom).put("cx", b.centroX).put("cy", b.centroY)
        .put("camera", b.ficha.camera).put("lente", b.ficha.lente).put("focal", b.ficha.focal).put("abertura", b.ficha.abertura)
        .put("velocidade", b.ficha.velocidade).put("iso", b.ficha.iso).put("compensacao", b.ficha.compensacao)
        .put("lado", b.lado.name).put("cor", b.cor).put("legendaCima", b.legenda?.cima).put("legendaBaixo", b.legenda?.baixo).put("video", gravar(b.video)).put("desenho", b.desenho?.name).put("intensidade", b.intensidade.name)
        .put("espaco", gravar(b.espaco)).put("tom", b.tom?.name)

    private fun ler(j: JSONObject): Bloco {
        fun t(k: String) = if (j.has(k)) j.getString(k) else null
        return Bloco(
            j.getLong("id"), j.getString("uri"), j.getInt("w"), j.getInt("h"), j.getInt("slides"),
            Estilo.valueOf(j.getString("estilo")), runCatching { Papel.valueOf(j.getString("papel")) }.getOrDefault(Papel.BRANCO), j.getDouble("zoom"), j.getDouble("cx"), j.getDouble("cy"),
            Ficha(t("camera"), t("lente"), t("focal"), t("abertura"), t("velocidade"), t("iso"), if (j.has("compensacao")) j.getDouble("compensacao") else null),
            t("lado")?.let(Lado::valueOf) ?: Lado.BAIXO, cor = if (j.has("cor")) j.getInt("cor") else null, legenda = t("legendaCima")?.let { Legenda(it, t("legendaBaixo").orEmpty()) }, video = lerVideo(j),
            desenho = t("desenho")?.let { runCatching { Desenho.valueOf(it) }.getOrNull() }, intensidade = t("intensidade")?.let { runCatching { Intensidade.valueOf(it) }.getOrNull() } ?: Intensidade.NORMAL, espaco = lerEspaco(j), tom = t("tom")?.let { runCatching { Tom.valueOf(it) }.getOrNull() },
        )
    }
}
