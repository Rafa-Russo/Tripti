package com.russo.tripti

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.LruCache
import com.russo.tripti.core.Acabamento
import com.russo.tripti.core.Bloco
import com.russo.tripti.core.Cartoes
import com.russo.tripti.core.Desenho
import com.russo.tripti.core.Fonte
import com.russo.tripti.core.Intensidade
import com.russo.tripti.core.LARGURA
import com.russo.tripti.core.Layout
import com.russo.tripti.core.Letreiro
import com.russo.tripti.core.Montador
import com.russo.tripti.core.Papeis
import com.russo.tripti.core.Papel
import com.russo.tripti.core.Pincel
import com.russo.tripti.core.Projeto
import com.russo.tripti.core.Recorte
import com.russo.tripti.core.Ret
import com.russo.tripti.core.Video
import kotlin.math.hypot

/** Desenha no Canvas do Android as mesmas formas que os testes desenham no computador. */
open class PincelAndroid(assets: AssetManager) : Pincel {
    lateinit var canvas: Canvas
    /** Faixa horizontal visível em coordenadas lógicas; quando finita, pula traços fora dela. */
    var xMin = Float.NEGATIVE_INFINITY
    var xMax = Float.POSITIVE_INFINITY
    private val forma = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linha = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val papel = Paint(Paint.FILTER_BITMAP_FLAG)
    // a chave é o próprio ladrilho: um vetor só é igual a ele mesmo
    private val estampas = LruCache<IntArray, BitmapShader>(Papeis.GUARDADOS)
    private val caminho = Path()
    private val letra = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val fontes = Fonte.entries.associateWith { Typeface.createFromAsset(assets, "fontes/${it.arquivo}") }

    override fun retangulo(x: Float, y: Float, w: Float, h: Float, cor: Int) {
        forma.color = cor
        canvas.drawRect(x, y, x + w, y + h, forma)
    }

    override fun traco(xy: FloatArray, espessura: Float, cor: Int, fechado: Boolean) {
        if (xy.size < 4) return
        if (xMin.isFinite()) {
            var a = xy[0]; var b = a; var k = 2
            while (k < xy.size) { val v = xy[k]; if (v < a) a = v else if (v > b) b = v; k += 2 }
            if (b + espessura < xMin || a - espessura > xMax) return
        }
        caminho.reset()
        caminho.moveTo(xy[0], xy[1])
        var i = 2
        while (i + 1 < xy.size) { caminho.lineTo(xy[i], xy[i + 1]); i += 2 }
        if (fechado) caminho.close()
        linha.color = cor; linha.strokeWidth = espessura
        canvas.drawPath(caminho, linha)
    }

    override fun poligono(xy: FloatArray, cor: Int) {
        caminho.reset(); caminho.moveTo(xy[0], xy[1])
        for (i in 2 until xy.size step 2) caminho.lineTo(xy[i], xy[i + 1])
        caminho.close(); forma.color = cor
        canvas.drawPath(caminho, forma)
    }

    // sem suavizar as bordas: os pedaços encostam um no outro, e a suavização deixaria uma linha clara entre eles
    private val esfumado = Paint(Paint.FILTER_BITMAP_FLAG)
    private val imagemDaSombra by lazy { Bitmap.createBitmap(Acabamento.SOMBRA, Acabamento.LADO, Acabamento.LADO, Bitmap.Config.ARGB_8888) }
    private val deOnde = Rect()
    private val paraOnde = RectF()

    override fun sombra(x: Float, y: Float, w: Float, h: Float, raio: Float) {
        for ((o, d) in Acabamento.pedacos(x, y, w, h, raio)) {
            deOnde.set(o[0], o[1], o[2], o[3]); paraOnde.set(d[0], d[1], d[2], d[3])
            canvas.drawBitmap(imagemDaSombra, deOnde, paraOnde, esfumado)
        }
    }

