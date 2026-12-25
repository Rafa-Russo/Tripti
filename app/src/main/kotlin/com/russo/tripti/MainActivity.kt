package com.russo.tripti

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.Estilo
import com.russo.tripti.core.Ficha
import com.russo.tripti.core.Formato
import com.russo.tripti.core.Layout
import com.russo.tripti.core.MAX_SLIDES
import com.russo.tripti.core.Papel
import com.russo.tripti.core.Projeto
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
    private val desfazer = ArrayDeque<Projeto>()
    private var antesDoGesto: Projeto? = null
    private var ocupado = false
    private var proximoId = 1L

    private val branco = 0xFFF4F4F4.toInt()
    private val fraco = 0xFFB0B0B0.toInt()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---------- ciclo de vida ----------

    override fun onCreate(estado: Bundle?) {
        super.onCreate(estado)
        fotos = Fotos(contentResolver) { mesa.invalidate(); passador.invalidate(); montarFilme() }
        projeto = Rascunho.abrir(this)
        proximoId = (projeto.blocos.maxOfOrNull { it.id } ?: 0) + 1
        escolhido = if (projeto.blocos.isEmpty()) -1 else 0
        montarTela()
        atualizar()
        if (estado == null) receber(intent)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); receber(i) }

    override fun onStop() { super.onStop(); Rascunho.salvar(this, projeto) }

    override fun onDestroy() { super.onDestroy(); fotos.fechar(); trabalho.shutdown() }

    @Deprecated("O gesto de voltar fecha a prévia antes de fechar o app")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (passador.visibility == View.VISIBLE) verPrevia(false) else super.onBackPressed()
    }

    // ---------- fotos ----------

    private fun escolherFotos() {
        val livres = MAX_SLIDES - projeto.slides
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
        if (pedido != PEDIDO_FOTOS || resultado != RESULT_OK || d == null) return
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
        adicionar(l.filter { it.scheme == "content" && it.authority?.startsWith(packageName) != true })
    }

    private fun adicionar(uris: List<Uri>) {
        val livres = MAX_SLIDES - projeto.slides
        val l = uris.take(livres)
        if (l.isEmpty()) return
        l.forEach { runCatching { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        fotos.esquecerFalhas()
        val id = proximoId; proximoId += l.size
        fotos.importar(l, id) { novos, erros ->
            if (isDestroyed) return@importar
            val cabem = novos.take(MAX_SLIDES - projeto.slides)
            if (cabem.isNotEmpty()) { val n = projeto.blocos.size; mudar(projeto.copy(blocos = projeto.blocos + cabem), n) }
            when {
                erros > 0 -> avisar(if (erros == 1) "Uma foto não abriu. Se for RAW, exporte em JPEG antes." else "$erros fotos não abriram. Se forem RAW, exporte em JPEG antes.")
                uris.size > cabem.size -> avisar("Entraram ${cabem.size} fotos. O limite do Instagram é $MAX_SLIDES slides.")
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
        mudar(projeto.copy(blocos = projeto.blocos.toMutableList().also { it[escolhido] = f(b) }))
    }

    private fun escolher(i: Int) { escolhido = i; atualizar() }

    /** O gesto inteiro vira um só passo no Desfazer. */
    private fun enquadrar(b: Bloco, soltou: Boolean) {
        val antes = antesDoGesto ?: projeto.also { antesDoGesto = it }
        projeto = projeto.copy(blocos = projeto.blocos.toMutableList().also { it[escolhido] = b })
        if (!soltou) { informar(); return }
        antesDoGesto = null
        desfazer.addLast(antes); if (desfazer.size > 40) desfazer.removeFirst()
        atualizar()
    }

    private fun trocarLugar(d: Int) {
        val j = escolhido + d
        if (escolhido < 0 || j !in projeto.blocos.indices) return
        mudar(projeto.copy(blocos = projeto.blocos.toMutableList().also { val t = it[j]; it[j] = it[escolhido]; it[escolhido] = t }), j)
    }

    private fun remover() {
        if (escolhido < 0) return
        val l = projeto.blocos.toMutableList().also { it.removeAt(escolhido) }
        mudar(projeto.copy(blocos = l), if (l.isEmpty()) -1 else minOf(escolhido, l.lastIndex))
    }

    private fun voltarAtras() {
        val p = desfazer.removeLastOrNull() ?: return
        projeto = p; escolhido = if (p.blocos.isEmpty()) -1 else escolhido.coerceIn(0, p.blocos.lastIndex)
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
        val ampliadas = p.blocos.count { Layout.faltaPixel(it, p.formato.altura) }
        if (ampliadas > 0) {
            AlertDialog.Builder(this).setTitle("Vai perder nitidez")
                .setMessage((if (ampliadas == 1) "Uma foto não tem" else "$ampliadas fotos não têm") + " pixels suficientes para o tamanho escolhido e vai ser ampliada. Diminua o zoom, ocupe menos slides ou use um estilo com margem.")
                .setPositiveButton("Voltar e ajustar") { _, _ -> escolhido = p.blocos.indexOfFirst { Layout.faltaPixel(it, p.formato.altura) }; atualizar() }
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
            aoEnquadrar = ::enquadrar
        }
        passador = Passador(this, pintor).apply { visibility = View.GONE }
        vazio = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(28), 0, dp(28), dp(24)); setBackgroundColor(COR_MESA)
            addView(texto("Monte um carrossel sem perder qualidade", 30f, 0xFFFFFFFF.toInt()).apply { typeface = Typeface.createFromAsset(assets, "fontes/BarlowCondensed-SemiBold.ttf") })
            addView(texto("Cada foto pode ocupar um ou vários slides seguidos. Os originais não são alterados.", 16f, 0xFFFFFFFF.toInt()).apply { setPadding(0, dp(12), 0, dp(24)) })
            addView(botao("Escolher fotos", cheio = true) { escolherFotos() }, LinearLayout.LayoutParams(-2, dp(52)))
        }
        val palco = FrameLayout(this).apply { addView(mesa, FrameLayout.LayoutParams(-1, -1)); addView(vazio, FrameLayout.LayoutParams(-1, -1)); addView(passador, FrameLayout.LayoutParams(-1, -1)) }
        barra = linha().apply { setPadding(dp(8), dp(4), dp(8), dp(4)) }
        aviso = texto("", 13f, fraco).apply { setPadding(dp(16), dp(10), dp(16), dp(6)); minLines = 2; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        filme = linha(); estilos = linha(); papeis = linha().apply { minimumHeight = dp(48) }; acoes = linha()
        painel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(aviso)
            for (l in listOf(filme, estilos, papeis, acoes)) addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; setPadding(dp(12), dp(2), dp(12), dp(2)); addView(l) })
        }
        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF000000.toInt())
            addView(barra, LinearLayout.LayoutParams(-1, -2)); addView(palco, LinearLayout.LayoutParams(-1, 0, 1f)); addView(painel, LinearLayout.LayoutParams(-1, -2))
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
        mesa.mostrar(projeto, escolhido)
        vazio.visibility = if (temFoto) View.GONE else View.VISIBLE
        painel.visibility = if (temFoto && !vendo) View.VISIBLE else View.GONE

        barra.removeAllViews()
        if (vendo) {
            barra.addView(botao("Voltar a editar") { verPrevia(false) }); barra.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        } else {
            for (f in Formato.entries) barra.addView(botao(f.rotulo, marcado = f == projeto.formato) { mudar(projeto.copy(formato = f)) }.apply { contentDescription = "Formato ${f.rotulo}" })
            barra.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            if (desfazer.isNotEmpty()) barra.addView(botao("Desfazer") { voltarAtras() })
            if (temFoto) barra.addView(botao("Prévia") { verPrevia(true) })
        }
        if (temFoto) barra.addView(botao("Exportar", cheio = true) { exportar() })
        if (!temFoto) return

        montarFilme(); informar()
        val b = atual() ?: return
        estilos.removeAllViews()
        for (e in Estilo.entries) estilos.addView(botao(e.rotulo, marcado = e == b.estilo) { mudarBloco { it.copy(estilo = e) } })
        papeis.removeAllViews()
        val usaPapel = b.estilo == Estilo.MOLDURA || b.estilo == Estilo.POLAROID || b.estilo == Estilo.MINIMA
        // a linha guarda o lugar mesmo vazia, para a foto não mudar de tamanho ao trocar de estilo
        if (b.estilo.temFicha) papeis.addView(botao("Dados") { editarFicha() }.apply { contentDescription = "Dados da câmera" })
        if (usaPapel) {
            papeis.addView(texto("Fundo", 14f, fraco).apply { setPadding(dp(12), 0, dp(8), 0) })
            for (p in Papel.entries) papeis.addView(botao(p.rotulo, marcado = p == b.papel) { mudarBloco { it.copy(papel = p) } })
        }
        acoes.removeAllViews()
        acoes.addView(botao("−", ativo = b.slides > 1) { mudarBloco { it.copy(slides = it.slides - 1) } }.apply { contentDescription = "Ocupar um slide a menos" })
        acoes.addView(texto(if (b.slides == 1) "1 slide" else "${b.slides} slides", 15f, branco).apply { gravity = Gravity.CENTER; minWidth = dp(64) })
        acoes.addView(botao("+", ativo = projeto.slides < MAX_SLIDES) { mudarBloco { it.copy(slides = it.slides + 1) } }.apply { contentDescription = "Ocupar um slide a mais" })
        acoes.addView(botao("Antes", ativo = escolhido > 0) { trocarLugar(-1) }.apply { contentDescription = "Mover foto para antes" })
        acoes.addView(botao("Depois", ativo = escolhido < projeto.blocos.lastIndex) { trocarLugar(1) }.apply { contentDescription = "Mover foto para depois" })
        acoes.addView(botao("Remover") { remover() })
    }

    /** Diz se há pixels de sobra para o enquadramento atual. */
    private fun informar() {
        val b = atual() ?: return
        val h = projeto.formato.altura
        val a = Layout.ampliacao(b, h)
        val falta = Layout.faltaPixel(b, h)
        val n = Layout.slidesSemAmpliar(b, h)
        aviso.setTextColor(if (falta) COR_FILME else fraco)
        val s = when {
            falta && n >= 1 && b.zoom <= 1.0 -> "Faltam pixels: a foto seria ampliada %.1f vezes. Ela enche até %s.".format(LOCAL, a, if (n == 1) "1 slide" else "$n slides")
            falta && b.zoom > 1.0 -> "Faltam pixels: a foto seria ampliada %.1f vezes. Diminua o zoom.".format(LOCAL, a)
            falta -> "Faltam pixels: a foto seria ampliada %.1f vezes. Tente Moldura ou Mínima.".format(LOCAL, a)
            b.estilo.temFicha && b.ficha.vazia() -> "Esta foto veio sem os dados da câmera. Toque em Dados para preencher."
            else -> "${b.fotoW} × ${b.fotoH}, com pixels de sobra. Arraste e use dois dedos para enquadrar."
        }
        if (aviso.text.toString() != s) aviso.text = s
    }

    private fun montarFilme() {
        if (projeto.blocos.isEmpty()) return
        filme.removeAllViews()
        projeto.blocos.forEachIndexed { i, b ->
            filme.addView(ImageView(this).apply {
                setImageBitmap(fotos.miniatura(b.uri)); scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFF2A2A2A.toInt())
                contentDescription = "Foto ${i + 1}, ${b.slides} slide${if (b.slides > 1) "s" else ""}"
                isSelected = i == escolhido
                if (i == escolhido) foreground = GradientDrawable().apply { setStroke(dp(3), COR_FILME) }
                setOnClickListener { escolher(i) }
            }, LinearLayout.LayoutParams(dp(44) + dp(18) * minOf(b.slides - 1, 6), dp(56)).apply { marginEnd = dp(4) })
        }
        filme.addView(botao("Adicionar") { escolherFotos() }, LinearLayout.LayoutParams(-2, dp(56)))
    }

    // ---------- peças ----------

    private fun linha() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

    private fun texto(s: String, t: Float, cor: Int) = TextView(this).apply { text = s; textSize = t; setTextColor(cor) }

    private fun botao(s: String, cheio: Boolean = false, marcado: Boolean = false, ativo: Boolean = true, acao: () -> Unit) = TextView(this).apply {
        text = s; textSize = 15f; gravity = Gravity.CENTER; minHeight = dp(48); minWidth = dp(48); setPadding(dp(14), 0, dp(14), 0)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(when { cheio -> 0xFF000000.toInt(); !ativo -> 0xFF5E5E5E.toInt(); marcado -> COR_FILME; else -> branco })
        val fundo = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(if (cheio) COR_FILME else 0) }
        background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), fundo, GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(-1) })
        isEnabled = ativo; isSelected = marcado
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(v: View, n: android.view.accessibility.AccessibilityNodeInfo) { super.onInitializeAccessibilityNodeInfo(v, n); n.className = "android.widget.Button" }
        }
        setOnClickListener { acao() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48))
    }

    private fun avisar(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private companion object {
        const val PEDIDO_FOTOS = 1
        val LOCAL: Locale = Locale.forLanguageTag("pt-BR")
    }
}
