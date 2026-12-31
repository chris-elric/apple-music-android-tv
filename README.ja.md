<div align="center">

<img src="docs/icon.png" width="96" alt="encore のアイコン">

# encore — Android TV・Google TV 向け Apple Music

**Android TV、Google TV、Xiaomi Mi Box、Chromecast with Google TV、NVIDIA Shield をはじめ、Android 搭載の TV ボックスで使える非公式の Apple Music アプリです。リモコン操作を前提に作られています。**

[![APK をダウンロード](https://img.shields.io/github/v/release/chris-elric/apple-music-android-tv?label=APK%20%E3%82%92%E3%83%80%E3%82%A6%E3%83%B3%E3%83%AD%E3%83%BC%E3%83%89&color=fa233b&style=for-the-badge)](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk)
&nbsp;
[![MIT · LGPL · GPL](https://img.shields.io/badge/license-MIT%20%C2%B7%20LGPL%20%C2%B7%20GPL-333?style=for-the-badge)](#ライセンス)
&nbsp;
[![Ko-fi](https://img.shields.io/badge/Ko--fi-%E6%94%AF%E6%8F%B4%E3%81%99%E3%82%8B-ff5e5b?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/chriz_elric)

[English](README.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · [Português](README.pt-BR.md) · [Русский](README.ru.md) · [हिन्दी](README.hi.md) · **日本語** · [简体中文](README.zh-CN.md)

[5 分でインストール](#インストール) · [リモコン操作](#リモコンでの操作) · [よくある質問](#よくある質問) · [しくみ](#しくみ)

<img src="docs/screenshots/v2/now_full.jpg" width="820" alt="テレビに表示された encore の「再生中」画面">

</div>

---

## encore とは

**Android TV / Google TV 用の公式 Apple Music アプリはありません**。Apple の Android スマートフォン用アプリを手動でインストールすることはできますが、タッチ操作向けに作られているため、リモコンでは非常に使いづらいです。スマートフォンからキャストすることもできますが、その場合はスマートフォンがリモコン代わりになってしまいます。

**encore** があれば、テレビで本格的な Apple Music アプリが使えます：

- Apple ID でのサインインは**一度だけ**。Apple 自身のサインインページで行います。
- リモコンの矢印キーで**ホーム、見つける、ラジオ、ライブラリ、検索**の各画面を見て回れます。
- OK を押せば音楽が流れ、落ち着いたフルスクリーンの**再生中**画面が表示されます。

無料のオープンソースです。バージョン 2 は**ネイティブアプリ**で、Apple のページはサインインに使い、それ以外（画面、歌詞、プレーヤー）はすべて encore が描画します。曲の復号は、Apple がお使いのアカウントに発行するライセンスを使って、テレビの **Widevine** が行います。

> **Apple Music のサブスクリプション**が必要です。encore は Apple と提携しておらず、Apple の承認も受けていません。

**コードの場所:** バージョン 2 は [`native-ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui) ブランチ、1.4.x のコードは `video-atmos-alac` にあります。

## スクリーンショット

| | |
|:---:|:---:|
| <img src="docs/screenshots/v2/now_full.jpg" alt="再生中 — 全画面カバー"> | <img src="docs/screenshots/v2/now_classic.jpg" alt="再生中 — クラシックレイアウト"> |
| **再生中** — 全画面カバー | **再生中** — クラシックレイアウト |
| <img src="docs/screenshots/v2/artist.jpg" alt="アーティスト"> | <img src="docs/screenshots/v2/album.jpg" alt="アルバム"> |
| **アーティスト** | **アルバム** |
| <img src="docs/screenshots/v2/search.jpg" alt="検索"> | <img src="docs/screenshots/v2/library.jpg" alt="ライブラリ"> |
| **検索** | **ライブラリ** |

*バージョン 2.0 の画像です。架空の名前とフリーの写真によるサンプルで、表示はスペイン語です。*

## 機能

### 2.0 の新機能

- **ネイティブのインターフェイス** — Webページではなく Kotlin と Rust で書き直しました。ガラス調のバー、カード、メニュー、新しいアイコンとフォーカス。
- **再生中** — 操作ボタン、カバー \| ビデオの切り替え、次に再生をまとめたガラスのカード。
- **AirPlay レシーバー** — iPhone、iPad、Mac の音楽を同じプレーヤーで。
- **バックグラウンド再生** — アプリを離れても音楽が続きます。
- **アルバム、検索、アーティスト、設定の新しいページ。**
- **ガラスの屈折**（オプション、Android 13 以降）と、スクリーンリーダー用の名前。

### encore

> **バージョン 1.2.0** — 名前は **encore** に：本格的なビデオプレーヤーでミュージックビデオ、Dolby Atmos とロスレス、リスト内検索、サインインは一度で。[変更履歴](CHANGELOG.md)をご覧ください。

- 🎛️ **リモコン操作に最適化** — 矢印キーでカードを移動し、OK で再生したり開いたり、「戻る」で前の画面に戻ります。どの行でも、前にいた位置をフォーカスが覚えています。
- 🏠 **ホーム** — あなた専用のおすすめ：「あなたにおすすめ」のプレイリスト、最近再生した項目、あなたにおすすめのステーション、ニューリリース。
- 🧭 **見つける**と**ラジオ** — Apple 編集部のおすすめ、チャート、ライブラジオ（Apple Music 1、Hits、Country…）、ラジオ番組。
- 📚 **ライブラリ** — 最近追加した項目、プレイリスト、アルバム、アーティスト、曲。
- 🔍 **検索** — アーティスト、曲、アルバム、プレイリスト、ステーションを検索でき、検索履歴も残ります。
- 💿 **アルバム、プレイリスト、アーティストのページ** — 「再生」「シャッフル」「ライブラリに追加」。人気の曲には Apple Music と同じように印が付きます。
- 🎵 **再生中** — 大きなアートワーク、なめらかな曲の切り替え、アートワークの色に染まる背景。コントロールは自動で隠れ、隠れている間は **←/→ で曲をスキップ**でき、なめらかに動くつまみで再生位置を調整できます。長い曲名はスクロールし、アートワーク、曲名、アーティスト名、時計がまとめてゆっくり漂うので、画面に焼き付きが残りません。音楽の再生中はテレビのスクリーンセーバーが起動せず、その間「再生中」タブのバーが動きます。
- ⭐ **お気に入り** — プレーヤーの星ボタン（Apple Music の ⭐ と同じ）。
- 📝 **歌詞** — Apple Music の、単語単位で同期する歌詞（プレーヤーの歌詞ボタンでオンにします）。
- 🗣️ **音声操作と自動化への対応** — アプリの外からステーションを開始したり、曲をスキップしたりできます（[自動化](#音声アシスタントと自動化)を参照）。オープンソースの音声リモコン [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice) と連携できます。
- 🌐 **9 言語のインターフェイス** — English、Deutsch、Español、Français、Português、Русский、हिन्दी、日本語、简体中文。テレビの言語に従います。「設定」→「言語」には、すべての言語がそれぞれの言語での名前で並びます。
- 🐢 **非力な TV ボックスでも軽快** — Xiaomi TV Box S（4×Cortex-A55、Mali-G31、RAM 2 GB）で調整済み：アイドル時の CPU 使用率はほぼ 0%、終わりのないアニメーションはなく、バックグラウンドでのダウンロードもありません。
- 🖱️ **Webサイトモード** — 画面上のポインタで操作する、Apple Music のフル機能の Webサイト。TV インターフェイスでまだできないことに使えます。

## インストール

### 必要なもの

- **Android 10 以降**を搭載した **Android TV / Google TV** デバイス（TV ボックス、スティック、Android TV / Google TV 搭載のテレビ）。
- **Apple Music のサブスクリプション**と **Apple ID**。
- 5 分ほどの時間。

### 方法 1 — 無料アプリ「Downloader」を使う（いちばん簡単、パソコン不要）

1. テレビで **Google Play** を開き、**Downloader**（AFTVnews 製）をインストールします。
2. Downloader からのアプリのインストールを許可します：**設定 → アプリ → セキュリティと制限 → 提供元不明のアプリ → Downloader → オン**
   *（項目の場所はテレビによって少し異なります。設定で「提供元不明のアプリ」を検索してください）*。
3. **Downloader** を開き、次のアドレスを入力して **Go** を押します：
   ```
   https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk
   ```
4. ダウンロードが終わったら**インストール**を押し、続けて**開く**を押します。

### 方法 2 — スマートフォンやパソコンからファイルを送る

1. [`encore.apk`](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk) をダウンロードします。
2. **Send Files to TV** や **LocalSend** などのアプリ、または USB メモリでテレビに送ります。
3. テレビのファイルマネージャでファイルを開き、**インストール**を押します（確認が表示されたら、そのファイルマネージャに「提供元不明のアプリ」を許可してください）。

### 方法 3 — ADB（上級者向け）

```bash
adb connect <テレビのIP>:5555
adb install encore.apk
```

### 初回起動

1. アプリの行から **encore** を開きます（音符の付いた赤いタイル）。
2. **サインイン**を押すと、リモコン向けに調整された Apple 自身のサインインページが開きます。**↑ / ↓** で入力欄やボタンを選び（赤い枠）、入力欄で **OK** を押すと画面キーボードが表示され、ボタンで **OK** を押すとそのボタンが押されます。Apple ID を入力 → 「続ける」 → パスワードを入力 → 「サインイン」と進みます。2 ファクタ認証のコードは、いつもどおり iPhone / Mac に届きます。
   > ヒント：スマートフォンの **Google TV** アプリはテレビのキーボードとして使えます。パスワードマネージャからパスワードを貼り付けることもできます。
3. これで完了です。encore が TV インターフェイスに切り替わります。サインインしたままになるので、次回からは「ホーム」が直接開きます。

> パスワードを入力するのは **Apple のページだけ**（`idmsa.apple.com`）です。encore がパスワードを見たり保存したりすることはありません。

## リモコンでの操作

| ボタン | 動作 |
|---|---|
| **← ↑ → ↓** | カード、行、上部のバーの間を移動します。タブはフォーカスが乗った時点で開きます。 |
| **行の末尾で → / 先頭で ←** | 次 / 前のタブに移動します（「ホーム」で **←** を押すと「再生中」に直接移動します）。 |
| **OK** | 曲やステーションを再生します。アルバム / プレイリスト / アーティストを開きます。 |
| **OK 長押し** | メニュー：「再生」「シャッフル」「次に再生」「最後に再生」「ライブラリに追加」「ステーションを作成」。 |
| **戻る** | 前のページ → 「ホーム」 → アプリを終了（音楽は一時停止します）。 |
| **再生/一時停止、次へ、前へ**（リモコンにある場合） | アプリ内のどこでも音楽を操作できます。 |

**再生中**画面では：

| ボタン | 動作 |
|---|---|
| 任意のキー | コントロールを表示（数秒後に隠れます） |
| コントロールが隠れているときに **← / →** | 前 / 次の曲 |
| **↓** で進行状況バーへ移動し、**← / →** | 1 回押すごとに 10 秒移動（押すのをやめると、なめらかに 1 回でシーク） |
| ⭐ | お気に入りに追加 / 削除 |
| 歌詞ボタン | 歌詞のオン / オフ |

## 音声アシスタントと自動化

encore は簡単なコマンドを Android のインテントとして受け付けるので、音声リモコンや Tasker のようなツール、スクリプトから操作できます：

```bash
# ステーション / プレイリスト / アルバムを再生（必要ならアプリを開き、音楽が始まるとプレーヤーを表示）
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play ra.978194965      # Apple Music 1
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play pl.<プレイリストID>

# プレーヤーを操作
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd next        # next | prev | pause | play | toggle
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd favorite    # ⭐ 再生中の曲をお気に入りに追加
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd unfavorite  # お気に入りから削除（お気に入りでなければ何もしない）
```

ID は Apple Music のリンクに含まれているものです（`music.apple.com/…/playlist/…/pl.xxxx`、ステーションは `ra.…`、アルバムは数字）。音声リモコン [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice) はまさにこの仕組みを使っています：「リモコン、音楽をかけて」と話しかけると TV ボックスが起動し、encore が開いて、あなたのステーションが流れ始めます。

## よくある質問

<details><summary><b>Android TV / Google TV 用の公式 Apple Music アプリはありますか？</b></summary>

ありません（2026 年時点）。Apple は Android スマートフォン向けと一部のスマートテレビ（Samsung、LG）向けに Apple Music を提供していますが、Android TV / Google TV のボックス向けには提供していません。
</details>

<details><summary><b>合法ですか？DRM を破っているのですか？</b></summary>

encore は鍵を破ったり取り出したり**しません**。曲の復号は、Apple のサーバーがお使いのアカウントに発行するライセンスを使って、テレビの Widevine が行います。Apple のページで開いたセッションを使用します。ご自身の有料サブスクリプションが必要です。encore は独立した非公式プロジェクトです。
</details>

<details><summary><b>手持ちの TV ボックスや Fire TV で動きますか？</b></summary>

**Xiaomi TV Box S（第 2 世代）、Google TV、Android 14** で動作を確認しています。Android 10 以降と Widevine を備えた Android TV / Google TV デバイスなら動くはずです（認定デバイスのほぼすべてが該当します：Chromecast with Google TV、NVIDIA Shield、Mi Box、Onn、Google TV 搭載のテレビ）。Changhong のテレビ（Android 11）や Sony Bravia（Android TV 12）で動いたという報告もあります。Fire TV は未検証です。報告をお待ちしています。
</details>

<details><summary><b>ロスレス、Dolby Atmos、ミュージックビデオは？</b></summary>

はい。設定で **Dolby Atmos** をオンにし、音質（ハイレゾロスレスまで）を選びます。Atmos はレシーバーやサウンドバーへそのまま出力されます。一部の曲の Atmos は Apple 製デバイス専用のため AAC で再生され、その旨が表示されます。ミュージックビデオは最大 1080p です。
</details>

<details><summary><b>アプリを離れても音楽は再生され続けますか？</b></summary>

はい、2.0 から音楽はバックグラウンドで続き、リモコンのボタンも使えます。ミュージックビデオは一時停止します。
</details>

<details><summary><b>別の国のコンテンツが表示される</b></summary>

Apple Music には、Apple ID の国のカタログが表示されます。サインインする前は、Webサイトが IP アドレスから国を推測することがあります。
</details>

## トラブルシューティング

| 問題 | 対処法 |
|---|---|
| 起動画面から先に進まない | インターネット接続を確認してください。起動画面は 30 秒で待つのをやめ、Webサイトを表示します。 |
| 毎回「サインインが必要です」と表示される | テレビの日付と時刻が正しいか確認し、「設定」→「Webサイトモード」からサインインし直してください。 |
| 音が出ない、または「再生できませんでした」と表示される | デバイスに Widevine が必要です（Google 認定のテレビにはすべて搭載されています）。music.apple.com でサブスクリプションが有効か確認してください。 |
| TV インターフェイスの代わりにポインタが表示される | **戻る**を押してください。Webサイトモードから TV インターフェイスに戻ります。 |
| アップデート後に表示がおかしい | 「設定」→「**データを更新**」を実行するか、Android の設定でアプリのストレージを消去してください（もう一度サインインが必要になります）。 |

## しくみ

- **サインイン** — サインインとセッションの更新のために Apple のページを開きます。パスワードが encore に見えることはありません。
- **インターフェイス** — Kotlin によるネイティブの Android ビュー（`ui/`）。独自のフォーカスエンジンと、GPU で描くガラス。
- **再生** — Media3 とテレビの Widevine。AAC、ロスレス、Dolby Atmos（レシーバーやサウンドバーへそのまま出力）、ミュージックビデオ。
- **AirPlay** — 独立した Rust ライブラリが音を受け取り、Android に渡します。
- **Rust コア** — プレイリスト、カバー、アーティストロゴ。

## ソースからビルド

Gradle は使わず、Makefile が Android SDK を直接呼び出します。必要なもの: **Android SDK**（build-tools 36.0.0、プラットフォーム `android-36`）、**NDK**、**JDK 17 以降**、**Kotlin** 2.0、Android ターゲット付きの **Rust**、**Node.js**、`make`、`adb`。

```bash
git clone -b native-ui https://github.com/chris-elric/apple-music-android-tv.git
cd apple-music-android-tv
make                                   # → build/amtv.apk
make install TV=192.168.1.50:5555
```

[`src/com/megarohas/amtv/ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/ui) · [`src/com/megarohas/amtv/player`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/player) · [`src/com/megarohas/amtv/data`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/data) · [`src/com/megarohas/amtv/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/airplay) · [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay) · [`rust/encore-core`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/encore-core) · [`res/raw/tv_i18n.js`](https://github.com/chris-elric/apple-music-android-tv/blob/native-ui/res/raw/tv_i18n.js) · [`tools`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/tools)

## クレジット

encore は多くの方の自由なソフトウェアに支えられています。コードを公開してくださった皆さんに感謝します。

- [**megarohas/apple-music-android-tv**](https://github.com/megarohas/apple-music-android-tv) (MIT) — このプロジェクトの出発点となった元のプロジェクト.
- [**SamsidParty/FocalSonic**](https://github.com/SamsidParty/FocalSonic) (GPL-3.0) — Dolby Atmos の再生方法。encore のプレーヤーにはその部分の移植が含まれます.
- [**metaneutrons/shairplay-rust**](https://github.com/metaneutrons/shairplay-rust) (LGPL-3.0) — AirPlay 1 / AirPlay 2 レシーバー。独立したライブラリ（`libairplay.so`）に収めています.
- [**st3fan/openairplay2**](https://github.com/st3fan/openairplay2) (MIT, © Stefan Arentz) — もう一つの AirPlay 2 エンジン.
- [shairplay](https://github.com/juhovh/shairplay), [playfair](https://github.com/EstebanKubata/playfair), [shairport-sync](https://github.com/mikebrady/shairport-sync), [pair_ap](https://github.com/ejurgensen/pair_ap) — AirPlay ライブラリの開発と検証の基になったプロジェクト.
- [**AndroidX Media3**](https://github.com/androidx/media) (Apache 2.0) — 曲、ビデオ、アニメーションカバーのプレーヤー.
- [**FFmpeg**](https://ffmpeg.org) (LGPL-2.1+) — ロスレス（ALAC）デコーダー.
- [**JObersi10/apple-music-tv**](https://github.com/JObersi10/apple-music-tv) — Apple の Web API の調査と TV インターフェイスのアイデア。コードのコピーはありません.
- [LRCLIB](https://lrclib.net), BetterLyrics, lyrics.ovh, QQ Music, NetEase, Kugou, Musixmatch — Apple に歌詞がないときの歌詞.
- [Material Icons](https://github.com/google/material-design-icons), [hls.js](https://github.com/video-dev/hls.js), [Kotlin](https://github.com/JetBrains/kotlin), [Guava](https://github.com/google/guava) (Apache 2.0) — アイコンとライブラリ.
- [Tokio](https://github.com/tokio-rs/tokio), [jni-rs](https://github.com/jni-rs/jni-rs), [ndk](https://github.com/rust-mobile/ndk) (MIT / Apache 2.0) — Rust 部分.
- [NeoNathoon](https://github.com/NeoNathoon) — フランス語訳。他の言語はまだネイティブの確認を受けていません。修正を歓迎します.
- [scikit-image](https://github.com/scikit-image/scikit-image) — スクリーンショットに写っているフリーの写真.

## 法的事項

encore は独立したオープンソースプロジェクトであり、**Apple Inc. と提携しておらず、Apple Inc. から許可も承認も受けていません。** Apple、Apple Music、Apple ID は Apple Inc. の商標であり、ここではこのアプリが何と連携して動作するかを説明するためにのみ使用しています。encore は Apple のアイコンやロゴを含まず、DRM を改変したり回避したりせず、有効な Apple Music のサブスクリプションを必要とします。スクリーンショット内のアルバムアートワークはそれぞれの所有者に帰属し、説明のために表示しています。

## プロジェクトを支援

encore が役に立ったら、こちらでコーヒーをおごってください: [Ko-fi](https://ko-fi.com/chriz_elric) ☕

## ライセンス

encore 独自のコード: [MIT](LICENSE) © 2026 megarohas とコントリビューター。一部は元のプロジェクトのライセンスのままです。FocalSonic から移植した Dolby Atmos 再生部分は **GPL-3.0**、AirPlay レシーバーは **LGPL-3.0**（shairplay-rust）と **MIT**（openairplay2）です。ソースと変更点は [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay) にあります。[NOTICE](NOTICE) もご覧ください。
