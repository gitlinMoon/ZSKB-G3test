$ErrorActionPreference = 'Stop'
$qcRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $qcRoot
try {
    $qcJdk = 'D:/Program Files (x86)/jdk-21/bin'
    $qcClasses = Join-Path $qcRoot '.local/workflow-policy-classes'
    New-Item -ItemType Directory -Path $qcClasses -Force | Out-Null
    $qcSources = @(
        'report-it/src/main/java/com/ca/report/it/util/QcWorkflowWindow.java',
        'report-it/src/main/java/com/ca/report/it/util/QcSamplingPolicy.java',
        'tools/verification/WorkflowPolicyProbe.java'
    )
    & "$qcJdk/javac.exe" --release 17 -encoding UTF-8 -d $qcClasses @qcSources
    if ($LASTEXITCODE -ne 0) { throw 'Workflow policy probe compilation failed' }
    & "$qcJdk/java.exe" -cp $qcClasses WorkflowPolicyProbe
    if ($LASTEXITCODE -ne 0) { throw 'Workflow policy probe failed' }
} finally { Pop-Location }
