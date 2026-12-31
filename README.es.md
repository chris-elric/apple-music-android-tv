<div align="center">

<img src="docs/icon.png" width="96" alt="Ícono de encore">

# encore — Apple Music para Android TV y Google TV

**Una app no oficial de Apple Music para Android TV, Google TV, Xiaomi Mi Box, Chromecast with Google TV, NVIDIA Shield y otros TV box con Android, hecha para el control remoto.**

[![Descargar APK](https://img.shields.io/github/v/release/chris-elric/apple-music-android-tv?label=Descargar%20APK&color=fa233b&style=for-the-badge)](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk)
&nbsp;
[![MIT · LGPL · GPL](https://img.shields.io/badge/license-MIT%20%C2%B7%20LGPL%20%C2%B7%20GPL-333?style=for-the-badge)](#licencia)
&nbsp;
[![Ko-fi](https://img.shields.io/badge/Ko--fi-Ap%C3%B3yame-ff5e5b?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/chriz_elric)

[English](README.md) · [Deutsch](README.de.md) · **Español** · [Français](README.fr.md) · [Português](README.pt-BR.md) · [Русский](README.ru.md) · [हिन्दी](README.hi.md) · [日本語](README.ja.md) · [简体中文](README.zh-CN.md)

[Instalación en 5 minutos](#instalación) · [El control remoto](#uso-con-el-control-remoto) · [Preguntas frecuentes](#preguntas-frecuentes) · [Cómo funciona](#cómo-funciona)

<img src="docs/screenshots/v2/now_full.jpg" width="820" alt="Pantalla En reproducción de encore en un televisor">

</div>

---

## ¿Qué es esto?

No existe **ninguna app oficial de Apple Music para Android TV / Google TV**. La app de Apple para teléfonos Android se puede instalar manualmente, pero está pensada para pantallas táctiles y usarla con un control remoto es un suplicio. Transmitir desde el teléfono funciona, pero entonces tu teléfono pasa a ser el control remoto.

**encore** le da a tu televisor una app de Apple Music como debe ser:

- inicias sesión **una sola vez** con tu Apple ID, en la propia página de inicio de sesión de Apple;
- recorres **Inicio, Explorar, Radio, Biblioteca y Buscar** con las flechas del control remoto;
- presionas OK y suena la música, con una vista **En reproducción** tranquila y a pantalla completa;
- los videos musicales se ven en un reproductor de video de verdad, y Dolby Atmos y Lossless suenan con los decodificadores del propio televisor.

Es gratis y de código abierto. La versión 2 es una **app nativa**: la página de Apple se usa para iniciar sesión, y todo lo demás (pantallas, letras, reproductor) lo dibuja encore. Las canciones las descifra el **Widevine** del propio televisor, con las licencias que Apple le da a tu cuenta.

> Necesitas una **suscripción a Apple Music**. encore no está afiliada a Apple ni cuenta con su respaldo.

**Dónde está el código:** la versión 2 vive en la rama [`native-ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui); `video-atmos-alac` conserva el código de la 1.4.x.

## Capturas de pantalla

| | |
|:---:|:---:|
| <img src="docs/screenshots/v2/now_full.jpg" alt="En reproducción — portada a pantalla completa"> | <img src="docs/screenshots/v2/now_classic.jpg" alt="En reproducción — diseño clásico"> |
| **En reproducción** — portada a pantalla completa | **En reproducción** — diseño clásico |
| <img src="docs/screenshots/v2/artist.jpg" alt="Artista"> | <img src="docs/screenshots/v2/album.jpg" alt="Álbum"> |
| **Artista** | **Álbum** |
| <img src="docs/screenshots/v2/search.jpg" alt="Buscar"> | <img src="docs/screenshots/v2/library.jpg" alt="Biblioteca"> |
| **Buscar** | **Biblioteca** |

*Imágenes de la versión 2.0 con un catálogo de ejemplo: nombres inventados y fotos libres.*

## Funciones

### Novedades de la 2.0

- **Interfaz nativa** — reescrita en Kotlin y Rust en lugar de una página web: barras, tarjetas y menús de cristal líquido, íconos nuevos y otro foco.
- **En reproducción** — una tarjeta de cristal con los controles, el interruptor Portada \| Video y lo que sigue; portada a pantalla completa o diseño clásico.
- **Receptor AirPlay** — manda música desde un iPhone, iPad o Mac y vela en el mismo reproductor.
- **Música en segundo plano** — sigue sonando al salir de la app y responde al control remoto.
- **Páginas nuevas de álbum, búsqueda, artista y ajustes.**
- **Refracción del cristal** (opcional, Android 13+) y nombres para lectores de pantalla.

### encore

- 🎛️ **Hecha para el control remoto** — las flechas recorren las tarjetas, OK reproduce o abre, Atrás regresa. Cada fila recuerda dónde te quedaste.
- 🏠 **Inicio** — tus recomendaciones personales: playlists *Hechos para ti*, reproducciones recientes, estaciones para ti, nuevos lanzamientos.
- 🧭 **Explorar y Radio** — las secciones editoriales de Apple, listas de éxitos, radio en vivo (Apple Music 1, Hits, Country…) y programas de radio.
- 📚 **Biblioteca** — lo agregado recientemente, playlists, álbumes, artistas, canciones.
- 🔍 **Buscar** — artistas, canciones, álbumes, playlists y estaciones, con historial de búsqueda.
- 💿 **Páginas de álbum, playlist y artista** — Reproducir, Aleatorio, Agregar a la biblioteca; las canciones populares aparecen marcadas como en Apple Music.
- 🎬 **Videos musicales (v1.2)** — un reproductor integrado (Media3 / ExoPlayer, Widevine) hasta 1080p H.264. Calidad, **Formato de imagen** (proporción original, zoom o estirar) y subtítulos con tu propio estilo (fuente, tamaño, color, fondo, borde, posición).
- 🔊 **Dolby Atmos y Lossless (v1.2)** — Atmos (E-AC-3 JOC, enviado tal cual a tu receptor o barra de sonido) y ALAC Lossless / Hi-Res con el reproductor integrado; las canciones cuyo Atmos Apple solo ofrece para sus dispositivos suenan en AAC con un aviso. **Estadísticas de reproducción** y **diagnóstico detallado** entre las opciones de desarrollador ocultas (OK siete veces en la pestaña de Ajustes).
- 🔎 **Buscar en listas (v1.2)** — en álbumes, playlists y cada sección de la Biblioteca, la lista se filtra mientras escribes.
- 🎤 **Letras como en Apple Music (v1.2)** — tres puntos que se llenan en la introducción y en las pausas instrumentales; al final, los créditos de quién escribió la canción.
- 💿 **Álbumes y artistas más completos (v1.3)** — después de las canciones: los videos del álbum, Más de, Otras versiones, Aparece en, Quizá también te interese; descripciones y biografías completas en una hoja; cabeceras de artista que se funden con el color de la página, con su logotipo si lo activas.
- ✨ **Miniaturas animadas (v1.3)** — opcional: las portadas cobran vida en las tarjetas y en el álbum, y el artista muestra su retrato animado en la cabecera.
- ⭐ **Favoritos** — la estrella del reproductor (la misma que ⭐ en Apple Music).
- 📝 **Letra** — la letra de Apple Music sincronizada palabra por palabra (actívala con el botón de letra del reproductor).
- 🗣️ **Integración con voz y automatización** — inicia una estación o cambia de canción desde fuera de la app (consulta [Automatización](#asistentes-de-voz-y-automatización)); funciona con el control remoto por voz de código abierto [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice).
- 🌐 **Nueve idiomas de interfaz** — English, Deutsch, Español, Français, Português, Русский, हिन्दी, 日本語 y 简体中文. Sigue el idioma del televisor; Configuración → Idioma los muestra todos, cada uno con su propio nombre.
- 🖱️ **Modo sitio web** — el sitio web completo de Apple Music con un puntero en pantalla, para todo lo que la interfaz de TV aún no hace.

## Instalación

### Qué necesitas

- Un dispositivo **Android TV / Google TV** con **Android 10 o posterior** (TV box, sticks, televisores con Android TV / Google TV).
- Una **suscripción a Apple Music** y tu **Apple ID**.
- 5 minutos.

### Opción 1 — con la app gratuita “Downloader” (la más fácil, sin computadora)

1. En el televisor, abre **Google Play** e instala **Downloader** (de AFTVnews).
2. Permítele instalar apps: **Configuración → Apps → Seguridad y restricciones → Fuentes desconocidas → Downloader → Activado**
   *(la ruta cambia un poco de un televisor a otro; busca “Fuentes desconocidas” en Configuración)*.
3. Abre **Downloader**, escribe esta dirección y presiona **Go**:
   ```
   https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk
   ```
4. Cuando termine, presiona **Instalar** y luego **Abrir**.

### Opción 2 — envía el archivo desde tu teléfono o computadora

1. Descarga [`encore.apk`](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk).
2. Envíalo al televisor con una app como **Send Files to TV** o **LocalSend**, o con una memoria USB.
3. Ábrelo en el televisor con un administrador de archivos y presiona **Instalar** (cuando te lo pida, permite las “Fuentes desconocidas” para ese administrador de archivos).

### Opción 3 — ADB (para los más técnicos)

```bash
adb connect <IP-del-televisor>:5555
adb install encore.apk
```

### Primer inicio

1. Abre **encore** desde la fila de apps.
2. Presiona **Iniciar sesión** y se abrirá la propia página de inicio de sesión de Apple, adaptada al control remoto: **↑ / ↓** eligen un campo o un botón (marco rojo), **OK** en un campo abre el teclado en pantalla y **OK** en un botón lo presiona. Escribe tu Apple ID → Continuar → contraseña → Iniciar sesión. Los códigos de autenticación de dos factores llegan a tu iPhone / Mac como siempre.
   > Consejo: la app **Google TV** del teléfono funciona como teclado para el televisor; puedes pegar tu contraseña desde un administrador de contraseñas.
3. Listo: encore pasa a la interfaz de TV. Tu sesión queda iniciada; la próxima vez se abre directamente en Inicio.

> Tu contraseña se escribe **solo en la página de Apple** (`idmsa.apple.com`). encore nunca la ve ni la guarda.

## Uso con el control remoto

| Botón | Qué hace |
|---|---|
| **← ↑ → ↓** | Moverse entre tarjetas, filas y la barra superior. Las pestañas se abren en cuanto llegas a ellas. |
| **→ al final de una fila / ← al principio** | Saltar a la pestaña siguiente / anterior (desde Inicio, **←** va directo a En reproducción). |
| **OK** | Reproducir una canción o estación; abrir un álbum / playlist / artista. |
| **Mantener presionado OK** | Menú: Reproducir, Aleatorio, Reproducir a continuación, Reproducir al final, Agregar a la biblioteca, Crear estación. |
| **Atrás** | Volver a la página anterior → Inicio → pregunta si quieres cerrar encore o seguir. |
| **Reproducir/Pausar, Siguiente, Anterior** (si tu control remoto los tiene) | Controlar la música desde cualquier parte de la app. |

En la pantalla **En reproducción**:

| Botón | Qué hace |
|---|---|
| cualquier botón | Muestra los controles (se ocultan a los pocos segundos) |
| **← / →** con los controles ocultos | Canción anterior / siguiente |
| **↓** hasta la barra de progreso y luego **← / →** | Avanza o retrocede 10 s por pulsación (un solo salto fluido cuando te detienes) |
| ⭐ | Agregar a favoritos / quitar de favoritos |
| botón de letra | Activar / desactivar la letra |

## Asistentes de voz y automatización

encore acepta comandos simples como intents de Android, así que la pueden manejar controles remotos por voz, herramientas tipo Tasker o un script:

```bash
# inicia una estación / playlist / álbum (abre la app si hace falta y muestra el reproductor cuando empieza la música)
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play ra.978194965      # Apple Music 1
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play pl.<id-de-playlist>

# controla el reproductor
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd next        # next | prev | pause | play | toggle
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd favorite    # ⭐ agrega la canción actual
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd unfavorite  # la quita (no hace nada si no es favorita)
```

Los ID son los de los enlaces de Apple Music (`music.apple.com/…/playlist/…/pl.xxxx`, las estaciones `ra.…`, los álbumes son números). El control remoto por voz [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice) usa exactamente esto: *“Remote, play music”* despierta el TV box, abre encore e inicia tu estación.

## Preguntas frecuentes

<details><summary><b>¿Hay una app oficial de Apple Music para Android TV / Google TV?</b></summary>

No (al menos en 2026). Apple ofrece Apple Music para teléfonos Android y para algunos televisores inteligentes (Samsung, LG), pero no para dispositivos Android TV / Google TV.
</details>

<details><summary><b>¿Es legal? ¿Rompe el DRM?</b></summary>

encore **no** rompe ni extrae ninguna clave: las canciones las descifra el Widevine del televisor, con las licencias que el servidor de Apple le da a tu cuenta. Usa la sesión que abres en la página de Apple. Necesitas tu propia suscripción de pago. encore es un proyecto independiente y no oficial.
</details>

<details><summary><b>¿Funcionará en mi TV box / Fire TV?</b></summary>

Está probada en un **Xiaomi TV Box S (2.ª generación), Google TV, Android 14**. Debería funcionar en cualquier dispositivo Android TV / Google TV con Android 10+ y Widevine (es decir, prácticamente todos los dispositivos certificados: Chromecast with Google TV, NVIDIA Shield, Mi Box, Onn, televisores con Google TV). Algunas personas también indicaron que funciona en un televisor Changhong (Android 11) y en un Sony Bravia (Android TV 12). Fire TV aún no se ha probado: cualquier informe es bienvenido.
</details>

<details><summary><b>¿Lossless, Dolby Atmos, videos musicales?</b></summary>

Sí, desde la 1.2. Activa **Dolby Atmos** y elige una **Calidad de audio** (hasta Hi-Res Lossless) en Configuración: esas canciones suenan entonces con el reproductor integrado (Media3) y el Widevine del televisor, y el Atmos se envía tal cual a tu receptor o barra de sonido. Apple ofrece el Atmos de algunas canciones solo para sus propios dispositivos (FairPlay); esas suenan en AAC y la app lo avisa. Los videos musicales se reproducen hasta 1080p.
</details>

<details><summary><b>¿La música sigue sonando si salgo de la app?</b></summary>

Sí, desde la 2.0: la música sigue en segundo plano y responde al control remoto. Los videos musicales se pausan. **Atrás** en Inicio pregunta si quieres cerrar encore por completo.
</details>

<details><summary><b>El contenido es de otro país</b></summary>

Apple Music muestra el catálogo del país de tu Apple ID. Antes de que inicies sesión, el sitio web puede deducir un país a partir de tu dirección IP.
</details>

## Solución de problemas

| Problema | Prueba esto |
|---|---|
| Se queda en la pantalla de arranque | Revisa la conexión a internet; la pantalla de arranque deja de esperar a los 30 s y muestra el sitio web. |
| “Necesitas iniciar sesión” cada vez | Asegúrate de que la fecha y la hora del televisor sean correctas; vuelve a iniciar sesión desde Configuración → Modo sitio web. |
| No hay sonido o aparece “No se pudo reproducir” | Tu dispositivo necesita Widevine (todos los televisores certificados por Google lo tienen). Comprueba que tu suscripción esté activa en music.apple.com. |
| Aparece el puntero en lugar de la interfaz de TV | Presiona **Atrás**: vuelve del modo sitio web a la interfaz de TV. |
| Algo se ve mal después de una actualización | Configuración → **Actualizar datos**, o borra el almacenamiento de la app en la configuración de Android (tendrás que volver a iniciar sesión). |
| Un video o una canción Atmos no se reproduce | Presiona OK **siete veces** en la pestaña de Ajustes para ver las opciones de desarrollador, activa **Diagnóstico detallado de reproducción**, vuelve a intentarlo y mira (o toma foto de) las líneas rojas y ámbar; **Registro de diagnóstico DRM** guarda las últimas. |
| Un video se ve estirado o con barras | En el reproductor, **Formato de imagen**: Original (predeterminado), Zoom o Estirar. |
| El Atmos suena en AAC en canciones que antes funcionaban | Algo está grabando o transmitiendo la pantalla del televisor (Android muestra un ícono de transmitir en la esquina). Detenlo y vuelve a poner la canción. |

## Cómo funciona

- **Inicio de sesión** — la página de Apple se abre en una vista web para iniciar sesión y renovarla; encore nunca ve tu contraseña.
- **Interfaz** — vistas nativas de Android en Kotlin (`ui/`), con su propio motor de foco para el control remoto y el cristal dibujado en la GPU.
- **Reproducción** — Media3 con el Widevine del televisor: AAC, Lossless, Dolby Atmos (enviado tal cual a tu receptor o barra de sonido) y videos musicales.
- **AirPlay** — una biblioteca aparte en Rust recibe el sonido y se lo entrega a Android.
- **Núcleo en Rust** — listas de reproducción, portadas y logotipos de artista.

## Compilar desde el código fuente

Sin Gradle: el Makefile llama directamente al Android SDK. Necesitas **Android SDK** (build-tools 36.0.0, plataforma `android-36`), **NDK**, **JDK 17+**, **Kotlin** 2.0, **Rust** con los objetivos de Android, **Node.js**, `make` y `adb`.

```bash
git clone -b native-ui https://github.com/chris-elric/apple-music-android-tv.git
cd apple-music-android-tv
make                                   # → build/amtv.apk
make install TV=192.168.1.50:5555
```

[`src/com/megarohas/amtv/ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/ui) · [`src/com/megarohas/amtv/player`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/player) · [`src/com/megarohas/amtv/data`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/data) · [`src/com/megarohas/amtv/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/airplay) · [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay) · [`rust/encore-core`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/encore-core) · [`res/raw/tv_i18n.js`](https://github.com/chris-elric/apple-music-android-tv/blob/native-ui/res/raw/tv_i18n.js) · [`tools`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/tools)

## Créditos

encore existe gracias al software libre de otras personas. Gracias a quienes compartieron su código:

- [**megarohas/apple-music-android-tv**](https://github.com/megarohas/apple-music-android-tv) (MIT) — el proyecto original del que partió este.
- [**SamsidParty/FocalSonic**](https://github.com/SamsidParty/FocalSonic) (GPL-3.0) — la forma de reproducir Dolby Atmos: el reproductor de encore lleva una adaptación de esa parte.
- [**metaneutrons/shairplay-rust**](https://github.com/metaneutrons/shairplay-rust) (LGPL-3.0) — el receptor AirPlay 1 y AirPlay 2, en su propia biblioteca (`libairplay.so`).
- [**st3fan/openairplay2**](https://github.com/st3fan/openairplay2) (MIT, © Stefan Arentz) — el segundo motor de AirPlay 2.
- [shairplay](https://github.com/juhovh/shairplay), [playfair](https://github.com/EstebanKubata/playfair), [shairport-sync](https://github.com/mikebrady/shairport-sync), [pair_ap](https://github.com/ejurgensen/pair_ap) — los proyectos con los que se construyeron y verificaron las bibliotecas de AirPlay.
- [**AndroidX Media3**](https://github.com/androidx/media) (Apache 2.0) — el reproductor de canciones, videos y portadas animadas.
- [**FFmpeg**](https://ffmpeg.org) (LGPL-2.1+) — el decodificador Lossless (ALAC).
- [**JObersi10/apple-music-tv**](https://github.com/JObersi10/apple-music-tv) — investigación sobre la API web de Apple e ideas para la interfaz de TV; no se copió código.
- [LRCLIB](https://lrclib.net), BetterLyrics, lyrics.ovh, QQ Music, NetEase, Kugou, Musixmatch — las letras cuando Apple no las tiene.
- [Material Icons](https://github.com/google/material-design-icons), [hls.js](https://github.com/video-dev/hls.js), [Kotlin](https://github.com/JetBrains/kotlin), [Guava](https://github.com/google/guava) (Apache 2.0) — íconos y bibliotecas.
- [Tokio](https://github.com/tokio-rs/tokio), [jni-rs](https://github.com/jni-rs/jni-rs), [ndk](https://github.com/rust-mobile/ndk) (MIT / Apache 2.0) — la parte en Rust.
- [NeoNathoon](https://github.com/NeoNathoon) — la traducción al francés. Los demás idiomas aún no los han revisado hablantes nativos: se agradecen las correcciones.
- [scikit-image](https://github.com/scikit-image/scikit-image) — las fotos libres de ejemplo que se ven en las capturas.

## Aviso legal

encore es un proyecto independiente de código abierto, **no afiliado a Apple Inc. ni autorizado ni respaldado por Apple Inc.** Apple, Apple Music y Apple ID son marcas comerciales de Apple Inc. y aquí se usan solo para describir con qué funciona la app. encore no incluye íconos ni logotipos de Apple, no modifica ni elude el DRM y requiere una suscripción válida a Apple Music. Las portadas de álbumes de las capturas de pantalla pertenecen a sus propietarios y se muestran con fines ilustrativos.

## Apoya el proyecto

Si encore te sirve, puedes invitarme un café en [Ko-fi](https://ko-fi.com/chriz_elric) ☕

## Licencia

Código propio de encore: [MIT](LICENSE) © 2026 megarohas y colaboradores. Algunas partes conservan la licencia del proyecto del que vienen: la reproducción de Dolby Atmos adaptada de FocalSonic es **GPL-3.0**, y el receptor AirPlay es **LGPL-3.0** (shairplay-rust) y **MIT** (openairplay2). Su código, con la lista de cambios de encore, está en [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay). Consulta [NOTICE](NOTICE).
