<div align="center">

<img src="docs/icon.png" width="96" alt="Иконка encore">

# encore — Apple Music для Android TV и Google TV

**Неофициальное приложение Apple Music для Android TV, Google TV, Xiaomi Mi Box, Chromecast with Google TV, NVIDIA Shield и других ТВ-приставок на Android — сделано под пульт.**

[![Скачать APK](https://img.shields.io/github/v/release/chris-elric/apple-music-android-tv?label=%D0%A1%D0%BA%D0%B0%D1%87%D0%B0%D1%82%D1%8C%20APK&color=fa233b&style=for-the-badge)](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk)
&nbsp;
[![MIT · LGPL · GPL](https://img.shields.io/badge/license-MIT%20%C2%B7%20LGPL%20%C2%B7%20GPL-333?style=for-the-badge)](#лицензия)
&nbsp;
[![Ko-fi](https://img.shields.io/badge/Ko--fi-%D0%9F%D0%BE%D0%B4%D0%B4%D0%B5%D1%80%D0%B6%D0%B0%D1%82%D1%8C-ff5e5b?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/chriz_elric)

[English](README.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · [Português](README.pt-BR.md) · **Русский** · [हिन्दी](README.hi.md) · [日本語](README.ja.md) · [简体中文](README.zh-CN.md)

[Установка за 5 минут](#установка) · [Управление пультом](#управление-пультом) · [Вопросы и ответы](#вопросы-и-ответы) · [Как это устроено](#как-это-устроено)

<img src="docs/screenshots/v2/now_full.jpg" width="820" alt="Экран «Сейчас играет» encore на телевизоре">

</div>

---

## Что это такое

**Официального приложения Apple Music для Android TV и Google TV нет.** Телефонное приложение Apple можно поставить на приставку вручную, но оно сделано под палец, и пультом им пользоваться мучительно. Можно транслировать музыку с телефона, но тогда пультом становится телефон.

**encore** — нормальное приложение Apple Music для телевизора:

- входишь в Apple ID **один раз**, на собственной странице входа Apple;
- ходишь стрелками пульта по разделам **Главная, Обзор, Радио, Медиатека и Поиск**;
- нажимаешь OK, и музыка играет, а на экране спокойный полноэкранный плеер.

Бесплатно и с открытым кодом. Версия 2 — **нативное приложение**: страница Apple нужна для входа, а всё остальное (экраны, тексты, плеер) рисует encore. Песни расшифровывает **Widevine** самого телевизора по лицензиям, которые Apple выдаёт твоему аккаунту.

> Нужна **подписка Apple Music**. encore не связан с Apple и не одобрен ею.

**Где код:** версия 2 — в ветке [`native-ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui); в `video-atmos-alac` остаётся код 1.4.x.

## Скриншоты

| | |
|:---:|:---:|
| <img src="docs/screenshots/v2/now_full.jpg" alt="Сейчас играет — обложка на весь экран"> | <img src="docs/screenshots/v2/now_classic.jpg" alt="Сейчас играет — классический вид"> |
| **Сейчас играет** — обложка на весь экран | **Сейчас играет** — классический вид |
| <img src="docs/screenshots/v2/artist.jpg" alt="Артист"> | <img src="docs/screenshots/v2/album.jpg" alt="Альбом"> |
| **Артист** | **Альбом** |
| <img src="docs/screenshots/v2/search.jpg" alt="Поиск"> | <img src="docs/screenshots/v2/library.jpg" alt="Медиатека"> |
| **Поиск** | **Медиатека** |

*Снимки версии 2.0 с примерным каталогом: вымышленные названия, свободные фото, интерфейс на испанском.*

## Возможности

### Новое в 2.0

- **Нативный интерфейс** — переписан на Kotlin и Rust вместо веб-страницы: стеклянные панели, карточки и меню, новые иконки, новый фокус.
- **Сейчас играет** — стеклянная карточка с управлением, переключателем «Обложка \| Видео» и списком «Далее».
- **Приёмник AirPlay** — музыка с iPhone, iPad или Mac в том же плеере.
- **Музыка в фоне** — играет дальше, когда выходишь из приложения.
- **Новые страницы альбома, поиска, артиста и настроек.**
- **Преломление стекла** (по желанию, Android 13+) и названия для программ чтения с экрана.

### encore

> **Версия 1.2.0** — теперь **encore**: клипы в настоящем видеоплеере, Dolby Atmos и Lossless, поиск по спискам, вход с первого раза. См. [список изменений](CHANGELOG.md).

- 🎛️ **Под пульт** — стрелки двигают по карточкам, OK включает или открывает, «Назад» возвращает. В каждом ряду запоминается, где ты был.
- 🏠 **Главная** — твои рекомендации: плейлисты «Made for You», недавно прослушанное, станции для тебя, новинки.
- 🧭 **Обзор и Радио** — подборки редакции Apple, чарты, прямой эфир (Apple Music 1, Hits, Country…) и радиошоу.
- 📚 **Медиатека** — недавно добавленные, плейлисты, альбомы, артисты, песни.
- 🔍 **Поиск** — артисты, песни, альбомы, плейлисты и станции, с историей запросов.
- 💿 **Страницы альбомов, плейлистов и артистов** — «Слушать», «Перемешать», «В медиатеку»; популярные треки отмечены, как в Apple Music.
- 🎵 **Сейчас играет** — крупная обложка, плавная смена треков, фон в цветах обложки. Кнопки прячутся сами, **←/→ без кнопок переключают треки**, перемотка с плавным ползунком. Длинные названия бегут строкой; обложка, название, исполнитель и часы медленно парят все вместе, чтобы ничего не выжигалось на экране. Пока играет музыка, заставка телевизора не включается, а полоски на вкладке «Сейчас играет» шевелятся.
- ⭐ **Избранное** — звезда в плеере (то же, что ⭐ в Apple Music).
- 📝 **Тексты песен** — синхронно по словам, из Apple Music (включаются кнопкой текста в плеере).
- 🗣️ **Голос и автоматизация** — включить станцию или переключить трек можно извне (см. [Автоматизация](#голосовые-ассистенты-и-автоматизация)); работает с открытым голосовым пультом [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice).
- 🌐 **Девять языков интерфейса** — English, Deutsch, Español, Français, Português, Русский, हिन्दी, 日本語 и 简体中文. Язык берётся из настроек телевизора; в «Настройки → Язык» они все в списке, каждый под своим названием.
- 🐢 **Быстро на слабых приставках** — отлажено на Xiaomi TV Box S (4×Cortex-A55, Mali-G31, 2 ГБ): в простое процессор почти не занят, нет бесконечных анимаций, в фоне ничего не качается.
- 🖱️ **Режим сайта** — полный сайт Apple Music с указателем на экране, для того, чего пока нет в ТВ-интерфейсе.

## Установка

### Что понадобится

- Устройство на **Android TV / Google TV** с **Android 10 или новее** (приставка, стик или телевизор).
- **Подписка Apple Music** и твой **Apple ID**.
- 5 минут.

### Способ 1 — через бесплатное приложение «Downloader» (проще всего, компьютер не нужен)

1. На телевизоре открой **Google Play** и установи **Downloader** (автор AFTVnews).
2. Разреши ему устанавливать приложения: **Настройки → Приложения → Безопасность и ограничения → Неизвестные источники → Downloader → Вкл.**
   *(на разных телевизорах путь немного отличается — поищи в настройках «Неизвестные источники»)*.
3. Открой **Downloader**, введи адрес и нажми **Go**:
   ```
   https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk
   ```
4. Когда загрузка закончится, нажми **Установить**, потом **Открыть**.

### Способ 2 — отправить файл с телефона или компьютера

1. Скачай [`encore.apk`](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk).
2. Отправь его на телевизор приложением вроде **Send Files to TV**, **LocalSend** или на флешке.
3. Открой файл на телевизоре файловым менеджером и нажми **Установить** (когда спросит, разреши файловому менеджеру «Неизвестные источники»).

### Способ 3 — через ADB (для тех, кто любит покопаться)

```bash
adb connect <IP-телевизора>:5555
adb install encore.apk
```

### Первый запуск

1. Открой **encore** в ряду приложений (красная плитка с нотой).
2. Нажми **Войти** — откроется страница входа Apple, приспособленная под пульт: **↑ / ↓** выбирают поле или кнопку (красная рамка), **OK** на поле открывает экранную клавиатуру, **OK** на кнопке нажимает её. Вводишь Apple ID → «Продолжить» → пароль → «Войти». Код двухфакторной проверки придёт на iPhone / Mac, как обычно.
   > Совет: приложение **Google TV** на телефоне работает как клавиатура для телевизора — туда можно вставить пароль из менеджера паролей.
3. Готово — encore переключится в ТВ-интерфейс. Вход сохраняется: в следующий раз сразу откроется главная.

> Пароль вводится **только на странице Apple** (`idmsa.apple.com`). encore его не видит и не хранит.

## Управление пультом

| Кнопка | Что делает |
|---|---|
| **← ↑ → ↓** | Перемещение по карточкам, рядам и верхней панели. Вкладка открывается, как только на неё попадаешь. |
| **→ в конце ряда / ← в начале** | Следующая / предыдущая вкладка (с главной **←** ведёт прямо в «Сейчас играет»). |
| **OK** | Включить песню или станцию, открыть альбом / плейлист / артиста. |
| **Удержание OK** | Меню: «Слушать», «Перемешать», «Сыграть следующим», «В конец очереди», «В медиатеку», «Станция по песне». |
| **Назад** | На предыдущую страницу → на главную → выход из приложения (музыка встаёт на паузу). |
| **Play/Pause, следующий, предыдущий** (если есть на пульте) | Управление музыкой из любого места приложения. |

В плеере («Сейчас играет»):

| Кнопка | Что делает |
|---|---|
| любая | Показывает кнопки (через несколько секунд они прячутся) |
| **← / →**, когда кнопки скрыты | Предыдущий / следующий трек |
| **↓** на полосу прогресса, потом **← / →** | Перемотка по 10 секунд (одна плавная перемотка, когда отпустишь) |
| ⭐ | В избранное / убрать из избранного |
| кнопка текста | Текст песни вкл. / выкл. |

## Голосовые ассистенты и автоматизация

encore понимает простые команды-интенты Android, поэтому им могут управлять голосовые пульты, программы автоматизации или скрипты:

```bash
# включить станцию / плейлист / альбом (откроет приложение, если нужно, и покажет плеер, когда пойдёт звук)
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play ra.978194965      # Apple Music 1
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play pl.<id-плейлиста>

# управление плеером
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd next        # next | prev | pause | play | toggle
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd favorite    # ⭐ добавить текущую песню
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd unfavorite  # убрать её (ничего не делает, если её там нет)
```

ID — те же, что в ссылках Apple Music (`music.apple.com/…/playlist/…/pl.xxxx`, станции `ra.…`, альбомы — числа). Голосовой пульт [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice) работает именно так: «Пульт, включи музыку» будит приставку, открывает encore и включает твою станцию.

## Вопросы и ответы

<details><summary><b>Есть ли официальное приложение Apple Music для Android TV / Google TV?</b></summary>

Нет (на 2026 год). У Apple есть Apple Music для Android-телефонов и для некоторых смарт-ТВ (Samsung, LG), но не для приставок на Android TV / Google TV.
</details>

<details><summary><b>Это законно? Взламывается ли защита?</b></summary>

encore **не** взламывает и не извлекает ключи: песни расшифровывает Widevine телевизора по лицензиям, которые сервер Apple выдаёт твоему аккаунту. Используется сессия, которую ты открываешь на странице Apple. Нужна своя платная подписка. encore — независимый неофициальный проект.
</details>

<details><summary><b>Заработает ли на моей приставке / Fire TV?</b></summary>

Проверено на **Xiaomi TV Box S (2-го поколения), Google TV, Android 14**. Должно работать на любом устройстве с Android TV / Google TV, Android 10+ и Widevine (а это практически все сертифицированные: Chromecast with Google TV, NVIDIA Shield, Mi Box, телевизоры с Google TV). Ещё пишут, что работает на телевизорах Changhong (Android 11) и Sony Bravia (Android TV 12). На Fire TV не проверялось — будем рады отчётам.
</details>

<details><summary><b>Lossless, Dolby Atmos, клипы?</b></summary>

Да. Включи **Dolby Atmos** в настройках и выбери качество звука (до Hi-Res Lossless). Atmos без изменений уходит на ресивер или саундбар. Atmos некоторых песен Apple отдаёт только своим устройствам: они играют в AAC, и приложение об этом сообщает. Клипы — до 1080p.
</details>

<details><summary><b>Играет ли музыка, если выйти из приложения?</b></summary>

Да, с версии 2.0: музыка играет в фоне, кнопки пульта продолжают работать. Клипы встают на паузу.
</details>

<details><summary><b>Подборки из другой страны</b></summary>

Apple Music показывает каталог страны твоего Apple ID. До входа сайт может угадать страну по IP-адресу.
</details>

## Если что-то не так

| Проблема | Что попробовать |
|---|---|
| Завис экран запуска | Проверь интернет; через 30 секунд экран запуска сдаётся и показывает сайт. |
| Каждый раз просит войти | Проверь дату и время на телевизоре; войди заново через «Настройки → Режим сайта». |
| Нет звука или «Не получилось включить» | Нужен Widevine (есть на всех телевизорах с сертификацией Google). Проверь, что подписка активна на music.apple.com. |
| Вместо ТВ-интерфейса появился указатель | Нажми **Назад** — из режима сайта он вернёт в ТВ-интерфейс. |
| После обновления что-то выглядит странно | «Настройки → Обновить данные» или очисти данные приложения в настройках Android (придётся войти заново). |

## Как это устроено

- **Вход** — страница Apple открывается для входа и обновления сессии; пароль encore не видит.
- **Интерфейс** — нативные экраны Android на Kotlin (`ui/`), свой движок фокуса и стекло, нарисованное на GPU.
- **Воспроизведение** — Media3 и Widevine телевизора: AAC, Lossless, Dolby Atmos (без изменений уходит на ресивер или саундбар) и клипы.
- **AirPlay** — отдельная библиотека на Rust принимает звук и передаёт его Android.
- **Ядро на Rust** — плейлисты, обложки и логотипы артистов.

## Сборка из исходников

Без Gradle: Makefile вызывает Android SDK напрямую. Нужны **Android SDK** (build-tools 36.0.0, платформа `android-36`), **NDK**, **JDK 17+**, **Kotlin** 2.0, **Rust** с целями Android, **Node.js**, `make` и `adb`.

```bash
git clone -b native-ui https://github.com/chris-elric/apple-music-android-tv.git
cd apple-music-android-tv
make                                   # → build/amtv.apk
make install TV=192.168.1.50:5555
```

[`src/com/megarohas/amtv/ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/ui) · [`src/com/megarohas/amtv/player`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/player) · [`src/com/megarohas/amtv/data`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/data) · [`src/com/megarohas/amtv/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/airplay) · [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay) · [`rust/encore-core`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/encore-core) · [`res/raw/tv_i18n.js`](https://github.com/chris-elric/apple-music-android-tv/blob/native-ui/res/raw/tv_i18n.js) · [`tools`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/tools)

## Благодарности

encore держится на свободных программах других людей. Спасибо всем, кто поделился своим кодом:

- [**megarohas/apple-music-android-tv**](https://github.com/megarohas/apple-music-android-tv) (MIT) — исходный проект, с которого начался этот.
- [**SamsidParty/FocalSonic**](https://github.com/SamsidParty/FocalSonic) (GPL-3.0) — воспроизведение Dolby Atmos: в плеере encore — порт этой части.
- [**metaneutrons/shairplay-rust**](https://github.com/metaneutrons/shairplay-rust) (LGPL-3.0) — приёмник AirPlay 1 и AirPlay 2, в отдельной библиотеке (`libairplay.so`).
- [**st3fan/openairplay2**](https://github.com/st3fan/openairplay2) (MIT, © Stefan Arentz) — второй движок AirPlay 2.
- [shairplay](https://github.com/juhovh/shairplay), [playfair](https://github.com/EstebanKubata/playfair), [shairport-sync](https://github.com/mikebrady/shairport-sync), [pair_ap](https://github.com/ejurgensen/pair_ap) — проекты, по которым создавались и проверялись библиотеки AirPlay.
- [**AndroidX Media3**](https://github.com/androidx/media) (Apache 2.0) — плеер песен, клипов и анимированных обложек.
- [**FFmpeg**](https://ffmpeg.org) (LGPL-2.1+) — декодер Lossless (ALAC).
- [**JObersi10/apple-music-tv**](https://github.com/JObersi10/apple-music-tv) — исследования веб-API Apple и идеи ТВ-интерфейса; код не копировался.
- [LRCLIB](https://lrclib.net), BetterLyrics, lyrics.ovh, QQ Music, NetEase, Kugou, Musixmatch — тексты, когда их нет у Apple.
- [Material Icons](https://github.com/google/material-design-icons), [hls.js](https://github.com/video-dev/hls.js), [Kotlin](https://github.com/JetBrains/kotlin), [Guava](https://github.com/google/guava) (Apache 2.0) — иконки и библиотеки.
- [Tokio](https://github.com/tokio-rs/tokio), [jni-rs](https://github.com/jni-rs/jni-rs), [ndk](https://github.com/rust-mobile/ndk) (MIT / Apache 2.0) — часть на Rust.
- [NeoNathoon](https://github.com/NeoNathoon) — французский перевод. Остальные языки носители пока не проверяли — исправления приветствуются.
- [scikit-image](https://github.com/scikit-image/scikit-image) — свободные фотографии на скриншотах.

## Правовое

encore — независимый проект с открытым кодом, **не связанный с Apple Inc., не уполномоченный и не одобренный ею.** Apple, Apple Music и Apple ID — товарные знаки Apple Inc. и упоминаются только чтобы описать, с чем работает приложение. encore не содержит иконок и логотипов Apple, не изменяет и не обходит DRM и требует действующей подписки Apple Music. Обложки на скриншотах принадлежат их правообладателям и показаны для иллюстрации.

## Поддержать проект

Если encore вам полезен, вы можете угостить меня кофе на [Ko-fi](https://ko-fi.com/chriz_elric) ☕

## Лицензия

Собственный код encore: [MIT](LICENSE) © 2026 megarohas и участники. Некоторые части сохраняют лицензию исходного проекта: воспроизведение Dolby Atmos, портированное из FocalSonic, — **GPL-3.0**, приёмник AirPlay — **LGPL-3.0** (shairplay-rust) и **MIT** (openairplay2). Их код со списком изменений — в [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay). См. [NOTICE](NOTICE).
