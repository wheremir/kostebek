set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUST_DIR="$REPO_ROOT/core"
JNILIBS_ROOT="$REPO_ROOT/app/src/main/jniLibs"

if [ -n "${ANDROID_NDK_HOME:-}" ]; then
    NDK_DIR="$ANDROID_NDK_HOME"
elif [ -n "${ANDROID_NDK_ROOT:-}" ]; then
    NDK_DIR="$ANDROID_NDK_ROOT"
else
    SDK_BASE="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
    NDK_DIR="$(ls -d "$SDK_BASE"/ndk/* 2>/dev/null | sort -V | tail -n1 || true)"
fi

if [ -z "$NDK_DIR" ] || [ ! -d "$NDK_DIR" ]; then
    echo "Android NDK not found. Set ANDROID_NDK_HOME or install NDK under ANDROID_HOME/ndk." >&2
    exit 1
fi

HOST_OS="$(uname -s)"
if [ "$HOST_OS" = "Darwin" ]; then
    HOST_TAG="darwin-x86_64"
    if [ ! -d "$NDK_DIR/toolchains/llvm/prebuilt/$HOST_TAG" ]; then
        HOST_TAG="darwin-arm64"
    fi
else
    HOST_TAG="linux-x86_64"
fi

LLVM_BIN="$NDK_DIR/toolchains/llvm/prebuilt/$HOST_TAG/bin"
AR_BIN="$LLVM_BIN/llvm-ar"

build_target() {
    local triple="$1"
    local abi="$2"
    local clang_prefix="$3"
    local rustflags="$4"
    local linker="$LLVM_BIN/${clang_prefix}24-clang"

    case "$triple" in
        aarch64-linux-android)
            export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$linker"
            export CARGO_TARGET_AARCH64_LINUX_ANDROID_AR="$AR_BIN"
            ;;
        armv7-linux-androideabi)
            export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER="$linker"
            export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_AR="$AR_BIN"
            ;;
        x86_64-linux-android)
            export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER="$linker"
            export CARGO_TARGET_X86_64_LINUX_ANDROID_AR="$AR_BIN"
            ;;
    esac

    export RUSTFLAGS="$rustflags"
    echo "Building Rust core for $triple ($abi)..."
    cargo build --manifest-path "$RUST_DIR/Cargo.toml" --release --target "$triple" --quiet
    mkdir -p "$JNILIBS_ROOT/$abi"
    cp "$RUST_DIR/target/$triple/release/libdpi_core.so" "$JNILIBS_ROOT/$abi/libdpi_core.so"
}

build_target "aarch64-linux-android" "arm64-v8a" "aarch64-linux-android" "-C link-arg=-Wl,-z,max-page-size=16384"
build_target "armv7-linux-androideabi" "armeabi-v7a" "armv7a-linux-androideabi" ""
build_target "x86_64-linux-android" "x86_64" "x86_64-linux-android" "-C link-arg=-Wl,-z,max-page-size=16384"
