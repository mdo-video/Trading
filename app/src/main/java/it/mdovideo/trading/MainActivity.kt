package it.mdovideo.trading

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = Store(applicationContext)
        Reminders.rescheduleAll(this, store)
        setContent {
            var items by remember { mutableStateOf(store.investments()) }
            PrismaTheme(dark = isSystemInDarkTheme(), dynamic = false, palette = 2, amoled = true) {
                InvestmentsScreen(store, items) {
                    store.saveInvestments(it)
                    items = it
                }
            }
        }
    }
}
