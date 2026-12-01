$ErrorActionPreference = 'Stop'
$metadataPath = Join-Path $PSScriptRoot '.local\app-process.json'
if (!(Test-Path -LiteralPath $metadataPath)) { throw 'No local process metadata found.' }
$metadata = Get-Content -LiteralPath $metadataPath -Raw | ConvertFrom-Json
$qcProcess = Get-Process -Id $metadata.pid -ErrorAction SilentlyContinue
if (!$qcProcess) { Write-Host 'The local application is already stopped.'; return }
if ($qcProcess.Path -ne $metadata.executable -or
    $qcProcess.StartTime.ToUniversalTime().Ticks -ne [long]$metadata.startTicks) {
    throw 'Process identity has changed. Refusing to stop another process.'
}
Stop-Process -Id $qcProcess.Id
Write-Host 'The local application has stopped.'
