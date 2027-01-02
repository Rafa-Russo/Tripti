package com.russo.tripti.core

import java.io.File
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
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
        for (m in Modelos.todos) for (h in Formato.entries) for (n in listOf(1, 2, m.lugares)) {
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
        "${Modelos.todos.size} modelos, nos três formatos"
    }

    teste("modelo abre vazio e é preenchido um a um") {
        fun f(n: Int, de: Int = 0) = List(n) { FotoDoModelo("f${it + de}", 6000, 4000, cores = listOf(0xFF000000.toInt() + it + 1, 0xFF101010.toInt() + it, 0xFF202020.toInt() + it)) }
        fun v(n: Int) = List(n) { FotoDoModelo("v$it", 1920, 1080, video = Video(8_000)) }
        fun Projeto.lugar(id: Long) = soltas.firstOrNull { it.id == id }?.let { Layout.quadro(this, it) } ?: Ret(inicio(blocos.indexOfFirst { it.id == id }), 0, 0, 0)
        fun Projeto.uri(id: Long) = soltas.firstOrNull { it.id == id }?.uri ?: blocos.first { it.id == id }.uri
        for (m in Modelos.todos) for (h in Formato.entries) {
            val onde = "${m.id} em ${h.rotulo}"
            val z = m.vazio(h, 50); val nums = z.vagos().map { it.espaco.n }
            exige(!z.temFoto() && z.slides == m.slides && nums.toSet() == (0 until m.lugares).toSet() && nums == nums.sorted()) { "$onde: espaços $nums" }
            exige(z.semVagos().let { p -> p.soltas.isEmpty() && p.slides == m.slides && p.blocos.all { it.liso } } && z.slidesDoPost().isEmpty()) { "$onde: vazio ainda mostra algo" }
            exige(m.videos.all { n -> z.vagos().filter { it.espaco.n == n }.all { it.emUmSlide && it.espaco.video } }) { "$onde: espaço de vídeo em cima de um corte" }
            // de trás para a frente, para provar que a ordem é da pessoa: só o espaço tocado muda, e nada sai do lugar
            var p = z; var k = 0
            while (p.vagos().isNotEmpty()) {
                val alvo = p.vagos().last(); val antes = p; p = p.por(alvo.id, f(1, k++)[0])
                val novos = antes.vagos().map { it.id } - p.vagos().map { it.id }.toSet()
                exige(alvo.id in novos && antes.vagos().filter { it.id in novos }.all { it.espaco.n == alvo.espaco.n }) { "$onde: encheu $novos ao tocar em ${alvo.id}" }
                exige((p.blocos.map { it.id } + p.soltas.map { it.id }).all { antes.lugar(it) == p.lugar(it) && (it in novos || antes.uri(it) == p.uri(it)) }) { "$onde: mexeu em outro espaço" }
            }
            exige(k == m.lugares && p.slidesDoPost() == (0 until m.slides).toList() && p.blocos.all { it.tom == null }) { "$onde: $k fotos, slides ${p.slidesDoPost()}" }
            // tirar devolve o espaço no mesmo lugar, e outra foto pode entrar nele
            for (id in p.blocos.filter { it.espaco != null }.map { it.id } + p.soltas.map { it.id }) {
                val q = p.esvaziar(id)
                exige(q.vagos().map { it.id } == listOf(id) && q.lugar(id) == p.lugar(id)) { "$onde: tirar $id" }
                exige(q.por(id, f(1, 90)[0]).let { it.uri(id) == "f90" && it.vagos().isEmpty() }) { "$onde: voltar $id" }
            }
            // várias de uma vez, em qualquer mistura
            for (nv in 0..5) for (nf in 0..m.lugares) {
                val l = v(nv) + f(nf); val (c, sobra) = z.preencher(l)
                val usados = (c.blocos.map { it.uri } + c.soltas.map { it.uri }).filter { it.isNotEmpty() }
                exige(usados.toSet() == (l - sobra.toSet()).map { it.uri }.toSet() && usados.filter { it[0] == 'v' }.let { it.size == it.toSet().size }) { "$onde: $usados de ${l.size}, sobra ${sobra.size}" }
                exige(sobra.none { it.video == null } || c.vagos().isEmpty()) { "$onde: foto de fora com espaço livre" }
                exige(c.videosPorSlide().all { it <= Video.POR_SLIDE } || m.videos.isEmpty()) { "$onde: ${c.videosPorSlide().toList()} vídeos" }
                exige(c.umSom().let { x -> (0 until x.slides).all { n -> x.videosDe(n).count { it.video.comSom } <= 1 } }) { "$onde: duas falas" }
                if (nv <= m.videos.size) exige(c.emendasComVideo().isEmpty()) { "$onde: foto entra em um slide de vídeo" }
                if (nf + nv > 0 && c.vagos().isNotEmpty()) c.semVagos().let { s -> exige(s.vagos().isEmpty() && s.slides == c.slides) { "$onde: sem vagos" } }
            }
        }
        // a cor do fundo vem da primeira foto que entrar, e só dela
        val passeio = Modelos.todos.first { it.id == "passeio" }.vazio(Formato.F34)
        val um = passeio.por(passeio.vagos()[3].id, f(1)[0]); exige(um.blocos[0].cor == f(1)[0].cores[0]) { "cor da primeira" }
        exige(um.por(um.vagos()[0].id, f(2)[1]).blocos[0].cor == um.blocos[0].cor) { "a segunda foto mudou a cor" }
        // um slide vazio de propósito vai para o post; um só com espaços vazios, não
        val r = Modelos.todos.first { it.id == "cenas" }.vazio(Formato.F34).preencher(v(2)).first
        exige(r.slidesDoPost() == listOf(0) && r.copy(soltas = r.soltas.filter { !it.vaga }).slidesDoPost() == listOf(0, 1, 2)) { "${r.slidesDoPost()}" }
        "${Modelos.todos.size} modelos, nos três formatos"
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

    teste("o que aparece em um slide só") {
        val p = Projeto(blocos = listOf(Bloco(1, "a", 6000, 4000, slides = 2), Bloco.liso(2, 1)), soltas = listOf(
            Solta(11, "b", 1000, 1000, 1, 1080.0, 700.0, 400.0), Solta(12, "c", 1000, 1000, 2, 540.0, 700.0, 400.0), Solta(13, "d", 1000, 1000, 2, 0.0, 300.0, 400.0)))
        val l = (0 until p.slides).map(p::idsDoSlide)
        exige(l == listOf(setOf(1L, 11L), setOf(1L, 11L, 13L), setOf(2L, 12L, 13L))) { "$l" }
        "inclui quem entra pela metade"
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
        exige((0..2 * p.slides).map { Layout.guia(p, it * 540.0) } == listOf("Borda") + (1 until 2 * p.slides).map { if (it % 2 == 1) "Meio do slide" else "Corte" } + "Borda") { "nome da linha-guia" }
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

    teste("ordem das fotos por cima") {
        val b = Bloco.liso(1, 3)
        fun s(id: Long, x: Double) = Solta(id, "f$id", 1000, 1000, 1, x, 700.0, 400.0)
        // a 11 e a 12 encostam; a 13 está longe; a 14 encosta só na 11
        val p = Projeto(blocos = listOf(b), soltas = listOf(s(11, 600.0), s(12, 800.0), s(13, 2500.0), s(14, 300.0)))
        fun ordem(q: Projeto?) = q?.soltas?.map { it.id }
        check(ordem(p.mudarCamada(11, true)) == listOf(12L, 11L, 13L, 14L)) { "passa só a que encosta" }
        check(ordem(p.mudarCamada(11, true)?.mudarCamada(11, true)) == listOf(12L, 13L, 14L, 11L)) { "pula a que está longe" }
        check(ordem(p.mudarCamada(14, false)) == listOf(14L, 11L, 12L, 13L)) { "vai para trás" }
        check(p.mudarCamada(11, false) == null && p.mudarCamada(13, true) == null && p.mudarCamada(99, true) == null) { "nada a fazer" }
        check(p.mudarCamada(11, true)?.mudarCamada(11, false)?.soltas == p.soltas) { "ida e volta" }
        // vídeo levado para um slide que já tem som entra mudo, esteja na frente ou atrás
        val v = Video(5_000, 0, 5_000, true, true)
        for (l in listOf(listOf(21L, 22L), listOf(22L, 21L))) {
            val q = Projeto(blocos = listOf(b), soltas = l.map { s(it, 540.0).copy(video = v) }).umSomSemTirarDe(21)
            check(q.soltas.first { it.id == 22L }.video!!.comSom && !q.soltas.first { it.id == 21L }.video!!.comSom) { "o som de quem já estava" }
        }
        "toque a toque, só entre as que encostam"
    }
    teste("texto por cima cabe no papel dele e em um slide só") {
        val med = TelaJava(10, 0); val rnd = Random(5); val vazia = Solta(9, "", 1, 1, 1, 540.0, 700.0, 1.0)
        val frases = listOf("RJ", "Órgão çá, gypsy QUÊ", "Três dias em\nParaty", "um\ndois\ntrês", "M".repeat(Texto.MAX_LETRAS))
        for (f in Fonte.entries) for (l in frases) for (e in listOf(true, false)) {
            var p = Projeto(blocos = listOf(Bloco.liso(1, 3)))
            p = p.copy(soltas = listOf(p.encaixar(Letreiro.por(med, vazia, Texto(l, f, if (e) -1 else 0xFF000000.toInt(), e)))))
            // toda a tinta cai dentro do quadro que a pessoa toca e arrasta
            val s0 = p.soltas[0]; val q = Layout.quadro(p, s0); val t = TelaJava(1440, 0); t.retangulo(0f, 0f, 1080f, 1440f, 0xFFFF0000.toInt()); Letreiro.desenhar(t, s0, q)
            var tinta = 0
            for (y in 0 until 1440) for (x in 0 until LARGURA) {
                val dentro = x in q.x until q.x + q.w && y in q.y until q.y + q.h; val c = t.img.getRGB(x, y) and 0xFFFFFF
                if (c != 0xFF0000) exige(dentro) { "$f, $l: tinta fora do quadro em $x, $y; $q" }
                if (dentro && (c and 255) < 90 && (c shr 16) < 90) tinta++
            }
            exige(tinta > 60) { "$f, $l: sem letra" }
            repeat(200) {
                var s = p.soltas[0]
                if (rnd.nextBoolean()) s = p.posicionar(Layout.redimensionar(s, rnd.nextDouble(.3, 3.0)), rnd.nextDouble(-500.0, 4000.0), rnd.nextDouble(0.0, 1440.0))
                else s = p.encaixar(Letreiro.por(med, s, Texto(frases.random(rnd), Fonte.entries.random(rnd))))
                p = p.trocar(s); val r = Layout.quadro(p, s)
                exige((r.x + 1).floorDiv(LARGURA) == (r.x + r.w - 2).floorDiv(LARGURA)) { "atravessou o corte: $r" }
            }
        }
        // trocar as palavras mantém o tamanho da letra, e o desenho não depende de haver foto
        val a = Letreiro.por(med, vazia, Texto("Um")).let { Layout.redimensionar(it, 1.5) }; val b = Letreiro.por(med, a, Texto("Um dois três"))
        exige(abs(Letreiro.tamanho(a) - Letreiro.tamanho(b)) < 0.01) { "a letra mudou de tamanho" }
        val p = Projeto(blocos = listOf(Bloco.liso(1, 1)), soltas = listOf(a))
        exige(Montador.fotosDoSlide(p, 0).isEmpty() && p.fotos().isEmpty() && p.vagos().isEmpty() && !Layout.faltaPixel(a) && p.semVagos() == p && p.slidesDoPost() == listOf(0)) { "tratado como foto" }
        exige(Texto.arrumar("  a \n\n b\nc\nd ") == "a\nb\nc d" && Texto.arrumar(" \n ") == "") { "arrumar" }
        val vermelho = 0xFFC23B30.toInt(); fun com(t: Texto, k: Double) = Layout.redimensionar(Letreiro.por(med, vazia, t), k)
        exige(Letreiro.borra(com(Texto("a", cor = vermelho), .4)) && !Letreiro.borra(com(Texto("a", cor = vermelho), 1.0)) && !Letreiro.borra(com(Texto("a", cor = vermelho, etiqueta = true), .4)) && !Letreiro.borra(com(Texto("a"), .4))) { "aviso de letra que borra" }
        "4 letras, até ${Texto.MAX_LINHAS} linhas, com e sem etiqueta"
    }
    teste("sombra e fita continuam no slide vizinho") {
        val f = FonteMemoria(IntArray(600 * 800) { 0xFF3262A8.toInt() }, 600, 800)
        val p0 = Projeto(blocos = listOf(Bloco.liso(1, 2)))
        fun slides(s: Solta) = p0.copy(soltas = listOf(s)).let { p -> (0..1).map { n -> TelaJava(1440, 0).also { t -> Montador.slide(p, n, { Montador.Aberta(f, 1) }, t, t::origem) }.img } }
        fun desenho(s: Solta) = TelaJava(1440, 0, largura = 2160).also { t -> val q = Layout.quadro(p0, s); Cartoes.fundo(t, p0.blocos[0], 1440); Acabamento.atras(t, s, q); t.retangulo(q.x.toFloat(), q.y.toFloat(), q.w.toFloat(), q.h.toFloat(), 0xFF3262A8.toInt()); Acabamento.naFrente(t, s, q) }.img
        val lisa = Solta(12, "f", 600, 800, 1, 0.0, 700.0, 500.0, Borda.BRANCA)
        // sobre o corte, encostada nele e longe dele; a foto encostada só joga sombra e fita para o outro lado
        for (x in listOf(1080.0, 1080.0 - 250 - 17 - 2, 400.0)) for ((sombra, fita) in listOf(true to false, false to true, true to true)) {
            val s = lisa.copy(x = x, sombra = sombra, fita = fita); val l = slides(s); val todo = desenho(s)
            for (n in 0..1) { val (e, m) = erro(pixels(l[n]), todo.getRGB(n * 1080, 0, 1080, 1440, null, 0, 1080)); exige(m <= 1) { "x $x, slide $n: erro $e, máximo $m" } }
            exige(l.any { !pixels(it).contentEquals(pixels(slides(lisa.copy(x = x))[l.indexOf(it)])) }) { "nada mudou" }
        }
        val s = lisa.copy(x = 1080.0 - 250 - 17 - 2, sombra = true); exige(pixels(slides(s)[1]).any { it != -1 }) { "a sombra parou no corte" }
        // só a sombra de um vídeo não faz o vizinho virar vídeo
        val v = p0.copy(soltas = listOf(s.copy(video = Video(5_000), fita = true))); exige(Montador.temVideo(v, 0) && !Montador.temVideo(v, 1) && Montador.fotosDoSlide(p0.copy(soltas = listOf(s)), 1).isEmpty()) { "slide vizinho" }
        // sai da borda da foto para o nada, sem degrau
        val i = slides(lisa.copy(x = 540.0, sombra = true))[0]; val base = 700 + 333 + 17; val tons = (base + 1..base + 60).map { i.getRGB(540, it) and 255 }
        exige(tons.first() in 150..215 && tons.last() == 255 && tons.zipWithNext().all { (a, b) -> b >= a && b - a < 9 }) { "degrau na sombra: $tons" }
        "emenda igual ao desenho inteiro"
    }
    teste("foto girada: 0° não muda nada e o giro sai do original em uma conta só") {
        val q = Ret(130, 90, 640, 427); val r = Recorte(100.0, 60.0, 1500.0, 1000.78)
        val z = Redutor.girado(fonte, 1, r, q, 0.0, q); val certo = Redutor.reduzir(fonte, 1, r, q.w, q.h)
        val (_, m0) = erro(z, certo); exige(m0 <= 1) { "a conta do giro, com 0°, difere $m0 da redução de sempre" }
        // o caminho de 0° no slide é o de sempre: a foto entra pronta, sem passar pelo giro
        val p = Projeto(blocos = listOf(Bloco.liso(1, 1)), soltas = listOf(Solta(9, "a", foto.width, foto.height, 1, 540.0, 700.0, 640.0)))
        val t = TelaJava(1440, 0); Montador.slide(p, 0, { Montador.Aberta(fonte, 1) }, t, t::origem); val k = Layout.quadro(p, p.soltas[0])
        exige(t.img.getRGB(k.x, k.y, k.w, k.h, null, 0, k.w).contentEquals(Redutor.reduzir(fonte, 1, Recorte(0.0, 0.0, foto.width.toDouble(), foto.height.toDouble()), k.w, k.h))) { "0° mudou a foto" }

        // conta de referência: cada ponto somado à parte, em duas dimensões, com o filtro alinhado à tela
        fun linear(v: Int): Double { val c = v / 255.0; return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4) }
        fun srgb(l: Double) = Math.round(255 * (if (l <= 0.0031308) l * 12.92 else 1.055 * Math.pow(l, 1 / 2.4) - 0.055)).toInt().coerceIn(0, 255)
        fun lz(x: Double): Double { val a = abs(x); return if (a < 1e-9) 1.0 else if (a >= 3) 0.0 else 3 * sin(PI * a) * sin(PI * a / 3) / (PI * PI * a * a) }
        val piores = ArrayList<Double>()
        for (g in listOf(-15.0, -4.0, 1.5, 15.0)) {
            val a = Math.toRadians(g); val c = cos(a); val s = sin(a); val e = r.w / q.w; val area = Ret(300, 180, 160, 120)
            val nosso = Redutor.girado(fonte, 1, r, q, g, area); val ref = IntArray(area.w * area.h) { i ->
                val dx = area.x + i % area.w + 0.5 - q.x - q.w / 2.0; val dy = area.y + i / area.w + 0.5 - q.y - q.h / 2.0
                val ux = r.x + r.w / 2 + (dx * c + dy * s) * e - 0.5; val uy = r.y + r.h / 2 + (dy * c - dx * s) * e - 0.5
                val v = DoubleArray(3); var soma = 0.0; val al = (3 * e * 1.3).toInt() + 1
                for (y in uy.toInt() - al..uy.toInt() + al) for (x in ux.toInt() - al..ux.toInt() + al) {
                    val fx = (x - ux) / e; val fy = (y - uy) / e; val w = lz(fx * c - fy * s) * lz(fx * s + fy * c); if (w == 0.0) continue
                    val o = foto.getRGB(x.coerceIn(0, foto.width - 1), y.coerceIn(0, foto.height - 1)); soma += w
                    for (n in 0..2) v[n] += w * linear(o shr (16 - 8 * n) and 255)
                }
                (255 shl 24) or (srgb(v[0] / soma) shl 16) or (srgb(v[1] / soma) shl 8) or srgb(v[2] / soma)
            }
            piores += psnr(nosso, ref); exige(nosso.all { it ushr 24 == 255 }) { "miolo transparente" }
        }
        exige(piores.min() > 45) { "giro longe da referência: $piores" }
        "contra a referência, pior caso %.1f dB".format(piores.min())
    }

    teste("foto girada: detalhe fino não vira padrão falso") {
        val n = 4320
        val z = IntArray(n * n) { i ->
            val x = i % n - n / 2.0; val y = i / n - n / 2.0; val l = .5 + .5 * cos(PI * (x * x + y * y) / n)
            (255 shl 24) or (Math.round(255 * (if (l <= .0031308) l * 12.92 else 1.055 * Math.pow(l, 1 / 2.4) - .055)).toInt() * 0x10101)
        }
        val r = Redutor.girado(FonteMemoria(z, n, n), 1, Recorte(0.0, 0.0, n.toDouble(), n.toDouble()), Ret(0, 0, 1080, 1080), 15.0, Ret(0, 0, 1080, 1080))
        var s = 0.0; var s2 = 0.0; var c = 0
        for (y in 0 until 1080) for (x in 0 until 1080) {
            val f = sqrt((x - 540.0) * (x - 540) + (y - 540.0) * (y - 540)) * 4 / n
            if (f > .22 && f < .47) { val v = (r[y * 1080 + x] and 255).toDouble(); s += v; s2 += v * v; c++ }
        }
        val m = s / c; val dp = sqrt(s2 / c - m * m)
        exige(dp < 1.5 && abs(m - 188) < 2) { "ruído $dp, média $m (certo: 188)" }
        "ruído %.2f de 255, brilho %.1f (certo: 188)".format(dp, m)
    }

    teste("foto girada: 8 rotações do EXIF, borda lisa e emenda exata") {
        // as linhas do arquivo têm que ser pedidas em ordem e dentro dele, senão a leitura em faixas do celular recomeçaria
        class Fiscal(val f: FonteDePixels) : FonteDePixels by f {
            var antes = -1
            override fun linha(y: Int, x0: Int, n: Int, destino: IntArray) { exige(y > antes && y < altura && x0 >= 0 && x0 + n <= largura) { "linha $y depois da $antes, $x0 + $n" }; antes = y; f.linha(y, x0, n, destino) }
            override fun soltar() { antes = -1 }
        }
        val fw = foto.width; val fh = foto.height; val r = Recorte(100.0, 60.0, 1500.0, 1000.0); val q = Ret(700, 500, 600, 400); var pior = 99.0
        for (g in listOf(-15.0, 7.0)) {
            val s = Solta(1, "a", fw, fh, 1, 0.0, 0.0, 600.0, giro = g); val c = Layout.caixa(s, q); val certo = Redutor.girado(fonte, 1, r, q, g, c)
            for (o in 1..8) {
                val w = if (o >= 5) fh else fw; val h = if (o >= 5) fw else fh
                val a = IntArray(w * h) { i -> val x = i % w; val y = i / w
                    val (ux, uy) = when (o) { 2 -> fw - 1 - x to y; 3 -> fw - 1 - x to fh - 1 - y; 4 -> x to fh - 1 - y; 5 -> y to x; 6 -> fw - 1 - y to x; 7 -> fw - 1 - y to fh - 1 - x; 8 -> y to fh - 1 - x; else -> x to y }
                    foto.getRGB(ux, uy) }
                val nosso = Redutor.girado(Fiscal(FonteMemoria(a, w, h)), o, r, q, g, c)
                exige(nosso.indices.all { nosso[it] ushr 24 == certo[it] ushr 24 }) { "EXIF $o: contorno" }
                val dentro = nosso.indices.filter { nosso[it] ushr 24 == 255 }; val d = psnr(IntArray(dentro.size) { nosso[dentro[it]] }, IntArray(dentro.size) { certo[dentro[it]] })
                exige(d > 41) { "EXIF $o com $g°: %.1f dB".format(d) }; pior = minOf(pior, d)
                // partida em qualquer lugar, dá os mesmos pixels
                val corte = 1000 - c.x; val esq = Redutor.girado(FonteMemoria(a, w, h), o, r, q, g, Ret(c.x, c.y, corte, c.h)); val dir = Redutor.girado(FonteMemoria(a, w, h), o, r, q, g, Ret(1000, c.y, c.w - corte, c.h))
                for (y in 0 until c.h) for (x in 0 until c.w) exige(nosso[y * c.w + x] == if (x < corte) esq[y * corte + x] else dir[y * (c.w - corte) + x - corte]) { "EXIF $o: emenda em $x, $y" }
            }
            // a borda contra uma cobertura medida em 16 x 16 pontos por pixel
            val t = Math.toRadians(g); var mx = 0.0; var soma = 0.0
            for (y in 0 until c.h) for (x in 0 until c.w) {
                val o = (certo[y * c.w + x] ushr 24) / 255.0; soma += o
                var k = 0; if (o > 0 && o < 1 || (x + y) % 37 == 0) { for (i in 0..15) for (j in 0..15) { val dx = c.x + x + (i + .5) / 16 - 1000; val dy = c.y + y + (j + .5) / 16 - 700
                    if (abs(dx * cos(t) + dy * sin(t)) <= 300 && abs(dy * cos(t) - dx * sin(t)) <= 200) k++ }; mx = maxOf(mx, abs(o - k / 256.0)) }
            }
            exige(mx < 0.14 && abs(soma - 240000) < 60) { "borda: erro $mx, área $soma" }
        }
        val liso = Redutor.girado(FonteMemoria(IntArray(900 * 600) { 0xFF3262A8.toInt() }, 900, 600), 1, Recorte(0.0, 0.0, 900.0, 600.0), Ret(100, 100, 300, 200), 9.0, Ret(60, 40, 400, 330))
        exige(liso.all { it == 0 || it and 0xFFFFFF == 0x3262A8 }) { "cor lisa mudou" }
        "pior rotação %.1f dB".format(pior)
    }

    teste("foto girada por cima: slides, camadas, enquadramento e modelo") {
        val p0 = Projeto(blocos = listOf(Bloco.liso(1, 2, Papel.KRAFT)))
        fun slides(s: Solta) = p0.copy(soltas = listOf(s)).let { p -> (0..1).map { n -> TelaJava(1440, 0).also { t -> Montador.slide(p, n, { Montador.Aberta(fonte, 1) }, t, t::origem) }.img } }
        val lisa = Solta(12, "a", foto.width, foto.height, 1, 1080.0, 700.0, 620.0, Borda.BRANCA, sombra = true, fita = true)
        for (g in listOf(-15.0, -3.5, 15.0)) for (x in listOf(1080.0, 1440.0, 760.0, 700.0)) for (y in listOf(700.0, 40.0)) {
            val s = lisa.copy(x = x, y = y, giro = g); val l = slides(s); val q = Layout.quadro(p0, s)
            val todo = TelaJava(1440, 0, largura = 2160).also { t ->
                Cartoes.fundo(t, p0.blocos[0], 1440); val c = Layout.caixa(s, q)
                t.girado(g, q.x + q.w / 2f, q.y + q.h / 2f) { Acabamento.atras(t, s, q) }
                t.colar(Redutor.girado(fonte, 1, Layout.recorte(s, q), q, g, c), c.x, c.y, c.w, c.h)
                t.girado(g, q.x + q.w / 2f, q.y + q.h / 2f) { Acabamento.naFrente(t, s, q) }
            }.img
            for (n in 0..1) { val (e, m) = erro(pixels(l[n]), todo.getRGB(n * 1080, 0, 1080, 1440, null, 0, 1080)); exige(m <= 2) { "$g°, x $x, y $y, slide $n: erro $e, máximo $m" } }
        }
        // o canto girado que passa do corte leva a foto ao vizinho
        val q = Layout.quadro(p0, lisa); val reta = lisa.copy(x = 1080.0 - q.w / 2 - 25, sombra = false, fita = false); fun fotos(s: Solta) = Montador.fotosDoSlide(p0.copy(soltas = listOf(s)), 1)
        exige(fotos(reta).isEmpty() && fotos(reta.copy(giro = 15.0)) == setOf("a")) { "canto no vizinho" }
        // vídeo, texto e espaço de vídeo ficam retos, e giro estragado no arquivo não passa do limite
        exige(lisa.copy(giro = 9.0, video = Video(5_000)).inclinacao == 0.0 && lisa.copy(giro = 9.0, texto = Texto("a")).inclinacao == 0.0 && lisa.copy(uri = "", giro = 9.0, espaco = Espaco(0, true)).inclinacao == 0.0 && lisa.copy(giro = 80.0).inclinacao == Layout.GIRO_MAX) { "quem não gira" }
        // arrastar na tela segue o dedo, mesmo com a foto inclinada
        val s = lisa.copy(giro = 15.0, proporcao = 1.0, zoom = 3.0); val k = Layout.quadro(p0, s); val r0 = Layout.recorte(s, k); val r1 = Layout.recorte(Layout.enquadrar(s, k, 40.0, 10.0, 1.0), k); val e = r0.w / k.w
        val ax = (r0.x - r1.x) / e; val ay = (r0.y - r1.y) / e; val t = Math.toRadians(15.0)
        exige(abs(ax * cos(t) - ay * sin(t) - 40) < 0.01 && abs(ax * sin(t) + ay * cos(t) - 10) < 0.01) { "o enquadramento não seguiu o dedo" }
        exige(p0.copy(soltas = listOf(lisa.copy(giro = 6.0))).comoModelo().soltas[0].let { it.giro == 6.0 && it.vaga }) { "o modelo perdeu o giro" }
        "emenda igual ao desenho inteiro"
    }
    teste("papel rasgado: foto intacta, sempre o mesmo rasgo e emenda exata") {
        // o contorno fica todo entre a beira da foto e a margem, em qualquer tamanho e forma
        for ((w, h) in listOf(160 to 160, 500 to 667, 1500 to 420, 90 to 900, 3240 to 2160)) for (id in listOf(1L, 7L, 123456789012L)) {
            val c = Rasgo.contorno(id, w, h); val m = Rasgo.margem(w.toDouble(), h.toDouble())
            for (l in listOf(c.beira, c.papel)) for (i in l.indices step 2) { val x = abs(l[i]) - w / 2f; val y = abs(l[i + 1]) - h / 2f; exige(maxOf(x, y) > 0.5f && x <= m + 0.01f && y <= m + 0.01f) { "$w x $h, foto $id: ponto em ${l[i]}, ${l[i + 1]}" } }
        }
        val um = Rasgo.contorno(5, 500, 667); repeat(60) { Rasgo.contorno(100L + it, 500, 667) }; val outro = Rasgo.contorno(5, 500, 667)
        exige(um !== outro && um.beira.contentEquals(outro.beira) && um.papel.contentEquals(outro.papel)) { "o rasgo mudou ao ser refeito" }
        exige(Rasgo.contorno(5, 500, 667) === outro) { "refez o contorno sem precisar" }
        exige(!um.beira.contentEquals(Rasgo.contorno(6, 500, 667).beira)) { "duas fotos com o mesmo rasgo" }
        exige((0 until 400).all { k -> abs(Rasgo.contorno(5, 1000, 1334).papel[k] / 2 - um.papel[k]) < 0.6f }) { "o rasgo mudou de desenho com o tamanho" }

        val p0 = Projeto(blocos = listOf(Bloco.liso(1, 2, Papel.KRAFT)))
        fun slides(s: Solta) = p0.copy(soltas = listOf(s)).let { p -> (0..1).map { n -> TelaJava(1440, 0).also { t -> Montador.slide(p, n, { Montador.Aberta(fonte, 1) }, t, t::origem) }.img } }
        val nua = Solta(12, "a", foto.width, foto.height, 1, 540.0, 700.0, 620.0); val q = Layout.quadro(p0, nua)
        fun miolo(s: Solta) = slides(s)[0].getRGB(q.x, q.y, q.w, q.h, null, 0, q.w)
        exige(miolo(nua).contentEquals(miolo(nua.copy(rasgado = true, sombra = true)))) { "o papel mudou pixels da foto" }
        exige(pixels(slides(nua.copy(rasgado = true, borda = Borda.PRETA))[0]).contentEquals(pixels(slides(nua.copy(rasgado = true))[0]))) { "a borda apareceu junto com o rasgo" }
        for (g in listOf(0.0, -9.0)) for (x in listOf(1080.0, 1080.0 - q.w / 2 - 20)) {
            val s = nua.copy(x = x, giro = g, rasgado = true, sombra = true, fita = true); val l = slides(s); val k = Layout.quadro(p0, s); val c = Layout.caixa(s, k)
            val todo = TelaJava(1440, 0, largura = 2160).also { t ->
                Cartoes.fundo(t, p0.blocos[0], 1440); t.girado(g, k.x + k.w / 2f, k.y + k.h / 2f) { Acabamento.atras(t, s, k) }
                if (g == 0.0) t.foto(Redutor.reduzir(fonte, 1, Layout.recorte(s, k), k.w, k.h), k.x, k.y, k.w, k.h) else t.colar(Redutor.girado(fonte, 1, Layout.recorte(s, k), k, g, c), c.x, c.y, c.w, c.h)
                t.girado(g, k.x + k.w / 2f, k.y + k.h / 2f) { Acabamento.naFrente(t, s, k) }
            }.img
            for (n in 0..1) { val (e, m) = erro(pixels(l[n]), todo.getRGB(n * 1080, 0, 1080, 1440, null, 0, 1080)); exige(m <= 2) { "$g°, x $x, slide $n: erro $e, máximo $m" } }
        }
        // só foto rasga; ligar e desligar devolve a borda, e o modelo mantém o rasgo
        val v = nua.copy(rasgado = true, borda = Borda.BRANCA, video = Video(5_000)); exige(!v.comRasgo && Layout.borda(v) == Layout.borda(v.copy(rasgado = false)) && !nua.copy(rasgado = true, texto = Texto("a")).comRasgo) { "quem não rasga" }
        exige(p0.copy(soltas = listOf(nua.copy(rasgado = true))).comoModelo().soltas[0].let { it.comRasgo && it.vaga }) { "o modelo perdeu o rasgo" }
        "5 formas, reta e girada, com sombra e fita"
    }
    teste("projeto próprio vira modelo vazio") {
        fun visual(p: Projeto) = p.copy(blocos = p.blocos.map { it.copy(uri = "", fotoW = 3, fotoH = 4, espaco = null, ficha = Ficha(), legenda = null, video = null) },
            soltas = p.soltas.map { it.copy(uri = if (it.texto != null) "" else "x", fotoW = 1, fotoH = 1, espaco = null, proporcao = null, video = null) })
        // os modelos prontos, preenchidos e virados modelo de novo, voltam com os mesmos espaços
        for (f in Formato.entries) for (m in Modelos.todos) {
            val l = List(m.lugares) { k -> if (k in m.videos) FotoDoModelo("v$k", 1080, 1920, video = Video(9_000)) else FotoDoModelo("f$k", if (k % 2 == 0) 4000 else 3000, 3000, Ficha("c$k"), listOf(-1, 1, 2)) }
            val cheio = m.montar(l, f); val p = cheio.comoModelo()
            exige(p.vagos().size == cheio.blocos.count { it.temFoto } + cheio.soltas.size && p.vagos().map { it.espaco.n }.distinct().sorted() == (0 until m.lugares).toList() && !p.temFoto()) { "${m.nome}: espaços ${p.vagos().map { it.espaco.n }}" }
            exige(p.vagos().filter { it.espaco.video }.distinctBy { it.espaco.n }.size == m.videos.size) { "${m.nome}: espaços de vídeo" }
            exige(p.soltas.zip(cheio.soltas).all { (a, b) -> Layout.quadro(p, a) == Layout.quadro(cheio, b) }) { "${m.nome}: um quadro mudou de lugar" }
            exige(p.blocos.map { it.fundo to it.papel } == cheio.blocos.map { it.fundo to it.papel } && p.blocos.all { it.ficha.vazia() }) { "${m.nome}: fundo ou ficha" }
            val (q, sobra) = p.preencher(l.map { it.copy(uri = "novo-" + it.uri) })
            exige(sobra.isEmpty() && q.vagos().isEmpty() && q.fotos().size == m.fotos) { "${m.nome}: não preencheu de novo" }
            exige(visual(q).soltas.map { it.copy(x = 0.0, y = 0.0) } == visual(cheio).soltas.map { it.copy(x = 0.0, y = 0.0) }) { "${m.nome}: visual das fotos por cima" }
        }
        // montado à mão: texto, sombra e fita ficam; o zoom era da foto que saiu, a não ser que ela se repita como detalhe
        val texto = Letreiro.por(TelaJava(10, 0), Solta(9, "", 1, 1, 1, 540.0, 300.0, 1.0), Texto("Diário"))
        val p = Projeto(blocos = listOf(Bloco.liso(1, 2, Papel.KRAFT), Bloco(2, "a", 4000, 3000, 2, zoom = 2.0, ficha = Ficha("c"), legenda = Legenda("x", "y"), estilo = Estilo.POLAROID)),
            soltas = listOf(texto, Solta(3, "b", 3000, 4000, 1, 1600.0, 900.0, 500.0, Borda.BRANCA, zoom = 3.0, proporcao = 1.0, sombra = true, fita = true), Solta(4, "c", 3000, 4000, 1, 500.0, 900.0, 400.0), Solta(5, "c", 3000, 4000, 1, 500.0, 300.0, 200.0, zoom = 4.0, proporcao = 1.0)))
        val m = p.comoModelo()
        exige(m.soltas[0] == texto && m.soltas[1].let { it.sombra && it.fita && it.zoom == 1.0 && it.borda == Borda.BRANCA } && m.soltas[3].zoom == 4.0 && m.blocos[1].let { it.zoom == 1.0 && it.slides == 2 && it.legenda == null }) { "acabamentos: $m" }
        exige(m.soltas.drop(1).map { it.espaco!!.n } == listOf(1, 0, 0) && m.blocos[1].espaco!!.n == 2) { "ordem dos espaços: ${m.vagos().map { it.id to it.espaco.n }}" }
        exige(m.comoModelo() == m) { "modelo de um modelo" }
        "${Modelos.todos.size} modelos e um projeto montado à mão"
    }
    teste("vídeo fica inteiro em um slide só") {
        val rnd = Random(21); val v = Video(20_000)
        val p0 = Projeto(blocos = listOf(Bloco.liso(1, 2), Bloco(2, "a", 1800, 1200), Bloco(3, "v", 1080, 1920, video = v)))
        var p = p0.copy(soltas = listOf(p0.posicionar(Solta(9, "v", 1920, 1080, 1, 0.0, 0.0, 700.0, video = v), 1080.0, 700.0)))
        repeat(20000) {
            var s = p.soltas[0]
            when (rnd.nextInt(5)) {
                0 -> p = p.comBlocos(p.blocos.shuffled(rnd))
                1 -> s = p.posicionar(Layout.redimensionar(s, rnd.nextDouble(.5, 2.0)), rnd.nextDouble(-500.0, 6000.0), rnd.nextDouble(0.0, 1440.0))
                2 -> s = s.copy(borda = Borda.entries.random(rnd))
                3 -> s = s.copy(proporcao = rnd.nextDouble(.5, 2.0))
                else -> p = p.comFormato(Formato.entries.random(rnd))
            }
            s = p.encaixar(if (rnd.nextBoolean()) s else p.soltas[0]); p = p.trocar(s)
            val q = Layout.quadro(p, s); val m = Layout.borda(s)
            exige((q.x - m + 1).floorDiv(LARGURA) == (q.x + q.w + m - 2).floorDiv(LARGURA) && p.slideDo(s) == (q.x + q.w / 2) / LARGURA) { "atravessou o corte: $q, borda $m" }
            exige(p.videosPorSlide().sum() == 2) { "contagem" }
        }
        // ampliar com dois dedos só posiciona, sem encaixar: o vídeo não pode invadir o slide que já tem outro
        val b = List(3) { Bloco.liso(it + 1L, 1) }; val a = Solta(8, "a", 3840, 2160, 1, 540.0, 700.0, 900.0, video = v)
        for (borda in Borda.entries) for (fator in listOf(1.1, 1.6, 9.0)) {
            val q = Projeto(blocos = b, soltas = listOf(a.copy(borda = borda))).let { it.trocar(it.posicionar(Layout.redimensionar(it.soltas[0], fator), 540.0, 700.0)) }
            exige((0..2).map { Montador.temVideo(q, it) } == listOf(true, false, false)) { "ampliado $fator vezes, invadiu outro slide: ${q.soltas[0]}" }
        }
        "20 mil mudanças"
    }

    teste("aviso da emenda com vídeo") {
        val v = Video(9_000); val b = listOf(Bloco.liso(1, 1), Bloco(2, "v", 1080, 1920, video = v), Bloco(3, "a", 6000, 1200, 2))
        val p = Projeto(blocos = b)
        fun com(x: Double, video: Video? = null) = p.copy(soltas = listOf(p.posicionar(Solta(9, "s", 800, 600, 1, 0.0, 0.0, 500.0, video = video), x, 700.0)))
        exige(p.emendasComVideo().isEmpty()) { "avisou sem emenda" }
        exige(com(1080.0).emendasComVideo() == listOf(1)) { "não viu a foto entrando no vídeo" }
        exige(com(2160.0).emendasComVideo().isEmpty()) { "saindo do vídeo não tem pulo" }
        exige(com(3500.0, v).emendasComVideo() == listOf(3)) { "vídeo por cima de foto larga" }
        exige(com(1500.0, v).videosPorSlide().toList() == listOf(0, 2, 0, 0)) { "dois no mesmo slide" }
        "ok"
    }

    teste("no máximo um som por slide") {
        val rnd = Random(8); val b = listOf(Bloco.liso(1, 2), Bloco(2, "v", 1080, 1920, video = Video(9_000)), Bloco(3, "a", 3000, 1200, 2))
        repeat(4000) {
            var p = Projeto(blocos = b)
            p = p.copy(soltas = List(rnd.nextInt(8)) { k ->
                p.posicionar(Solta(10L + k, "s", 800, 600, 1, 0.0, 0.0, 400.0, video = if (rnd.nextInt(5) == 0) null else Video(9_000, som = rnd.nextBoolean(), temSom = rnd.nextInt(4) > 0)), rnd.nextDouble(0.0, 5400.0), 700.0) })
            exige(p.videosPorSlide().sum() == 1 + p.soltas.count { it.video != null }) { "contagem" }
            val todos = (0 until p.slides).flatMap { p.videosDe(it) }; val quer = todos.randomOrNull(rnd)?.id
            for (preferido in listOf(null, quer)) {
                val q = p.umSom(preferido)
                for (n in 0 until p.slides) {
                    val antes = p.videosDe(n).filter { it.video.comSom }; val depois = q.videosDe(n).filter { it.video.comSom }
                    exige(depois.size == minOf(1, antes.size)) { "slide $n ficou com ${depois.size} sons" }
                    if (antes.isNotEmpty()) exige(depois[0].id == (antes.firstOrNull { it.id == preferido } ?: antes[0]).id) { "ficou o som errado" }
                }
                exige(q.umSom() == q && q.soltas.map { it.copy(video = null) } == p.soltas.map { it.copy(video = null) }) { "mudou mais que o som" }
            }
        }
        "4 mil slides"
    }

    teste("vídeos escolhidos juntos entram arrumados") {
        val rnd = Random(6)
        for (h in Formato.entries.map { it.altura }) for (n in 1..Video.POR_SLIDE) repeat(300) {
            val f = List(n) { listOf(9 / 16.0, 3 / 4.0, 1.0, 16 / 9.0, 2.4).random(rnd) }; val g = Layout.grade(f, h)
            exige(g.size == n && g.all { it.x >= 0 && it.y >= 0 && it.x + it.w <= LARGURA && it.y + it.h <= h && it.w >= 280 }) { "fora do slide: $g" }
            for (i in g.indices) { exige(abs(g[i].w.toDouble() / g[i].h / f[i] - 1) < .01) { "esticou" }
                for (j in 0 until i) exige(g[i].x >= g[j].x + g[j].w || g[j].x >= g[i].x + g[i].w || g[i].y >= g[j].y + g[j].h || g[j].y >= g[i].y + g[i].h) { "um cobre o outro: $g" } }
        }
        "2,4 mil slides"
    }

    teste("vídeos juntos: o mais curto recomeça e nenhum quadro some") {
        // cada vídeo é uma lista de instantes no arquivo; a conta é a mesma da exportação
        class Fita(val v: Video, val fps: Double) {
            val r = Filme.Ritmo(v.inicio * 1000, v.fim * 1000); var n = 0; var prox = -1L; var voltas = 0
            fun buscar(total: Long) { while (true) { val us = (n++ * 1e6 / fps).toLong()
                if (r.acabou(us)) { if (!r.precisaRecomecar(total)) { prox = Long.MAX_VALUE; return }; r.recomecar(); voltas++; n = 0; continue }
                val t = r.aceitar(us); if (t >= 0) { prox = t; return } } }
        }
        fun juntar(l: List<Fita>): Pair<List<Long>, List<List<Long>>> {
            val total = Filme.duracao(l.map { it.v }) * 1000; l.forEach { it.buscar(total) }
            val g = l[Filme.guia(l.map { it.fps }, l.map { it.v })]; val saem = ArrayList<Long>(); val mostrados = l.map { ArrayList<Long>() }
            while (g.prox < total) { val t = g.prox; l.forEachIndexed { i, f -> while (f.prox <= t + 4000) { mostrados[i] += f.prox; f.buscar(total) } }; saem += t }
            return saem to mostrados
        }
        val a = Fita(Video(20_000, 1_000, 9_000), 30.0); val b = Fita(Video(20_000, 2_000, 5_000), 30.0)
        val (saem, m) = juntar(listOf(a, b))
        exige(saem.size == 240 && saem.zipWithNext().all { (x, y) -> y - x in 33_000..33_700 }) { "${saem.size} quadros" }
        exige(m[0].size == 240 && m[1].size == 240 && b.voltas == 2) { "quadros ${m.map { it.size }}, ${b.voltas} voltas" }
        // o de 60 marca o passo mesmo sendo o mais curto, e o de 24 aparece inteiro
        val c = Fita(Video(10_000, 0, 3_000), 60.0); val d = Fita(Video(10_000, 0, 10_000), 24.0); val (s2, m2) = juntar(listOf(d, c))
        exige(s2.size == 600 && m2[0].size == 240 && s2.last() < 10_000_000 && s2.zipWithNext().all { (x, y) -> y - x in 15_000..18_500 }) { "${s2.size} e ${m2[0].size}" }
        // câmera lenta de 240 continua com 60 depois de recomeçar
        val (s3, _) = juntar(listOf(Fita(Video(3_000), 240.0), Fita(Video(7_000), 30.0)))
        // o fim do arquivo vem depois do último quadro, mesmo quando o primeiro quadro de um deles chega atrasado no trecho
        for (fg in listOf(24.0, 30.0, 60.0)) for (fl in listOf(24.0, 30.0, 60.0)) for (tg in listOf(3_000L, 10_000L)) for (ig in 0L..50L step 7) for (il in 0L..50L step 7) {
            val l = listOf(Fita(Video(20_000, il, il + 10_000), fl), Fita(Video(20_000, ig, ig + tg), fg)); val (s, _) = juntar(l)
            val g = l[Filme.guia(l.map { it.fps }, l.map { it.v })]; val fim = Filme.fim(g.v, g.r.base, 10_000_000)
            exige(fim > s.last() && fim <= 10_000_000 && fim - s.last() <= 1e6 / g.fps * 2 + 1) { "$fl e $fg, de $il e $ig: último quadro em ${s.last()}, fim em $fim" }
        }
        exige(s3.size in 415..421 && s3.zipWithNext().all { (x, y) -> y - x >= 15_000 }) { "240: ${s3.size}" }
        "ok"
    }

    teste("som que se repete não estala nem sai do tempo") {
        val taxa = 48_000; val volta = taxa * 3; val total = taxa * 8
        val x = ShortArray(volta * 2) { (12_000 * sin(2 * Math.PI * (if (it % 2 == 0) 437.0 else 655.0) * (it / 2) / taxa)).toInt().toShort() }
        val o = Som.repetir(x, 2, volta, total, taxa)
        exige(o.size == total * 2) { "tamanho" }
        val salto = (0 until x.size - 2).maxOf { abs(x[it + 2] - x[it]) }
        exige((0 until o.size - 2).maxOf { abs(o[it + 2] - o[it]) } <= salto * 1.05) { "estalo na emenda" }
        exige(o.copyOf(taxa * 2).contentEquals(x.copyOf(taxa * 2)) && (taxa..taxa * 2).all { o[(volta + it) * 2] == x[it * 2] && o[(volta * 2 + it / 2 + taxa / 2) * 2] == x[(it / 2 + taxa / 2) * 2] }) { "fora do tempo" }
        val curto = Som.repetir(ShortArray(taxa) { 9_000 }, 1, volta, total, taxa)
        exige(curto[taxa / 2] == 9_000.toShort() && curto[taxa * 2] == 0.toShort() && curto[volta + taxa / 2] == 9_000.toShort()) { "som mais curto que a imagem" }
        "ok"
    }

    teste("som cortado no meio começa e termina suave") {
        val s = 1_000_000L
        exige(!Som.pontas(0, 5 * s, 5 * s, 5 * s).alguma && !Som.pontas(0, 5 * s, 5 * s, 10 * s).alguma) { "vídeo inteiro não muda" }
        exige(Som.pontas(s, 5 * s, 5 * s, 4 * s) == Som.Pontas(true, false) && Som.pontas(0, 4 * s, 5 * s, 4 * s) == Som.Pontas(false, true)) { "só a ponta cortada" }
        exige(Som.pontas(0, 3 * s, 3 * s, 7 * s) == Som.Pontas(false, true)) { "volta interrompida pelo fim do slide" }
        for (canais in 1..2) {
            val taxa = 48_000; val x = ShortArray(taxa * 4 * canais) { 10_000 }
            // em pedaços de tamanho estranho, como o decodificador entrega
            val l = x.toList().chunked(1021 * canais).map { it.toShortArray() }
            Som.suavizar(l, canais, taxa, taxa * 4, Som.Pontas(true, true)); val o = l.flatMap { it.toList() }.map { it.toInt() }
            exige(o.size == x.size && o.take(taxa / 20 * canais).all { it == 0 } && o.takeLast(canais).all { it == 0 }) { "pontas em silêncio" }
            exige((canais until o.size).maxOf { abs(o[it] - o[it - canais]) } <= 4) { "degrau" }
            exige(o.subList(taxa * 3 / 20 * canais, (taxa * 4 - taxa / 5) * canais).all { it == 10_000 }) { "o meio mudou" }
            // som que acabou antes do slide já terminou sozinho
            val c = listOf(ShortArray(taxa * canais) { 10_000 }); Som.suavizar(c, canais, taxa, taxa * 4, Som.Pontas(false, true)); exige(c[0].all { it.toInt() == 10_000 }) { "som curto" }
        }
        for (total in 0..3) Som.suavizar(listOf(ShortArray(4) { 10_000 }), 1, 48_000, total, Som.Pontas(true, true)) // não pode quebrar
        "0,1 s na entrada e 0,2 s na saída, sem degrau"
    }

    teste("trecho do vídeo respeita 3 s, 60 s e o arquivo") {
        val rnd = Random(4)
        repeat(20000) {
            var v = Video(rnd.nextLong(500, 200_000))
            repeat(5) { val t = rnd.nextLong(-9_000, 210_000); v = when (rnd.nextInt(3)) { 0 -> v.comecarEm(t); 1 -> v.terminarEm(t); else -> v.andarPara(t) } }
            exige(v.inicio >= 0 && v.fim <= v.duracao && v.trecho <= Video.MAX && v.trecho >= minOf(v.duracao, Video.MIN)) { "$v" }
        }
        val r = Filme.Ritmo(1_000_000, 2_000_000)
        val saem = (0 until 720).map { r.aceitar(it * 1_000_000L / 240) }.filter { it >= 0 }
        exige(saem.size == 60 && saem[0] == 0L && saem.zipWithNext().all { (a, b) -> b > a }) { "240 quadros por segundo viraram ${saem.size}" }
        exige(Filme.tempo(7_449, true) == "0:07,4" && Filme.tempo(83_000) == "1:23" && Filme.tempo(59_960, true) == "1:00,0") { "texto do tempo" }
        exige(Filme.taxa(1440, 30.0) in 15_000_000..18_000_000 && Filme.taxa(1440, 60.0) == Filme.TAXA_MAX) { "taxa" }
        "20 mil cortes"
    }

    teste("camadas em volta do vídeo formam o mesmo slide") {
        // com uma foto no lugar do vídeo, juntar as camadas tem que dar o slide desenhado direto
        val h = 1440; val v = Video(9_000); var mx = 0
        for (estilo in Estilo.entries) for (noBloco in listOf(true, false)) {
            fun montar(video: Video?): Projeto {
                val p = Projeto(blocos = listOf(Bloco.liso(1, 1), Bloco(2, "a", foto.width, foto.height, estilo = estilo, papel = Papel.CINZA, zoom = 1.3, centroX = .4, ficha = Ficha("Sony a6400", iso = "ISO 400"), video = video.takeIf { noBloco })))
                return p.copy(soltas = listOf(
                    p.posicionar(Solta(10, "a", foto.width, foto.height, 2, 0.0, 0.0, 600.0, Borda.BRANCA, proporcao = 0.8, zoom = 1.5, video = video.takeIf { !noBloco }), 1600.0, 300.0),
                    p.posicionar(Solta(11, "a", foto.width, foto.height, 2, 0.0, 0.0, 400.0, Borda.PRETA), 1500.0, 620.0)))
            }
            val certo = TelaJava(h, 0).also { Montador.slide(montar(null), 1, { Montador.Aberta(fonte, 1) }, it, it::origem) }.img
            val baixo = TelaJava(h, 0); val cima = TelaJava(h, 0, transparente = true); var agora = baixo; var l: Montador.Lugar? = null
            val tela = object : Montador.Tela {
                override fun foto(pixels: IntArray, x: Int, y: Int, w: Int, h: Int) = agora.foto(pixels, x, y, w, h)
                override fun retangulo(x: Float, y: Float, w: Float, h: Float, cor: Int) = agora.retangulo(x, y, w, h, cor)
                override fun traco(xy: FloatArray, espessura: Float, cor: Int, fechado: Boolean) = agora.traco(xy, espessura, cor, fechado)
                override fun estampa(pixels: IntArray, w: Int, h: Int, largura: Float, altura: Float) = agora.estampa(pixels, w, h, largura, altura)
                override fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int) = agora.texto(s, x, base, fonte, tamanho, cor)
                override fun largura(s: String, fonte: Fonte, tamanho: Float) = agora.largura(s, fonte, tamanho)
            }
            Montador.slide(montar(v), 1, { Montador.Aberta(fonte, 1) }, tela, { agora.origem(it) }) { l = it; agora = cima }
            val q = l!!.destino
            val px = Redutor.reduzir(fonte, 1, l!!.recorte, q.w, q.h)
            for (y in 0 until h) for (x in 0 until LARGURA) {
                val fundo = if (x in q.x until q.x + q.w && y in q.y until q.y + q.h) px[(y - q.y) * q.w + x - q.x] else baixo.img.getRGB(x, y)
                val c = cima.img.getRGB(x, y); val a = (c ushr 24) / 255.0; val o = certo.getRGB(x, y)
                for (d in intArrayOf(0, 8, 16)) mx = maxOf(mx, abs(((c shr d and 255) * a + (fundo shr d and 255) * (1 - a)).toInt() - (o shr d and 255)))
            }
        }
        exige(mx <= 3) { "diferença $mx" }
        "${Estilo.entries.size} estilos, diferença máxima $mx"
    }

    teste("cartela revela e desfaz a tabela de cor errada") {
        val rnd = Random(9)
        val cartela = intArrayOf(0xC81E1E, 0x28A03C, 0x283CBE, 0xE0AC8A, 0xD2B428, 0xAA328C, 0x808080, 0x28AAAA)
        // guarda com uma tabela e lê com a outra, com o arredondamento de 8 bits no meio
        fun passar(c: Int, grava: TabelaDeCor, le: TabelaDeCor): Int {
            val m = grava.matriz(false); val z = grava.zero(false)
            // inverte a leitura por busca no próprio arredondamento: resolve o sistema 3 x 3
            val v = doubleArrayOf((c shr 16 and 255) / 255.0, (c shr 8 and 255) / 255.0, (c and 255) / 255.0)
            fun det(a: DoubleArray) = a[0] * (a[4] * a[8] - a[5] * a[7]) - a[1] * (a[3] * a[8] - a[5] * a[6]) + a[2] * (a[3] * a[7] - a[4] * a[6])
            val y = DoubleArray(3) { k -> val n = m.copyOf(); for (l in 0..2) n[l * 3 + k] = v[l]; Math.round((det(n) / det(m) + z[k]) * 255).toDouble() }
            return le.paraRgb(y[0], y[1], y[2], false)
        }
        var pior = 0
        for (grava in TabelaDeCor.entries) for (le in TabelaDeCor.entries) for (certa in listOf(grava, le)) {
            val b = IntArray(cartela.size) { passar(cartela[it], grava, le) }
            val m = certa.correcao(cartela, b)
            if (grava == le) { exige(m == null) { "corrigiu o que estava certo" }; continue }
            exige(m != null) { "$le no lugar de $grava passou" }
            for (i in b.indices) TabelaDeCor.aplicar(m!!, b[i]).let { c -> for (d in intArrayOf(0, 8, 16)) pior = maxOf(pior, abs((c shr d and 255) - (cartela[i] shr d and 255))) }
        }
        repeat(2000) { // o ruído da compressão não pode virar correção
            val b = IntArray(cartela.size) { i -> var o = 0; for (d in intArrayOf(16, 8, 0)) o = o or ((cartela[i] shr d and 255) + rnd.nextInt(-4, 5)).coerceIn(0, 255).shl(d); o }
            exige(TabelaDeCor.entries.random(rnd).correcao(cartela, b) == null) { "corrigiu à toa" }
        }
        exige(TabelaDeCor.BT709.paraRgb(235.0, 128.0, 128.0, false) == 0xFFFFFF && TabelaDeCor.BT709.paraRgb(16.0, 128.0, 128.0, false) == 0) { "branco e preto" }
        "sobra de no máximo $pior em 255"
    }

    teste("som convertido mantém tom, tempo e volume") {
        // um tom puro em cada taxa e quantidade de canais, entregue em pedaços irregulares
        val rnd = Random(3); var pior = 0.0
        for (de in listOf(8000, 11025, 16000, 22050, 32000, 44100, 48000, 88200, 96000, 192000)) for (canais in listOf(1, 2)) {
            val para = Som.taxaDeSaida(de); val seg = 0.5; val n = (de * seg).toInt(); val f = 997.0
            val x = FloatArray(n * canais) { (0.5 * sin(2 * PI * f * (it / canais) / de) * if (it % canais == 0) 1.0 else 0.5).toFloat() }
            val o = ArrayList<Float>()
            val c = Som.Conversor(canais, de, para) { it.forEach(o::add) }
            var i = 0
            while (i < n) { val k = minOf(n - i, rnd.nextInt(1, 3000)); c.receber(x.copyOfRange(i * canais, (i + k) * canais)); i += k }
            c.terminar()
            exige(abs(o.size / canais - n.toDouble() * para / de) <= 1) { "$de para $para: ${o.size / canais} amostras" }
            for (j in 2000 until o.size / canais - 2000) for (k in 0 until canais)
                pior = maxOf(pior, abs(o[j * canais + k] - 0.5 * sin(2 * PI * f * j / para) * if (k == 0) 1.0 else 0.5))
        }
        exige(pior < 0.0005) { "erro $pior" }
        // agudo que não cabe na taxa nova some, em vez de virar outro som
        var maior = 0f; val c = Som.Conversor(1, 96000, 48000) { v -> v.forEach { maior = maxOf(maior, abs(it)) } }
        c.receber(FloatArray(48000) { (0.8 * sin(2 * PI * 30000.0 * it / 96000)).toFloat() * minOf(1f, minOf(it, 47999 - it) / 4000f) }); c.terminar()
        exige(maior < 0.001) { "sobrou $maior de um agudo de 30 kHz" }
        // 5.1 com fala só no centro: aparece igual nos dois lados; grave não entra; nada estoura
        val o = ArrayList<Float>(); val m = Som.Conversor(6, 48000, 48000) { it.forEach(o::add) }
        m.receber(floatArrayOf(0f, 0f, 1f, 0f, 0f, 0f, /**/ 1f, 1f, 1f, 1f, 1f, 1f, /**/ 1f, 0f, 0f, 1f, 0f, 0f))
        exige(m.canaisDeSaida == 2 && o[0] == o[1] && abs(o[0] - .5f) < 1e-3 && o[2] in .8f..1f && abs(o[4] - .7071f) < 1e-3 && o[5] == 0f) { "mistura: $o" }
        "10 taxas, erro máximo de %.5f".format(pior)
    }

    teste("som sem compressão lido direto do MP4 e do MOV") {
        class Em(val b: ByteArray) : Arquivo {
            override val tamanho get() = b.size.toLong()
            override fun ler(pos: Long, destino: ByteArray, n: Int) { if (pos < 0 || pos + n > b.size) throw java.io.IOException("fora"); System.arraycopy(b, pos.toInt(), destino, 0, n) }
        }
        val l = File(raiz, "core/src/test/resources/som").listFiles()!!.sorted(); var pior = 0.0
        for (f in l) {
            val p = PcmDoMp4.abrir(Em(f.readBytes())) ?: throw AssertionError("não abriu ${f.name}")
            exige(p.canais == 2) { "${f.name}: ${p.canais} canais" }
            val n = p.taxa / 10; val x = p.ler(0, n); val meio = p.ler(n / 2L, n / 4)
            val folga = if (f.name == "raw8.mov") 0.009 else 0.0001
            for (i in 0 until n) { val t = i.toDouble() / p.taxa
                val d = maxOf(abs(x[i * 2] - 0.5 * sin(2 * PI * 440 * t)), abs(x[i * 2 + 1] - 0.25 * sin(2 * PI * 660 * t)))
                exige(d < folga) { "${f.name}: diferença $d em $i" }; if (folga < .001) pior = maxOf(pior, d) }
            exige((0 until n / 4 * 2).all { meio[it] == x[(n / 2) * 2 + it] }) { "${f.name}: leitura do meio" }
            exige(p.ler(-50, 100).take(100).all { it == 0f } && p.ler(p.taxa * 9L, 10).all { it == 0f }) { "${f.name}: fora do som tem que ser silêncio" }
        }
        // pedaços de som vazios no começo, no meio e no fim
        fun u(n: Int) = byteArrayOf((n shr 24).toByte(), (n shr 16).toByte(), (n shr 8).toByte(), n.toByte())
        fun caixa(nome: String, vararg d: ByteArray): ByteArray { val c = d.fold(ByteArray(0)) { x, y -> x + y }; return u(c.size + 8) + nome.toByteArray() + c }
        for (q in listOf(listOf(0, 100, 100), listOf(100, 0, 100), listOf(100, 0, 0, 100, 0))) {
            val z = u(0); val total = q.sum(); var lugar = 8
            val som = caixa("sowt", ByteArray(6), byteArrayOf(0, 1), ByteArray(8), byteArrayOf(0, 1, 0, 16), ByteArray(4), u(48000 shl 16))
            val stbl = caixa("stbl", caixa("stsd", z, u(1), som), caixa("stsc", z, u(q.size), *q.mapIndexed { i, n -> u(i + 1) + u(n) + u(1) }.toTypedArray()),
                caixa("stsz", z, u(2), u(total)), caixa("stco", z, u(q.size), *q.map { n -> u(lugar).also { lugar += n * 2 } }.toTypedArray()))
            val mdia = caixa("mdia", caixa("mdhd", z, z, z, u(48000), u(total), z), caixa("hdlr", z, z, "soun".toByteArray(), ByteArray(12)), caixa("minf", stbl))
            val p = PcmDoMp4.abrir(Em(caixa("mdat", ByteArray(total * 2) { if (it % 2 == 0) (it / 2 % 100 + 1).toByte() else 0 }) + caixa("moov", caixa("trak", mdia))))!!
            var x: FloatArray? = null; val fio = Thread { x = p.ler(0, total) }.apply { isDaemon = true; start(); join(5000) }
            exige(!fio.isAlive) { "travou com os pedaços $q" }
            exige(x!!.indices.all { x!![it] == (it % 100 + 1) / 32768f }) { "som errado com os pedaços $q" }
        }
        exige(PcmDoMp4.abrir(Em(File(raiz, "core/src/test/resources/videos/retrato.mp4").readBytes())) == null) { "AAC não é PCM" }
        val rnd = Random(12); val a = l.first { it.name == "in24.mov" }.readBytes()
        repeat(5000) { val c = a.copyOf(); repeat(6) { c[c.size - 1 - rnd.nextInt(700)] = rnd.nextInt().toByte() }; PcmDoMp4.abrir(Em(c))?.let { p -> try { p.ler(0, 100) } catch (_: java.io.IOException) {} } }
        "${l.size} formatos, erro máximo de %.6f, 5 mil arquivos estragados".format(pior)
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

    teste("doodles do Passeio atravessam os cortes sem emenda") {
        val passeio = Modelos.todos.first { it.id == "passeio" }
        val fotos = listOf(FotoDoModelo("f0", foto.width, foto.height, cores = listOf(0xFFF3EDE4.toInt(), 0xFF1F2430.toInt())))
        val esperados = mapOf(
            "passeio" to Desenho.PASSEIO,
            "contato" to Desenho.FILME,
            "horizonte" to Desenho.MAPA,
            "revista" to Desenho.SIMPLES,
            "ficha" to Desenho.FOTOGRAFIA,
            "bastidores" to Desenho.FOTOGRAFIA,
            "cinema" to Desenho.CINEMA,
            "cenas" to Desenho.CINEMA,
        )
        for (m in Modelos.todos) {
            val p = m.vazio(Formato.F34)
            val esp = esperados[m.id]
            exige(p.blocos.filter { it.liso }.all { it.desenho == esp } && p.blocos.filter { !it.liso }.all { it.desenho == null }) {
                "${m.id}: desenhos ${p.blocos.map { it.desenho }}"
            }
            if (esp != null) exige(p.blocos.any { it.liso && it.desenho == esp }) { "${m.id} sem bloco com $esp" }
        }
        var mx = 0
        val fundos = listOf(Papel.BRANCO to null, Papel.PRETO to null, Papel.BRANCO to 0xFFF3EDE4.toInt(), Papel.PRETO to 0xFF1F2430.toInt())
        for (desenho in Desenho.entries) for (f in Formato.entries) for ((papel, cor) in fundos) {
            val h = f.altura
            val b = Bloco.liso(1, 3, papel, desenho).copy(cor = cor)
            val inteiro = TelaJava(h, 0, largura = 3 * LARGURA).also { Cartoes.fundo(it, b, h) }.img
            val slides = (0..2).map { k -> TelaJava(h, k * LARGURA).also { Montador.slide(b, k, h, fonte, 1, it) }.img }
            var desenhados = 0
            for (k in 0..2) for (y in 0 until h) for (x in 0 until LARGURA) {
                val e = inteiro.getRGB(k * LARGURA + x, y); val o = slides[k].getRGB(x, y)
                if (o != b.fundo) desenhados++
                for (d in intArrayOf(0, 8, 16)) mx = maxOf(mx, abs((e shr d and 255) - (o shr d and 255)))
            }
            exige(desenhados > 10_000) { "pouco desenho ($desenho) em ${f.rotulo}: $desenhados px" }
            // confere que o desenho de fato atravessa os dois cortes, nos espaços livres do modelo
            for (corte in listOf(0, 1)) {
                val cruzou = (0 until h).any { y -> slides[corte].getRGB(LARGURA - 1, y) != b.fundo && slides[corte + 1].getRGB(0, y) != b.fundo }
                exige(cruzou) { "nenhum traço de $desenho cruzou o corte ${corte + 1} em ${f.rotulo}" }
            }
            // confere que há traço visível fora das fotos do Passeio
            val p = passeio.montar(fotos, f).let { it.copy(blocos = listOf(it.blocos[0].copy(papel = papel, cor = cor, desenho = desenho))) }
            val qs = p.soltas.map { Layout.quadro(p, it) }
            val livres = (0 until h).sumOf { y -> (0 until 3 * LARGURA).count { x -> inteiro.getRGB(x, y) != b.fundo && qs.none { q -> x in q.x until q.x + q.w && y in q.y until q.y + q.h } } }
            exige(livres > 10_000) { "traços de $desenho escondidos atrás das fotos em ${f.rotulo}: $livres px" }
            // desligado volta a ser fundo liso
            val desligado = TelaJava(h, 0).also { Cartoes.fundo(it, b.copy(desenho = null), h) }.img
            exige(pixels(desligado).all { it == b.fundo }) { "desligado ainda desenhou" }
        }
        // bloco maior que 3 slides continua sem quebra na emenda
        val h = Formato.F34.altura
        for (desenho in listOf(Desenho.PASSEIO, Desenho.FOTOGRAFIA, Desenho.CINEMA)) {
            val longo = Bloco.liso(1, 5, Papel.BRANCO, desenho)
            val todo5 = TelaJava(h, 0, largura = 5 * LARGURA).also { Cartoes.fundo(it, longo, h) }.img
            for (k in 0..4) {
                val s = TelaJava(h, k * LARGURA).also { Montador.slide(longo, k, h, fonte, 1, it) }.img
                for (y in 0 until h) for (x in 0 until LARGURA) for (d in intArrayOf(0, 8, 16))
                    mx = maxOf(mx, abs((todo5.getRGB(k * LARGURA + x, y) shr d and 255) - (s.getRGB(x, y) shr d and 255)))
            }
        }
        exige(mx <= 1) { "emenda com diferença $mx" }
        "${Desenho.entries.size} desenhos, 3:4 e 4:5, claro e escuro, diferença máxima $mx"
    }

    teste("papéis de colagem atravessam os cortes sem emenda") {
        var mx = 0
        for (papel in Papel.entries.filter { it.textura }) for (f in Formato.entries) for (desenho in listOf(null, Desenho.PASSEIO)) {
            val h = f.altura
            val b = Bloco.liso(1, 3, papel, desenho)
            val inteiro = TelaJava(h, 0, largura = 3 * LARGURA).also { Cartoes.fundo(it, b, h) }.img
            val slides = (0..2).map { k -> TelaJava(h, k * LARGURA).also { Montador.slide(b, k, h, fonte, 1, it) }.img }
            var mudados = 0
            for (k in 0..2) for (y in 0 until h) for (x in 0 until LARGURA) {
                val e = inteiro.getRGB(k * LARGURA + x, y); val o = slides[k].getRGB(x, y)
                if (o != papel.cor) mudados++
                for (d in intArrayOf(0, 8, 16)) mx = maxOf(mx, abs((e shr d and 255) - (o shr d and 255)))
            }
            exige(mudados > 10_000) { "${papel.rotulo} quase liso em ${f.rotulo}: $mudados px" }
        }
        exige(mx <= 1) { "emenda dos papéis com diferença $mx" }
        "${Papel.entries.count { it.textura }} papéis, 3:4 e 4:5, diferença máxima $mx"
    }

    teste("material e cor combinam e não mudam um ao outro") {
        val b = Bloco.liso(1, 2); val azul = 0xFF3262A8.toInt(); val materiais = Papel.entries.filter { it.textura }
        exige(b.comMaterial(Papel.CARTOLINA).fundo == Papel.CARTOLINA.cor) { "do branco, o material entra com a cor de fábrica" }
        exige(b.comMaterial(Papel.CARTOLINA).comMaterial(null) == b) { "voltar ao liso" }
        for (m in materiais) {
            val c = b.comCor(azul).comMaterial(m)
            exige(c.papel == m && c.cor == azul && c.fundo == (if (m.tinge) azul else m.cor)) { "${m.rotulo} em azul: ${c.fundo}" }
            exige(c.comMaterial(null).let { it.fundo == azul && !it.papel.textura }) { "${m.rotulo} perdeu a cor ao voltar para liso" }
            exige(b.comMaterial(m).comCor(azul).comCor(null).fundo == m.cor) { "${m.rotulo}: voltar para a original" }
        }
        exige(b.comCor(Papel.PRETO.cor).let { it.papel == Papel.PRETO && it.cor == null && it.comMaterial(Papel.AREIA).fundo == Papel.PRETO.cor }) { "preto é o liso de sempre, e passa para o material" }
        exige(Cartela.cores.map { it.second }.toSet().size == Cartela.cores.size && Cartela.cores.none { n -> Papel.entries.any { it.cor == n.second } }) { "cor repetida na cartela" }
        // a textura fica em volta da cor pedida, aparece em todas, e continua de um slide para o outro
        var longe = 0
        for (m in materiais.filter { it.tinge }) for (cor in Cartela.cores.map { it.second } + listOf(-1, 0xFF000000.toInt())) {
            val px = Papeis.amostra(m, cor, 540)
            for (k in listOf(16, 8, 0)) { val media = px.sumOf { it shr k and 255 } / px.size; longe = maxOf(longe, abs(media - (cor shr k and 255))) }
            exige(px.toSet().size > 10) { "${m.rotulo} sumiu em ${Integer.toHexString(cor)}" }
            exige(Papeis.amostra(m, cor, 112).withIndex().all { (i, v) -> i % 112 > 109 || i / 112 > 109 || v == px[i / 112 * 540 + i % 112] }) { "${m.rotulo}: a amostra não é um pedaço do material" }
        }
        exige(longe <= 14) { "a cor saiu $longe longe da pedida" }
        val t = b.comCor(azul).comMaterial(Papel.QUADRICULADO)
        val inteiro = TelaJava(1350, 0, largura = 2 * LARGURA).also { Cartoes.fundo(it, t, 1350) }.img; val dois = (0..1).map { k -> TelaJava(1350, k * LARGURA).also { Cartoes.fundo(it, t, 1350) }.img }
        for (y in 0 until 1350) for (x in 0 until 2 * LARGURA) exige(inteiro.getRGB(x, y) == dois[x / LARGURA].getRGB(x % LARGURA, y)) { "emenda em $x, $y" }
        "${materiais.count { it.tinge }} materiais em ${Cartela.cores.size + 2} cores, até $longe em 255 da pedida"
    }

    teste("mesmo fundo em todos os slides") {
        val a = Bloco.liso(1, 2, desenho = Desenho.MAPA)
        val b = Bloco(2, "f", 4000, 3000, estilo = Estilo.MOLDURA).comMaterial(Papel.CARTOLINA).comCor(0xFF7A2233.toInt())
        val c = Bloco(3, "g", 3000, 4000, estilo = Estilo.CHEIA)
        val p = Projeto(blocos = listOf(a, b, c)); val q = p.fundoEmTodos(1)
        exige(p.fundoDiferente(1) && !q.fundoDiferente(1)) { "botão some depois de aplicar" }
        exige(q.blocos.all { it.papel == Papel.CARTOLINA && it.fundo == b.fundo }) { "material e cor" }
        exige(q.blocos[0].desenho == Desenho.MAPA && q.blocos.map { it.copy(papel = Papel.BRANCO, cor = null) } == p.blocos.map { it.copy(papel = Papel.BRANCO, cor = null) }) { "o resto não muda" }
        exige(!Projeto(blocos = listOf(b, c)).fundoDiferente(0)) { "foto que cobre tudo não conta" }
        "material e cor, sem mexer em desenho, estilo e fotos"
    }
    teste("traços do fundo são calculados uma vez por desenho, formato e slides") {
        class Contador : Pincel {
            var tracos = 0; var cor = 0; var primeiro: FloatArray? = null
            override fun retangulo(x: Float, y: Float, w: Float, h: Float, cor: Int) {}
            override fun traco(xy: FloatArray, espessura: Float, cor: Int, fechado: Boolean) {
                if (tracos == 0) { this.cor = cor; primeiro = xy }
                tracos++
            }
            override fun estampa(pixels: IntArray, w: Int, h: Int, largura: Float, altura: Float) {}
            override fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int) {}
            override fun largura(s: String, fonte: Fonte, tamanho: Float) = 0f
        }
        Doodles.limparCache()
        var mapa1Ms = 0L; var mapa2Ms = 0L
        for (desenho in Desenho.entries) {
            val b = Bloco.liso(1, 3, Papel.BRANCO, desenho)
            val c1 = Contador()
            val antes = Doodles.calculos
            val t0 = System.nanoTime()
            Cartoes.fundo(c1, b, Formato.F34.altura)
            val t1 = System.nanoTime()
            exige(Doodles.calculos == antes + 1) { "$desenho não contabilizou o 1º cálculo" }
            exige(c1.tracos > 0) { "$desenho sem traços" }

            // segundo desenho idêntico não recalcula nada e devolve exatamente os mesmos traços
            val c2 = Contador()
            val t2 = System.nanoTime()
            Cartoes.fundo(c2, b, Formato.F34.altura)
            val t3 = System.nanoTime()
            exige(Doodles.calculos == antes + 1) { "$desenho recalculou no 2º desenho" }
            exige(c2.tracos == c1.tracos && c2.primeiro === c1.primeiro) { "$desenho mudou os traços no 2º desenho" }
            if (desenho == Desenho.MAPA) { mapa1Ms = (t1 - t0) / 1_000_000; mapa2Ms = (t3 - t2) / 1_000_000 }

            // mudar papel ou cor reaproveita os mesmos traços sem recalcular, só trocando a cor
            val cPapel = Contador()
            Cartoes.fundo(cPapel, b.copy(papel = Papel.KRAFT), Formato.F34.altura)
            exige(Doodles.calculos == antes + 1 && cPapel.tracos == c1.tracos) { "$desenho recalculou ao trocar o papel" }
            val cCor = Contador()
            Cartoes.fundo(cCor, b.comMaterial(Papel.CARTOLINA).comCor(0xFF1F2430.toInt()), Formato.F34.altura)
            exige(Doodles.calculos == antes + 1 && cCor.tracos == c1.tracos && cCor.cor != c1.cor) { "$desenho recalculou ou não trocou cor" }
            val cSutil = Contador()
            Cartoes.fundo(cSutil, b.copy(intensidade = Intensidade.SUTIL), Formato.F34.altura)
            val cForte = Contador()
            Cartoes.fundo(cForte, b.copy(intensidade = Intensidade.FORTE), Formato.F34.altura)
            exige(Doodles.calculos == antes + 1 && cSutil.primeiro === c1.primeiro && cForte.primeiro === c1.primeiro && cSutil.cor != c1.cor && cForte.cor != c1.cor && cSutil.cor != cForte.cor) {
                "$desenho recalculou ou não mudou o tom ao trocar intensidade"
            }

            // formato diferente e número de slides diferente calculam uma vez cada e depois reaproveitam
            Cartoes.fundo(Contador(), b, Formato.F45.altura)
            exige(Doodles.calculos == antes + 2) { "$desenho não calculou para 4:5" }
            Cartoes.fundo(Contador(), b, Formato.F45.altura)
            exige(Doodles.calculos == antes + 2) { "$desenho recalculou em 4:5" }

            val b1 = b.copy(slides = 1)
            Cartoes.fundo(Contador(), b1, Formato.F34.altura)
            exige(Doodles.calculos == antes + 3) { "$desenho não calculou para 1 slide" }
            Cartoes.fundo(Contador(), b1, Formato.F34.altura)
            exige(Doodles.calculos == antes + 3) { "$desenho recalculou para 1 slide" }
        }
        "${Desenho.entries.size} desenhos sem recálculo no 2º desenho; mapa 1º ${mapa1Ms} ms, 2º ${mapa2Ms} ms"
    }

    teste("intensidade do desenho: Sutil, Normal e Forte") {
        // Normal tem que ficar idêntico ao padrão de hoje (fator 1.0 sem mudança de tom)
        exige(Bloco.liso(1, 3, Papel.BRANCO, Desenho.PASSEIO).intensidade == Intensidade.NORMAL && Intensidade.NORMAL.fator == 1.0) { "padrão não é Normal" }
        var mx = 0
        var menorPicoSutil = 255
        for (desenho in Desenho.entries) for (papel in listOf(Papel.BRANCO, Papel.PRETO)) {
            fun contraste(i: Intensidade): Pair<Double, Int> {
                val b = Bloco.liso(1, 1, papel, desenho).copy(intensidade = i)
                val img = TelaJava(Formato.F34.altura, 0).also { Cartoes.fundo(it, b, Formato.F34.altura) }.img
                var soma = 0L; var n = 0; var pico = 0
                for (y in 0 until Formato.F34.altura) for (x in 0 until LARGURA) {
                    val c = img.getRGB(x, y)
                    if (c != b.fundo) {
                        var delta = 0
                        for (d in intArrayOf(0, 8, 16)) {
                            val k = abs((c shr d and 255) - (b.fundo shr d and 255))
                            soma += k; delta = maxOf(delta, k)
                        }
                        pico = maxOf(pico, delta); n++
                    }
                }
                exige(n > 1_000) { "$desenho em $papel ($i) quase invisível: $n px" }
                return (soma / (3.0 * n)) to pico
            }
            val (s, picoS) = contraste(Intensidade.SUTIL)
            val (m, picoM) = contraste(Intensidade.NORMAL)
            val (f, picoF) = contraste(Intensidade.FORTE)
            menorPicoSutil = minOf(menorPicoSutil, picoS)
            // exige contraste mínimo visível no Sutil (inclusive em fundo preto), e ordem Sutil < Normal < Forte
            exige(picoS >= 18) { "$desenho em $papel (Sutil) sumiu no fundo: pico $picoS de 255" }
            exige(s < m && m < f && picoS < picoM && picoM <= picoF) { "$desenho em $papel não ordenou contraste: sutil=($s,$picoS), normal=($m,$picoM), forte=($f,$picoF)" }
        }
        // emendas continuam com diferença 0 em Sutil e Forte nos dois formatos
        for (i in listOf(Intensidade.SUTIL, Intensidade.FORTE)) for (f in Formato.entries) {
            val h = f.altura
            val b = Bloco.liso(1, 3, Papel.BRANCO, Desenho.PASSEIO).copy(intensidade = i)
            val inteiro = TelaJava(h, 0, largura = 3 * LARGURA).also { Cartoes.fundo(it, b, h) }.img
            for (k in 0..2) {
                val sl = TelaJava(h, k * LARGURA).also { Montador.slide(b, k, h, fonte, 1, it) }.img
                for (y in 0 until h) for (x in 0 until LARGURA) for (d in intArrayOf(0, 8, 16))
                    mx = maxOf(mx, abs((inteiro.getRGB(k * LARGURA + x, y) shr d and 255) - (sl.getRGB(x, y) shr d and 255)))
            }
        }
        exige(mx <= 1) { "emenda da intensidade com diferença $mx" }
        "${Desenho.entries.size} desenhos, Sutil < Normal < Forte (menor pico Sutil $menorPicoSutil/255), diferença máxima $mx"
    }

    teste("tira 35 mm e negativo encaixam nas emendas em 3:4 e 4:5") {
        var mx = 0
        for (estilo in listOf(Estilo.TIRA, Estilo.NEGATIVO)) for (n in listOf(1, 3)) for (f in Formato.entries) {
            val h = f.altura
            val b = Bloco(1, "f", foto.width, foto.height, n, estilo, Papel.KRAFT, ficha = Ficha("Marca X", "Lente Y"))
            exige(!b.mostraFundo) { "$estilo cobre o slide inteiro e não deve mostrar fundo/material" }
            val textos = ArrayList<String>()
            val inteiro = TelaJava(h, 0, largura = n * LARGURA).also { t ->
                Cartoes.fundo(t, b, h)
                val q = Layout.quadro(b, h)
                t.foto(Redutor.reduzir(fonte, 1, Layout.recorte(b, h), q.w, q.h), q.x, q.y, q.w, q.h)
                Cartoes.frente(object : Pincel by t {
                    override fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int) {
                        textos += s; t.texto(s, x, base, fonte, tamanho, cor)
                    }
                }, b, h)
            }.img
            // material ou cor de fundo não vazam para a película nem para as perfurações
            val outroPapel = TelaJava(h, 0, largura = n * LARGURA).also { Cartoes.fundo(it, b.copy(papel = Papel.PRETO, cor = 0xFF6C2638.toInt()), h) }.img
            val mesmoFundo = TelaJava(h, 0, largura = n * LARGURA).also { Cartoes.fundo(it, b, h) }.img
            exige(pixels(outroPapel).contentEquals(pixels(mesmoFundo))) { "material ou cor vazou para $estilo" }
            exige(textos.contains("01A") && (n == 1 || textos.contains("03A"))) { "numeração faltando em $estilo: $textos" }
            exige(textos.none { "Marca" in it || "Lente" in it }) { "vazou marca em $estilo: $textos" }
            for (k in 0 until n) {
                val s = TelaJava(h, k * LARGURA).also { Montador.slide(b, k, h, fonte, 1, it) }.img
                for (y in 0 until h) for (x in 0 until LARGURA) for (d in intArrayOf(0, 8, 16))
                    mx = maxOf(mx, abs((inteiro.getRGB(k * LARGURA + x, y) shr d and 255) - (s.getRGB(x, y) shr d and 255)))
            }
        }
        // modelo Tira 35 mm numera os 3 slides em sequência (01A, 02A, 03A)
        val modeloTira = Modelos.todos.first { it.id == "tira" }.montar(List(3) { FotoDoModelo("f$it", foto.width, foto.height) }, Formato.F34)
        val nums = modeloTira.blocos.flatMap { b ->
            val l = ArrayList<String>(); val t = TelaJava(Formato.F34.altura, 0)
            Cartoes.frente(object : Pincel by t { override fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int) { l += s } }, b, Formato.F34.altura)
            l
        }
        exige(listOf("01A", "02A", "03A").all { it in nums }) { "modelo Tira 35 mm sem sequência: $nums" }
        exige(mx <= 1) { "emenda da tira/negativo 35 mm com diferença $mx" }
        "Tira e Negativo 35 mm, 1 e 3 slides, 3:4 e 4:5, diferença máxima $mx"
    }

    teste("story em 9:16 centraliza o slide com os mesmos pixels") {
        val cor = 0xFF3262A8.toInt()
        for (f in Formato.entries.filter { !it.story }) { // o 9:16 já enche a tela e não tem sobra
            val h = f.altura
            val margem = Montador.margemDoStory(h)
            exige(margem == (1920 - h) / 2 && margem * 2 + h == Montador.ALTURA_STORY) { "${f.rotulo}: margem $margem" }
            // colagem com papel texturizado + foto solta + texto, foto girada com papel rasgado, Polaroid com linho e Cheia (sobra preta)
            val colagem = Projeto(f, listOf(Bloco.liso(1, 3, Papel.QUADRICULADO).comCor(cor)), listOf(
                Solta(10, "a", foto.width, foto.height, 1, 1620.0, h * 0.5, 680.0, Borda.BRANCA, sombra = true, fita = true),
                Letreiro.por(TelaJava(10, 0), Solta(11, "", 1, 1, 1, 1620.0, h * 0.2, 1.0), Texto("Story 9:16", etiqueta = true)),
            ))
            val rasgada = Projeto(f, listOf(Bloco.liso(1, 1, Papel.KRAFT)), listOf(
                Solta(12, "a", foto.width, foto.height, 1, 540.0, h * 0.52, 640.0, Borda.BRANCA, sombra = true, fita = true, giro = -8.5, rasgado = true),
            ))
            val polaroid = Projeto(f, listOf(Bloco(1, "a", foto.width, foto.height, 1, Estilo.POLAROID, Papel.AREIA)))
            val cheia = Projeto(f, listOf(Bloco(1, "a", foto.width, foto.height, 1, Estilo.CHEIA, Papel.BRANCO)))
            for ((nome, p, n) in listOf(Triple("colagem", colagem, 1), Triple("rasgada", rasgada, 0), Triple("polaroid", polaroid, 0), Triple("cheia", cheia, 0))) {
                val slideDireto = TelaJava(h, 0).also { t -> Montador.slide(p, n, { Montador.Aberta(fonte, 1) }, t, t::origem) }.img
                val telaSlide = TelaJava(h, 0)
                val telaStory = TelaJava(Montador.ALTURA_STORY, 0)
                Montador.story(p, n, { Montador.Aberta(fonte, 1) }, telaSlide, telaSlide::origem, { pixels(telaSlide.img) }, telaStory, telaStory::origem)
                val story = telaStory.img
                exige(story.width == LARGURA && story.height == Montador.ALTURA_STORY) { "$nome em ${f.rotulo}: ${story.width}x${story.height}" }
                exige(p.formato == f) { "$nome alterou o formato do projeto" }
                // pixels do slide dentro do story são bit a bit iguais aos do slide exportado, antes do JPEG
                for (y in 0 until h) for (x in 0 until LARGURA) {
                    exige(story.getRGB(x, y + margem) == slideDireto.getRGB(x, y)) { "$nome em ${f.rotulo}: pixel mudou em $x, $y" }
                }
                // sobra em cima e embaixo preenchida com o fundo do próprio slide (material e cor)
                val (b, _) = p.noSlide(n)
                if (!b.mostraFundo) {
                    for (y in (0 until margem) + (margem + h until Montador.ALTURA_STORY)) for (x in 0 until LARGURA step 20)
                        exige(story.getRGB(x, y) == 0xFF000000.toInt()) { "$nome em ${f.rotulo}: sobra não ficou preta em $x, $y" }
                } else {
                    val cima = (0 until margem).map { y -> story.getRGB(40, y) }.toSet()
                    val baixo = (margem + h until Montador.ALTURA_STORY).map { y -> story.getRGB(40, y) }.toSet()
                    exige(cima.size > 1 && baixo.size > 1) { "$nome em ${f.rotulo}: material sumiu nas sobras" }
                    // ladrilho do material encaixa sem salto na borda superior do slide (coluna sem foto/texto)
                    val amostra = Papeis.amostra(b.papel, b.tingida, 540)
                    for (x in listOf(20, 120, 480)) {
                        exige(story.getRGB(x, margem - 1) == amostra[539 * 540 + x % 540]) { "$nome em ${f.rotulo}: emenda do material no topo em x=$x" }
                        exige(story.getRGB(x, margem + h) == amostra[(h % 540) * 540 + x % 540]) { "$nome em ${f.rotulo}: emenda do material na base em x=$x" }
                    }
                }
            }
        }
        "1080 x 1920, 3:4 e 4:5, pixels idênticos e material alinhado"
    }

    teste("story continua desenho de fundo nas sobras sem corte") {
        fun diferenca(a: Int, b: Int) = maxOf(abs((a shr 16 and 255) - (b shr 16 and 255)), abs((a shr 8 and 255) - (b shr 8 and 255)), abs((a and 255) - (b and 255)))
        val soltos = setOf(Desenho.CADERNO, Desenho.SIMPLES)
        var maxDif34 = 0
        var maxMedia45 = 0.0
        for (f in Formato.entries.filter { !it.story }) { // o 9:16 já enche a tela e não tem sobra
            val h = f.altura
            val margem = Montador.margemDoStory(h)
            for (d in Desenho.entries) {
                val b = Bloco.liso(1, 3, Papel.BRANCO, d)
                val p = Projeto(f, listOf(b))
                // slide 2 (índice 1, não é o primeiro) para garantir que a origem X do bloco é respeitada
                val slideDireto = TelaJava(h, 0).also { t -> Montador.slide(p, 1, { Montador.Aberta(fonte, 1) }, t, t::origem) }.img
                val telaSlide = TelaJava(h, 0)
                val telaStory = TelaJava(Montador.ALTURA_STORY, 0)
                Montador.story(p, 1, { Montador.Aberta(fonte, 1) }, telaSlide, telaSlide::origem, { pixels(telaSlide.img) }, telaStory, telaStory::origem)
                val story = telaStory.img
                // o slide continua entrando por cima com os mesmos pixels
                for (y in 0 until h) for (x in 0 until LARGURA)
                    exige(story.getRGB(x, y + margem) == slideDireto.getRGB(x, y)) { "$d em ${f.rotulo}: slide mudou em $x, $y" }

                var cima = 0; var baixo = 0
                for (y in 0 until margem) for (x in 0 until LARGURA) if (story.getRGB(x, y) != b.fundo) cima++
                for (y in margem + h until Montador.ALTURA_STORY) for (x in 0 until LARGURA) if (story.getRGB(x, y) != b.fundo) baixo++

                if (d in soltos) {
                    exige(cima == 0 && baixo == 0) { "$d em ${f.rotulo} não deveria repetir nas sobras ($cima, $baixo)" }
                    continue
                }
                exige(cima > 500 && baixo > 500) { "$d em ${f.rotulo} não continuou nas sobras ($cima, $baixo)" }

                val periodo = when (d) {
                    Desenho.PASSEIO, Desenho.FOTOGRAFIA, Desenho.CINEMA -> Math.round(h * 0.625).toInt()
                    Desenho.MAPA -> h
                    Desenho.FILME -> Math.round(h * 0.984).toInt()
                    else -> error("inesperado: $d")
                }
                // as duas sobras batem pixel a pixel com o slide 2 deslocado pelo período (prova origem X e Y exatas)
                for (y in 0 until margem) {
                    val ys = y + periodo - margem
                    if (ys in 0 until h) for (x in 0 until LARGURA)
                        exige(story.getRGB(x, y) == slideDireto.getRGB(x, ys)) { "$d em ${f.rotulo} (topo): sobra diferente em $x, $y" }
                }
                for (y in margem + h until Montador.ALTURA_STORY) {
                    val ys = y - margem - periodo
                    if (ys in 0 until h) for (x in 0 until LARGURA)
                        exige(story.getRGB(x, y) == slideDireto.getRGB(x, ys)) { "$d em ${f.rotulo} (base): sobra diferente em $x, $y" }
                }
                // confirma que a origem X não é a do slide 1 (0)
                val s0Slide = TelaJava(h, 0); val s0Story = TelaJava(Montador.ALTURA_STORY, 0)
                Montador.story(p, 0, { Montador.Aberta(fonte, 1) }, s0Slide, s0Slide::origem, { pixels(s0Slide.img) }, s0Story, s0Story::origem)
                exige((0 until margem).any { y -> (0 until LARGURA).any { x -> story.getRGB(x, y) != s0Story.img.getRGB(x, y) } }) { "$d em ${f.rotulo}: topo igual ao slide 1" }
                exige((margem + h until Montador.ALTURA_STORY).any { y -> (0 until LARGURA).any { x -> story.getRGB(x, y) != s0Story.img.getRGB(x, y) } }) { "$d em ${f.rotulo}: base igual ao slide 1" }

                // prova continuidade real nas duas beiras (sem corte/degrau entre slide e sobra)
                when (d) {
                    Desenho.PASSEIO, Desenho.FOTOGRAFIA, Desenho.CINEMA -> {
                        // a beira superior (y = 0) equivale a y = periodo, e a inferior (y = h - 1) equivale a y = h - 1 - periodo
                        for ((beira, yA, yB) in listOf(Triple("topo", 0, periodo), Triple("base", h - 1, h - 1 - periodo))) {
                            var soma = 0L; var mx = 0
                            for (x in 0 until LARGURA) {
                                val k = diferenca(slideDireto.getRGB(x, yA), slideDireto.getRGB(x, yB))
                                soma += k; mx = maxOf(mx, k)
                            }
                            if (f == Formato.F34) {
                                maxDif34 = maxOf(maxDif34, mx)
                                exige(mx == 0) { "$d em 3:4 ($beira): diferença de fase $mx" }
                            } else {
                                val media = soma.toDouble() / LARGURA
                                maxMedia45 = maxOf(maxMedia45, media)
                                exige(media < 2.0) { "$d em 4:5 ($beira): degrau médio %.2f".format(media) }
                            }
                        }
                    }
                    Desenho.MAPA -> {
                        // compara as beiras da sobra com a própria sobra contínua (-4%..+4%) do mapa sem deslocar
                        val ref = TelaJava(Montador.ALTURA_STORY, 0).also { t ->
                            t.origem(0, 0); t.retangulo(0f, 0f, LARGURA.toFloat(), Montador.ALTURA_STORY.toFloat(), b.fundo)
                            t.origem(LARGURA, -margem); Doodles.desenhar(t, d, b, h)
                        }.img
                        for ((beira, ySobra) in listOf("topo" to margem - 1, "base" to margem + h)) {
                            var soma = 0L; var tocados = 0
                            for (x in 0 until LARGURA) {
                                val r = ref.getRGB(x, ySobra)
                                if (diferenca(r, b.fundo) >= 20) tocados++
                                soma += diferenca(story.getRGB(x, ySobra), r)
                            }
                            val media = soma.toDouble() / LARGURA
                            exige(tocados >= 20 && media < 4.0) { "MAPA em ${f.rotulo} ($beira): degrau médio %.2f ($tocados px)".format(media) }
                        }
                    }
                    Desenho.FILME -> {
                        // o vão entre a tira da sobra e a primeira/última tira do slide acompanha o vão interno das tiras
                        fun faixa(y0: Int, y1: Int) = (y0 until y1).count { y -> story.getRGB(LARGURA / 2, y) == b.fundo }
                        val vaoInterno = faixa((0.30 * h).toInt() + margem, (0.38 * h).toInt() + margem)
                        val vaoTopo = faixa(margem - 30, margem + (0.04 * h).toInt())
                        val vaoBase = faixa(margem + (0.96 * h).toInt(), margem + h + 30)
                        exige(abs(vaoTopo - vaoInterno) <= 3 && abs(vaoBase - vaoInterno) <= 3) {
                            "FILME em ${f.rotulo}: vãos topo=$vaoTopo, base=$vaoBase, interno=$vaoInterno"
                        }
                    }
                    else -> {}
                }
            }
        }
        "7 desenhos em 3:4 e 4:5 (slide 2), fase 3:4 dif=$maxDif34, 4:5 média=%.2f".format(maxMedia45)
    }

    teste("projeto em 9:16: fichas fora das faixas cobertas e aviso no texto") {
        val f = Formato.F916; val h = f.altura; val cima = Layout.RESERVA; val baixo = h - Layout.RESERVA
        val ficha = Ficha("Fabricante Modelo Comprido Mark III", "Objetiva 100-400mm F4.5-6.3 DG DN OS", "400mm", "f/6.3", "1/8000s", "ISO 102400", -1.0)
        var vistos = 0
        for (e in listOf(Estilo.VISOR, Estilo.POLAROID, Estilo.MINIMA)) for (lado in Lado.entries) for ((w, a) in listOf(1800 to 1200, 1200 to 1800, 1200 to 4000)) {
            val b = Bloco(1, "a", w, a, 1, e, ficha = ficha, lado = lado); val t = TelaJava(h, 0)
            Cartoes.frente(object : Pincel by t {
                override fun texto(s: String, x: Float, base: Float, fonte: Fonte, tamanho: Float, cor: Int) { vistos++; exige(base - tamanho * 0.8f >= cima && base + tamanho * 0.2f <= baixo) { "$e $lado: \"$s\" em $base" } }
            }, b, h)
            val q = Layout.quadro(b, h); exige(q.w > 300 && q.h > 300) { "$e $lado: foto pequena demais, $q" }
        }
        exige(vistos > 50) { "só $vistos textos conferidos" }
        // os outros formatos não mudam de lugar
        exige(Formato.entries.filter { !it.story }.all { Layout.recuo(it.altura) == 0 }) { "recuo fora do story" }
        val p = Projeto(f, listOf(Bloco.liso(1, 2)))
        fun letra(y: Double) = Letreiro.por(TelaJava(10, 0), Solta(2, "", 1, 1, 1, 540.0, y, 1.0), Texto("Oi"))
        exige(Layout.coberto(p, letra(200.0)) && Layout.coberto(p, letra(1750.0)) && !Layout.coberto(p, letra(960.0)) && !Layout.coberto(p.copy(formato = Formato.F34), letra(60.0))) { "aviso do texto" }
        val cheia = Bloco(1, "a", 1080, 1920); exige(Layout.quadro(cheia, h) == Ret(0, 0, LARGURA, h) && !Layout.faltaPixel(cheia, h)) { "foto 9:16 não encheu a tela sem ampliar" }
        "$vistos textos entre $cima e $baixo"
    }

    teste("story de um slide com vídeo: fundo contínuo e vídeo no lugar") {
        val v = Video(8_000)
        for (f in Formato.entries.filter { !it.story }) {
            val h = f.altura; val m = Montador.margemDoStory(h)
            val p = Projeto(f, listOf(Bloco.liso(1, 2, Papel.AREIA)), listOf(Solta(2, "v", 1920, 1080, 1, 1620.0, h / 2.0, 800.0, Borda.BRANCA, video = v)))
            val l = ArrayList<Montador.Lugar>(); val t = TelaJava(h, 0); Montador.slide(p, 1, { error("não há foto") }, t, t::origem) { l += it }
            val s = Montador.noStory(l.single(), h)
            exige(s.destino == l[0].destino.copy(y = l[0].destino.y + m) && s.recorte == l[0].recorte && s.destino.y >= 0 && s.destino.y + s.destino.h <= Montador.ALTURA_STORY) { "${f.rotulo}: ${s.destino}" }
            // o mesmo fundo que o story de foto usa
            val so = p.copy(soltas = emptyList()); val a = TelaJava(Montador.ALTURA_STORY, 0); val b = TelaJava(Montador.ALTURA_STORY, 0); val ts = TelaJava(h, 0)
            Montador.fundoDoStory(p, 1, a, a::origem); Montador.story(so, 1, { error("não há foto") }, ts, ts::origem, { pixels(ts.img) }, b, b::origem)
            for (y in (0 until m) + (m + h until Montador.ALTURA_STORY)) for (x in 0 until LARGURA step 7) exige(a.img.getRGB(x, y) == b.img.getRGB(x, y)) { "${f.rotulo}: fundo diferente em $x, $y" }
        }
        "3:4 e 4:5"
    }

    teste("grade divide o slide por igual, sem fresta, e guarda as fotos") {
        fun f(n: Int, v: Video? = null) = FotoDoModelo("f$n", 3000, 2000, video = v)
        fun Projeto.area(id: Long) = Layout.quadro(this, soltas.first { it.id == id })
        for (formato in Formato.entries) for (g in Divisao.entries) for (v in Vao.entries) {
            val onde = "${g.rotulo} ${v.rotulo} em ${formato.rotulo}"; val h = formato.altura
            val p = Projeto(formato, listOf(Bloco.liso(1, 1), Bloco.liso(2, 1))).comGrade(2, g, v, 10)!!
            exige(p.gradeDe(2) == g to v && p.gradeDe(1) == null && p.vagos().size == g.partes && p.vagos().all { it.emUmSlide }) { "$onde: ${p.gradeDe(2)}" }
            fun conferir(x: Projeto, quando: String) {
                val a = x.formato.altura; val q = x.celulasDe(2).map { x.area(it.id) }; val conta = IntArray(LARGURA * a)
                for (r in q) for (y in r.y until r.y + r.h) for (c in r.x - LARGURA until r.x - LARGURA + r.w) { exige(c in 0 until LARGURA && y in 0 until a) { "$onde, $quando: fora do slide, $r" }; conta[y * LARGURA + c]++ }
                exige(conta.all { it <= 1 }) { "$onde, $quando: partes se cobrem" }
                if (v == Vao.JUNTAS) exige(conta.all { it == 1 }) { "$onde, $quando: sobrou fresta" }
                else exige((0 until v.px).all { conta[it * LARGURA + 540] == 0 && conta[a / 4 * LARGURA + it] == 0 && conta[a / 4 * LARGURA + LARGURA - 1 - it] == 0 } && q.minOf { it.y } == v.px && q.maxOf { it.y + it.h } == a - v.px) { "$onde, $quando: margem errada" }
                if (g != Divisao.UMA_E_DUAS) exige(q.maxOf { it.w } - q.minOf { it.w } <= 1 && q.maxOf { it.h } - q.minOf { it.h } <= 1) { "$onde, $quando: partes desiguais" }
            }
            conferir(p, "vazia")
            val cheio = p.preencher(List(g.partes) { f(it, if (it == 1) Video(8_000) else null) }).first
            exige(cheio.vagos().isEmpty() && cheio.celulasDe(2).map { it.uri } == List(g.partes) { "f$it" }) { "$onde: ordem ${cheio.celulasDe(2).map { it.uri }}" }
            conferir(cheio, "cheia")
            for (outro in Formato.entries) conferir(cheio.comFormato(outro), "em ${outro.rotulo}")
            exige(cheio.comFormato(Formato.F45).comFormato(formato) == cheio) { "$onde: ir e voltar de formato mudou algo" }
            for (s in cheio.soltas) { val r = Layout.recorte(s, cheio.area(s.id)); val q = cheio.area(s.id); exige(abs(r.w / q.w - r.h / q.h) < 1e-6 * r.w) { "$onde: foto esticada" } }
            conferir(cheio.comBlocos(cheio.blocos.reversed()).let { it.comBlocos(it.blocos.reversed()) }, "reordenada")
            exige(cheio.comBlocos(cheio.blocos.take(1)).soltas.isEmpty()) { "$onde: apagar o slide deixou a grade" }
            val modelo = cheio.comoModelo(); exige(modelo.gradeDe(2) == g to v && modelo.vagos().size == g.partes) { "$onde: como modelo" }; conferir(modelo, "como modelo")
        }
        // mudar a divisão mantém as fotos, a ordem e o que está por cima
        val t = Solta(90, "", 400, 200, 1, 540.0, 300.0, 300.0, texto = Texto("Oi"))
        val p = Projeto(Formato.F916, listOf(Bloco.liso(1, 1), Bloco.liso(2, 1))).comGrade(1, Divisao.QUATRO, Vao.FINO, 10)!!.let { it.copy(soltas = it.soltas + t) }.comGrade(2, Divisao.DUAS_LINHAS, Vao.JUNTAS, 20)!!
        exige(p.vagos().map { it.espaco.n }.toSet().size == 6) { "números repetidos: ${p.vagos().map { it.espaco.n }}" }
        val tres = (0..2).fold(p) { x, k -> x.por(x.celulasDe(1)[k + 1].id, f(k)) }
        val seis = tres.comGrade(1, Divisao.SEIS, Vao.LARGO, 30)!!; val so3 = tres.comGrade(1, Divisao.TRES, Vao.FINO, 30)!!
        exige(seis.celulasDe(1).map { it.uri } == listOf("", "f0", "f1", "f2", "", "") && so3.celulasDe(1).map { it.uri } == listOf("f0", "f1", "f2")) { "fotos ao mudar: ${seis.celulasDe(1).map { it.uri }}" }
        exige(tres.comGrade(1, Divisao.DUAS_COLUNAS, Vao.FINO, 30) == null) { "três fotos entraram em dois lugares" }
        for (x in listOf(seis, so3)) { exige(x.soltas.indexOfFirst { it.id == 90L } > x.soltas.indexOfLast { it.ancora == 1L && it.fixa }) { "o texto foi para trás" }; exige(x.vagos().map { it.espaco.n }.let { it.toSet().size == it.size } && x.soltas.map { it.id }.toSet().size == x.soltas.size) { "número ou id repetido" } }
        // pinçar e arrastar mexe na foto, e o quadro fica
        val s = tres.celulasDe(1)[1]; val q = tres.area(s.id); val m = tres.trocar(Layout.enquadrar(s, q, 80.0, -50.0, 1.6)); exige(m.area(s.id) == q && m.soltas.first { it.id == s.id } != s) { "o quadro andou" }
        "${Divisao.entries.size} divisões, ${Vao.entries.size} espaços, 3 formatos"
    }

    teste("tempo de um slide a partir de 24 MP") {
        val g = FonteMemoria(IntArray(6000 * 4000) { it * 31 or (255 shl 24) }, 6000, 4000)
        val b = Bloco(1, "f", 6000, 4000); repeat(2) { Montador.slide(b, 0, 1440, g, 1, TelaJava(1440, 0)) }
        val t0 = System.nanoTime(); val t = TelaJava(1440, 0); Montador.slide(b, 0, 1440, g, 1, t); val t1 = System.nanoTime(); jpeg(pixels(t.img), 1080, 1440); val t2 = System.nanoTime()
        val q = Ret(40, 200, 1000, 667); val tudo = Recorte(0.0, 0.0, 6000.0, 4000.0); Redutor.girado(g, 1, tudo, q, 10.0, Ret(0, 0, 1080, 1080)); val t3 = System.nanoTime(); Redutor.girado(g, 1, tudo, q, 10.0, Ret(0, 0, 1080, 1080)); val t4 = System.nanoTime(); Redutor.reduzir(g, 1, tudo, q.w, q.h); val t5 = System.nanoTime()
        "redução ${(t1 - t0) / 1000000} ms, JPEG ${(t2 - t1) / 1000000} ms; por cima, girada ${(t4 - t3) / 1000000} ms e reta ${(t5 - t4) / 1000000} ms"
    }

    if (falhas > 0) { println("$falhas teste(s) reprovado(s)"); exitProcess(1) }
    println("tudo certo")
}
