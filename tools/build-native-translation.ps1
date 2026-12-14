# Aegis Safe Standalone Native C++ Translator Compiler
# This script compiles the libbergamot_jni.so shared library OUTSIDE of Android Studio
# using a single CPU thread (-j1) to prevent memory exhaustion, 100% RAM spikes, and crashes.

param (
    [string]$Abi = "arm64-v8a",
    [string]$NdkPath = "$env:LOCALAPPDATA\Android\Sdk\ndk\28.2.13676358",
    [string]$CmakePath = "$env:LOCALAPPDATA\Android\Sdk\cmake\3.22.1\bin\cmake.exe",
    [string]$NinjaPath = "$env:LOCALAPPDATA\Android\Sdk\cmake\3.22.1\bin\ninja.exe"
)

$ErrorActionPreference = "Stop"

Write-Host "============================================================" -ForegroundColor Cyan
Write-Host " Aegis Native Translation Engine Compiler (Option 1)" -ForegroundColor Cyan
Write-Host " Target ABI: $Abi" -ForegroundColor Cyan
Write-Host "============================================================" -ForegroundColor Cyan

$WorkDir = Join-Path $PSScriptRoot "..\shared\src\androidMain\cpp"
$BuildDir = Join-Path $WorkDir "build_$Abi"
$JniLibsDir = Join-Path $PSScriptRoot "..\shared\src\androidMain\jniLibs\$Abi"

if (-not (Test-Path $WorkDir)) {
    Write-Error "C++ source folder not found at $WorkDir"
}

if (-not (Test-Path $JniLibsDir)) {
    New-Item -ItemType Directory -Force -Path $JniLibsDir | Out-Null
}

Write-Host "`n[1/3] Configuring CMake for $Abi..." -ForegroundColor Yellow
$CmakeArgs = @(
    "-H$WorkDir",
    "-B$BuildDir",
    "-DCMAKE_SYSTEM_NAME=Android",
    "-DCMAKE_SYSTEM_VERSION=28",
    "-DANDROID_PLATFORM=android-28",
    "-DANDROID_ABI=$Abi",
    "-DANDROID_NDK=$NdkPath",
    "-DCMAKE_TOOLCHAIN_FILE=$NdkPath\build\cmake\android.toolchain.cmake",
    "-DCMAKE_MAKE_PROGRAM=$NinjaPath",
    "-DCMAKE_BUILD_TYPE=Release",
    "-GNinja"
)

& $CmakePath @CmakeArgs

Write-Host "`n[2/3] Compiling C++ shared library using 1 CPU thread to preserve RAM..." -ForegroundColor Yellow
# Running Ninja with -j1 prevents 100% RAM spikes and laptop freezing
& $NinjaPath -C $BuildDir -j1 bergamot_jni

Write-Host "`n[3/3] Copying libbergamot_jni.so to jniLibs/$Abi..." -ForegroundColor Yellow
$OutputFile = Join-Path $BuildDir "libbergamot_jni.so"
if (Test-Path $OutputFile) {
    Copy-Item -Path $OutputFile -Destination $JniLibsDir -Force
    Write-Host "`nSUCCESS! Native library installed to: $JniLibsDir\libbergamot_jni.so" -ForegroundColor Green
    Write-Host "Android Studio will now automatically package this library into your APK with ZERO build overhead!" -ForegroundColor Green
} else {
    Write-Error "Build finished but output library $OutputFile was not found."
}
