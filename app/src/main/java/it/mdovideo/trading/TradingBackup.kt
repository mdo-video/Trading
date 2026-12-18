package it.mdovideo.trading

import org.json.JSONArray
import org.json.JSONObject

object TradingBackup {
    fun write(items: List<Investimento>): String =
        JSONObject().put("app", "Trading").put("investimenti", JSONArray(InvestTools.listToJson(items))).toString(2)

    fun read(raw: String): List<Investimento> {
        val root = JSONObject(raw.trim().removePrefix("\uFEFF"))
        val data = when (root.optString("app")) {
            "Prisma" -> root.optJSONObject("blocks")?.optJSONObject("investimenti")?.optString("j")
            "Trading" -> root.optJSONArray("investimenti")?.toString()
            else -> null
        }
        require(!data.isNullOrBlank()) { "Il backup non contiene il portafoglio Prisma o Trading." }
        val arr = JSONArray(data)
        val items = InvestTools.listFromJson(data)
        require(items.size == arr.length() && items.all { it.quotePossedute > 0.0 }) { "Il backup contiene posizioni non valide." }
        require(items.isNotEmpty()) { "Il portafoglio nel backup è vuoto." }
        return items
    }
    fun merge(current: List<Investimento>, incoming: List<Investimento>): List<Investimento> {
        val ids = current.mapTo(mutableSetOf()) { it.id }
        return current + incoming.filter { ids.add(it.id) }
    }
}
