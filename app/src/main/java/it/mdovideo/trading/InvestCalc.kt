package it.mdovideo.trading

import java.math.BigDecimal
import java.math.MathContext
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

/**
 * Una posizione del portafoglio (es. azioni frazionate comprate su Revolut).
 * Gli importi sono nella valuta del titolo ([valuta]: "USD" o "EUR").
 */
data class Investimento(
    val id: String,
    val nomeAzienda: String,
    val ticker: String,
    val valuta: String = "USD",
    /** Anche frazionarie, fino a 8 decimali (es. 0.30364038). */
    val quotePossedute: Double,
    val capitaleInvestito: Double,
    /** Commissione fissa applicata alla vendita, nella valuta del titolo. */
    val commissioneVenditaStimata: Double = 0.0,
    /** Prezzo scritto a mano: serve solo per i titoli che le fonti online non conoscono (es. non quotati). */
    val prezzoManuale: Double? = null,
    /** Ultima modifica (ms). */
    val updatedAt: Long = 0L,
)

/** Gli importi di una posizione (o di un gruppo di posizioni) prima delle tasse, tutti nella stessa valuta. */
data class Importi internal constructor(
    internal val lordoDec: BigDecimal,
    internal val commissioneDec: BigDecimal,
    internal val capitaleDec: BigDecimal,
) {
    // Mantiene l'API Double per card, grafici e codice esistente.
    constructor(valoreLordo: Double, commissione: Double, capitale: Double) : this(
        BigDecimal.valueOf(valoreLordo), BigDecimal.valueOf(commissione), BigDecimal.valueOf(capitale),
    )

    val valoreLordo: Double get() = lordoDec.toDouble()
    val commissione: Double get() = commissioneDec.toDouble()
    val capitale: Double get() = capitaleDec.toDouble()

    operator fun plus(o: Importi) =
        Importi(lordoDec + o.lordoDec, commissioneDec + o.commissioneDec, capitaleDec + o.capitaleDec)

    /** Moltiplicazione senza arrotondare ai centesimi. */
    fun per(fattore: Double): Importi {
        val f = BigDecimal.valueOf(fattore)
        return Importi(lordoDec * f, commissioneDec * f, capitaleDec * f)
    }

    /** Conversione EUR: il cambio indica USD per 1 EUR. */
    fun inEuro(valuta: String, eurUsd: Double): Importi {
        if (!valuta.equals("USD", true)) return this
        require(eurUsd.isFinite() && eurUsd > 0.0)
        val fx = BigDecimal.valueOf(eurUsd)
        return Importi(
            lordoDec.divide(fx, MathContext.DECIMAL128),
            commissioneDec.divide(fx, MathContext.DECIMAL128),
            capitaleDec.divide(fx, MathContext.DECIMAL128),
        )
    }

    companion object {
        val ZERO = Importi(0.0, 0.0, 0.0)
    }
}

/** Stima di una vendita ipotetica con aliquota 26% e cambio corrente; non è un calcolo fiscale definitivo. */
data class Esito(
    val valoreLordo: Double,
    val commissione: Double,
    /** Valore lordo meno la commissione di vendita. */
    val incassoNetto: Double,
    val capitale: Double,
    /** Incasso netto da commissioni meno capitale investito (plus o minus). */
    val differenzaLorda: Double,
    /** Differenza lorda in % del capitale investito. */
    val variazionePerc: Double,
    /** Imposta sostitutiva: solo se c'è una plusvalenza. */
    val tassa: Double,
    /** Con una minusvalenza: l'importo (positivo) che si può compensare entro i 4 anni successivi. */
    val minusvalenzaCompensabile: Double,
    /** Guadagno netto reale (dopo la tassa) se in gain; con una perdita è la perdita (negativa). */
    val risultatoNetto: Double,
    /** Quanto resta in tasca: incasso netto da commissioni meno la tassa. */
    val totaleInTasca: Double,
) {
    val inPlusvalenza: Boolean get() = differenzaLorda > 0.0
}

