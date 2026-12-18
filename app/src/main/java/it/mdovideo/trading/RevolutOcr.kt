package it.mdovideo.trading

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Local, deterministic parsing. Never infer the missing numbers from a screenshot. */
object RevolutScreenshot {
    private val holding = Regex("""(?im)\bPosseduti\s*:\s*([0-9]+(?:[.,][0-9]{1,8})?)(?![0-9.,])""")
    private val transaction = Regex("""(?im)^\s*(Vendi|Acquista)\s+([A-Z0-9][A-Z0-9.\-]{0,14})(?![A-Z0-9.\-])""")
    private val shares = Regex("""(?im)^\s*Azioni\s*:?\s*([0-9]+(?:[.,][0-9]{1,8})?)(?![0-9.,])""")
    private val requested = Regex("""(?im)Numero\s+di\s+quote\s*[:ⓘℹi]*\s*([0-9]+(?:[.,][0-9]{1,8})?)(?![0-9.,])""")
    private val account = Regex("""(?i)intermediazione\s*\(\s*(USD|EUR)\s*\)""")
    private val amount = Regex("""(?im)^\s*Importo\s*:?\s*[-−]?\s*([0-9][0-9.,]*)\s*([\u0024€])""")
    private val saleFee = Regex("""(?i)commissione\s+di\s+([0-9][0-9.,]*)\s*([\u0024€])""")
    private val company = Regex("""(?im)^\s*Azienda\s*:?[^\S\r\n]*([^\r\n]+)""")
    private fun currency(symbol: String?) = when (symbol) {
        "\$" -> "USD"
        "€" -> "EUR"
        else -> null
    }
    private fun positiveQuote(s: String?) = s?.let(InvestCalc::parseQuote)?.takeIf { it > 0.0 }

    fun parse(raw: String): InvestTools.Imported {
        val text = raw.replace('\u00a0', ' ').replace('\u202f', ' ').replace("\r\n", "\n")
        val header = transaction.find(text)
            ?: throw IllegalArgumentException("Apri su Revolut la schermata Vendi o la conferma di acquisto e riprova.")
        val ticker = header.groupValues[2].uppercase()
        val isSale = header.groupValues[1].equals("Vendi", ignoreCase = true)
        val ownedMatch = holding.find(text)
        val quote = positiveQuote(if (isSale) ownedMatch?.groupValues?.get(1) else shares.find(text)?.groupValues?.get(1))
            ?: throw IllegalArgumentException("Non riesco a leggere tutte le quote. Usa uno screenshot nitido, con Posseduti o Azioni visibile.")
        val accountCurrency = account.find(text)?.groupValues?.get(1)?.uppercase()
        if (isSale) {
            // Posseduti gives the full holding; the large field is zero or a partial sale.
            val sameLine = ownedMatch?.let { text.substring(it.range.last + 1).substringBefore('\n') }.orEmpty()
            val unitCurrency = currency(Regex("""[\u0024€]""").find(sameLine)?.value)
            val actualCurrency = accountCurrency ?: unitCurrency
            val orderQuote = positiveQuote(requested.find(text)?.groupValues?.get(1))
            val feeMatch = saleFee.find(text)
            val fee = if (orderQuote == quote && feeMatch != null &&
                actualCurrency != null && currency(feeMatch.groupValues[2]) == actualCurrency)
                InvestCalc.parseDecimal(feeMatch.groupValues[1])?.takeIf { it >= 0.0 }
            else null
            return InvestTools.Imported(ticker, "", actualCurrency, quote, null, fee, false)
        }
        // In the purchase confirmation the amount paid includes any acquisition fee.
        val total = amount.find(text)
        val amountCurrency = currency(total?.groupValues?.get(2))
        val cost = if (accountCurrency == null || accountCurrency == amountCurrency)
            total?.groupValues?.get(1)?.let(InvestCalc::parseDecimal)?.takeIf { it > 0.0 }
        else null
        val name = company.find(text)?.groupValues?.get(1)?.trim().orEmpty()
        return InvestTools.Imported(ticker, name, accountCurrency ?: amountCurrency, quote, cost, null, false)
    }
}

/** Bundled Latin ML Kit model: OCR on device, no network, API key or Gemma Vision needed. */
object RevolutOcr {
    private data class Located(val text: String, val x: Int, val y: Int, val height: Int)
    private fun rows(text: Text): String {
        val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            line.boundingBox?.let { Located(line.text, it.left, it.centerY(), it.height()) }
        }.sortedBy { it.y }
        val grouped = mutableListOf<MutableList<Located>>()
        for (line in lines) {
            val row = grouped.lastOrNull()
            if (row != null && abs(row.first().y - line.y) <= maxOf(4, minOf(row.first().height, line.height) / 2))
                row.add(line)
            else grouped.add(mutableListOf(line))
        }
        return grouped.joinToString("\n") { row -> row.sortedBy { it.x }.joinToString(" ") { it.text } }
    }

    suspend fun read(bitmap: Bitmap): Result<InvestTools.Imported> = withContext(Dispatchers.IO) {
        runCatching {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val text = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 20, TimeUnit.SECONDS)
                // Geometric reading order aligns a label with its right-hand value.
                runCatching { RevolutScreenshot.parse(rows(text)) }
                    .getOrElse { RevolutScreenshot.parse(text.text) }
            } finally {
                recognizer.close()
            }
        }
    }
}
