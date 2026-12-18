package it.mdovideo.trading

import androidx.compose.foundation.layout.fillMaxHeight

import androidx.compose.foundation.layout.heightIn

import androidx.compose.ui.graphics.lerp

import androidx.compose.ui.graphics.Brush

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.abs

/** Una barra del grafico: [totale] = differenza lorda % dall'acquisto, [oggi] = variazione % rispetto a ieri (null = non nota). */
data class ChartBar(val ticker: String, val totale: Double?, val oggi: Double?)

/** Come si divide l'altezza del grafico: [up] dp sopra lo zero, [down] dp sotto, [perPoint] dp per ogni punto percentuale. */
class ChartLayout(val up: Float, val down: Float, val perPoint: Float)

/** I conti del grafico, senza niente di grafico così si provano con i test. */
object InvestChartMath {
    /**
     * La scala è una sola per tutte le barre (così "+8%" e "-8%" sono lunghe uguali), ma l'altezza sopra e sotto lo zero
     * si divide secondo i dati: se i negativi sono piccoli non resta mezzo grafico vuoto.
     */
    fun layout(values: List<Double?>, total: Float = 160f, minHalf: Float = 24f, pad: Float = 4f): ChartLayout {
        val up = values.filterNotNull().filter { it > 0.0 }.maxOrNull() ?: 0.0
        val dn = values.filterNotNull().filter { it < 0.0 }.maxOfOrNull { -it } ?: 0.0
        if (up + dn <= 0.0) return ChartLayout(total / 2, total / 2, 0f)
        var u = (total * up / (up + dn)).toFloat()
        var d = total - u
        if (u < minHalf) { u = minHalf; d = total - minHalf }
        if (d < minHalf) { d = minHalf; u = total - minHalf }
        val limits = buildList {
            if (up > 0.0) add((u - pad) / up)
            if (dn > 0.0) add((d - pad) / dn)
        }
        return ChartLayout(u, d, limits.min().toFloat())
    }

    /** "+33,01%" / "-28,91%"; "n/d" se il valore non si conosce. [decimals] = cifre decimali. */
    fun pct(v: Double?, decimals: Int = 2): String = if (v == null) "n/d" else String.format(Locale.ITALY, "%+." + decimals + "f%%", v)

    /** "▲2,10%" / "▼3,20%"; "n/d" se il valore non si conosce. */
    fun arrow(v: Double?, decimals: Int = 2): String =
        if (v == null) "n/d" else (if (v >= 0.0) "▲" else "▼") + String.format(Locale.ITALY, "%." + decimals + "f%%", abs(v))
}

private val BAR_WIDTH = 40.dp
private val BAR_WIDTH_COMPACT = 28.dp
private const val PLOT_HEIGHT = 160f

/** Compact MDO Fluid comparison: same values and periods, explicit signed labels. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvestChart(bars: List<ChartBar>, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    var vista by rememberSaveable { mutableStateOf(0) }
    val oggi = vista == 1
    val values = bars.map { if (oggi) it.oggi else it.totale }
    val scale = (values.filterNotNull().maxOfOrNull { abs(it) } ?: 0.0).coerceAtLeast(0.0001)
    Column(
        modifier.fillMaxWidth().prismaFluid(22.dp, cs.surfaceContainerHigh).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Andamento", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(if (oggi) "Rispetto a ieri" else "Dall'acquisto",
                    style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
            Text(bars.size.toString() + " titoli", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("Dall'acquisto", "Oggi vs ieri").forEachIndexed { i, label ->
                SegmentedButton(
                    selected = vista == i,
                    onClick = { vista = i },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                    colors = SegmentedButtonDefaults.colors(inactiveContainerColor = Color.Transparent),
                ) { Text(label) }
            }
        }
        bars.forEachIndexed { i, b ->
            val v = values[i]
            val other = if (oggi) b.totale else b.oggi
            val tint = if (v == null) cs.onSurfaceVariant else amountColor(v)
            val fraction = ((abs(v ?: 0.0) / scale).toFloat()).coerceIn(0f, 1f)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(b.ticker, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold)
                    Text(InvestChartMath.pct(v), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, color = tint)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(6.dp))
                        .background(cs.onSurfaceVariant.copy(alpha = .10f)), contentAlignment = Alignment.CenterEnd) {
                        if (v != null && v < 0.0) Box(Modifier.fillMaxWidth(fraction).fillMaxHeight()
                            .clip(RoundedCornerShape(6.dp)).background(Brush.horizontalGradient(listOf(tint, lerp(tint, cs.surface, .18f)))))
                    }
                    Box(Modifier.width(1.dp).height(12.dp).background(cs.outline))
                    Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(6.dp))
                        .background(cs.onSurfaceVariant.copy(alpha = .10f)), contentAlignment = Alignment.CenterStart) {
                        if (v != null && v > 0.0) Box(Modifier.fillMaxWidth(fraction).fillMaxHeight()
                            .clip(RoundedCornerShape(6.dp)).background(Brush.horizontalGradient(listOf(lerp(tint, cs.surface, .18f), tint))))
                    }
                }
                Text((if (oggi) "Dall'acquisto: " else "Oggi: ") + InvestChartMath.pct(other),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (other == null) cs.onSurfaceVariant else amountColor(other))
            }
        }
        Text("Le barre condividono la stessa scala. n/d = dato non disponibile.",
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    }
}