/** Un prezzo letto online e quando. [valuta] è quella dichiarata dalla fonte ("" se non la dice). */
data class MarketQuote(
    val prezzo: Double,
    val valuta: String,
    /** Quando l'app lo ha letto (ms). */
    val at: Long,
    /** Nome del titolo secondo la fonte ("" se non lo dice): serve a controllare che il ticker sia quello giusto. */
    val nome: String = "",
    /** Quando la borsa ha fatto quel prezzo (ms), 0 se la fonte non lo dice. */
    val borsa: Long = 0L,
    /** Chiusura precedente (di ieri, o dell'ultima seduta), 0 se non si conosce. */
    val ieri: Double = 0.0,
)

/** Ultimi prezzi validi per ticker e ultimo cambio EUR/USD (quanti dollari per 1 euro). Vive solo su questo dispositivo. */
data class MarketSnapshot(val prezzi: Map<String, MarketQuote> = emptyMap(), val cambio: MarketQuote? = null) {
    /** Quando è stato aggiornato qualcosa per l'ultima volta (0 = mai). */
    val aggiornatoAl: Long get() = (prezzi.values.map { it.at } + listOfNotNull(cambio?.at)).maxOrNull() ?: 0L
}

object InvestCalc {
    const val ALIQUOTA = 0.26

    /** Capitale di tutte le posizioni, anche quando il prezzo corrente non è disponibile. */
    data class CapitalePortafoglio(val euro: BigDecimal, val dollari: BigDecimal, val totaleEuro: BigDecimal?)

    fun capitalePortafoglio(items: List<Investimento>, eurUsd: Double?): CapitalePortafoglio {
        val euro = items.filterNot { it.valuta.equals("USD", true) }
            .fold(BigDecimal.ZERO) { sum, inv -> sum + BigDecimal.valueOf(inv.capitaleInvestito) }
        val dollari = items.filter { it.valuta.equals("USD", true) }
            .fold(BigDecimal.ZERO) { sum, inv -> sum + BigDecimal.valueOf(inv.capitaleInvestito) }
        val cambio = eurUsd?.takeIf { it.isFinite() && it > 0.0 }
        val totale = when {
            dollari.signum() == 0 -> euro
            cambio == null -> null
            else -> euro + dollari.divide(BigDecimal.valueOf(cambio), MathContext.DECIMAL128)
        }
        return CapitalePortafoglio(euro, dollari, totale)
    }

    /** Variazione % di oggi rispetto alla chiusura di ieri; null se manca il prezzo o la chiusura di ieri. */
    fun variazioneOggiPerc(prezzo: Double?, ieri: Double?): Double? =
        if (prezzo == null || ieri == null || prezzo <= 0.0 || ieri <= 0.0) null else (prezzo - ieri) / ieri * 100.0

    /** Le formule della scheda: valore lordo → incasso netto → differenza lorda → tassa → netto reale. */
    fun esito(i: Importi): Esito {
        val incasso = i.lordoDec - i.commissioneDec
        val diff = incasso - i.capitaleDec
        val perc = if (i.capitaleDec.signum() > 0)
            (diff * BigDecimal.valueOf(100L)).divide(i.capitaleDec, MathContext.DECIMAL128)
        else BigDecimal.ZERO
        val tassa = if (diff.signum() > 0) diff * BigDecimal.valueOf(ALIQUOTA) else BigDecimal.ZERO
        val minus = if (diff.signum() < 0) diff.negate() else BigDecimal.ZERO
        val netto = diff - tassa
        val totale = i.capitaleDec + netto
        return Esito(
            valoreLordo = i.valoreLordo,
            commissione = i.commissione,
            incassoNetto = incasso.toDouble(),
            capitale = i.capitale,
            differenzaLorda = diff.toDouble(),
            variazionePerc = perc.toDouble(),
            tassa = tassa.toDouble(),
            minusvalenzaCompensabile = minus.toDouble(),
            risultatoNetto = netto.toDouble(),
            totaleInTasca = totale.toDouble(),
        )
    }

    /** Il prezzo da usare: quello online se c'è, altrimenti quello scritto a mano. */
    fun prezzoUsato(inv: Investimento, online: Double?): Double? = online ?: inv.prezzoManuale?.takeIf { it > 0.0 }

