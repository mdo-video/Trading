package it.mdovideo.trading


import androidx.compose.runtime.saveable.rememberSaveable

import androidx.compose.foundation.clickable

import androidx.compose.foundation.layout.fillMaxHeight

import androidx.compose.foundation.layout.widthIn

import androidx.compose.foundation.layout.heightIn

import android.Manifest
import android.app.Activity
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** Una posizione con prezzo e conti già fatti. [price] è null se né online né a mano si conosce. */
private class PosRow(val inv: Investimento, val price: Double?, val manual: Boolean, val importi: Importi?, val esito: Esito?, val onlineName: String, val oggiPerc: Double? = null)

private fun stamp(at: Long): String {
    val d = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    return String.format("%02d/%02d %02d:%02d", d.dayOfMonth, d.monthValue, d.hour, d.minute)
}

@Composable
internal fun amountColor(v: Double): Color {
    val cs = MaterialTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    return when {
        v > 0.0 -> if (dark) Color(0xFF66BB6A) else Color(0xFF2E7D32)
        v < 0.0 -> cs.error
        else -> cs.onSurface
    }
}

/** Riga "etichetta … valore": l'etichetta può andare a capo, il valore resta a destra. */
@Composable
private fun Line(label: String, value: String, color: Color = Color.Unspecified, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.weight(1.3f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.End,
        )
    }
}

private fun findActivity(ctx: android.content.Context): ComponentActivity? =
    generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<ComponentActivity>().firstOrNull()

/**
 * La sezione Investimenti. Se il blocco è acceso (e il telefono ha un blocco schermo) chiede impronta o, in alternativa, PIN,
 * sequenza o password; resta sbloccata mentre la sezione è aperta e per un minuto dopo che esci.
 */
