$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
$app = Join-Path $root "app"
$b = Join-Path $app "build"
$libs = Join-Path $root "libs"

# 自动查找 Android SDK / JDK
$sdk = $env:ANDROID_HOME
if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
if (-not $sdk) { $sdk = Join-Path $env:LOCALAPPDATA "Android\Sdk" }
if (-not (Test-Path $sdk)) { throw "未找到 Android SDK，请设置 ANDROID_HOME 或 ANDROID_SDK_ROOT" }

$btRoot = Join-Path $sdk "build-tools"
$bt = (Get-ChildItem $btRoot -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName
if (-not $bt) { throw "未找到 build-tools" }
$jar = Join-Path $sdk "platforms\android-36\android.jar"
if (-not (Test-Path $jar)) { throw "未找到 platforms\android-36\android.jar，请安装 Android SDK Platform 36" }

$jdkHome = $env:JAVA_HOME
if (-not $jdkHome) { throw "请设置 JAVA_HOME 指向 JDK 21" }
$jdk = Join-Path $jdkHome "bin"

Remove-Item -Recurse -Force (Join-Path $b "compiled"), (Join-Path $b "classes"), (Join-Path $b "dex"), (Join-Path $b "gen"), (Join-Path $b "classes.jar") -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force (Join-Path $b "compiled"), (Join-Path $b "classes"), (Join-Path $b "dex") | Out-Null

& "$bt\aapt2.exe" compile --dir (Join-Path $app "res") -o (Join-Path $b "compiled")
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

$flats = @(Get-ChildItem (Join-Path $b "compiled") -Filter *.flat | ForEach-Object { $_.FullName })
& "$bt\aapt2.exe" link -o (Join-Path $b "base.apk") -I $jar --manifest (Join-Path $app "AndroidManifest.xml") --java (Join-Path $b "gen") --min-sdk-version 29 --target-sdk-version 36 @flats
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

$srcs = @(Get-ChildItem (Join-Path $app "src") -Recurse -Filter *.java | ForEach-Object { $_.FullName })
$srcs += @(Get-ChildItem (Join-Path $b "gen") -Recurse -Filter *.java | ForEach-Object { $_.FullName })
& "$jdk\javac.exe" -encoding UTF-8 -source 8 -target 8 -Xlint:-options -cp "$jar;$libs\shizuku-api.jar;$libs\shizuku-provider.jar" -d (Join-Path $b "classes") @srcs
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

& "$jdk\jar.exe" cf (Join-Path $b "classes.jar") -C (Join-Path $b "classes") .
if ($LASTEXITCODE -ne 0) { throw "jar failed" }
& cmd /c "`"$bt\d8.bat`" --lib `"$jar`" --output `"$b\dex`" --min-api 29 `"$b\classes.jar`" `"$libs\shizuku-api.jar`" `"$libs\shizuku-provider.jar`""
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open((Join-Path $b "base.apk"), "Update")
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Join-Path $b "dex\classes.dex"), "classes.dex") | Out-Null
$zip.Dispose()

& "$bt\zipalign.exe" -f 4 (Join-Path $b "base.apk") (Join-Path $b "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

$ks = Join-Path $app "debug.keystore"
if (-not (Test-Path $ks)) {
    & "$jdk\keytool.exe" -genkeypair -keystore $ks -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 10000 -alias globaleq -dname "CN=GlobalEQ"
    if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

New-Item -ItemType Directory -Force (Join-Path $root "dist") | Out-Null
$out = Join-Path $root "dist\GlobalEQ-Controller-v5.8.apk"
& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android --ks-key-alias globaleq --out $out (Join-Path $b "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }
Write-Output "BUILD OK"
Get-Item $out | Select-Object Length, LastWriteTime
