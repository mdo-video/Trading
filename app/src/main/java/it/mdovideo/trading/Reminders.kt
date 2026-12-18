package it.mdovideo.trading

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.*

object Reminders {
    fun timeLabel(h: Int, m: Int) = String.format(Locale.ITALY, "%02d:%02d", h, m)
    fun rescheduleAll(context: Context, store: Store) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(context, 1, Intent(context, ReportReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        alarm.cancel(pending)
        if (!store.investReport) return
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, store.investReportMinutes / 60)
            set(Calendar.MINUTE, store.investReportMinutes % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        alarm.setInexactRepeating(AlarmManager.RTC_WAKEUP, next.timeInMillis, AlarmManager.INTERVAL_DAY, pending)
    }
}
class ReportReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store(context)
        if (!store.investReport || Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val items = store.investments()
                if (items.isEmpty()) return@launch
                // Usa l'ultima quotazione disponibile, aggiornando quando la rete risponde in tempo.
                val old = store.marketSnapshot()
                val report = withTimeoutOrNull(7_000) {
                    val r = InvestTools.refresh(items.map { it.ticker }, old)
                    store.saveMarketSnapshot(r.snapshot)
                    InvestReport.build(items, r.snapshot, r.cambioFallito || r.tickerFalliti.isNotEmpty())
                } ?: InvestReport.build(items, old, true)
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(NotificationChannel("report", "Resoconto del mattino", NotificationManager.IMPORTANCE_DEFAULT))
                val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                nm.notify(1, Notification.Builder(context, "report").setSmallIcon(android.R.drawable.stat_notify_more)
                    .setContentTitle("Trading · resoconto del mattino").setContentText(report.anteprima())
                    .setStyle(Notification.BigTextStyle().bigText(report.testo())).setContentIntent(open)
                    .setVisibility(Notification.VISIBILITY_SECRET).setAutoCancel(true).build())
            } finally { pending.finish() }
        }
    }
}
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Reminders.rescheduleAll(context, Store(context))
}
