# FoxCast

Progetto Android completo basato su **GeckoView** (motore Firefox) con:
- Icona FoxCast già inclusa (`app/src/main/res/drawable/ic_launcher.png`)
- Estensione sniffer integrata (video + sottotitoli)
- Supporto estensioni Firefox (`.xpi`) tramite `+Ext`
- Proxy HTTP locale (`NanoHTTPD`) con riscrittura `.m3u8`
- Controllo tracce audio e sottotitoli (`.srt`, `.vtt`, `.zip` con sincronizzazione)
- Pagina di accoppiamento TV con codice a 4 cifre (`docs/index.html`)
- Workflow **GitHub Actions** pronto per compilare l'APK online

## Cosa fare dopo aver caricato i file su GitHub
1. Vai su **Settings -> Pages**, seleziona Branch `main` e cartella `/docs`, poi salva.
2. Vai nella scheda **Actions**, apri la build verde **Build FoxCast APK** e scarica `FoxCast-debug-apk`.
