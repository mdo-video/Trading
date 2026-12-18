package it.mdovideo.trading
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class TradingTest {
    private val pos = Investimento("test", "Example", "ZZZ", "USD", 0.12345678, 20.0, 0.50)
    @Test fun precisionAndTax() {
        val x = InvestCalc.esito(InvestCalc.importi(pos, 200.0))
        assertEquals(24.691356, x.valoreLordo, 1e-10)
        assertEquals(4.191356, x.differenzaLorda, 1e-10)
        assertEquals(1.08975256, x.tassa, 1e-10)
        assertEquals(3.10160344, x.risultatoNetto, 1e-10)
        assertEquals(23.10160344, x.totaleInTasca, 1e-10)
        assertEquals("0,12345678", InvestCalc.quoteField(pos.quotePossedute))
        assertEquals(0.0, InvestCalc.esito(InvestCalc.importi(pos, 100.0)).tassa, 0.0)
    }
    @Test fun backupRoundTripAndImportPrisma() {
        assertEquals(listOf(pos), TradingBackup.read(TradingBackup.write(listOf(pos))))
        val prisma = JSONObject().put("app", "Prisma").put("blocks",
            JSONObject().put("investimenti", JSONObject().put("j", InvestTools.listToJson(listOf(pos)))))
        assertEquals(listOf(pos), TradingBackup.read(prisma.toString()))
        assertEquals(listOf(pos), TradingBackup.merge(listOf(pos), listOf(pos.copy(capitaleInvestito = 5.0))))
    }
    @Test fun invalidBackup() {
        assertThrows(IllegalArgumentException::class.java) { TradingBackup.read("""{"app":"Other"}""") }
    }
}
