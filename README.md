# NAO (Nike Adapt Open)

[Italiano](#italiano) | [English](#english)

**Download APK:** [ultima release / latest release](https://github.com/The-Citadel-Mainframe/NAO-Release/releases/latest)

## Italiano

App Android gratuita e open source per controllare le Nike Adapt BB 2.0 via Bluetooth, senza l'app ufficiale non più supportata. Creata da The Citadel. Non affiliata a Nike.

### Requisiti
- Nike Adapt BB 2.0
- Android 8.0 o successivo, con Bluetooth LE

### Installazione
1. Dal telefono, apri [l'ultima release](https://github.com/The-Citadel-Mainframe/NAO-Release/releases/latest) e scarica il file `.apk`.
2. Apri il file e, se richiesto, consenti l'installazione da questa origine.
3. Se hai la versione 1.5, disinstallala prima: la firma è diversa. Preset e pairing vanno rifatti; se la scarpa rifiuta, segui [questa procedura](#se-il-pairing-viene-rifiutato).

### Primo collegamento
1. In **Trova e collega** premi **Cerca scarpe** e concedi i permessi Bluetooth.
2. Collega una scarpa alla volta, scegliendo **Sinistra** o **Destra**. Il lato rilevato è segnato con `*`.
3. Accetta la richiesta di accoppiamento di Android.
4. Quando lo stato è **pairing in corso**, premi un pulsante sulla scarpa entro 30 secondi.
5. Ripeti con l'altra scarpa. Agli avvii successivi NAO si ricollega da sola.

### Funzioni
| Funzione | Descrizione |
|---|---|
| Lacci | **Allarga** e **Stringi**: un tocco = un passo, tenendo premuto si arriva al massimo |
| Entrambe | Comandi e preset su una scarpa o su tutte e due insieme |
| Preset | 3 posizioni salvabili e rinominabili per scarpa, anche da widget |
| Batteria | Livello di ogni scarpa e avviso sotto la soglia scelta |
| Luci | Rosso, verde, blu, bianco, spente |
| Aggiornamenti | Controllo, download e installazione dall'app |
| Avanzate | Log, numero di serie, console comandi |

### Se il pairing viene rifiutato
1. Tieni premuti entrambi i pulsanti della scarpa per 5 secondi e rilasciali quando i LED sono rossi.
2. Tieni premuto un pulsante; quando le luci si accendono premi l'altro 3 volte, fino al verde.
3. Rimuovi la scarpa dalle impostazioni Bluetooth del telefono.
4. Se era già stata collegata a NAO, usa **Avanzate > Dimentica pairing**, poi ricollegala.

### Privacy
Nessun account, pubblicità o statistica. Internet serve solo per gli aggiornamenti da GitHub. Chiavi e preset restano sul telefono.

## English

Free, open-source Android app to control Nike Adapt BB 2.0 shoes over Bluetooth, without the discontinued official app. Created by The Citadel. Not affiliated with Nike.

### Requirements
- Nike Adapt BB 2.0
- Android 8.0 or later, with Bluetooth LE

### Installation
1. On your phone, open the [latest release](https://github.com/The-Citadel-Mainframe/NAO-Release/releases/latest) and download the `.apk` file.
2. Open the file and, if asked, allow installation from this source.
3. If you have version 1.5, uninstall it first: the signature is different. Presets and pairing must be set up again; if the shoe refuses, follow [this procedure](#if-pairing-is-refused).

### First connection
1. Under **Find and connect** tap **Scan** and grant the Bluetooth permissions.
2. Connect one shoe at a time, choosing **Left** or **Right**. The detected side is marked with `*`.
3. Accept Android's pairing request.
4. When the status is **pairing in progress**, press a button on the shoe within 30 seconds.
5. Repeat with the other shoe. NAO reconnects by itself on later launches.

### Features
| Feature | Description |
|---|---|
| Laces | **Loosen** and **Tighten**: one tap = one step, hold to reach the maximum |
| Both | Commands and presets on one shoe or on both together |
| Presets | 3 positions per shoe, can be renamed, also available from a widget |
| Battery | Level of each shoe and alert below the chosen threshold |
| Lights | Red, green, blue, white, off |
| Updates | Check, download and install from the app |
| Advanced | Log, serial number, command console |

### If pairing is refused
1. Hold both buttons on the shoe for 5 seconds and release them when the LEDs are red.
2. Hold one button; when the lights come on press the other one 3 times, until green.
3. Remove the shoe from the phone's Bluetooth settings.
4. If it was already connected to NAO, use **Advanced > Forget pairing**, then connect it again.

### Privacy
No accounts, ads or analytics. The Internet is used only for updates from GitHub. Keys and presets stay on the phone.

## Build

1. Android Studio > File > Open > cartella del progetto / project folder.
2. Settings > Build Tools > Gradle > Gradle JDK: **21**. Gradle 8.7 non supporta Java 25 / does not support Java 25.
3. Build > Assemble Project.

| Percorso / Path | Contenuto / Content |
|---|---|
| `shared` | Protocollo, logica, interfaccia Compose / Protocol, logic, Compose UI |
| `app` | Bluetooth, updater, widget Android |
| `crea-apk-firmato.bat` | APK release firmato su Windows / Signed release APK on Windows |

### Pubblicare una versione / Publishing a version
1. Aumentare / increase `versionCode`, `versionName` (`app/build.gradle.kts`) e / and `APP_VERSION` (`Update.kt`).
2. Creare una release con tag `vX.Y.Z` e un solo APK, firmato con lo stesso keystore / Create a release with tag `vX.Y.Z` and a single APK, signed with the same keystore.

Certificato ufficiale / Official certificate (SHA-256), dalla / since 2.0.0:
`6cd629a6afbfeb99b41eb65a07c5bf3a9b83a21e390fd5a74d15e6642d6df493`

## Discord

https://discord.gg/CBAVmcbUM5

## Licenza / License

Apache License 2.0: [LICENSE](LICENSE), [NOTICE](NOTICE). Font VT323: SIL OFL 1.1, [licenses/VT323-OFL.txt](licenses/VT323-OFL.txt).
Le versioni modificate non devono presentarsi come la versione ufficiale di The Citadel / Modified versions must not present themselves as the official version of The Citadel.
