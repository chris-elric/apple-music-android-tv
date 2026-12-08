#!/usr/bin/env bash
set -euo pipefail

# Builds AndroidX Media3's official FFmpeg audio decoder AAR with ALAC + AAC support
# and places it at libs/decoder-ffmpeg.aar for the repository Makefile.

MEDIA3_TAG="${MEDIA3_TAG:-1.5.1}"
FFMPEG_BRANCH="${FFMPEG_BRANCH:-release/6.0}"
ENABLED_DECODERS=(alac aac)
MIN_API="${MIN_API:-21}"
# Media3 1.5.1 pins android.ndkVersion to 25.1.8937393: Gradle refuses any other NDK.

REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT_AAR="${REPO_ROOT}/libs/decoder-ffmpeg.aar"
WORK_DIR="${RUNNER_TEMP:-/tmp}/media3-ffmpeg-build-${MEDIA3_TAG}"

SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
if [ ! -d "${SDK_DIR}" ]; then
  echo "ERROR: Android SDK not found at ${SDK_DIR}. Set ANDROID_HOME." >&2
  exit 1
fi

NDK_DIR="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
if [ -z "${NDK_DIR}" ] && [ -d "${SDK_DIR}/ndk" ]; then
  NDK_DIR="$(ls -1d "${SDK_DIR}/ndk"/* 2>/dev/null | sort -V | tail -n 1 || true)"
fi
if [ -z "${NDK_DIR}" ] || [ ! -d "${NDK_DIR}" ]; then
  echo "ERROR: Android NDK not found. Install via sdkmanager 'ndk;25.1.8937393' or set ANDROID_NDK_HOME." >&2
  exit 1
fi

case "$(uname -s)" in
  Linux*)  HOST_PLATFORM="linux-x86_64" ;;
  Darwin*) HOST_PLATFORM="darwin-x86_64" ;;
  *)       echo "ERROR: Unsupported host OS: $(uname -s)" >&2; exit 1 ;;
esac

echo "Building Media3 ${MEDIA3_TAG} decoder-ffmpeg (${ENABLED_DECODERS[*]}) using NDK: ${NDK_DIR}"
rm -rf "${WORK_DIR}"
mkdir -p "${WORK_DIR}" "${REPO_ROOT}/libs"

git clone --depth 1 --branch "${MEDIA3_TAG}" https://github.com/androidx/media.git "${WORK_DIR}/media"
FFMPEG_MODULE_PATH="${WORK_DIR}/media/libraries/decoder_ffmpeg/src/main"

git clone --depth 1 --branch "${FFMPEG_BRANCH}" https://git.ffmpeg.org/ffmpeg.git "${FFMPEG_MODULE_PATH}/jni/ffmpeg"

(
  cd "${FFMPEG_MODULE_PATH}/jni"
  bash ./build_ffmpeg.sh "${FFMPEG_MODULE_PATH}" "${NDK_DIR}" "${HOST_PLATFORM}" "${MIN_API}" "${ENABLED_DECODERS[@]}"
)

cat > "${WORK_DIR}/media/local.properties" <<EOF
sdk.dir=${SDK_DIR}
ndk.dir=${NDK_DIR}
EOF

(
  cd "${WORK_DIR}/media"
  ./gradlew --no-daemon :lib-decoder-ffmpeg:assembleRelease
)

BUILT_AAR="$(find "${WORK_DIR}/media/libraries/decoder_ffmpeg" -name '*decoder-ffmpeg*release.aar' | head -n 1)"
if [ -z "${BUILT_AAR}" ] || [ ! -f "${BUILT_AAR}" ]; then
  echo "ERROR: Built AAR not found." >&2
  exit 1
fi

cp "${BUILT_AAR}" "${OUT_AAR}"
echo "Saved ${OUT_AAR}:"
unzip -l "${OUT_AAR}" | grep -E 'classes\.jar|libffmpegJNI\.so' || true
