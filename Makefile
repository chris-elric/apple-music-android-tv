# CI build workflow: .github/workflows/debug-apk.yml
# Application ID (the manifest's package stays com.megarohas.amtv: it is only the source namespace)
PKG       := com.chriselric.encore
SDK       ?= $(HOME)/Library/Android/sdk
BT        ?= $(SDK)/build-tools/36.0.0
PLATFORM  ?= $(SDK)/platforms/android-36/android.jar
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
DEV_LABEL ?= Encore Dev
B    := build-dev
APK  := $(B)/amtv-dev.apk
else
B    := build
APK  := $(B)/amtv.apk
endif
SRC := $(shell find src -name '*.java')
RES := $(shell find res -type f)
ASSETS := $(shell find assets -type f)

MEDIA3_VER := 1.5.1
LIBS_DIR   := libs
DEPS_DIR   := $(LIBS_DIR)/extracted

.PHONY: all deps install start stop devtools log clean dev dev-install dev-start dev-devtools

all: $(APK)

# No Gradle: aapt2 → javac → d8 → zipalign → apksigner, a few seconds end to end.
# javac -parameters: JDK 21 leaves inner classes' mandated parameter unnamed, and d8 from build-tools 34
# crashes on that (NullPointerException); with names everywhere any d8 is fine.

deps: $(DEPS_DIR)/.done

# Re-extracted when this Makefile's list changes or a library in libs/ (e.g. decoder-ffmpeg.aar) is added.
$(DEPS_DIR)/.done: Makefile $(wildcard $(LIBS_DIR)/*.aar) $(wildcard $(LIBS_DIR)/*.jar)
	rm -rf $(DEPS_DIR) && mkdir -p $(LIBS_DIR) $(DEPS_DIR) $(DEPS_DIR)/jni
	@set -e; \
	dl() { \
	  out="$(LIBS_DIR)/$$(basename $$1)"; \
	  test -f "$$out" || curl -fsSL --retry 3 "$$1" -o "$$out"; \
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
	  unzip -qo "$$a" 'jni/*' -d "$(DEPS_DIR)" 2>/dev/null || true; \
	done
	touch $@

$(APK): $(DEPS_DIR)/.done AndroidManifest.xml $(SRC) $(RES) $(ASSETS)
	rm -rf $(B) && mkdir -p $(B)/classes
	$(BT)/aapt2 compile --dir res -o $(B)/res.zip
	sed $(if $(DEV),'s|android:label="@string/app_name"|android:label="$(DEV_LABEL)"|','') AndroidManifest.xml > $(B)/AndroidManifest.xml
	$(BT)/aapt2 link -I $(PLATFORM) --manifest $(B)/AndroidManifest.xml --rename-manifest-package $(PKG) \
		-A assets -o $(B)/app.unsigned.apk $(B)/res.zip
	set -e; JARS=$$(find $(DEPS_DIR) -maxdepth 1 -name '*.jar' | tr '\n' ' '); \
	CP=$$(echo "$$JARS" | tr ' ' ':' | sed 's/:$$//'); \
	javac -source 8 -target 8 -parameters -Xlint:-options -encoding UTF-8 \
		-bootclasspath $(PLATFORM):$(BT)/core-lambda-stubs.jar -classpath "$$CP" -d $(B)/classes $(SRC); \
	$(BT)/d8 --release --min-api 29 --lib $(PLATFORM) --output $(B) $$(find $(B)/classes -name '*.class') $$JARS
	cd $(B) && zip -q app.unsigned.apk classes*.dex
	@if [ -d "$(DEPS_DIR)/jni" ] && [ -n "$$(find $(DEPS_DIR)/jni -name '*.so' 2>/dev/null)" ]; then \
		mkdir -p $(B)/lib && cp -r $(DEPS_DIR)/jni/* $(B)/lib/ && \
		(cd $(B) && zip -qr0 app.unsigned.apk lib); \
	fi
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
