package it.mdovideo.trading

import android.content.Context

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("trading", Context.MODE_PRIVATE)
    fun investments() = InvestTools.listFromJson(prefs.getString("investimenti", null))
    fun saveInvestments(items: List<Investimento>) { prefs.edit().putString("investimenti", InvestTools.listToJson(items)).apply() }
    fun marketSnapshot() = InvestTools.snapshotFromJson(prefs.getString("invest_market", null))
    fun saveMarketSnapshot(snapshot: MarketSnapshot) { prefs.edit().putString("invest_market", InvestTools.snapshotToJson(snapshot)).apply() }
    var investReport: Boolean
        get() = prefs.getBoolean("invest_report", false)
        set(v) { prefs.edit().putBoolean("invest_report", v).apply() }
    var investReportMinutes: Int
        get() = prefs.getInt("invest_report_min", 510)
        set(v) { prefs.edit().putInt("invest_report_min", v.coerceIn(0, 1439)).apply() }
    var investSort: String
        get() = prefs.getString("invest_sort", "gain") ?: "gain"
        set(v) { prefs.edit().putString("invest_sort", v).apply() }
    var investLock: Boolean
        get() = prefs.getBoolean("invest_lock", true)
        set(v) { prefs.edit().putBoolean("invest_lock", v).apply() }
}
