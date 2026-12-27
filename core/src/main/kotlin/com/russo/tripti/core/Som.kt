package com.russo.tripti.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tanh

/** Contas do som que não dependem do Android: juntar canais e mudar a taxa, para caber no que o Instagram aceita. */
object Som {
    /** Taxas que passam direto. Qualquer outra vira 48 kHz. */
    fun taxaDeSaida(taxa: Int) = if (taxa == 44_100 || taxa == 48_000) taxa else 48_000

    /**
     * Quanto cada canal entra na esquerda e na direita, na ordem do Android: frente esquerda, frente direita, centro,
     * grave, trás e lados. A voz de um 5.1 fica no centro, então descartar canais apagaria a fala.
     * A frente entra 3 dB abaixo e a fala, 6 dB, como nas TVs. Se tudo tocar alto ao mesmo tempo, [segurar] evita o estouro.
     */
    private fun mistura(canais: Int): Array<DoubleArray> {
        val c = 0.7071
        val (e, d) = when (canais) {
            3 -> doubleArrayOf(1.0, 0.0, c) to doubleArrayOf(0.0, 1.0, c)
            4 -> doubleArrayOf(1.0, 0.0, c, 0.0) to doubleArrayOf(0.0, 1.0, 0.0, c)
            5 -> doubleArrayOf(1.0, 0.0, c, c, 0.0) to doubleArrayOf(0.0, 1.0, c, 0.0, c)
            6 -> doubleArrayOf(1.0, 0.0, c, 0.0, c, 0.0) to doubleArrayOf(0.0, 1.0, c, 0.0, 0.0, c)
            7 -> doubleArrayOf(1.0, 0.0, c, 0.0, c * c, c, 0.0) to doubleArrayOf(0.0, 1.0, c, 0.0, c * c, 0.0, c)
            8 -> doubleArrayOf(1.0, 0.0, c, 0.0, c, 0.0, c, 0.0) to doubleArrayOf(0.0, 1.0, c, 0.0, 0.0, c, 0.0, c)
            else -> DoubleArray(canais) { if (it % 2 == 0) 1.0 else 0.0 } to DoubleArray(canais) { if (it % 2 == 1) 1.0 else 0.0 }
        }
        return arrayOf(e, d).map { l -> DoubleArray(canais) { l[it] * c } }.toTypedArray()
    }

    /** Deixa passar igual até 0,8 e arredonda o que passa disso, sem nunca chegar a 1. */
    private fun segurar(x: Double) = if (abs(x) <= 0.8) x else sign(x) * (0.8 + 0.2 * tanh((abs(x) - 0.8) / 0.2))

    /** Recebe o som em pedaços, com os canais intercalados, e devolve mono ou estéreo na taxa [para]. */
    class Conversor(private val canais: Int, de: Int, para: Int, private val entregar: (FloatArray) -> Unit) {
        val canaisDeSaida = min(canais, 2)
        private val pesos = if (canais > 2) mistura(canais) else null
        private val passoDe: Long; private val passoPara: Long
        private val corte = min(1.0, para.toDouble() / de) * if (de == para) 1.0 else 0.95
        private val alcance = if (de == para) 0 else ceil(ZEROS / corte).toInt()
        private val tabela = HashMap<Long, FloatArray>()

        // janela deslizante da entrada já misturada; começa com silêncio para o primeiro som ter vizinhos
        private var fila = FloatArray(alcance * canaisDeSaida)
        private var inicioDaFila = -alcance.toLong()
        private var saiu = 0L

        init {
            require(canais in 1..32 && de > 0 && para > 0)
            var a = de.toLong(); var b = para.toLong(); while (b != 0L) { val r = a % b; a = b; b = r }
            passoDe = de / a; passoPara = para / a
        }

        fun receber(x: FloatArray, quadros: Int = x.size / canais) {
            val c = canaisDeSaida
            val m = when {
                pesos == null -> if (quadros * canais == x.size) x else x.copyOf(quadros * canais)
                else -> FloatArray(quadros * 2) { i -> val l = pesos[i % 2]; var s = 0.0; for (k in 0 until canais) s += x[i / 2 * canais + k] * l[k]; segurar(s).toFloat() }
            }
            if (alcance == 0) { entregar(m); return }
            fila += m
            produzir(inicioDaFila + fila.size / c - alcance)
        }

        /** Entrega o que falta. Depois disto não recebe mais nada. */
        fun terminar() {
            if (alcance == 0) return
            val fim = inicioDaFila + fila.size / canaisDeSaida
            fila += FloatArray((alcance + 1) * canaisDeSaida)
            produzir(fim)
        }