    override fun girado(graus: Double, cx: Float, cy: Float, desenho: () -> Unit) {
        if (graus == 0.0) return desenho()
        canvas.save(); canvas.rotate(graus.toFloat(), cx, cy)
        try { desenho() } finally { canvas.restore() }
    }

    override fun estampa(pixels: IntArray, w: Int, h: Int, largura: Float, altura: Float) {
        papel.shader = estampas.get(pixels) ?: BitmapShader(Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also { estampas.put(pixels, it) }
        canvas.drawRect(0f, 0f, largura, altura, papel)
    }

    override fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int) {
        letra.typeface = fontes[fonte]; letra.textSize = tamanho; letra.color = cor
        canvas.drawText(s, x, base, letra)
    }

    override fun largura(s: String, fonte: Fonte, tamanho: Float): Float {
        letra.typeface = fontes[fonte]; letra.textSize = tamanho
        return letra.measureText(s)
    }
}

/** Um slide em tamanho final. Os pixels da foto entram prontos, sem passar pelo filtro do Canvas. */
class TelaAndroid(assets: AssetManager, altura: Int) : PincelAndroid(assets), Montador.Tela {
    var bitmap: Bitmap = Bitmap.createBitmap(LARGURA, altura, Bitmap.Config.ARGB_8888); private set
    private var deslocamento = 0
    private var deslocamentoY = 0

    /** Coloca a origem do desenho [x] pixels à esquerda e [y] pixels acima do slide. */
    fun origem(x: Int, y: Int = 0) {
        deslocamento = x; deslocamentoY = y
        xMin = x.toFloat(); xMax = (x + LARGURA).toFloat()
        canvas = Canvas(bitmap).apply { translate(-x.toFloat(), -y.toFloat()) }
    }

    /** Troca a folha em que se desenha. O que já foi desenhado na outra fica nela. */
    fun trocar(b: Bitmap) { bitmap = b; origem(deslocamento, deslocamentoY) }

    override fun foto(pixels: IntArray, x: Int, y: Int, w: Int, h: Int) = bitmap.setPixels(pixels, 0, w, x - deslocamento, y - deslocamentoY, w, h)

    // em posição inteira e sem filtro, o Canvas só mistura a beirada: pixel opaco entra como veio
    override fun colar(pixels: IntArray, x: Int, y: Int, w: Int, h: Int) {
        val b = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        canvas.drawBitmap(b, x.toFloat(), y.toFloat(), null); b.recycle()
    }
}

