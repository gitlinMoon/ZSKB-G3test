$ErrorActionPreference='Continue'
$qcRoot=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $qcRoot
try {
 # Only for the backed-up retained test DB before user plan activation. All DB probes run sequentially.
 foreach($qcProbe in @('RbServiceProbe','SjxhServiceProbe','EventYearControlProbe','EventAssignmentProbe','LeaderScopeProbe','ChannelPlanServiceProbe','CatalogDefinitionProbe','CatalogServiceProbe','ProgressScoreProbe','BfServiceProbe','ZgzlWorkflowProbe','WorkflowSubmissionProbe','WorkflowReviewProbe','RoleBoundaryProbe','ScheduleServiceProbe','PackageServiceProbe','AnnualMaterialProbe','AnnualContinuityProbe','ComponentYearProbe','AnnualYearControlProbe','DynamicYearObligationProbe','WorkflowJobProbe','AnnualLockOrderProbe')){
  $qcLog=".local/rb-event-final-$qcProbe-20261207.log"
  & powershell -NoProfile -ExecutionPolicy Bypass -File tools/verification/run-service-probe.ps1 -Probe $qcProbe *> $qcLog
  if($LASTEXITCODE -ne 0){Get-Content -LiteralPath $qcLog -Tail 35;throw "$qcProbe failed"}
  Select-String -LiteralPath $qcLog -Pattern '^SUMMARY '
 }
}finally{Pop-Location}
