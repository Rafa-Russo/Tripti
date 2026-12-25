package com.russo.tripti.core

import java.io.File
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.system.exitProcess

/** Testes sem dependência externa. Rode com `./gradlew :core:check`. Uma versão que reprova aqui não gera APK. */
private var falhas = 0

private fun teste(nome: String, f: () -> String) {
    try { println("ok    $nome: ${f()}") } catch (e: Throwable) { falhas++; println("FALHA $nome: ${e.message ?: e}") }
}

private fun exige(c: Boolean, m: () -> String) { if (!c) throw AssertionError(m()) }

private fun erro(a: IntArray, b: IntArray): Pair<Double, Int> {
    var s = 0.0; var mx = 0
    for (i in a.indices) for (d in intArrayOf(0, 8, 16)) { val e = abs((a[i] shr d and 255) - (b[i] shr d and 255)); s += e * e; if (e > mx) mx = e }
    return s / (a.size * 3) to mx
}

private fun psnr(a: IntArray, b: IntArray): Double { val m = erro(a, b).first; return if (m == 0.0) 99.0 else 10 * log10(65025 / m) }

private fun recurso(n: String) = File(raiz, "core/src/test/resources/fotos/$n")

fun main() {
    val arq = recurso("paisagem_1.jpg")
    val foto = ImageIO.read(arq)
    val fonte = FonteMemoria(foto)

    teste("foto já no tamanho certo passa sem mudar um pixel") {
        val r = Redutor.reduzir(fonte, 1, Recorte(300.0, 0.0, 1080.0, 1200.0), 1080, 1200)
        val e = foto.getRGB(300, 0, 1080, 1200, null, 0, 1080)
        exige(r.contentEquals(e)) { "diferença máxima ${erro(r, e).second}" }
        "1080 x 1200 idênticos"
    }

    teste("detalhe fino não vira padrão falso") {
        val n = 4320
        val z = IntArray(n * n) { i ->
            val x = i % n - n / 2.0; val y = i / n - n / 2.0
            val l = .5 + .5 * cos(PI * (x * x + y * y) / n)
            val v = Math.round(255 * (if (l <= .0031308) l * 12.92 else 1.055 * Math.pow(l, 1 / 2.4) - .055)).toInt()
            (255 shl 24) or (v * 0x10101)
        }
        val r = Redutor.reduzir(FonteMemoria(z, n, n), 1, Recorte(0.0, 0.0, n.toDouble(), n.toDouble()), 1080, 1080)
        var s = 0.0; var s2 = 0.0; var c = 0
        for (y in 0 until 1080) for (x in 0 until 1080) {
            val f = sqrt((x - 540.0) * (x - 540) + (y - 540.0) * (y - 540)) * 4 / n
            if (f > .19 && f < .47) { val v = (r[y * 1080 + x] and 255).toDouble(); s += v; s2 += v * v; c++ }
        }
        val m = s / c; val dp = sqrt(s2 / c - m * m)
        exige(dp < 1.5 && abs(m - 188) < 2) { "ruído $dp, média $m (certo: 188)" }
        "ruído %.2f de 255, brilho %.1f (certo: 188)".format(dp, m)
    }

    teste("slides encaixam na emenda") {
        val b = Bloco(1, "f", foto.width, foto.height, slides = 3)
        val h = 1440; val r = Layout.recorte(b, h)
        val tudo = Redutor.reduzir(fonte, 1, r, 3 * LARGURA, h)
        var mx = 0
        for (k in 0..2) {
            val t = TelaJava(h, k * LARGURA); Montador.slide(b, k, h, fonte, 1, t)
            val p = pixels(t.img)
            for (y in 0 until h) for (x in 0 until LARGURA) for (d in intArrayOf(0, 8, 16))
                mx = maxOf(mx, abs((p[y * LARGURA + x] shr d and 255) - (tudo[y * 3 * LARGURA + k * LARGURA + x] shr d and 255)))
        }
        exige(mx <= 1) { "diferença $mx" }
        "diferença máxima $mx de 255 contra a imagem inteira"
    }

    teste("arquivo final quase idêntico, com cor completa") {
        val r = Redutor.reduzir(fonte, 1, Recorte(300.0, 0.0, 900.0, 1200.0), 1080, 1440)
        val j = jpeg(r, 1080, 1440); val p = psnr(r, pixels(abrir(j)))
        exige(p > 46) { "PSNR %.1f dB".format(p) }
        // faixas vermelhas e azuis de 1 px: só sobrevivem se a cor não for reduzida
        val f = IntArray(256 * 256) { if (it % 256 % 2 == 0) 0xFFE02020.toInt() else 0xFF2040E0.toInt() }
        val pc = psnr(f, pixels(abrir(jpeg(f, 256, 256))))
        exige(pc > 40) { "cor fina: PSNR %.1f dB".format(pc) }
        "foto %.1f dB, cor fina %.1f dB, %d KB".format(p, pc, j.size / 1024)
    }

    teste("JPEG aguenta ruído extremo e tamanhos quebrados") {
        val rnd = Random(7)
        for ((w, h) in listOf(1 to 1, 7 to 9, 64 to 64, 131 to 77)) {
            val a = IntArray(w * h) { (255 shl 24) or (if (rnd.nextBoolean()) 0xFFFFFF else 0) }
            val i = abrir(jpeg(a, w, h, 100)); exige(i.width == w && i.height == h) { "$w x $h" }
            exige(psnr(a, pixels(i)) > 38) { "$w x $h com %.1f dB".format(psnr(a, pixels(i))) }
        }
        "4 tamanhos"
    }

    teste("as 8 rotações do EXIF ficam em pé") {
        val ref = Redutor.reduzir(fonte, 1, Recorte(300.0, 120.0, 1200.0, 900.0), 400, 300)
        val ps = (2..8).map { o ->
            val a = recurso("paisagem_$o.jpg"); val i = ImageIO.read(a); val lida = Exif.ler(a.readBytes()).orientacao
            exige(lida == o) { "EXIF $o lido como $lida" }
            // o número escrito em cada foto de teste muda, então só compara fora do centro
            val r = Redutor.reduzir(FonteMemoria(i), lida, Recorte(300.0, 120.0, 1200.0, 900.0), 400, 300)
            fun borda(v: IntArray) = v.filterIndexed { k, _ -> k % 400 !in 120..280 }.toIntArray()
            psnr(borda(ref), borda(r)).also { exige(it > 27) { "rotação $o com %.1f dB".format(it) } }
        }
        "pior caso %.1f dB".format(ps.min())
    }

    teste("transparência usa o fundo do bloco") {
        val r = Redutor.reduzir(FonteMemoria(IntArray(64), 8, 8), 1, Recorte(0.0, 0.0, 8.0, 8.0), 4, 4, 0xFFD9D9D9.toInt())
        exige(r.all { it == 0xFFD9D9D9.toInt() }) { "cor ${r[0].toUInt().toString(16)}" }
        "ok"
    }

    teste("recorte nunca sai da foto") {
        val rnd = Random(3)
        repeat(20000) {
            var b = Bloco(1, "f", rnd.nextInt(40, 9000), rnd.nextInt(40, 9000), rnd.nextInt(1, 21), Estilo.entries.random(rnd), lado = Lado.entries.random(rnd))
            val h = Formato.entries.random(rnd).altura
            repeat(3) { b = Layout.mover(b, h, rnd.nextDouble(-3000.0, 3000.0), rnd.nextDouble(-3000.0, 3000.0), rnd.nextDouble(.3, 3.0)) }
            val r = Layout.recorte(b, h); val q = Layout.quadro(b, h)
            exige(r.x >= -1e-6 && r.y >= -1e-6 && r.x + r.w <= b.fotoW + 1e-6 && r.y + r.h <= b.fotoH + 1e-6) { "$b $r" }
            exige(q.x >= 0 && q.y >= 0 && q.x + q.w <= b.slides * LARGURA && q.y + q.h <= h) { "$b $q" }
            exige(abs(r.w / q.w - r.h / q.h) < 1e-9 * r.w) { "foto esticada: $b" }
        }
        "20 mil combinações"
    }

    teste("aviso de falta de pixel") {
        val g = Bloco(1, "f", 6000, 4000)
        exige(Layout.slidesSemAmpliar(g, 1440) == 5) { "6000 px: ${Layout.slidesSemAmpliar(g, 1440)}" }
        val hd = Bloco(1, "f", 1920, 1080)
        exige(Layout.faltaPixel(hd, 1440)) { "1920 x 1080 em tela cheia precisa avisar" }
        exige(!Layout.faltaPixel(hd.copy(estilo = Estilo.MOLDURA), 1440)) { "na moldura cabe" }
        "6000 px enche 5 slides"
    }

    teste("nomes e números da ficha") {
        fun eq(a: Any?, b: Any?) = exige(a == b) { "$a em vez de $b" }
        eq(Nomes.camera("SONY", "ILCE-6400"), "Sony a6400"); eq(Nomes.camera("Canon", "Canon EOS R50"), "Canon EOS R50")
        eq(Nomes.camera("NIKON CORPORATION", "NIKON Z 6_2"), "Nikon Z 6_2"); eq(Nomes.camera("samsung", "SM-S928B"), "Galaxy S24 Ultra")
        eq(Nomes.camera("FUJIFILM", "X-T5"), "Fujifilm X-T5"); eq(Nomes.camera(null, null), null)
        eq(Nomes.velocidade(0.004), "1/250s"); eq(Nomes.velocidade(30.0), "30s"); eq(Nomes.velocidade(0.5), "0.5s"); eq(Nomes.velocidade(1 / 3.0), "0.3s")
        eq(Nomes.abertura(1.8), "f/1.8"); eq(Nomes.abertura(8.0), "f/8"); eq(Nomes.focal(35.0), "35mm"); eq(Nomes.lente("----"), null)
        "ok"
    }

    teste("ficha lida de um JPEG") {
        val f = Exif.ler(recurso("ilustracao_retrato.jpg").readBytes()).ficha
        exige(f == Ficha("Sony a6400", "30mm F1.4 DC DN", "30mm", "f/1.8", "1/250s", "ISO 400", -0.7)) { "$f" }
        "${f.camera}, ${f.ajustes().joinToString(", ")}"
    }

    teste("cores da foto") {
        val mini = Redutor.reduzir(fonte, 1, Recorte(0.0, 0.0, foto.width.toDouble(), foto.height.toDouble()), 64, 64)
        val c = Cores.daFoto(mini)
        exige(c == Cores.daFoto(mini)) { "a mesma foto deu cores diferentes" }
        exige(c.size in 3..6 && c.toSet().size == c.size && c.all { it ushr 24 == 255 }) { "$c" }
        fun luz(k: Int) = (k shr 16 and 255) * .3 + (k shr 8 and 255) * .59 + (k and 255) * .11
        exige(luz(c[0]) > 215 && luz(c[1]) < 70) { "claro ${luz(c[0])}, escuro ${luz(c[1])}" }
        exige(Cores.daFoto(IntArray(500) { 0xFF808080.toInt() }).isNotEmpty() && Cores.daFoto(IntArray(0)).isEmpty()) { "foto lisa ou vazia" }
        "${c.size} cores"
    }

    teste("modelos cabem no carrossel, sem esticar foto") {
        for (m in Modelos.todos) for (h in Formato.entries) for (n in listOf(1, 2, m.fotos)) {
            val p = m.montar(List(n) { FotoDoModelo("f$it", listOf(6000, 3000, 1800)[it % 3], listOf(4000, 4000, 1200)[it % 3]) }, h, 50)
            exige(p.slides == m.slides && p.slides <= MAX_SLIDES && p.soltas.size == m.vagas.size) { "${m.id}: quantidade" }
            val ids = p.blocos.map { it.id } + p.soltas.map { it.id }; exige(ids.toSet().size == ids.size) { "${m.id}: ids repetidos" }
            val qs = p.soltas.map { Layout.quadro(p, it) }
            for ((s, q) in p.soltas.zip(qs)) {
                val r = Layout.recorte(s, q)
                exige(r.x >= -1e-6 && r.y >= -1e-6 && r.x + r.w <= s.fotoW + 1e-6 && r.y + r.h <= s.fotoH + 1e-6) { "${m.id}: recorte fora da foto" }
                exige(abs(r.w / q.w - r.h / q.h) < 1e-6 * r.w) { "${m.id}: foto esticada" }
                exige(q.x >= 0 && q.x + q.w <= p.larguraTotal && q.y >= -1 && q.y + q.h <= h.altura + 1) { "${m.id} em ${h.rotulo}: quadro fora, $q" }
            }
            for (i in qs.indices) for (j in 0 until i) { val a = qs[i]; val b = qs[j]
                exige(a.x >= b.x + b.w || b.x >= a.x + a.w || a.y >= b.y + b.h || b.y >= a.y + a.h) { "${m.id} em ${h.rotulo}: quadros ${j + 1} e ${i + 1} se cobrem" } }
        }
        "${Modelos.todos.size} modelos, nos dois formatos"
    }

    teste("legenda da Polaroid") {
        val b = Bloco(1, "f", 100, 100, estilo = Estilo.POLAROID, ficha = Ficha("Sony a6400", null, "30mm", "f/1.8"))
        exige(b.linhas() == Legenda("30mm, f/1.8", "Sony a6400")) { "${b.linhas()}" }
        exige(b.copy(legenda = Legenda("Paraty, RJ", "")).linhas() == Legenda("Paraty, RJ", "")) { "texto próprio" }
        "ok"
    }

    teste("EXIF estragado não derruba o app") {
        val rnd = Random(5); val a = arq.readBytes().copyOf(4096)
        repeat(20000) { val c = a.copyOf(rnd.nextInt(0, a.size)); repeat(8) { if (c.isNotEmpty()) c[rnd.nextInt(minOf(c.size, 400))] = rnd.nextInt().toByte() }; Exif.ler(c) }
        "20 mil arquivos corrompidos"
    }

    teste("foto solta atravessa o corte sem emenda") {
        val h = 1440
        var p = Projeto(blocos = listOf(Bloco.liso(1, 2), Bloco(2, "a", foto.width, foto.height)))
        // uma em cada tipo de corte: dentro do bloco liso, entre blocos, e saindo por cima e pela ponta
        p = p.copy(soltas = listOf(
            p.posicionar(Solta(10, "a", foto.width, foto.height, 1, 0.0, 0.0, 761.0, Borda.BRANCA), 1080.0, 500.0),
            p.posicionar(Solta(11, "a", foto.width, foto.height, 1, 0.0, 0.0, 700.0, Borda.PRETA), 2160.0, 1000.0),
            p.posicionar(Solta(12, "a", foto.width, foto.height, 1, 0.0, 0.0, 900.0), 3240.0, 10.0),
        ))
        val tiras = (0..2).map { n -> TelaJava(h, 0).also { Montador.slide(p, n, { Montador.Aberta(fonte, 1) }, it, it::origem) }.img }
        var mx = 0; var vistos = 0
        for (s in p.soltas) {
            val q = Layout.quadro(p, s)
            val inteira = Redutor.reduzir(fonte, 1, Recorte(0.0, 0.0, foto.width.toDouble(), foto.height.toDouble()), q.w, q.h)
            for (y in 0 until q.h) for (x in 0 until q.w) {
                val gx = q.x + x; val gy = q.y + y
                if (gx !in 0 until 3 * LARGURA || gy !in 0 until h) continue
                val e = inteira[y * q.w + x]; val o = tiras[gx / LARGURA].getRGB(gx % LARGURA, gy); vistos++
                for (d in intArrayOf(0, 8, 16)) mx = maxOf(mx, abs((e shr d and 255) - (o shr d and 255)))
            }
        }
        exige(mx <= 1) { "diferença $mx" }
        exige(tiras[0].getRGB(5, 5) == -1) { "fundo liso" }
        "$vistos pixels conferidos, diferença máxima $mx"
    }

    teste("foto solta acompanha o bloco e nunca sai do carrossel") {
        val a = Bloco.liso(1, 2); val b = Bloco(2, "a", 1800, 1200); val c = Bloco(3, "b", 1800, 1200, 3)
        val p0 = Projeto(blocos = listOf(a, b, c))
        val p = p0.copy(soltas = listOf(p0.posicionar(Solta(9, "s", 800, 600, 1, 0.0, 0.0, 500.0), 2500.0, 700.0)))
        exige(p.soltas[0].ancora == 2L && p.centro(p.soltas[0]) == 2500.0) { "presa ao bloco errado: ${p.soltas[0]}" }
        p.comBlocos(listOf(b, a, c)).let { exige(it.centro(it.soltas[0]) == 340.0) { "não acompanhou a troca de ordem" } }
        p.comBlocos(listOf(a, c)).let { exige(it.centro(it.soltas[0]) == 2500.0 && it.soltas[0].ancora == 3L) { "mudou de lugar ao remover o bloco" } }
        exige(p.comBlocos(emptyList()).soltas.isEmpty()) { "sobrou foto sem bloco" }
        exige(Layout.ima(p, 1085.0, 725.0, 10.0) == (1080.0 to 720.0) && Layout.ima(p, 1200.0, 600.0, 10.0) == (1200.0 to 600.0)) { "ímã" }
        val rnd = Random(8); var q = p
        repeat(20000) {
            q = when (rnd.nextInt(4)) {
                0 -> q.comBlocos(q.blocos.shuffled(rnd))
                1 -> q.comBlocos(q.blocos.map { it.copy(slides = rnd.nextInt(1, 5)) })
                2 -> q.comFormato(Formato.entries.random(rnd))
                else -> q.trocar(q.posicionar(q.soltas[0], rnd.nextDouble(-900.0, 20000.0), rnd.nextDouble(-900.0, 3000.0)))
            }
            val x = q.centro(q.soltas[0]); exige(x >= 0 && x <= q.larguraTotal && q.soltas[0].y in 0.0..q.formato.altura.toDouble()) { "fora: $x" }
        }
        repeat(5000) {
            val s = Solta(1, "a", rnd.nextInt(200, 8000), rnd.nextInt(200, 8000), 1, 0.0, 0.0, 500.0, proporcao = rnd.nextDouble(.4, 3.0))
            val k = Ret(0, 0, 500, Math.round(500 / s.proporcao!!).toInt()); var z = s
            repeat(4) { z = Layout.enquadrar(z, k, rnd.nextDouble(-900.0, 900.0), rnd.nextDouble(-900.0, 900.0), rnd.nextDouble(.4, 2.5)) }
            val r = Layout.recorte(z, k)
            exige(r.x >= -1e-6 && r.y >= -1e-6 && r.x + r.w <= s.fotoW + 1e-6 && r.y + r.h <= s.fotoH + 1e-6 && z.largura == 500.0) { "enquadramento saiu da foto: $z" }
        }
        "25 mil mudanças"
    }

    teste("só aceita atualização legítima") {
        val h = "a".repeat(64); val g = "b".repeat(64)
        val u = "https://github.com/Rafa-Russo/Tripti/releases/download/v1.2.3/Tripti-1.2.3.apk"
        fun t(tag: String = "v1.2.3", url: String = u, tam: Long = 400_000, d: String? = "sha256:$h", n: String? = "SHA-256: $h") = Lancamento.avaliar(tag, url, tam, d, n)
        exige(t() == Nova("1.2.3", u, 400_000, h)) { "a legítima foi recusada" }
        exige(t(n = null) != null && t(d = null) != null) { "basta uma das fontes do hash" }
        val ruins = mapOf(
            "sem hash" to t(d = null, n = null), "hashes diferentes" to t(d = "sha256:$g"), "hash curto" to t(d = "sha256:abc", n = "SHA-256: abc"),
            "outro repositório" to t(url = u.replace("Rafa-Russo", "outra-pessoa")), "http" to t(url = u.replace("https", "http")), "outro arquivo" to t(url = u.replace("Tripti-1", "Tripti-9")),
            "tag estranha" to t(tag = "v1.2.3-beta"), "tag com lixo" to t(tag = "v1.2.3\n"), "vazio" to t(tam = 0), "gigante" to t(tam = 1L shl 40),
        ).filterValues { it != null }.keys
        exige(ruins.isEmpty()) { "aceitou: $ruins" }
        exige(Lancamento.comparar("0.10.0", "0.9.9") > 0 && Lancamento.comparar("1.0.0", "1.0.0") == 0 && Lancamento.comparar("0.2.0", "0.2.1") < 0) { "comparação de versões" }
        "10 casos recusados"
    }

    teste("foto única vai para o post do Instagram") {
        val feed = "com.instagram.share.handleractivity.ShareHandlerActivity"
        val outras = listOf("com.instagram.direct.share.handler.DirectShareHandlerActivity", "com.instagram.share.handleractivity.StoryShareHandlerActivity", "com.instagram.share.handleractivity.ClipsShareHandlerActivity")
        exige(Instagram.portaDoPost(outras + feed) == feed) { "não achou a do post" }
        exige(Instagram.portaDoPost(outras) == null && Instagram.portaDoPost(emptyList()) == null) { "escolheu uma que não é a do post" }
        "ok"
    }

    teste("nomes de projeto não se repetem") {
        exige(Nomeador.novo(24, 12, listOf()) == "Post de 24/12" && Nomeador.novo(24, 12, listOf("Post de 24/12", "Post de 24/12 (2)")) == "Post de 24/12 (3)") { "nome novo" }
        exige(Nomeador.copia("Praia", listOf("Praia", "Praia, cópia")) == "Praia, cópia (2)") { "cópia" }
        "ok"
    }

    teste("ficha comprida cabe no slide") {
        val f = Ficha("Fabricante Modelo Comprido Mark III", "Objetiva 100-400mm F4.5-6.3 DG DN OS Contemporary", "400mm", "f/6.3", "1/8000s", "ISO 102400", -1.0)
        val comprida = Legenda("Parque Nacional da Chapada dos Veadeiros, Alto Paraíso, GO", "um texto livre bem comprido para ver se ainda cabe no papel")
        for (e in Estilo.entries) for (n in listOf(1, 3)) for (lado in Lado.entries) for (h in Formato.entries.map { it.altura }) for (leg in listOf(null, comprida)) {
            val b = Bloco(1, "f", 1800, 1200, n, e, ficha = f, lado = lado, legenda = leg)
            val q = Layout.quadro(b, h)
            val t = TelaJava(h, 0)
            Cartoes.frente(object : Pincel by t {
                override fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int) {
                    val x2 = x + t.largura(s, fonte, tamanho); val onde = "$e $lado $n slides: '$s'"
                    exige((x / LARGURA).toInt() == (x2 / LARGURA).toInt() && x % LARGURA >= 40 && x2 % LARGURA <= LARGURA - 40) { "$onde cortado, de $x a $x2" }
                    exige(base < h - 20 && base - tamanho * .7f > 30) { "$onde fora da altura, em $base" }
                    exige(tamanho >= 20) { "$onde com letra de $tamanho px" }
                    if (e == Estilo.MINIMA) exige(x2 <= q.x || x >= q.x + q.w || base <= q.y || base - tamanho * .7f >= q.y + q.h) { "$onde em cima da foto" }
                }
            }, b, h)
        }
        "todos os estilos, lados e formatos"
    }

    teste("tempo de um slide a partir de 24 MP") {
        val g = FonteMemoria(IntArray(6000 * 4000) { it * 31 or (255 shl 24) }, 6000, 4000)
        val b = Bloco(1, "f", 6000, 4000); repeat(2) { Montador.slide(b, 0, 1440, g, 1, TelaJava(1440, 0)) }
        val t0 = System.nanoTime(); val t = TelaJava(1440, 0); Montador.slide(b, 0, 1440, g, 1, t); val t1 = System.nanoTime(); jpeg(pixels(t.img), 1080, 1440); val t2 = System.nanoTime()
        "redução ${(t1 - t0) / 1000000} ms, JPEG ${(t2 - t1) / 1000000} ms"
    }

    if (falhas > 0) { println("$falhas teste(s) reprovado(s)"); exitProcess(1) }
    println("tudo certo")
}