/** Prévia de um bloco na tela. Com `leve`, usa só a miniatura, o bastante para capas pequenas. */
class PintorDePrevia(assets: AssetManager, private val fotos: Fotos, private val tocador: Tocador, private val dp: Float) {
    private val pincel = PincelAndroid(assets)
    private val filtro = Paint(Paint.FILTER_BITMAP_FLAG)
    /** Para foto inclinada, que sem isto ficaria com a borda em degraus. */
    private val filtroLiso = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val exemplo = Exemplo()
    private val tinta = Paint(Paint.ANTI_ALIAS_FLAG)
    private val triangulo = Path()
    private var mostraPausa = false
    private val origem = Rect()
    private val recorte = Rect()
    private val destino = RectF()
    private data class ChaveFundo(val desenho: Desenho, val intensidade: Intensidade, val cor: Int?, val papel: Papel, val slides: Int, val altura: Int, val slide: Int, val largura: Int)
    private val fundos = object : LruCache<ChaveFundo, Bitmap>(minOf(32 * 1024, (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt().coerceAtLeast(8 * 1024))) {
        override fun sizeOf(k: ChaveFundo, v: Bitmap) = maxOf(1, v.allocationByteCount / 1024)
    }

    fun bloco(c: Canvas, b: Bloco, altura: Int, x: Float, y: Float, escala: Float, leve: Boolean = false, comSelo: Boolean = true) {
        c.save()
        c.translate(x, y)
        c.scale(escala, escala)
        c.clipRect(0f, 0f, (b.slides * LARGURA).toFloat(), altura.toFloat())
        if (b.liso && b.desenho != null) fundoEmCache(c, b, altura, escala, leve)
        else { pincel.canvas = c; Cartoes.fundo(pincel, b, altura) }
        if (b.liso) { c.restore(); return }
        val q = Layout.quadro(b, altura)
        if (b.vago) espaco(c, q, b.espaco!!.video, escala) else foto(c, b.id, b.uri, b.video, Layout.recorte(b, altura), b.fotoW, b.fotoH, q, leve, escala, comSelo)
        Cartoes.frente(pincel, b, altura)
        c.restore()
    }

    /** Guarda cada slide do fundo desenhado como imagem, refazendo só quando desenho, cor, papel ou tamanho mudam. */
    private fun fundoEmCache(c: Canvas, b: Bloco, altura: Int, escala: Float, leve: Boolean) {
        if (!c.getClipBounds(recorte) || recorte.right <= recorte.left) return
        val lw = when {
            leve -> 270
            escala * LARGURA <= 760f -> 720
            else -> LARGURA
        }
        val lh = altura * lw / LARGURA
        val k = lw.toFloat() / LARGURA
        val ini = (recorte.left / LARGURA).coerceIn(0, b.slides - 1)
        val fim = ((recorte.right - 1) / LARGURA).coerceIn(0, b.slides - 1)
        for (s in ini..fim) {
            val chave = ChaveFundo(b.desenho!!, b.intensidade, b.tingida, b.papel, b.slides, altura, s, lw)
            val img = fundos.get(chave) ?: Bitmap.createBitmap(lw, lh, Bitmap.Config.ARGB_8888).also { bmp ->
                val off = Canvas(bmp).apply { scale(k, k); translate(-s * LARGURA.toFloat(), 0f) }
                pincel.canvas = off
                pincel.xMin = s * LARGURA.toFloat(); pincel.xMax = (s + 1) * LARGURA.toFloat()
                try { Cartoes.fundo(pincel, b, altura) } finally {
                    pincel.xMin = Float.NEGATIVE_INFINITY; pincel.xMax = Float.POSITIVE_INFINITY
                    pincel.canvas = c
                }
                fundos.put(chave, bmp)
            }
            destino.set(s * LARGURA.toFloat(), 0f, (s + 1) * LARGURA.toFloat(), altura.toFloat())
            c.drawBitmap(img, null, destino, filtro)
        }
    }

    /** O carrossel inteiro, com as fotos soltas por cima. Desenha só o que cai entre [x] zero e [largura]. Com [pausa], o vídeo que está tocando mostra o botão de pausar. */
    fun carrossel(c: Canvas, p: Projeto, x: Float, y: Float, escala: Float, largura: Float, leve: Boolean = false, pausa: Boolean = false) {
        mostraPausa = pausa
        var bx = x
        for (b in p.blocos) {
            val w = b.slides * LARGURA * escala
            if (bx + w > 0 && bx < largura) bloco(c, b, p.formato.altura, bx, y, escala, leve)
            bx += w
        }
        if (p.soltas.isEmpty()) return
        c.save()
        c.translate(x, y)
        c.scale(escala, escala)
        c.clipRect(0f, 0f, p.larguraTotal.toFloat(), p.formato.altura.toFloat())
        pincel.canvas = c
        for (s in p.soltas) {
            val q = Layout.quadro(p, s); val a = Layout.caixa(s, q, Layout.borda(s) + Acabamento.sobra(s, q))
            if (x + (a.x + a.w) * escala < 0 || x + a.x * escala > largura) continue
            if (s.texto != null) { Letreiro.desenhar(pincel, s, q); continue }
            pincel.girado(s.inclinacao, q.x + q.w / 2f, q.y + q.h / 2f) {
                Acabamento.atras(pincel, s, q)
                if (s.vaga) espaco(c, q, s.espaco?.video == true, escala) else foto(c, s.id, s.uri, s.video, Layout.recorte(s, q), s.fotoW, s.fotoH, q, leve, escala, torta = s.inclinacao != 0.0)
                Acabamento.naFrente(pincel, s, q)
            }
        }
        c.restore()
    }

    private val tracejado = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = -1 }
    private val sombraDoTracejado = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x99000000.toInt() }
    private var passoDoTracejado = 0f

    /** Espaço vazio de um modelo: visível sobre qualquer fundo, com um + ou, se foi pensado para vídeo, uma câmera. Some na prévia e no post. */
    private fun espaco(c: Canvas, q: Ret, video: Boolean, escala: Float) {
        val e = 1.5f * dp / escala; val x = q.x.toFloat(); val y = q.y.toFloat(); val w = q.w.toFloat(); val h = q.h.toFloat()
        tinta.color = 0x66808080; c.drawRect(x, y, x + w, y + h, tinta)
        val passo = 5 * dp / escala
        if (passo != passoDoTracejado) {
            passoDoTracejado = passo
            tracejado.pathEffect = DashPathEffect(floatArrayOf(passo, passo), 0f); sombraDoTracejado.pathEffect = DashPathEffect(floatArrayOf(passo, passo), passo)
        }
        tracejado.strokeWidth = e; sombraDoTracejado.strokeWidth = e
        val m = e / 2; c.drawRect(x + m, y + m, x + w - m, y + h - m, sombraDoTracejado); c.drawRect(x + m, y + m, x + w - m, y + h - m, tracejado)
        val r = minOf(20 * dp / escala, minOf(w, h) * 0.24f); val cx = x + w / 2; val cy = y + h / 2
        tinta.color = COR_FILME; c.drawCircle(cx, cy, r, tinta)
        tinta.color = 0xFF1C1C1C.toInt()
        if (video) {
            destino.set(cx - r * .56f, cy - r * .36f, cx + r * .22f, cy + r * .36f); c.drawRoundRect(destino, r * .12f, r * .12f, tinta)
            triangulo.reset(); triangulo.moveTo(cx + r * .30f, cy); triangulo.lineTo(cx + r * .60f, cy - r * .30f); triangulo.lineTo(cx + r * .60f, cy + r * .30f); triangulo.close(); c.drawPath(triangulo, tinta)
        } else { c.drawRect(cx - r * .5f, cy - r * .09f, cx + r * .5f, cy + r * .09f, tinta); c.drawRect(cx - r * .09f, cy - r * .5f, cx + r * .09f, cy + r * .5f, tinta) }
    }

    private val contorno = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }

    /** O que o Instagram põe por cima do story [n] de [total], para ver o que fica coberto. Não vai para o arquivo. */
    fun telaDoInstagram(c: Canvas, x: Float, y: Float, escala: Float, n: Int, total: Int) {
        c.save(); c.translate(x, y); c.scale(escala, escala)
        // uma passada escura por baixo da clara: aparece em foto branca e em foto preta
        for ((cor, mais) in listOf(0x59000000 to 3f, 0xCCFFFFFF.toInt() to 0f)) {
            tinta.color = cor; contorno.color = cor; contorno.strokeWidth = 6f + 2 * mais
            val w = (LARGURA - 60f - (total - 1) * 8f) / total
            for (k in 0 until total) {
                if (mais == 0f) tinta.color = if (k <= n) cor else 0x66FFFFFF
                c.drawRoundRect(30f + k * (w + 8f) - mais, 34f - mais, 30f + k * (w + 8f) + w + mais, 41f + mais, 4f, 4f, tinta)
            }
            tinta.color = cor
            c.drawCircle(82f, 120f, 42f + mais, tinta); c.drawRoundRect(146f - mais, 108f - mais, 400f + mais, 132f + mais, 12f, 12f, tinta)
            c.drawLine(984f, 98f, 1028f, 142f, contorno); c.drawLine(1028f, 98f, 984f, 142f, contorno)
            c.drawRoundRect(40f, 1758f, 800f, 1862f, 52f, 52f, contorno)
            c.drawCircle(892f, 1810f, 36f, contorno); c.drawCircle(1000f, 1810f, 36f, contorno)
        }
        c.restore()
    }

    fun tocando(id: Long, uri: String) = tocador.tocando && tocador.aberto(id, uri)

    private fun raioDoSelo(q: Ret, escala: Float) = minOf(13 * dp / escala, minOf(q.w, q.h) * 0.2f)

    /** O dedo está no botão do vídeo? A área é maior que o desenho, para ser fácil de acertar. [px] e [py] em pixels finais. */
    fun noSelo(q: Ret, px: Float, py: Float, escala: Float): Boolean {
        val r = raioDoSelo(q, escala)
        return hypot(px - (q.x + r * 1.5f), py - (q.y + q.h - r * 1.5f)) <= maxOf(r, 26 * dp / escala)
    }

    /** Botão no canto do vídeo, sempre do mesmo tamanho na tela: triângulo para tocar ou duas barras para pausar. */
    private fun selo(c: Canvas, q: Ret, escala: Float, pausar: Boolean) {
        val r = raioDoSelo(q, escala); val x = q.x + r * 1.5f; val y = q.y + q.h - r * 1.5f
        tinta.color = 0x99000000.toInt(); c.drawCircle(x, y, r, tinta)
        tinta.color = -1
        if (pausar) {
            c.drawRect(x - r * .38f, y - r * .42f, x - r * .12f, y + r * .42f, tinta); c.drawRect(x + r * .12f, y - r * .42f, x + r * .38f, y + r * .42f, tinta)
            return
        }
        triangulo.reset(); triangulo.moveTo(x - r * .3f, y - r * .48f); triangulo.lineTo(x + r * .52f, y); triangulo.lineTo(x - r * .3f, y + r * .48f); triangulo.close()
        c.drawPath(triangulo, tinta)
    }

    private fun foto(c: Canvas, id: Long, arquivo: String, video: Video?, r: Recorte, fotoW: Int, fotoH: Int, q: Ret, leve: Boolean, escala: Float, comSelo: Boolean = true, torta: Boolean = false) {
        val uri = Fotos.capa(arquivo, video)
        if (arquivo.startsWith(Exemplo.PREFIXO)) { exemplo.desenhar(c, arquivo, q); if (video != null) selo(c, q, escala, pausar = false); return }
        val vivo = if (video != null && !leve) tocador.quadroDe(id, arquivo) else null
        val previa = vivo ?: (if (leve) null else fotos.previa(uri)) ?: fotos.miniatura(uri)
        if (previa != null) {
            val kx = previa.width.toDouble() / fotoW
            val ky = previa.height.toDouble() / fotoH
            origem.set((r.x * kx).toInt(), (r.y * ky).toInt(), Math.ceil((r.x + r.w) * kx).toInt(), Math.ceil((r.y + r.h) * ky).toInt())
            destino.set(q.x.toFloat(), q.y.toFloat(), (q.x + q.w).toFloat(), (q.y + q.h).toFloat())
            c.drawBitmap(previa, origem, destino, if (torta) filtroLiso else filtro)
            val toca = !leve && tocando(id, arquivo)
            if (video != null && comSelo && (!toca || mostraPausa)) selo(c, q, escala, toca)
        } else {
            pincel.retangulo(q.x.toFloat(), q.y.toFloat(), q.w.toFloat(), q.h.toFloat(), 0xFF4A4A4A.toInt())
            val s = if (fotos.falhou(uri)) (if (video == null) "Foto não encontrada" else "Vídeo não encontrado") else if (video == null) "Abrindo a foto" else "Abrindo o vídeo"
            pincel.texto(s, q.x + 40f, q.y + q.h / 2f, Fonte.MEDIA, minOf(64f, q.w / 9f), 0xFFFFFFFF.toInt())
        }
    }
}
