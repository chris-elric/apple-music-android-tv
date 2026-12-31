# CI build workflow: .github/workflows/debug-apk.yml
# Application ID (the manifest's package stays com.megarohas.amtv: it is only the source namespace)
PKG       := com.chriselric.encore
SDK       ?= $(HOME)/Library/Android/sdk
BT        ?= $(SDK)/build-tools/36.0.0
PLATFORM  ?= $(SDK)/platforms/android-36/android.jar
# R8=1: R8 (shrink + optimise, tools/r8-rules.pro) instead of a plain d8. R8 ships inside build-tools' d8.jar.
R8        ?=
KEYSTORE  ?= $(HOME)/.android/debug.keystore
JAVA_HOME ?= $(shell /usr/libexec/java_home -v 17)
export JAVA_HOME
export PATH := $(JAVA_HOME)/bin:$(PATH)

# The TV box over adb: `make install TV=192.168.1.50:5555`, or put `TV = …` in local.mk (git-ignored)
-include local.mk
TV  ?=
ADB := adb $(if $(TV),-s $(TV))

# `make DEV=1 …` (or `make dev`, `make dev-install`): a second, side-by-side install for testing,
# with its own package, sign-in and data, so the everyday install is never touched.
ifdef DEV
DEV_PKG   ?= $(PKG).dev
PKG       := $(DEV_PKG)
DEV_LABEL ?= encore dev
B    := build-dev
APK  := $(B)/amtv-dev.apk
else
B    := build
APK  := $(B)/amtv.apk
endif
KT_SRC := $(shell find src -name '*.kt')
JAVA_SRC := $(shell find src -name '*.java')
SRC := $(KT_SRC) $(JAVA_SRC)
RES := $(shell find res -type f)
ASSETS := $(shell find assets -type f)
RUST_SRC := $(shell find rust -name '*.rs' -o -name 'Cargo.toml')

# Kotlin: a kotlinc on the PATH (CI unpacks the official compiler); KOTLIN_STDLIB is the runtime that goes into the APK.
KOTLINC       ?= kotlinc
KOTLIN_HOME   ?= $(abspath $(dir $(shell command -v $(KOTLINC)))/..)
KOTLIN_STDLIB ?= $(KOTLIN_HOME)/lib/kotlin-stdlib.jar

# Rust (rust/encore-jni → libencore.so) for each ABI, linked with the NDK's clang (API 29, the app's minimum).
NDK       ?= $(firstword $(ANDROID_NDK_LATEST_HOME) $(ANDROID_NDK_HOME) $(ANDROID_NDK_ROOT))
NDK_BIN   := $(NDK)/toolchains/llvm/prebuilt/$(shell uname -s | tr A-Z a-z)-x86_64/bin
RUST_ABIS := arm64-v8a:aarch64-linux-android:aarch64-linux-android29-clang \
             armeabi-v7a:armv7-linux-androideabi:armv7a-linux-androideabi29-clang \
             x86_64:x86_64-linux-android:x86_64-linux-android29-clang \
             x86:i686-linux-android:i686-linux-android29-clang

AIRPLAY_ABIS := arm64-v8a:aarch64-linux-android:aarch64-linux-android29-clang \
                armeabi-v7a:armv7-linux-androideabi:armv7a-linux-androideabi29-clang \
                x86_64:x86_64-linux-android:x86_64-linux-android29-clang

MEDIA3_VER := 1.5.1
LIBS_DIR   := libs
DEPS_DIR   := $(LIBS_DIR)/extracted

.PHONY: all deps rust rust-test install start stop devtools log clean dev dev-install dev-start dev-devtools

all: $(APK)

# No Gradle: build-js → aapt2 → kotlinc/javac → d8 (+ cargo for libencore.so) → zipalign → apksigner.
# javac -parameters: JDK 21 leaves inner classes' mandated parameter unnamed, and d8 from build-tools 34
# crashes on that (NullPointerException); with names everywhere any d8 is fine.

deps: $(DEPS_DIR)/.done

