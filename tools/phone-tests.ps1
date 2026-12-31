# Run only on an explicitly selected USB phone. Never uninstall or clear the owner's app.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[a-zA-Z0-9_-]+$')][string]$Serial,
    [switch]$CartOnly,
    [switch]$Rerun
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
$adb = Join-Path $sdk 'platform-tools\adb.exe'
$target = 'com.akshat.staffregister.phoneqa'
$tests = "$target.test"
$runner = "$tests/androidx.test.runner.AndroidJUnitRunner"
function Phone {
    $result = & $adb -s $Serial @args
    if ($LASTEXITCODE -ne 0) { throw "ADB failed on $Serial for $($args[0])." }
    $result
}
function Check-Apk($apk, $expected) {
    $xml = & $aapt dump xmltree $apk AndroidManifest.xml
    if ($LASTEXITCODE -ne 0 -or !($xml -match ('A: package="' + [regex]::Escape($expected) + '"'))) {
        throw "Unexpected package in $apk"
    }
    if ($expected -eq $tests -and !($xml -match ('A: android:targetPackage.*="' + [regex]::Escape($target) + '"'))) {
        throw 'Instrumentation is not targeting the isolated app.'
    }
}

if ($Serial -match '^emulator-') { throw 'Use the physical phone only.' }
if ((Phone get-state).Trim() -ne 'device') { throw 'Connect and authorise the test phone.' }
if ((Phone shell getprop ro.kernel.qemu) -match '^1' -or (Phone shell getprop ro.product.model).Trim() -ne 'RMX1833') {
    throw 'Expected the shop test phone (RMX1833).'
}
if (!$Rerun) {
    $aapt = Get-ChildItem "$sdk/build-tools/*/aapt.exe" | Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
    if (!$aapt) { throw 'Install Android SDK build tools first.' }
    $tasks = @(':app:assemblePhoneQa', ':app:assemblePhoneQaAndroidTest')
    if (!$CartOnly) { $tasks += ':app:testPhoneQaUnitTest' }
    Push-Location $root
    try {
        & .\gradlew.bat @tasks --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'Build or unit tests failed.' }
        $app = 'app/build/outputs/apk/phoneQa/app-phoneQa.apk'
        $instrumentation = 'app/build/outputs/apk/androidTest/phoneQa/app-phoneQa-androidTest.apk'
        Check-Apk $app $target
        Check-Apk $instrumentation $tests
        Phone install -r -t $app
        Phone install -r -t $instrumentation
    } finally {
        Pop-Location
    }
}
if ((Phone shell pm list instrumentation | ForEach-Object { $_.Trim() }) -notcontains "instrumentation:$runner (target=$target)") {
    throw 'The isolated test installation is missing or targets a different app.'
}
$run = @('shell', 'am', 'instrument', '-w')
if ($CartOnly) { $run += @('-e', 'class', 'com.akshat.staffregister.ui.CartDeleteTest') }
$run += $runner
$result = Phone @run
$result
if (!($result -match '^OK \([1-9][0-9]* tests?\)') -or ($result -match 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED')) {
    throw 'Phone tests did not finish successfully.'
}
