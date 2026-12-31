<div align="center">

<img src="docs/icon.png" width="96" alt="Encore-Symbol">

# encore – Apple Music für Android TV und Google TV

**Eine inoffizielle Apple Music-App für Android TV, Google TV, Xiaomi Mi Box, Chromecast with Google TV, NVIDIA Shield und andere TV-Boxen mit Android – gemacht für die Fernbedienung.**

[![APK herunterladen](https://img.shields.io/github/v/release/chris-elric/apple-music-android-tv?label=APK%20herunterladen&color=fa233b&style=for-the-badge)](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk)
&nbsp;
[![MIT · LGPL · GPL](https://img.shields.io/badge/license-MIT%20%C2%B7%20LGPL%20%C2%B7%20GPL-333?style=for-the-badge)](#lizenz)
&nbsp;
[![Ko-fi](https://img.shields.io/badge/Ko--fi-Unterst%C3%BCtzen-ff5e5b?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/chriz_elric)

[English](README.md) · **Deutsch** · [Español](README.es.md) · [Français](README.fr.md) · [Português](README.pt-BR.md) · [Русский](README.ru.md) · [हिन्दी](README.hi.md) · [日本語](README.ja.md) · [简体中文](README.zh-CN.md)

[Installation in 5 Minuten](#installation) · [Fernbedienung](#bedienung-mit-der-fernbedienung) · [Häufige Fragen](#häufige-fragen) · [So funktioniert es](#so-funktioniert-es)

<img src="docs/screenshots/v2/now_full.jpg" width="820" alt="Encore-Bildschirm „Jetzt läuft“ auf einem Fernseher">

</div>

---

## Was ist das?

Es gibt **keine offizielle Apple Music-App für Android TV / Google TV**. Apples Android-App für Smartphones lässt sich zwar per Sideloading installieren, ist aber für Touchscreens gebaut und mit der Fernbedienung eine Qual. Vom Smartphone aus zu casten funktioniert, aber dann ist dein Smartphone die Fernbedienung.

**encore** gibt deinem Fernseher eine richtige Apple Music-App:

- du meldest dich **einmal** mit deiner Apple ID an, auf Apples eigener Anmeldeseite;
- du bewegst dich mit den Pfeiltasten deiner Fernbedienung durch **Startseite, Entdecken, Radio, Mediathek und Suchen**;
- du drückst OK und die Musik läuft, mit der ruhigen Vollbildansicht **Jetzt läuft**.

encore ist kostenlos und Open Source. Version 2 ist eine **native App**: Apples Seite dient nur der Anmeldung, alles andere – Seiten, Songtexte, Player – zeichnet encore selbst. Entschlüsselt werden die Songs vom **Widevine** des Fernsehers, mit den Lizenzen, die Apple deinem Account gibt.

> Du brauchst ein **Apple Music-Abo**. encore ist weder mit Apple verbunden noch von Apple befürwortet.

**Wo der Code liegt:** Version 2 im Branch [`native-ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui); `video-atmos-alac` behält den Code von 1.4.x.

## Screenshots

| | |
|:---:|:---:|
| <img src="docs/screenshots/v2/now_full.jpg" alt="Jetzt läuft – Cover im Vollbild"> | <img src="docs/screenshots/v2/now_classic.jpg" alt="Jetzt läuft – klassisches Layout"> |
| **Jetzt läuft** – Cover im Vollbild | **Jetzt läuft** – klassisches Layout |
| <img src="docs/screenshots/v2/artist.jpg" alt="Künstler"> | <img src="docs/screenshots/v2/album.jpg" alt="Album"> |
| **Künstler** | **Album** |
| <img src="docs/screenshots/v2/search.jpg" alt="Suchen"> | <img src="docs/screenshots/v2/library.jpg" alt="Mediathek"> |
| **Suchen** | **Mediathek** |

*Bilder von Version 2.0 mit einem Beispielkatalog: erfundene Namen, freie Fotos, Oberfläche auf Spanisch.*

## Funktionen

### Neu in 2.0

- **Native Oberfläche** – in Kotlin und Rust neu geschrieben statt als Webseite: Glasleisten, Karten und Menüs, neue Icons, neuer Fokus.
- **Jetzt läuft** – eine Glaskarte mit der Steuerung, dem Schalter Cover \| Video und den nächsten Titeln.
- **AirPlay-Empfänger** – Musik vom iPhone, iPad oder Mac im selben Player.
- **Musik im Hintergrund** – läuft weiter, wenn du die App verlässt.
- **Neue Seiten für Album, Suche, Künstler und Einstellungen.**
- **Glasbrechung** (optional, Android 13+) und Namen für Screenreader.

### encore

> **Version 1.2.0** — jetzt **encore**: Musikvideos in einem echten Player, Dolby Atmos und Lossless, Suche in Listen, nur noch eine Anmeldung. Siehe [Changelog](CHANGELOG.md).

- 🎛️ **Gemacht für die Fernbedienung** – mit den Pfeiltasten geht es von Karte zu Karte, OK spielt ab oder öffnet, „Zurück“ geht zurück. Der Fokus merkt sich in jeder Reihe, wo du warst.
- 🏠 **Startseite** – deine persönlichen Empfehlungen: Playlists *Für dich zusammengestellt*, zuletzt gespielt, Sender für dich, Neuerscheinungen.
- 🧭 **Entdecken und Radio** – Apples redaktionelle Rubriken, Charts, Live-Radio (Apple Music 1, Hits, Country …) und Radiosendungen.
- 📚 **Mediathek** – zuletzt hinzugefügt, Playlists, Alben, Künstler, Titel.
- 🔍 **Suchen** – Künstler, Titel, Alben, Playlists und Sender, mit Suchverlauf.
- 💿 **Album-, Playlist- und Künstlerseiten** – Wiedergeben, Zufällig, Zur Mediathek hinzufügen; beliebte Titel sind wie in Apple Music markiert.
- 🎵 **Jetzt läuft** – großes Cover, sanfte Titelwechsel, Hintergrund in den Farben des Covers; die Steuerelemente blenden sich von selbst aus, **←/→ wechseln den Titel**, solange sie ausgeblendet sind, Spulen mit einem flüssigen Regler. Lange Titel laufen als Lauftext durch; Cover, Titel, Künstler und Uhr schweben langsam gemeinsam, damit sich nichts in den Bildschirm einbrennt. Der Bildschirmschoner des Fernsehers bleibt aus, solange Musik läuft, und die Balken auf dem Tab „Jetzt läuft“ bewegen sich dabei.
- ⭐ **Favoriten** – der Stern im Player (wie ⭐ in Apple Music).
- 📝 **Liedtexte** – Wort für Wort synchronisierte Liedtexte aus Apple Music (schalte sie mit der Liedtext-Taste im Player ein).
- 🗣️ **Schnittstellen für Sprache und Automatisierung** – Sender starten oder Titel überspringen, von außerhalb der App (siehe [Automatisierung](#sprachassistenten-und-automatisierung)); funktioniert mit der Open-Source-Sprachfernbedienung [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice).
- 🌐 **Oberfläche in neun Sprachen** – English, Deutsch, Español, Français, Português, Русский, हिन्दी, 日本語 und 简体中文. Die App folgt der Sprache des Fernsehers; unter Einstellungen → Sprache stehen alle, jede unter ihrem eigenen Namen.
- 🐢 **Schnell auf schwachen TV-Boxen** – optimiert auf einer Xiaomi TV Box S (4×Cortex-A55, Mali-G31, 2 GB RAM): CPU im Leerlauf ≈ 0 %, keine Endlosanimationen, keine Downloads im Hintergrund.
- 🖱️ **Website-Modus** – die komplette Apple Music-Website mit Bildschirmzeiger, für alles, was die TV-Oberfläche noch nicht kann.

## Installation

### Was du brauchst

- Ein Gerät mit **Android TV / Google TV** und **Android 10 oder neuer** (TV-Boxen, Sticks, Fernseher mit Android TV / Google TV).
- Ein **Apple Music-Abo** und deine **Apple ID**.
- 5 Minuten.

### Variante 1 – mit der kostenlosen App „Downloader“ (am einfachsten, ohne Computer)

1. Öffne auf dem Fernseher **Google Play** und installiere **Downloader** (von AFTVnews).
2. Erlaube Downloader, Apps zu installieren: **Einstellungen → Apps → Sicherheit & Einschränkungen → Unbekannte Herkunft → Downloader → An**
   *(der Pfad unterscheidet sich je nach Fernseher etwas; suche in den Einstellungen nach „Unbekannte Herkunft“ oder „Unbekannte Quellen“)*.
3. Öffne **Downloader**, gib diese Adresse ein und drücke **Go**:
   ```
   https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk
   ```
4. Wenn der Download fertig ist, drücke **Installieren** und dann **Öffnen**.

### Variante 2 – die Datei vom Smartphone oder Computer schicken

1. Lade [`encore.apk`](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk) herunter.
2. Schick sie mit einer App wie **Send Files to TV**, **LocalSend** oder per USB-Stick an den Fernseher.
3. Öffne sie auf dem Fernseher mit einem Dateimanager und drücke **Installieren** (erlaube diesem Dateimanager „Unbekannte Herkunft“, wenn du gefragt wirst).

### Variante 3 – ADB (zum Basteln)

```bash
adb connect <TV-IP>:5555
adb install encore.apk
```

### Erster Start

1. Öffne **encore** in der App-Reihe (rote Kachel mit Musiknote).
2. Drücke **Anmelden** – Apples eigene Anmeldeseite öffnet sich, angepasst an die Fernbedienung: **↑ / ↓** wählen ein Feld oder einen Button (roter Rahmen), **OK** auf einem Feld öffnet die Bildschirmtastatur, **OK** auf einem Button drückt ihn. Gib deine Apple ID ein → Weiter → Passwort → Anmelden. Codes für die Zwei-Faktor-Authentifizierung kommen wie gewohnt auf dein iPhone / deinen Mac.
   > Tipp: Die App **Google TV** auf deinem Smartphone funktioniert als Tastatur für den Fernseher – dort kannst du dein Passwort aus einem Passwortmanager einfügen.
3. Fertig – encore wechselt zur TV-Oberfläche. Du bleibst angemeldet; beim nächsten Mal öffnet sich direkt die Startseite.

> Dein Passwort gibst du **nur auf Apples Seite** ein (`idmsa.apple.com`). encore sieht und speichert es nie.

## Bedienung mit der Fernbedienung

| Taste | Funktion |
|---|---|
| **← ↑ → ↓** | Zwischen Karten, Reihen und der oberen Leiste wechseln. Tabs öffnen sich, sobald du auf ihnen landest. |
| **→ am Ende einer Reihe / ← am Anfang** | Zum nächsten / vorherigen Tab springen (auf der Startseite führt **←** direkt zu „Jetzt läuft“). |
| **OK** | Titel oder Sender abspielen, Album / Playlist / Künstler öffnen. |
| **OK gedrückt halten** | Menü: Wiedergeben, Zufällig, Nächster Titel, Zuletzt wiedergeben, Zur Mediathek hinzufügen, Sender erstellen. |
| **Zurück** | Zur vorherigen Seite → Startseite → verlässt die App (die Musik pausiert). |
| **Wiedergabe/Pause, nächster / vorheriger Titel** (falls deine Fernbedienung sie hat) | Steuern die Musik überall in der App. |

Auf dem Bildschirm **Jetzt läuft**:

| Taste | Funktion |
|---|---|
| beliebige Taste | Zeigt die Steuerelemente (sie verschwinden nach ein paar Sekunden) |
| **← / →** bei ausgeblendeten Steuerelementen | Vorheriger / nächster Titel |
| **↓** zur Fortschrittsleiste, dann **← / →** | 10 s pro Tastendruck spulen (ein flüssiger Sprung, sobald du aufhörst) |
| ⭐ | Zu Favoriten hinzufügen / aus Favoriten entfernen |
| Liedtext-Taste | Liedtexte ein / aus |

## Sprachassistenten und Automatisierung

encore nimmt einfache Befehle als Android-Intents entgegen, sodass Sprachfernbedienungen, Tools wie Tasker oder ein Skript die App steuern können:

```bash
# Sender / Playlist / Album starten (öffnet bei Bedarf die App, zeigt den Player, sobald die Musik startet)
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play ra.978194965      # Apple Music 1
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play pl.<Playlist-ID>

# den Player steuern
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd next        # next | prev | pause | play | toggle
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd favorite    # ⭐ den aktuellen Titel hinzufügen
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd unfavorite  # ihn wieder entfernen (tut nichts, wenn er kein Favorit ist)
```

Die IDs sind dieselben wie in Apple Music-Links (`music.apple.com/…/playlist/…/pl.xxxx`, Sender `ra.…`, Alben sind Zahlen). Die Sprachfernbedienung [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice) nutzt genau das: *„Remote, play music“* weckt die TV-Box, öffnet encore und startet deinen Sender.

## Häufige Fragen

<details><summary><b>Gibt es eine offizielle Apple Music-App für Android TV / Google TV?</b></summary>

Nein (Stand 2026). Apple bietet Apple Music für Android-Smartphones und für einige Smart-TVs (Samsung, LG) an, aber nicht für Boxen mit Android TV / Google TV.
</details>

<details><summary><b>Ist das legal? Wird DRM geknackt?</b></summary>

encore bricht oder extrahiert **keine** Schlüssel: Die Songs entschlüsselt das Widevine des Fernsehers, mit den Lizenzen, die Apples Server deinem Account gibt. Verwendet wird die Sitzung, die du auf Apples Seite öffnest. Du brauchst dein eigenes bezahltes Abo. encore ist ein unabhängiges, inoffizielles Projekt.
</details>

<details><summary><b>Läuft es auf meiner TV-Box / meinem Fire TV?</b></summary>

Getestet ist encore auf einer **Xiaomi TV Box S (2. Generation), Google TV, Android 14**. Es sollte auf jedem Gerät mit Android TV / Google TV, Android 10+ und Widevine laufen (das sind praktisch alle zertifizierten Geräte: Chromecast with Google TV, NVIDIA Shield, Mi Box, Onn, Fernseher mit Google TV). Gemeldet wurde außerdem, dass es auf einem Changhong-Fernseher (Android 11) und einem Sony Bravia (Android TV 12) läuft. Fire TV ist ungetestet – Berichte sind willkommen.
</details>

<details><summary><b>Lossless, Dolby Atmos, Musikvideos?</b></summary>

Ja. Schalte **Dolby Atmos** in den Einstellungen ein und wähle die Audioqualität (bis Hi-Res Lossless). Atmos geht unverändert an Receiver oder Soundbar. Manche Songs bietet Apple in Atmos nur auf eigenen Geräten an; die laufen in AAC, und die App sagt es. Musikvideos laufen bis 1080p.
</details>

<details><summary><b>Läuft die Musik weiter, wenn ich die App verlasse?</b></summary>

Ja, seit 2.0: Die Musik läuft im Hintergrund weiter, auch die Tasten der Fernbedienung funktionieren. Musikvideos pausieren.
</details>

<details><summary><b>Die Inhalte stammen aus einem anderen Land</b></summary>

Apple Music zeigt den Katalog des Landes deiner Apple ID. Bevor du dich anmeldest, schätzt die Website das Land möglicherweise anhand deiner IP-Adresse.
</details>

## Fehlerbehebung

| Problem | Was hilft |
|---|---|
| Hängt im Ladebildschirm | Prüfe die Internetverbindung; der Ladebildschirm gibt nach 30 s auf und zeigt die Website. |
| Jedes Mal „Anmeldung erforderlich“ | Prüfe, ob Datum und Uhrzeit am Fernseher stimmen; melde dich über Einstellungen → Website-Modus neu an. |
| Kein Ton oder „Wiedergabe fehlgeschlagen“ | Dein Gerät braucht Widevine (alle von Google zertifizierten Fernseher haben es). Prüfe auf music.apple.com, ob dein Abo aktiv ist. |
| Statt der TV-Oberfläche erscheint der Zeiger | Drücke **Zurück** – damit geht es vom Website-Modus zurück zur TV-Oberfläche. |
| Nach einem Update sieht etwas falsch aus | Einstellungen → **Daten aktualisieren** oder die Daten der App in den Android-Einstellungen löschen (danach musst du dich neu anmelden). |

## So funktioniert es

- **Anmeldung** – Apples Seite wird zum Anmelden und zum Erneuern der Sitzung geöffnet; dein Passwort sieht encore nie.
- **Oberfläche** – native Android-Views in Kotlin (`ui/`), mit eigener Fokus-Engine und auf der GPU gezeichnetem Glas.
- **Wiedergabe** – Media3 mit dem Widevine des Fernsehers: AAC, Lossless, Dolby Atmos (unverändert an Receiver oder Soundbar) und Musikvideos.
- **AirPlay** – eine eigene Rust-Bibliothek empfängt den Ton und übergibt ihn an Android.
- **Rust-Kern** – Playlists, Cover und Künstlerlogos.

## Aus dem Quellcode bauen

Ohne Gradle: Das Makefile ruft das Android SDK direkt auf. Nötig sind **Android SDK** (build-tools 36.0.0, Plattform `android-36`), **NDK**, **JDK 17+**, **Kotlin** 2.0, **Rust** mit den Android-Targets, **Node.js**, `make` und `adb`.

```bash
git clone -b native-ui https://github.com/chris-elric/apple-music-android-tv.git
cd apple-music-android-tv
make                                   # → build/amtv.apk
make install TV=192.168.1.50:5555
```

[`src/com/megarohas/amtv/ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/ui) · [`src/com/megarohas/amtv/player`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/player) · [`src/com/megarohas/amtv/data`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/data) · [`src/com/megarohas/amtv/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/airplay) · [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay) · [`rust/encore-core`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/encore-core) · [`res/raw/tv_i18n.js`](https://github.com/chris-elric/apple-music-android-tv/blob/native-ui/res/raw/tv_i18n.js) · [`tools`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/tools)

## Danksagungen

encore baut auf der freien Software anderer auf. Danke an alle, die ihren Code geteilt haben:

- [**megarohas/apple-music-android-tv**](https://github.com/megarohas/apple-music-android-tv) (MIT) — das ursprüngliche Projekt, aus dem dieses entstand.
- [**SamsidParty/FocalSonic**](https://github.com/SamsidParty/FocalSonic) (GPL-3.0) — die Wiedergabe von Dolby Atmos: encores Player enthält eine Portierung dieses Teils.
- [**metaneutrons/shairplay-rust**](https://github.com/metaneutrons/shairplay-rust) (LGPL-3.0) — der Empfänger für AirPlay 1 und AirPlay 2, in einer eigenen Bibliothek (`libairplay.so`).
- [**st3fan/openairplay2**](https://github.com/st3fan/openairplay2) (MIT, © Stefan Arentz) — die zweite AirPlay-2-Engine.
- [shairplay](https://github.com/juhovh/shairplay), [playfair](https://github.com/EstebanKubata/playfair), [shairport-sync](https://github.com/mikebrady/shairport-sync), [pair_ap](https://github.com/ejurgensen/pair_ap) — die Projekte, mit denen die AirPlay-Bibliotheken entwickelt und geprüft wurden.
- [**AndroidX Media3**](https://github.com/androidx/media) (Apache 2.0) — der Player für Songs, Videos und animierte Cover.
- [**FFmpeg**](https://ffmpeg.org) (LGPL-2.1+) — der Lossless-Decoder (ALAC).
- [**JObersi10/apple-music-tv**](https://github.com/JObersi10/apple-music-tv) — Recherche zu Apples Web-API und Ideen für die TV-Oberfläche; es wurde kein Code kopiert.
- [LRCLIB](https://lrclib.net), BetterLyrics, lyrics.ovh, QQ Music, NetEase, Kugou, Musixmatch — Songtexte, wenn Apple keine hat.
- [Material Icons](https://github.com/google/material-design-icons), [hls.js](https://github.com/video-dev/hls.js), [Kotlin](https://github.com/JetBrains/kotlin), [Guava](https://github.com/google/guava) (Apache 2.0) — Icons und Bibliotheken.
- [Tokio](https://github.com/tokio-rs/tokio), [jni-rs](https://github.com/jni-rs/jni-rs), [ndk](https://github.com/rust-mobile/ndk) (MIT / Apache 2.0) — die Rust-Seite.
- [NeoNathoon](https://github.com/NeoNathoon) — die französische Übersetzung. Die anderen Sprachen sind noch nicht muttersprachlich geprüft: Korrekturen sind willkommen.
- [scikit-image](https://github.com/scikit-image/scikit-image) — die freien Beispielbilder in den Screenshots.

## Rechtliches

encore ist ein unabhängiges Open-Source-Projekt, **das weder mit der Apple Inc. verbunden ist noch von ihr autorisiert oder befürwortet wird.** Apple, Apple Music und Apple ID sind Marken der Apple Inc. und werden hier nur verwendet, um zu beschreiben, womit die App funktioniert. encore enthält keine Icons oder Logos von Apple, verändert oder umgeht kein DRM und setzt ein gültiges Apple Music-Abo voraus. Die Albumcover in den Screenshots gehören ihren Inhabern und werden zur Veranschaulichung gezeigt.

## Projekt unterstützen

Wenn dir encore gefällt, kannst du mir einen Kaffee spendieren auf [Ko-fi](https://ko-fi.com/chriz_elric) ☕

## Lizenz

Encores eigener Code: [MIT](LICENSE) © 2026 megarohas und Mitwirkende. Einige Teile behalten die Lizenz ihres Ursprungsprojekts: die aus FocalSonic portierte Dolby-Atmos-Wiedergabe steht unter **GPL-3.0**, der AirPlay-Empfänger unter **LGPL-3.0** (shairplay-rust) und **MIT** (openairplay2). Der Quellcode samt Änderungsliste liegt in [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay). Siehe [NOTICE](NOTICE).
