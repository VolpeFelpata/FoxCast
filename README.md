<div align="center">

# 🦊 FoxCast

**Naviga sul telefono. Guarda sul grande schermo.**

Browser Android basato sul motore di Firefox che invia i video a iPad, TV, computer e altri dispositivi della tua rete Wi-Fi, senza installare nulla sul ricevitore.

![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?logo=kotlin&logoColor=white)
![GeckoView](https://img.shields.io/badge/Engine-GeckoView-FF7139?logo=firefoxbrowser&logoColor=white)

</div>

---

## ✨ Funzionalità

### 🌐 Browser
- Motore **GeckoView**, lo stesso di Firefox
- Barra degli indirizzi che segue il dito e schede a riquadri
- Menu a tendina nativi e supporto alle estensioni Firefox (`.xpi`)
- Rilevamento automatico di video e sottotitoli

### 📺 Trasmissione
- Abbinamento con un **codice a 4 cifre**, ricordato tra un avvio e l'altro
- Player web per **HLS**, **DASH**, **MP4** e dirette **MPEG-TS**
- Video **YouTube** tramite il player ufficiale incorporato
- Proxy locale per le sorgenti HLS, MP4 e TS che non si aprono direttamente
- Schermo intero, anche su iPad

### 📋 Liste personali
- Link **M3U / M3U8** o account **Xtream**
- Canali in diretta, film e serie TV con stagioni ed episodi (serie via Xtream)
- Categorie, ricerca e preferiti
- Aggiornamento a ogni avvio, con copia salvata se il server non risponde

### 💬 Sottotitoli e audio
- Scelta delle tracce audio e dei sottotitoli
- File esterni `.srt`, `.vtt`, `.zip` con regolazione della sincronia
- Carattere, stile, dimensione, colori, opacità, bordo e posizione
- Stile modificabile dal player e dal telecomando

### 🎛️ Controllo
- Telecomando integrato nell'app
- Comandi nella notifica e nella schermata di blocco
- Riproduzione mantenuta attiva con il telefono in standby

---

## 🚀 Installazione

### Da una release
Scarica l'APK (`arm64`) dalla sezione **Releases** e installalo.

### Compilazione
- **Prova:** Actions → **Build FoxCast APK** → Run workflow
- **Release firmata:** configura i secret `KEYSTORE_BASE64` e `KEYSTORE_PASSWORD` (alias della chiave: `foxcast`), poi Actions → **Release FoxCast** → Run workflow

### Pagina di abbinamento
**Settings → Pages** → Branch `main`, cartella `/docs` → **Save**

---

## 📖 Come si usa

1. Collega telefono e ricevitore alla **stessa rete Wi-Fi**.
2. Sul ricevitore apri la pagina di abbinamento.
3. Sul telefono tocca **Connetti TV** e inserisci il codice.
4. Avvia un video, tocca **Video** e invialo, oppure scegli un contenuto da **Liste**.
5. Alla richiesta di ignorare l'ottimizzazione della batteria, consenti.

---

## ⚠️ Limiti

- DASH richiede un server che consenta l'accesso diretto (CORS). I contenuti con DRM non sono supportati.
- Con YouTube i comandi di qualità e sottotitoli sono quelli del player ufficiale, e alcuni video non permettono l'incorporamento.
- MKV, AVI, video MPEG-2 e audio AC3 potrebbero non essere riprodotti dal browser.
- A schermo intero su iPad e iPhone i sottotitoli usano lo stile di sistema.

## 🔒 Privacy

- Le credenziali delle liste sono salvate sul telefono senza cifratura.
- Il codice di abbinamento e l'indirizzo locale transitano tramite [ntfy.sh](https://ntfy.sh).

## ⚖️ Uso responsabile

FoxCast non include né distribuisce alcun contenuto. Usalo solo con video e liste per cui hai il diritto di accesso.
