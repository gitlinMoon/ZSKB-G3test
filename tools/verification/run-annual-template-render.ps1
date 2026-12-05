$ErrorActionPreference = 'Stop'
$qcRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $qcRoot
try {
    $qcJdk = 'D:/Program Files (x86)/jdk-21/bin'
    $qcLibs = Join-Path $qcRoot '.local/verification-runtime/BOOT-INF/lib'
    $qcClasspath = '.local;' + ((Get-ChildItem -LiteralPath $qcLibs -Filter '*.jar' | Where-Object { $_.Name -notmatch '^(ruoyi-|report-it-)' } | ForEach-Object FullName) -join ';')
    & "$qcJdk/javac.exe" --release 17 -encoding UTF-8 -cp $qcClasspath -d .local tools/verification/FillTemplateRenderProbe.java tools/verification/AnnualTemplateRenderProbe.java
    if ($LASTEXITCODE -ne 0) { throw 'Annual/V3 template probe compilation failed' }
    & "$qcJdk/java.exe" -cp $qcClasspath AnnualTemplateRenderProbe
    if ($LASTEXITCODE -ne 0) { throw 'Annual/V3 template rendering failed' }
} finally { Pop-Location }
