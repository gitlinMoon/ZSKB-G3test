$ErrorActionPreference = 'Stop'
$qcRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $qcRoot
try {
    $qcJdk = 'D:/Program Files (x86)/jdk-21/bin'
    $qcLibs = Join-Path $qcRoot '.local/verification-runtime/BOOT-INF/lib'
    $qcClasspath = '.local;' + ((Get-ChildItem -LiteralPath $qcLibs -Filter '*.jar' | Where-Object { $_.Name -notmatch '^(ruoyi-|report-it-)' } | ForEach-Object FullName) -join ';')
    & "$qcJdk/javac.exe" -encoding UTF-8 -cp $qcClasspath -d .local tools/verification/FillTemplateRenderProbe.java
    if ($LASTEXITCODE -ne 0) { throw 'Template probe compilation failed' }
    & "$qcJdk/java.exe" -cp $qcClasspath FillTemplateRenderProbe
    if ($LASTEXITCODE -ne 0) { throw 'Template render failed' }
} finally { Pop-Location }