    /** Importi di una posizione a un dato prezzo unitario, nella valuta del titolo. */
    fun importi(inv: Investimento, prezzo: Double) =
        Importi(
            BigDecimal.valueOf(inv.quotePossedute) * BigDecimal.valueOf(prezzo),
            BigDecimal.valueOf(inv.commissioneVenditaStimata),
            BigDecimal.valueOf(inv.capitaleInvestito),
        )

    /**
     * Da EUR/USD (quanti dollari valgono 1 euro) al fattore che trasforma un importo nella valuta [valuta] in euro.
     * 1 USD = 1 / cambio EUR. Gli importi già in euro restano uguali.
     */
    fun fattoreEuro(valuta: String, eurUsd: Double): Double = if (valuta.equals("USD", true)) 1.0 / eurUsd else 1.0

    /** Converte solo gli importi USD; il cambio è USD per EUR. */
    fun toEuro(importo: Double, valuta: String, eurUsd: Double): Double {
        if (!valuta.equals("USD", true)) return importo
        require(eurUsd.isFinite() && eurUsd > 0.0)
        return BigDecimal.valueOf(importo).divide(BigDecimal.valueOf(eurUsd), MathContext.DECIMAL128).toDouble()
    }

    /**
     * Capitale investito ricavato dal valore attuale V e dalla variazione percentuale P (con segno) mostrati da Revolut,
     * senza usare il prezzo pubblico del titolo: C = V / (1 + P/100). In gain (P positivo) è V / (1 + P/100);
     * in perdita (P negativo, es. -10) è V / (1 - 10/100), cioè la formula V / (1 - P/100) con P in valore assoluto.
     */
    fun capitaleDaValoreEPercentuale(valore: Double, percentuale: Double): Double? {
        val d = 1.0 + percentuale / 100.0
        return if (valore > 0.0 && d > 0.0) valore / d else null
    }

