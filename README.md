# Trading
App Android autonoma MDO Fluid ricavata dal modulo Investimenti di Prisma. Prisma non viene modificata.

- Quote fino a 8 decimali, commissione di vendita, stima del netto dopo imposta del 26% e conversione EUR/USD.
- Prezzi, grafico, ordinamento, importazione screenshot Revolut via OCR locale, resoconto opzionale.
- Blocco biometrico o PIN di sistema. I dati sono locali e non condivisi con Prisma.
- In Prisma esporta il backup JSON; in Trading apri "Importa backup Prisma o Trading". Solo il blocco investimenti viene letto, senza ripristinare le altre informazioni. Conferma l'importazione. Le posizioni già presenti (stesso ID) non sono sovrascritte.
- La conversione fiscale mostrata è una stima al cambio corrente, non una dichiarazione fiscale. Le quotazioni e le commissioni effettive possono variare. Nessun ordine di acquisto/vendita viene eseguito.

## Build
GitHub Actions esegue test, compila e pubblica Trading.apk. Il primo rilascio genera una chiave dedicata: il backup PKCS12 è cifrato con una password casuale, a sua volta cifrata con la chiave pubblica di recovery già usata da MDO App Store. Per i futuri aggiornamenti impostare a livello della repository il secret MDO_STORE_RECOVERY_PRIVATE con la chiave privata di recovery originale (oppure TRADING_KEY_BASE64 e TRADING_KEY_PASSWORD con la firma originale); in assenza della firma la CI verifica la build ma non pubblica un APK incompatibile. Non pubblicare mai una chiave privata o password nel codice.
