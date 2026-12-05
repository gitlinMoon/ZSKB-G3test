$ErrorActionPreference='Stop'
$qcRoot=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $qcRoot
try {
 # These probes require the retained test DB, migrated empty workflow tables and existing verify users.
 # Each probe checks its prerequisites; do not run against an activated user acceptance year.
 foreach($qcProbe in @('BfServiceProbe','SjxhServiceProbe','ZgzlWorkflowProbe','ProgressScoreProbe','RbServiceProbe','ChannelPlanGuardProbe','AnnualMaterialProbe','AnnualContinuityProbe','ComponentYearProbe','WorkflowReviewProbe','RoleBoundaryProbe','ScheduleServiceProbe','PackageServiceProbe','WorkflowJobProbe','WorkflowSubmissionProbe','AnnualYearControlProbe','DynamicYearObligationProbe','AnnualLockOrderProbe')) {
  $qcLog=".local/channels-score-final-$qcProbe-20261205.log"
  & powershell -NoProfile -ExecutionPolicy Bypass -File tools/verification/run-service-probe.ps1 -Probe $qcProbe *> $qcLog
  if($LASTEXITCODE -ne 0){Get-Content -LiteralPath $qcLog -Tail 35;throw "$qcProbe failed"}
  Select-String -LiteralPath $qcLog -Pattern '^SUMMARY '
 }
}finally{Pop-Location}
