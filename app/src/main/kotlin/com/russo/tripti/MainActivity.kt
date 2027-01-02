package com.russo.tripti

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.Cores
import com.russo.tripti.core.Ficha
import com.russo.tripti.core.Filme
import com.russo.tripti.core.Formato
import com.russo.tripti.core.Divisao
import com.russo.tripti.core.FotoDoModelo
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Layout
import com.russo.tripti.core.Letreiro
import com.russo.tripti.core.MAX_SLIDES
import com.russo.tripti.core.Modelo
import com.russo.tripti.core.Montador
import com.russo.tripti.core.Papel
import com.russo.tripti.core.Projeto
import com.russo.tripti.core.Solta
import com.russo.tripti.core.Texto
import com.russo.tripti.core.Vao
import com.russo.tripti.core.Video
import com.russo.tripti.core.VideoNoSlide
import com.russo.tripti.core.comoModelo
import com.russo.tripti.core.esvaziar
import com.russo.tripti.core.idsDoSlide
import com.russo.tripti.core.por
import com.russo.tripti.core.preencher
import com.russo.tripti.core.semVagos
import com.russo.tripti.core.slidesDoPost
import com.russo.tripti.core.temFoto
import com.russo.tripti.core.celulasDe
import com.russo.tripti.core.comGrade
import com.russo.tripti.core.vagos
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private lateinit var fotos: Fotos
    private lateinit var filmador: Filmador
    private lateinit var tocador: Tocador
    private lateinit var mesa: Mesa
    private lateinit var passador: Passador
    /** A capa na grade do perfil, por cima da prévia. */
    private lateinit var grade: Grade
    private lateinit var telaDaGrade: View
    private lateinit var acoesDaPrevia: LinearLayout
    private lateinit var botaoDaGrade: TextView
    private lateinit var botaoDoStory: TextView
    private lateinit var vazio: View
    private lateinit var painel: Painel
    private lateinit var aviso: TextView
    private lateinit var barra: LinearLayout
    private val trabalho = Executors.newSingleThreadExecutor()

    private var projeto = Projeto()
    private var escolhido = -1
    private var solta: Long? = null
    /** Para onde vão as fotos do seletor aberto agora. */
    private enum class Destino { SLIDES, SOLTAS, TROCA, ESPACO, ESPACOS }
    private var destino = Destino.SLIDES
    /** Espaço vazio que espera a escolha do seletor aberto agora. */
    private var alvo = 0L
    /** Modelo recém-aberto, do jeito que veio. Se a pessoa sair sem mudar nada, não vira projeto. */
    private var intacto: Projeto? = null
    /** O modelo veio da galeria, e não de um projeto da pessoa. */
    private var daGaleria = false
    private val desfazer = ArrayDeque<Projeto>()
    /** O que o Desfazer tirou, do mais antigo para o mais novo. Some na primeira mudança nova. */
    private val refazer = ArrayDeque<Projeto>()
    private var antesDoGesto: Projeto? = null
    private var ocupado = false
    private var proximoId = 1L

    private lateinit var p: Pecas
    /** Mede as letras de um texto por cima. */
    private val medidor by lazy { PincelAndroid(assets) }
    private lateinit var projetos: Projetos
    private lateinit var atualizador: Atualizador
    private lateinit var inicio: Inicio
    private lateinit var configuracoes: Configuracoes
    private lateinit var galeria: Galeria
    private lateinit var prefs: Preferencias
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
        prefs = Preferencias(this)
        atualizador = Atualizador(this)
        filmador = Filmador(applicationContext)
        tocador = Tocador(applicationContext, filmador, ::naoTocou) { mesa.invalidate(); passador.invalidate(); painel.andouOVideo() }
        fotos = Fotos(contentResolver, filmador) { mesa.invalidate(); passador.invalidate(); grade.invalidate(); if (aberto != null) painel.redesenhar() else inicio.redesenhar() }
        montarTela()
        fotos.aoTerCores = { if (aberto != null) painel.coresProntas() }
        estado?.getString(DESTINO)?.let { d -> destino = Destino.entries.firstOrNull { it.name == d } ?: Destino.SLIDES }
        alvo = estado?.getLong(ALVO) ?: 0L
        // volta ao projeto aberto se o Android tiver encerrado o app em segundo plano
        val volta = estado?.getString(ABERTO)?.let(projetos::abrir)
        if (volta != null) abrir(volta) else irParaInicio()
        if (estado == null) receber(intent)
        inicio.postDelayed({ if (!isDestroyed) inicio.buscarVersao() }, 4000)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); receber(i) }

    override fun onSaveInstanceState(e: Bundle) { super.onSaveInstanceState(e); guardar(); e.putString(ABERTO, aberto?.id); e.putString(DESTINO, destino.name); e.putLong(ALVO, alvo) }

    override fun onStop() { super.onStop(); tocador.parar(); guardar() }

    override fun onDestroy() { super.onDestroy(); fotos.fechar(); painel.fechar(); atualizador.fechar(); trabalho.shutdown() }

    @Deprecated("O gesto de voltar fecha a prévia, depois o projeto, depois o app")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (configuracoes.visibility == View.VISIBLE) fecharConfiguracoes() else if (galeria.visibility == View.VISIBLE) galeria.visibility = View.GONE else if (telaDaGrade.visibility == View.VISIBLE) verGrade(false) else if (passador.visibility == View.VISIBLE) verPrevia(false) else if (aberto != null) irParaInicio() else super.onBackPressed()
    }

    // ---------- projetos ----------

    private fun abrir(s: Salvo) {
        aberto = s; projeto = s.projeto.umSom()
        proximoId = ((projeto.blocos.map { it.id } + projeto.soltas.map { it.id }).maxOrNull() ?: 0) + 1
        solta = null; intacto = null
        escolhido = if (projeto.blocos.isEmpty()) -1 else 0
        desfazer.clear(); refazer.clear(); antesDoGesto = null
        passador.visibility = View.GONE; telaDaGrade.visibility = View.GONE
        inicio.visibility = View.GONE; configuracoes.visibility = View.GONE; galeria.visibility = View.GONE; editor.visibility = View.VISIBLE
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
        // só olhou o modelo: volta para onde estava, e nenhum projeto fica para trás
        val soOlhou = intacto != null && projeto == intacto
        if (soOlhou) aberto?.let { projetos.apagar(it.id); aberto = null }
        if (!guardar()) { avisar("Não consegui salvar o projeto. Libere espaço no celular e tente de novo."); return }
        tocador.parar()
        aberto = null; projeto = Projeto(); escolhido = -1; desfazer.clear(); refazer.clear()
        editor.visibility = View.GONE; inicio.visibility = View.VISIBLE
        inicio.mostrar(projetos.listar())
        if (soOlhou && daGaleria) galeria.visibility = View.VISIBLE
    }

    private fun comecar() { abrir(projetos.novo(projetos.listar().map { it.nome })) }

    private fun fecharConfiguracoes() { configuracoes.visibility = View.GONE; inicio.mostrar(projetos.listar()) }

    private val acoesDoInicio = object : Inicio.Acoes {
        override fun configurar() { configuracoes.mostrar(); configuracoes.visibility = View.VISIBLE }
        override fun novo() { comecar(); escolherFotos() }
        override fun modelos() { galeria.visibility = View.VISIBLE }
        override fun novoLiso() { comecar(); porLiso(3) }
        override fun novoStory() { comecar(); projeto = projeto.copy(formato = Formato.F916); porLiso(1) }
        override fun abrir(s: Salvo) = this@MainActivity.abrir(s)
        override fun duplicar(s: Salvo) { projetos.duplicar(s, projetos.listar().map { it.nome }); inicio.mostrar(projetos.listar()) }
        override fun usarComoModelo(s: Salvo) = comecarCom(s.projeto.comoModelo())
        override fun renomear(s: Salvo) {
            val campo = EditText(this@MainActivity).apply { setText(s.nome); setSingleLine(); selectAll(); contentDescription = "Nome do projeto" }
            val moldura = FrameLayout(this@MainActivity).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(campo) }
            AlertDialog.Builder(this@MainActivity).setTitle("Renomear projeto").setView(moldura)
                .setPositiveButton("Salvar") { _, _ ->
                    val n = campo.text.toString().trim().take(60)
                    if (n.isNotEmpty()) { projetos.salvar(s.copy(nome = n)); inicio.mostrar(projetos.listar()) }
                }.setNegativeButton("Cancelar", null).show().setCanceledOnTouchOutside(false)
        }
        override fun apagar(s: Salvo) {
            AlertDialog.Builder(this@MainActivity).setTitle("Apagar ${s.nome}?").setMessage("As fotos e os slides já exportados continuam na galeria.")
                .setPositiveButton("Apagar") { _, _ -> projetos.apagar(s.id); inicio.mostrar(projetos.listar()) }
                .setNegativeButton("Cancelar", null).show()
        }
    }

    // ---------- fotos ----------

    /** Abre o modelo vazio. Cada espaço é preenchido com um toque nele. */
    private fun usarModelo(m: Modelo) { comecarCom(m.vazio(Formato.F34)); daGaleria = true }

    private fun comecarCom(p: Projeto) {
        comecar()
        projeto = p; intacto = p; daGaleria = false
        proximoId = (projeto.blocos.map { it.id } + projeto.soltas.map { it.id }).max() + 1
        escolhido = 0
        painel.irParaEspacos(); atualizar()
    }

    private fun escolherFotos(para: Destino = Destino.SLIDES) {
        destino = para
        val soltas = para == Destino.SOLTAS
        val livres = when (para) {
            Destino.SOLTAS -> MAX_SOLTAS - projeto.soltas.size
            Destino.TROCA -> 1
            Destino.ESPACO -> 1
            Destino.ESPACOS -> projeto.vagos().distinctBy { it.espaco.n }.size
            Destino.SLIDES -> MAX_SLIDES - projeto.slides
        }
        if (soltas && livres <= 0) { avisar("São no máximo $MAX_SOLTAS fotos ou vídeos por cima em cada carrossel."); return }
        if (livres <= 0) { avisar("O carrossel já tem $MAX_SLIDES slides, o máximo do Instagram."); return }
        // um vídeo não passa de um slide para o outro
        val soFotos = para == Destino.ESPACO && projeto.vagos().any { it.id == alvo && !it.emUmSlide } || para == Destino.ESPACOS && projeto.vagos().none { it.emUmSlide }
        val i = if (Build.VERSION.SDK_INT >= 33) {
            Intent(MediaStore.ACTION_PICK_IMAGES).apply { if (soFotos) setType("image/*") // sem tipo, o seletor mostra fotos e vídeos
                if (livres > 1) putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, livres); putExtra("android.provider.extra.PICK_IMAGES_IN_ORDER", true) }
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(if (soFotos) "image/*" else "*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, livres > 1).apply { if (!soFotos) putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*")) }
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, PEDIDO_FOTOS)
    }

    @Deprecated("Suficiente aqui e evita uma biblioteca inteira")
    override fun onActivityResult(pedido: Int, resultado: Int, d: Intent?) {
        if (pedido != PEDIDO_FOTOS) return
        if (resultado != RESULT_OK || d == null) {
            if (projeto.blocos.isEmpty() && desfazer.isEmpty() && refazer.isEmpty()) irParaInicio()
            return
        }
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
        destino = Destino.SLIDES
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

    /** Divide em partes iguais o slide escolhido, se ele ainda estiver vazio, ou um slide novo logo depois. */
    private fun porGrade() {
        val g = Divisao.QUATRO
        if (projeto.soltas.size + g.partes > MAX_SOLTAS) { avisar("São no máximo $MAX_SOLTAS fotos ou vídeos por cima em cada carrossel."); return }
        val n = solta?.let { slideEscolhido()?.let { s -> projeto.blocos.indexOf(projeto.noSlide(s).first) } } ?: escolhido
        val b = projeto.blocos.getOrNull(n)
        val serve = b != null && b.liso && b.slides == 1 && projeto.idsDoSlide(projeto.inicio(n)).size == 1
        if (!serve && projeto.slides >= MAX_SLIDES) { avisar("O carrossel já tem $MAX_SLIDES slides, o máximo do Instagram."); return }
        val i = if (serve) n else n + 1
        val base = if (serve) projeto else projeto.comBlocos(projeto.blocos.toMutableList().also { it.add(i, Bloco.liso(proximoId++, 1, projeto.blocos.lastOrNull { b -> b.liso }?.papel ?: Papel.BRANCO)) })
        solta = null
        painel.irParaGrade()
        mudarGrade(base.blocos[i].id, g, Vao.JUNTAS, base, i)
    }

    private fun mudarGrade(bloco: Long, g: Divisao, vao: Vao, base: Projeto = projeto, i: Int = escolhido) {
        if (base.soltas.size - base.celulasDe(bloco).size + g.partes > MAX_SOLTAS) { avisar("São no máximo $MAX_SOLTAS fotos ou vídeos por cima em cada carrossel."); return }
        val p = base.comGrade(bloco, g, vao, proximoId) ?: return
        proximoId += g.partes
        if (p.soltas.none { it.id == solta }) solta = null
        mudar(p, i)
    }

    private fun paraModelo(b: Bloco, cores: Map<String, List<Int>>) = FotoDoModelo(b.uri, b.fotoW, b.fotoH, b.ficha, cores[b.uri].orEmpty(), b.video)

    /** Põe [b] no espaço em que a pessoa tocou. Se ele não existir mais, por um Desfazer no meio, vale o primeiro vazio. */
    private fun preencherEspaco(b: Bloco, cores: Map<String, List<Int>>) {
        val v = projeto.vagos().firstOrNull { it.id == alvo } ?: projeto.vagos().firstOrNull() ?: return
        if (b.video != null && !v.emUmSlide) { avisar("Este espaço passa de um slide para o outro, então recebe só foto."); return }
        val n = projeto.vagos().size
        val p = projeto.por(v.id, paraModelo(b, cores))
        val i = p.blocos.indexOfFirst { it.id == v.id }
        solta = if (i < 0) v.id else null
        mudar(p, if (i < 0) escolhido else i)
        val iguais = n - p.vagos().size
        if (iguais > 1) avisar("Neste modelo a mesma foto aparece em $iguais espaços. Para mudar um deles, toque nele e em Trocar.")
    }

    /** Várias de uma vez, na ordem em que foram escolhidas. */
    private fun preencherEspacos(novas: List<Bloco>, cores: Map<String, List<Int>>) {
        val (p, fora) = projeto.preencher(novas.map { paraModelo(it, cores) })
        solta = null
        mudar(p)
        if (fora.isNotEmpty()) avisar((if (fora.size == 1) "Uma ficou" else "${fora.size} ficaram") + " de fora: não há mais espaço que sirva.")
    }

    /** Põe outra foto no mesmo lugar, com o mesmo tamanho, estilo e texto. */
    private fun trocarPor(n: Bloco) {
        // um vídeo cabe em um slide só, mesmo quando entra no lugar de uma foto que ocupava vários
        if (solta != null) mudarSolta { s ->
            // foto inteira muda de altura junto com a foto; em um quadro, a nova preenche o mesmo espaço
            s.copy(uri = n.uri, fotoW = n.fotoW, fotoH = n.fotoH, centroX = 0.5, centroY = 0.5, zoom = 1.0, video = n.video)
        } else mudarBloco { it.copy(uri = n.uri, fotoW = n.fotoW, fotoH = n.fotoH, zoom = 1.0, centroX = 0.5, centroY = 0.5, ficha = n.ficha, video = n.video, slides = if (n.video != null) 1 else it.slides) }
    }

    /** Põe as fotos novas sobre os cortes mais próximos do que está à vista, em alturas alternadas. */
    private fun soltar(novas: List<Bloco>) {
        if (projeto.blocos.isEmpty()) return
        var p = projeto
        val centro = mesa.centroVisivel()
        // vários vídeos escolhidos de uma vez, em um slide que ainda não tem nenhum, já entram arrumados
        val filmes = novas.filter { it.video != null }; val aqui = (centro / LARGURA).toInt().coerceIn(0, p.slides - 1)
        if (filmes.size in 2..Video.POR_SLIDE && filmes.size == novas.size && p.videosPorSlide()[aqui] == 0) {
            Layout.grade(filmes.map { it.fotoW.toDouble() / it.fotoH }, p.formato.altura).forEachIndexed { k, q ->
                val b = filmes[k]
                p = p.copy(soltas = p.soltas + p.posicionar(Solta(b.id, b.uri, b.fotoW, b.fotoH, p.blocos[0].id, 0.0, 0.0, minOf(q.w, b.fotoW).toDouble(), video = b.video), aqui * LARGURA + q.x + q.w / 2.0, q.y + q.h / 2.0))
            }
            solta = p.soltas.last().id
            mudar(p)
            mesa.irPara(p.centro(p.soltas.last()))
            return
        }
        val cortes = (1 until p.slides).map { it * LARGURA.toDouble() }.sortedBy { kotlin.math.abs(it - centro) }
        novas.forEachIndexed { k, b ->
            // foto vai para um corte; vídeo, para o slide à vista ou o mais próximo que ainda aceita um
            val cheios = if (b.video == null) null else p.videosPorSlide()
            val x = if (b.video == null) cortes.getOrNull(k % maxOf(1, cortes.size)) ?: centro
            else cheios!!.withIndex().minBy { (n, q) -> (if (q >= Video.POR_SLIDE) 1e9 else 0.0) + kotlin.math.abs((n + 0.5) * LARGURA - centro) }.let { (it.index + 0.5) * LARGURA }
            val alturas = listOf(0.5, 0.3, 0.7)
            // um vídeo que chega onde já há outro entra mais em cima ou mais embaixo, para não cobrir o de baixo inteiro
            val ordem = if (cheios == null) k else cheios[(x / LARGURA).toInt()]
            val y = p.formato.altura * (if (novas.size == 1 && ordem == 0) 0.5 else alturas[(if (cheios == null) k else if (novas.size == 1) ordem else ordem + 1) % 3])
            p = p.copy(soltas = p.soltas + p.posicionar(Solta(b.id, b.uri, b.fotoW, b.fotoH, p.blocos[0].id, 0.0, 0.0, Layout.larguraInicial(b.fotoW, b.fotoH), video = b.video), x, y))
        }
        solta = p.soltas.last().id
        mudar(p)
        mesa.irPara(p.centro(p.soltas.last()))
    }

    private fun adicionar(uris: List<Uri>) {
        // foto por cima e troca só fazem sentido com um carrossel aberto
        val para = if (projeto.blocos.isEmpty() || (destino == Destino.ESPACO || destino == Destino.ESPACOS) && projeto.vagos().isEmpty()) Destino.SLIDES else destino
        destino = Destino.SLIDES
        val soltas = para == Destino.SOLTAS
        val livres = when (para) {
            Destino.SOLTAS -> MAX_SOLTAS - projeto.soltas.size
            Destino.TROCA -> 1
            Destino.ESPACO -> 1
            Destino.ESPACOS -> projeto.vagos().distinctBy { it.espaco.n }.size
            Destino.SLIDES -> MAX_SLIDES - projeto.slides
        }
        val l = uris.take(livres)
        if (l.isEmpty()) return
        l.forEach { runCatching { contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        fotos.esquecerFalhas()
        val id = proximoId; proximoId += l.size
        val dono = aberto?.id
        fotos.importar(l, id, comCores = para == Destino.ESPACO || para == Destino.ESPACOS) { novos, erros, mudos, cores ->
            if (isDestroyed || aberto?.id != dono) return@importar
            val cabem = if (para == Destino.SLIDES) novos.take(MAX_SLIDES - projeto.slides) else novos
            if (cabem.isNotEmpty()) {
                when (para) {
                    Destino.SOLTAS -> soltar(cabem)
                    Destino.TROCA -> trocarPor(cabem[0])
                    Destino.ESPACO -> preencherEspaco(cabem[0], cores)
                    Destino.ESPACOS -> preencherEspacos(cabem, cores)
                    Destino.SLIDES -> { val n = projeto.blocos.size; solta = null; mudar(projeto.comBlocos(projeto.blocos + cabem), n) }
                }
                guardar()
            }
            val longo = cabem.firstOrNull { it.video != null && it.video!!.duracao > Video.MAX }?.video
            when {
                erros > 0 -> avisar(if (erros == 1) "Um arquivo não abriu. Se for foto RAW, exporte em JPEG antes." else "$erros arquivos não abriram. Se forem fotos RAW, exporte em JPEG antes.")
                mudos > 0 -> avisar(if (mudos == 1) "O som de um vídeo está em um formato que este celular não abre. Ele entrou mudo." else "O som de $mudos vídeos está em formatos que este celular não abre. Eles entraram mudos.")
                longo != null -> avisar("O vídeo tem ${Filme.tempo(longo.duracao)}. Entrou o primeiro minuto, e você muda o trecho na aba Vídeo.")
                para == Destino.ESPACO || para == Destino.ESPACOS -> Unit
                uris.size > cabem.size -> avisar("Entraram ${cabem.size} de ${uris.size}. O limite é de " + if (soltas) "$MAX_SOLTAS fotos ou vídeos por cima." else "$MAX_SLIDES slides, do Instagram.")
            }
        }
    }

    // ---------- edição ----------

    private fun atual(): Bloco? = projeto.blocos.getOrNull(escolhido)

    /** [comSom] é o vídeo que a pessoa acabou de ligar: no slide dele, é ele que fica com o som. */
    private fun mudar(novo: Projeto, i: Int = escolhido, comSom: Long? = null) {
        val p = novo.umSom(comSom)
        if (p !== novo) avisar(if (comSom != null) "O som do outro vídeo deste slide foi desligado." else "Este slide já tem um vídeo com som, então o outro ficou mudo.")
        if (p != projeto) lembrar(projeto)
        projeto = p; escolhido = i.coerceIn(-1, p.blocos.lastIndex)
        atualizar()
    }

    private fun mudarBloco(comSom: Long? = null, f: (Bloco) -> Bloco) {
        val b = atual() ?: return
        mudar(projeto.comBlocos(projeto.blocos.toMutableList().also { it[escolhido] = f(b) }), comSom = comSom)
    }

    private fun escolher(i: Int) { escolhido = i; solta = null; atualizar() }

    /** Chega perto para mexer com o dedo. Em um espaço vazio não, para o modelo continuar inteiro na tela enquanto é preenchido. */
    private fun escolherSolta(id: Long) { solta = id; atualizar(); soltaAtual()?.let { if (!it.vaga && !it.fixa) mesa.irPara(projeto.centro(it)) } }

    private fun soltaAtual() = projeto.soltas.firstOrNull { it.id == solta }

    private fun mudarSolta(comSom: Long? = null, f: (Solta) -> Solta) { val s = soltaAtual() ?: return; mudar(projeto.trocar(projeto.encaixar(f(s))), comSom = comSom) }

    /** O que está escolhido, quando é um vídeo. */
    private fun videoEscolhido(): VideoNoSlide? { val id = solta ?: atual()?.id; return slideEscolhido()?.let { n -> projeto.videosDe(n).firstOrNull { it.id == id } } }

    private fun slideEscolhido(): Int? = if (projeto.blocos.isEmpty()) null else if (solta != null) soltaAtual()?.let(projeto::slideDo) else projeto.inicio(maxOf(0, escolhido))

    /** O gesto inteiro vira um só passo no Desfazer. */
    private fun enquadrar(p: Projeto, soltou: Boolean) {
        val antes = antesDoGesto ?: projeto.also { antesDoGesto = it }
        projeto = p
        if (!soltou) { informar(); return }
        antesDoGesto = null
        projeto = p.umSomSemTirarDe(solta)
        if (projeto !== p) avisar("Este slide já tem um vídeo com som, então este ficou mudo.")
        if (!mesa.dentroDoQuadro) aprendeu(if (soltaAtual()?.fixa == true) DICA_GRADE else if (soltaAtual()?.texto != null) DICA_TEXTO else if (solta != null) DICA_SOLTA else DICA_FOTO)
        lembrar(antes)
        atualizar()
    }

    /** Como em [enquadrar], a régua inteira vira um só passo no Desfazer. */
    private fun girar(id: Long, graus: Double, soltou: Boolean) {
        val s = projeto.soltas.firstOrNull { it.id == id }
        if (s != null) { if (antesDoGesto == null) antesDoGesto = projeto; projeto = projeto.trocar(s.copy(giro = graus)) }
        if (!soltou) { mesa.mostrar(projeto, escolhido, solta); return }
        antesDoGesto?.let { if (it != projeto) lembrar(it) }
        antesDoGesto = null
        atualizar()
    }

    private fun reordenar(de: Int, para: Int) {
        if (de !in projeto.blocos.indices || para !in projeto.blocos.indices) return
        solta = null
        mudar(projeto.comBlocos(projeto.blocos.toMutableList().also { it.add(para, it.removeAt(de)) }), para)
    }

    private fun apagarBloco(i: Int) {
        val b = projeto.blocos.getOrNull(i) ?: return
        if (b.temFoto && b.espaco != null) { tirar(b.id, b.video != null); return }
        confirmar(if (b.liso || b.vago) "Apagar este slide?" else if (b.video != null) "Apagar este vídeo?" else "Apagar esta foto?", if (b.liso || b.vago) (if (projeto.celulasDe(b.id).isNotEmpty()) "As fotos da grade saem junto. Os arquivos continuam na galeria." else "As fotos por cima dele ficam no slide ao lado.") else "O arquivo continua na galeria.") {
            val j = projeto.blocos.indexOfFirst { it.id == b.id }
            if (j < 0) return@confirmar
            val l = projeto.blocos.toMutableList().also { it.removeAt(j) }
            solta = null
            mudar(projeto.comBlocos(l), if (l.isEmpty()) -1 else minOf(j, l.lastIndex))
        }
    }

    private fun apagarSolta(id: Long) {
        val s = projeto.soltas.firstOrNull { it.id == id } ?: return
        fun apagar() { solta = null; mudar(projeto.copy(soltas = projeto.soltas.filter { it.id != id })) }
        // um espaço vazio não tem nada a perder, e o Desfazer traz de volta
        if (s.vaga) apagar()
        else if (s.texto != null) confirmar("Apagar este texto?", "O Desfazer traz de volta.") { apagar() }
        else if (s.espaco != null) tirar(id, s.video != null)
        else confirmar(if (s.video != null) "Apagar este vídeo?" else "Apagar esta foto?", "O arquivo continua na galeria.") { apagar() }
    }

    /** Em um modelo, a lixeira tira a foto e deixa o espaço, para outra entrar. */
    private fun tirar(id: Long, video: Boolean) = confirmar(if (video) "Tirar este vídeo?" else "Tirar esta foto?", "O espaço fica vazio para você escolher outra. O arquivo continua na galeria.", "Tirar") { mudar(projeto.esvaziar(id)) }

    /** Pergunta antes de apagar, a não ser que a pessoa tenha pedido para não perguntar mais. */
    private fun confirmar(titulo: String, detalhe: String, botao: String = "Apagar", apagar: () -> Unit) {
        if (!prefs.perguntarAntesDeApagar) { apagar(); return }
        val nunca = CheckBox(this).apply { text = "Não perguntar de novo"; textSize = 15f; minHeight = dp(48) }
        AlertDialog.Builder(this).setTitle(titulo).setMessage(detalhe)
            .setView(FrameLayout(this).apply { setPadding(dp(18), dp(8), dp(18), 0); addView(nunca) })
            .setPositiveButton(botao) { _, _ ->
                if (nunca.isChecked) { prefs.perguntarAntesDeApagar = false; avisar("Para voltar a perguntar, abra Configurações na tela inicial.") }
                apagar()
            }
            .setNegativeButton("Cancelar", null).show()
    }

    /** Escreve uma linha da Polaroid. */
    private fun editarLegenda(emCima: Boolean) {
        val b = atual() ?: return
        val l = b.linhas()
        escrever(if (emCima) "Linha de cima" else "Linha de baixo", "Texto da linha", if (emCima) l.cima else l.baixo, b.ficha, 60) { t ->
            mudarBloco { it.copy(legenda = it.linhas().let { n -> if (emCima) n.copy(cima = t) else n.copy(baixo = t) }) }
        }
    }

    /** Escreve um texto novo no slide à vista ou, com [id], muda as palavras de um que já existe. */
    private fun escreverTexto(id: Long? = null) {
        if (projeto.blocos.isEmpty()) return
        val s = projeto.soltas.firstOrNull { it.id == id }
        if (s == null && projeto.soltas.size >= MAX_SOLTAS) { avisar("São no máximo $MAX_SOLTAS fotos, vídeos e textos por cima em cada carrossel."); return }
        val n = if (s != null) projeto.slideDo(s) else (mesa.centroVisivel() / LARGURA).toInt().coerceIn(0, projeto.slides - 1)
        val b = projeto.noSlide(n).first
        escrever("Texto", "Texto por cima", s?.texto?.letras.orEmpty(), b.ficha, Texto.MAX_LETRAS, Texto.MAX_LINHAS) { escrito ->
            val t = Texto.arrumar(escrito)
            if (s != null) { if (t.isEmpty()) apagarSolta(s.id) else mudarTexto { it.copy(letras = t) }; return@escrever }
            if (t.isEmpty()) return@escrever
            val x = (n + 0.5) * LARGURA; val y = projeto.formato.altura * (if (b.liso) 0.5 else 0.8)
            // sobre uma foto, a etiqueta garante a leitura; sobre um fundo, basta a letra clara ou escura
            val sobreFoto = !b.liso || projeto.soltas.any { o -> val q = Layout.quadro(projeto, o); x.toInt() in q.x..q.x + q.w && y.toInt() in q.y..q.y + q.h }
            val cor = if (sobreFoto || Cores.tintaSobre(b.fundo) == Cores.tintaSobre(PRETO)) -1 else PRETO
            val nova = projeto.posicionar(Letreiro.por(medidor, Solta(proximoId++, "", 1, 1, b.id, 0.0, 0.0, 1.0), Texto(t, cor = cor, etiqueta = sobreFoto)), x, y)
            solta = nova.id
            mudar(projeto.copy(soltas = projeto.soltas + nova))
            mesa.irPara(x)
        }
    }

    private fun mudarTexto(f: (Texto) -> Texto) = mudarSolta { s -> s.texto?.let { Letreiro.por(medidor, s, f(it)) } ?: s }

    /** Abre um campo de escrita. Os prontos só preenchem o campo, e tudo pode ser mudado antes de salvar. */
    private fun escrever(titulo: String, nome: String, inicial: String, ficha: Ficha, limite: Int, linhas: Int = 1, aoSalvar: (String) -> Unit) {
        val campo = EditText(this).apply {
            setText(inicial)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or (if (linhas > 1) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            if (linhas > 1) maxLines = linhas else setSingleLine()
            setSelection(text.length)
            filters = arrayOf(InputFilter.LengthFilter(limite)); hint = "Escreva algo"; setHintTextColor(0xFF8A8A8A.toInt()); setTextColor(-1)
            contentDescription = nome
        }
        var lugar = false
        fun por(s: String) { campo.setText(s); campo.setSelection(campo.text.length); campo.requestFocus() }
        val prontos = p.linha()
        fun pronto(nome: String, acao: () -> Unit) = prontos.addView(botao(nome, acao = acao).apply { background = p.fundo(0xFF3A3A3A.toInt(), 22) }, LinearLayout.LayoutParams(-2, dp(42)).apply { marginEnd = dp(8) })
        pronto("Local") { lugar = true; campo.hint = "Ex.: Paraty, RJ"; por(""); getSystemService(InputMethodManager::class.java).showSoftInput(campo, 0) }
        ficha.textoDosAjustes().takeIf { it.isNotBlank() }?.let { t -> pronto("Configs") { lugar = false; por(t) } }
        ficha.textoDoEquipamento().takeIf { it.isNotBlank() }?.let { t -> pronto("Câmera") { lugar = false; por(t) } }
        for (t in prefs.lugares) pronto(t) { lugar = true; por(t) }
        val coluna = p.coluna().apply {
            setPadding(dp(22), dp(10), dp(22), 0); addView(campo)
            addView(texto("Prontos para usar e editar", 13f, fraco).apply { setPadding(dp(2), dp(12), 0, dp(8)) })
            addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(prontos) })
        }
        val d = AlertDialog.Builder(this).setTitle(titulo).setView(coluna)
            .setPositiveButton("Salvar") { _, _ ->
                val t = campo.text.toString().trim()
                if (lugar) prefs.lembrarLugar(t.replace('\n', ' '))
                aoSalvar(t)
            }
            .setNegativeButton("Cancelar", null).create()
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.setCanceledOnTouchOutside(false) // um toque fora não pode jogar o texto fora
        d.show(); campo.requestFocus()
    }

    /** Guarda um passo para o Desfazer. O que tinha sido desfeito não encaixa mais depois de uma mudança nova. */
    private fun lembrar(antes: Projeto) { desfazer.addLast(antes); if (desfazer.size > 40) desfazer.removeFirst(); refazer.clear() }

    private fun voltarAtras() = irPara(desfazer, refazer)
    private fun irAdiante() = irPara(refazer, desfazer)

    /** Vai para o último passo de [de] e guarda o de agora em [para]. */
    private fun irPara(de: ArrayDeque<Projeto>, para: ArrayDeque<Projeto>) {
        if (antesDoGesto != null) return // com o dedo no meio de um gesto, o passo dele ainda não existe
        val p = de.removeLastOrNull() ?: return
        para.addLast(projeto)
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
        d.setCanceledOnTouchOutside(false)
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

    /** Exporta o carrossel ou, com [so], um slide dele (ou esse slide em 9:16 quando [story]). */
    private fun exportar(so: Int? = null, story: Boolean = false) {
        if (ocupado || projeto.blocos.isEmpty()) return
        val aqui = so?.let(projeto::idsDoSlide)
        val vagos = projeto.vagos().filter { aqui == null || it.id in aqui }; val vao = projeto.slidesDoPost().filter { so == null || it == so }
        if (vagos.isEmpty()) { conferirPixels(projeto, vao, story); return }
        if (vao.isEmpty()) { avisar(if (so != null) "Este slide ainda está sem foto e sem vídeo." else "Ponha pelo menos uma foto ou vídeo antes de exportar."); return }
        val fora = if (so != null) emptyList() else (0 until projeto.slides).filter { it !in vao }.map { it + 1 }
        AlertDialog.Builder(this).setTitle(if (vagos.size == 1) "Falta 1 espaço" else "Faltam ${vagos.size} espaços")
            .setMessage("No post, os espaços vazios não aparecem: fica só o fundo." + when (fora.size) {
                0 -> ""
                1 -> "\n\nO slide ${fora[0]} está sem nada e fica de fora."
                else -> "\n\nOs slides ${fora.dropLast(1).joinToString(", ")} e ${fora.last()} estão sem nada e ficam de fora."
            })
            .setPositiveButton("Voltar e preencher") { _, _ ->
                arrumar(vagos[0].id)
            }
            .setNegativeButton("Exportar assim") { _, _ -> conferirPixels(projeto.semVagos(), vao, story) }.show()
    }

    /** Sai da prévia, se for o caso, e escolhe o bloco ou a foto por cima que precisa de atenção. */
    private fun arrumar(id: Long) {
        if (passador.visibility == View.VISIBLE) verPrevia(false)
        val i = projeto.blocos.indexOfFirst { it.id == id }
        if (i >= 0) escolher(i) else if (projeto.soltas.any { it.id == id }) escolherSolta(id)
    }

    /** Avisa sobre o que não pode ir ou vai perder qualidade e, se estiver tudo certo, exporta os slides [quais]. */
    private fun conferirPixels(p: Projeto, quais: List<Int>, story: Boolean = false) {
        val cheio = quais.firstOrNull { p.videosPorSlide()[it] > Video.POR_SLIDE }
        if (cheio != null) {
            AlertDialog.Builder(this).setTitle("Vídeos demais no slide ${cheio + 1}").setMessage("Cada slide aceita até ${Video.POR_SLIDE} vídeos. Leve algum para outro slide e exporte de novo.").setPositiveButton("Voltar e ajustar") { _, _ ->
                p.soltas.lastOrNull { it.video != null && p.slideDo(it) == cheio }?.let { arrumar(it.id) }
            }.show()
            return
        }
        val vistos = quais.flatMap(p::idsDoSlide).toSet()
        val semPixel = (p.blocos.filter { Layout.faltaPixel(it, p.formato.altura) }.map { it.id } + p.soltas.filter { Layout.faltaPixel(it) }.map { it.id }).filter { it in vistos }
        val ampliadas = semPixel.size
        if (ampliadas > 0) {
            AlertDialog.Builder(this).setTitle("Vai perder nitidez")
                .setMessage((if (ampliadas == 1) "Uma foto ou vídeo não tem" else "$ampliadas fotos ou vídeos não têm") + " pixels suficientes para o tamanho escolhido e seriam ampliados. Diminua o zoom ou o tamanho, ocupe menos slides ou use um estilo com margem.")
                .setPositiveButton("Voltar e ajustar") { _, _ -> arrumar(semPixel[0]) }
                .setNegativeButton("Exportar assim") { _, _ -> gerar(p, quais, story) }.show()
        } else gerar(p, quais, story)
    }

    private fun gerar(p: Projeto, quais: List<Int>, story: Boolean = false) {
        ocupado = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        tocador.parar() // o aparelho pode não ter decodificador para tocar e exportar ao mesmo tempo
        val parar = AtomicBoolean()
        val d = AlertDialog.Builder(this).setTitle("Exportando").setMessage(if (story) "Montando o story" else "Preparando").setCancelable(false)
            .setNegativeButton("Cancelar", null).show()
        d.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { parar.set(true); it.isEnabled = false; d.setMessage("Cancelando") }
        var dito = ""
        fun dizerProgresso(n: Int, t: Int, parte: Float?) {
            val s = "Slide $n de $t" + if (parte != null) ", vídeo ${(parte * 100).toInt()}%" else ""
            if (s != dito) { dito = s; runOnUiThread { if (!parar.get()) d.setMessage(s) } }
        }
        fun dizerStory(parte: Float) {
            val s = "Montando o story, vídeo ${(parte * 100).toInt()}%"
            if (s != dito) { dito = s; runOnUiThread { if (!parar.get()) d.setMessage(s) } }
        }
        trabalho.execute {
            val r = try {
                Result.success(if (story) listOf(Exportador.exportarStory(applicationContext, fotos, filmador, p, quais[0], parar::get, ::dizerStory)) else Exportador.exportar(applicationContext, fotos, filmador, p, quais, parar::get, ::dizerProgresso))
            } catch (e: Throwable) { Result.failure(e) }
            runOnUiThread {
                ocupado = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (isDestroyed) return@runOnUiThread
                d.dismiss()
                r.onSuccess { if (story || p.formato.story) exportadoStory(it) else exportado(it, p) }.onFailure {
                    if (it is CancellationException) { avisar("Exportação cancelada. Nada foi salvo."); return@onFailure }
                    val m = if (it is OutOfMemoryError) "Faltou memória para abrir uma das fotos. Feche outros apps e tente de novo."
                    else "Nada foi salvo. Confira se as fotos e os vídeos ainda estão na galeria e se há espaço no celular.\n\nDetalhe: ${it.message ?: it.javaClass.simpleName}"
                    AlertDialog.Builder(this).setTitle("A exportação parou").setMessage(m).setPositiveButton("Fechar", null).show()
                }
            }
        }
    }

    private fun exportadoStory(uris: List<Uri>) {
        AlertDialog.Builder(this).setTitle(if (uris.size == 1) "Story na galeria" else "${uris.size} stories na galeria")
            .setMessage(if (uris.size == 1) "Salvo em 9:16 em Pictures/${Exportador.PASTA}." else "Salvos em 9:16 em Pictures/${Exportador.PASTA}, na ordem.")
            .setPositiveButton("Compartilhar") { _, _ -> Exportador.compartilhar(this, uris) }
            .setNegativeButton("Fechar", null).show()
    }

    private fun exportado(uris: List<Uri>, p: Projeto) {
        AlertDialog.Builder(this).setTitle(if (uris.size == 1) "1 slide na galeria" else "${uris.size} slides na galeria")
            .setMessage(if (uris.size == 1) "Está em Pictures/${Exportador.PASTA}." else "Estão em Pictures/${Exportador.PASTA}, na ordem do carrossel. Se o Instagram abrir só o primeiro, crie o post por lá e escolha os outros na galeria." +
                (if (p.emendasComVideo().isNotEmpty()) "\n\nUma foto entra em um slide com vídeo. No Instagram, ela dá um pulo até o vídeo carregar." else ""))
            .setPositiveButton("Abrir no Instagram") { _, _ -> Exportador.enviar(this, uris) }
            .setNegativeButton("Fechar", null).show()
    }

    // ---------- tela ----------

    private fun montarTela() {
        val pintor = PintorDePrevia(assets, fotos, tocador, resources.displayMetrics.density)
        mesa = Mesa(this, pintor).apply {
            aoEscolher = ::escolher
            aoEscolherSolta = ::escolherSolta
            aoApagarSolta = ::apagarSolta
            aoPreencher = { alvo = it; escolherFotos(Destino.ESPACO) }
            aoEscrever = ::escreverTexto
            aoTocar = { acoesDoPainel.tocar() }
            aoMudar = ::enquadrar
        }
        passador = Passador(this, pintor).apply { visibility = View.GONE; aoPousar = ::tocarNaPrevia }
        vazio = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(28), 0, dp(28), dp(24)); setBackgroundColor(COR_MESA)
            addView(p.titulo("Projeto sem fotos", 30f))
            addView(texto("Escolha as fotos deste carrossel. O projeto é salvo sozinho.", 16f, -1).apply { setPadding(0, dp(12), 0, dp(24)) })
            addView(botao("Escolher fotos", cheio = true) { escolherFotos() }, LinearLayout.LayoutParams(-2, dp(52)))
            addView(botao("Começar com slides vazios") { porLiso(3) }.apply { setPadding(0, 0, dp(14), 0) })
        }
        aviso = texto("", 13f, branco).apply {
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xD9000000.toInt()) }
            setPadding(dp(16), dp(8), dp(16), dp(8)); gravity = Gravity.CENTER; visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        grade = Grade(this, pintor).apply { contentDescription = "A capa na grade do perfil" }
        telaDaGrade = p.coluna().apply {
            setBackgroundColor(0xFF000000.toInt()); isClickable = true; visibility = View.GONE; setPadding(0, dp(8), 0, dp(60))
            addView(texto("A capa deste post é a primeira. As outras são dos seus projetos mais recentes.", 14f, fraco).apply { gravity = Gravity.CENTER; setPadding(dp(28), 0, dp(28), dp(10)) })
            addView(grade, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        botaoDaGrade = botao("") { verGrade(telaDaGrade.visibility != View.VISIBLE) }.apply { background = p.fundo(Painel.CAIXA) }
        botaoDoStory = botao("Salvar story") { exportar(passador.posicao.roundToInt(), story = true) }.apply {
            contentDescription = "Salvar este slide como story"; background = p.fundo(Painel.CAIXA)
        }
        acoesDaPrevia = p.linha().apply {
            visibility = View.GONE
            addView(botaoDaGrade, LinearLayout.LayoutParams(-2, dp(48)))
            addView(botaoDoStory, LinearLayout.LayoutParams(-2, dp(48)).apply { marginStart = dp(8) })
        }
        val palco = FrameLayout(this).apply {
            addView(mesa, FrameLayout.LayoutParams(-1, -1))
            addView(aviso, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(16), 0, dp(16), dp(10)) })
            addView(vazio, FrameLayout.LayoutParams(-1, -1)); addView(passador, FrameLayout.LayoutParams(-1, -1)); addView(telaDaGrade, FrameLayout.LayoutParams(-1, -1))
            addView(acoesDaPrevia, FrameLayout.LayoutParams(-2, dp(48), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(8) })
        }
        barra = p.linha().apply { setPadding(dp(4), dp(4), dp(6), dp(4)) }
        painel = Painel(this, p, pintor, fotos, tocador, acoesDoPainel)
        galeria = Galeria(this, p, pintor, { galeria.visibility = View.GONE }, ::usarModelo).apply { visibility = View.GONE }
        editor = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(barra, LinearLayout.LayoutParams(-1, -2)); addView(palco, LinearLayout.LayoutParams(-1, 0, 1f)); addView(painel, LinearLayout.LayoutParams(-1, -2))
        }
        inicio = Inicio(this, p, pintor, atualizador, acoesDoInicio)
        configuracoes = Configuracoes(this, p, prefs, atualizador, ::fecharConfiguracoes).apply { visibility = View.GONE }
        val raiz = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt()); addView(editor, FrameLayout.LayoutParams(-1, -1)); addView(inicio, FrameLayout.LayoutParams(-1, -1)); addView(configuracoes, FrameLayout.LayoutParams(-1, -1)); addView(galeria, FrameLayout.LayoutParams(-1, -1))
            setOnApplyWindowInsetsListener { v, i ->
                if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { v.setPadding(it.left, it.top, it.right, it.bottom) }
                else @Suppress("DEPRECATION") v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
                i
            }
        }
        setContentView(raiz)
    }

    private fun escolherFormato() {
        fun usar(f: Formato) = { if (f != projeto.formato) mudar(projeto.comFormato(f)) }
        Folha.abrir(this, p, "Qual o formato?", listOf(Novidade.POST_ALTO to usar(Formato.F34), Novidade.POST_BAIXO to usar(Formato.F45), Novidade.STORY to usar(Formato.F916)))
    }

    private fun verPrevia(v: Boolean) {
        if (v) { passador.projeto = projeto.semVagos(); passador.posicao = (slideEscolhido() ?: 0).toFloat() }
        passador.visibility = if (v) View.VISIBLE else View.GONE
        telaDaGrade.visibility = View.GONE
        atualizar()
        if (v) tocarNaPrevia(passador.posicao.toInt()) else tocador.parar()
    }

    /** Troca entre os slides e a capa na grade do perfil. */
    private fun verGrade(v: Boolean) {
        if (v) {
            tocador.parar()
            grade.posts = listOf(projeto.semVagos()) + projetos.listar().filter { it.id != aberto?.id && !it.projeto.formato.story && it.projeto.temFoto() }.map { it.projeto.semVagos() }
        }
        telaDaGrade.visibility = if (v) View.VISIBLE else View.GONE
        atualizar()
        if (!v) tocarNaPrevia(passador.posicao.roundToInt())
    }

    /** Como no feed: os vídeos do slide à vista tocam juntos, com o som do que estiver ligado. */
    private fun tocarNaPrevia(n: Int) {
        if (passador.visibility != View.VISIBLE || n !in 0 until projeto.slides) return
        tocador.tocar(projeto.videosDe(n))
    }

    private fun atualizar() {
        val temFoto = projeto.blocos.isNotEmpty()
        if (!temFoto) { passador.visibility = View.GONE; telaDaGrade.visibility = View.GONE }
        val vendo = passador.visibility == View.VISIBLE
        mesa.mostrar(projeto, escolhido, solta)
        if (!vendo) {
            val v = videoEscolhido()
            if (v == null || !tocador.aberto(v.id, v.uri)) tocador.parar()
            else if (tocador.tocando) { val l = projeto.videosDe(slideEscolhido()!!); if (!tocador.abertos(l)) tocador.tocar(l) } // um vídeo entrou, saiu ou foi trocado
        }
        vazio.visibility = if (temFoto) View.GONE else View.VISIBLE
        val naGrade = telaDaGrade.visibility == View.VISIBLE
        acoesDaPrevia.visibility = if (vendo && !projeto.formato.story) View.VISIBLE else View.GONE
        botaoDaGrade.text = if (naGrade) "Ver os slides" else "Ver na grade do perfil"
        botaoDoStory.visibility = if (vendo && !naGrade) View.VISIBLE else View.GONE
        painel.visibility = if (temFoto && !vendo) View.VISIBLE else View.GONE

        barra.removeAllViews()
        if (vendo) {
            barra.addView(botao("Voltar a editar") { verPrevia(false) }); barra.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            if (projeto.slides > 1 && !naGrade) barra.addView(botao("Só este slide") { exportar(passador.posicao.roundToInt()) }.apply { contentDescription = "Exportar só este slide"; setPadding(dp(10), 0, dp(10), 0) })
        } else {
            // as larguras somam menos de 360 dp, para o Exportar caber inteiro em celular estreito
            barra.addView(p.icone(R.drawable.ic_voltar, "Voltar aos projetos") { irParaInicio() }, LinearLayout.LayoutParams(dp(44), dp(48)))
            barra.addView(botao("${projeto.formato.rotulo} ▾") { escolherFormato() }.apply { contentDescription = "Formato do projeto, ${projeto.formato.rotulo}"; setPadding(dp(8), 0, dp(8), 0) })
            barra.addView(p.folga())
            // os dois sempre juntos: se um aparecesse depois, empurraria o outro para longe do dedo de quem toca várias vezes
            if (desfazer.isNotEmpty() || refazer.isNotEmpty()) {
                barra.addView(p.icone(R.drawable.ic_desfazer, "Desfazer", ativo = desfazer.isNotEmpty()) { voltarAtras() }, LinearLayout.LayoutParams(dp(38), dp(48)))
                barra.addView(p.icone(R.drawable.ic_refazer, "Refazer", ativo = refazer.isNotEmpty()) { irAdiante() }, LinearLayout.LayoutParams(dp(38), dp(48)))
            }
            if (temFoto) barra.addView(botao("Prévia") { verPrevia(true) }.apply { setPadding(dp(8), 0, dp(8), 0) })
        }
        if (temFoto) barra.addView(botao("Exportar", cheio = true) { exportar() }.apply { setPadding(dp(14), 0, dp(14), 0) })
        if (!temFoto) { dizer(null, false); return }

        painel.mostrar(projeto, escolhido, solta)
        informar()
    }

    private val acoesDoPainel = object : Painel.Acoes {
        override fun escolher(i: Int) { this@MainActivity.escolher(i); mesa.verInteiro() }
        override fun adicionar() = Folha.abrir(this@MainActivity, p, "O que você quer adicionar?", listOf(
            Novidade.SLIDE_COM_FOTO to { escolherFotos() }, Novidade.GRADE to ::porGrade, Novidade.FOTO_POR_CIMA to { escolherFotos(Destino.SOLTAS) }, Novidade.TEXTO to { this@MainActivity.escreverTexto() }, Novidade.SLIDE_VAZIO to { porLiso(1) },
        ))
        override fun mudarBloco(f: (Bloco) -> Bloco) = this@MainActivity.mudarBloco(f = f)
        override fun fundoEmTodos() { mudar(projeto.fundoEmTodos(escolhido)); avisar("Todos os slides estão com este fundo. Se não gostar, toque em Desfazer.") }
        override fun mudarSolta(f: (Solta) -> Solta) = this@MainActivity.mudarSolta(f = f)
        override fun escreverTexto() { solta?.let { this@MainActivity.escreverTexto(it) } }
        override fun mudarTexto(f: (Texto) -> Texto) = this@MainActivity.mudarTexto(f)
        override fun mudarCamada(frente: Boolean) { solta?.let { projeto.mudarCamada(it, frente) }?.let { mudar(it) } }
        override fun girar(id: Long, graus: Double, soltou: Boolean) = this@MainActivity.girar(id, graus, soltou)
        override fun editarFicha() = this@MainActivity.editarFicha()
        override fun editarLegenda(emCima: Boolean) = this@MainActivity.editarLegenda(emCima)
        override fun reordenar(de: Int, para: Int) = this@MainActivity.reordenar(de, para)
        override fun apagar(i: Int) = apagarBloco(i)
        override fun trocarFoto() = escolherFotos(Destino.TROCA)
        override fun preencher() { alvo = solta ?: atual()?.id ?: return; escolherFotos(Destino.ESPACO) }
        override fun preencherVarios() = escolherFotos(Destino.ESPACOS)
        override fun tirarEspaco() { solta?.let { apagarSolta(it) } ?: apagarBloco(escolhido) }
        override fun mudarGrade(bloco: Long, g: Divisao, vao: Vao) = this@MainActivity.mudarGrade(bloco, g, vao)
        override fun mudarVideo(f: (Video) -> Video) {
            val e = videoEscolhido() ?: return
            val n = f(e.video)
            val tocava = tocador.tocando
            val ligou = e.id.takeIf { n.comSom && !e.video.comSom }
            if (solta != null) mudarSolta(ligou) { it.copy(video = n) } else mudarBloco(ligou) { it.copy(video = n) }
            if (n.inicio != e.video.inicio || n.fim != e.video.fim) tocador.mostrar(e, n.inicio) else if (tocava) tocador.tocar(projeto.videosDe(slideEscolhido()!!))
        }
        override fun verInstante(instante: Long) { videoEscolhido()?.let { tocador.mostrar(it, instante) } }
        override fun tocar() { slideEscolhido()?.let { if (tocador.tocando) tocador.pausar() else tocador.tocar(projeto.videosDe(it)) } }
        override fun enquadrar(ligado: Boolean) { mesa.dentroDoQuadro = ligado; informar() }
    }

    // Cada dica some para sempre depois que a pessoa faz o gesto uma vez. Falta de pixel sempre avisa.
    private val dicas by lazy { getSharedPreferences("dicas", MODE_PRIVATE) }
    private fun aprendeu(qual: String) { if (!dicas.getBoolean(qual, false)) dicas.edit().putBoolean(qual, true).apply() }
    private fun dica(qual: String, s: String) = dizer(if (dicas.getBoolean(qual, false)) null else s, false)

    /** Diz se há pixels de sobra para o enquadramento atual. */
    private fun informar() {
        val f = soltaAtual()
        val v = videoEscolhido()
        if (v != null) {
            val l = projeto.videosDe(slideEscolhido()!!)
            if (l.size > Video.POR_SLIDE) { dizer("Cada slide aceita até ${Video.POR_SLIDE} vídeos. Leve este para outro slide.", true); return }
            if (Filme.duracao(l.map { it.video }) < Video.MIN) { dizer("O Instagram pede vídeos de 3 segundos ou mais.", true); return }
        }
        val coisa = if (v != null) "o vídeo seria ampliado" else "a foto seria ampliada"
        val emenda = projeto.emendasComVideo()
        if (f?.vaga == true) { dizer(if (projeto.vagos().any { it.id == f.id && !it.emUmSlide }) "Este espaço passa de um slide para o outro, então recebe só foto." else "Toque no espaço para escolher uma foto ou vídeo.", false); return }
        if (f?.texto != null) {
            if (Layout.coberto(projeto, f)) dizer("O Instagram cobre esta parte do story. Traga o texto mais para o meio.", true)
            else if (Letreiro.borra(f)) dizer("Letra pequena e colorida borra no Instagram. Aumente, ligue a etiqueta ou use branco ou preto.", true)
            else dica(DICA_TEXTO, "Arraste para mover, use dois dedos para o tamanho e toque de novo para escrever.")
            return
        }
        if (f != null) {
            if (f.fixa) {
                if (Layout.faltaPixel(f)) dizer("Faltam pixels: $coisa %.1f vezes. ".format(LOCAL, Layout.ampliacao(f)) + if (f.zoom > 1.0) "Diminua o zoom." else "Uma divisão com mais partes ajuda.", true)
                else dica(DICA_GRADE, "Arraste e use dois dedos para enquadrar.")
                return
            }
            if (mesa.dentroDoQuadro && !Layout.faltaPixel(f)) { dizer("Arraste e use dois dedos para mexer ${if (v != null) "no vídeo" else "na foto"} dentro do quadro.", false); return }
            if (Layout.faltaPixel(f)) dizer("Faltam pixels: $coisa %.1f vezes. Diminua com dois dedos.".format(LOCAL, Layout.ampliacao(f)), true)
            else if (f.video == null && emenda.any { n -> Layout.quadro(projeto, f).let { q -> q.x < n * LARGURA && q.x + q.w > n * LARGURA } }) dizer(PULO, false)
            else if (f.video != null) dica(DICA_SOLTA, "Arraste para mover e use dois dedos para o tamanho. O vídeo fica inteiro em um slide.")
            else dica(DICA_SOLTA, "Arraste para mover e use dois dedos para o tamanho. A foto gruda de leve nos cortes.")
            return
        }
        val b = atual() ?: return
        if (b.vago) { dizer("Toque no espaço para escolher uma foto ou vídeo.", false); return }
        if (b.liso) { if (projeto.soltas.isEmpty()) dizer("Toque no + para pôr fotos e textos por cima.", false) else dizer(null, false); return }
        val h = projeto.formato.altura
        val a = Layout.ampliacao(b, h)
        val n = Layout.slidesSemAmpliar(b, h)
        if (Layout.faltaPixel(b, h)) dizer("Faltam pixels: $coisa %.1f vezes. ".format(LOCAL, a) + when {
            b.zoom > 1.0 -> "Diminua o zoom."
            n >= 1 -> "Ela enche até ${if (n == 1) "1 slide" else "$n slides"}."
            else -> "Tente Moldura ou Mínima."
        }, true)
        else if (b.video == null && b.slides > 1 && emenda.any { it > projeto.inicio(escolhido) && it < projeto.inicio(escolhido) + b.slides }) dizer(PULO, false)
        else if (!dicas.getBoolean(DICA_FOTO, false)) dica(DICA_FOTO, "Arraste a foto para enquadrar e o fundo cinza para passar.")
        else dizer(null, false)
    }

    private fun dizer(s: String?, alerta: Boolean) {
        aviso.visibility = if (s == null || passador.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        if (s == null) return
        aviso.setTextColor(if (alerta) COR_FILME else branco)
        if (aviso.text.toString() != s) aviso.text = s
    }

    private fun naoTocou(e: Exception, outrosSeguem: Boolean) = avisar((if (outrosSeguem) "Um dos vídeos não conseguiu tocar junto neste celular. Ele fica parado aqui, mas ainda pode ser exportado." else "Este vídeo não tocou aqui, mas ainda pode ser exportado.") + if (packageName.endsWith(".teste")) " Motivo: ${e.message ?: e.javaClass.simpleName}" else "")

    private fun avisar(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private companion object {
        const val PEDIDO_FOTOS = 1
        const val PULO = "Esta foto entra em um slide com vídeo. No Instagram, ela dá um pulo até o vídeo carregar."
        const val DICA_FOTO = "enquadrar"
        const val DICA_SOLTA = "mover"
        const val DICA_GRADE = "grade"
        const val DICA_TEXTO = "texto"
        const val PRETO = 0xFF000000.toInt()
        const val MAX_SOLTAS = 30
        const val ABERTO = "aberto"
        const val DESTINO = "destino"
        const val ALVO = "alvo"
        val LOCAL: Locale = Locale.forLanguageTag("pt-BR")
    }
}