@Composable
fun InvestmentsScreen(store: Store, items: List<Investimento>, onChange: (List<Investimento>) -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { findActivity(context) }
    val lockAvailable = remember(context) { BiometricAuth.available(context) }
    var lockSetting by remember { mutableStateOf(store.investLock) }
    val lockOn = lockSetting && lockAvailable
    var locked by remember { mutableStateOf(lockOn && !InvestLock.open(System.currentTimeMillis())) }
    var lockMessage by remember { mutableStateOf<String?>(null) }

    val credential = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            InvestLock.unlock()
            locked = false
            lockMessage = null
        }
    }
    fun authenticate() {
        val act = activity
        if (act == null) {
            lockMessage = "Non riesco ad aprire la richiesta di sblocco."
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            BiometricAuth.prompt(
                act,
                onSuccess = { InvestLock.unlock(); locked = false; lockMessage = null },
                onError = { code, msg -> lockMessage = if (BiometricAuth.isCancel(code) || msg.isBlank()) null else msg },
            )
        } else {
            val i = BiometricAuth.credentialIntent(context)
            if (i != null) credential.launch(i) else lockMessage = "Non riesco ad aprire la richiesta di sblocco."
        }
    }

    // Uscendo dalla sezione o dall'app parte il minuto di tolleranza; rientrando dopo più di un minuto si richiede lo sblocco.
    DisposableEffect(activity, lockOn) {
        val owner = activity
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> InvestLock.leave(System.currentTimeMillis())
                Lifecycle.Event.ON_START -> {
                    if (lockOn && !InvestLock.open(System.currentTimeMillis())) locked = true
                }
                else -> {}
            }
        }
        owner?.lifecycle?.addObserver(obs)
        onDispose {
            owner?.lifecycle?.removeObserver(obs)
            InvestLock.leave(System.currentTimeMillis())
        }
    }
    LaunchedEffect(locked) { if (locked) authenticate() }

    if (lockOn && locked) {
        LockedScreen(lockMessage, onUnlock = { authenticate() })
    } else {
        InvestmentsContent(
            store, items, onChange,
            lockSetting = lockSetting,
            lockAvailable = lockAvailable,
            onLockSetting = {
                lockSetting = it
                store.investLock = it
                if (it) InvestLock.unlock() // sei appena stato riconosciuto: non richiederlo subito
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LockedScreen(message: String?, onUnlock: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Scaffold(
        containerColor = cs.background,
        topBar = { TopAppBar(title = { Text("Trading") }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)) },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(56.dp), tint = cs.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text("Trading protetta", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text("Usa l'impronta o, in alternativa, il PIN del telefono.", color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
            message?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = cs.error, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(20.dp))
            Button(onClick = onUnlock) { Text("Sblocca") }
        }
    }
}

/**
 * Portafoglio azionario: prezzi e cambio EUR/USD si aggiornano da soli (HTTP, nessun token AI), i conti dicono quanto
 * resterebbe in tasca vendendo adesso, con l'imposta sostitutiva italiana del 26% sulle plusvalenze.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InvestmentsContent(
    store: Store,
    items: List<Investimento>,
    onChange: (List<Investimento>) -> Unit,
    lockSetting: Boolean,
    lockAvailable: Boolean,
    onLockSetting: (Boolean) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var reportOn by remember { mutableStateOf(store.investReport) }
    var reportMinutes by remember { mutableIntStateOf(store.investReportMinutes) }
    var pickingTime by remember { mutableStateOf(false) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun applyReport() {
        Reminders.rescheduleAll(context, store)
    }
    fun setReport(on: Boolean) {
        reportOn = on
        store.investReport = on
        if (on && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        applyReport()
    }

    var sortMode by remember { mutableStateOf(InvestSort.fromKey(store.investSort)) }
    var portfolioDetails by rememberSaveable { mutableStateOf(false) }

    var market by remember { mutableStateOf(store.marketSnapshot()) }
    var running by remember { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf<String?>(null) }

    var choosing by remember { mutableStateOf(false) }
    // Il modulo aperto: null = chiuso; editing null = investimento nuovo.
    var formOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Investimento?>(null) }
    var deleting by remember { mutableStateOf<Investimento?>(null) }

    var importing by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    var imported by remember { mutableStateOf<InvestTools.Imported?>(null) }

    fun refresh() {
        scope.launch {
            running++
            val r = InvestTools.refresh(items.map { it.ticker }, market)
            market = r.snapshot
            withContext(Dispatchers.IO) { store.saveMarketSnapshot(r.snapshot) }
            notice = buildList {
                if (r.cambioFallito) add("cambio EUR/USD")
                addAll(r.tickerFalliti)
            }.takeIf { it.isNotEmpty() }?.let { "Non riesco ad aggiornare: " + it.joinToString(", ") + ". Uso l'ultimo valore valido (o il prezzo scritto a mano)." }
            running--
        }
    }
    // All'apertura e ogni volta che cambia l'elenco dei ticker.
    LaunchedEffect(items.map { it.ticker }) { refresh() }

    fun process(uri: Uri) {
        scope.launch {
            importing = true
            importError = null
            val bmp = withContext(Dispatchers.IO) { ImageUtils.load(context, uri, maxSide = 2400) }
            if (bmp == null) importError = "Non riesco ad aprire l'immagine."
            else try {
                RevolutOcr.read(bmp).onSuccess { imported = it }
                    .onFailure { importError = it.message ?: "Non riesco a leggere lo screenshot. Riprova." }
            } finally { bmp.recycle() }
            importing = false
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) process(uri) }
    fun pickImage() {
        pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    var backupImport by remember { mutableStateOf<List<Investimento>?>(null) }
    var backupNotice by remember { mutableStateOf<String?>(null) }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        require(out.size() + n <= 20_000_000) { "File troppo grande." }
                        out.write(buffer, 0, n)
                    }
                    out.toString("UTF-8")
                } ?: error("File non leggibile.")
                TradingBackup.read(raw)
            } }
            result.onSuccess { backupImport = it; backupNotice = null }
                .onFailure { backupNotice = it.message ?: "Backup non leggibile." }
        }
    }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                context.contentResolver.openOutputStream(uri)?.use {
                    it.write(TradingBackup.write(items).toByteArray(Charsets.UTF_8))
                } ?: error("File non scrivibile.")
            } }
            backupNotice = if (result.isSuccess) "Backup Trading salvato." else "Non riesco a salvare il backup."
        }
    }

    // ---- Conti -------------------------------------------------------------------------------------------------
    val eurUsd = market.cambio?.prezzo?.takeIf { it.isFinite() && it > 0.0 }
    val rows = items.map { inv ->
        val online = market.prezzi[inv.ticker]
        val price = InvestCalc.prezzoUsato(inv, online?.prezzo)
        val importi = price?.let { InvestCalc.importi(inv, it) }
        PosRow(inv, price, online == null && price != null, importi, importi?.let { InvestCalc.esito(it) }, online?.nome.orEmpty(),
            InvestCalc.variazioneOggiPerc(online?.prezzo, online?.ieri))
    }
    val priced = rows.filter { it.importi != null }
    val capitale = InvestCalc.capitalePortafoglio(items, eurUsd)
    val capitaleLabel = capitale.totaleEuro?.let { InvestCalc.money(it.toDouble(), "EUR") } ?: listOfNotNull(
        capitale.euro.takeIf { it.signum() != 0 }?.let { InvestCalc.money(it.toDouble(), "EUR") },
        capitale.dollari.takeIf { it.signum() != 0 }?.let { InvestCalc.money(it.toDouble(), "USD") },
    ).joinToString(" + ")
    val needsFx = priced.any { it.inv.valuta == "USD" } && eurUsd == null
    fun toEur(v: Double, valuta: String): Double = InvestCalc.toEuro(v, valuta, eurUsd ?: 1.0)
    val totalEur: Esito? = if (priced.isEmpty() || needsFx) null else
        InvestCalc.esito(priced.fold(Importi.ZERO) { a, r -> a + r.importi!!.inEuro(r.inv.valuta, eurUsd ?: 1.0) })
    val totalUsd: Esito? = priced.filter { it.inv.valuta == "USD" }.takeIf { it.isNotEmpty() }
        ?.let { l -> InvestCalc.esito(l.fold(Importi.ZERO) { a, r -> a + r.importi!! }) }
    val totalEurOnly: Esito? = priced.filter { it.inv.valuta == "EUR" }.takeIf { it.isNotEmpty() }
        ?.let { l -> InvestCalc.esito(l.fold(Importi.ZERO) { a, r -> a + r.importi!! }) }

    Scaffold(
        containerColor = cs.background,
        topBar = {
            TopAppBar(
                title = { Text("Trading", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) },
                actions = {
                    if (running > 0) {
                        CircularProgressIndicator(Modifier.padding(end = 14.dp).size(22.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = { refresh() }) { Icon(Icons.Filled.Refresh, contentDescription = "Aggiorna prezzi") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---- Riepilogo ----
            Column(
                Modifier.fillMaxWidth().prismaFluid(22.dp, cs.surfaceContainerHigh, hero = true).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Portafoglio", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(items.size.toString() + " titoli", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                }
                if (items.isEmpty()) {
                    Text("Nessun investimento: aggiungine uno per vedere quanto incasseresti vendendo adesso.", color = cs.onSurfaceVariant)
                } else if (totalEur != null) {
                    Text("Valore attuale", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    Text(InvestCalc.money(totalEur.valoreLordo, "EUR"), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    Column(Modifier.fillMaxWidth().prismaFluid(16.dp, cs.surfaceContainer, hero = false).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Line("Capitale investito", capitaleLabel, bold = true)
                    Line(
                        if (totalEur.risultatoNetto >= 0.0) "Guadagno netto reale" else "Perdita netta reale",
                        InvestCalc.moneyNoSign(totalEur.risultatoNetto, "EUR"),
                        amountColor(totalEur.risultatoNetto), bold = true,
                    )
                    Line("Totale netto in tasca", InvestCalc.money(totalEur.totaleInTasca, "EUR"), bold = true)
                    }
                    TextButton(onClick = { portfolioDetails = !portfolioDetails }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (portfolioDetails) "Nascondi dettagli fiscali e valutari" else "Dettagli fiscali e valutari")
                    }
                    if (portfolioDetails) {
                    if (totalEur.inPlusvalenza) Line("Tassa 26% stimata", InvestCalc.money(totalEur.tassa, "EUR"))
                    else if (totalEur.minusvalenzaCompensabile > 0.0) Line("Minusvalenza compensabile", InvestCalc.money(totalEur.minusvalenzaCompensabile, "EUR"))
                    totalUsd?.let { Line("In dollari: valore · netto", InvestCalc.money(it.valoreLordo, "USD") + " · " + InvestCalc.moneyNoSign(it.risultatoNetto, "USD")) }
                    if (totalUsd != null && totalEurOnly != null) {
                        Line("In euro (titoli in €): valore · netto", InvestCalc.money(totalEurOnly.valoreLordo, "EUR") + " · " + InvestCalc.moneyNoSign(totalEurOnly.risultatoNetto, "EUR"))
                    }
                    Text(
                        "Netto già dopo commissioni di vendita e tassa; se vendi tutto insieme le minusvalenze compensano le plusvalenze.",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                    }
                } else if (priced.isNotEmpty()) {
                    Line("Capitale investito", capitaleLabel, bold = true)
                    Text("Cambio EUR/USD non disponibile: non posso convertire in euro i titoli in dollari. Riprova ad aggiornare.", color = cs.error)
                    totalUsd?.let { Line("In dollari: valore · netto", InvestCalc.money(it.valoreLordo, "USD") + " · " + InvestCalc.moneyNoSign(it.risultatoNetto, "USD")) }
                } else {
                    Line("Capitale investito", capitaleLabel, bold = true)
                    Text("Prezzi non ancora disponibili.", color = cs.onSurfaceVariant)
                }
                if (items.isNotEmpty() && capitale.dollari.signum() != 0 && capitale.totaleEuro != null) {
                    Text("Capitale in dollari convertito al cambio attuale.", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
                if (priced.isNotEmpty() && priced.size < items.size) {
                    Text("Valore e netto calcolati su ${priced.size} di ${items.size} titoli; il capitale comprende tutti i titoli.", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                if (portfolioDetails || totalEur == null) {
                    Line("Cambio EUR/USD", eurUsd?.let { String.format(java.util.Locale.ITALY, "1 € = %.4f $", it) } ?: "non disponibile")
                }
                Text("Aggiornato: " + if (market.aggiornatoAl > 0L) stamp(market.aggiornatoAl) else "mai",
                    style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = cs.error) }
            }

            Button(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Filled.Add, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Aggiungi investimento")
            }

            // ---- Grafico dell'andamento (segue l'ordine scelto in "Ordina per") ----
            val sorted = InvestSorting.sort(
                rows, sortMode,
                name = { InvestCalc.nomeMostrato(it.inv, it.onlineName).ifBlank { it.inv.ticker } },
                perc = { it.esito?.variazionePerc },
            )
            if (rows.any { it.esito != null }) {
                InvestChart(sorted.all.map { ChartBar(it.inv.ticker, it.esito?.variazionePerc, it.oggiPerc) })
            }

            // ---- Ordinamento ----
            if (rows.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.SwapVert, null, Modifier.size(16.dp), tint = cs.onSurfaceVariant)
                        Text("Ordina per", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    }
                    // Chip larghi quanto il testo (Material 3): se lo schermo è stretto la riga scorre, il testo non si taglia.
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        InvestSort.entries.forEach { m ->
                            FilterChip(
                                selected = sortMode == m,
                                onClick = { sortMode = m; store.investSort = m.key },
                                label = { Text(m.label, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                }
            }

            // ---- Investimenti ----
            @Composable
            fun card(r: PosRow) = PositionCard(
                r, eurUsd,
                onEdit = { editing = r.inv; imported = null; importError = null; formOpen = true },
                onDelete = { deleting = r.inv },
                toEur = ::toEur,
            )
            if (sorted.grouped && rows.size > 1) {
                if (sorted.gains.isNotEmpty()) {
                    GroupHeader("In guadagno · ${sorted.gains.size}", amountColor(1.0))
                    sorted.gains.forEach { card(it) }
                }
                if (sorted.losses.isNotEmpty()) {
                    GroupHeader("In perdita · ${sorted.losses.size}", amountColor(-1.0))
                    sorted.losses.forEach { card(it) }
                }
            } else {
                sorted.all.forEach { card(it) }
            }

            Column(
                Modifier.fillMaxWidth().prismaFluid(20.dp, cs.surfaceContainerHigh).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Resoconto del mattino", fontWeight = FontWeight.SemiBold)
                        Text(
                            "Una notifica con il guadagno o la perdita stimata di ogni titolo.",
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(checked = reportOn, onCheckedChange = { setReport(it) })
                }
                if (reportOn) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Ogni giorno alle", Modifier.weight(1f), color = cs.onSurfaceVariant)
                        TextButton(onClick = { pickingTime = true }) { Text(Reminders.timeLabel(reportMinutes / 60, reportMinutes % 60)) }
                    }
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Blocco con impronta o PIN", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (lockAvailable) "Chiede l'impronta o il PIN del telefono quando apri questa sezione, se sei stato fuori più di un minuto."
                            else "Imposta un blocco schermo sul telefono per poterlo usare.",
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                        )
                    }
                    Switch(checked = lockSetting && lockAvailable, onCheckedChange = { onLockSetting(it) }, enabled = lockAvailable)
                }
            }

            Column(Modifier.fillMaxWidth().prismaFluid(20.dp, cs.surfaceContainerHigh).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Backup portafoglio", fontWeight = FontWeight.SemiBold)
                FilledTonalButton(onClick = { importBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    modifier = Modifier.fillMaxWidth()) { Text("Importa backup Prisma o Trading") }
                TextButton(onClick = { exportBackup.launch("Trading-portafoglio.json") }, modifier = Modifier.fillMaxWidth()) { Text("Esporta backup Trading") }
                backupNotice?.let { Text(it, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            }

            Text(
                "Stima indicativa, non consulenza fiscale: il fisco converte i dollari al cambio del giorno di acquisto e di vendita, " +
                    "qui si usa il cambio di adesso. Le minusvalenze si possono compensare con le plusvalenze entro i 4 anni successivi.",
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    backupImport?.let { importedItems ->
        AlertDialog(onDismissRequest = { backupImport = null },
            title = { Text("Importa portafoglio") },
            text = { Text("Trovati ${importedItems.size} investimenti. Verranno aggiunti quelli non presenti; le posizioni già salvate in Trading non saranno sovrascritte. I dati di Prisma restano invariati.") },
            confirmButton = { TextButton(onClick = {
                val merged = TradingBackup.merge(items, importedItems)
                backupNotice = "${merged.size - items.size} investimenti aggiunti."
                onChange(merged)
                backupImport = null
            }) { Text("Importa") } },
            dismissButton = { TextButton(onClick = { backupImport = null }) { Text("Annulla") } })
    }

    if (pickingTime) {
        val state = rememberTimePickerState(initialHour = reportMinutes / 60, initialMinute = reportMinutes % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickingTime = false },
            confirmButton = {
                TextButton(onClick = {
                    reportMinutes = state.hour * 60 + state.minute
                    store.investReportMinutes = reportMinutes
                    pickingTime = false
                    applyReport()
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickingTime = false }) { Text("Annulla") } },
            text = { TimePicker(state = state) },
        )
    }

    if (choosing) {
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text("Aggiungi investimento") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { choosing = false; editing = null; imported = null; importError = null; formOpen = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Inserisci a mano") }
                    FilledTonalButton(
                        onClick = { choosing = false; editing = null; imported = null; importError = null; formOpen = true; pickImage() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Importa da screenshot")
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { choosing = false }) { Text("Annulla") } },
        )
    }

    if (formOpen) {
        PositionForm(
            initial = editing,
            imported = imported,
            importing = importing,
            importError = importError,
            onPickImage = { pickImage() },
            onImportedUsed = { imported = null },
            onDismiss = { formOpen = false },
            onSave = { saved ->
                val list = if (items.any { it.id == saved.id }) items.map { if (it.id == saved.id) saved else it } else items + saved
                onChange(list)
                formOpen = false
            },
        )
    }

    deleting?.let { d ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Eliminare ${d.ticker}?") },
            text = { Text("L'investimento viene tolto dal portafoglio Trading. Prisma non viene modificata.") },
            confirmButton = { TextButton(onClick = { onChange(items.filter { it.id != d.id }); deleting = null }) { Text("Elimina", color = cs.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Annulla") } },
        )
    }
}

@Composable
private fun GroupHeader(text: String, color: Color) {
    Text(
        text,
        Modifier.padding(start = 4.dp, top = 2.dp),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = color,
    )
}

@Composable
private fun PositionCard(r: PosRow, eurUsd: Double?, onEdit: () -> Unit, onDelete: () -> Unit, toEur: (Double, String) -> Double) {
    val cs = MaterialTheme.colorScheme
    val inv = r.inv
    val e = r.esito
    val usd = inv.valuta == "USD"
    Column(
        Modifier.fillMaxWidth().prismaFluid(22.dp, cs.surfaceContainerHigh).padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // "ANT · Anthropic": il nome è quello scritto da te, altrimenti quello che dice la fonte dei prezzi.
                val nome = InvestCalc.nomeMostrato(inv, r.onlineName)
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(inv.ticker) }
                        if (nome.isNotBlank()) withStyle(SpanStyle(color = cs.onSurfaceVariant)) { append("  ·  " + nome) }
                    },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                // Se il nome che hai scritto non c'entra con quello della fonte, il prezzo potrebbe essere di un'altra azienda.
                if (InvestCalc.nomeDiverso(inv.nomeAzienda, r.onlineName)) {
                    Text(
                        "Attenzione: il prezzo arriva da «" + InvestCalc.cleanName(r.onlineName) + "», controlla il ticker o scrivi il prezzo a mano.",
                        style = MaterialTheme.typography.bodySmall, color = cs.error,
                    )
                }
            }
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Modifica ${inv.ticker}") }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Elimina ${inv.ticker}") }
        }
        Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Line("Quote", InvestCalc.quote(inv.quotePossedute))
            if (r.price == null) {
                Line("Prezzo attuale", "non disponibile", cs.error)
                Text(
                    "Il ticker non risulta online: controllalo, oppure scrivi un prezzo a mano (Modifica).",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                )
            } else {
                Line("Prezzo attuale", InvestCalc.money(r.price, inv.valuta) + if (r.manual) " (a mano)" else "")
            }
            Line("Capitale investito", InvestCalc.money(inv.capitaleInvestito, inv.valuta))
            if (inv.commissioneVenditaStimata > 0.0) Line("Commissione vendita", InvestCalc.money(inv.commissioneVenditaStimata, inv.valuta))
            if (e != null) {
                Line(
                    "Differenza lorda",
                    InvestCalc.moneyNoSign(e.differenzaLorda, inv.valuta) + " (" + InvestCalc.percent(e.variazionePerc) + ")",
                    amountColor(e.differenzaLorda),
                )
                if (e.inPlusvalenza) Line("Tassa 26%", InvestCalc.money(e.tassa, inv.valuta))
                else if (e.minusvalenzaCompensabile > 0.0) Line("Minusvalenza compensabile", InvestCalc.money(e.minusvalenzaCompensabile, inv.valuta))

                // I due numeri che contano, in euro (con il cambio applicato se il titolo è in dollari).
                val showEur = !usd || eurUsd != null
                val curr = if (showEur) "EUR" else inv.valuta
                fun conv(v: Double) = if (showEur) toEur(v, inv.valuta) else v
                Column(
                    Modifier.fillMaxWidth().prismaFluid(14.dp, cs.surfaceContainerHighest).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Line(
                        if (e.risultatoNetto >= 0.0) "Guadagno netto reale" else "Perdita netta reale",
                        InvestCalc.moneyNoSign(conv(e.risultatoNetto), curr), amountColor(e.risultatoNetto), bold = true,
                    )
                    Line("Totale netto in tasca", InvestCalc.money(conv(e.totaleInTasca), curr), bold = true)
                    if (usd && eurUsd != null) {
                        Text(
                            String.format(java.util.Locale.ITALY, "Cambio applicato 1 € = %.4f $ · in dollari: %s netto, %s in tasca", eurUsd,
                                InvestCalc.moneyNoSign(e.risultatoNetto, "USD"), InvestCalc.money(e.totaleInTasca, "USD")),
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                        )
                    } else if (usd) {
                        Text("Cambio EUR/USD non disponibile: importi in dollari.", style = MaterialTheme.typography.bodySmall, color = cs.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun PositionForm(
    initial: Investimento?,
    imported: InvestTools.Imported?,
    importing: Boolean,
    importError: String?,
    onPickImage: () -> Unit,
    onImportedUsed: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (Investimento) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var nome by remember { mutableStateOf(initial?.nomeAzienda.orEmpty()) }
    var ticker by remember { mutableStateOf(initial?.ticker.orEmpty()) }
    var valuta by remember { mutableStateOf(initial?.valuta ?: "USD") }
    var quote by remember { mutableStateOf(InvestCalc.quoteField(initial?.quotePossedute)) }
    var capitale by remember { mutableStateOf(InvestCalc.field(initial?.capitaleInvestito)) }
    var commissione by remember { mutableStateOf(initial?.commissioneVenditaStimata?.takeIf { it > 0.0 }?.let { InvestCalc.field(it) }.orEmpty()) }
    var prezzo by remember { mutableStateOf(InvestCalc.field(initial?.prezzoManuale)) }
    var error by remember { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }

    // Lo screenshot letto dall'AI precompila i campi; si controlla e si conferma con "Salva".
    LaunchedEffect(imported) {
        val i = imported ?: return@LaunchedEffect
        if (initial != null && i.ticker.isNotBlank() && !initial.ticker.equals(i.ticker, ignoreCase = true)) {
            error = "Lo screenshot è di ${i.ticker}, non di ${initial.ticker}. Nessun valore è stato modificato."
            onImportedUsed()
            return@LaunchedEffect
        }
        if (i.ticker.isNotBlank()) ticker = i.ticker
        if (i.nome.isNotBlank()) nome = i.nome
        i.valuta?.let { valuta = it }
        i.quote?.let { quote = InvestCalc.quoteField(it) }
        i.capitale?.let { capitale = InvestCalc.field(it) }
        i.commissione?.let { commissione = InvestCalc.field(it) }
        hint = "Letto dallo screenshot: controlla i valori prima di salvare. I campi non visibili restano invariati." +
            if (i.capitaleCalcolato) " Il capitale è ricavato da valore attuale e variazione %." else ""
        error = null
        onImportedUsed()
    }

    val keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Nuovo investimento" else "Modifica ${initial.ticker}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onPickImage, enabled = !importing, modifier = Modifier.fillMaxWidth()) {
                    if (importing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (importing) "Leggo lo screenshot…" else "Importa da screenshot")
                }
                importError?.let {
                    Text(it, color = cs.error, style = MaterialTheme.typography.bodySmall)
                }
                hint?.let { Text(it, color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                OutlinedTextField(nome, { nome = it }, label = { Text("Azienda") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    ticker, { ticker = it.uppercase().filter { c -> !c.isWhitespace() } },
                    label = { Text("Ticker (es. AAPL, NVDA)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Valuta", color = cs.onSurfaceVariant)
                    FilterChip(selected = valuta == "USD", onClick = { valuta = "USD" }, label = { Text("USD") })
                    FilterChip(selected = valuta == "EUR", onClick = { valuta = "EUR" }, label = { Text("EUR") })
                }
                OutlinedTextField(quote, { quote = it }, label = { Text("Quote possedute (fino a 8 decimali)") }, singleLine = true, keyboardOptions = keyboard, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(capitale, { capitale = it }, label = { Text("Capitale investito (${if (valuta == "USD") "$" else "€"})") }, singleLine = true, keyboardOptions = keyboard, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(commissione, { commissione = it }, label = { Text("Commissione vendita (${if (valuta == "USD") "$" else "€"})") }, placeholder = { Text("0,00 (opzionale)") }, singleLine = true, keyboardOptions = keyboard, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    prezzo, { prezzo = it }, label = { Text("Prezzo a mano (solo se il ticker non si trova online)") },
                    singleLine = true, keyboardOptions = keyboard, modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val q = InvestCalc.parseQuote(quote)
                val c = InvestCalc.parseDecimal(capitale)
                val f = if (commissione.isBlank()) 0.0 else InvestCalc.parseDecimal(commissione)
                val pm = if (prezzo.isBlank()) null else InvestCalc.parseDecimal(prezzo)
                error = when {
                    ticker.isBlank() -> "Scrivi il ticker."
                    q == null || q <= 0.0 -> "Inserisci quote maggiori di zero, con massimo 8 decimali (punto o virgola)."
                    c == null || c < 0.0 -> "Scrivi il capitale investito."
                    f == null || f < 0.0 -> "La commissione non è un numero valido."
                    prezzo.isNotBlank() && (pm == null || pm <= 0.0) -> "Il prezzo a mano non è un numero valido."
                    else -> null
                }
                if (error == null && q != null && c != null && f != null) {
                    onSave(
                        Investimento(
                            id = initial?.id ?: UUID.randomUUID().toString(),
                            nomeAzienda = nome.trim(),
                            ticker = ticker.trim().uppercase(),
                            valuta = valuta,
                            quotePossedute = q,
                            capitaleInvestito = c,
                            commissioneVenditaStimata = f,
                            prezzoManuale = pm,
                            updatedAt = System.currentTimeMillis(),
                        ),
                    )
                }
            }) { Text("Salva") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla") } },
    )
}