        /** Produz as amostras cujo instante, em amostras da entrada, vem antes de [ate]. */
        private fun produzir(ate: Long) {
            val n = maxOf(0L, (ate * passoPara - 1) / passoDe + 1 - saiu).toInt().takeIf { ate > 0 } ?: 0
            if (n > 0) {
                val c = canaisDeSaida; val o = FloatArray(n * c)
                for (i in 0 until n) {
                    val t = (saiu + i) * passoDe
                    val base = t / passoPara; val w = peso(t % passoPara)
                    val p = (base - alcance + 1 - inicioDaFila).toInt()
                    for (k in 0 until c) { var s = 0f; for (j in w.indices) s += w[j] * fila[(p + j) * c + k]; o[i * c + k] = s }
                }
                saiu += n
                entregar(o)
            }
            val usado = (saiu * passoDe / passoPara - alcance + 1 - inicioDaFila).toInt().coerceIn(0, fila.size / canaisDeSaida)
            if (usado > 0) { fila = fila.copyOfRange(usado * canaisDeSaida, fila.size); inicioDaFila += usado }
        }

        /** Filtro para um instante entre duas amostras: sinc com janela, sem deixar passar o que a taxa nova não comporta. */
        private fun peso(fase: Long): FloatArray = tabela.getOrPut(fase) {
            if (tabela.size > 2048) tabela.clear()
            val f = fase.toDouble() / passoPara
            val w = DoubleArray(alcance * 2) { j ->
                val x = j - alcance + 1 - f
                val s = if (abs(x) < 1e-9) corte else sin(PI * x * corte) / (PI * x)
                val u = (x / alcance + 1) / 2
                if (u <= 0 || u >= 1) 0.0 else s * (0.35875 - 0.48829 * cos(2 * PI * u) + 0.14128 * cos(4 * PI * u) - 0.01168 * cos(6 * PI * u))
            }
            val soma = w.sum()
            FloatArray(w.size) { (w[it] / soma).toFloat() }
        }

        private companion object { const val ZEROS = 32.0 }
    }

    /**
     * Repete o som até [total] quadros, uma volta a cada [volta], junto com a imagem que recomeça. O que faltar em uma volta
     * é silêncio. Cada emenda desce e sobe em 5 ms, porque cortar a onda no meio faz um estalo.
     */
    fun repetir(x: ShortArray, canais: Int, volta: Int, total: Int, taxa: Int): ShortArray {
        val cabe = min(x.size / canais, volta); val rampa = min(taxa / 200, cabe / 2)
        val o = ShortArray(total * canais)
        for (i in 0 until total) {
            val p = i % volta; if (p >= cabe) continue
            // o começo e o fim do slide ficam como estão
            val g = if (p < rampa && i >= volta) p.toFloat() / rampa else if (cabe - 1 - p < rampa && i / volta < (total - 1) / volta) (cabe - 1 - p).toFloat() / rampa else 1f
            for (k in 0 until canais) o[i * canais + k] = (x[p * canais + k] * g).roundToInt().toShort()
        }
        return o
    }

    /** Pontas do som do slide que precisam ser suavizadas. */
    data class Pontas(val comeco: Boolean, val fim: Boolean) { val alguma get() = comeco || fim }

    /**
     * Uma ponta só é suavizada quando o som foi cortado no meio, pelo corte da pessoa ou por outro vídeo mais curto que o slide.
     * Vídeo inteiro fica como foi gravado. Tempos em microssegundos.
     */
    fun pontas(inicio: Long, fim: Long, duracao: Long, total: Long): Pontas {
        val sobra = total % (fim - inicio).coerceAtLeast(1)
        return Pontas(inicio > FOLGA_DA_PONTA, duracao - fim > FOLGA_DA_PONTA || total > fim - inicio && sobra > FOLGA_DA_PONTA && fim - inicio - sobra > FOLGA_DA_PONTA)
    }
    private const val FOLGA_DA_PONTA = 50_000L

    /**
     * Sobe em um décimo de segundo e desce em dois, mexendo nos próprios [pedacos]. A subida é curta para não comer a primeira sílaba.
     * Antes de subir ela espera 50 ms, porque o arquivo só começa no primeiro quadro depois do corte e o que vem antes se perde.
     * [total] é o tamanho do slide em quadros: um som que acaba antes dele já terminou sozinho.
     */
    fun suavizar(pedacos: List<ShortArray>, canais: Int, taxa: Int, total: Int, onde: Pontas) {
        val espera = taxa / 20; val sobe = min(taxa / 10, total / 2).coerceAtLeast(1); val desce = min(taxa / 5, total / 2).coerceAtLeast(1)
        fun curva(x: Double) = (1 - cos(PI * x.coerceIn(0.0, 1.0))) / 2
        var q = 0
        for (p in pedacos) {
            val n = p.size / canais
            for (i in 0 until n) {
                val a = q + i; val b = total - 1 - a
                if (!(onde.comeco && a < espera + sobe || onde.fim && b < desce)) continue
                val g = (if (onde.comeco) curva((a - espera).toDouble() / sobe) else 1.0) * (if (onde.fim) curva(b.toDouble() / desce) else 1.0)
                for (k in 0 until canais) p[i * canais + k] = (p[i * canais + k] * g).roundToInt().toShort()
            }
            q += n
        }
    }

    fun para16(x: FloatArray) = ShortArray(x.size) { floor(x[it].coerceIn(-1f, 1f) * 32767.0 + 0.5).toInt().toShort() }
}
