<div align="center">

<img src="docs/icon.png" width="96" alt="Icône encore">

# encore — Apple Music pour Android TV et Google TV

**Une appli Apple Music non officielle pour Android TV, Google TV, Xiaomi Mi Box, Chromecast avec Google TV, NVIDIA Shield et les autres boîtiers TV sous Android, faite pour la télécommande.**

[![Télécharger l’APK](https://img.shields.io/github/v/release/chris-elric/apple-music-android-tv?label=T%C3%A9l%C3%A9charger%20l%E2%80%99APK&color=fa233b&style=for-the-badge)](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk)
&nbsp;
[![MIT · LGPL · GPL](https://img.shields.io/badge/license-MIT%20%C2%B7%20LGPL%20%C2%B7%20GPL-333?style=for-the-badge)](#licence)
&nbsp;
[![Ko-fi](https://img.shields.io/badge/Ko--fi-Soutenir-ff5e5b?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/chriz_elric)

[English](README.md) · [Deutsch](README.de.md) · [Español](README.es.md) · **Français** · [Português](README.pt-BR.md) · [Русский](README.ru.md) · [हिन्दी](README.hi.md) · [日本語](README.ja.md) · [简体中文](README.zh-CN.md)

[Installation en 5 minutes](#installation) · [La télécommande](#utilisation-avec-la-télécommande) · [Questions fréquentes](#questions-fréquentes) · [Fonctionnement](#fonctionnement)

<img src="docs/screenshots/v2/now_full.jpg" width="820" alt="L’écran Lecture en cours d’encore sur une TV">

</div>

---

## C’est quoi ?

Il n’existe **pas d’appli Apple Music officielle pour Android TV / Google TV**. On peut installer à la main l’appli Android pour téléphone, mais elle est faite pour l’écran tactile et pénible à la télécommande. On peut aussi diffuser depuis un téléphone, mais c’est alors le téléphone qui sert de télécommande.

**encore** donne à votre TV une vraie appli Apple Music :

- vous vous connectez **une seule fois** avec votre Apple ID, sur la page de connexion d’Apple ;
- vous parcourez **Accueil, Explorer, Radio, Bibliothèque et Rechercher** avec les flèches de la télécommande ;
- vous appuyez sur OK et la musique démarre, avec un écran **Lecture en cours** sobre et plein écran.

Elle est gratuite et open source. La version 2 est une **appli native** : la page d’Apple sert à se connecter, et tout le reste (pages, paroles, lecteur) est dessiné par encore. Les morceaux sont déchiffrés par le **Widevine** de la TV, avec les licences qu’Apple accorde à votre compte.

> Il faut un **abonnement Apple Music**. encore n’est ni affiliée à Apple ni approuvée par Apple.

**Où est le code :** la version 2 est dans la branche [`native-ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui) ; `video-atmos-alac` garde le code de la 1.4.x.

## Captures d’écran

| | |
|:---:|:---:|
| <img src="docs/screenshots/v2/now_full.jpg" alt="Lecture en cours — pochette plein écran"> | <img src="docs/screenshots/v2/now_classic.jpg" alt="Lecture en cours — disposition classique"> |
| **Lecture en cours** — pochette plein écran | **Lecture en cours** — disposition classique |
| <img src="docs/screenshots/v2/artist.jpg" alt="Artiste"> | <img src="docs/screenshots/v2/album.jpg" alt="Album"> |
| **Artiste** | **Album** |
| <img src="docs/screenshots/v2/search.jpg" alt="Rechercher"> | <img src="docs/screenshots/v2/library.jpg" alt="Bibliothèque"> |
| **Rechercher** | **Bibliothèque** |

*Images de la version 2.0 avec un catalogue d’exemple : noms inventés, photos libres, interface en espagnol.*

## Fonctions

### Nouveautés de la 2.0

- **Interface native** — réécrite en Kotlin et Rust au lieu d’une page web : barres, cartes et menus en verre, nouvelles icônes, nouveau focus.
- **Lecture en cours** — une carte en verre avec les commandes, le sélecteur Pochette \| Vidéo et la suite.
- **Récepteur AirPlay** — envoyez la musique d’un iPhone, iPad ou Mac dans le même lecteur.
- **Musique en arrière-plan** — elle continue quand vous quittez l’appli.
- **Nouvelles pages album, recherche, artiste et réglages.**
- **Réfraction du verre** (en option, Android 13+) et noms pour les lecteurs d’écran.

### encore

> **Version 1.2.0** — désormais **encore** : clips dans un vrai lecteur vidéo, Dolby Atmos et Lossless, recherche dans les listes, une seule connexion. Voir le [journal des modifications](CHANGELOG.md).

- 🎛️ **Faite pour la télécommande** — les flèches passent d’une carte à l’autre, OK lance ou ouvre, Retour revient en arrière. Chaque rangée retient où vous étiez.
- 🏠 **Accueil** — vos recommandations : playlists *Pour vous*, écoutes récentes, stations pour vous, nouveautés.
- 🧭 **Explorer et Radio** — les sélections éditoriales d’Apple, les classements, la radio en direct (Apple Music 1, Hits, Country…) et les émissions.
- 📚 **Bibliothèque** — ajouts récents, playlists, albums, artistes, morceaux.
- 🔍 **Rechercher** — artistes, morceaux, albums, playlists et stations, avec l’historique de recherche.
- 💿 **Pages d’album, de playlist et d’artiste** — Lire, Aléatoire, Ajouter à la bibliothèque ; les morceaux populaires sont repérés comme dans Apple Music.
- 🎵 **Lecture en cours** — grande pochette, transitions douces entre les morceaux, fond teinté par la pochette ; les commandes se cachent toutes seules, **←/→ changent de morceau** quand elles sont cachées, et l’avance dans le morceau se fait avec un curseur fluide. Les titres longs défilent ; la pochette, le titre, l’artiste et l’horloge dérivent lentement, tous ensemble, pour que rien ne marque l’écran. L’écran de veille de la TV ne se lance pas pendant la musique, et les barres de l’onglet Lecture en cours bougent tant qu’elle joue.
- ⭐ **Favoris** — l’étoile du lecteur (la même que ⭐ dans Apple Music).
- 📝 **Paroles** — les paroles d’Apple Music synchronisées mot à mot (activez-les avec le bouton paroles du lecteur).
- 🗣️ **Commandes vocales et automatisation** — lancer une station ou changer de morceau depuis l’extérieur de l’appli (voir [Automatisation](#assistants-vocaux-et-automatisation)) ; marche avec la télécommande vocale open source [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice).
- 🌐 **Neuf langues d’interface** — English, Deutsch, Español, Français, Português, Русский, हिन्दी, 日本語 et 简体中文. Elle suit la langue de la TV ; Réglages → Langue les liste toutes, chacune sous son propre nom.
- 🐢 **Rapide sur les petits boîtiers** — réglée sur une Xiaomi TV Box S (4×Cortex-A55, Mali-G31, 2 Go de RAM) : processeur à ≈ 0 % au repos, pas d’animations sans fin, rien de téléchargé en arrière-plan.
- 🖱️ **Mode site web** — le site Apple Music complet avec un pointeur à l’écran, pour tout ce que l’interface TV ne fait pas encore.

## Installation

### Ce qu’il faut

- Un appareil **Android TV / Google TV** sous **Android 10 ou plus récent** (boîtiers, clés, TV sous Android TV / Google TV).
- Un **abonnement Apple Music** et votre **Apple ID**.
- 5 minutes.

### Méthode 1 — avec l’appli gratuite « Downloader » (la plus simple, sans ordinateur)

1. Sur la TV, ouvrez **Google Play** et installez **Downloader** (de AFTVnews).
2. Autorisez-la à installer des applis : **Paramètres → Applis → Sécurité et restrictions → Sources inconnues → Downloader → Activé**
   *(le chemin change un peu d’une TV à l’autre ; cherchez « Sources inconnues » dans les Paramètres)*.
3. Ouvrez **Downloader**, tapez cette adresse et appuyez sur **Go** :
   ```
   https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk
   ```
4. À la fin du téléchargement, appuyez sur **Installer**, puis sur **Ouvrir**.

### Méthode 2 — envoyer le fichier depuis un téléphone ou un ordinateur

1. Téléchargez [`encore.apk`](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk).
2. Envoyez-le sur la TV avec une appli comme **Send Files to TV**, **LocalSend**, ou une clé USB.
3. Ouvrez-le sur la TV avec un gestionnaire de fichiers et appuyez sur **Installer** (autorisez les « Sources inconnues » pour ce gestionnaire de fichiers quand la TV le demande).

### Méthode 3 — ADB (pour les bricoleurs)

```bash
adb connect <IP-de-la-TV>:5555
adb install encore.apk
```

### Premier lancement

1. Ouvrez **encore** depuis la rangée des applis (tuile rouge avec une note de musique).
2. Appuyez sur **Se connecter** : la page de connexion d’Apple s’ouvre, adaptée à la télécommande. **↑ / ↓** choisissent un champ ou un bouton (cadre rouge), **OK** sur un champ ouvre le clavier à l’écran, **OK** sur un bouton l’active. Tapez votre Apple ID → Continuer → mot de passe → Se connecter. Les codes de double authentification arrivent sur votre iPhone / Mac comme d’habitude.
   > Astuce : l’appli **Google TV** du téléphone sert de clavier pour la TV ; vous pouvez y coller votre mot de passe depuis un gestionnaire de mots de passe.
3. C’est fini : encore passe à l’interface TV. Vous restez connecté ; la fois suivante, elle s’ouvre directement sur l’Accueil.

> Votre mot de passe est tapé **uniquement dans la page d’Apple** (`idmsa.apple.com`). encore ne le voit jamais et ne l’enregistre pas.

## Utilisation avec la télécommande

| Touche | Ce qu’elle fait |
|---|---|
| **← ↑ → ↓** | Passer d’une carte, d’une rangée ou de la barre du haut à l’autre. Les onglets s’ouvrent dès que vous arrivez dessus. |
| **→ en fin de rangée / ← en début de rangée** | Passer à l’onglet suivant / précédent (depuis l’Accueil, **←** va directement à Lecture en cours). |
| **OK** | Lancer un morceau ou une station, ouvrir un album / une playlist / un artiste. |
| **OK maintenu** | Menu : Lire, Aléatoire, Lire ensuite, Lire en dernier, Ajouter à la bibliothèque, Créer une station. |
| **Retour** | Page précédente → Accueil → quitte l’appli (la musique se met en pause). |
| **Lecture/Pause, Suivant, Précédent** (si la télécommande les a) | Commandent la musique partout dans l’appli. |

Dans **Lecture en cours** :

| Touche | Ce qu’elle fait |
|---|---|
| n’importe quelle touche | Affiche les commandes (elles se cachent après quelques secondes) |
| **← / →** quand les commandes sont cachées | Morceau précédent / suivant |
| **↓** jusqu’à la barre de progression, puis **← / →** | Avance ou recule de 10 s par appui (un seul saut fluide quand vous arrêtez) |
| ⭐ | Ajouter aux favoris / retirer des favoris |
| bouton paroles | Paroles activées / désactivées |

## Assistants vocaux et automatisation

encore accepte des commandes simples sous forme d’intents Android : une télécommande vocale, un outil du genre Tasker ou un script peuvent la piloter :

```bash
# lancer une station / playlist / un album (ouvre l’appli si besoin, affiche le lecteur quand la musique démarre)
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play ra.978194965      # Apple Music 1
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play pl.<id-de-playlist>

# commander le lecteur
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd next        # next | prev | pause | play | toggle
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd favorite    # ⭐ ajoute le morceau en cours
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd unfavorite  # le retire (ne fait rien s’il n’est pas en favori)
```

Les identifiants sont ceux des liens Apple Music (`music.apple.com/…/playlist/…/pl.xxxx`, stations `ra.…`, les albums sont des nombres). La télécommande vocale [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice) s’en sert exactement ainsi : *« Remote, play music »* réveille le boîtier TV, ouvre encore et lance votre station.

## Questions fréquentes

<details><summary><b>Existe-t-il une appli Apple Music officielle pour Android TV / Google TV ?</b></summary>

Non (en 2026). Apple propose Apple Music sur les téléphones Android et sur certaines TV connectées (Samsung, LG), mais pas sur les boîtiers Android TV / Google TV.
</details>

<details><summary><b>Est-ce légal ? Est-ce que ça casse les DRM ?</b></summary>

encore ne casse et n’extrait **aucune** clé : les morceaux sont déchiffrés par le Widevine de la TV, avec les licences que le serveur d’Apple accorde à votre compte. L’appli utilise la session que vous ouvrez sur la page d’Apple. Il faut votre propre abonnement payant. encore est un projet indépendant et non officiel.
</details>

<details><summary><b>Est-ce que ça marchera sur mon boîtier TV / ma Fire TV ?</b></summary>

Elle est testée sur une **Xiaomi TV Box S (2e génération), Google TV, Android 14**. Elle devrait marcher sur tout appareil Android TV / Google TV sous Android 10+ avec Widevine (c’est le cas de presque tous les appareils certifiés : Chromecast avec Google TV, NVIDIA Shield, Mi Box, Onn, TV sous Google TV). On nous l’a aussi signalée fonctionnelle sur une TV Changhong (Android 11) et une Sony Bravia (Android TV 12). La Fire TV n’a pas été testée : les retours sont les bienvenus.
</details>

<details><summary><b>Lossless, Dolby Atmos, clips vidéo ?</b></summary>

Oui. Activez **Dolby Atmos** dans les réglages et choisissez la qualité audio (jusqu’au Lossless haute résolution). L’Atmos est transmis tel quel à l’ampli ou à la barre de son. Apple réserve l’Atmos de certains morceaux à ses propres appareils ; ils passent en AAC et l’appli le signale. Les clips vont jusqu’à 1080p.
</details>

<details><summary><b>La musique continue-t-elle quand je quitte l’appli ?</b></summary>

Oui, depuis la 2.0 : la musique continue en arrière-plan et les touches de la télécommande fonctionnent toujours. Les clips se mettent en pause.
</details>

<details><summary><b>Le contenu est celui d’un autre pays</b></summary>

Apple Music affiche le catalogue du pays de votre Apple ID. Avant la connexion, le site peut deviner un pays d’après votre adresse IP.
</details>

## Dépannage

| Problème | Essayez ceci |
|---|---|
| Bloquée sur l’écran de démarrage | Vérifiez la connexion internet ; l’écran de démarrage abandonne au bout de 30 s et affiche le site. |
| « Connexion nécessaire » à chaque fois | Vérifiez que la date et l’heure de la TV sont justes ; reconnectez-vous depuis Réglages → Mode site web. |
| Pas de son, ou « Impossible de lancer la lecture » | L’appareil doit avoir Widevine (toutes les TV certifiées Google l’ont). Vérifiez que votre abonnement est actif sur music.apple.com. |
| Le pointeur apparaît au lieu de l’interface TV | Appuyez sur **Retour** : il ramène du mode site web à l’interface TV. |
| Quelque chose cloche après une mise à jour | Réglages → **Actualiser les données**, ou effacez les données de l’appli dans les paramètres Android (il faudra se reconnecter). |

## Fonctionnement

- **Connexion** — la page d’Apple s’ouvre pour se connecter et renouveler la session ; encore ne voit jamais votre mot de passe.
- **Interface** — vues Android natives en Kotlin (`ui/`), avec leur propre moteur de focus et un verre dessiné par le GPU.
- **Lecture** — Media3 avec le Widevine de la TV : AAC, Lossless, Dolby Atmos (transmis tel quel à l’ampli ou à la barre de son) et clips.
- **AirPlay** — une bibliothèque Rust à part reçoit le son et le remet à Android.
- **Noyau en Rust** — listes de lecture, pochettes et logos d’artistes.

## Compiler depuis les sources

Sans Gradle : le Makefile appelle directement l’Android SDK. Il faut l’**Android SDK** (build-tools 36.0.0, plateforme `android-36`), le **NDK**, **JDK 17+**, **Kotlin** 2.0, **Rust** avec les cibles Android, **Node.js**, `make` et `adb`.

```bash
git clone -b native-ui https://github.com/chris-elric/apple-music-android-tv.git
cd apple-music-android-tv
make                                   # → build/amtv.apk
make install TV=192.168.1.50:5555
```

[`src/com/megarohas/amtv/ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/ui) · [`src/com/megarohas/amtv/player`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/player) · [`src/com/megarohas/amtv/data`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/data) · [`src/com/megarohas/amtv/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/airplay) · [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay) · [`rust/encore-core`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/encore-core) · [`res/raw/tv_i18n.js`](https://github.com/chris-elric/apple-music-android-tv/blob/native-ui/res/raw/tv_i18n.js) · [`tools`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/tools)

## Remerciements

encore repose sur les logiciels libres d’autres personnes. Merci à celles et ceux qui ont partagé leur code :

- [**megarohas/apple-music-android-tv**](https://github.com/megarohas/apple-music-android-tv) (MIT) — le projet d’origine dont celui-ci est parti.
- [**SamsidParty/FocalSonic**](https://github.com/SamsidParty/FocalSonic) (GPL-3.0) — la lecture du Dolby Atmos : le lecteur d’encore contient un portage de cette partie.
- [**metaneutrons/shairplay-rust**](https://github.com/metaneutrons/shairplay-rust) (LGPL-3.0) — le récepteur AirPlay 1 et AirPlay 2, dans sa propre bibliothèque (`libairplay.so`).
- [**st3fan/openairplay2**](https://github.com/st3fan/openairplay2) (MIT, © Stefan Arentz) — le second moteur AirPlay 2.
- [shairplay](https://github.com/juhovh/shairplay), [playfair](https://github.com/EstebanKubata/playfair), [shairport-sync](https://github.com/mikebrady/shairport-sync), [pair_ap](https://github.com/ejurgensen/pair_ap) — les projets qui ont servi à construire et à vérifier les bibliothèques AirPlay.
- [**AndroidX Media3**](https://github.com/androidx/media) (Apache 2.0) — le lecteur des morceaux, des clips et des pochettes animées.
- [**FFmpeg**](https://ffmpeg.org) (LGPL-2.1+) — le décodeur Lossless (ALAC).
- [**JObersi10/apple-music-tv**](https://github.com/JObersi10/apple-music-tv) — recherches sur l’API web d’Apple et idées pour l’interface TV ; aucun code n’a été copié.
- [LRCLIB](https://lrclib.net), BetterLyrics, lyrics.ovh, QQ Music, NetEase, Kugou, Musixmatch — les paroles quand Apple n’en a pas.
- [Material Icons](https://github.com/google/material-design-icons), [hls.js](https://github.com/video-dev/hls.js), [Kotlin](https://github.com/JetBrains/kotlin), [Guava](https://github.com/google/guava) (Apache 2.0) — icônes et bibliothèques.
- [Tokio](https://github.com/tokio-rs/tokio), [jni-rs](https://github.com/jni-rs/jni-rs), [ndk](https://github.com/rust-mobile/ndk) (MIT / Apache 2.0) — la partie en Rust.
- [NeoNathoon](https://github.com/NeoNathoon) — la traduction française. Les autres langues n’ont pas encore été relues par des locuteurs natifs : les corrections sont bienvenues.
- [scikit-image](https://github.com/scikit-image/scikit-image) — les photos libres visibles dans les captures.

## Mentions légales

encore est un projet open source indépendant, **ni affilié à Apple Inc., ni autorisé, ni approuvé par Apple Inc.** Apple, Apple Music et Apple ID sont des marques d’Apple Inc., citées ici seulement pour décrire ce avec quoi l’appli fonctionne. encore n’inclut ni les icônes ni les logos d’Apple, ne modifie ni ne contourne les DRM, et demande un abonnement Apple Music valide. Les pochettes d’albums des captures d’écran appartiennent à leurs propriétaires et servent d’illustration.

## Soutenir le projet

Si encore vous est utile, vous pouvez m’offrir un café sur [Ko-fi](https://ko-fi.com/chriz_elric) ☕

## Licence

Le code propre à encore : [MIT](LICENSE) © 2026 megarohas et contributeurs. Certaines parties gardent la licence de leur projet d’origine : la lecture Dolby Atmos portée de FocalSonic est sous **GPL-3.0**, le récepteur AirPlay sous **LGPL-3.0** (shairplay-rust) et **MIT** (openairplay2). Leur code, avec la liste des changements, est dans [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay). Voir [NOTICE](NOTICE).
