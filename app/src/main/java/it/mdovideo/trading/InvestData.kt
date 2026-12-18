package it.mdovideo.trading

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Risultato di un aggiornamento: i dati nuovi (con quelli vecchi dove la rete non ha risposto) e cosa non si è riusciti a leggere. */
class MarketRefresh(val snapshot: MarketSnapshot, val tickerFalliti: List<String>, val cambioFallito: Boolean)

object InvestTools {
    // ---- Salvataggio -------------------------------------------------------------------------------------------

    fun listToJson(list: List<Investimento>): String {
        val arr = JSONArray()
        list.forEach { i ->
            arr.put(
                JSONObject()
                    .put("id", i.id)
                    .put("nomeAzienda", i.nomeAzienda)
                    .put("ticker", i.ticker)
                    .put("valuta", i.valuta)
                    .put("quotePossedute", i.quotePossedute)
                    .put("capitaleInvestito", i.capitaleInvestito)
                    .put("commissioneVenditaStimata", i.commissioneVenditaStimata)
                    .also { o -> i.prezzoManuale?.let { o.put("prezzoManuale", it) } }
                    .put("updatedAt", i.updatedAt),
            )
        }
        return arr.toString()
    }

    /** Un backup o un file più vecchi non hanno il blocco: lista vuota. Gli elementi illeggibili si saltano. */
    fun listFromJson(raw: String?): List<Investimento> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { n ->
                val o = arr.optJSONObject(n) ?: return@mapNotNull null
                val ticker = o.optString("ticker").trim()
                val quote = o.optDouble("quotePossedute", Double.NaN)
                if (ticker.isEmpty() || !quote.isFinite()) return@mapNotNull null
                Investimento(
                    id = o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
                    nomeAzienda = o.optString("nomeAzienda").trim(),
                    ticker = ticker.uppercase(),
                    valuta = if (o.optString("valuta").equals("EUR", true)) "EUR" else "USD",
                    quotePossedute = quote,
                    capitaleInvestito = o.optDouble("capitaleInvestito", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                    commissioneVenditaStimata = o.optDouble("commissioneVenditaStimata", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                    prezzoManuale = if (o.has("prezzoManuale")) o.optDouble("prezzoManuale", Double.NaN).takeIf { it.isFinite() && it > 0.0 } else null,
                    updatedAt = o.optLong("updatedAt", 0L),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun snapshotToJson(s: MarketSnapshot): String {
        val p = JSONObject()
        s.prezzi.forEach { (t, q) -> p.put(t, JSONObject().put("p", q.prezzo).put("c", q.valuta).put("at", q.at).put("n", q.nome).put("m", q.borsa).put("y", q.ieri)) }
        val o = JSONObject().put("prezzi", p)
        s.cambio?.let { o.put("cambio", JSONObject().put("p", it.prezzo).put("at", it.at)) }
        return o.toString()
    }

    fun snapshotFromJson(raw: String?): MarketSnapshot {
        if (raw.isNullOrBlank()) return MarketSnapshot()
        return runCatching {
            val o = JSONObject(raw)
            val p = o.optJSONObject("prezzi") ?: JSONObject()
            val prezzi = p.keys().asSequence().mapNotNull { t ->
                val x = p.optJSONObject(t) ?: return@mapNotNull null
                val v = x.optDouble("p", Double.NaN)
                if (!v.isFinite() || v <= 0.0) null else t to MarketQuote(v, x.optString("c"), x.optLong("at", 0L), x.optString("n"), x.optLong("m", 0L), x.optDouble("y", 0.0).takeIf { !it.isNaN() && it > 0.0 } ?: 0.0)
            }.toMap()
            val cambio = o.optJSONObject("cambio")?.let { x ->
                val v = x.optDouble("p", Double.NaN)
                if (!v.isFinite() || v <= 0.0) null else MarketQuote(v, "", x.optLong("at", 0L))
            }
            MarketSnapshot(prezzi, cambio)
        }.getOrDefault(MarketSnapshot())
    }

    // ---- Prezzi online ---------------------------------------------------------------------------------------------

    private const val UA = "Mozilla/5.0 (Linux; Android 14) Trading"

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 10_000
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept", "application/json,text/csv,*/*")
            val code = c.responseCode
            if (code !in 200..299) throw java.io.IOException("HTTP $code")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Quello che dice Yahoo Finance su un titolo: prezzo, valuta, nome e quando la borsa ha fatto quel prezzo (ms, 0 = non detto). */
    internal class YahooQuote(val prezzo: Double, val valuta: String, val nome: String, val borsaMs: Long, val ieri: Double = 0.0)

    /** Dal JSON di Yahoo Finance (endpoint "chart"); null se il ticker non esiste o manca il prezzo. */
    internal fun parseYahoo(raw: String): YahooQuote? = runCatching {
        val meta = JSONObject(raw).getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta")
        val p = meta.optDouble("regularMarketPrice", Double.NaN)
        if (!p.isFinite() || p <= 0.0) {
            null
        } else {
            val nome = meta.optString("longName").ifBlank { meta.optString("shortName") }
            // Chiusura precedente: Yahoo la dà come "chartPreviousClose" (o "previousClose").
            val ieri = listOf("chartPreviousClose", "previousClose").map { meta.optDouble(it, Double.NaN) }
                .firstOrNull { !it.isNaN() && it > 0.0 } ?: 0.0
            YahooQuote(p, meta.optString("currency"), InvestCalc.cleanName(nome), meta.optLong("regularMarketTime", 0L) * 1000L, ieri)
        }
    }.getOrNull()

    /** Dal CSV di Stooq ("Symbol,Date,Time,Close,Name"): l'ultima chiusura e il nome; "N/D" = sconosciuto. */
    internal fun parseStooq(raw: String): Pair<Double, String>? {
        val row = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.getOrNull(1) ?: return null
        val cols = row.split(',', limit = 5)
        val price = cols.getOrNull(3)?.let { InvestCalc.parseDecimal(it) }?.takeIf { it > 0.0 } ?: return null
        val nome = cols.getOrNull(4).orEmpty().trim().trim('"')
        return price to InvestCalc.cleanName(nome.takeIf { it != "N/D" })
    }

    /** Dal JSON di Frankfurter (dati BCE) i dollari per 1 euro. */
    internal fun parseFrankfurter(raw: String): Double? = runCatching {
        JSONObject(raw).getJSONObject("rates").getDouble("USD").takeIf { it > 0.0 }
    }.getOrNull()

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Prezzo di un ticker: Yahoo Finance (due server), poi Stooq per i titoli americani. */
    suspend fun fetchPrice(ticker: String): MarketQuote? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        for (host in listOf("query1", "query2")) {
            val r = runCatching { get("https://$host.finance.yahoo.com/v8/finance/chart/${enc(ticker)}?range=1d&interval=1d") }.getOrNull()
                ?.let { parseYahoo(it) }
            if (r != null) return@withContext MarketQuote(r.prezzo, r.valuta, now, r.nome, r.borsaMs, r.ieri)
        }
        if ('.' !in ticker && '=' !in ticker) {
            runCatching { get("https://stooq.com/q/l/?s=${enc(ticker.lowercase())}.us&f=sd2t2cn&h&e=csv") }.getOrNull()
                ?.let { parseStooq(it) }?.let { return@withContext MarketQuote(it.first, "USD", now, it.second) }
        }
        null
    }

    /** Cambio EUR/USD: Yahoo Finance, poi Frankfurter. */
    suspend fun fetchEurUsd(): MarketQuote? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        runCatching { get("https://query1.finance.yahoo.com/v8/finance/chart/EURUSD%3DX?range=1d&interval=1d") }.getOrNull()
            ?.let { parseYahoo(it) }?.let { return@withContext MarketQuote(it.prezzo, "", now) }
        runCatching { get("https://api.frankfurter.app/latest?from=EUR&to=USD") }.getOrNull()
            ?.let { parseFrankfurter(it) }?.let { return@withContext MarketQuote(it, "", now) }
        null
    }

    /**
     * Se la fonte non dice la chiusura di ieri, la ricava da quello che l'app aveva già salvato: se il vecchio prezzo
     * è di un altro giorno diventa la chiusura di ieri, se è dello stesso giorno resta quella di prima.
     */
    internal fun conIeri(nuovo: MarketQuote, vecchio: MarketQuote?, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): MarketQuote {
        if (nuovo.ieri > 0.0 || vecchio == null) return nuovo
        fun giorno(q: MarketQuote) = java.time.Instant.ofEpochMilli(if (q.borsa > 0L) q.borsa else q.at).atZone(zone).toLocalDate()
        return when {
            giorno(vecchio) != giorno(nuovo) -> nuovo.copy(ieri = vecchio.prezzo)
            vecchio.ieri > 0.0 -> nuovo.copy(ieri = vecchio.ieri)
            else -> nuovo
        }
    }

    /**
     * Aggiorna prezzi e cambio. Dove la rete non risponde (o il ticker non è conosciuto) resta l'ultimo valore valido
     * salvato e il ticker finisce in [MarketRefresh.tickerFalliti]. Nessuna richiesta all'AI: solo HTTP.
     */
    suspend fun refresh(tickers: List<String>, old: MarketSnapshot): MarketRefresh = coroutineScope {
        val unique = tickers.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.distinct()
        val prices = unique.map { t -> async { t to fetchPrice(t) } }
        val fx = async { fetchEurUsd() }
        val got = prices.awaitAll()
        val merged = old.prezzi.toMutableMap()
        got.forEach { (t, q) -> if (q != null) merged[t] = conIeri(q, old.prezzi[t]) }
        val newFx = fx.await()
        MarketRefresh(
            MarketSnapshot(merged.filterKeys { it in unique }, newFx ?: old.cambio),
            got.filter { it.second == null }.map { it.first },
            newFx == null,
        )
    }

    // ---- Importa da screenshot (AI) -----------------------------------------------------------------------------

    /** Ciò che l'AI ha letto: i campi non visibili restano null e si compilano a mano. */
    data class Imported(
        val ticker: String,
        val nome: String,
        val valuta: String?,
        val quote: Double?,
        val capitale: Double?,
        val commissione: Double?,
        /** True se il capitale è stato ricavato da valore attuale e variazione percentuale. */
        val capitaleCalcolato: Boolean,
    )

    private fun num(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        return when (val v = o.get(key)) {
            is Number -> v.toDouble().takeIf { it.isFinite() }
            else -> InvestCalc.parseDecimal(v.toString())
        }
    }

    /** Legge la risposta dell'AI. Il capitale, se non è scritto, si ricava da valore attuale e variazione %. */
    fun parseImport(raw: String): Imported {
        val clean = raw.replace("```json", "").replace("```", "").trim()
        val a = clean.indexOf('{')
        val b = clean.lastIndexOf('}')
        require(a >= 0 && b > a) { "Non riesco a leggere lo screenshot. Riprova, o inserisci i dati a mano." }
        val o = JSONObject(clean.substring(a, b + 1))
        require(!o.has("errore")) { "Questo non sembra lo screenshot di un titolo." }
        val explicit = num(o, "capitale_investito")?.takeIf { it > 0.0 }
        val v = num(o, "valore_attuale")
        val p = num(o, "variazione_percentuale")
        val derived = if (explicit == null && v != null && p != null) InvestCalc.capitaleDaValoreEPercentuale(v, p) else null
        val ticker = o.optString("ticker").trim().uppercase().takeIf { !o.isNull("ticker") }.orEmpty()
        val nome = o.optString("nome").trim().takeIf { !o.isNull("nome") && it != "null" }.orEmpty()
        val valuta = o.optString("valuta").trim().uppercase().takeIf { it == "USD" || it == "EUR" }
        // Se l'AI restituisce una quota numerica, la normalizziamo senza notazione esponenziale
        // prima della stessa convalida usata nel form. I valori invalidi restano da compilare.
        val quote = (if (!o.has("quote") || o.isNull("quote")) null else when (val value = o.get("quote")) {
            is Number -> num(o, "quote")?.let { InvestCalc.parseQuote(InvestCalc.quote(it)) }
            else -> InvestCalc.parseQuote(value.toString())
        })?.takeIf { it > 0.0 }
        val data = Imported(
            ticker = ticker,
            nome = nome,
            valuta = valuta,
            quote = quote,
            capitale = explicit ?: derived,
            commissione = num(o, "commissione_vendita")?.takeIf { it >= 0.0 },
            capitaleCalcolato = explicit == null && derived != null,
        )
        require(data.ticker.isNotEmpty() || data.quote != null || data.capitale != null) {
            "Nello screenshot non trovo né il titolo né le quote. Riprova con la schermata del titolo."
        }
        return data
    }

}