    /**
     * Numero scritto a mano: accetta sia la virgola sia il punto come separatore decimale ("0,30364038", "27.30").
     * Con tutti e due ("1.234,56" o "1,234.56") l'ultimo è il decimale e l'altro separa le migliaia.
     * Un punto o una virgola soli sono sempre decimali. Simboli di valuta e spazi si ignorano.
     */
    fun parseDecimal(raw: String): Double? {
        var s = raw.trim().replace(Regex("[\\s\\u00A0€$%]"), "")
        if (s.isEmpty()) return null
        val comma = s.lastIndexOf(',')
        val dot = s.lastIndexOf('.')
        s = when {
            comma >= 0 && dot >= 0 -> if (comma > dot) s.replace(".", "").replace(',', '.') else s.replace(",", "")
            comma >= 0 -> if (s.count { it == ',' } > 1) s.replace(",", "") else s.replace(',', '.')
            else -> if (s.count { it == '.' } > 1) s.replace(".", "") else s
        }
        return s.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    /** Segno e valuta: "1.234,56 €" / "27,30 $". */
    fun money(v: Double, valuta: String): String =
        String.format(Locale.ITALY, "%,.2f %s", v, if (valuta.equals("USD", true)) "$" else "€")

    fun moneyNoSign(v: Double, valuta: String): String = (if (v > 0.0) "+" else "") + money(v, valuta)

    fun percent(v: Double): String = String.format(Locale.ITALY, "%s%.2f%%", if (v > 0.0) "+" else "", v)

    /**
     * Quote: un solo separatore (virgola o punto), da 0 a 8 cifre decimali.
     * Rifiuta una nona cifra o un valore non rappresentabile senza perdere quote;
     * non arrotonda e non interpreta come separatori delle migliaia.
     */
    fun parseQuote(raw: String): Double? {
        val s = raw.trim().replace(',', '.')
        if (!Regex("""(?:[0-9]+(?:\.[0-9]{0,8})?|\.[0-9]{1,8})""").matches(s)) return null
        val decimal = s.toBigDecimalOrNull() ?: return null
        val value = decimal.toDouble()
        return value.takeIf {
            it.isFinite() && decimal.compareTo(BigDecimal.valueOf(it)) == 0
        }
    }

    /** Quote salvate: nessuna perdita di cifre, nessuno zero finale superfluo. */
    fun quote(v: Double): String =
        BigDecimal.valueOf(v).stripTrailingZeros().toPlainString().replace('.', ',')

    /** Campo di testo: non arrotondare neppure capitale, commissione e prezzo. */
    fun field(v: Double?): String = if (v == null) "" else quote(v)

    /** Campo quote per creazione/modifica, anche quando il valore è molto piccolo. */
    fun quoteField(v: Double?): String = if (v == null) "" else quote(v)

    private val NAME_SUFFIX = Regex(
        """[\s,]+(inc\.?|incorporated|corporation|corp\.?|co\.?|company|ltd\.?|limited|plc|holdings?|group|s\.?a\.?|n\.?v\.?|ag|llc|pbc)$""",
        RegexOption.IGNORE_CASE,
    )

    /** "Apple Inc." → "Apple", "NVIDIA Corporation" → "NVIDIA", "Amazon.com, Inc." → "Amazon.com". */
    fun cleanName(raw: String?): String {
        var s = raw.orEmpty().trim()
        if (s.equals("null", true)) return ""
        while (true) {
            val n = NAME_SUFFIX.replace(s, "").trim().trimEnd(',')
            if (n == s || n.isEmpty()) break
            s = n
        }
        return s
    }

    /** Il nome da mostrare accanto al ticker: quello scritto da te, altrimenti quello che dice la fonte dei prezzi. */
    fun nomeMostrato(inv: Investimento, onlineName: String?): String = inv.nomeAzienda.trim().ifBlank { cleanName(onlineName) }

    private val GENERIC = setOf("com", "the", "inc", "corp", "ltd", "llc", "plc")

    private fun tokens(s: String): List<String> =
        s.lowercase().split(Regex("[^a-z0-9àèéìòù]+")).filter { it.length >= 3 && it !in GENERIC }

    /**
     * Vero se il nome scritto da te e quello della fonte dei prezzi non hanno nulla in comune
     * (es. "Anthropic" contro "Antelope"): il ticker potrebbe essere di un'altra azienda.
     */
    fun nomeDiverso(mio: String, online: String?): Boolean {
        val a = tokens(mio)
        val b = tokens(cleanName(online))
        if (a.isEmpty() || b.isEmpty()) return false
        return a.none { x -> b.any { y -> x == y || (x.length >= 4 && y.length >= 4 && (x.startsWith(y) || y.startsWith(x))) } }
    }
}

/** Il resoconto del mattino: una riga per posizione, il totale e da quando sono i prezzi. */
class ResocontoMattino(val righe: List<String>, val totale: String?, val piede: String) {
    /** Testo per la notifica espansa. */
    fun testo(): String = (righe + listOfNotNull(totale, piede.ifBlank { null })).joinToString("\n")

    /** Testo per la notifica chiusa: il totale se c'è, altrimenti la prima riga. */
    fun anteprima(): String = totale ?: righe.firstOrNull().orEmpty()
}

object InvestReport {
    const val TITOLO = "Investimenti · resoconto del mattino"

    private fun frase(v: Double, valuta: String): String = when {
        v > 0.004 -> "guadagno stimato " + InvestCalc.money(abs(v), valuta)
        v < -0.004 -> "perdita stimata " + InvestCalc.money(abs(v), valuta)
        else -> "in pari"
    }

    fun stamp(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val d = Instant.ofEpochMilli(ms).atZone(zone)
        return String.format("%02d/%02d %02d:%02d", d.dayOfMonth, d.monthValue, d.hour, d.minute)
    }