# Re-extracted when this Makefile's list changes or a library in libs/ (e.g. decoder-ffmpeg.aar) is added.
$(DEPS_DIR)/.done: Makefile $(wildcard $(LIBS_DIR)/*.aar) $(wildcard $(LIBS_DIR)/*.jar)
	rm -rf $(DEPS_DIR) && mkdir -p $(LIBS_DIR) $(DEPS_DIR) $(DEPS_DIR)/jni
	@set -e; \
	dl() { \
	  out="$(LIBS_DIR)/$$(basename $$1)"; \
	  test -f "$$out" || curl -fsSL --retry 6 --retry-delay 20 "$$1" -o "$$out"; \
	}; \
	for m in common container database datasource decoder exoplayer exoplayer-hls extractor; do \
	  dl "https://dl.google.com/dl/android/maven2/androidx/media3/media3-$$m/$(MEDIA3_VER)/media3-$$m-$(MEDIA3_VER).aar"; \
	done; \
	dl "https://dl.google.com/dl/android/maven2/androidx/annotation/annotation-jvm/1.8.2/annotation-jvm-1.8.2.jar"; \
	dl "https://dl.google.com/dl/android/maven2/androidx/collection/collection/1.1.0/collection-1.1.0.jar"; \
	dl "https://repo1.maven.org/maven2/com/google/guava/guava/33.3.1-android/guava-33.3.1-android.jar"; \
	dl "https://repo1.maven.org/maven2/com/google/guava/failureaccess/1.0.2/failureaccess-1.0.2.jar"; \
	dl "https://repo1.maven.org/maven2/com/google/guava/listenablefuture/9999.0-empty-to-avoid-conflict-with-guava/listenablefuture-9999.0-empty-to-avoid-conflict-with-guava.jar"; \
	for f in $(LIBS_DIR)/*.jar; do [ -f "$$f" ] && cp "$$f" $(DEPS_DIR)/; done; \
	for a in $(LIBS_DIR)/*.aar; do \
	  [ -f "$$a" ] || continue; \
	  base="$$(basename "$$a" .aar)"; \
	  unzip -qo -j "$$a" classes.jar -d "$(DEPS_DIR)" && mv "$(DEPS_DIR)/classes.jar" "$(DEPS_DIR)/$$base.jar"; \
	  if unzip -qo -j "$$a" proguard.txt -d "$(DEPS_DIR)" 2>/dev/null; then mv "$(DEPS_DIR)/proguard.txt" "$(DEPS_DIR)/$$base.pro"; fi; \
	  unzip -qo "$$a" 'jni/*' -d "$(DEPS_DIR)" 2>/dev/null || true; \
	done
	touch $@

# libencore.so per ABI into rust/out/<abi>/ (cargo keeps its own cache in rust/target).
rust: rust/out/.done
rust/out/.done: $(RUST_SRC)
	@test -d "$(NDK_BIN)" || { echo "NDK not found (set NDK=…): $(NDK_BIN)"; exit 1; }
	set -e; for spec in $(RUST_ABIS); do \
	  abi=$${spec%%:*}; rest=$${spec#*:}; triple=$${rest%%:*}; cc=$${rest#*:}; \
	  var=CARGO_TARGET_$$(echo $$triple | tr a-z- A-Z_)_LINKER; \
	  env "$$var=$(NDK_BIN)/$$cc" cargo build --release --target $$triple \
	    --manifest-path rust/encore-jni/Cargo.toml --target-dir rust/target; \
	  mkdir -p rust/out/$$abi && cp rust/target/$$triple/release/libencore.so rust/out/$$abi/; \
	done
	# libairplay.so (the AirPlay receiver; LGPL parts kept in their own library) for the ABIs TVs and the bench use.
	set -e; for spec in $(AIRPLAY_ABIS); do \
	  abi=$${spec%%:*}; rest=$${spec#*:}; triple=$${rest%%:*}; cc=$${rest#*:}; \
	  var=CARGO_TARGET_$$(echo $$triple | tr a-z- A-Z_)_LINKER; \
	  env "$$var=$(NDK_BIN)/$$cc" cargo build --release --target $$triple \
	    --manifest-path rust/airplay/Cargo.toml --target-dir rust/target-airplay; \
	  mkdir -p rust/out/$$abi && cp rust/target-airplay/$$triple/release/libairplay.so rust/out/$$abi/; \
	done
	touch $@

rust-test:
	cargo test --manifest-path rust/encore-core/Cargo.toml

D8_STEP = $(BT)/d8 --release --min-api 29 --lib $(PLATFORM) --output $(B) $$(find $(B)/classes -name '*.class') $$JARS \
	  $(if $(strip $(KT_SRC)),$(KOTLIN_STDLIB))
R8_STEP = (cd $(B)/classes && zip -qr ../app-classes.jar .); \
	java -Xmx3g -cp $(BT)/lib/d8.jar com.android.tools.r8.R8 --release --min-api 29 --lib $(PLATFORM) --output $(B) \
	  --pg-conf tools/r8-rules.pro --pg-conf $(B)/aapt-rules.pro $$(for f in $(DEPS_DIR)/*.pro; do [ -f "$$f" ] && printf -- '--pg-conf %s ' "$$f"; done) \
	  $(B)/app-classes.jar $$JARS $(if $(strip $(KT_SRC)),$(KOTLIN_STDLIB))

$(APK): $(DEPS_DIR)/.done tools/r8-rules.pro rust/out/.done AndroidManifest.xml $(SRC) $(RES) $(ASSETS) tools/build-js.mjs
	rm -rf $(B) && mkdir -p $(B)/classes
	# The scripts minified and the translations split per language (tools/build-js.mjs), then the resources.
	cp -R res $(B)/res && rm -rf $(B)/res/raw && node tools/build-js.mjs res/raw $(B)/res/raw
	$(BT)/aapt2 compile --dir $(B)/res -o $(B)/res.zip
	sed $(if $(DEV),'s|android:label="@string/app_name"|android:label="$(DEV_LABEL)"|','') AndroidManifest.xml > $(B)/AndroidManifest.xml
	$(BT)/aapt2 link -I $(PLATFORM) --manifest $(B)/AndroidManifest.xml --rename-manifest-package $(PKG) \
		-A assets -o $(B)/app.unsigned.apk $(B)/res.zip $(if $(R8),--proguard $(B)/aapt-rules.pro)
	# Kotlin (with any Java beside it), then javac for the Java files against the Kotlin classes, then d8.
	set -e; JARS=$$(find $(DEPS_DIR) -maxdepth 1 -name '*.jar' | tr '\n' ' '); \
	CP=$$(echo "$$JARS" | tr ' ' ':' | sed 's/:$$//'); \
	if [ -n "$(strip $(KT_SRC))" ]; then \
	  $(KOTLINC) -no-jdk -no-stdlib -no-reflect -jvm-target 1.8 -nowarn -Xjsr305=ignore \
	    -classpath "$(PLATFORM):$(KOTLIN_STDLIB):$$CP" -d $(B)/classes $(KT_SRC) $(JAVA_SRC); \
	fi; \
	if [ -n "$(strip $(JAVA_SRC))" ]; then \
	  javac -source 8 -target 8 -parameters -Xlint:-options -encoding UTF-8 \
	    -bootclasspath $(PLATFORM):$(BT)/core-lambda-stubs.jar -classpath "$$CP:$(KOTLIN_STDLIB):$(B)/classes" -d $(B)/classes $(JAVA_SRC); \
	fi; \
	$(if $(R8),$(R8_STEP),$(D8_STEP))
	cd $(B) && zip -q app.unsigned.apk classes*.dex
	# Native libraries: FFmpeg (from the decoder AAR) and libencore.so (Rust), stored uncompressed.
	mkdir -p $(B)/lib
	@if [ -d "$(DEPS_DIR)/jni" ]; then cp -r $(DEPS_DIR)/jni/* $(B)/lib/ 2>/dev/null || true; fi
	cp -r rust/out/* $(B)/lib/
	cd $(B) && zip -qr0 app.unsigned.apk lib
	$(BT)/zipalign -f -p 4 $(B)/app.unsigned.apk $(B)/app.aligned.apk
	$(BT)/apksigner sign --ks $(KEYSTORE) --ks-pass pass:android --ks-key-alias androiddebugkey \
		--key-pass pass:android --out $@ $(B)/app.aligned.apk
	@ls -lh $@

install: $(APK)
	$(ADB) install -r $(APK)

start:
	$(ADB) shell am start -n $(PKG)/com.megarohas.amtv.MainActivity

stop:
	$(ADB) shell am force-stop $(PKG)

# Chrome DevTools for the app's WebView on localhost:9222 (chrome://inspect or tools/cdp.mjs)
devtools:
	@pid=$$($(ADB) shell pidof $(PKG)); test -n "$$pid" || { echo "app is not running"; exit 1; }; \
	$(ADB) forward tcp:9222 localabstract:webview_devtools_remote_$$pid && echo "http://localhost:9222/json"

log:
	$(ADB) logcat -s amtv chromium

clean:
	rm -rf $(B)

dev dev-install dev-start dev-devtools:
	@$(MAKE) --no-print-directory DEV=1 $(patsubst dev-%,%,$(patsubst dev,all,$@))
