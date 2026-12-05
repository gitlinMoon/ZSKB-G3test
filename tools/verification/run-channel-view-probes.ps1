$ErrorActionPreference='Stop'
$qcRoot=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $qcRoot
try {
 $qcJdk='D:/Program Files (x86)/jdk-21/bin'
 $qcOut=Join-Path $qcRoot '.local/channel-view-probe-classes'
 New-Item -ItemType Directory -Path $qcOut -Force | Out-Null
 $qcParts=@($qcOut,(Join-Path $qcRoot 'report-it/target/classes'),(Join-Path $qcRoot 'ruoyi-common/target/classes'))
 $qcParts+=@(Get-ChildItem -LiteralPath '.local/verification-runtime/BOOT-INF/lib' -Filter '*.jar' | Where-Object {$_.Name -notmatch '^(ruoyi-|report-it-)'} | ForEach-Object FullName)
 $qcCp=$qcParts -join ';'
 $qcNames=@('ProgressTemplateProbe','SjxhTemplateProbe','CorrectiveTemplateProbe','RbTemplateProbe','ComponentScoringProbe','WeightedRatePolicyProbe','BfCodecProbe')
 $qcSources=@('tools/verification/FillTemplateRenderProbe.java')+@($qcNames|ForEach-Object {"tools/verification/$_.java"})
 & "$qcJdk/javac.exe" --release 17 -encoding UTF-8 -cp $qcCp -d $qcOut @qcSources
 if($LASTEXITCODE -ne 0){throw 'Channel view/policy probe compilation failed'}
 foreach($qcProbe in $qcNames){
  $qcLog=".local/channels-score-final-$qcProbe-20261205.log"
  & "$qcJdk/java.exe" -cp $qcCp $qcProbe *> $qcLog
  if($LASTEXITCODE -ne 0){Get-Content -LiteralPath $qcLog -Tail 25;throw "$qcProbe failed"}
  Select-String -LiteralPath $qcLog -Pattern '^SUMMARY '
 }
 $qcNode='C:/Users/21990/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/bin/node.exe'
 foreach($qcFile in @('WeightedReviewUiProbe.cjs','sjxh-ui-check.cjs','rb-baseline-ui-check.cjs','schedule-ui-check.cjs','package-ui-check.cjs','package-annual-ui-check.cjs','annual-template-render-check.cjs')){
  $qcLog=".local/channels-score-final-$qcFile-20261205.log"
  & $qcNode "tools/verification/$qcFile" *> $qcLog
  if($LASTEXITCODE -ne 0){Get-Content -LiteralPath $qcLog -Tail 25;throw "$qcFile failed"}
  Get-Content -LiteralPath $qcLog -Tail 1
 }
}finally{Pop-Location}
