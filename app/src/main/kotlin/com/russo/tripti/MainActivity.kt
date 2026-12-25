package com.russo.tripti

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.Borda
import com.russo.tripti.core.Estilo
import com.russo.tripti.core.Ficha
import com.russo.tripti.core.Formato
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Layout
import com.russo.tripti.core.MAX_SLIDES
import com.russo.tripti.core.Papel
import com.russo.tripti.core.Projeto
import com.russo.tripti.core.Solta
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var fotos: Fotos
    private lateinit var mesa: Mesa
    private lateinit var passador: Passador
    private lateinit var vazio: View
    private lateinit var painel: LinearLayout
    private lateinit var aviso: TextView
    private lateinit var filme: LinearLayout
    private lateinit var estilos: LinearLayout
    private lateinit var papeis: LinearLayout
    private lateinit var acoes: LinearLayout
    private lateinit var barra: LinearLayout
    private val trabalho = Executors.newSingleThreadExecutor()

    private var projeto = Projeto()
    private var escolhido = -1
    private var solta: Long? = null
    /** O seletor aberto agora vai trazer fotos soltas, e não slides. */
    private var pedindoSoltas = false
    private val desfazer = ArrayDeque<Projeto>()
    private var antesDoGesto: Projeto? = null
    private var ocupado = false
    private var proximoId = 1L

    private lateinit var p: Pecas
    private lateinit var projetos: Projetos
    private lateinit var atualizador: Atualizador
    private lateinit var inicio: Inicio
    private lateinit var editor: View
    /** Projeto aberto no editor. Nulo quando a tela inicial está à mostra. */
    private var aberto: Salvo? = null

    private val branco = Pecas.BRANCO
    private val fraco = Pecas.FRACO
    private fun dp(v: Int) = p.dp(v)
    private fun texto(s: String, t: Float, cor: Int) = p.texto(s, t, cor)
    private fun botao(s: String, cheio: Boolean = false, marcado: Boolean = false, ativo: Boolean = true, acao: () -> Unit) = p.botao(s, cheio, marcado, ativo, acao)

    // ---------- ciclo de vida ----------

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        p = Pecas(this)
        projetos = Projetos(this)
        atualizador = Atualizador(this)
        fotos = Fotos(contentResolver) { mesa.invalidate(); passador.invalidate(); if (aberto != null) montarFilme() else inicio.redesenhar() }
        montarTela()
        // volta ao projeto aberto se o Android tiver encerrado o app em segundo plano
        val volta = estado?.getString(ABERTO)?.let(projetos::abrir)
        if (volta != null) abrir(volta) else irParaInicio()
        if (estado == null) receber(intent)
        inicio.postDelayed({ if (!isDestroyed) inicio.buscarSozinho() }, 4000)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); receber(i) }

    override fun onSaveInstanceState(e: Bundle) { super.onSaveInstanceState(e); guardar(); e.putString(ABERTO, aberto?.id) }

    override fun onStop() { super.onStop(); guardar() }

    override fun onDestroy() { super.onDestroy(); fotos.fechar(); atualizador.fechar(); trabalho.shutdown() }

    @Deprecated("O gesto de voltar fecha a prévia, depois o projeto, depois o app")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (passador.visibility == View.VISIBLE) verPrevia(false) else if (aberto != null) irParaInicio() else super.onBackPressed()
    }

    // ---------- projetos ----------

    private fun abrir(s: Salvo) {
        aberto = s; projeto = s.projeto
        proximoId = ((projeto.blocos.map { it.id } + projeto.soltas.map { it.id }).maxOrNull() ?: 0) + 1
        solta = null
        escolhido = if (projeto.blocos.isEmpty()) -1 else 0
        desfazer.clear(); antesDoGesto = null
        passador.visibility = View.GONE
        inicio.visibility = View.GONE; editor.visibility = View.VISIBLE
        mesa.mostrar(Projeto(), -1) // esquece a rolagem do projeto anterior
        atualizar()
    }

    /** Grava o projeto aberto se algo mudou. Projeto que nunca teve foto não vira arquivo. */
    private fun guardar(): Boolean {
        val s = aberto ?: return true
        if (projeto == s.projeto || (projeto.blocos.isEmpty() && !projetos.existe(s.id))) return true
        val n = s.copy(projeto = projeto, mudou = System.currentTimeMillis())
        return projetos.salvar(n).also { if (it) aberto = n }
    }

    private fun irParaInicio() {
        if (!guardar()) { avisar("Não consegui salvar o projeto. Libere espaço no celular e tente de novo."); return }
        aberto = null; projeto = Projeto(); escolhido = -1; desfazer.clear()
        editor.visibility = View.GONE; inicio.visibility = View.VISIBLE
        inicio.mostrar(projetos.listar())
    }

    private fun comecar() { abrir(projetos.novo(projetos.listar().map { it.nome })) }

    private val acoesDoInicio = object : Inicio.Acoes {
        override fun novo() { comecar(); escolherFotos() }
        override fun novoLiso() { comecar(); porLiso(3) }
        override fun abrir(s: Salvo) = this@MainActivity.abrir(s)
        override fun duplicar(s: Salvo) { projetos.duplicar(s, projetos.listar().map { it.nome }); inicio.mostrar(projetos.listar()) }
        override fun renomear(s: Salvo) {
            val campo = EditText(this@MainActivity).apply { setText(s.nome); setSingleLine(); selectAll(); contentDescription = "Nome do projeto" }
            val moldura = FrameLayout(this@MainActivity).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(campo) }
            AlertDialog.Builder(this@MainActivity).setTitle("Renomear projeto").setView(moldura)
                .setPositiveButton("Salvar") { _, _ ->
                    val n = campo.text.toString().trim().take(60)
                    if (n.isNotEmpty()) { projetos.salvar(s.copy(nome = n)); inicio.mostrar(projetos.listar()) }
                }.setNegativeButton("Cancelar", null).show()
        }
        override fun apagar(s: Salvo) {
            AlertDialog.Builder(this@MainActivity).setTitle("Apagar ${s.nome}?").setMessage("As fotos e os slides já exportados continuam na galeria.")
                .setPositiveButton("Apagar") { _, _ -> projetos.apagar(s.id); inicio.mostrar(projetos.listar()) }
                .setNegativeButton("Cancelar", null).show()
        }
    }

    // ---------- fotos ----------

    private fun escolherFotos(soltas: Boolean = false) {
        pedindoSoltas = soltas
        val livres = if (soltas) MAX_SOLTAS - projeto.soltas.size else MAX_SLIDES - projeto.slides
        if (soltas && livres <= 0) { avisar("São no máximo $MAX_SOLTAS fotos soltas por carrossel."); return }
        if (livres <= 0) { avisar("O carrossel já tem $MAX_SLIDES slides, o máximo do Instagram."); return }
        val i = if (Build.VERSION.SDK_INT >= 33) {
            Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*").apply { if (livres > 1) putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, livres) }
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, PEDIDO_FOTOS)
    }

    @Deprecated("Suficiente aqui e evita uma biblioteca inteira")
    override fun onActivityResult(pedido: Int, resultado: Int, d: Intent?) {
        if (pedido != PEDIDO_FOTOS) return
        if (resultado != RESULT_OK || d == null) { if (projeto.blocos.isEmpty() && desfazer.isEmpty()) irParaInicio(); return }
        if (aberto == null) comecar() // o Android encerrou o app enquanto o seletor estava aberto
        val c = d.clipData
        adicionar(if (c != null) List(c.itemCount) { c.getItemAt(it).uri } else listOfNotNull(d.data))
    }

    /** Fotos mandadas pelo botão Compartilhar da galeria. */
    private fun receber(i: Intent?) {
        @Suppress("DEPRECATION")
        val l = when (i?.action) {
            Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty().filterNotNull()
            else -> return
        }
        // só endereços de conteúdo: um file:// de outro app poderia apontar para arquivos internos do Tripti
        if (l.isEmpty()) return
        if (aberto == null) comecar()
        adicionar(l.filter { it.scheme == "content" && it.authority?.startsWith(packageName) != true })
    }

    private fun porLiso(slides: Int) {
        val n = minOf(slides, MAX_SLIDES - projeto.slides)
        if (n <= 0) { avisar("O carrossel já tem $MAX_SLIDES slides, o máximo do Instagram."); return }
        val i = if (escolhido < 0) 0 else escolhido + 1
        val papel = projeto.blocos.lastOrNull { it.liso }?.papel ?: Papel.BRANCO
        solta = null
        mudar(projeto.comBlocos(projeto.blocos.toMutableList().also { it.add(i, Bloco.liso(proximoId++, n, papel)) }), i)
    }

    /** Põe as fotos novas sobre os cortes mais próximos do que está à vista, em alturas alternadas. */
    private fun soltar(novas: List<Bloco>) {
        if (projeto.blocos.isEmpty()) return
        var p = projeto
        val centro = mesa.centroVisivel()
        val cortes = (1 until p.slides).map { it * LARGURA.toDouble() }.sortedBy { kotlin.math.abs(it - centro) }
        novas.forEachIndexed { k, b ->
            val x = cortes.getOrNull(k % maxOf(1, cortes.size)) ?: centro
            val alturas = listOf(0.5, 0.3, 0.7)
            val y = p.formato.altura * (if (novas.size == 1) 0.5 else alturas[k % 3])
            p = p.copy(soltas = p.soltas + p.posicionar(Solta(b.id, b.uri, b.fotoW, b.fotoH, p.blocos[0].id, 0.0, 0.0, Layout.larguraInicial(b.fotoW, b.fotoH)), x, y))
        }
        solta = p.soltas.last().id
        mudar(p)
        mesa.irPara(p.centro(p.soltas.last()))
    }

    private fun adicionar(uris: List<Uri>) {
        val soltas = pedindoSoltas && projeto.blocos.isNotEmpty()
        pedindoSoltas = false
        val livres = if (soltas) MAX_SOLTAS - projeto.soltas.size else MAX_SLIDES - projeto.slides
        val l = uris.take(livres)
        if (l.isEmpty()) return
        l.forEach { runCatching { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        fotos.esquecerFalhas()
        val id = proximoId; proximoId += l.size
        val dono = aberto?.id
        fotos.importar(l, id) { novos, erros ->
            if (isDestroyed || aberto?.id != dono) return@importar
            val cabem = if (soltas) novos else novos.take(MAX_SLIDES - projeto.slides)
            if (cabem.isNotEmpty()) {
                if (soltas) soltar(cabem) else { val n = projeto.blocos.size; solta = null; mudar(projeto.comBlocos(projeto.blocos + cabem), n) }
                guardar()
            }
            when {
                erros > 0 -> avisar(if (erros == 1) "Uma foto não abriu. Se for RAW, exporte em JPEG antes." else "$erros fotos não abriram. Se forem RAW, exporte em JPEG antes.")
                uris.size > cabem.size -> avisar("Entraram ${cabem.size} fotos. O limite é de " + if (soltas) "$MAX_SOLTAS fotos soltas." else "$MAX_SLIDES slides, do Instagram.")
            }
        }
    }

    // ---------- edição ----------

    private fun atual(): Bloco? = projeto.blocos.getOrNull(escolhido)

    private fun mudar(p: Projeto, i: Int = escolhido) {
        if (p != projeto) { desfazer.addLast(projeto); if (desfazer.size > 40) desfazer.removeFirst() }
        projeto = p; escolhido = i.coerceIn(-1, p.blocos.lastIndex)
        atualizar()
    }

    private fun mudarBloco(f: (Bloco) -> Bloco) {
        val b = atual() ?: return
        mudar(projeto.comBlocos(projeto.blocos.toMutableList().also { it[escolhido] = f(b) }))
    }

    private fun escolher(i: Int) { escolhido = i; solta = null; atualizar() }

    private fun escolherSolta(id: Long) { solta = id; atualizar(); soltaAtual()?.let { mesa.irPara(projeto.centro(it)) } }

    private fun soltaAtual() = projeto.soltas.firstOrNull { it.id == solta }

    private fun mudarSolta(f: (Solta) -> Solta) { val s = soltaAtual() ?: return; mudar(projeto.trocar(f(s))) }

    private fun irAoCorte(direcao: Int) {
        val s = soltaAtual() ?: return
        val x = projeto.corteVizinho(projeto.centro(s), direcao) ?: return
        mudarSolta { projeto.posicionar(it, x, it.y) }
        mesa.irPara(x)
    }

    private fun mudarOrdem(frente: Boolean) {
        val s = soltaAtual() ?: return
        val resto = projeto.soltas.filter { it.id != s.id }
        mudar(projeto.copy(soltas = if (frente) resto + s else listOf(s) + resto))
    }

    /** O gesto inteiro vira um só passo no Desfazer. */
    private fun enquadrar(p: Projeto, soltou: Boolean) {
        val antes = antesDoGesto ?: projeto.also { antesDoGesto = it }
        projeto = p
        if (!soltou) { informar(); return }
        antesDoGesto = null
        desfazer.addLast(antes); if (desfazer.size > 40) desfazer.removeFirst()
        atualizar()
    }

    private fun trocarLugar(d: Int) {
        val j = escolhido + d
        if (escolhido < 0 || j !in projeto.blocos.indices) return
        mudar(projeto.comBlocos(projeto.blocos.toMutableList().also { val t = it[j]; it[j] = it[escolhido]; it[escolhido] = t }), j)
    }

    private fun remover() {
        soltaAtual()?.let { s -> solta = null; mudar(projeto.copy(soltas = projeto.soltas.filter { it.id != s.id })); return }
        if (escolhido < 0) return
        val l = projeto.blocos.toMutableList().also { it.removeAt(escolhido) }
        mudar(projeto.comBlocos(l), if (l.isEmpty()) -1 else minOf(escolhido, l.lastIndex))
    }

    private fun voltarAtras() {
        val p = desfazer.removeLastOrNull() ?: return
        projeto = p; escolhido = if (p.blocos.isEmpty()) -1 else escolhido.coerceIn(0, p.blocos.lastIndex)
        if (p.soltas.none { it.id == solta }) solta = null
        atualizar()
    }

    private fun editarFicha() {
        val b = atual() ?: return
        val f = b.ficha
        val coluna = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(12), dp(24), 0) }
        fun campo(nome: String, valor: String?, exemplo: String): EditText {
            val e = EditText(this).apply {
                setText(valor.orEmpty()); hint = "Ex.: $exemplo"; setHintTextColor(0xFF8A8A8A.toInt()); setTextColor(0xFFFFFFFF.toInt()); id = View.generateViewId(); setSingleLine()
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            coluna.addView(TextView(this).apply { text = nome; setTextColor(fraco); textSize = 13f; labelFor = e.id; setPadding(0, dp(8), 0, 0) })
            coluna.addView(e)
            return e
        }
        val campos = listOf(
            campo("Câmera", f.camera, "Sony a6400"), campo("Lente", f.lente, "Sigma 30mm F1.4"), campo("Distância focal", f.focal, "35mm"),
            campo("Abertura", f.abertura, "f/1.8"), campo("Velocidade", f.velocidade, "1/250s"), campo("ISO", f.iso, "ISO 400"),
        )
        val d = AlertDialog.Builder(this).setTitle("Dados da câmera").setView(ScrollView(this).apply { addView(coluna) })
            .setPositiveButton("Salvar") { _, _ ->
                val t = campos.map { it.text.toString().trim().ifEmpty { null } }
                mudarBloco { it.copy(ficha = Ficha(t[0], t[1], t[2], t[3], t[4], t[5], f.compensacao)) }
            }
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Ler da foto", null)
            .show()
        d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            trabalho.execute {
                val n = runCatching { fotos.dados(b.uri).ficha }.getOrDefault(Ficha())
                runOnUiThread {
                    if (n.vazia()) avisar("Esta foto não guarda os dados da câmera. Fotos recebidas pelo WhatsApp costumam perder.")
                    else listOf(n.camera, n.lente, n.focal, n.abertura, n.velocidade, n.iso).forEachIndexed { i, v -> campos[i].setText(v.orEmpty()) }
                }
            }
        }
    }

    // ---------- exportação ----------

    private fun exportar() {
        if (ocupado || projeto.blocos.isEmpty()) return
        val p = projeto
        val ampliadas = p.blocos.count { Layout.faltaPixel(it, p.formato.altura) } + p.soltas.count { Layout.faltaPixel(it) }
        if (ampliadas > 0) {
            AlertDialog.Builder(this).setTitle("Vai perder nitidez")
                .setMessage((if (ampliadas == 1) "Uma foto não tem" else "$ampliadas fotos não têm") + " pixels suficientes para o tamanho escolhido e vai ser ampliada. Diminua o zoom ou a foto solta, ocupe menos slides ou use um estilo com margem.")
                .setPositiveButton("Voltar e ajustar") { _, _ ->
                    val i = p.blocos.indexOfFirst { Layout.faltaPixel(it, p.formato.altura) }
                    if (i >= 0) escolher(i) else p.soltas.firstOrNull { Layout.faltaPixel(it) }?.let { escolherSolta(it.id) }
                }
                .setNegativeButton("Exportar assim") { _, _ -> gerar(p) }.show()
        } else gerar(p)
    }

    private fun gerar(p: Projeto) {
        ocupado = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val d = AlertDialog.Builder(this).setTitle("Exportando").setMessage("Preparando").setCancelable(false).show()
        trabalho.execute {
            val r = try { Result.success(Exportador.exportar(applicationContext, fotos, p) { n, t -> runOnUiThread { d.setMessage("Slide $n de $t") } }) }
            catch (e: Throwable) { Result.failure(e) }
            runOnUiThread {
                ocupado = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (isDestroyed) return@runOnUiThread
                d.dismiss()
                r.onSuccess { exportado(it) }.onFailure {
                    val m = if (it is OutOfMemoryError) "Faltou memória para abrir uma das fotos. Feche outros apps e tente de novo."
                    else "Nada foi salvo. Confira se as fotos ainda estão na galeria e se há espaço no celular.\n\nDetalhe: ${it.message ?: it.javaClass.simpleName}"
                    AlertDialog.Builder(this).setTitle("A exportação parou").setMessage(m).setPositiveButton("Fechar", null).show()
                }
            }
        }
    }

    private fun exportado(uris: List<Uri>) {
        AlertDialog.Builder(this).setTitle(if (uris.size == 1) "1 slide na galeria" else "${uris.size} slides na galeria")
            .setMessage("Estão em Pictures/${Exportador.PASTA}, na ordem do carrossel." + if (uris.size > 1) " Se o Instagram abrir só o primeiro, crie o post por lá e escolha os outros na galeria." else "")
            .setPositiveButton("Abrir no Instagram") { _, _ -> Exportador.enviar(this, uris) }
            .setNegativeButton("Fechar", null).show()
    }

    // ---------- tela ----------

    private fun montarTela() {
        val pintor = PintorDePrevia(assets, fotos)
        mesa = Mesa(this, pintor).apply {
            aoEscolher = ::escolher
            aoEscolherSolta = ::escolherSolta
            aoMudar = ::enquadrar
        }
        passador = Passador(this, pintor).apply { visibility = View.GONE }
        vazio = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(28), 0, dp(28), dp(24)); setBackgroundColor(COR_MESA)
            addView(p.titulo("Projeto sem fotos", 30f))
            addView(texto("Escolha as fotos deste carrossel. O projeto é salvo sozinho.", 16f, -1).apply { setPadding(0, dp(12), 0, dp(24)) })
            addView(botao("Escolher fotos", cheio = true) { escolherFotos() }, LinearLayout.LayoutParams(-2, dp(52)))
            addView(botao("Começar com fundo liso") { porLiso(3) }.apply { setPadding(0, 0, dp(14), 0) })
        }
        val palco = FrameLayout(this).apply { addView(mesa, FrameLayout.LayoutParams(-1, -1)); addView(vazio, FrameLayout.LayoutParams(-1, -1)); addView(passador, FrameLayout.LayoutParams(-1, -1)) }
        barra = p.linha().apply { setPadding(dp(8), dp(4), dp(8), dp(4)) }
        aviso = texto("", 13f, fraco).apply { setPadding(dp(16), dp(10), dp(16), dp(6)); minLines = 2; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        filme = p.linha(); estilos = p.linha(); papeis = p.linha().apply { minimumHeight = dp(48) }; acoes = p.linha()
        painel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(aviso)
            for (l in listOf(filme, estilos, papeis, acoes)) addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; setPadding(dp(12), dp(2), dp(12), dp(2)); addView(l) })
        }
        editor = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(barra, LinearLayout.LayoutParams(-1, -2)); addView(palco, LinearLayout.LayoutParams(-1, 0, 1f)); addView(painel, LinearLayout.LayoutParams(-1, -2))
        }
        inicio = Inicio(this, p, pintor, atualizador, acoesDoInicio)
        val raiz = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt()); addView(editor, FrameLayout.LayoutParams(-1, -1)); addView(inicio, FrameLayout.LayoutParams(-1, -1))
            setOnApplyWindowInsetsListener { v, i ->
                if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { v.setPadding(it.left, it.top, it.right, it.bottom) }
                else @Suppress("DEPRECATION") v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
                i
            }
        }
        setContentView(raiz)
    }

    private fun verPrevia(v: Boolean) {
        if (v) { passador.projeto = projeto; passador.posicao = projeto.inicio(maxOf(0, escolhido)).toFloat() }
        passador.visibility = if (v) View.VISIBLE else View.GONE
        atualizar()
    }

    private fun atualizar() {
        val temFoto = projeto.blocos.isNotEmpty()
        if (!temFoto) passador.visibility = View.GONE
        val vendo = passador.visibility == View.VISIBLE
        mesa.mostrar(projeto, escolhido, solta)
        vazio.visibility = if (temFoto) View.GONE else View.VISIBLE
        painel.visibility = if (temFoto && !vendo) View.VISIBLE else View.GONE

        barra.removeAllViews()
        if (vendo) {
            barra.addView(botao("Voltar a editar") { verPrevia(false) }); barra.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        } else {
            barra.addView(p.icone(R.drawable.ic_voltar, "Voltar aos projetos") { irParaInicio() })
            for (f in Formato.entries) barra.addView(botao(f.rotulo, marcado = f == projeto.formato) { mudar(projeto.comFormato(f)) }.apply { contentDescription = "Formato ${f.rotulo}"; setPadding(dp(8), 0, dp(8), 0) })
            barra.addView(p.folga())
            if (desfazer.isNotEmpty()) barra.addView(p.icone(R.drawable.ic_desfazer, "Desfazer") { voltarAtras() })
            if (temFoto) barra.addView(botao("Prévia") { verPrevia(true) })
        }
        if (temFoto) barra.addView(botao("Exportar", cheio = true) { exportar() })
        if (!temFoto) return

        montarFilme(); informar()
        estilos.removeAllViews(); papeis.removeAllViews(); acoes.removeAllViews()
        val s = soltaAtual()
        if (s != null) { painelDaSolta(s); return }
        val b = atual() ?: return
        if (b.liso) estilos.addView(texto("Slide liso", 15f, branco).apply { setPadding(dp(14), 0, 0, 0); gravity = Gravity.CENTER_VERTICAL; minHeight = dp(48) })
        else for (e in Estilo.entries) estilos.addView(botao(e.rotulo, marcado = e == b.estilo) { mudarBloco { it.copy(estilo = e) } })
        val usaPapel = b.estilo == Estilo.MOLDURA || b.estilo == Estilo.POLAROID || b.estilo == Estilo.MINIMA
        // a linha guarda o lugar mesmo vazia, para a foto não mudar de tamanho ao trocar de estilo
        if (b.estilo.temFicha) papeis.addView(botao("Dados") { editarFicha() }.apply { contentDescription = "Dados da câmera" })
        if (usaPapel) {
            papeis.addView(texto("Fundo", 14f, fraco).apply { setPadding(dp(12), 0, dp(8), 0) })
            for (p in Papel.entries) papeis.addView(botao(p.rotulo, marcado = p == b.papel) { mudarBloco { it.copy(papel = p) } })
        }
        acoes.addView(botao("−", ativo = b.slides > 1) { mudarBloco { it.copy(slides = it.slides - 1) } }.apply { contentDescription = "Ocupar um slide a menos" })
        acoes.addView(texto(if (b.slides == 1) "1 slide" else "${b.slides} slides", 15f, branco).apply { gravity = Gravity.CENTER; minWidth = dp(64) })
        acoes.addView(botao("+", ativo = projeto.slides < MAX_SLIDES) { mudarBloco { it.copy(slides = it.slides + 1) } }.apply { contentDescription = "Ocupar um slide a mais" })
        acoes.addView(botao("Antes", ativo = escolhido > 0) { trocarLugar(-1) }.apply { contentDescription = "Mover foto para antes" })
        acoes.addView(botao("Depois", ativo = escolhido < projeto.blocos.lastIndex) { trocarLugar(1) }.apply { contentDescription = "Mover foto para depois" })
        acoes.addView(botao("Remover") { remover() })
    }

    private fun painelDaSolta(s: Solta) {
        for (b in Borda.entries) estilos.addView(botao(b.rotulo, marcado = b == s.borda) { mudarSolta { it.copy(borda = b) } })
        val x = projeto.centro(s)
        papeis.addView(botao("Corte anterior", ativo = projeto.corteVizinho(x, -1) != null) { irAoCorte(-1) })
        papeis.addView(botao("Próximo corte", ativo = projeto.corteVizinho(x, 1) != null) { irAoCorte(1) })
        val i = projeto.soltas.indexOfFirst { it.id == s.id }
        acoes.addView(botao("Para frente", ativo = i < projeto.soltas.lastIndex) { mudarOrdem(true) })
        acoes.addView(botao("Para trás", ativo = i > 0) { mudarOrdem(false) })
        acoes.addView(botao("Remover") { remover() })
    }

    /** Diz se há pixels de sobra para o enquadramento atual. */
    private fun informar() {
        val f = soltaAtual()
        if (f != null) {
            val ruim = Layout.faltaPixel(f)
            dizer(if (ruim) "Faltam pixels: a foto seria ampliada %.1f vezes. Diminua com dois dedos.".format(LOCAL, Layout.ampliacao(f)) else "Foto solta. Arraste para mover e use dois dedos para o tamanho. Ela gruda de leve nos cortes.", ruim)
            return
        }
        val b = atual() ?: return
        if (b.liso) { dizer("Toque em Adicionar para pôr fotos soltas, em qualquer lugar, até em cima dos cortes.", false); return }
        val h = projeto.formato.altura
        val a = Layout.ampliacao(b, h)
        val falta = Layout.faltaPixel(b, h)
        val n = Layout.slidesSemAmpliar(b, h)
        val s = when {
            falta && n >= 1 && b.zoom <= 1.0 -> "Faltam pixels: a foto seria ampliada %.1f vezes. Ela enche até %s.".format(LOCAL, a, if (n == 1) "1 slide" else "$n slides")
            falta && b.zoom > 1.0 -> "Faltam pixels: a foto seria ampliada %.1f vezes. Diminua o zoom.".format(LOCAL, a)
            falta -> "Faltam pixels: a foto seria ampliada %.1f vezes. Tente Moldura ou Mínima.".format(LOCAL, a)
            b.estilo.temFicha && b.ficha.vazia() -> "Esta foto veio sem os dados da câmera. Toque em Dados para preencher."
            else -> "${b.fotoW} × ${b.fotoH}, com pixels de sobra. Arraste a foto ou use dois dedos para enquadrar. Arraste o fundo cinza para passar."
        }
        dizer(s, falta)
    }

    private fun dizer(s: String, alerta: Boolean) {
        aviso.setTextColor(if (alerta) COR_FILME else fraco)
        if (aviso.text.toString() != s) aviso.text = s
    }

    private fun montarFilme() {
        if (projeto.blocos.isEmpty()) return
        filme.removeAllViews()
        projeto.blocos.forEachIndexed { i, b ->
            filme.addView(ImageView(this).apply {
                if (!b.liso) setImageBitmap(fotos.miniatura(b.uri))
                scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(if (b.liso) b.papel.cor else 0xFF2A2A2A.toInt())
                contentDescription = "${if (b.liso) "Slide liso" else "Foto"} ${i + 1}, ${b.slides} slide${if (b.slides > 1) "s" else ""}"
                val marcado = i == escolhido && solta == null
                isSelected = marcado
                if (marcado) foreground = GradientDrawable().apply { setStroke(dp(3), COR_FILME) }
                setOnClickListener { escolher(i) }
            }, LinearLayout.LayoutParams(dp(44) + dp(18) * minOf(b.slides - 1, 6), dp(56)).apply { marginEnd = dp(4) })
        }
        filme.addView(botao("Adicionar") {}.apply {
            setOnClickListener { v ->
                PopupMenu(this@MainActivity, v).apply {
                    menu.add("Foto em slide próprio").setOnMenuItemClickListener { escolherFotos(); true }
                    menu.add("Foto solta por cima").setOnMenuItemClickListener { escolherFotos(soltas = true); true }
                    menu.add("Slide liso").setOnMenuItemClickListener { porLiso(1); true }
                }.show()
            }
        }, LinearLayout.LayoutParams(-2, dp(56)))
    }

    private fun avisar(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private companion object {
        const val PEDIDO_FOTOS = 1
        const val MAX_SOLTAS = 30
        const val ABERTO = "aberto"
        val LOCAL: Locale = Locale.forLanguageTag("pt-BR")
    }
}
