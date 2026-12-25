package com.russo.tripti.core

/** Versão publicada que passou nas regras e pode ser baixada. */
data class Nova(val versao: String, val url: String, val tamanho: Long, val sha256: String)

/**
 * Decide se uma Release do GitHub serve como atualização. São as mesmas regras do Paciência:
 * tag vX.Y.Z, arquivo Tripti-X.Y.Z.apk, link deste repositório, tamanho plausível e SHA-256 conhecido.
 * Sem hash a atualização não é oferecida, porque o app não instala o que não consegue conferir.
 */
object Lancamento {
    const val REPO = "Rafa-Russo/Tripti"
    const val TAMANHO_MAX = 100L * 1024 * 1024
    private const val TAMANHO_MIN = 50_000L
    private val TAG = Regex("v(\\d{1,4}\\.\\d{1,4}\\.\\d{1,4})")
    private val DIGEST = Regex("sha256:([0-9a-f]{64})", RegexOption.IGNORE_CASE)
    private val NOTA = Regex("SHA-256:\\s*([0-9a-f]{64})\\b", RegexOption.IGNORE_CASE)

    fun arquivo(tag: String): String? = TAG.matchEntire(tag)?.let { "Tripti-${it.groupValues[1]}.apk" }

    fun avaliar(tag: String, url: String, tamanho: Long, digest: String?, notas: String?): Nova? {
        val v = TAG.matchEntire(tag)?.groupValues?.get(1) ?: return null
        if (url != "https://github.com/$REPO/releases/download/v$v/Tripti-$v.apk") return null
        if (tamanho !in TAMANHO_MIN..TAMANHO_MAX) return null
        val a = digest?.let { DIGEST.matchEntire(it)?.groupValues?.get(1)?.lowercase() }
        val b = notas?.let { NOTA.find(it)?.groupValues?.get(1)?.lowercase() }
        if (a != null && b != null && a != b) return null // as duas fontes discordam: não confia em nenhuma
        return Nova(v, url, tamanho, a ?: b ?: return null)
    }

    /** Positivo quando [a] é mais nova que [b]. */
    fun comparar(a: String, b: String): Int {
        fun n(s: String) = s.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
        val x = n(a); val y = n(b)
        for (i in 0..2) { val d = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 }); if (d != 0) return d }
        return 0
    }
}

object Instagram {
    private const val FEED = "com.instagram.share.handleractivity.ShareHandlerActivity"
    private val OUTROS = listOf("direct", "story", "stories", "reel", "clip", "message", "chat", "thread", "note")

    /**
     * O Instagram tem várias portas para receber uma imagem: post, story, reels e mensagem.
     * Escolhe a do post pelo nome. Nulo quando nenhuma é reconhecida com segurança.
     */
    fun portaDoPost(nomes: List<String>): String? =
        nomes.firstOrNull { it == FEED }
            ?: nomes.singleOrNull { n -> n.contains("ShareHandler") && OUTROS.none { n.lowercase().contains(it) } }
}

object Nomeador {
    /** "Post de 24/12" e, se já existir, "Post de 24/12 (2)". */
    fun novo(dia: Int, mes: Int, existentes: Collection<String>) = livre("Post de %02d/%02d".format(dia, mes), existentes)

    fun copia(nome: String, existentes: Collection<String>) = livre("$nome, cópia", existentes)

    private fun livre(base: String, existentes: Collection<String>): String {
        if (base !in existentes) return base
        var n = 2
        while ("$base ($n)" in existentes) n++
        return "$base ($n)"
    }
}
