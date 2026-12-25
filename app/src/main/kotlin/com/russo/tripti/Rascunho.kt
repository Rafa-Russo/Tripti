package com.russo.tripti

import android.content.Context
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.Estilo
import com.russo.tripti.core.Ficha
import com.russo.tripti.core.Formato
import com.russo.tripti.core.Papel
import com.russo.tripti.core.Projeto
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Guarda o carrossel em andamento. São só instruções e o endereço das fotos, nunca uma cópia delas. */
object Rascunho {
    private fun arquivo(c: Context) = File(c.filesDir, "rascunho.json")

    fun salvar(c: Context, p: Projeto) {
        val j = JSONObject().put("versao", 1).put("formato", p.formato.name).put("blocos", JSONArray().apply { p.blocos.forEach { put(bloco(it)) } })
        val tmp = File(c.filesDir, "rascunho.tmp")
        tmp.writeText(j.toString())
        tmp.renameTo(arquivo(c))
    }

    fun abrir(c: Context): Projeto = try {
        val j = JSONObject(arquivo(c).readText())
        val a = j.getJSONArray("blocos")
        Projeto(Formato.valueOf(j.getString("formato")), List(a.length()) { ler(a.getJSONObject(it)) })
    } catch (_: Exception) { Projeto() }

    private fun bloco(b: Bloco) = JSONObject()
        .put("id", b.id).put("uri", b.uri).put("w", b.fotoW).put("h", b.fotoH).put("slides", b.slides)
        .put("estilo", b.estilo.name).put("papel", b.papel.name).put("zoom", b.zoom).put("cx", b.centroX).put("cy", b.centroY)
        .put("camera", b.ficha.camera).put("lente", b.ficha.lente).put("focal", b.ficha.focal).put("abertura", b.ficha.abertura)
        .put("velocidade", b.ficha.velocidade).put("iso", b.ficha.iso).put("compensacao", b.ficha.compensacao)

    private fun ler(j: JSONObject): Bloco {
        fun t(k: String) = if (j.has(k)) j.getString(k) else null
        return Bloco(
            j.getLong("id"), j.getString("uri"), j.getInt("w"), j.getInt("h"), j.getInt("slides"),
            Estilo.valueOf(j.getString("estilo")), Papel.valueOf(j.getString("papel")), j.getDouble("zoom"), j.getDouble("cx"), j.getDouble("cy"),
            Ficha(t("camera"), t("lente"), t("focal"), t("abertura"), t("velocidade"), t("iso"), if (j.has("compensacao")) j.getDouble("compensacao") else null),
        )
    }
}
