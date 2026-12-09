$ErrorActionPreference = "Stop"

$sdkRoot = if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } elseif ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$ndkDir = Join-Path $sdkRoot "ndk"
if (!(Test-Path $ndkDir)) {
    throw "Android NDK not found under $ndkDir"
}

$ndkVersion = Get-ChildItem $ndkDir -Directory | Sort-Object Name -Descending | Select-Object -First 1
if (-not $ndkVersion) {
    throw "No NDK version directory found under $ndkDir"
}

$llvmBin = Join-Path $ndkVersion.FullName "toolchains\llvm\prebuilt\windows-x86_64\bin"
if (!(Test-Path $llvmBin)) {
    throw "NDK LLVM bin not found at $llvmBin"
}

$repoRoot = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$rustDir = Join-Path $repoRoot "core"
$jniLibsRoot = Join-Path $repoRoot "app\src\main\jniLibs"

$targets = @(
    @{
        Triple = "aarch64-linux-android"
        Abi = "arm64-v8a"
        Linker = (Join-Path $llvmBin "aarch64-linux-android24-clang.cmd")
        LinkerEnv = "CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER"
        ArEnv = "CARGO_TARGET_AARCH64_LINUX_ANDROID_AR"
        RustFlags = "-C link-arg=-Wl,-z,max-page-size=16384"
    },
    @{
        Triple = "armv7-linux-androideabi"
        Abi = "armeabi-v7a"
        Linker = (Join-Path $llvmBin "armv7a-linux-androideabi24-clang.cmd")
        LinkerEnv = "CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER"
        ArEnv = "CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_AR"
        RustFlags = ""
    },
    @{
        Triple = "x86_64-linux-android"
        Abi = "x86_64"
        Linker = (Join-Path $llvmBin "x86_64-linux-android24-clang.cmd")
        LinkerEnv = "CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER"
        ArEnv = "CARGO_TARGET_X86_64_LINUX_ANDROID_AR"
        RustFlags = "-C link-arg=-Wl,-z,max-page-size=16384"
    }
)

$arExe = Join-Path $llvmBin "llvm-ar.exe"

Push-Location $rustDir
try {
    foreach ($t in $targets) {
        if (!(Test-Path $t.Linker)) {
            throw "Linker not found: $($t.Linker)"
        }
        Set-Item -Path "env:$($t.LinkerEnv)" -Value $t.Linker
        Set-Item -Path "env:$($t.ArEnv)" -Value $arExe
        $env:RUSTFLAGS = $t.RustFlags

        Write-Output "Building Rust core for $($t.Triple) ($($t.Abi))..."
        cargo build --release --target $t.Triple --quiet
        if ($LASTEXITCODE -ne 0) {
            throw "cargo build failed for $($t.Triple) with exit code $LASTEXITCODE"
        }

        $srcSo = Join-Path $rustDir "target\$($t.Triple)\release\libdpi_core.so"
        $dstDir = Join-Path $jniLibsRoot $t.Abi
        New-Item -ItemType Directory -Force -Path $dstDir | Out-Null
        Copy-Item -Force $srcSo (Join-Path $dstDir "libdpi_core.so")
        $size = (Get-Item (Join-Path $dstDir "libdpi_core.so")).Length
        Write-Output "Copied $($t.Abi)/libdpi_core.so ($size bytes)"
    }
}
finally {
    $env:RUSTFLAGS = $null
    Pop-Location
}
