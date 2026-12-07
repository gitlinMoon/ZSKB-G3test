$qcTarget=Join-Path $PSScriptRoot 'run-rb-event-view-probes.ps1'
& powershell -NoProfile -ExecutionPolicy Bypass -File $qcTarget
exit $LASTEXITCODE