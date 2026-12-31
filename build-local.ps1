param([switch]$ExportApk)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$studioJdk = 'C:\Program Files\Android\Android Studio\jbr'
if (Test-Path "$studioJdk\bin\java.exe") { $env:JAVA_HOME = $studioJdk }
if (Test-Path "$env:LOCALAPPDATA\Android\Sdk\platforms\android-36") {
    $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
}
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
.\gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug
if ($LASTEXITCODE -ne 0) { throw "Gradle failed" }
$tests = Get-ChildItem 'app\build\test-results\testDebugUnitTest\TEST-*.xml'
if (!$tests) { throw "No local test results" }
$total = 0
foreach ($file in $tests) {
    [xml]$report = Get-Content -Raw -LiteralPath $file.FullName -Encoding UTF8
    $suite = $report.testsuite
    if ([int]$suite.failures -or [int]$suite.errors -or [int]$suite.skipped) { throw $suite.name }
    $total += [int]$suite.tests
}
Write-Output "$total tests passed"
$folder = 'app\build\outputs\apk\debug'
$meta = Get-Content "$folder\output-metadata.json" -Raw | ConvertFrom-Json
$artifact = $meta.elements[0]
$apk = Join-Path $folder $artifact.outputFile
$signer = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0\apksigner.bat'
& $signer verify --verbose $apk
if ($LASTEXITCODE -ne 0) { throw "Signature validation failed" }
if ($ExportApk) {
    $out = "Vee-$($artifact.versionName).apk"
    if ((Test-Path $out) -and (Get-FileHash $apk).Hash -ne (Get-FileHash $out).Hash) {
        throw "Keep existing handoff intact. Bump versionCode and versionName before publishing another build."
    }
    if (!(Test-Path $out)) { Copy-Item -LiteralPath $apk -Destination $out }
    Get-FileHash $out | Format-List
}

