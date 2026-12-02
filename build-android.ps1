param([string[]]$Tasks = @('testDebugUnitTest','lintDebug','lintRelease','assembleRelease'))
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$studioJava = 'C:\Program Files\Android\Android Studio\jbr'
if (Test-Path -LiteralPath "$studioJava\bin\java.exe") { $env:JAVA_HOME = $studioJava }
$socketTemp = Join-Path $PSScriptRoot '.build-tmp'
New-Item -ItemType Directory -Path $socketTemp -Force | Out-Null
$env:JAVA_TOOL_OPTIONS = "-Djdk.net.unixdomain.tmpdir=$socketTemp"
if (-not (Test-Path -LiteralPath 'local.properties')) {
    $sdk = "$env:LOCALAPPDATA\Android\Sdk".Replace('\','/').Replace(':','\:')
    Set-Content -LiteralPath 'local.properties' -Value "sdk.dir=$sdk"
}
$cachedGradle = Join-Path $env:USERPROFILE '.gradle\wrapper\dists\gradle-9.5.0-bin\bvnork1r7n8i6kp5cnkibsc9q\gradle-9.5.0\bin\gradle.bat'
if (-not (Test-Path -LiteralPath 'gradlew.bat')) {
    if (-not (Test-Path -LiteralPath $cachedGradle)) { throw 'Open the folder in Android Studio to install Gradle 9.5.0.' }
    & $cachedGradle wrapper --gradle-version 9.5.0 --distribution-type bin --no-validate-url
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
& .\gradlew.bat @Tasks --console=plain
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$releaseApk = Join-Path $PSScriptRoot 'app\build\outputs\apk\release\app-release.apk'
if (($Tasks -contains 'assembleRelease' -or $Tasks -contains ':app:assembleRelease') -and (Test-Path -LiteralPath $releaseApk)) {
    $delivery = Join-Path $PSScriptRoot 'dist'
    New-Item -ItemType Directory -Path $delivery -Force | Out-Null
    $versionText = [System.IO.File]::ReadAllText((Join-Path $PSScriptRoot 'app\build.gradle.kts'))
    $versionMatch = [regex]::Match($versionText, 'versionName\s*=\s*"([0-9]+\.[0-9]+\.[0-9]+)"')
    if (-not $versionMatch.Success) { throw 'Cannot determine the APK version. Existing delivery is unchanged.' }
    $deliveryRoot = [System.IO.Path]::GetFullPath($delivery)
    if ((Get-Item -LiteralPath $deliveryRoot).Attributes -band [System.IO.FileAttributes]::ReparsePoint) { throw 'dist must be a normal workspace directory.' }
    $destination = Join-Path $deliveryRoot ("CutAgent-" + $versionMatch.Groups[1].Value + '.apk')
    $candidate = Join-Path $deliveryRoot ('.apk-' + [guid]::NewGuid().ToString('N') + '.pending')
    try {
        Copy-Item -LiteralPath $releaseApk -Destination $candidate
        if ((Get-FileHash -LiteralPath $releaseApk -Algorithm SHA256).Hash -ne (Get-FileHash -LiteralPath $candidate -Algorithm SHA256).Hash) { throw 'APK copy verification failed. Existing delivery is unchanged.' }
        Move-Item -LiteralPath $candidate -Destination $destination -Force
        # Delete old delivery APKs only after the new copy passes verification.
        foreach ($oldApk in (Get-ChildItem -LiteralPath $deliveryRoot -Filter '*.apk' -File)) {
            $oldPath = [System.IO.Path]::GetFullPath($oldApk.FullName)
            if ([System.IO.Path]::GetDirectoryName($oldPath) -ne $deliveryRoot) { throw 'APK cleanup escaped dist.' }
            if ($oldPath -ne $destination) { Remove-Item -LiteralPath $oldPath -Force }
        }
        $deliveredHash = Get-FileHash -LiteralPath $destination -Algorithm SHA256
        $reportLines = @('# Latest delivered CutAgent APK', '',
            ('Configured version: ' + $versionMatch.Groups[1].Value),
            ('File: ' + [System.IO.Path]::GetFileName($destination)),
            ('SHA-256: ' + $deliveredHash.Hash),
            ('Created UTC: ' + [DateTime]::UtcNow.ToString('o')),
            ('Successful Gradle tasks: ' + ($Tasks -join ', ')), '',
            'API keys are runtime settings and are not included in this APK.',
            'Host checks do not prove handset playback, Telugu recognition or hardware export.',
            'See ../docs/BUILDING.md for setup and installation.')
        [System.IO.File]::WriteAllLines((Join-Path $deliveryRoot 'BUILD-REPORT.md'), $reportLines)
        [System.IO.File]::WriteAllLines((Join-Path $deliveryRoot 'INSTALL.txt'), @(
            ('Latest APK: ' + [System.IO.Path]::GetFileName($destination)),
            'Copy it to your Android 10+ phone and open it from Files.',
            'Update the existing app without uninstalling to preserve local projects.',
            'Home > gear > Caption settings: enter your Groq key and optional Gemini key.',
            'Use Auto or Groq, save, then open an edit > Captions.',
            'Full build/install instructions: ../docs/BUILDING.md'))
        $deliveredHash | Format-List
    } finally {
        if (Test-Path -LiteralPath $candidate) { Remove-Item -LiteralPath $candidate -Force }
    }
}
exit 0
