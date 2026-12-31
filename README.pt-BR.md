<div align="center">

<img src="docs/icon.png" width="96" alt="Ícone do encore">

# encore — Apple Music para Android TV e Google TV

**Um app não oficial do Apple Music para Android TV, Google TV, Xiaomi Mi Box, Chromecast with Google TV, NVIDIA Shield e outros TV boxes com Android — feito para o controle remoto.**

[![Baixar APK](https://img.shields.io/github/v/release/chris-elric/apple-music-android-tv?label=Baixar%20APK&color=fa233b&style=for-the-badge)](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk)
&nbsp;
[![MIT · LGPL · GPL](https://img.shields.io/badge/license-MIT%20%C2%B7%20LGPL%20%C2%B7%20GPL-333?style=for-the-badge)](#licença)
&nbsp;
[![Ko-fi](https://img.shields.io/badge/Ko--fi-Apoiar-ff5e5b?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/chriz_elric)

[English](README.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · **Português** · [Русский](README.ru.md) · [हिन्दी](README.hi.md) · [日本語](README.ja.md) · [简体中文](README.zh-CN.md)

[Instale em 5 minutos](#instalação) · [Controle remoto](#usando-com-o-controle-remoto) · [Perguntas frequentes](#perguntas-frequentes) · [Como funciona](#como-funciona)

<img src="docs/screenshots/v2/now_full.jpg" width="820" alt="Tela Reproduzindo do encore em uma TV">

</div>

---

## O que é isto?

Não existe **nenhum app oficial do Apple Music para Android TV / Google TV**. O app da Apple para celulares Android pode ser instalado manualmente, mas foi feito para telas sensíveis ao toque e usá-lo com o controle remoto é um sofrimento. Transmitir do celular funciona, mas aí o celular vira o controle remoto.

O **encore** dá à sua TV um app do Apple Music de verdade:

- você inicia sessão **uma única vez** com seu Apple ID, na própria página de início de sessão da Apple;
- você navega por **Início, Explorar, Rádio, Biblioteca e Buscar** com as setas do controle remoto;
- você pressiona OK e a música toca, com uma visualização **Reproduzindo** tranquila e em tela cheia.

É gratuito e de código aberto. A versão 2 é um **app nativo**: a página da Apple serve para iniciar sessão, e todo o resto (telas, letras, player) é desenhado pelo encore. As músicas são decifradas pelo **Widevine** da própria TV, com as licenças que a Apple dá à sua conta.

> É preciso ter uma **assinatura do Apple Music**. O encore não é afiliado à Apple nem endossado por ela.

**Onde está o código:** a versão 2 fica no branch [`native-ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui); `video-atmos-alac` guarda o código da 1.4.x.

## Capturas de tela

| | |
|:---:|:---:|
| <img src="docs/screenshots/v2/now_full.jpg" alt="Reproduzindo — capa em tela cheia"> | <img src="docs/screenshots/v2/now_classic.jpg" alt="Reproduzindo — layout clássico"> |
| **Reproduzindo** — capa em tela cheia | **Reproduzindo** — layout clássico |
| <img src="docs/screenshots/v2/artist.jpg" alt="Artista"> | <img src="docs/screenshots/v2/album.jpg" alt="Álbum"> |
| **Artista** | **Álbum** |
| <img src="docs/screenshots/v2/search.jpg" alt="Buscar"> | <img src="docs/screenshots/v2/library.jpg" alt="Biblioteca"> |
| **Buscar** | **Biblioteca** |

*Imagens da versão 2.0 com um catálogo de exemplo: nomes inventados, fotos livres, interface em espanhol.*

## Recursos

### Novidades da 2.0

- **Interface nativa** — reescrita em Kotlin e Rust em vez de uma página web: barras, cartões e menus de vidro, ícones novos e novo foco.
- **Reproduzindo** — um cartão de vidro com os controles, a chave Capa \| Vídeo e o que vem a seguir.
- **Receptor AirPlay** — envie música de um iPhone, iPad ou Mac para o mesmo player.
- **Música em segundo plano** — continua tocando ao sair do app.
- **Novas páginas de álbum, busca, artista e ajustes.**
- **Refração do vidro** (opcional, Android 13+) e nomes para leitores de tela.

### encore

> **Versão 1.2.0** — agora se chama **encore**: videoclipes em um player de verdade, Dolby Atmos e Lossless, busca nas listas e um único login. Veja o [changelog](CHANGELOG.md).

- 🎛️ **Feito para o controle remoto** — as setas passam de um item a outro, OK reproduz ou abre, Voltar retorna. O foco lembra onde você estava em cada fileira.
- 🏠 **Início** — suas recomendações pessoais: playlists *Feito para Você*, o que você ouviu recentemente, estações para você, lançamentos.
- 🧭 **Explorar e Rádio** — seleções editoriais da Apple, paradas, rádio ao vivo (Apple Music 1, Hits, Country…) e programas de rádio.
- 📚 **Biblioteca** — adicionados recentemente, playlists, álbuns, artistas, músicas.
- 🔍 **Buscar** — artistas, músicas, álbuns, playlists e estações, com histórico de buscas.
- 💿 **Páginas de álbum, playlist e artista** — Reproduzir, Aleatório, Adicionar à Biblioteca; as faixas populares são marcadas como no Apple Music.
- 🎵 **Reproduzindo** — capa grande, troca suave de faixas, fundo tingido pelas cores da capa; os controles se escondem sozinhos, **←/→ pulam faixas** enquanto estão escondidos, e dá para avançar ou voltar na faixa com um marcador que desliza suavemente. Títulos longos rolam; a capa, o título, o artista e o relógio flutuam juntos devagar, para nada ficar marcado na tela. O protetor de tela da TV não aparece enquanto a música toca, e as barrinhas da aba Reproduzindo se mexem enquanto ela toca.
- ⭐ **Favoritos** — a estrela no player (a mesma ⭐ do Apple Music).
- 📝 **Letra** — letras sincronizadas palavra por palavra, vindas do Apple Music (ative-as com o botão de letra no player).
- 🗣️ **Integração com voz e automação** — inicie uma estação ou pule faixas de fora do app (veja [Automação](#assistentes-de-voz-e-automação)); funciona com o controle remoto por voz de código aberto [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice).
- 🌐 **Nove idiomas de interface** — English, Deutsch, Español, Français, Português, Русский, हिन्दी, 日本語 e 简体中文. O app segue o idioma da TV; Ajustes → Idioma lista todos, cada um com o próprio nome.
- 🐢 **Rápido em TV boxes fracos** — otimizado em um Xiaomi TV Box S (4×Cortex-A55, Mali-G31, 2 GB de RAM): CPU em repouso ≈ 0 %, sem animações infinitas, nada baixado em segundo plano.
- 🖱️ **Modo site** — o site completo do Apple Music com um ponteiro na tela, para tudo o que a interface de TV ainda não faz.

## Instalação

### O que você precisa

- Um aparelho **Android TV / Google TV** com **Android 10 ou mais recente** (TV boxes, sticks, TVs com Android TV / Google TV).
- Uma **assinatura do Apple Music** e seu **Apple ID**.
- 5 minutos.

### Opção 1 — com o app gratuito “Downloader” (o mais fácil, sem computador)

1. Na TV, abra o **Google Play** e instale o **Downloader** (da AFTVnews).
2. Permita que ele instale apps: **Configurações → Apps → Segurança e restrições → Fontes desconhecidas → Downloader → Ativado**
   *(o caminho varia um pouco de uma TV para outra; procure “Fontes desconhecidas” nas Configurações)*.
3. Abra o **Downloader**, digite este endereço e pressione **Go**:
   ```
   https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk
   ```
4. Quando terminar, pressione **Instalar** e depois **Abrir**.

### Opção 2 — envie o arquivo do celular ou do computador

1. Baixe o [`encore.apk`](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk).
2. Envie-o para a TV com um app como **Send Files to TV**, **LocalSend** ou um pendrive.
3. Abra-o na TV com um gerenciador de arquivos e pressione **Instalar** (permita “Fontes desconhecidas” para esse gerenciador de arquivos quando for solicitado).

### Opção 3 — ADB (para quem gosta de fuçar)

```bash
adb connect <IP-da-TV>:5555
adb install encore.apk
```

### Primeiro uso

1. Abra o **encore** na fileira de apps (ícone vermelho com uma nota musical).
2. Pressione **Iniciar Sessão** — a própria página de início de sessão da Apple se abre, adaptada para o controle remoto: **↑ / ↓** escolhem um campo ou botão (moldura vermelha), **OK** em um campo abre o teclado na tela, **OK** em um botão o pressiona. Digite seu Apple ID → Continuar → senha → Iniciar Sessão. Os códigos de autenticação de dois fatores chegam ao seu iPhone / Mac, como de costume.
   > Dica: o app **Google TV** no celular funciona como teclado para a TV — dá para colar a senha de um gerenciador de senhas.
3. Pronto — o encore passa para a interface de TV. A sessão continua iniciada; da próxima vez, ele abre direto no Início.

> Sua senha é digitada **somente na página da Apple** (`idmsa.apple.com`). O encore nunca a vê nem a armazena.

## Usando com o controle remoto

| Botão | O que faz |
|---|---|
| **← ↑ → ↓** | Move entre itens, fileiras e a barra superior. As abas abrem assim que você chega nelas. |
| **→ no fim de uma fileira / ← no começo** | Pula para a aba seguinte / anterior (no Início, **←** vai direto para Reproduzindo). |
| **OK** | Reproduz uma música ou estação, abre um álbum / playlist / artista. |
| **Segurar OK** | Menu: Reproduzir, Aleatório, Reproduzir a Seguir, Reproduzir por Último, Adicionar à Biblioteca, Criar Estação. |
| **Voltar** | Volta à página anterior → Início → sai do app (a música é pausada). |
| **Play/Pause, Próxima, Anterior** (se o seu controle tiver esses botões) | Controla a música em qualquer lugar do app. |

Em **Reproduzindo**:

| Botão | O que faz |
|---|---|
| qualquer tecla | Mostra os controles (eles somem após alguns segundos) |
| **← / →** com os controles escondidos | Faixa anterior / próxima |
| **↓** até a barra de progresso, depois **← / →** | Avança ou volta 10 s a cada clique (um único salto suave quando você parar) |
| ⭐ | Adiciona aos / remove dos Favoritos |
| botão de letra | Ativa / desativa a letra |

## Assistentes de voz e automação

O encore aceita comandos simples como intents do Android, então controles remotos por voz, ferramentas do tipo Tasker ou um script podem comandá-lo:

```bash
# inicia uma estação / playlist / álbum (abre o app se precisar, mostra o player quando a música começa)
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play ra.978194965      # Apple Music 1
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play pl.<id-da-playlist>

# controla o player
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd next        # next | prev | pause | play | toggle
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd favorite    # ⭐ adiciona a música atual
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd unfavorite  # remove a música (não faz nada se ela não for favorita)
```

Os IDs são os dos links do Apple Music (`music.apple.com/…/playlist/…/pl.xxxx`, estações `ra.…`, álbuns são números). O controle remoto por voz [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice) usa exatamente isso: *“Remote, play music”* acorda o TV box, abre o encore e inicia a sua estação.

## Perguntas frequentes

<details><summary><b>Existe um app oficial do Apple Music para Android TV / Google TV?</b></summary>

Não (em 2026). A Apple oferece o Apple Music para celulares Android e para algumas smart TVs (Samsung, LG), mas não para TV boxes Android TV / Google TV.
</details>

<details><summary><b>Está dentro da lei? Ele quebra o DRM?</b></summary>

O encore **não** quebra nem extrai nenhuma chave: as músicas são decifradas pelo Widevine da TV, com as licenças que o servidor da Apple dá à sua conta. Ele usa a sessão que você abre na página da Apple. É preciso ter sua própria assinatura paga. O encore é um projeto independente e não oficial.
</details>

<details><summary><b>Funciona no meu TV box / Fire TV?</b></summary>

Ele é testado em um **Xiaomi TV Box S (2ª geração), Google TV, Android 14**. Deve funcionar em qualquer aparelho Android TV / Google TV com Android 10+ e Widevine (ou seja, praticamente todos os aparelhos certificados: Chromecast with Google TV, NVIDIA Shield, Mi Box, Onn, TVs com Google TV). Também há relatos de que funciona em uma TV Changhong (Android 11) e em uma Sony Bravia (Android TV 12). O Fire TV não foi testado — relatos são bem-vindos.
</details>

<details><summary><b>Lossless, Dolby Atmos, videoclipes?</b></summary>

Sim. Ative **Dolby Atmos** nos ajustes e escolha a qualidade de áudio (até Hi-Res Lossless). O Atmos é enviado sem alteração ao receiver ou soundbar. A Apple oferece o Atmos de algumas músicas só nos próprios aparelhos; essas tocam em AAC e o app avisa. Os videoclipes vão até 1080p.
</details>

<details><summary><b>A música continua tocando quando eu saio do app?</b></summary>

Sim, desde a 2.0: a música continua em segundo plano e as teclas do controle seguem funcionando. Os videoclipes são pausados.
</details>

<details><summary><b>O conteúdo é de outro país</b></summary>

O Apple Music mostra o catálogo do país do seu Apple ID. Antes de você iniciar sessão, o site pode deduzir um país pelo seu endereço IP.
</details>

## Solução de problemas

| Problema | Tente isto |
|---|---|
| Travado na tela de abertura | Verifique a conexão com a internet; a tela de abertura desiste após 30 s e mostra o site. |
| “É preciso iniciar sessão” toda vez | Confira se a data e a hora da TV estão corretas; inicie sessão de novo em Ajustes → Modo site. |
| Sem som, ou “Falha ao reproduzir” | Seu aparelho precisa ter Widevine (todas as TVs certificadas pelo Google têm). Confira se a sua assinatura está ativa em music.apple.com. |
| Aparece o ponteiro em vez da interface de TV | Pressione **Voltar** — ele sai do modo site e volta para a interface de TV. |
| Algo parece errado depois de uma atualização | Ajustes → **Atualizar dados**, ou limpe o armazenamento do app nas configurações do Android (você vai precisar iniciar sessão de novo). |

## Como funciona

- **Início de sessão** — a página da Apple é aberta para entrar e renovar a sessão; o encore nunca vê sua senha.
- **Interface** — views nativas do Android em Kotlin (`ui/`), com motor de foco próprio e vidro desenhado na GPU.
- **Reprodução** — Media3 com o Widevine da TV: AAC, Lossless, Dolby Atmos (enviado sem alteração ao receiver ou soundbar) e videoclipes.
- **AirPlay** — uma biblioteca separada em Rust recebe o som e o entrega ao Android.
- **Núcleo em Rust** — playlists, capas e logos de artistas.

## Compilar a partir do código-fonte

Sem Gradle: o Makefile chama o Android SDK diretamente. É preciso **Android SDK** (build-tools 36.0.0, plataforma `android-36`), **NDK**, **JDK 17+**, **Kotlin** 2.0, **Rust** com os targets do Android, **Node.js**, `make` e `adb`.

```bash
git clone -b native-ui https://github.com/chris-elric/apple-music-android-tv.git
cd apple-music-android-tv
make                                   # → build/amtv.apk
make install TV=192.168.1.50:5555
```

[`src/com/megarohas/amtv/ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/ui) · [`src/com/megarohas/amtv/player`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/player) · [`src/com/megarohas/amtv/data`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/data) · [`src/com/megarohas/amtv/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/airplay) · [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay) · [`rust/encore-core`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/encore-core) · [`res/raw/tv_i18n.js`](https://github.com/chris-elric/apple-music-android-tv/blob/native-ui/res/raw/tv_i18n.js) · [`tools`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/tools)

## Créditos

O encore existe graças ao software livre de outras pessoas. Obrigado a quem compartilhou seu código:

- [**megarohas/apple-music-android-tv**](https://github.com/megarohas/apple-music-android-tv) (MIT) — o projeto original de onde este partiu.
- [**SamsidParty/FocalSonic**](https://github.com/SamsidParty/FocalSonic) (GPL-3.0) — a reprodução de Dolby Atmos: o player do encore traz uma adaptação dessa parte.
- [**metaneutrons/shairplay-rust**](https://github.com/metaneutrons/shairplay-rust) (LGPL-3.0) — o receptor AirPlay 1 e AirPlay 2, em sua própria biblioteca (`libairplay.so`).
- [**st3fan/openairplay2**](https://github.com/st3fan/openairplay2) (MIT, © Stefan Arentz) — o segundo motor de AirPlay 2.
- [shairplay](https://github.com/juhovh/shairplay), [playfair](https://github.com/EstebanKubata/playfair), [shairport-sync](https://github.com/mikebrady/shairport-sync), [pair_ap](https://github.com/ejurgensen/pair_ap) — os projetos usados para construir e verificar as bibliotecas de AirPlay.
- [**AndroidX Media3**](https://github.com/androidx/media) (Apache 2.0) — o player de músicas, vídeos e capas animadas.
- [**FFmpeg**](https://ffmpeg.org) (LGPL-2.1+) — o decodificador Lossless (ALAC).
- [**JObersi10/apple-music-tv**](https://github.com/JObersi10/apple-music-tv) — pesquisa sobre a API web da Apple e ideias para a interface de TV; nenhum código foi copiado.
- [LRCLIB](https://lrclib.net), BetterLyrics, lyrics.ovh, QQ Music, NetEase, Kugou, Musixmatch — as letras quando a Apple não tem.
- [Material Icons](https://github.com/google/material-design-icons), [hls.js](https://github.com/video-dev/hls.js), [Kotlin](https://github.com/JetBrains/kotlin), [Guava](https://github.com/google/guava) (Apache 2.0) — ícones e bibliotecas.
- [Tokio](https://github.com/tokio-rs/tokio), [jni-rs](https://github.com/jni-rs/jni-rs), [ndk](https://github.com/rust-mobile/ndk) (MIT / Apache 2.0) — a parte em Rust.
- [NeoNathoon](https://github.com/NeoNathoon) — a tradução para o francês. Os outros idiomas ainda não foram revisados por falantes nativos: correções são bem-vindas.
- [scikit-image](https://github.com/scikit-image/scikit-image) — as fotos livres vistas nas capturas.

## Aviso legal

O encore é um projeto independente de código aberto, **não afiliado à Apple Inc. nem autorizado ou endossado por ela.** Apple, Apple Music e Apple ID são marcas comerciais da Apple Inc., usadas aqui apenas para descrever com o que o app funciona. O encore não inclui ícones nem logotipos da Apple, não modifica nem contorna DRM e exige uma assinatura válida do Apple Music. As capas de álbuns nas capturas de tela pertencem aos seus proprietários e são mostradas a título de ilustração.

## Apoie o projeto

Se o encore é útil para você, pode me pagar um café no [Ko-fi](https://ko-fi.com/chriz_elric) ☕

## Licença

Código próprio do encore: [MIT](LICENSE) © 2026 megarohas e colaboradores. Algumas partes mantêm a licença do projeto de origem: a reprodução de Dolby Atmos adaptada do FocalSonic é **GPL-3.0**, e o receptor AirPlay é **LGPL-3.0** (shairplay-rust) e **MIT** (openairplay2). O código, com a lista de mudanças, está em [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay). Veja [NOTICE](NOTICE).
