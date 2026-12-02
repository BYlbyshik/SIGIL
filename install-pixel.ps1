param([string]$Serial, [switch]$RunTests)
$ErrorActionPreference = 'Stop'
$sigilAdb = Join-Path $PSScriptRoot 'tools\platform-tools\adb.exe'
if (!(Test-Path -LiteralPath $sigilAdb)) { $sigilAdb = Join-Path (Split-Path $PSScriptRoot -Parent) 'sigil-environment\toolchains\platform-tools\adb.exe' }
if (!(Test-Path -LiteralPath $sigilAdb)) { throw 'Не найден ADB из подготовленной среды.' }
if (!$Serial) {
    $sigilDevices = & $sigilAdb devices
    $sigilCandidates = @(foreach ($sigilLine in $sigilDevices) {
        if ($sigilLine -match '^(\S+)\s+device\s*$') {
            $sigilDeviceId = $Matches[1]
            $sigilModel = & $sigilAdb -s $sigilDeviceId shell getprop ro.product.model
            if ($LASTEXITCODE -eq 0 -and "$sigilModel".Trim() -eq 'Pixel 11') { $sigilDeviceId }
        }
    })
    if ($sigilCandidates.Count -ne 1) { throw 'Подключите один авторизованный Pixel 11 или задайте -Serial.' }
    $Serial = $sigilCandidates[0]
}
$sigilModel = & $sigilAdb -s $Serial shell getprop ro.product.model
if ($LASTEXITCODE -ne 0 -or "$sigilModel".Trim() -ne 'Pixel 11') { throw 'Целевое устройство должно быть Pixel 11.' }
$sigilVersion = [regex]::Match((Get-Content (Join-Path $PSScriptRoot 'app/build.gradle.kts') -Raw), 'versionName\s*=\s*"([\d.]+)"').Groups[1].Value
& $sigilAdb -s $Serial install -r (Join-Path $PSScriptRoot "artifacts/SIGIL-$sigilVersion.apk")
if ($LASTEXITCODE -ne 0) { throw 'Установка SIGIL завершилась ошибкой.' }
& $sigilAdb -s $Serial shell pm grant dev.sigil.android android.permission.CAMERA
if ($LASTEXITCODE -ne 0) { throw 'Не удалось разрешить камеру для проверки SIGIL.' }
if ($RunTests) {
    $sigilTestApk = Join-Path $PSScriptRoot 'artifacts\SIGIL-release-tests.apk'
    if (!(Test-Path -LiteralPath $sigilTestApk)) { throw 'Сначала соберите release с тестовым пакетом через build.ps1.' }
    & $sigilAdb -s $Serial uninstall dev.sigil.android.test 2>&1 | Out-Null
    & $sigilAdb -s $Serial install -r -t $sigilTestApk
    if ($LASTEXITCODE -ne 0) { throw 'Не удалось установить тесты.' }
    & $sigilAdb -s $Serial shell input keyevent KEYCODE_WAKEUP
    & $sigilAdb -s $Serial shell wm dismiss-keyguard
    try {
        $sigilTestLog = & $sigilAdb -s $Serial shell am instrument -w -r dev.sigil.android.test/androidx.test.runner.AndroidJUnitRunner 2>&1
        $sigilTestExit = $LASTEXITCODE
        $sigilTestLog | Tee-Object -FilePath (Join-Path $PSScriptRoot 'artifacts\release-device-tests.log')
        & $sigilAdb -s $Serial pull /sdcard/Android/data/dev.sigil.android/files/verification (Join-Path $PSScriptRoot 'artifacts')
        if ($sigilTestExit -ne 0 -or ($sigilTestLog -join "`n") -match 'FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed' -or ($sigilTestLog -join "`n") -notmatch 'OK \(') { throw 'Проверки на Pixel 11 завершились ошибкой. См. artifacts/release-device-tests.log.' }
        & $sigilAdb -s $Serial shell rm -rf /sdcard/Android/data/dev.sigil.android/files/verification
    } finally {
        & $sigilAdb -s $Serial uninstall dev.sigil.android.test
    }
}
& $sigilAdb -s $Serial shell am force-stop dev.sigil.android
& $sigilAdb -s $Serial shell am start -W -n dev.sigil.android/.MainActivity
if ($LASTEXITCODE -ne 0) { throw 'Не удалось запустить SIGIL.' }
