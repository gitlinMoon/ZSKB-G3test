$ErrorActionPreference='Continue'
$qcRoot=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $qcRoot
try {
 $qcJdk='D:/Program Files (x86)/jdk-21/bin'
 $qcOut=Join-Path $qcRoot '.local/rb-event-view-classes'
 New-Item -ItemType Directory -Path $qcOut -Force | Out-Null
 $qcParts=@($qcOut)+@('report-it','ruoyi-common','ruoyi-system','ruoyi-framework'|ForEach-Object {Join-Path $qcRoot "$_/target/classes"})
 $qcParts+=@(Get-ChildItem -LiteralPath '.local/verification-runtime/BOOT-INF/lib' -Filter '*.jar' | Where-Object {$_.Name -notmatch '^(ruoyi-|report-it-)'} | ForEach-Object FullName)
 $qcCp=$qcParts -join ';'
 $qcNames=@('ProgressTemplateProbe','SjxhTemplateProbe','CorrectiveTemplateProbe','RbTemplateProbe','RbCalendarProbe','RbScoringProbe','ComponentScoringProbe')
 $qcSources=@('tools/verification/FillTemplateRenderProbe.java')+@($qcNames|ForEach-Object {"tools/verification/$_.java"})
 & "$qcJdk/javac.exe" --release 17 -encoding UTF-8 -cp $qcCp -d $qcOut @qcSources
 if($LASTEXITCODE -ne 0){throw 'RB/event view probe compilation failed'}
 foreach($qcProbe in $qcNames){$qcLog=".local/rb-event-final-$qcProbe-20261207.log";& "$qcJdk/java.exe" -cp $qcCp $qcProbe *> $qcLog;if($LASTEXITCODE -ne 0){Get-Content -LiteralPath $qcLog -Tail 25;throw "$qcProbe failed"};Select-String -LiteralPath $qcLog -Pattern '^SUMMARY '}
 & powershell -NoProfile -ExecutionPolicy Bypass -File tools/verification/run-annual-template-render.ps1 *> .local/rb-event-final-annual-template-20261207.log
 if($LASTEXITCODE -ne 0){Get-Content .local/rb-event-final-annual-template-20261207.log -Tail 25;throw 'Annual templates failed'}
 Get-Content .local/rb-event-final-annual-template-20261207.log -Tail 1
 $qcNode='C:/Users/21990/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/bin/node.exe'
 foreach($qcFile in @('rb-reports-ui-check.cjs','rb-baseline-ui-check.cjs','RBReviewUiProbe.cjs','sjxh-ui-check.cjs','schedule-ui-check.cjs','package-ui-check.cjs','package-annual-ui-check.cjs','annual-template-render-check.cjs','sample-review-template-check.cjs','component-verdict-check.cjs')){
  $qcLog=".local/rb-event-final-$qcFile-20261207.log";& $qcNode "tools/verification/$qcFile" *> $qcLog;if($LASTEXITCODE -ne 0){Get-Content -LiteralPath $qcLog -Tail 25;throw "$qcFile failed"};Get-Content -LiteralPath $qcLog -Tail 1
 }
}finally{Pop-Location}
