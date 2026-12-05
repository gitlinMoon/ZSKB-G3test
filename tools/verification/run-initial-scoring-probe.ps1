$ErrorActionPreference = 'Stop'
$qcRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $qcRoot
try {
    $qcJdk = 'D:/Program Files (x86)/jdk-21/bin'
    $qcClasses = Join-Path $qcRoot '.local/initial-scoring-classes'
    $qcJson = Join-Path $qcRoot '.local/verification-runtime/BOOT-INF/lib/fastjson2-2.0.66.jar'
    if (!(Test-Path -LiteralPath $qcJson)) { throw 'Extract existing application dependencies first.' }
    New-Item -ItemType Directory -Path $qcClasses -Force | Out-Null
    $qcSources = @(
        'ruoyi-common/src/main/java/com/ruoyi/common/exception/ServiceException.java',
        'report-it/src/main/java/com/ca/report/it/util/QcInitialScoring.java',
        'report-it/src/main/java/com/ca/report/it/util/QcScoreComponents.java',
        'tools/verification/InitialScoringProbe.java'
    )
    & "$qcJdk/javac.exe" --release 17 -encoding UTF-8 -cp $qcJson -d $qcClasses @qcSources
    if ($LASTEXITCODE -ne 0) { throw 'Initial scoring probe compilation failed' }
    & "$qcJdk/java.exe" -cp "$qcClasses;$qcJson" InitialScoringProbe
    if ($LASTEXITCODE -ne 0) { throw 'Initial scoring probe failed' }
} finally { Pop-Location }
