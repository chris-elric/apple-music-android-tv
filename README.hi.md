<div align="center">

<img src="docs/icon.png" width="96" alt="encore आइकन">

# encore — Android TV और Google TV के लिए Apple Music

**Android TV, Google TV, Xiaomi Mi Box, Chromecast with Google TV, NVIDIA Shield और Android पर चलने वाले दूसरे TV बॉक्स के लिए Apple Music का एक अनौपचारिक ऐप — रिमोट के लिए बना।**

[![APK डाउनलोड करें](https://img.shields.io/github/v/release/chris-elric/apple-music-android-tv?label=APK%20%E0%A4%A1%E0%A4%BE%E0%A4%89%E0%A4%A8%E0%A4%B2%E0%A5%8B%E0%A4%A1%20%E0%A4%95%E0%A4%B0%E0%A5%87%E0%A4%82&color=fa233b&style=for-the-badge)](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk)
&nbsp;
[![MIT · LGPL · GPL](https://img.shields.io/badge/license-MIT%20%C2%B7%20LGPL%20%C2%B7%20GPL-333?style=for-the-badge)](#लाइसेंस)
&nbsp;
[![Ko-fi](https://img.shields.io/badge/Ko--fi-%E0%A4%B8%E0%A4%AE%E0%A4%B0%E0%A5%8D%E0%A4%A5%E0%A4%A8-ff5e5b?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/chriz_elric)

[English](README.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · [Português](README.pt-BR.md) · [Русский](README.ru.md) · **हिन्दी** · [日本語](README.ja.md) · [简体中文](README.zh-CN.md)

[5 मिनट में इंस्टॉल करें](#इंस्टॉल-करें) · [रिमोट से कंट्रोल](#रिमोट-से-इस्तेमाल) · [सवाल और जवाब](#सवाल-और-जवाब) · [यह कैसे काम करता है](#यह-कैसे-काम-करता-है)

<img src="docs/screenshots/v2/now_full.jpg" width="820" alt="TV पर encore की “अभी चल रहा है” स्क्रीन">

</div>

---

## यह क्या है?

**Android TV / Google TV के लिए Apple Music का कोई आधिकारिक ऐप नहीं है**। Apple का Android फ़ोन वाला ऐप साइडलोड किया जा सकता है, लेकिन वह टच स्क्रीन के लिए बना है और रिमोट से उसे चलाना सिरदर्द है। फ़ोन से कास्ट करना काम करता है, लेकिन तब आपका फ़ोन ही रिमोट बन जाता है।

**encore** आपके TV को एक असली Apple Music ऐप देता है:

- आप अपने Apple ID से **सिर्फ़ एक बार** साइन इन करते हैं, Apple के अपने साइन इन पेज पर;
- रिमोट के ऐरो बटन से **होम, ब्राउज़ करें, रेडियो, लाइब्रेरी और खोजें** में घूमते हैं;
- OK दबाते हैं और संगीत बजने लगता है, और स्क्रीन पर शांत, फ़ुल-स्क्रीन **अभी चल रहा है** व्यू खुलता है।

यह मुफ़्त और ओपन सोर्स है। संस्करण 2 एक **नेटिव ऐप** है: Apple का पेज साइन इन के लिए खुलता है, बाकी सब कुछ (पेज, बोल, प्लेयर) encore खुद बनाता है। गाने TV का अपना **Widevine** डिक्रिप्ट करता है, उन लाइसेंस से जो Apple आपके खाते को देता है।

> आपके पास **Apple Music सब्सक्रिप्शन** होना चाहिए। encore का Apple से कोई संबंध नहीं है और Apple ने इसका समर्थन नहीं किया है।

**कोड कहाँ है:** संस्करण 2 [`native-ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui) ब्रांच में है; `video-atmos-alac` में 1.4.x का कोड है।

## स्क्रीनशॉट

| | |
|:---:|:---:|
| <img src="docs/screenshots/v2/now_full.jpg" alt="अभी चल रहा है — पूरी स्क्रीन पर कवर"> | <img src="docs/screenshots/v2/now_classic.jpg" alt="अभी चल रहा है — क्लासिक लेआउट"> |
| **अभी चल रहा है** — पूरी स्क्रीन पर कवर | **अभी चल रहा है** — क्लासिक लेआउट |
| <img src="docs/screenshots/v2/artist.jpg" alt="कलाकार"> | <img src="docs/screenshots/v2/album.jpg" alt="एल्बम"> |
| **कलाकार** | **एल्बम** |
| <img src="docs/screenshots/v2/search.jpg" alt="खोजें"> | <img src="docs/screenshots/v2/library.jpg" alt="लाइब्रेरी"> |
| **खोजें** | **लाइब्रेरी** |

*संस्करण 2.0 की तस्वीरें, नमूना कैटलॉग के साथ: काल्पनिक नाम, मुक्त तस्वीरें, इंटरफ़ेस स्पेनिश में।*

## फ़ीचर

### 2.0 में नया

- **नेटिव इंटरफ़ेस** — वेब पेज की जगह Kotlin और Rust में फिर से लिखा गया: काँच जैसे बार, कार्ड और मेन्यू, नए आइकन, नया फ़ोकस।
- **अभी चल रहा है** — कंट्रोल, कवर \| वीडियो स्विच और आगे के गानों वाला काँच का कार्ड।
- **AirPlay रिसीवर** — iPhone, iPad या Mac से संगीत उसी प्लेयर में।
- **बैकग्राउंड में संगीत** — ऐप से बाहर जाने पर भी चलता रहता है।
- **एल्बम, खोज, कलाकार और सेटिंग के नए पेज।**
- **काँच का अपवर्तन** (वैकल्पिक, Android 13+) और स्क्रीन रीडर के लिए नाम।

### encore

> **संस्करण 1.2.0** — अब नाम **encore**: असली वीडियो प्लेयर में म्यूज़िक वीडियो, Dolby Atmos और Lossless, सूचियों में खोज, एक बार में साइन इन। [चेंजलॉग](CHANGELOG.md) देखें।

- 🎛️ **रिमोट के लिए बना** — ऐरो बटन कार्ड के बीच ले जाते हैं, OK चलाता या खोलता है, वापस जाएँ बटन पिछली स्क्रीन पर ले जाता है। हर पंक्ति में फ़ोकस याद रखता है कि आप कहाँ थे।
- 🏠 **होम** — आपके लिए निजी सुझाव: *Made for You* प्लेलिस्ट, हाल ही में चलाए गए, आपके लिए स्टेशन, नई रिलीज़।
- 🧭 **ब्राउज़ करें और रेडियो** — Apple के संपादकीय संग्रह, चार्ट, लाइव रेडियो (Apple Music 1, Hits, Country…) और रेडियो शो।
- 📚 **लाइब्रेरी** — हाल ही में जोड़े गए, प्लेलिस्ट, ऐल्बम, कलाकार, गीत।
- 🔍 **खोजें** — कलाकार, गीत, ऐल्बम, प्लेलिस्ट और स्टेशन, खोज हिस्ट्री के साथ।
- 💿 **ऐल्बम, प्लेलिस्ट और कलाकार के पेज** — चलाएँ, शफ़ल करें, लाइब्रेरी में जोड़ें; लोकप्रिय ट्रैक पर Apple Music की तरह निशान लगा होता है।
- 🎵 **अभी चल रहा है** — बड़ा कवर, ट्रैक के बीच स्मूद ट्रांज़िशन, कवर के रंगों से रंगा बैकग्राउंड; कंट्रोल अपने-आप छिप जाते हैं, उनके छिपे रहने पर **←/→ ट्रैक बदलते हैं**, और स्मूद नॉब से गीत में आगे-पीछे जा सकते हैं। लंबे शीर्षक स्क्रॉल होते हैं; कवर, शीर्षक, कलाकार और घड़ी धीरे-धीरे एक साथ तैरते हैं, ताकि स्क्रीन पर किसी चीज़ का निशान न पड़ जाए। संगीत बजते समय TV का स्क्रीनसेवर नहीं आता, और तब “अभी चल रहा है” टैब पर छोटे बार हिलते रहते हैं।
- ⭐ **पसंदीदा** — प्लेयर में स्टार (Apple Music के ⭐ जैसा ही)।
- 📝 **गीत के बोल** — Apple Music से शब्द-दर-शब्द सिंक होने वाले बोल (प्लेयर में बोल वाले बटन से इन्हें चालू करें)।
- 🗣️ **वॉइस और ऑटोमेशन हुक** — ऐप के बाहर से स्टेशन शुरू करें या ट्रैक बदलें ([ऑटोमेशन](#वॉइस-असिस्टेंट-और-ऑटोमेशन) देखें); ओपन-सोर्स वॉइस रिमोट [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice) के साथ काम करता है।
- 🌐 **इंटरफ़ेस की नौ भाषाएँ** — English, Deutsch, Español, Français, Português, Русский, हिन्दी, 日本語 और 简体中文। इंटरफ़ेस TV की भाषा अपनाता है; सेटिंग्स → भाषा में सभी भाषाएँ अपने-अपने नाम से दिखती हैं।
- 🐢 **कमज़ोर TV बॉक्स पर भी तेज़** — Xiaomi TV Box S (4×Cortex-A55, Mali-G31, 2 GB RAM) पर ट्यून किया गया: आइडल रहने पर CPU ≈ 0 %, कोई अंतहीन एनिमेशन नहीं, बैकग्राउंड में कुछ भी डाउनलोड नहीं होता।
- 🖱️ **वेबसाइट मोड** — स्क्रीन पर पॉइंटर के साथ पूरी Apple Music वेबसाइट, उन कामों के लिए जो TV इंटरफ़ेस अभी नहीं करता।

## इंस्टॉल करें

### क्या चाहिए

- **Android 10 या नए वर्शन** वाला **Android TV / Google TV** डिवाइस (TV बॉक्स, स्टिक, Android TV / Google TV वाले TV)।
- **Apple Music सब्सक्रिप्शन** और आपका **Apple ID**।
- 5 मिनट।

### तरीक़ा 1 — मुफ़्त “Downloader” ऐप से (सबसे आसान, कंप्यूटर की ज़रूरत नहीं)

1. TV पर **Google Play** खोलें और **Downloader** (AFTVnews का) इंस्टॉल करें।
2. उसे ऐप इंस्टॉल करने की अनुमति दें: **सेटिंग → ऐप्लिकेशन → सुरक्षा और पाबंदियां → अज्ञात स्रोत → Downloader → चालू**
   *(अलग-अलग TV पर यह रास्ता थोड़ा अलग होता है; सेटिंग में “अज्ञात स्रोत” खोजें)*।
3. **Downloader** खोलें, यह पता टाइप करें और **Go** दबाएँ:
   ```
   https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk
   ```
4. डाउनलोड पूरा होने पर **इंस्टॉल करें** दबाएँ, फिर **खोलें**।

### तरीक़ा 2 — फ़ोन या कंप्यूटर से फ़ाइल भेजें

1. [`encore.apk`](https://github.com/chris-elric/apple-music-android-tv/releases/latest/download/encore.apk) डाउनलोड करें।
2. उसे **Send Files to TV**, **LocalSend** जैसे किसी ऐप से या USB स्टिक से TV पर भेजें।
3. TV पर किसी फ़ाइल मैनेजर से उसे खोलें और **इंस्टॉल करें** दबाएँ (पूछे जाने पर उस फ़ाइल मैनेजर को “अज्ञात स्रोत” की अनुमति दें)।

### तरीक़ा 3 — ADB (तकनीक के शौक़ीनों के लिए)

```bash
adb connect <TV-का-IP>:5555
adb install encore.apk
```

### पहली बार खोलने पर

1. ऐप्स की पंक्ति से **encore** खोलें (म्यूज़िक नोट वाली लाल टाइल)।
2. **साइन इन करें** दबाएँ — Apple का अपना साइन इन पेज खुलता है, जो रिमोट के लिए ढाला गया है: **↑ / ↓** से फ़ील्ड या बटन चुनें (लाल फ़्रेम), फ़ील्ड पर **OK** दबाने से ऑन-स्क्रीन कीबोर्ड खुलता है, बटन पर **OK** दबाने से वह बटन दब जाता है। अपना Apple ID टाइप करें → जारी रखें → पासवर्ड → साइन इन करें। टू-फ़ैक्टर कोड हमेशा की तरह आपके iPhone / Mac पर आते हैं।
   > टिप: फ़ोन पर **Google TV** ऐप TV के लिए कीबोर्ड का काम करता है — आप पासवर्ड मैनेजर से अपना पासवर्ड पेस्ट कर सकते हैं।
3. हो गया — encore TV इंटरफ़ेस पर आ जाता है। आप साइन इन रहते हैं; अगली बार ऐप सीधे होम पर खुलता है।

> आपका पासवर्ड **सिर्फ़ Apple के पेज पर** (`idmsa.apple.com`) टाइप होता है। encore उसे न कभी देखता है, न सेव करता है।

## रिमोट से इस्तेमाल

| बटन | क्या करता है |
|---|---|
| **← ↑ → ↓** | कार्ड, पंक्तियों और ऊपर वाली पट्टी के बीच घूमें। किसी टैब पर पहुँचते ही वह खुल जाता है। |
| **पंक्ति के अंत में → / शुरुआत में ←** | अगले / पिछले टैब पर जाएँ (होम से **←** सीधे “अभी चल रहा है” पर ले जाता है)। |
| **OK** | गीत या स्टेशन चलाएँ, ऐल्बम / प्लेलिस्ट / कलाकार खोलें। |
| **OK दबाकर रखें** | मेनू: चलाएँ, शफ़ल करें, अगला चलाएँ, आखिरी में चलाएँ, लाइब्रेरी में जोड़ें, स्टेशन बनाएँ। |
| **वापस जाएँ** | पिछला पेज → होम → ऐप से बाहर (संगीत रुक जाता है)। |
| **प्ले/पॉज़, अगला, पिछला** (अगर रिमोट में हों) | ऐप में कहीं से भी संगीत कंट्रोल करें। |

**अभी चल रहा है** में:

| बटन | क्या करता है |
|---|---|
| कोई भी बटन | कंट्रोल दिखाता है (कुछ सेकंड बाद वे छिप जाते हैं) |
| कंट्रोल छिपे होने पर **← / →** | पिछला / अगला ट्रैक |
| **↓** से प्रोग्रेस बार पर, फिर **← / →** | हर बार दबाने पर 10 सेकंड आगे-पीछे (रुकने पर एक ही स्मूद जंप) |
| ⭐ | पसंदीदा में जोड़ें / पसंदीदा से हटाएँ |
| बोल वाला बटन | गीत के बोल चालू / बंद |

## वॉइस असिस्टेंट और ऑटोमेशन

encore आसान कमांड को Android इंटेंट के रूप में स्वीकार करता है, इसलिए वॉइस रिमोट, Tasker जैसे टूल या कोई स्क्रिप्ट इसे चला सकते हैं:

```bash
# स्टेशन / प्लेलिस्ट / ऐल्बम चलाएँ (ज़रूरत हो तो ऐप खोलता है, संगीत शुरू होने पर प्लेयर दिखाता है)
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play ra.978194965      # Apple Music 1
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es play pl.<प्लेलिस्ट-id>

# प्लेयर कंट्रोल करें
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd next        # next | prev | pause | play | toggle
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd favorite    # ⭐ अभी चल रहा गीत जोड़ें
adb shell am start -n com.chriselric.encore/com.megarohas.amtv.MainActivity --es cmd unfavorite  # उसे हटाएँ (अगर वह पसंदीदा में नहीं है, तो कुछ नहीं होता)
```

ID वही हैं जो Apple Music के लिंक में होते हैं (`music.apple.com/…/playlist/…/pl.xxxx`, स्टेशन `ra.…`, ऐल्बम के ID नंबर होते हैं)। वॉइस रिमोट [megarohas_tv_voice](https://github.com/megarohas/megarohas_tv_voice) ठीक यही इस्तेमाल करता है: *“Remote, play music”* कहने पर TV बॉक्स जाग जाता है, encore खुलता है और आपका स्टेशन शुरू हो जाता है।

## सवाल और जवाब

<details><summary><b>क्या Android TV / Google TV के लिए Apple Music का कोई आधिकारिक ऐप है?</b></summary>

नहीं (2026 तक)। Apple, Android फ़ोन और कुछ स्मार्ट TV (Samsung, LG) के लिए Apple Music देता है, लेकिन Android TV / Google TV बॉक्स के लिए नहीं।
</details>

<details><summary><b>क्या यह क़ानूनी है? क्या यह DRM तोड़ता है?</b></summary>

encore कोई कुंजी **नहीं** तोड़ता और न निकालता है: गाने TV का Widevine डिक्रिप्ट करता है, उन लाइसेंस से जो Apple का सर्वर आपके खाते को देता है। ऐप वही सेशन इस्तेमाल करता है जो आप Apple के पेज पर खोलते हैं। आपकी अपनी सशुल्क सदस्यता ज़रूरी है। encore एक स्वतंत्र, अनौपचारिक प्रोजेक्ट है।
</details>

<details><summary><b>क्या यह मेरे TV बॉक्स / Fire TV पर चलेगा?</b></summary>

इसे **Xiaomi TV Box S (दूसरी पीढ़ी), Google TV, Android 14** पर टेस्ट किया गया है। यह Android 10+ और Widevine वाले किसी भी Android TV / Google TV डिवाइस पर चलना चाहिए (यानी लगभग सभी सर्टिफ़ाइड डिवाइस: Chromecast with Google TV, NVIDIA Shield, Mi Box, Onn, Google TV वाले TV)। लोगों ने बताया है कि यह Changhong TV (Android 11) और Sony Bravia (Android TV 12) पर भी चलता है। Fire TV पर टेस्ट नहीं हुआ है — आपकी रिपोर्ट का स्वागत है।
</details>

<details><summary><b>Lossless, Dolby Atmos, म्यूज़िक वीडियो?</b></summary>

हाँ। सेटिंग में **Dolby Atmos** चालू करें और ऑडियो क्वालिटी चुनें (Hi-Res Lossless तक)। Atmos बिना बदले रिसीवर या साउंडबार तक जाता है। कुछ गानों का Atmos Apple सिर्फ़ अपने डिवाइस पर देता है; वे AAC में चलते हैं और ऐप यह बताता है। संगीत वीडियो 1080p तक चलते हैं।
</details>

<details><summary><b>क्या ऐप से बाहर जाने पर संगीत चलता रहता है?</b></summary>

हाँ, 2.0 से: संगीत बैकग्राउंड में चलता रहता है और रिमोट के बटन काम करते हैं। संगीत वीडियो रुक जाते हैं।
</details>

<details><summary><b>कॉन्टेंट किसी दूसरे देश का है</b></summary>

Apple Music आपके Apple ID के देश का कैटलॉग दिखाता है। साइन इन से पहले वेबसाइट आपके IP पते से देश का अंदाज़ा लगा सकती है।
</details>

## समस्याएँ और समाधान

| समस्या | यह आज़माएँ |
|---|---|
| स्टार्ट स्क्रीन पर अटक गया | इंटरनेट कनेक्शन जाँचें; 30 सेकंड बाद स्टार्ट स्क्रीन इंतज़ार छोड़कर वेबसाइट दिखा देती है। |
| हर बार “साइन इन ज़रूरी है” | देखें कि TV की तारीख़ और समय सही हैं; सेटिंग्स → वेबसाइट मोड से फिर से साइन इन करें। |
| आवाज़ नहीं, या “प्लेबैक शुरू नहीं हो सका” | आपके डिवाइस में Widevine होना चाहिए (Google से सर्टिफ़ाइड सभी TV में होता है)। music.apple.com पर देखें कि आपका सब्सक्रिप्शन चालू है। |
| TV इंटरफ़ेस की जगह पॉइंटर दिखता है | **वापस जाएँ** दबाएँ — यह वेबसाइट मोड से TV इंटरफ़ेस पर लौटा देता है। |
| अपडेट के बाद कुछ गड़बड़ दिखता है | सेटिंग्स → **डेटा रीफ़्रेश करें**, या Android की सेटिंग में ऐप का स्टोरेज साफ़ करें (फिर से साइन इन करना होगा)। |

## यह कैसे काम करता है

- **साइन इन** — साइन इन और सेशन को नया करने के लिए Apple का पेज खुलता है; encore आपका पासवर्ड कभी नहीं देखता।
- **इंटरफ़ेस** — Kotlin में नेटिव Android व्यू (`ui/`), रिमोट के लिए अपना फ़ोकस इंजन और GPU पर बना काँच।
- **प्लेबैक** — Media3 और TV का Widevine: AAC, Lossless, Dolby Atmos (बिना बदले रिसीवर या साउंडबार तक) और संगीत वीडियो।
- **AirPlay** — Rust की अलग लाइब्रेरी आवाज़ लेकर Android को देती है।
- **Rust कोर** — प्लेलिस्ट, कवर और कलाकारों के लोगो।

## सोर्स से बिल्ड करें

Gradle नहीं: Makefile सीधे Android SDK को बुलाता है। चाहिए: **Android SDK** (build-tools 36.0.0, प्लेटफ़ॉर्म `android-36`), **NDK**, **JDK 17+**, **Kotlin** 2.0, Android टारगेट वाला **Rust**, **Node.js**, `make` और `adb`।

```bash
git clone -b native-ui https://github.com/chris-elric/apple-music-android-tv.git
cd apple-music-android-tv
make                                   # → build/amtv.apk
make install TV=192.168.1.50:5555
```

[`src/com/megarohas/amtv/ui`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/ui) · [`src/com/megarohas/amtv/player`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/player) · [`src/com/megarohas/amtv/data`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/data) · [`src/com/megarohas/amtv/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/src/com/megarohas/amtv/airplay) · [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay) · [`rust/encore-core`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/encore-core) · [`res/raw/tv_i18n.js`](https://github.com/chris-elric/apple-music-android-tv/blob/native-ui/res/raw/tv_i18n.js) · [`tools`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/tools)

## आभार

encore दूसरों के मुक्त सॉफ़्टवेयर पर टिका है। अपना कोड साझा करने वाले सभी लोगों का धन्यवाद:

- [**megarohas/apple-music-android-tv**](https://github.com/megarohas/apple-music-android-tv) (MIT) — मूल प्रोजेक्ट, जिससे यह शुरू हुआ.
- [**SamsidParty/FocalSonic**](https://github.com/SamsidParty/FocalSonic) (GPL-3.0) — Dolby Atmos चलाने का तरीका: encore के प्लेयर में उस हिस्से का पोर्ट है.
- [**metaneutrons/shairplay-rust**](https://github.com/metaneutrons/shairplay-rust) (LGPL-3.0) — AirPlay 1 और AirPlay 2 रिसीवर, अपनी अलग लाइब्रेरी (`libairplay.so`) में.
- [**st3fan/openairplay2**](https://github.com/st3fan/openairplay2) (MIT, © Stefan Arentz) — AirPlay 2 का दूसरा इंजन.
- [shairplay](https://github.com/juhovh/shairplay), [playfair](https://github.com/EstebanKubata/playfair), [shairport-sync](https://github.com/mikebrady/shairport-sync), [pair_ap](https://github.com/ejurgensen/pair_ap) — वे प्रोजेक्ट जिनके आधार पर AirPlay लाइब्रेरी बनीं और जाँची गईं.
- [**AndroidX Media3**](https://github.com/androidx/media) (Apache 2.0) — गानों, वीडियो और एनिमेटेड कवर का प्लेयर.
- [**FFmpeg**](https://ffmpeg.org) (LGPL-2.1+) — Lossless (ALAC) डिकोडर.
- [**JObersi10/apple-music-tv**](https://github.com/JObersi10/apple-music-tv) — Apple के वेब API पर शोध और TV इंटरफ़ेस के विचार; कोई कोड कॉपी नहीं किया गया.
- [LRCLIB](https://lrclib.net), BetterLyrics, lyrics.ovh, QQ Music, NetEase, Kugou, Musixmatch — जब Apple के पास बोल न हों.
- [Material Icons](https://github.com/google/material-design-icons), [hls.js](https://github.com/video-dev/hls.js), [Kotlin](https://github.com/JetBrains/kotlin), [Guava](https://github.com/google/guava) (Apache 2.0) — आइकन और लाइब्रेरी.
- [Tokio](https://github.com/tokio-rs/tokio), [jni-rs](https://github.com/jni-rs/jni-rs), [ndk](https://github.com/rust-mobile/ndk) (MIT / Apache 2.0) — Rust वाला हिस्सा.
- [NeoNathoon](https://github.com/NeoNathoon) — फ़्रेंच अनुवाद। बाकी भाषाओं की जाँच अभी मूल भाषियों ने नहीं की है: सुधारों का स्वागत है.
- [scikit-image](https://github.com/scikit-image/scikit-image) — स्क्रीनशॉट में दिखने वाली मुक्त तस्वीरें.

## क़ानूनी जानकारी

encore एक स्वतंत्र ओपन-सोर्स प्रोजेक्ट है, **जो Apple Inc. से संबद्ध नहीं है, और न ही Apple Inc. द्वारा अधिकृत या समर्थित है।** Apple, Apple Music और Apple ID, Apple Inc. के ट्रेडमार्क हैं, जिनका इस्तेमाल यहाँ सिर्फ़ यह बताने के लिए किया गया है कि ऐप किसके साथ काम करता है। encore में Apple के आइकन या लोगो शामिल नहीं हैं, यह DRM में न तो बदलाव करता है और न ही उसे बायपास करता है, और इसके लिए एक वैध Apple Music सब्सक्रिप्शन ज़रूरी है। स्क्रीनशॉट में दिखाया गया ऐल्बम आर्टवर्क उसके मालिकों का है और सिर्फ़ उदाहरण के तौर पर दिखाया गया है।

## प्रोजेक्ट का समर्थन करें

अगर encore आपके काम का है, तो आप मुझे यहाँ एक कॉफ़ी दे सकते हैं: [Ko-fi](https://ko-fi.com/chriz_elric) ☕

## लाइसेंस

encore का अपना कोड: [MIT](LICENSE) © 2026 megarohas और योगदानकर्ता। कुछ हिस्सों पर उनके मूल प्रोजेक्ट का लाइसेंस लागू है: FocalSonic से पोर्ट किया गया Dolby Atmos वाला हिस्सा **GPL-3.0** है, और AirPlay रिसीवर **LGPL-3.0** (shairplay-rust) और **MIT** (openairplay2) है। उनका कोड और बदलावों की सूची [`rust/airplay`](https://github.com/chris-elric/apple-music-android-tv/tree/native-ui/rust/airplay) में है। [NOTICE](NOTICE) देखें।
