package com.russo.tripti

import android.annotation.SuppressLint
import android.app.Activity
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch

/** Escolhas do app e atualizações. */
@SuppressLint("ViewConstructor")
class Configuracoes(private val tela: Activity, private val p: Pecas, private val prefs: Preferencias, private val at: Atualizador, private val voltar: () -> Unit) : LinearLayout(tela) {
    private val lista = p.coluna().apply { setPadding(p.dp(16), p.dp(4), p.dp(16), p.dp(24)) }
    private var estado: String? = null

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF000000.toInt())
        isClickable = true // não deixa o toque passar para a tela de trás
        addView(p.linha().apply {
            setPadding(p.dp(8), p.dp(8), p.dp(16), p.dp(8))
            addView(p.icone(R.drawable.ic_voltar, "Voltar aos projetos") { voltar() })
            addView(p.titulo("Configurações", 28f).apply { setPadding(p.dp(8), 0, 0, 0) })
        })
        addView(ScrollView(tela).apply { addView(lista) }, LayoutParams(-1, 0, 1f))
    }

    fun mostrar() { if (!at.ocupado) estado = null; montar() }

    private fun caixa(vararg v: View) = p.coluna().apply {
        background = p.fundo(Painel.CAIXA, 20); setPadding(p.dp(18), p.dp(14), p.dp(18), p.dp(14)); v.forEach { addView(it) }
        layoutParams = LayoutParams(-1, -2).apply { bottomMargin = p.dp(12) }
    }

    private fun montar() {
        lista.removeAllViews()
        lista.addView(p.texto("Edição", 14f, Pecas.FRACO).apply { setPadding(p.dp(4), p.dp(8), 0, p.dp(8)) })
        @Suppress("UseSwitchCompatOrMaterialCode")
        lista.addView(caixa(Switch(tela).apply {
            text = "Perguntar antes de apagar"; textSize = 16f; setTextColor(Pecas.BRANCO); minHeight = p.dp(48)
            isChecked = prefs.perguntarAntesDeApagar
            setOnCheckedChangeListener { _, v -> prefs.perguntarAntesDeApagar = v }
        }, p.texto("Vale para fotos e slides dentro de um projeto. Dá para voltar atrás com o desfazer.", 13f, Pecas.FRACO)))
        if (prefs.lugares.isNotEmpty()) lista.addView(caixa(p.linha().apply {
            addView(p.coluna().apply {
                addView(p.texto("Lugares da Polaroid", 16f, Pecas.BRANCO))
                addView(p.texto("Os últimos que você escreveu ficam prontos para usar.", 13f, Pecas.FRACO).apply { setPadding(0, p.dp(3), 0, 0) })
            }, LayoutParams(0, -2, 1f))
            addView(p.botao("Limpar") { prefs.esquecerLugares(); montar() })
        }))
        lista.addView(p.texto("Exportação", 14f, Pecas.FRACO).apply { setPadding(p.dp(4), p.dp(8), 0, p.dp(8)) })
        @Suppress("UseSwitchCompatOrMaterialCode")
        lista.addView(caixa(Switch(tela).apply {
            text = "Nitidez para tela"; textSize = 16f; setTextColor(Pecas.BRANCO); minHeight = p.dp(48)
            isChecked = prefs.nitidezParaTela
            setOnCheckedChangeListener { _, v -> prefs.nitidezParaTela = v }
        }, p.texto("Deixa as fotos reduzidas um pouco mais nítidas ao exportar, sem mudar as cores nem mexer nos vídeos.", 13f, Pecas.FRACO)))
        lista.addView(p.texto("Atualização", 14f, Pecas.FRACO).apply { setPadding(p.dp(4), p.dp(8), 0, p.dp(8)) })
        val n = at.nova
        val linha = p.linha().apply {
            addView(p.coluna().apply {
                addView(p.texto(if (n != null) "Versão ${n.versao} disponível" else "Versão ${at.instalada}", 16f, if (n != null) COR_FILME else Pecas.BRANCO))
                addView(p.texto(estado ?: if (at.deTeste) "App de teste: não se atualiza sozinho" else if (n != null) "Você está na ${at.instalada}" else "O app procura sozinho, uma vez por dia", 13f, Pecas.FRACO).apply {
                    setPadding(0, p.dp(3), p.dp(8), 0); accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                })
            }, LayoutParams(0, -2, 1f))
            if (!at.deTeste) addView(if (n != null) p.botao("Atualizar", cheio = true, ativo = !at.ocupado) { instalar() } else p.botao("Procurar", ativo = !at.ocupado) { procurar() })
        }
        lista.addView(caixa(linha))
        lista.addView(p.texto("Tudo é conferido antes de instalar: hash, versão e assinatura. É a única coisa em que o app usa a internet.", 13f, Pecas.FRACO).apply { setPadding(p.dp(4), 0, p.dp(4), 0); gravity = Gravity.START })
    }

    private fun dizer(s: String?) { estado = s; if (!tela.isDestroyed) montar() }

    private fun procurar() {
        dizer("Procurando")
        at.procurar {
            dizer(when (it) {
                Atualizador.Busca.ACHOU -> null
                Atualizador.Busca.EM_DIA -> "Você já está na versão mais recente"
                Atualizador.Busca.ERRO -> "Não consegui consultar agora. Tente de novo mais tarde."
            })
        }
    }

    private fun instalar() {
        at.instalar({ dizer(it) }) { erro -> dizer(erro ?: "Confirme no instalador do Android") }
        montar()
    }
}
