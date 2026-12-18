package it.mdovideo.trading

/**
 * Stato dello sblocco della sezione Investimenti, solo in memoria: se l'app viene chiusa dal sistema si richiede di nuovo.
 * Resta sbloccata finché la sezione è aperta; uscendo (o mandando l'app in background) si ha [RELOCK_MS] per rientrare senza
 * rifare l'impronta, poi si richiede.
 */
object InvestLock {
    const val RELOCK_MS = 60_000L
    private var unlocked = false
    private var leftAt = 0L // 0 = la sezione è aperta adesso

    /** Chiamata quando si entra o si torna nella sezione: vero se è ancora sbloccata. */
    @Synchronized
    fun open(now: Long): Boolean {
        if (unlocked && (leftAt == 0L || now - leftAt <= RELOCK_MS)) {
            leftAt = 0L
            return true
        }
        unlocked = false
        leftAt = 0L
        return false
    }

    @Synchronized
    fun unlock() {
        unlocked = true
        leftAt = 0L
    }

    /** Chiamata quando si esce dalla sezione o l'app va in background. */
    @Synchronized
    fun leave(now: Long) {
        if (unlocked && leftAt == 0L) leftAt = now
    }

    /** Solo per i test. */
    @Synchronized
    fun reset() {
        unlocked = false
        leftAt = 0L
    }
}
