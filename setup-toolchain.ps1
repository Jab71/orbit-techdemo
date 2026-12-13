$ErrorActionPreference = 'Stop'
# Портативный toolchain в .toolchain/: JDK 17 (Adoptium), Android cmdline-tools,
# Gradle 8.9. Android Studio не требуется. Скачивание ~1-2 ГБ, нужен интернет.
$root = $PSScriptRoot
$tc = Join-Path $root '.toolchain'
$dl = Join-Path $tc 'downloads'
New-Item -ItemType Directory -Force -Path $dl | Out-Null

function Get-File([string]$url, [string]$out) {
    if (Test-Path $out) { Write-Host "already: $out"; return }
    Write-Host "download: $url"
    Invoke-WebRequest -Uri $url -OutFile $out
}

$jdkZip = Join-Path $dl 'jdk17.zip'
$cmdZip = Join-Path $dl 'commandlinetools.zip'
$gradleZip = Join-Path $dl 'gradle-8.9-bin.zip'
Get-File 'https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse' $jdkZip
Get-File 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip' $cmdZip
Get-File 'https://services.gradle.org/distributions/gradle-8.9-bin.zip' $gradleZip

$jdk = Join-Path $tc 'jdk'
if (-not (Test-Path (Join-Path $jdk 'bin\java.exe'))) {
    Write-Host 'extract JDK'
    $raw = Join-Path $tc 'jdk-raw'
    Expand-Archive -Path $jdkZip -DestinationPath $raw -Force
    $inner = Get-ChildItem $raw -Directory | Select-Object -First 1
    Move-Item $inner.FullName $jdk
}
Write-Host "JAVA_HOME=$jdk"

$sdk = Join-Path $tc 'android-sdk'
$latest = Join-Path $sdk 'cmdline-tools\latest'
if (-not (Test-Path (Join-Path $latest 'bin\sdkmanager.bat'))) {
    Write-Host 'extract cmdline-tools'
    $raw = Join-Path $tc 'cmdline-raw'
    Expand-Archive -Path $cmdZip -DestinationPath $raw -Force
    New-Item -ItemType Directory -Force -Path (Join-Path $sdk 'cmdline-tools') | Out-Null
    Move-Item (Join-Path $raw 'cmdline-tools') $latest
}

$gradleDist = Join-Path $tc 'gradle-dist'
if (-not (Test-Path (Join-Path $gradleDist 'gradle-8.9\bin\gradle.bat'))) {
    Write-Host 'extract Gradle'
    Expand-Archive -Path $gradleZip -DestinationPath $gradleDist -Force
}

$env:JAVA_HOME = $jdk
$env:ANDROID_HOME = $sdk
$env:Path = "$jdk\bin;$latest\bin;$env:Path"
$sdkManager = Join-Path $latest 'bin\sdkmanager.bat'

Write-Host 'accept licenses'
(1..100 | ForEach-Object { 'y' }) | & $sdkManager --sdk_root=$sdk --licenses | Out-Null
if ($LASTEXITCODE -ne 0) { throw "sdkmanager --licenses failed: $LASTEXITCODE" }

Write-Host 'install SDK packages'
& $sdkManager --sdk_root=$sdk 'platform-tools' 'platforms;android-35' 'build-tools;35.0.0'
if ($LASTEXITCODE -ne 0) { throw "sdkmanager install failed: $LASTEXITCODE" }

Write-Host 'TOOLCHAIN OK'
