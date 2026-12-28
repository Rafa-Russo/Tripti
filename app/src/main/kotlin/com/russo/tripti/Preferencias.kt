package com.russo.tripti

import android.content.Context

/** Escolhas da pessoa que valem para o app todo. */
class Preferencias(ctx: Context) {
    private val p = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    var perguntarAntesDeApagar: Boolean
        get() = p.getBoolean("perguntar", true)
        set(v) = p.edit().putBoolean("perguntar", v).apply()

    /** Nitidez leve para tela na exportação, desligada de fábrica. */
    var nitidezParaTela: Boolean
        get() = p.getBoolean("nitidez", false)
        set(v) = p.edit().putBoolean("nitidez", v).apply()

    /** Últimos lugares escritos na Polaroid, do mais recente para o mais antigo. */
    val lugares: List<String> get() = p.getString("lugares", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    fun lembrarLugar(s: String) {
        if (s.isNotBlank()) p.edit().putString("lugares", (listOf(s) + lugares.filter { !it.equals(s, ignoreCase = true) }).take(8).joinToString("\n")).apply()
    }

    /** Resultado da prova de cor, que só vale para o mesmo Android. */
    var prova: String?
        get() = p.getString("prova", null)
        set(v) = p.edit().putString("prova", v).apply()

    fun esquecerLugares() = p.edit().remove("lugares").apply()
}