    /**
     * Netto reale (dopo commissioni, tassa 26% e cambio) di ogni posizione, in euro dove si può, e il totale con la compensazione
     * tra plus e minus. [offline] = i prezzi sono gli ultimi salvati perché la rete non ha risposto.
     */
    fun build(items: List<Investimento>, snap: MarketSnapshot, offline: Boolean, zone: ZoneId = ZoneId.systemDefault()): ResocontoMattino {
        val eurUsd = snap.cambio?.prezzo?.takeIf { it.isFinite() && it > 0.0 }
        val righe = ArrayList<String>()
        var totale = Importi.ZERO
        var conteggiati = 0
        var mancanti = 0
        var senzaCambio = false
        var borsa = 0L
        for (inv in items) {
            val online = snap.prezzi[inv.ticker]
            val price = InvestCalc.prezzoUsato(inv, online?.prezzo)
            if (price == null) {
                righe += inv.ticker + ": prezzo non disponibile"
                mancanti++
                continue
            }
            if (online != null) borsa = maxOf(borsa, online.borsa)
            val imp = InvestCalc.importi(inv, price)
            val e = InvestCalc.esito(imp)
            val inEuro = !inv.valuta.equals("USD", true) || eurUsd != null
            val netto = if (inEuro) InvestCalc.toEuro(e.risultatoNetto, inv.valuta, eurUsd ?: 1.0) else e.risultatoNetto
            righe += inv.ticker + ": " + frase(netto, if (inEuro) "EUR" else inv.valuta)
            if (inEuro) {
                totale += imp.inEuro(inv.valuta, eurUsd ?: 1.0)
                conteggiati++
            } else {
                senzaCambio = true
            }
        }
        val tot = if (items.size > 1 && conteggiati > 0 && !senzaCambio) {
            "Totale: " + frase(InvestCalc.esito(totale).risultatoNetto, "EUR") + if (mancanti > 0) " (senza i titoli senza prezzo)" else ""
        } else {
            null
        }
        val quando = when {
            borsa > 0L -> "Prezzi di borsa al " + stamp(borsa, zone)
            snap.aggiornatoAl > 0L -> "Prezzi aggiornati al " + stamp(snap.aggiornatoAl, zone)
            else -> ""
        }
        val piede = if (offline) (quando + " · senza rete, ultimi prezzi salvati").trimStart(' ', '·') else quando
        return ResocontoMattino(righe, tot, piede)
    }
}

/** Come ordinare le schede degli investimenti. [key] è il valore salvato nelle impostazioni. */
enum class InvestSort(val key: String, val label: String) {
    AZ("az", "A–Z"),
    BEST("best", "Migliore"),
    WORST("worst", "Peggiore"),
    GAIN("gain", "Guadagno");

    companion object {
        fun fromKey(k: String?): InvestSort = entries.firstOrNull { it.key == k } ?: AZ
    }
}

/** Le schede ordinate; in modalità [InvestSort.GAIN] sono due gruppi: [gains] (dal migliore) e [losses] (dal peggiore). */
class SortedInvest<T>(val all: List<T>, val gains: List<T>, val losses: List<T>, val grouped: Boolean)

object InvestSorting {
    /**
     * [name] è il nome mostrato (ticker se vuoto), [perc] la differenza lorda in % (null se il prezzo non c'è).
     * Chi non ha ancora un prezzo va sempre in fondo, in ordine alfabetico.
     */
    fun <T> sort(items: List<T>, mode: InvestSort, name: (T) -> String, perc: (T) -> Double?): SortedInvest<T> {
        val byName = compareBy<T, String>(String.CASE_INSENSITIVE_ORDER) { name(it) }
        val priced = items.filter { perc(it) != null }
        val unpriced = items.filter { perc(it) == null }.sortedWith(byName)
        fun best() = priced.sortedWith(compareByDescending<T> { perc(it)!! }.then(byName))
        fun worst() = priced.sortedWith(compareBy<T> { perc(it)!! }.then(byName))
        return when (mode) {
            InvestSort.AZ -> SortedInvest(items.sortedWith(byName), emptyList(), emptyList(), false)
            InvestSort.BEST -> SortedInvest(best() + unpriced, emptyList(), emptyList(), false)
            InvestSort.WORST -> SortedInvest(worst() + unpriced, emptyList(), emptyList(), false)
            InvestSort.GAIN -> {
                val g = priced.filter { perc(it)!! >= 0.0 }.sortedWith(compareByDescending<T> { perc(it)!! }.then(byName))
                val l = priced.filter { perc(it)!! < 0.0 }.sortedWith(compareBy<T> { perc(it)!! }.then(byName))
                SortedInvest(g + l + unpriced, g, l + unpriced, true)
            }
        }
    }
}

