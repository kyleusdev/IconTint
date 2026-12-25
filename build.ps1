# Standalone Windows PowerShell build without Gradle.
# Requires JDK (javac, keytool) and Android SDK (platforms + build-tools).
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$Sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME }
       elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT }
       elseif (Test-Path "$env:LOCALAPPDATA\Android\Sdk") { "$env:LOCALAPPDATA\Android\Sdk" }
       else { throw "Android SDK not found. Set ANDROID_HOME or install Android SDK." }

$PlatformDir = Get-ChildItem "$Sdk\platforms" -Directory | Sort-Object Name | Select-Object -Last 1
$AndroidJar  = Join-Path $PlatformDir.FullName 'android.jar'
$BuildTools  = (Get-ChildItem "$Sdk\build-tools" -Directory | Sort-Object Name | Select-Object -Last 1).FullName

$Aapt2     = Join-Path $BuildTools 'aapt2.exe'
$D8        = Join-Path $BuildTools 'd8.bat'
$ZipAlign  = Join-Path $BuildTools 'zipalign.exe'
$ApkSigner = Join-Path $BuildTools 'apksigner.bat'

if (Test-Path build) { Remove-Item -Recurse -Force build }
New-Item -ItemType Directory -Force build\stubs, build\classes, build\gen | Out-Null

# Inject package & versionCode/Name for standalone aapt2 link
$manifest = Get-Content -Raw 'app\src\main\AndroidManifest.xml'
$manifest = $manifest -replace '<manifest ', '<manifest package="io.icontint" android:versionCode="11" android:versionName="3.6" '
[System.IO.File]::WriteAllText((Join-Path (Get-Location) 'build\AndroidManifest.xml'), $manifest, (New-Object System.Text.UTF8Encoding($false)))

# Compile Xposed stubs; only include AdaptiveIconDrawable stub when android.jar lacks getMonochrome() (API < 33)
$hasMono = (& javap -cp $AndroidJar android.graphics.drawable.AdaptiveIconDrawable 2>$null | Select-String -SimpleMatch 'getMonochrome')
if ($hasMono) {
    $stubFiles = Get-ChildItem -Path stubs\de -Recurse -Filter '*.java' | ForEach-Object { $_.FullName }
    $BootCp = $AndroidJar
} else {
    $stubFiles = Get-ChildItem -Path stubs -Recurse -Filter '*.java' | ForEach-Object { $_.FullName }
    $BootCp = "build\stubs;$AndroidJar"
}
& javac -nowarn -source 8 -target 8 -bootclasspath $AndroidJar -d build\stubs @stubFiles
if ($LASTEXITCODE -ne 0) { throw "Stub compilation failed" }

# Compile resources & generate R.java
& $Aapt2 compile --dir app\src\main\res -o build\res.zip
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

& $Aapt2 link -I $AndroidJar `
    --manifest build\AndroidManifest.xml `
    --min-sdk-version 31 --target-sdk-version 35 `
    -A app\src\main\assets `
    --java build\gen `
    -o build\unsigned.apk `
    build\res.zip
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

# Compile module Java sources + generated R.java
$srcFiles = @(Get-ChildItem -Path app\src\main\java, build\gen -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
& javac -nowarn -source 8 -target 8 -bootclasspath $BootCp -cp build\stubs -d build\classes @srcFiles
if ($LASTEXITCODE -ne 0) { throw "Java compilation failed" }

# Convert to DEX
$classFiles = Get-ChildItem -Path build\classes -Recurse -Filter '*.class' | ForEach-Object { $_.FullName }
& $D8 --release --min-api 26 --lib $AndroidJar --output build @classFiles
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

# Add classes.dex into unsigned.apk using java's zip filesystem via jar / .NET ZipFile
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open((Resolve-Path 'build\unsigned.apk').Path, 'Update')
try {
    $existing = $zip.GetEntry('classes.dex')
    if ($existing) { $existing.Delete() }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Resolve-Path 'build\classes.dex').Path, 'classes.dex') | Out-Null
} finally {
    $zip.Dispose()
}

& $ZipAlign -f -p 4 build\unsigned.apk build\aligned.apk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

if (-not (Test-Path key.jks)) {
    & keytool -genkeypair -keystore key.jks -storepass icontint -keypass icontint -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname CN=IconTint
}

& $ApkSigner sign --v2-signing-enabled true --v3-signing-enabled true --ks key.jks --ks-pass pass:icontint --ks-key-alias k --out build\IconTint.apk build\aligned.apk
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

Write-Host "Built: build\IconTint.apk"
