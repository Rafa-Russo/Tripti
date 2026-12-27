package com.russo.tripti.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Fundos bem preenchidos em estilo papel de parede contínuo:
 * - [passeio]: empacotamento multi-escala sem grade (estilo wallpaper padrão do WhatsApp),
 *   com 24 doodles de viagem em tamanhos variados e centenas de preenchimentos miúdos nos vãos.
 * - [fotografia]: empacotamento contínuo com câmera, lente, filme, diafragma e outros ícones de fotografia.
 * - [cinema]: empacotamento contínuo com claquete, rolo de filme, ingresso, câmera de vídeo e ícones de cinema.
 * - [mapa]: mapa topográfico denso via Marching Squares (curvas de nível sem colisão + tracejadas + `+`).
 */
internal object PapelDeParede {

    private class Peca(val x: Float, val y: Float, val r: Float, val tipo: Int, val ang: Float, val sem: Float, val miudo: Boolean)

    private const val TILE = 900f

    /**
     * Empacotamento toroidal determinístico em 5 faixas de tamanho dentro de 900x900:
     * grandes, médios, pequenos e preenchimentos miúdos até fechar cada vão.
     * Calculado uma vez por tema e reutilizado em todos os slides e formatos.
     */
    private val pecas: List<Peca> by lazy {
        empacotar(
            grandes = intArrayOf(0, 1, 2, 6, 7, 8, 9, 10, 11, 12, 13, 16, 17, 19, 23),
            medios = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 14, 15, 16, 17, 18, 20, 21, 22, 23),
            pequenos = intArrayOf(0, 1, 2, 3, 4, 5, 6, 14, 15, 18, 20, 21, 22),
            semente = 0x5EED1234L,
        )
    }

    private val pecasFoto: List<Peca> by lazy {
        empacotar(
            grandes = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 10, 14, 15),
            medios = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
            pequenos = intArrayOf(1, 2, 3, 7, 8, 9, 10, 11, 12, 13, 15),
            semente = 0xF0701234L,
        )
    }

    private val pecasCinema: List<Peca> by lazy {
        empacotar(
            grandes = intArrayOf(0, 1, 2, 3, 4, 5, 6, 8, 10, 11, 13),
            medios = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
            pequenos = intArrayOf(0, 1, 2, 5, 7, 9, 12, 13, 14, 15),
            semente = 0xC1BE1234L,
        )
    }

    private fun empacotar(grandes: IntArray, medios: IntArray, pequenos: IntArray, semente: Long): List<Peca> {
        val lista = ArrayList<Peca>(520)
        // grade espacial 18x18 (células de 50x50) para checar colisão toroidal em O(1)
        val gN = 18
        val cel = TILE / gN
        val grade = Array(gN * gN) { ArrayList<Peca>(8) }
        var estado = semente
        fun rnd(): Float {
            estado = (estado * 6364136223846793005L + 1442695041L)
            return ((estado ushr 40) and 0xFFFFFFL).toFloat() / 16777216f
        }
        fun cabe(x: Float, y: Float, r: Float, folga: Float): Boolean {
            val alcance = ((r + 66f + folga) / cel).toInt() + 1
            val gx0 = (x / cel).toInt().coerceIn(0, gN - 1)
            val gy0 = (y / cel).toInt().coerceIn(0, gN - 1)
            for (dy in -alcance..alcance) {
                val gy = ((gy0 + dy) % gN + gN) % gN
                for (dx in -alcance..alcance) {
                    val gx = ((gx0 + dx) % gN + gN) % gN
                    for (o in grade[gy * gN + gx]) {
                        var ddx = abs(x - o.x); if (ddx > TILE * 0.5f) ddx = TILE - ddx
                        var ddy = abs(y - o.y); if (ddy > TILE * 0.5f) ddy = TILE - ddy
                        val minD = r + o.r + folga
                        if (ddx * ddx + ddy * ddy < minD * minD) return false
                    }
                }
            }
            return true
        }
        fun por(p: Peca) {
            lista += p
            val gx = (p.x / cel).toInt().coerceIn(0, gN - 1)
            val gy = (p.y / cel).toInt().coerceIn(0, gN - 1)
            grade[gy * gN + gx] += p
        }
        fun tipoProximo(x: Float, y: Float, tipo: Int): Boolean {
            val gx0 = (x / cel).toInt().coerceIn(0, gN - 1)
            val gy0 = (y / cel).toInt().coerceIn(0, gN - 1)
            for (dy in -3..3) {
                val gy = ((gy0 + dy) % gN + gN) % gN
                for (dx in -3..3) {
                    val gx = ((gx0 + dx) % gN + gN) % gN
                    for (o in grade[gy * gN + gx]) {
                        if (o.miudo || o.tipo != tipo) continue
                        var ddx = abs(x - o.x); if (ddx > TILE * 0.5f) ddx = TILE - ddx
                        var ddy = abs(y - o.y); if (ddy > TILE * 0.5f) ddy = TILE - ddy
                        if (ddx * ddx + ddy * ddy < 165f * 165f) return true
                    }
                }
            }
            return false
        }

        // Faixa 1: doodles grandes (destaques do wallpaper)
        var k = 0
        repeat(1600) {
            val x = rnd() * TILE; val y = rnd() * TILE
            val r = 46f + rnd() * 14f
            if (cabe(x, y, r, 7f)) {
                var t = grandes[k % grandes.size]
                if (tipoProximo(x, y, t)) t = grandes[(k + 5) % grandes.size]
                por(Peca(x, y, r, t, (rnd() - 0.5f) * 0.85f, k * 1.17f, false))
                k++
            }
        }
        // Faixa 2: doodles médios preenchendo os espaços intermediários
        repeat(3500) {
            val x = rnd() * TILE; val y = rnd() * TILE
            val r = 28f + rnd() * 13f
            if (cabe(x, y, r, 5.5f)) {
                var t = medios[k % medios.size]
                if (tipoProximo(x, y, t)) t = medios[(k + 7) % medios.size]
                por(Peca(x, y, r, t, (rnd() - 0.5f) * 1.05f, k * 1.31f, false))
                k++
            }
        }
        // Faixa 3: doodles menores nos bolsões restantes
        repeat(4500) {
            val x = rnd() * TILE; val y = rnd() * TILE
            val r = 17f + rnd() * 8f
            if (cabe(x, y, r, 4.5f)) {
                val t = pequenos[k % pequenos.size]
                por(Peca(x, y, r, t, (rnd() - 0.5f) * 1.15f, k * 1.43f, false))
                k++
            }
        }
        // Faixa 4: estrelas e detalhes temáticos nos vãos médios-miúdos
        repeat(6000) {
            val x = rnd() * TILE; val y = rnd() * TILE
            val r = 8.5f + rnd() * 5.5f
            if (cabe(x, y, r, 4.0f)) {
                val u = rnd()
                val t = when { u < 0.36f -> 1; u < 0.60f -> 2; u < 0.78f -> 3; u < 0.90f -> 4; else -> 5 }
                por(Peca(x, y, r, t, (rnd() - 0.5f) * 1.8f, k * 0.83f, true))
                k++
            }
        }
        // Faixa 5: bolinhas vazadas estilo WhatsApp fechando cada cantinho livre
        repeat(9000) {
            val x = rnd() * TILE; val y = rnd() * TILE
            val r = 4.2f + rnd() * 3.2f
            if (cabe(x, y, r, 4.2f)) {
                por(Peca(x, y, r, 0, rnd() * 6.28f, k * 0.67f, true))
                k++
            }
        }
        return lista
    }

    private fun desenharEmpacotado(
        p: Pincel,
        slides: Int,
        altura: Int,
        lista: List<Peca>,
        motivo: (Lapis, Lapis, Int, Float, Float, Float, Float, Float) -> Unit,
        miudo: (Lapis, Int, Float, Float, Float, Float, Float) -> Unit,
    ) {
        val s = altura / Formato.F34.altura.toFloat()
        val wTotal = slides * LARGURA.toFloat()
        val hTotal = altura.toFloat()
        val caneta = Lapis(p, 0, 2.35f * s, s)
        val fino = Lapis(p, 1, 1.75f * s, s)
        val tw = TILE * s
        val margem = 72f * s
        val maxTx = (wTotal / tw).toInt() + 1
        val maxTy = (hTotal / tw).toInt() + 1

        for (ty in -1..maxTy) {
            for (tx in -1..maxTx) {
                val ox = tx * tw
                val oy = ty * tw
                for (q in lista) {
                    val cx = ox + q.x * s
                    val cy = oy + q.y * s
                    if (cx < -margem || cx > wTotal + margem || cy < -margem || cy > hTotal + margem) continue
                    if (q.miudo) {
                        miudo(fino, q.tipo, cx, cy, q.r * s, q.ang, q.sem)
                    } else {
                        val tam = (q.r * 0.90f) / 40f
                        motivo(caneta, fino, q.tipo, cx, cy, q.ang, tam, q.sem)
                    }
                }
            }
        }
    }

    fun passeio(p: Pincel, slides: Int, altura: Int) = desenharEmpacotado(p, slides, altura, pecas, ::motivo, ::miudo)

    fun fotografia(p: Pincel, slides: Int, altura: Int) = desenharEmpacotado(p, slides, altura, pecasFoto, ::motivoFoto, ::miudoFoto)

    fun cinema(p: Pincel, slides: Int, altura: Int) = desenharEmpacotado(p, slides, altura, pecasCinema, ::motivoCinema, ::miudoCinema)

    /**
     * Mapa topográfico denso via Marching Squares em campo contínuo com domain warping:
     * dezenas de curvas de nível (finas, mestras e tracejadas em destaque) que NUNCA se cruzam,
     * com cruzinhas `+` exatamente nos cumes detectados no relevo e atravessando todos os cortes sem emenda.
     */
    fun mapa(p: Pincel, slides: Int, altura: Int) {
        val curvaFina = 0
        val curvaMestra = 1
        val destaque = 2
        val s = altura / Formato.F34.altura.toFloat()
        val ciclos = (slides + 2) / 3

        val cols = 216
        val rows = 96
        val vMin = -0.04f
        val vMax = 1.04f
        val campo = FloatArray((cols + 1) * (rows + 1))

        fun ruidoPeriodico(u: Float, v: Float, fx: Int, fy: Int, seed: Int): Float {
            val sx = (((u / 3f) * fx) % fx + fx) % fx
            val sy = ((v * fy) % fy + fy) % fy
            val ix0 = sx.toInt() % fx; val ix1 = (ix0 + 1) % fx
            val iy0 = sy.toInt() % fy; val iy1 = (iy0 + 1) % fy
            val tx = sx - sx.toInt(); val ty = sy - sy.toInt()
            val ux = tx * tx * tx * (tx * (tx * 6f - 15f) + 10f)
            val uy = ty * ty * ty * (ty * (ty * 6f - 15f) + 10f)
            fun valAt(x: Int, y: Int): Float {
                var h = x * 374761393 + y * 668265263 + seed * 1442695041
                h = (h xor (h ushr 13)) * 1274126177
                return (((h xor (h ushr 16)) ushr 8) and 0xFFFFFF) / 16777216f
            }
            val a = valAt(ix0, iy0) + (valAt(ix1, iy0) - valAt(ix0, iy0)) * ux
            val b0 = valAt(ix0, iy1) + (valAt(ix1, iy1) - valAt(ix0, iy1)) * ux
            return a + (b0 - a) * uy
        }

        fun terreno(u: Float, v: Float): Float {
            val wx = (ruidoPeriodico(u, v, 6, 3, 19) - 0.5f) * 0.42f + (ruidoPeriodico(u, v, 12, 6, 29) - 0.5f) * 0.14f
            val wy = (ruidoPeriodico(u, v, 6, 3, 37) - 0.5f) * 0.24f + (ruidoPeriodico(u, v, 12, 6, 43) - 0.5f) * 0.08f
            val uw = ((u + wx) % 3f + 3f) % 3f
            val vw = v + wy
            return ruidoPeriodico(uw, vw, 9, 5, 101) * 0.54f +
                ruidoPeriodico(uw, vw, 18, 9, 131) * 0.30f +
                ruidoPeriodico(uw, vw, 30, 15, 167) * 0.16f
        }

        val stride = cols + 1
        for (ry in 0..rows) {
            val v = vMin + (vMax - vMin) * ry / rows
            for (rx in 0..cols) {
                val u = 3f * rx / cols
                campo[ry * stride + rx] = terreno(u, v)
            }
        }

        val cumes = ArrayList<Pair<Float, Float>>()
        for (ry in 2 until rows - 2) for (rx in 0 until cols) {
            val v0 = campo[ry * stride + rx]
            if (v0 < 0.64f) continue
            var maior = true
            for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = (rx + dx + cols) % cols
                if (campo[(ry + dy) * stride + nx] > v0) { maior = false; break }
            }
            if (!maior) continue
            val cx = 3f * LARGURA * rx / cols
            val cy = (vMin + (vMax - vMin) * ry / rows) * altura
            if (cy in (40f * s)..(altura - 40f * s) && cumes.none { hypot(it.first - cx, it.second - cy) < 160f * s }) {
                cumes += cx to cy
            }
        }

        val totalNiveis = 23
        val zMin = 0.24f
        val zMax = 0.80f
        val rastro = Lapis(p, destaque, 2.0f * s, s)

        for (c in 0 until ciclos) {
            val ox = c * 3f * LARGURA
            for (ni in 0 until totalNiveis) {
                val nivel = zMin + (zMax - zMin) * ni / (totalNiveis - 1)
                val tracejada = ni % 5 == 3
                val mestra = ni % 5 == 0
                val corLinha = if (mestra) curvaMestra else curvaFina
                val esp = (if (mestra) 2.35f else 1.55f) * s
                for (linha in curvasDeNivel(campo, cols, rows, nivel, ox, 3f * LARGURA, vMin * altura, vMax * altura)) {
                    val suave = chaikin(linha)
                    if (suave.size < 2) continue
                    if (tracejada) {
                        rastro.tracejado(suave, 8.5f * s, 7.5f * s, semente = ni * 1.3f, amp = 0.15f)
                    } else {
                        val xy = FloatArray(suave.size * 2)
                        for (i in suave.indices) { xy[i * 2] = suave[i].first; xy[i * 2 + 1] = suave[i].second }
                        p.traco(xy, esp, corLinha, fechado = false)
                    }
                }
            }
            cumes.forEachIndexed { idx, (ux, uy) ->
                val cx = ox + ux
                val r = (if (idx % 3 == 0) 11f else 8f) * s
                p.traco(floatArrayOf(cx - r, uy, cx + r, uy), 2.4f * s, destaque)
                p.traco(floatArrayOf(cx, uy - r, cx, uy + r), 2.4f * s, destaque)
                if (idx % 3 == 1) {
                    val q = 4.5f * s
                    p.retangulo(cx + 18f * s, uy + 10f * s, q, q, destaque)
                    p.retangulo(cx + 26f * s, uy + 16f * s, q * 0.72f, q * 0.72f, destaque)
                    p.retangulo(cx + 16f * s, uy + 20f * s, q * 0.65f, q * 0.65f, destaque)
                }
            }
        }
    }

    /** Marching Squares clássico: extrai segmentos da isolinha [nivel] e encadeia em polilinhas contínuas. */
    private fun curvasDeNivel(campo: FloatArray, cols: Int, rows: Int, nivel: Float, x0: Float, w: Float, y0: Float, y1: Float): List<List<Pair<Float, Float>>> {
        val segs = ArrayList<Pair<Pair<Float, Float>, Pair<Float, Float>>>()
        val dx = w / cols
        val dy = (y1 - y0) / rows
        fun interp(a: Float, b: Float) = ((nivel - a) / (b - a)).coerceIn(0.001f, 0.999f)
        val stride = cols + 1
        for (ry in 0 until rows) {
            val yy0 = y0 + ry * dy; val yy1 = yy0 + dy
            for (rx in 0 until cols) {
                val xx0 = x0 + rx * dx; val xx1 = xx0 + dx
                val v0 = campo[ry * stride + rx]
                val v1 = campo[ry * stride + rx + 1]
                val v2 = campo[(ry + 1) * stride + rx + 1]
                val v3 = campo[(ry + 1) * stride + rx]
                val m = (if (v0 >= nivel) 8 else 0) or (if (v1 >= nivel) 4 else 0) or (if (v2 >= nivel) 2 else 0) or (if (v3 >= nivel) 1 else 0)
                if (m == 0 || m == 15) continue
                fun topo() = (xx0 + dx * interp(v0, v1)) to yy0
                fun dir() = xx1 to (yy0 + dy * interp(v1, v2))
                fun baixo() = (xx0 + dx * interp(v3, v2)) to yy1
                fun esq() = xx0 to (yy0 + dy * interp(v0, v3))
                when (m) {
                    1, 14 -> segs += esq() to baixo()
                    2, 13 -> segs += baixo() to dir()
                    3, 12 -> segs += esq() to dir()
                    4, 11 -> segs += topo() to dir()
                    5 -> {
                        val centro = (v0 + v1 + v2 + v3) * 0.25f
                        if (centro >= nivel) { segs += esq() to topo(); segs += baixo() to dir() }
                        else { segs += esq() to baixo(); segs += topo() to dir() }
                    }
                    6, 9 -> segs += topo() to baixo()
                    7, 8 -> segs += esq() to topo()
                    10 -> {
                        val centro = (v0 + v1 + v2 + v3) * 0.25f
                        if (centro >= nivel) { segs += esq() to baixo(); segs += topo() to dir() }
                        else { segs += esq() to topo(); segs += baixo() to dir() }
                    }
                }
            }
        }
        fun chave(pt: Pair<Float, Float>): Long = (Math.round(pt.first * 10f).toLong() shl 32) xor (Math.round(pt.second * 10f).toLong() and 0xFFFFFFFFL)
        val adj = HashMap<Long, ArrayList<Int>>()
        segs.forEachIndexed { i, (a, b) ->
            adj.getOrPut(chave(a)) { ArrayList(2) }.add(i)
            adj.getOrPut(chave(b)) { ArrayList(2) }.add(i)
        }
        val usado = BooleanArray(segs.size)
        val caminhos = ArrayList<List<Pair<Float, Float>>>()
        for (i in segs.indices) {
            if (usado[i]) continue
            usado[i] = true
            val fila = ArrayDeque<Pair<Float, Float>>()
            fila.addLast(segs[i].first)
            fila.addLast(segs[i].second)
            fun estender(noFim: Boolean) {
                while (true) {
                    val ponta = if (noFim) fila.last() else fila.first()
                    val k = chave(ponta)
                    val viz = adj[k]?.firstOrNull { !usado[it] } ?: break
                    usado[viz] = true
                    val (a, b) = segs[viz]
                    val prox = if (chave(a) == k) b else a
                    if (noFim) fila.addLast(prox) else fila.addFirst(prox)
                }
            }
            estender(true)
            estender(false)
            caminhos += fila.toList()
        }
        return caminhos
    }

    private fun chaikin(pts: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
        if (pts.size < 3) return pts
        val fechado = hypot(pts.first().first - pts.last().first, pts.first().second - pts.last().second) < 1f
        val r = ArrayList<Pair<Float, Float>>(pts.size * 2)
        if (!fechado) r += pts.first()
        for (i in 0 until pts.size - 1) {
            r += lerp(pts[i], pts[i + 1], 0.25f)
            r += lerp(pts[i], pts[i + 1], 0.75f)
        }
        if (fechado) r += r.first() else r += pts.last()
        return r
    }

    // ---------- 24 doodles de viagem + 6 preenchimentos miúdos ----------

    private fun motivo(l: Lapis, f: Lapis, tipo: Int, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        when (tipo) {
            0 -> aviaoComRastro(l, f, cx, cy, ang, tam, sem)
            1 -> bussola(l, f, cx, cy, ang * 0.6f, tam, sem)
            2 -> montanha(l, f, cx, cy, ang * 0.45f, tam, sem)
            3 -> sol(l, f, cx, cy, ang, tam, sem)
            4 -> nuvem(l, f, cx, cy, ang * 0.45f, tam, sem)
            5 -> alfinete(l, f, cx, cy, ang * 0.65f, tam, sem)
            6 -> camera(l, f, cx, cy, ang * 0.70f, tam, sem)
            7 -> mala(l, f, cx, cy, ang * 0.70f, tam, sem)
            8 -> balao(l, f, cx, cy, ang * 0.55f, tam, sem)
            9 -> globo(l, f, cx, cy, ang * 0.60f, tam, sem)
            10 -> barraca(l, f, cx, cy, ang * 0.45f, tam, sem)
            11 -> barco(l, f, cx, cy, ang * 0.45f, tam, sem)
            12 -> coqueiro(l, f, cx, cy, ang * 0.50f, tam, sem)
            13 -> postal(l, f, cx, cy, ang * 0.75f, tam, sem)
            14 -> placa(l, f, cx, cy, ang * 0.50f, tam, sem)
            15 -> lua(l, f, cx, cy, ang * 0.70f, tam, sem)
            16 -> mapaDobrado(l, f, cx, cy, ang * 0.60f, tam, sem)
            17 -> mochila(l, f, cx, cy, ang * 0.55f, tam, sem)
            18 -> oculos(l, f, cx, cy, ang * 0.75f, tam, sem)
            19 -> farol(l, f, cx, cy, ang * 0.45f, tam, sem)
            20 -> binoculo(l, f, cx, cy, ang * 0.65f, tam, sem)
            21 -> chinelos(l, f, cx, cy, ang * 0.75f, tam, sem)
            22 -> caneca(l, f, cx, cy, ang * 0.65f, tam, sem)
            else -> carrinho(l, f, cx, cy, ang * 0.50f, tam, sem)
        }
    }

    private fun miudo(f: Lapis, tipo: Int, cx: Float, cy: Float, r: Float, ang: Float, sem: Float) {
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa)) to (cy + (x * sa + y * ca))
        when (tipo) {
            0 -> { // bolinha vazada estilo WhatsApp
                f.desenhar(circulo(cx, cy, r * 0.85f, r * 0.82f, 12), sem, amp = 0.25f, fechado = true)
            }
            1 -> { // estrelinha de 5 pontas
                val pts = List(10) { i ->
                    val a = ang + (i * PI / 5.0).toFloat()
                    val rad = if (i % 2 == 0) r * 0.95f else r * 0.42f
                    (cx + rad * cos(a)) to (cy + rad * sin(a))
                }
                f.desenhar(pts, sem, amp = 0.25f, fechado = true)
            }
            2 -> { // estrelinha de 4 pontas curva
                val d = r * 0.95f
                val pts = juntar(listOf(
                    curva(cx, cy - d, cx + d * 0.14f, cy - d * 0.14f, cx + d * 0.14f, cy - d * 0.14f, cx + d, cy, 4),
                    curva(cx + d, cy, cx + d * 0.14f, cy + d * 0.14f, cx + d * 0.14f, cy + d * 0.14f, cx, cy + d, 4),
                    curva(cx, cy + d, cx - d * 0.14f, cy + d * 0.14f, cx - d * 0.14f, cy + d * 0.14f, cx - d, cy, 4),
                    curva(cx - d, cy, cx - d * 0.14f, cy - d * 0.14f, cx - d * 0.14f, cy - d * 0.14f, cx, cy - d, 4),
                )).dropLast(1)
                f.desenhar(pts, sem, amp = 0.2f, fechado = true)
            }
            3 -> { // gotinha / lágrima
                val p0 = t(0f, -r * 0.95f); val p1 = t(r * 0.72f, r * 0.15f); val p2 = t(0f, r * 0.85f); val p3 = t(-r * 0.72f, r * 0.15f)
                val c1 = curva(p0.first, p0.second, t(r * 0.5f, -r * 0.2f).first, t(r * 0.5f, -r * 0.2f).second, p1.first, p1.second, p2.first, p2.second, 6)
                val c2 = curva(p2.first, p2.second, p3.first, p3.second, t(-r * 0.5f, -r * 0.2f).first, t(-r * 0.5f, -r * 0.2f).second, p0.first, p0.second, 6)
                f.desenhar(juntar(listOf(c1, c2)).dropLast(1), sem, amp = 0.2f, fechado = true)
            }
            4 -> { // mini aviãozinho
                val n = t(r * 0.95f, 0f); val a = t(-r * 0.80f, -r * 0.58f); val m = t(-r * 0.35f, 0f); val b = t(-r * 0.72f, r * 0.58f)
                f.desenhar(listOf(a, n, b, m), sem, amp = 0.2f, fechado = true)
                f.linha(n.first, n.second, m.first, m.second, sem + 1.1f, amp = 0.15f)
            }
            else -> { // mini setinha / X ou mini nuvem
                if ((sem.toInt() and 1) == 0) {
                    val a = t(-r * 0.85f, r * 0.3f); val b = t(0f, -r * 0.55f); val c = t(r * 0.85f, r * 0.3f)
                    f.desenhar(listOf(a, b, c), sem, amp = 0.25f)
                } else {
                    val d = r * 0.65f
                    f.linha(cx - d, cy - d, cx + d, cy + d, sem, amp = 0.2f)
                    f.linha(cx + d, cy - d, cx - d, cy + d, sem + 1f, amp = 0.2f)
                }
            }
        }
    }

    private fun aviaoComRastro(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val r0 = t(-40f, 14f); val r1 = t(-30f, -10f); val r2 = t(-16f, -2f); val r3 = t(-24f, 12f)
        val r4 = t(-30f, 22f); val r5 = t(-12f, 14f); val r6 = t(-4f, 5f)
        val trilha = juntar(listOf(
            curva(r0.first, r0.second, r1.first, r1.second, r2.first, r2.second, r3.first, r3.second, 10),
            curva(r3.first, r3.second, r4.first, r4.second, r5.first, r5.second, r6.first, r6.second, 10),
        ))
        f.tracejado(trilha, 6.5f * k, 5.5f * k, sem)
        val cAv = t(14f, -4f)
        aviao(l, f, cAv.first, cAv.second, ang - 0.12f, tam * 0.70f, sem + 1f)
    }

    private fun aviao(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val bico = t(42f, 0f); val asaC = t(-36f, -24f); val vC = t(-16f, -2f); val qui = t(-18f, 18f); val vB = t(-8f, 7f); val asaB = t(-8f, 24f)
        fun s(a: Pair<Float, Float>, b: Pair<Float, Float>, d: Float) = l.linha(a.first, a.second, b.first, b.second, sem + d, amp = 0.6f * tam)
        s(asaC, bico, 0.1f); s(asaC, vC, 0.2f); s(bico, vC, 0.3f)
        s(vC, qui, 0.4f); s(qui, vB, 0.5f)
        s(bico, vB, 0.6f); s(bico, asaB, 0.7f); s(asaB, vB, 0.8f)
        val m1 = lerp(bico, vC, 0.65f); val m2 = lerp(bico, qui, 0.65f)
        f.linha(m1.first, m1.second, m2.first, m2.second, sem + 1.5f, amp = 0.25f * tam)
    }

    private fun bussola(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val r = 34f * k
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(circulo(cx, cy, r, r * 0.98f, 28), sem, amp = 0.8f * tam, fechado = true)
        f.desenhar(circulo(cx, cy, r * 0.80f, r * 0.80f, 24), sem + 1f, amp = 0.5f * tam, fechado = true)
        val arg = List(12) { i -> val a = (-3.4f + 3.7f * i / 11f); t(6.5f * cos(a), -39f + 6f * sin(a)) }
        l.desenhar(arg, sem + 2f, amp = 0.3f * tam)
        val pN = t(0f, -24f); val pS = t(0f, 24f); val pE = t(20f, 0f); val pO = t(-20f, 0f)
        val c1 = t(6f, -6f); val c2 = t(6f, 6f); val c3 = t(-6f, 6f); val c4 = t(-6f, -6f)
        l.desenhar(listOf(pN, c1, pE, c2, pS, c3, pO, c4), sem + 3f, amp = 0.4f * tam, fechado = true)
        f.linha(pN.first, pN.second, pS.first, pS.second, sem + 4f, amp = 0.2f)
        l.desenhar(circulo(cx, cy, 3.8f * k, 3.8f * k, 10), sem + 6f, amp = 0.2f, fechado = true)
    }

    private fun montanha(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        fun s(x0: Float, y0: Float, x1: Float, y1: Float, d: Float) {
            val a = t(x0, y0); val b = t(x1, y1); l.linha(a.first, a.second, b.first, b.second, sem + d, amp = 0.7f * tam)
        }
        s(-38f, 20f, -8f, -28f, 0.1f); s(-8f, -28f, 22f, 20f, 0.2f)
        s(6f, -2f, 24f, -18f, 0.3f); s(24f, -18f, 42f, 20f, 0.4f)
        l.desenhar(listOf(t(-20f, -8f), t(-13f, -2f), t(-8f, -9f), t(-1f, -2f), t(4f, -7f)), sem + 1f, amp = 0.4f * tam, esp = l.espessura * 0.82f)
        s(-42f, 20f, 44f, 20f, 0.9f)
        val sc = t(22f, -30f)
        f.desenhar(circulo(sc.first, sc.second, 5.5f * k, 5.5f * k, 12), sem + 3f, amp = 0.3f, fechado = true)
    }

    private fun sol(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val r = 20f * k
        l.desenhar(circulo(cx, cy, r, r * 0.97f, 24), sem, amp = 0.8f * tam, fechado = true)
        f.desenhar(arco(cx, cy, r * 0.66f, r * 0.66f, ang + 0.4f, ang + 2.3f, 10), sem + 1f, amp = 0.4f * tam)
        val raios = 10
        for (i in 0 until raios) {
            val a = ang + (2.0 * PI * i / raios).toFloat()
            val d0 = r + 6f * k
            val d1 = r + (if (i % 2 == 0) 18f else 11f) * k
            l.linha(cx + d0 * cos(a), cy + d0 * sin(a), cx + d1 * cos(a), cy + d1 * sin(a), sem + i * 0.7f, amp = 0.5f * tam)
        }
    }

    private fun nuvem(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        fun c(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float): List<Pair<Float, Float>> {
            val p0 = t(x0, y0); val p1 = t(x1, y1); val p2 = t(x2, y2); val p3 = t(x3, y3)
            return curva(p0.first, p0.second, p1.first, p1.second, p2.first, p2.second, p3.first, p3.second, 10)
        }
        val cont = juntar(listOf(
            c(-32f, 15f, -10f, 18f, 12f, 17f, 32f, 14f),
            c(32f, 14f, 44f, 11f, 42f, -6f, 30f, -7f),
            c(30f, -7f, 28f, -24f, 12f, -26f, 3f, -15f),
            c(3f, -15f, -4f, -31f, -26f, -28f, -26f, -8f),
            c(-26f, -8f, -42f, -8f, -44f, 12f, -32f, 15f),
        )).dropLast(1)
        l.desenhar(cont, sem, amp = 0.7f * tam, fechado = true)
        f.desenhar(c(-24f, 9f, -6f, 11f, 10f, 11f, 24f, 8f), sem + 3f, amp = 0.4f * tam)
    }

    private fun alfinete(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val r = 23f; val hy = -12f; val pontaY = 36f
        val nArc = 20; val aIni = (20.0 * PI / 180.0).toFloat(); val aFim = (-200.0 * PI / 180.0).toFloat()
        val cabeca = List(nArc + 1) { i -> val a = aIni + (aFim - aIni) * i / nArc; t(r * cos(a), hy + r * sin(a)) }
        val esq = cabeca.last(); val dir = cabeca.first(); val ponta = t(0f, pontaY)
        val e1 = t(-19f, 9f); val e2 = t(-6f, 23f); val d1 = t(6f, 23f); val d2 = t(19f, 9f)
        val desce = curva(esq.first, esq.second, e1.first, e1.second, e2.first, e2.second, ponta.first, ponta.second, 10)
        val sobe = curva(ponta.first, ponta.second, d1.first, d1.second, d2.first, d2.second, dir.first, dir.second, 10)
        l.desenhar(juntar(listOf(cabeca, desce, sobe)).dropLast(1), sem, amp = 0.7f * tam, fechado = true)
        val ch = t(0f, hy)
        l.desenhar(circulo(ch.first, ch.second, 9f * k, 9f * k, 16), sem + 1f, amp = 0.4f * tam, fechado = true)
        val chao = List(14) { i -> val a = (-0.3f + (2.0 * PI - 0.6).toFloat() * i / 13); t(14f * cos(a), pontaY + 2f + 4f * sin(a)) }
        f.desenhar(chao, sem + 2f, amp = 0.3f * tam)
    }

    private fun camera(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val corpo = listOf(
            t(-34f, -14f), t(-14f, -14f), t(-9f, -24f), t(9f, -24f), t(14f, -14f),
            t(34f, -14f), t(38f, -10f), t(38f, 20f), t(34f, 24f), t(-34f, 24f), t(-38f, 20f), t(-38f, -10f),
        )
        l.desenhar(corpo, sem, amp = 0.6f * tam, fechado = true)
        l.desenhar(listOf(t(-27f, -14f), t(-27f, -19f), t(-19f, -19f), t(-19f, -14f)), sem + 1f, amp = 0.3f * tam)
        val cl = t(1f, 5f)
        l.desenhar(circulo(cl.first, cl.second, 14.5f * k, 14.5f * k, 22), sem + 2f, amp = 0.5f * tam, fechado = true)
        f.desenhar(circulo(cl.first, cl.second, 8.5f * k, 8.5f * k, 16), sem + 3f, amp = 0.3f * tam, fechado = true)
        val fl = t(24f, -5f)
        l.desenhar(circulo(fl.first, fl.second, 3.2f * k, 3.2f * k, 10), sem + 5f, amp = 0.2f, fechado = true)
    }

    private fun mala(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val corpo = listOf(t(-34f, -17f), t(34f, -17f), t(38f, -12f), t(38f, 21f), t(34f, 26f), t(-34f, 26f), t(-38f, 21f), t(-38f, -12f))
        l.desenhar(corpo, sem, amp = 0.7f * tam, fechado = true)
        l.desenhar(listOf(t(-13f, -17f), t(-13f, -27f), t(-9f, -30f), t(9f, -30f), t(13f, -27f), t(13f, -17f)), sem + 1f, amp = 0.4f * tam)
        for (sx in listOf(-17f, 17f)) {
            val a = t(sx, -17f); val b = t(sx, 26f)
            l.linha(a.first, a.second, b.first, b.second, sem + sx, amp = 0.4f * tam, esp = l.espessura * 0.85f)
        }
        f.desenhar(listOf(t(-7f, -4f), t(8f, -6f), t(10f, 6f), t(-5f, 9f)), sem + 3f, amp = 0.3f * tam, fechado = true)
    }

    private fun balao(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        fun c(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float): List<Pair<Float, Float>> {
            val p0 = t(x0, y0); val p1 = t(x1, y1); val p2 = t(x2, y2); val p3 = t(x3, y3)
            return curva(p0.first, p0.second, p1.first, p1.second, p2.first, p2.second, p3.first, p3.second, 10)
        }
        val corpo = juntar(listOf(
            c(-10f, 15f, -28f, 2f, -32f, -34f, 0f, -36f),
            c(0f, -36f, 32f, -34f, 28f, 2f, 10f, 15f),
            listOf(t(10f, 15f), t(-10f, 15f)),
        )).dropLast(1)
        l.desenhar(corpo, sem, amp = 0.6f * tam, fechado = true)
        f.desenhar(c(-4f, 15f, -14f, -4f, -15f, -24f, 0f, -36f), sem + 1f, amp = 0.4f * tam)
        f.desenhar(c(4f, 15f, 14f, -4f, 15f, -24f, 0f, -36f), sem + 2f, amp = 0.4f * tam)
        val r1a = t(-7f, 15f); val r1b = t(-5f, 25f); val r2a = t(7f, 15f); val r2b = t(5f, 25f)
        l.linha(r1a.first, r1a.second, r1b.first, r1b.second, sem + 3f, amp = 0.25f)
        l.linha(r2a.first, r2a.second, r2b.first, r2b.second, sem + 4f, amp = 0.25f)
        l.desenhar(listOf(t(-9f, 25f), t(9f, 25f), t(7f, 37f), t(-7f, 37f)), sem + 5f, amp = 0.4f * tam, fechado = true)
    }

    private fun globo(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val r = 30f * k
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(circulo(cx, cy, r, r, 26), sem, amp = 0.7f * tam, fechado = true)
        fun c(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float): List<Pair<Float, Float>> {
            val p0 = t(x0, y0); val p1 = t(x1, y1); val p2 = t(x2, y2); val p3 = t(x3, y3)
            return curva(p0.first, p0.second, p1.first, p1.second, p2.first, p2.second, p3.first, p3.second, 10)
        }
        f.desenhar(c(-29f, 0f, -10f, 7f, 10f, 7f, 29f, 0f), sem + 1f, amp = 0.4f * tam)
        f.desenhar(c(-25f, -14f, -8f, -9f, 8f, -9f, 25f, -14f), sem + 2f, amp = 0.3f * tam)
        f.desenhar(c(-24f, 15f, -8f, 19f, 8f, 19f, 24f, 15f), sem + 3f, amp = 0.3f * tam)
        f.desenhar(c(0f, -30f, -16f, -10f, -16f, 10f, 0f, 30f), sem + 4f, amp = 0.4f * tam)
        f.desenhar(c(0f, -30f, 16f, -10f, 16f, 10f, 0f, 30f), sem + 5f, amp = 0.4f * tam)
        val p1 = t(0f, 30f); val p2 = t(0f, 38f); val b1 = t(-15f, 38f); val b2 = t(15f, 38f)
        l.linha(p1.first, p1.second, p2.first, p2.second, sem + 6f, amp = 0.25f)
        l.linha(b1.first, b1.second, b2.first, b2.second, sem + 7f, amp = 0.3f)
    }

    private fun barraca(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        fun s(x0: Float, y0: Float, x1: Float, y1: Float, d: Float) {
            val a = t(x0, y0); val b = t(x1, y1); l.linha(a.first, a.second, b.first, b.second, sem + d, amp = 0.6f * tam)
        }
        s(-38f, 20f, 0f, -26f, 0.1f); s(0f, -26f, 38f, 20f, 0.2f)
        s(-5f, -32f, 0f, -26f, 0.3f); s(5f, -32f, 0f, -26f, 0.4f)
        s(-42f, 20f, 42f, 20f, 0.5f)
        val pT = t(0f, -2f); val pE = t(-12f, 20f); val pD = t(12f, 20f)
        l.desenhar(listOf(pE, pT, pD), sem + 1f, amp = 0.5f * tam)
        f.linha(pT.first, pT.second, t(0f, 20f).first, t(0f, 20f).second, sem + 2f, amp = 0.25f)
    }

    private fun barco(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-35f, 10f), t(35f, 10f), t(24f, 24f), t(-24f, 24f)), sem, amp = 0.7f * tam, fechado = true)
        val m0 = t(0f, 10f); val m1 = t(0f, -32f)
        l.linha(m0.first, m0.second, m1.first, m1.second, sem + 1f, amp = 0.4f * tam)
        l.desenhar(listOf(t(-3f, -27f), t(-27f, 5f), t(-3f, 5f)), sem + 2f, amp = 0.6f * tam, fechado = true)
        l.desenhar(listOf(t(3f, -20f), t(23f, 5f), t(3f, 5f)), sem + 3f, amp = 0.5f * tam, fechado = true)
        val onda = List(14) { i -> t(-38f + 76f * i / 13f, 30f + 2.8f * sin(i * 0.95f)) }
        f.desenhar(onda, sem + 4f, amp = 0.4f * tam)
    }

    private fun coqueiro(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        fun c(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float): List<Pair<Float, Float>> {
            val p0 = t(x0, y0); val p1 = t(x1, y1); val p2 = t(x2, y2); val p3 = t(x3, y3)
            return curva(p0.first, p0.second, p1.first, p1.second, p2.first, p2.second, p3.first, p3.second, 8)
        }
        l.desenhar(c(-7f, 32f, -3f, 10f, 2f, -4f, 6f, -16f), sem, amp = 0.5f * tam)
        l.desenhar(c(-1f, 32f, 2f, 10f, 6f, -4f, 9f, -16f), sem + 1f, amp = 0.5f * tam)
        l.desenhar(c(7f, -16f, -6f, -32f, -24f, -28f, -32f, -15f), sem + 2f, amp = 0.6f * tam)
        l.desenhar(c(7f, -16f, -10f, -20f, -24f, -9f, -28f, 2f), sem + 3f, amp = 0.6f * tam)
        l.desenhar(c(8f, -16f, 4f, -34f, 18f, -35f, 30f, -22f), sem + 4f, amp = 0.6f * tam)
        l.desenhar(c(8f, -16f, 20f, -20f, 32f, -9f, 34f, 4f), sem + 5f, amp = 0.6f * tam)
        l.desenhar(c(8f, -16f, 15f, -7f, 20f, 4f, 18f, 13f), sem + 6f, amp = 0.5f * tam)
        f.desenhar(c(-26f, 34f, -10f, 26f, 10f, 26f, 24f, 34f), sem + 7f, amp = 0.4f * tam)
    }

    private fun postal(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-36f, -23f), t(36f, -23f), t(36f, 23f), t(-36f, 23f)), sem, amp = 0.7f * tam, fechado = true)
        val m1 = t(0f, -16f); val m2 = t(0f, 16f)
        f.linha(m1.first, m1.second, m2.first, m2.second, sem + 1f, amp = 0.3f)
        l.desenhar(listOf(t(16f, -16f), t(29f, -16f), t(29f, -4f), t(16f, -4f)), sem + 2f, amp = 0.3f * tam, fechado = true)
        for (ry in listOf(4f, 11f, 17f)) {
            val a = t(7f, ry); val b = t(29f, ry)
            f.linha(a.first, a.second, b.first, b.second, sem + ry, amp = 0.3f)
        }
        l.desenhar(listOf(t(-30f, 13f), t(-19f, -5f), t(-11f, 7f), t(-5f, 0f), t(-4f, 13f)), sem + 4f, amp = 0.4f * tam, esp = l.espessura * 0.8f)
    }

    private fun placa(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val p1 = t(0f, -32f); val p2 = t(0f, 32f)
        l.linha(p1.first, p1.second, p2.first, p2.second, sem, amp = 0.5f * tam)
        l.desenhar(listOf(t(-22f, -24f), t(22f, -24f), t(32f, -16f), t(22f, -8f), t(-22f, -8f)), sem + 1f, amp = 0.5f * tam, fechado = true)
        l.desenhar(listOf(t(22f, -1f), t(-22f, -1f), t(-32f, 7f), t(-22f, 15f), t(22f, 15f)), sem + 2f, amp = 0.5f * tam, fechado = true)
        val g1 = t(-14f, 32f); val g2 = t(14f, 32f)
        f.linha(g1.first, g1.second, g2.first, g2.second, sem + 3f, amp = 0.4f)
    }

    private fun lua(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val ext = List(18) { i -> val a = (-1.15f + 3.65f * i / 17f); t(26f * cos(a), 26f * sin(a)) }
        val ini = ext.last(); val fim = ext.first()
        val interno = curva(ini.first, ini.second, t(4f, 11f).first, t(4f, 11f).second, t(9f, -9f).first, t(9f, -9f).second, fim.first, fim.second, 12)
        l.desenhar(juntar(listOf(ext, interno)).dropLast(1), sem, amp = 0.7f * tam, fechado = true)
        val s1 = t(16f, -9f)
        f.linha(s1.first - 5.5f * k, s1.second, s1.first + 5.5f * k, s1.second, sem + 1f, amp = 0.25f)
        f.linha(s1.first, s1.second - 5.5f * k, s1.first, s1.second + 5.5f * k, sem + 2f, amp = 0.25f)
    }

    /** Mapa dobrado em 3 folhas com um alfinete no meio. */
    private fun mapaDobrado(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val cont = listOf(t(-34f, -18f), t(-11f, -24f), t(11f, -16f), t(34f, -22f), t(34f, 22f), t(11f, 28f), t(-11f, 20f), t(-34f, 26f))
        l.desenhar(cont, sem, amp = 0.6f * tam, fechado = true)
        val d1a = t(-11f, -24f); val d1b = t(-11f, 20f); val d2a = t(11f, -16f); val d2b = t(11f, 28f)
        f.linha(d1a.first, d1a.second, d1b.first, d1b.second, sem + 1f, amp = 0.3f)
        f.linha(d2a.first, d2a.second, d2b.first, d2b.second, sem + 2f, amp = 0.3f)
        // mini rota dentro do mapa
        val r0 = t(-25f, 10f); val r1 = t(-14f, -4f); val r2 = t(4f, 12f); val r3 = t(22f, -4f)
        f.tracejado(curva(r0.first, r0.second, r1.first, r1.second, r2.first, r2.second, r3.first, r3.second, 12), 5f * k, 4.5f * k, sem + 3f)
        val pc = t(18f, -10f)
        l.desenhar(circulo(pc.first, pc.second, 6f * k, 6f * k, 14), sem + 4f, amp = 0.3f, fechado = true)
    }

    /** Mochila de viagem com rolinho no topo e bolso frontal. */
    private fun mochila(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // rolinho de barraca/colchonete amarrado em cima
        l.desenhar(listOf(t(-24f, -33f), t(24f, -33f), t(27f, -26f), t(24f, -19f), t(-24f, -19f), t(-27f, -26f)), sem, amp = 0.5f * tam, fechado = true)
        // corpo arredondado da mochila
        l.desenhar(listOf(t(-25f, -19f), t(25f, -19f), t(29f, -6f), t(29f, 28f), t(22f, 34f), t(-22f, 34f), t(-29f, 28f), t(-29f, -6f)), sem + 1f, amp = 0.6f * tam, fechado = true)
        // aba de cima e bolso inferior
        l.desenhar(listOf(t(-26f, -3f), t(0f, 3f), t(26f, -3f)), sem + 2f, amp = 0.4f * tam)
        l.desenhar(listOf(t(-18f, 10f), t(18f, 10f), t(18f, 26f), t(-18f, 26f)), sem + 3f, amp = 0.4f * tam, fechado = true)
        // duas alcinhas
        for (sx in listOf(-12f, 12f)) {
            val a = t(sx, -33f); val b = t(sx, -19f)
            f.linha(a.first, a.second, b.first, b.second, sem + sx, amp = 0.25f)
        }
    }

    /** Óculos de sol de viagem. */
    private fun oculos(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // lente esquerda e direita
        val e = listOf(t(-36f, -8f), t(-7f, -8f), t(-9f, 12f), t(-21f, 16f), t(-34f, 10f))
        val d = listOf(t(7f, -8f), t(36f, -8f), t(34f, 10f), t(21f, 16f), t(9f, 12f))
        l.desenhar(e, sem, amp = 0.5f * tam, fechado = true)
        l.desenhar(d, sem + 1f, amp = 0.5f * tam, fechado = true)
        // ponte e hastes
        l.desenhar(listOf(t(-7f, -6f), t(0f, -10f), t(7f, -6f)), sem + 2f, amp = 0.3f * tam)
        l.linha(t(-36f, -8f).first, t(-36f, -8f).second, t(-28f, -20f).first, t(-28f, -20f).second, sem + 3f, amp = 0.3f)
        l.linha(t(36f, -8f).first, t(36f, -8f).second, t(28f, -20f).first, t(28f, -20f).second, sem + 4f, amp = 0.3f)
        // brilho nas lentes
        f.linha(t(-27f, -2f).first, t(-27f, -2f).second, t(-19f, 8f).first, t(-19f, 8f).second, sem + 5f, amp = 0.2f)
        f.linha(t(16f, -2f).first, t(16f, -2f).second, t(24f, 8f).first, t(24f, 8f).second, sem + 6f, amp = 0.2f)
    }

    /** Farol listrado na costa com feixes de luz. */
    private fun farol(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // torre
        l.desenhar(listOf(t(-11f, -12f), t(11f, -12f), t(18f, 34f), t(-18f, 34f)), sem, amp = 0.5f * tam, fechado = true)
        // lanterna e telhadinho
        l.desenhar(listOf(t(-13f, -12f), t(13f, -12f), t(11f, -24f), t(-11f, -24f)), sem + 1f, amp = 0.4f * tam, fechado = true)
        l.desenhar(listOf(t(-14f, -24f), t(0f, -35f), t(14f, -24f)), sem + 2f, amp = 0.4f * tam, fechado = true)
        // listras
        for (ly in listOf(0f, 12f, 23f)) {
            val w = 11f + (ly + 12f) * 0.14f
            f.linha(t(-w, ly).first, t(-w, ly).second, t(w, ly).first, t(w, ly).second, sem + ly, amp = 0.3f)
        }
        // raios de luz saindo dos lados
        f.linha(t(17f, -18f).first, t(17f, -18f).second, t(32f, -24f).first, t(32f, -24f).second, sem + 5f, amp = 0.2f)
        f.linha(t(18f, -15f).first, t(18f, -15f).second, t(33f, -13f).first, t(33f, -13f).second, sem + 6f, amp = 0.2f)
        f.linha(t(-17f, -18f).first, t(-17f, -18f).second, t(-32f, -24f).first, t(-32f, -24f).second, sem + 7f, amp = 0.2f)
    }

    /** Binóculo compacto de observação. */
    private fun binoculo(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-24f, -22f), t(-7f, -22f), t(-6f, 16f), t(-30f, 16f)), sem, amp = 0.5f * tam, fechado = true)
        l.desenhar(listOf(t(7f, -22f), t(24f, -22f), t(30f, 16f), t(6f, 16f)), sem + 1f, amp = 0.5f * tam, fechado = true)
        // ponte central
        l.desenhar(listOf(t(-7f, -10f), t(7f, -10f), t(6f, 4f), t(-6f, 4f)), sem + 2f, amp = 0.3f * tam, fechado = true)
        // lentes de baixo
        val c1 = t(-18f, 18f); val c2 = t(18f, 18f)
        f.desenhar(circulo(c1.first, c1.second, 8f * k, 5f * k, 14), sem + 3f, amp = 0.3f, fechado = true)
        f.desenhar(circulo(c2.first, c2.second, 8f * k, 5f * k, 14), sem + 4f, amp = 0.3f, fechado = true)
    }

    /** Par de chinelos de praia. */
    private fun chinelos(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        for ((dx, dy) in listOf(-14f to -4f, 14f to 4f)) {
            val sola = List(18) { i ->
                val a = (2.0 * PI * i / 18).toFloat()
                t(dx + 11f * cos(a), dy + 24f * sin(a))
            }
            l.desenhar(sola, sem + dx, amp = 0.5f * tam, fechado = true)
            // tiras em V
            l.desenhar(listOf(t(dx - 9f, dy + 2f), t(dx, dy - 13f), t(dx + 9f, dy + 2f)), sem + dx + 1f, amp = 0.3f * tam)
            val b = t(dx, dy - 13f)
            f.desenhar(circulo(b.first, b.second, 2.5f * k, 2.5f * k, 8), sem + dx + 2f, amp = 0.2f, fechado = true)
        }
    }

    /** Caneca quentinha de viagem com vapor. */
    private fun caneca(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-24f, -8f), t(16f, -8f), t(14f, 24f), t(8f, 28f), t(-16f, 28f), t(-22f, 24f)), sem, amp = 0.6f * tam, fechado = true)
        // alça lateral
        val a0 = t(16f, -2f); val a1 = t(31f, -2f); val a2 = t(31f, 18f); val a3 = t(15f, 18f)
        l.desenhar(curva(a0.first, a0.second, a1.first, a1.second, a2.first, a2.second, a3.first, a3.second, 10), sem + 1f, amp = 0.4f * tam)
        // vapor subindo
        for (vx in listOf(-10f, 2f)) {
            val v0 = t(vx, -14f); val v1 = t(vx - 5f, -21f); val v2 = t(vx + 5f, -26f); val v3 = t(vx, -33f)
            f.desenhar(curva(v0.first, v0.second, v1.first, v1.second, v2.first, v2.second, v3.first, v3.second, 8), sem + vx, amp = 0.3f * tam)
        }
    }

    /** Carrinho de viagem na estrada com bagageiro no teto. */
    private fun carrinho(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // carroceria arredondada
        val corpo = listOf(t(-36f, 14f), t(-36f, 2f), t(-24f, -2f), t(-14f, -18f), t(14f, -18f), t(24f, -2f), t(36f, 2f), t(36f, 14f))
        l.desenhar(corpo, sem, amp = 0.6f * tam, fechado = true)
        // janelas
        f.desenhar(listOf(t(-18f, -3f), t(-11f, -14f), t(-2f, -14f), t(-2f, -3f)), sem + 1f, amp = 0.3f * tam, fechado = true)
        f.desenhar(listOf(t(2f, -14f), t(11f, -14f), t(18f, -3f), t(2f, -3f)), sem + 2f, amp = 0.3f * tam, fechado = true)
        // malinha no teto
        l.desenhar(listOf(t(-12f, -18f), t(-12f, -27f), t(12f, -27f), t(12f, -18f)), sem + 3f, amp = 0.4f * tam, fechado = true)
        // rodas
        val r1 = t(-19f, 16f); val r2 = t(19f, 16f)
        l.desenhar(circulo(r1.first, r1.second, 8f * k, 8f * k, 14), sem + 4f, amp = 0.3f, fechado = true)
        l.desenhar(circulo(r2.first, r2.second, 8f * k, 8f * k, 14), sem + 5f, amp = 0.3f, fechado = true)
    }

    // ---------- 16 doodles de fotografia + 6 preenchimentos miúdos ----------

    private fun motivoFoto(l: Lapis, f: Lapis, tipo: Int, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        when (tipo) {
            0 -> camera(l, f, cx, cy, ang * 0.70f, tam, sem)
            1 -> diafragma(l, f, cx, cy, ang, tam, sem)
            2 -> roloFilme35(l, f, cx, cy, ang * 0.65f, tam, sem)
            3 -> lenteLateral(l, f, cx, cy, ang * 0.70f, tam, sem)
            4 -> tiraNegativo(l, f, cx, cy, ang * 0.60f, tam, sem)
            5 -> cameraInstantanea(l, f, cx, cy, ang * 0.65f, tam, sem)
            6 -> tripe(l, f, cx, cy, ang * 0.45f, tam, sem)
            7 -> flashExterno(l, f, cx, cy, ang * 0.65f, tam, sem)
            8 -> cartaoSd(l, f, cx, cy, ang * 0.75f, tam, sem)
            9 -> visorFoco(l, f, cx, cy, ang * 0.50f, tam, sem)
            10 -> fotoImpressa(l, f, cx, cy, ang * 0.75f, tam, sem)
            11 -> fotometro(l, f, cx, cy, ang * 0.65f, tam, sem)
            12 -> lupa(l, f, cx, cy, ang * 0.70f, tam, sem)
            13 -> soprador(l, f, cx, cy, ang * 0.70f, tam, sem)
            14 -> guardaChuvaEstudio(l, f, cx, cy, ang * 0.55f, tam, sem)
            else -> lenteFrontal(l, f, cx, cy, ang, tam, sem)
        }
    }

    private fun miudoFoto(f: Lapis, tipo: Int, cx: Float, cy: Float, r: Float, ang: Float, sem: Float) {
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa)) to (cy + (x * sa + y * ca))
        when (tipo) {
            0 -> f.desenhar(circulo(cx, cy, r * 0.85f, r * 0.82f, 12), sem, amp = 0.25f, fechado = true)
            1 -> { // brilho de flash de 4 pontas
                val d = r * 0.98f
                val pts = juntar(listOf(
                    curva(cx, cy - d, cx + d * 0.14f, cy - d * 0.14f, cx + d * 0.14f, cy - d * 0.14f, cx + d, cy, 4),
                    curva(cx + d, cy, cx + d * 0.14f, cy + d * 0.14f, cx + d * 0.14f, cy + d * 0.14f, cx, cy + d, 4),
                    curva(cx, cy + d, cx - d * 0.14f, cy + d * 0.14f, cx - d * 0.14f, cy + d * 0.14f, cx - d, cy, 4),
                    curva(cx - d, cy, cx - d * 0.14f, cy - d * 0.14f, cx - d * 0.14f, cy - d * 0.14f, cx, cy - d, 4),
                )).dropLast(1)
                f.desenhar(pts, sem, amp = 0.2f, fechado = true)
            }
            2 -> { // hexágono de bokeh / diafragma
                val pts = List(6) { i -> val a = ang + (i * PI / 3.0).toFloat(); (cx + r * 0.88f * cos(a)) to (cy + r * 0.88f * sin(a)) }
                f.desenhar(pts, sem, amp = 0.2f, fechado = true)
            }
            3 -> { // colchetes de foco [ ]
                val w = r * 0.82f; val h = r * 0.68f; val b = r * 0.36f
                f.desenhar(listOf(t(-w + b, -h), t(-w, -h), t(-w, h), t(-w + b, h)), sem, amp = 0.2f)
                f.desenhar(listOf(t(w - b, -h), t(w, -h), t(w, h), t(w - b, h)), sem + 1f, amp = 0.2f)
            }
            4 -> { // mini fotograma
                val w = r * 0.88f; val h = r * 0.64f
                f.desenhar(listOf(t(-w, -h), t(w, -h), t(w, h), t(-w, h)), sem, amp = 0.2f, fechado = true)
                f.linha(t(-w, -h * 0.45f).first, t(-w, -h * 0.45f).second, t(w, -h * 0.45f).first, t(w, -h * 0.45f).second, sem + 1f, amp = 0.12f)
            }
            else -> { // mira +
                val d = r * 0.72f
                f.linha(cx - d, cy, cx + d, cy, sem, amp = 0.2f)
                f.linha(cx, cy - d, cx, cy + d, sem + 1f, amp = 0.2f)
            }
        }
    }

    /** Diafragma com 6 lâminas formando a abertura hexagonal. */
    private fun diafragma(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val r = 32f * k
        val rIn = 12.5f * k
        l.desenhar(circulo(cx, cy, r, r, 28), sem, amp = 0.7f * tam, fechado = true)
        f.desenhar(circulo(cx, cy, r * 0.88f, r * 0.88f, 24), sem + 1f, amp = 0.4f * tam, fechado = true)
        for (i in 0 until 6) {
            val a0 = ang + (i * PI / 3.0).toFloat()
            val a1 = a0 + 0.92f
            val x0 = cx + rIn * cos(a0); val y0 = cy + rIn * sin(a0)
            val x1 = cx + r * 0.88f * cos(a1); val y1 = cy + r * 0.88f * sin(a1)
            l.linha(x0, y0, x1, y1, sem + 2f + i * 0.5f, amp = 0.35f * tam, esp = l.espessura * 0.88f)
        }
    }

    /** Rolo de filme 35 mm com lingueta saindo do cilindro. */
    private fun roloFilme35(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // cilindro do filme
        l.desenhar(listOf(t(-32f, -20f), t(-2f, -20f), t(-2f, 26f), t(-32f, 26f)), sem, amp = 0.6f * tam, fechado = true)
        // tampas superior e inferior + pino
        l.desenhar(listOf(t(-35f, -20f), t(1f, -20f), t(1f, -25f), t(-35f, -25f)), sem + 1f, amp = 0.35f * tam, fechado = true)
        l.desenhar(listOf(t(-24f, -25f), t(-10f, -25f), t(-10f, -33f), t(-24f, -33f)), sem + 2f, amp = 0.3f * tam, fechado = true)
        l.desenhar(listOf(t(-35f, 26f), t(1f, 26f), t(1f, 30f), t(-35f, 30f)), sem + 3f, amp = 0.35f * tam, fechado = true)
        // faixa vertical no rótulo
        f.desenhar(listOf(t(-25f, -12f), t(-9f, -12f), t(-9f, 18f), t(-25f, 18f)), sem + 4f, amp = 0.3f * tam, fechado = true)
        // película saindo para a direita com recorte na ponta
        l.desenhar(listOf(t(-2f, -14f), t(34f, -14f), t(34f, 4f), t(22f, 4f), t(18f, 18f), t(-2f, 18f)), sem + 5f, amp = 0.5f * tam, fechado = true)
        // furinhos na película
        for (px in listOf(5f, 14f, 23f)) {
            f.desenhar(listOf(t(px, -11f), t(px + 4.5f, -11f), t(px + 4.5f, -7.5f), t(px, -7.5f)), sem + px, amp = 0.15f, fechado = true)
            if (px < 18f) f.desenhar(listOf(t(px, 11.5f), t(px + 4.5f, 11.5f), t(px + 4.5f, 15f), t(px, 15f)), sem + px + 1f, amp = 0.15f, fechado = true)
        }
    }

    /** Lente objetiva vista de lado, com anéis de foco e elemento frontal curvo. */
    private fun lenteLateral(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // baioneta + corpo escalonado
        l.desenhar(listOf(t(-34f, -16f), t(-24f, -16f), t(-24f, 16f), t(-34f, 16f)), sem, amp = 0.4f * tam, fechado = true)
        l.desenhar(listOf(t(-24f, -21f), t(26f, -24f), t(26f, 24f), t(-24f, 21f)), sem + 1f, amp = 0.6f * tam, fechado = true)
        // elemento de vidro frontal curvo
        val v0 = t(26f, -22f); val v1 = t(36f, -12f); val v2 = t(36f, 12f); val v3 = t(26f, 22f)
        l.desenhar(curva(v0.first, v0.second, v1.first, v1.second, v2.first, v2.second, v3.first, v3.second, 10), sem + 2f, amp = 0.4f * tam)
        // divisões dos anéis de foco e zoom
        for (ax in listOf(-12f, 2f, 14f)) {
            val a = t(ax, -22f); val b = t(ax, 22f)
            l.linha(a.first, a.second, b.first, b.second, sem + ax, amp = 0.25f * tam, esp = l.espessura * 0.85f)
        }
        // serrilhado do anel de foco
        for (ry in listOf(-15f, -7f, 1f, 9f, 16f)) {
            val a = t(-9f, ry); val b = t(-1f, ry)
            f.linha(a.first, a.second, b.first, b.second, sem + ry, amp = 0.2f)
        }
    }

    /** Tira curva de filme com 3 fotogramas e perfurações laterais. */
    private fun tiraNegativo(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-36f, -20f), t(36f, -20f), t(36f, 20f), t(-36f, 20f)), sem, amp = 0.6f * tam, fechado = true)
        // trilhas das perfurações
        f.linha(t(-36f, -12f).first, t(-36f, -12f).second, t(36f, -12f).first, t(36f, -12f).second, sem + 1f, amp = 0.3f)
        f.linha(t(-36f, 12f).first, t(-36f, 12f).second, t(36f, 12f).first, t(36f, 12f).second, sem + 2f, amp = 0.3f)
        // 3 quadros internos
        for (fx in listOf(-32f, -10f, 12f)) {
            l.desenhar(listOf(t(fx, -9f), t(fx + 19f, -9f), t(fx + 19f, 9f), t(fx, 9f)), sem + fx, amp = 0.3f * tam, fechado = true, esp = l.espessura * 0.82f)
        }
        for (i in 0 until 6) {
            val px = -31f + i * 11.5f
            f.linha(t(px, -17f).first, t(px, -17f).second, t(px + 4f, -17f).first, t(px + 4f, -17f).second, sem + i, amp = 0.15f)
            f.linha(t(px, 17f).first, t(px, 17f).second, t(px + 4f, 17f).first, t(px + 4f, 17f).second, sem + i + 6f, amp = 0.15f)
        }
    }

    /** Câmera instantânea genérica com a foto saindo pela frente. */
    private fun cameraInstantanea(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-30f, -26f), t(30f, -26f), t(33f, -20f), t(33f, 14f), t(28f, 18f), t(-28f, 18f), t(-33f, 14f), t(-33f, -20f)), sem, amp = 0.6f * tam, fechado = true)
        val cl = t(0f, -5f)
        l.desenhar(circulo(cl.first, cl.second, 12.5f * k, 12.5f * k, 20), sem + 1f, amp = 0.45f * tam, fechado = true)
        f.desenhar(circulo(cl.first, cl.second, 6.5f * k, 6.5f * k, 14), sem + 2f, amp = 0.25f * tam, fechado = true)
        // flash e visor no canto
        l.desenhar(listOf(t(15f, -21f), t(26f, -21f), t(26f, -13f), t(15f, -13f)), sem + 3f, amp = 0.25f * tam, fechado = true)
        val bt = t(-21f, -16f)
        l.desenhar(circulo(bt.first, bt.second, 3.8f * k, 3.8f * k, 10), sem + 4f, amp = 0.2f, fechado = true)
        // foto saindo por baixo
        l.desenhar(listOf(t(-22f, 18f), t(22f, 18f), t(20f, 34f), t(-20f, 34f)), sem + 5f, amp = 0.4f * tam, fechado = true)
        f.linha(t(-15f, 25f).first, t(-15f, 25f).second, t(15f, 25f).first, t(15f, 25f).second, sem + 6f, amp = 0.2f)
    }

    /** Tripé fotográfico com cabeça e três pernas telescópicas. */
    private fun tripe(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // prato + cabeça
        l.desenhar(listOf(t(-14f, -33f), t(14f, -33f), t(14f, -26f), t(-14f, -26f)), sem, amp = 0.4f * tam, fechado = true)
        l.desenhar(listOf(t(-9f, -26f), t(9f, -26f), t(7f, -14f), t(-7f, -14f)), sem + 1f, amp = 0.4f * tam, fechado = true)
        // alavanca lateral
        l.linha(t(9f, -22f).first, t(9f, -22f).second, t(26f, -28f).first, t(26f, -28f).second, sem + 2f, amp = 0.3f * tam)
        // três pernas
        l.linha(t(-4f, -14f).first, t(-4f, -14f).second, t(-28f, 34f).first, t(-28f, 34f).second, sem + 3f, amp = 0.5f * tam)
        l.linha(t(0f, -14f).first, t(0f, -14f).second, t(0f, 36f).first, t(0f, 36f).second, sem + 4f, amp = 0.5f * tam)
        l.linha(t(4f, -14f).first, t(4f, -14f).second, t(28f, 34f).first, t(28f, 34f).second, sem + 5f, amp = 0.5f * tam)
        // travas no meio das pernas
        f.linha(t(-18f, 10f).first, t(-18f, 10f).second, t(18f, 10f).first, t(18f, 10f).second, sem + 6f, amp = 0.3f)
    }

    /** Flash externo articulado com difusor e sapata. */
    private fun flashExterno(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // cabeça do flash
        l.desenhar(listOf(t(-24f, -28f), t(24f, -28f), t(24f, -8f), t(-24f, -8f)), sem, amp = 0.5f * tam, fechado = true)
        // grade fresnel interna
        for (gx in listOf(-12f, 0f, 12f)) f.linha(t(gx, -26f).first, t(gx, -26f).second, t(gx, -10f).first, t(gx, -10f).second, sem + gx, amp = 0.2f)
        f.linha(t(-22f, -18f).first, t(-22f, -18f).second, t(22f, -18f).first, t(22f, -18f).second, sem + 2f, amp = 0.2f)
        // pescoço e sapata
        l.desenhar(listOf(t(-11f, -8f), t(11f, -8f), t(9f, 22f), t(-9f, 22f)), sem + 3f, amp = 0.5f * tam, fechado = true)
        l.desenhar(listOf(t(-15f, 22f), t(15f, 22f), t(15f, 30f), t(-15f, 30f)), sem + 4f, amp = 0.35f * tam, fechado = true)
        // raiozinho de luz em cima
        f.linha(t(0f, -32f).first, t(0f, -32f).second, t(0f, -38f).first, t(0f, -38f).second, sem + 5f, amp = 0.2f)
        f.linha(t(-14f, -32f).first, t(-14f, -32f).second, t(-20f, -37f).first, t(-20f, -37f).second, sem + 6f, amp = 0.2f)
        f.linha(t(14f, -32f).first, t(14f, -32f).second, t(20f, -37f).first, t(20f, -37f).second, sem + 7f, amp = 0.2f)
    }

    /** Cartão de memória SD com chanfro no canto e contatos. */
    private fun cartaoSd(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-24f, -32f), t(12f, -32f), t(24f, -20f), t(24f, 32f), t(-24f, 32f)), sem, amp = 0.55f * tam, fechado = true)
        // contatos no topo
        for (i in 0 until 5) {
            val px = -17f + i * 7.5f
            f.linha(t(px, -27f).first, t(px, -27f).second, t(px, -17f).first, t(px, -17f).second, sem + i, amp = 0.2f)
        }
        // etiqueta
        l.desenhar(listOf(t(-17f, -8f), t(17f, -8f), t(17f, 24f), t(-17f, 24f)), sem + 6f, amp = 0.4f * tam, fechado = true, esp = l.espessura * 0.85f)
        f.linha(t(-11f, 3f).first, t(-11f, 3f).second, t(11f, 3f).first, t(11f, 3f).second, sem + 7f, amp = 0.25f)
        f.linha(t(-11f, 12f).first, t(-11f, 12f).second, t(4f, 12f).first, t(4f, 12f).second, sem + 8f, amp = 0.25f)
    }

    /** Visor de foco com cantos em L, círculo central e régua de exposição. */
    private fun visorFoco(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val w = 34f; val h = 24f; val c = 11f
        l.desenhar(listOf(t(-w, -h + c), t(-w, -h), t(-w + c, -h)), sem, amp = 0.4f * tam)
        l.desenhar(listOf(t(w - c, -h), t(w, -h), t(w, -h + c)), sem + 1f, amp = 0.4f * tam)
        l.desenhar(listOf(t(w, h - c), t(w, h), t(w - c, h)), sem + 2f, amp = 0.4f * tam)
        l.desenhar(listOf(t(-w + c, h), t(-w, h), t(-w, h - c)), sem + 3f, amp = 0.4f * tam)
        l.desenhar(circulo(cx, cy, 11f * k, 11f * k, 18), sem + 4f, amp = 0.4f * tam, fechado = true)
        f.linha(t(-6f, 0f).first, t(-6f, 0f).second, t(6f, 0f).first, t(6f, 0f).second, sem + 5f, amp = 0.2f)
        f.linha(t(0f, -6f).first, t(0f, -6f).second, t(0f, 6f).first, t(0f, 6f).second, sem + 6f, amp = 0.2f)
        // régua de exposição embaixo
        for (i in -3..3) {
            val rx = i * 7.5f; val rh = if (i == 0) 5f else 3f
            f.linha(t(rx, 31f - rh).first, t(rx, 31f - rh).second, t(rx, 31f).first, t(rx, 31f).second, sem + i + 10f, amp = 0.15f)
        }
    }

    /** Foto impressa com moldura larga embaixo e montanha dentro. */
    private fun fotoImpressa(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-27f, -33f), t(27f, -33f), t(27f, 33f), t(-27f, 33f)), sem, amp = 0.6f * tam, fechado = true)
        l.desenhar(listOf(t(-21f, -27f), t(21f, -27f), t(21f, 15f), t(-21f, 15f)), sem + 1f, amp = 0.45f * tam, fechado = true, esp = l.espessura * 0.85f)
        // paisagem simples dentro
        l.desenhar(listOf(t(-19f, 13f), t(-6f, -5f), t(4f, 6f), t(12f, -2f), t(19f, 13f)), sem + 2f, amp = 0.35f * tam, esp = l.espessura * 0.8f)
        val sc = t(10f, -15f)
        f.desenhar(circulo(sc.first, sc.second, 4.5f * k, 4.5f * k, 12), sem + 3f, amp = 0.2f, fechado = true)
        // rabisco de legenda embaixo
        f.linha(t(-14f, 24f).first, t(-14f, 24f).second, t(14f, 24f).first, t(14f, 24f).second, sem + 4f, amp = 0.3f)
    }

    /** Fotômetro portátil com cúpula difusora no topo e mostrador analógico. */
    private fun fotometro(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-20f, -20f), t(20f, -20f), t(22f, 30f), t(-22f, 30f)), sem, amp = 0.55f * tam, fechado = true)
        // cúpula branca de medição no topo
        val dome = List(13) { i -> val a = (-PI + PI * i / 12.0).toFloat(); t(12f * cos(a), -20f + 12f * sin(a)) }
        l.desenhar(dome, sem + 1f, amp = 0.4f * tam)
        // mostrador circular
        val mc = t(0f, 4f)
        l.desenhar(circulo(mc.first, mc.second, 13f * k, 13f * k, 20), sem + 2f, amp = 0.4f * tam, fechado = true)
        f.linha(mc.first, mc.second, t(7f, -4f).first, t(7f, -4f).second, sem + 3f, amp = 0.2f)
        // risquinhos embaixo
        f.linha(t(-12f, 23f).first, t(-12f, 23f).second, t(12f, 23f).first, t(12f, 23f).second, sem + 4f, amp = 0.2f)
    }

    /** Lupa de mesa de luz / inspeção de negativos. */
    private fun lupa(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val cc = t(-8f, -8f)
        l.desenhar(circulo(cc.first, cc.second, 20f * k, 20f * k, 24), sem, amp = 0.6f * tam, fechado = true)
        f.desenhar(circulo(cc.first, cc.second, 14.5f * k, 14.5f * k, 18), sem + 1f, amp = 0.35f * tam, fechado = true)
        // reflexo na lente
        f.desenhar(arco(cc.first, cc.second, 10f * k, 10f * k, ang - 2.4f, ang - 1.3f, 8), sem + 2f, amp = 0.25f * tam)
        // cabo
        l.desenhar(listOf(t(5f, 9f), t(11f, 3f), t(33f, 25f), t(27f, 31f)), sem + 3f, amp = 0.5f * tam, fechado = true)
    }

    /** Pera sopradora de limpeza de lente com jato de ar. */
    private fun soprador(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // bulbo oval
        val bulbo = List(22) { i ->
            val a = (2.0 * PI * i / 22.0).toFloat()
            t(-8f + 22f * cos(a), 4f + 17f * sin(a))
        }
        l.desenhar(bulbo, sem, amp = 0.6f * tam, fechado = true)
        // bico fino apontando para a direita
        l.desenhar(listOf(t(13f, -1f), t(34f, -4f), t(34f, 4f), t(13f, 7f)), sem + 1f, amp = 0.4f * tam, fechado = true)
        // jatos de ar
        f.linha(t(38f, -5f).first, t(38f, -5f).second, t(44f, -9f).first, t(44f, -9f).second, sem + 2f, amp = 0.2f)
        f.linha(t(38f, 0f).first, t(38f, 0f).second, t(45f, 0f).first, t(45f, 0f).second, sem + 3f, amp = 0.2f)
        f.linha(t(38f, 5f).first, t(38f, 5f).second, t(44f, 9f).first, t(44f, 9f).second, sem + 4f, amp = 0.2f)
    }

    /** Guarda-chuva / refletor de estúdio no suporte. */
    private fun guardaChuvaEstudio(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // copa curva do guarda-chuva
        val p0 = t(-32f, -4f); val p1 = t(-18f, -34f); val p2 = t(18f, -34f); val p3 = t(32f, -4f)
        l.desenhar(curva(p0.first, p0.second, p1.first, p1.second, p2.first, p2.second, p3.first, p3.second, 14), sem, amp = 0.6f * tam)
        l.linha(p0.first, p0.second, p3.first, p3.second, sem + 1f, amp = 0.4f * tam)
        // gomos internos
        f.desenhar(curva(t(0f, -26f).first, t(0f, -26f).second, t(-10f, -18f).first, t(-10f, -18f).second, t(-12f, -10f).first, t(-12f, -10f).second, t(-12f, -4f).first, t(-12f, -4f).second, 8), sem + 2f, amp = 0.3f * tam)
        f.desenhar(curva(t(0f, -26f).first, t(0f, -26f).second, t(10f, -18f).first, t(10f, -18f).second, t(12f, -10f).first, t(12f, -10f).second, t(12f, -4f).first, t(12f, -4f).second, 8), sem + 3f, amp = 0.3f * tam)
        // haste + base
        l.linha(t(0f, -30f).first, t(0f, -30f).second, t(0f, 32f).first, t(0f, 32f).second, sem + 4f, amp = 0.4f * tam)
        l.linha(t(-16f, 32f).first, t(-16f, 32f).second, t(16f, 32f).first, t(16f, 32f).second, sem + 5f, amp = 0.3f * tam)
    }

    /** Lente grande-angular vista de frente, com anéis concêntricos e brilho no vidro. */
    private fun lenteFrontal(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        l.desenhar(circulo(cx, cy, 32f * k, 32f * k, 28), sem, amp = 0.7f * tam, fechado = true)
        f.desenhar(circulo(cx, cy, 24f * k, 24f * k, 22), sem + 1f, amp = 0.45f * tam, fechado = true)
        l.desenhar(circulo(cx, cy, 16f * k, 16f * k, 20), sem + 2f, amp = 0.45f * tam, fechado = true)
        f.desenhar(circulo(cx, cy, 7f * k, 7f * k, 14), sem + 3f, amp = 0.25f * tam, fechado = true)
        // arco de reflexo no vidro
        f.desenhar(arco(cx, cy, 11.5f * k, 11.5f * k, ang - 2.3f, ang - 1.1f, 8), sem + 4f, amp = 0.25f * tam)
        // marquinhas no anel externo
        for (i in 0 until 8) {
            val a = ang + (i * PI / 4.0).toFloat()
            f.linha(cx + 26f * k * cos(a), cy + 26f * k * sin(a), cx + 30.5f * k * cos(a), cy + 30.5f * k * sin(a), sem + 5f + i, amp = 0.15f)
        }
    }

    // ---------- 16 doodles de cinema + 6 preenchimentos miúdos ----------

    private fun motivoCinema(l: Lapis, f: Lapis, tipo: Int, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        when (tipo) {
            0 -> claquete(l, f, cx, cy, ang * 0.65f, tam, sem)
            1 -> bobinaCinema(l, f, cx, cy, ang, tam, sem)
            2 -> ingresso(l, f, cx, cy, ang * 0.75f, tam, sem)
            3 -> filmadora(l, f, cx, cy, ang * 0.55f, tam, sem)
            4 -> projetor(l, f, cx, cy, ang * 0.50f, tam, sem)
            5 -> pipoca(l, f, cx, cy, ang * 0.55f, tam, sem)
            6 -> cadeiraDiretor(l, f, cx, cy, ang * 0.45f, tam, sem)
            7 -> megafone(l, f, cx, cy, ang * 0.65f, tam, sem)
            8 -> holofote(l, f, cx, cy, ang * 0.60f, tam, sem)
            9 -> microfoneBoom(l, f, cx, cy, ang * 0.65f, tam, sem)
            10 -> peliculaOndulada(l, f, cx, cy, ang * 0.55f, tam, sem)
            11 -> telaCortinas(l, f, cx, cy, ang * 0.50f, tam, sem)
            12 -> oculos3d(l, f, cx, cy, ang * 0.70f, tam, sem)
            13 -> fitaVhs(l, f, cx, cy, ang * 0.70f, tam, sem)
            14 -> botaoPlay(l, f, cx, cy, ang * 0.60f, tam, sem)
            else -> estrelaFestival(l, f, cx, cy, ang * 0.70f, tam, sem)
        }
    }

    private fun miudoCinema(f: Lapis, tipo: Int, cx: Float, cy: Float, r: Float, ang: Float, sem: Float) {
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa)) to (cy + (x * sa + y * ca))
        when (tipo) {
            0 -> f.desenhar(circulo(cx, cy, r * 0.85f, r * 0.82f, 12), sem, amp = 0.25f, fechado = true)
            1 -> { // estrelinha de 5 pontas
                val pts = List(10) { i ->
                    val a = ang + (i * PI / 5.0).toFloat()
                    val rad = if (i % 2 == 0) r * 0.95f else r * 0.42f
                    (cx + rad * cos(a)) to (cy + rad * sin(a))
                }
                f.desenhar(pts, sem, amp = 0.25f, fechado = true)
            }
            2 -> { // brilho de 4 pontas (holofote)
                val d = r * 0.96f
                val pts = juntar(listOf(
                    curva(cx, cy - d, cx + d * 0.14f, cy - d * 0.14f, cx + d * 0.14f, cy - d * 0.14f, cx + d, cy, 4),
                    curva(cx + d, cy, cx + d * 0.14f, cy + d * 0.14f, cx + d * 0.14f, cy + d * 0.14f, cx, cy + d, 4),
                    curva(cx, cy + d, cx - d * 0.14f, cy + d * 0.14f, cx - d * 0.14f, cy + d * 0.14f, cx - d, cy, 4),
                    curva(cx - d, cy, cx - d * 0.14f, cy - d * 0.14f, cx - d * 0.14f, cy - d * 0.14f, cx, cy - d, 4),
                )).dropLast(1)
                f.desenhar(pts, sem, amp = 0.2f, fechado = true)
            }
            3 -> { // mini triângulo play
                f.desenhar(listOf(t(-r * 0.55f, -r * 0.72f), t(r * 0.85f, 0f), t(-r * 0.55f, r * 0.72f)), sem, amp = 0.2f, fechado = true)
            }
            4 -> { // mini quadradinho de filme
                val w = r * 0.84f; val h = r * 0.64f
                f.desenhar(listOf(t(-w, -h), t(w, -h), t(w, h), t(-w, h)), sem, amp = 0.2f, fechado = true)
            }
            else -> { // mini arco de onda sonora
                f.desenhar(arco(cx, cy, r * 0.75f, r * 0.75f, ang - 0.8f, ang + 0.8f, 6), sem, amp = 0.2f)
            }
        }
    }

    /** Claquete aberta com listras diagonais no topo e linhas de cena embaixo. */
    private fun claquete(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // corpo retangular
        l.desenhar(listOf(t(-32f, -6f), t(32f, -6f), t(32f, 30f), t(-32f, 30f)), sem, amp = 0.65f * tam, fechado = true)
        // barra fixa listrada no topo do corpo
        f.linha(t(-32f, 3f).first, t(-32f, 3f).second, t(32f, 3f).first, t(32f, 3f).second, sem + 1f, amp = 0.3f)
        for (sx in listOf(-22f, -8f, 6f, 20f)) {
            f.linha(t(sx, -6f).first, t(sx, -6f).second, t(sx + 6f, 3f).first, t(sx + 6f, 3f).second, sem + sx, amp = 0.2f)
        }
        // barra superior articulada levemente levantada
        val bAng = -0.26f; val bc = cos(bAng); val bs = sin(bAng)
        fun tb(x: Float, y: Float) = t(-32f + x * bc - y * bs, -6f + x * bs + y * bc)
        l.desenhar(listOf(tb(0f, -10f), tb(64f, -10f), tb(64f, 0f), tb(0f, 0f)), sem + 2f, amp = 0.5f * tam, fechado = true)
        for (sx in listOf(10f, 24f, 38f, 52f)) {
            f.linha(tb(sx, -10f).first, tb(sx, -10f).second, tb(sx - 5f, 0f).first, tb(sx - 5f, 0f).second, sem + sx + 10f, amp = 0.2f)
        }
        // linhas de texto na lousa
        f.linha(t(-24f, 13f).first, t(-24f, 13f).second, t(24f, 13f).first, t(24f, 13f).second, sem + 3f, amp = 0.25f)
        f.linha(t(-24f, 22f).first, t(-24f, 22f).second, t(24f, 22f).first, t(24f, 22f).second, sem + 4f, amp = 0.25f)
        f.linha(t(-4f, 13f).first, t(-4f, 13f).second, t(-4f, 22f).first, t(-4f, 22f).second, sem + 5f, amp = 0.2f)
    }

    /** Bobina / rolo de filme de cinema com 5 furos e ponta solta da película. */
    private fun bobinaCinema(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val r = 30f * k
        l.desenhar(circulo(cx, cy, r, r, 28), sem, amp = 0.7f * tam, fechado = true)
        f.desenhar(circulo(cx, cy, r * 0.86f, r * 0.86f, 24), sem + 1f, amp = 0.4f * tam, fechado = true)
        l.desenhar(circulo(cx, cy, 6.5f * k, 6.5f * k, 14), sem + 2f, amp = 0.3f * tam, fechado = true)
        // 5 círculos recortados na bobina
        for (i in 0 until 5) {
            val a = ang + (i * 2.0 * PI / 5.0).toFloat()
            val hx = cx + 17f * k * cos(a); val hy = cy + 17f * k * sin(a)
            l.desenhar(circulo(hx, hy, 5.8f * k, 5.8f * k, 12), sem + 3f + i, amp = 0.25f * tam, fechado = true, esp = l.espessura * 0.85f)
        }
        // pontinha da fita saindo por baixo
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val p0 = t(8f, 29f); val p1 = t(22f, 34f); val p2 = t(30f, 26f); val p3 = t(38f, 31f)
        l.desenhar(curva(p0.first, p0.second, p1.first, p1.second, p2.first, p2.second, p3.first, p3.second, 10), sem + 9f, amp = 0.4f * tam)
    }

    /** Ingresso de cinema com recortes laterais, linha picotada e estrelinha. */
    private fun ingresso(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // contorno com reentrâncias nas duas pontas
        val cont = listOf(
            t(-36f, -20f), t(36f, -20f), t(36f, -7f), t(30f, -4f), t(30f, 4f), t(36f, 7f), t(36f, 20f),
            t(-36f, 20f), t(-36f, 7f), t(-30f, 4f), t(-30f, -4f), t(-36f, -7f),
        )
        l.desenhar(cont, sem, amp = 0.6f * tam, fechado = true)
        // linha picotada do canhoto
        f.tracejado(listOf(t(14f, -18f), t(14f, 18f)), 4.5f * k, 4.5f * k, sem + 1f)
        // moldurinha interna
        f.desenhar(listOf(t(-24f, -13f), t(8f, -13f), t(8f, 13f), t(-24f, 13f)), sem + 2f, amp = 0.3f * tam, fechado = true)
        // estrelinha no meio
        val sc = t(-8f, 0f)
        val est = List(10) { i ->
            val a = ang + (i * PI / 5.0 - PI / 2.0).toFloat()
            val rad = (if (i % 2 == 0) 8.5f else 3.8f) * k
            (sc.first + rad * cos(a)) to (sc.second + rad * sin(a))
        }
        l.desenhar(est, sem + 3f, amp = 0.2f * tam, fechado = true, esp = l.espessura * 0.8f)
    }

    /** Câmera de vídeo / filmadora de cinema com duas bobinas em cima e para-sol. */
    private fun filmadora(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // duas bobinas no topo
        val b1 = t(-16f, -20f); val b2 = t(6f, -22f)
        l.desenhar(circulo(b1.first, b1.second, 11.5f * k, 11.5f * k, 18), sem, amp = 0.45f * tam, fechado = true)
        l.desenhar(circulo(b2.first, b2.second, 13.5f * k, 13.5f * k, 20), sem + 1f, amp = 0.45f * tam, fechado = true)
        f.desenhar(circulo(b1.first, b1.second, 3.8f * k, 3.8f * k, 10), sem + 2f, amp = 0.2f, fechado = true)
        f.desenhar(circulo(b2.first, b2.second, 4.2f * k, 4.2f * k, 10), sem + 3f, amp = 0.2f, fechado = true)
        // corpo da filmadora
        l.desenhar(listOf(t(-26f, -8f), t(18f, -8f), t(18f, 22f), t(-26f, 22f)), sem + 4f, amp = 0.6f * tam, fechado = true)
        // lente / matte box à direita
        l.desenhar(listOf(t(18f, 0f), t(37f, -9f), t(37f, 21f), t(18f, 12f)), sem + 5f, amp = 0.45f * tam, fechado = true)
        // visor ocular à esquerda e detalhe lateral
        l.desenhar(listOf(t(-26f, 2f), t(-35f, -1f), t(-35f, 11f), t(-26f, 8f)), sem + 6f, amp = 0.35f * tam, fechado = true)
        f.desenhar(listOf(t(-18f, 0f), t(8f, 0f), t(8f, 14f), t(-18f, 14f)), sem + 7f, amp = 0.3f * tam, fechado = true)
    }

    /** Projetor de cinema com feixe de luz tracejado. */
    private fun projetor(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        val r1 = t(-22f, -18f); val r2 = t(-2f, -20f)
        l.desenhar(circulo(r1.first, r1.second, 10f * k, 10f * k, 16), sem, amp = 0.4f * tam, fechado = true)
        l.desenhar(circulo(r2.first, r2.second, 11.5f * k, 11.5f * k, 16), sem + 1f, amp = 0.4f * tam, fechado = true)
        l.desenhar(listOf(t(-28f, -7f), t(8f, -7f), t(8f, 17f), t(-28f, 17f)), sem + 2f, amp = 0.55f * tam, fechado = true)
        l.desenhar(listOf(t(8f, -1f), t(16f, -4f), t(16f, 14f), t(8f, 11f)), sem + 3f, amp = 0.35f * tam, fechado = true)
        // pé
        l.linha(t(-22f, 17f).first, t(-22f, 17f).second, t(-28f, 29f).first, t(-28f, 29f).second, sem + 4f, amp = 0.3f * tam)
        l.linha(t(2f, 17f).first, t(2f, 17f).second, t(8f, 29f).first, t(8f, 29f).second, sem + 5f, amp = 0.3f * tam)
        // feixe de luz
        f.tracejado(listOf(t(19f, -3f), t(40f, -18f)), 5.5f * k, 4.5f * k, sem + 6f)
        f.tracejado(listOf(t(19f, 5f), t(42f, 5f)), 5.5f * k, 4.5f * k, sem + 7f)
        f.tracejado(listOf(t(19f, 13f), t(40f, 28f)), 5.5f * k, 4.5f * k, sem + 8f)
    }

    /** Balde listrado de pipoca transbordando no topo. */
    private fun pipoca(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // balde cônico
        l.desenhar(listOf(t(-26f, -8f), t(26f, -8f), t(19f, 32f), t(-19f, 32f)), sem, amp = 0.6f * tam, fechado = true)
        // listras verticais
        for (i in -1..1) {
            val xt = i * 11f; val xb = i * 8.5f
            f.linha(t(xt, -8f).first, t(xt, -8f).second, t(xb, 32f).first, t(xb, 32f).second, sem + i + 5f, amp = 0.3f)
        }
        // nuvenzinhas de pipoca no topo
        for ((px, py, rad) in listOf(Triple(-16f, -14f, 8.5f), Triple(-4f, -21f, 9.5f), Triple(9f, -20f, 9f), Triple(18f, -13f, 8f), Triple(2f, -12f, 7.5f))) {
            val c = t(px, py)
            l.desenhar(circulo(c.first, c.second, rad * k, rad * 0.88f * k, 14), sem + px, amp = 0.4f * tam, fechado = true, esp = l.espessura * 0.88f)
        }
    }

    /** Cadeira de diretor com pernas cruzadas em X e encosto de lona. */
    private fun cadeiraDiretor(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // encosto
        l.desenhar(listOf(t(-24f, -32f), t(24f, -32f), t(24f, -14f), t(-24f, -14f)), sem, amp = 0.5f * tam, fechado = true)
        // montantes do encosto até o assento
        l.linha(t(-24f, -34f).first, t(-24f, -34f).second, t(-24f, 4f).first, t(-24f, 4f).second, sem + 1f, amp = 0.4f * tam)
        l.linha(t(24f, -34f).first, t(24f, -34f).second, t(24f, 4f).first, t(24f, 4f).second, sem + 2f, amp = 0.4f * tam)
        // braços e assento
        l.linha(t(-29f, -6f).first, t(-29f, -6f).second, t(-16f, -6f).first, t(-16f, -6f).second, sem + 3f, amp = 0.3f)
        l.linha(t(16f, -6f).first, t(16f, -6f).second, t(29f, -6f).first, t(29f, -6f).second, sem + 4f, amp = 0.3f)
        l.desenhar(listOf(t(-26f, 4f), t(26f, 4f), t(26f, 11f), t(-26f, 11f)), sem + 5f, amp = 0.45f * tam, fechado = true)
        // pernas cruzadas em X
        l.linha(t(-23f, 11f).first, t(-23f, 11f).second, t(23f, 35f).first, t(23f, 35f).second, sem + 6f, amp = 0.5f * tam)
        l.linha(t(23f, 11f).first, t(23f, 11f).second, t(-23f, 35f).first, t(-23f, 35f).second, sem + 7f, amp = 0.5f * tam)
        f.linha(t(-16f, 26f).first, t(-16f, 26f).second, t(16f, 26f).first, t(16f, 26f).second, sem + 8f, amp = 0.25f)
    }

    /** Megafone de diretor com ondas sonoras saindo pela boca. */
    private fun megafone(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // cone
        l.desenhar(listOf(t(-32f, -8f), t(22f, -26f), t(22f, 22f), t(-32f, 6f)), sem, amp = 0.6f * tam, fechado = true)
        // alça de segurar
        l.desenhar(listOf(t(-22f, 7f), t(-12f, 9f), t(-16f, 28f), t(-26f, 26f)), sem + 1f, amp = 0.4f * tam, fechado = true)
        // anel interno
        f.linha(t(-16f, -12f).first, t(-16f, -12f).second, t(-16f, 10f).first, t(-16f, 10f).second, sem + 2f, amp = 0.25f)
        // ondas sonoras
        val oc = t(22f, -2f)
        f.desenhar(arco(oc.first, oc.second, 11f * k, 13f * k, ang - 0.7f, ang + 0.7f, 8), sem + 3f, amp = 0.25f * tam)
        f.desenhar(arco(oc.first, oc.second, 19f * k, 21f * k, ang - 0.75f, ang + 0.75f, 10), sem + 4f, amp = 0.25f * tam)
    }

    /** Holofote de estúdio com abas (bandeiras) e feixe de luz. */
    private fun holofote(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // corpo cilíndrico
        l.desenhar(listOf(t(-26f, -16f), t(10f, -16f), t(10f, 16f), t(-26f, 16f)), sem, amp = 0.55f * tam, fechado = true)
        // abas abertas na frente
        l.desenhar(listOf(t(10f, -16f), t(26f, -28f), t(29f, -18f), t(10f, -10f)), sem + 1f, amp = 0.4f * tam, fechado = true)
        l.desenhar(listOf(t(10f, 16f), t(26f, 28f), t(29f, 18f), t(10f, 10f)), sem + 2f, amp = 0.4f * tam, fechado = true)
        // suporte em U + haste
        l.desenhar(listOf(t(-8f, 16f), t(-8f, 27f), t(-18f, 34f), t(2f, 34f), t(-8f, 27f)), sem + 3f, amp = 0.35f * tam)
        // ranhuras de ventilação e raios
        for (vy in listOf(-8f, 0f, 8f)) f.linha(t(-20f, vy).first, t(-20f, vy).second, t(-6f, vy).first, t(-6f, vy).second, sem + vy, amp = 0.2f)
        f.linha(t(22f, -6f).first, t(22f, -6f).second, t(38f, -12f).first, t(38f, -12f).second, sem + 5f, amp = 0.2f)
        f.linha(t(22f, 0f).first, t(22f, 0f).second, t(40f, 0f).first, t(40f, 0f).second, sem + 6f, amp = 0.2f)
        f.linha(t(22f, 6f).first, t(22f, 6f).second, t(38f, 12f).first, t(38f, 12f).second, sem + 7f, amp = 0.2f)
    }

    /** Microfone clássico de estúdio / som direto. */
    private fun microfoneBoom(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // cápsula arredondada
        val cap = juntar(listOf(
            List(10) { i -> val a = (-PI + PI * i / 9.0).toFloat(); t(13f * cos(a), -16f + 13f * sin(a)) },
            List(10) { i -> val a = (PI * i / 9.0).toFloat(); t(13f * cos(a), 6f + 13f * sin(a)) },
        )).dropLast(1)
        l.desenhar(cap, sem, amp = 0.5f * tam, fechado = true)
        for (gy in listOf(-14f, -6f, 2f)) f.linha(t(-11f, gy).first, t(-11f, gy).second, t(11f, gy).first, t(11f, gy).second, sem + gy, amp = 0.2f)
        // garfo e base
        val garfo = List(13) { i -> val a = (PI * i / 12.0).toFloat(); t(19f * cos(a), 6f + 18f * sin(a)) }
        l.desenhar(garfo, sem + 3f, amp = 0.4f * tam)
        l.linha(t(0f, 24f).first, t(0f, 24f).second, t(0f, 34f).first, t(0f, 34f).second, sem + 4f, amp = 0.3f)
        l.linha(t(-14f, 34f).first, t(-14f, 34f).second, t(14f, 34f).first, t(14f, 34f).second, sem + 5f, amp = 0.3f)
    }

    /** Fita de película de cinema ondulada com 3 fotogramas. */
    private fun peliculaOndulada(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        fun onda(dy: Float) = List(15) { i -> val x = -36f + 72f * i / 14f; t(x, dy + 6f * sin(x * 0.085f)) }
        val topo = onda(-17f); val baixo = onda(17f)
        l.desenhar(topo, sem, amp = 0.45f * tam)
        l.desenhar(baixo, sem + 1f, amp = 0.45f * tam)
        l.linha(topo.first().first, topo.first().second, baixo.first().first, baixo.first().second, sem + 2f, amp = 0.3f)
        l.linha(topo.last().first, topo.last().second, baixo.last().first, baixo.last().second, sem + 3f, amp = 0.3f)
        // divisórias dos quadros
        for (dx in listOf(-12f, 12f)) {
            val y = 6f * sin(dx * 0.085f)
            l.linha(t(dx, y - 16f).first, t(dx, y - 16f).second, t(dx, y + 16f).first, t(dx, y + 16f).second, sem + dx, amp = 0.25f)
        }
        // linhas internas de perfuração
        f.desenhar(onda(-10f), sem + 4f, amp = 0.25f * tam)
        f.desenhar(onda(10f), sem + 5f, amp = 0.25f * tam)
    }

    /** Tela larga de cinema com cortinas abertas nos lados e símbolo Play. */
    private fun telaCortinas(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-36f, -22f), t(36f, -22f), t(36f, 22f), t(-36f, 22f)), sem, amp = 0.6f * tam, fechado = true)
        // cortinas laterais
        l.desenhar(curva(t(-24f, -22f).first, t(-24f, -22f).second, t(-22f, -4f).first, t(-22f, -4f).second, t(-28f, 10f).first, t(-28f, 10f).second, t(-35f, 16f).first, t(-35f, 16f).second, 10), sem + 1f, amp = 0.4f * tam)
        l.desenhar(curva(t(24f, -22f).first, t(24f, -22f).second, t(22f, -4f).first, t(22f, -4f).second, t(28f, 10f).first, t(28f, 10f).second, t(35f, 16f).first, t(35f, 16f).second, 10), sem + 2f, amp = 0.4f * tam)
        // play no centro da tela
        f.desenhar(listOf(t(-6f, -9f), t(10f, 0f), t(-6f, 9f)), sem + 3f, amp = 0.3f * tam, fechado = true)
    }

    /** Óculos 3D retrô de papel com hachura nas lentes. */
    private fun oculos3d(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        // armação externa recortada no nariz
        l.desenhar(listOf(t(-36f, -14f), t(36f, -14f), t(36f, 14f), t(8f, 14f), t(0f, 3f), t(-8f, 14f), t(-36f, 14f)), sem, amp = 0.55f * tam, fechado = true)
        // lentes retangulares
        l.desenhar(listOf(t(-30f, -8f), t(-6f, -8f), t(-6f, 8f), t(-30f, 8f)), sem + 1f, amp = 0.35f * tam, fechado = true, esp = l.espessura * 0.85f)
        l.desenhar(listOf(t(6f, -8f), t(30f, -8f), t(30f, 8f), t(6f, 8f)), sem + 2f, amp = 0.35f * tam, fechado = true, esp = l.espessura * 0.85f)
        // hachura diagonal oposta em cada lente
        f.linha(t(-24f, -6f).first, t(-24f, -6f).second, t(-16f, 6f).first, t(-16f, 6f).second, sem + 3f, amp = 0.2f)
        f.linha(t(-16f, -6f).first, t(-16f, -6f).second, t(-9f, 4f).first, t(-9f, 4f).second, sem + 4f, amp = 0.2f)
        f.linha(t(16f, -6f).first, t(16f, -6f).second, t(10f, 6f).first, t(10f, 6f).second, sem + 5f, amp = 0.2f)
        f.linha(t(24f, -6f).first, t(24f, -6f).second, t(18f, 6f).first, t(18f, 6f).second, sem + 6f, amp = 0.2f)
    }

    /** Fita cassete / VHS com duas janelinhas de bobina. */
    private fun fitaVhs(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-36f, -21f), t(36f, -21f), t(36f, 21f), t(-36f, 21f)), sem, amp = 0.6f * tam, fechado = true)
        f.linha(t(-36f, -12f).first, t(-36f, -12f).second, t(36f, -12f).first, t(36f, -12f).second, sem + 1f, amp = 0.25f)
        // janelas dos carretéis e etiqueta central
        val c1 = t(-19f, 5f); val c2 = t(19f, 5f)
        l.desenhar(circulo(c1.first, c1.second, 9f * k, 9f * k, 16), sem + 2f, amp = 0.35f * tam, fechado = true)
        l.desenhar(circulo(c2.first, c2.second, 9f * k, 9f * k, 16), sem + 3f, amp = 0.35f * tam, fechado = true)
        f.desenhar(circulo(c1.first, c1.second, 3.5f * k, 3.5f * k, 10), sem + 4f, amp = 0.2f, fechado = true)
        f.desenhar(circulo(c2.first, c2.second, 3.5f * k, 3.5f * k, 10), sem + 5f, amp = 0.2f, fechado = true)
        f.desenhar(listOf(t(-7f, -4f), t(7f, -4f), t(7f, 14f), t(-7f, 14f)), sem + 6f, amp = 0.25f * tam, fechado = true)
    }

    /** Quadro com botão Play e barra de tempo embaixo. */
    private fun botaoPlay(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ca = cos(ang); val sa = sin(ang)
        fun t(x: Float, y: Float) = (cx + (x * ca - y * sa) * k) to (cy + (x * sa + y * ca) * k)
        l.desenhar(listOf(t(-32f, -24f), t(32f, -24f), t(32f, 14f), t(-32f, 14f)), sem, amp = 0.6f * tam, fechado = true)
        l.desenhar(listOf(t(-8f, -14f), t(13f, -5f), t(-8f, 4f)), sem + 1f, amp = 0.4f * tam, fechado = true)
        // barra de progresso
        f.linha(t(-30f, 24f).first, t(-30f, 24f).second, t(30f, 24f).first, t(30f, 24f).second, sem + 2f, amp = 0.3f)
        val ag = t(-6f, 24f)
        l.desenhar(circulo(ag.first, ag.second, 4f * k, 4f * k, 10), sem + 3f, amp = 0.2f, fechado = true)
    }

    /** Estrela de cinema emoldurada. */
    private fun estrelaFestival(l: Lapis, f: Lapis, cx: Float, cy: Float, ang: Float, tam: Float, sem: Float) {
        val k = l.s * tam
        val ext = List(10) { i ->
            val a = ang + (i * PI / 5.0 - PI / 2.0).toFloat()
            val rad = (if (i % 2 == 0) 31f else 13f) * k
            (cx + rad * cos(a)) to (cy + rad * sin(a))
        }
        l.desenhar(ext, sem, amp = 0.6f * tam, fechado = true)
        val int = List(10) { i ->
            val a = ang + (i * PI / 5.0 - PI / 2.0).toFloat()
            val rad = (if (i % 2 == 0) 19f else 8f) * k
            (cx + rad * cos(a)) to (cy + rad * sin(a))
        }
        f.desenhar(int, sem + 1f, amp = 0.35f * tam, fechado = true)
    }

    // ---------- utilitários locais ----------

    private class Lapis(val p: Pincel, val cor: Int, val espessura: Float, val s: Float) {
        fun linha(x0: Float, y0: Float, x1: Float, y1: Float, semente: Float, amp: Float = 0.8f, esp: Float = espessura) {
            val d = hypot(x1 - x0, y1 - y0)
            val n = maxOf(3, (d / (9f * s)).toInt())
            val pts = List(n + 1) { i -> val t = i.toFloat() / n; (x0 + (x1 - x0) * t) to (y0 + (y1 - y0) * t) }
            desenhar(pts, semente, amp, fechado = false, esp = esp)
        }

        fun desenhar(pts: List<Pair<Float, Float>>, semente: Float, amp: Float = 0.8f, fechado: Boolean = false, esp: Float = espessura) {
            if (pts.size < 2) return
            val n = pts.size
            val out = FloatArray(n * 2)
            var dist = 0f
            for (i in 0 until n) {
                if (i > 0) dist += hypot(pts[i].first - pts[i - 1].first, pts[i].second - pts[i - 1].second)
                val (ax, ay) = pts[if (i == 0) (if (fechado) n - 1 else 0) else i - 1]
                val (bx, by) = pts[if (i == n - 1) (if (fechado) 0 else n - 1) else i + 1]
                val tx = bx - ax; val ty = by - ay
                val tl = hypot(tx, ty).coerceAtLeast(1e-4f)
                val nx = -ty / tl; val ny = tx / tl
                val peso = if (fechado) 1f else sin(PI * i / (n - 1)).toFloat()
                val fase = if (fechado) (2.0 * PI * i / n).toFloat() else dist * 0.042f / s
                val tremor = if (fechado) 0.65f * sin(fase * 3f + semente) + 0.35f * sin(fase * 5f + semente * 2.1f)
                else 0.65f * sin(fase + semente) + 0.35f * sin(fase * 2.3f + semente * 1.9f)
                val desloc = amp * s * peso * tremor
                out[i * 2] = pts[i].first + nx * desloc
                out[i * 2 + 1] = pts[i].second + ny * desloc
            }
            p.traco(out, esp, cor, fechado)
        }

        fun tracejado(pts: List<Pair<Float, Float>>, traco: Float, vao: Float, semente: Float, cruzarX: Float? = null, amp: Float = 0.5f) {
            if (pts.size < 2) return
            val passo = traco + vao
            val dist = FloatArray(pts.size)
            for (i in 1 until pts.size) dist[i] = dist[i - 1] + hypot(pts[i].first - pts[i - 1].first, pts[i].second - pts[i - 1].second)
            val total = dist.last()
            if (total < traco) return
            var pos = 0f
            if (cruzarX != null) {
                for (i in 1 until pts.size) {
                    val x0 = pts[i - 1].first; val x1 = pts[i].first
                    if ((x0 <= cruzarX && x1 >= cruzarX) || (x1 <= cruzarX && x0 >= cruzarX)) {
                        val t = if (x1 == x0) 0f else (cruzarX - x0) / (x1 - x0)
                        val d = dist[i - 1] + (dist[i] - dist[i - 1]) * t
                        pos = ((d - traco / 2f) % passo + passo) % passo
                        break
                    }
                }
            }
            var k = 0
            while (pos < total - 3f * s) {
                val fim = minOf(pos + traco, total)
                val seg = ArrayList<Pair<Float, Float>>(5)
                val sub = maxOf(3, ((fim - pos) / (5f * s)).toInt())
                for (j in 0..sub) seg += pontoEm(pts, dist, pos + (fim - pos) * j / sub)
                desenhar(seg, semente + k * 1.37f, amp = amp, fechado = false)
                pos += passo; k++
            }
        }
    }

    private fun pontoEm(pts: List<Pair<Float, Float>>, dist: FloatArray, d: Float): Pair<Float, Float> {
        var i = 0
        while (i < dist.size - 2 && dist[i + 1] < d) i++
        val span = (dist[i + 1] - dist[i]).coerceAtLeast(1e-4f)
        val t = ((d - dist[i]) / span).coerceIn(0f, 1f)
        return (pts[i].first + (pts[i + 1].first - pts[i].first) * t) to (pts[i].second + (pts[i + 1].second - pts[i].second) * t)
    }

    private fun curva(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, n: Int): List<Pair<Float, Float>> =
        List(n + 1) { i ->
            val t = i.toFloat() / n; val u = 1f - t
            val x = u * u * u * x0 + 3 * u * u * t * x1 + 3 * u * t * t * x2 + t * t * t * x3
            val y = u * u * u * y0 + 3 * u * u * t * y1 + 3 * u * t * t * y2 + t * t * t * y3
            x to y
        }

    private fun juntar(partes: List<List<Pair<Float, Float>>>): List<Pair<Float, Float>> {
        val r = ArrayList<Pair<Float, Float>>()
        for (parte in partes) if (r.isEmpty()) r.addAll(parte) else r.addAll(parte.drop(1))
        return r
    }

    private fun circulo(cx: Float, cy: Float, rx: Float, ry: Float = rx, n: Int = 20): List<Pair<Float, Float>> =
        List(n) { i -> val a = (2.0 * PI * i / n).toFloat(); (cx + rx * cos(a)) to (cy + ry * sin(a)) }

    private fun arco(cx: Float, cy: Float, rx: Float, ry: Float, a0: Float, a1: Float, n: Int): List<Pair<Float, Float>> =
        List(n + 1) { i -> val a = a0 + (a1 - a0) * i / n; (cx + rx * cos(a)) to (cy + ry * sin(a)) }

    private fun lerp(a: Pair<Float, Float>, b: Pair<Float, Float>, t: Float) =
        (a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t)
}
