param([switch]$Development)
$ErrorActionPreference = 'Stop'
$sigilScript = Join-Path $PSScriptRoot $(if ($Development) { 'build-wsl.sh' } else { 'build-release-wsl.sh' })
$sigilLinuxScript = (& wsl.exe -d Ubuntu -- wslpath -a -u $sigilScript).Trim()
if ($LASTEXITCODE -ne 0 -or !$sigilLinuxScript) { throw 'Не удалось определить путь проекта в Ubuntu.' }
& wsl.exe -d Ubuntu -- bash $sigilLinuxScript
if ($LASTEXITCODE -ne 0) { throw 'Сборка SIGIL завершилась ошибкой.' }
