param(
    [ValidateSet('SubmissionVersionProbe','ReturnMessageProbe','UsabilityProbe','WorkPriorityProbe','S1AdminProbe','ReviewCorrectionProbe','LeaderReviewFilterProbe','LeaderScopeProbe','GlobalPresentationProbe','AttachmentPreviewProbe','MmsqFeedbackProbe','MmSystemRowsProbe','WorkflowSubmissionProbe','WorkflowFreezeConcurrencyProbe','WorkflowReviewProbe','RoleBoundaryProbe','WorkflowSamplingConcurrencyProbe','WorkflowReviewConcurrencyProbe','AnnualMaterialProbe','AnnualYearControlProbe','AnnualLockOrderProbe','WorkflowJobProbe','AnnualContinuityProbe','DynamicYearObligationProbe','WorkflowRateServiceProbe','CatalogDefinitionProbe','ComponentScoringProbe','CatalogServiceProbe','ComponentYearProbe','PackageServiceProbe','ScheduleServiceProbe','AcceptanceClockProbe','BfServiceProbe','SjxhServiceProbe','ZgzlWorkflowProbe','ProgressScoreProbe','RbServiceProbe','ChannelPlanGuardProbe','EventYearControlProbe','ChannelPlanServiceProbe','EventAssignmentProbe')][string]$Probe = 'ReturnMessageProbe',
    [string[]]$ProbeArguments = @()
)
$ErrorActionPreference = 'Stop'
$qcRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Push-Location $qcRoot
try {
    $qcJdk = 'D:/Program Files (x86)/jdk-21/bin'
    $qcLibs = Join-Path $qcRoot '.local/verification-runtime/BOOT-INF/lib'
    if (!(Test-Path -LiteralPath $qcLibs)) { throw 'Extract existing application dependencies to .local/verification-runtime first.' }
    $qcParts = @('.local') + @('ruoyi-admin','ruoyi-framework','ruoyi-system','ruoyi-common','ruoyi-quartz','ruoyi-generator','report-it' | ForEach-Object { Join-Path $qcRoot "$_/target/classes" })
    $qcParts += @(Get-ChildItem -LiteralPath $qcLibs -Filter '*.jar' | Where-Object { $_.Name -notmatch '^(ruoyi-|report-it-)' } | ForEach-Object FullName)
    $qcClasspath = $qcParts -join ';'
    $qcSources = @('tools/verification/SubmissionVersionProbe.java')
    if ($Probe -ne 'SubmissionVersionProbe') { $qcSources += "tools/verification/$Probe.java" }
    if ($Probe -eq 'ChannelPlanGuardProbe') { $qcSources += 'tools/verification/ChannelPlanServiceProbe.java' }
    if ($Probe -eq 'AnnualContinuityProbe') { $qcSources += 'tools/verification/AnnualMaterialProbe.java' }
    if ($Probe -eq 'DynamicYearObligationProbe') { $qcSources += 'tools/verification/AnnualYearControlProbe.java' }
    if ($Probe -eq 'CatalogServiceProbe') { $qcSources += 'tools/verification/AnnualMaterialProbe.java' }
    if ($Probe -eq 'ComponentYearProbe','PackageServiceProbe','ScheduleServiceProbe','AcceptanceClockProbe','BfServiceProbe','SjxhServiceProbe','ZgzlWorkflowProbe','ProgressScoreProbe') { $qcSources += 'tools/verification/AnnualYearControlProbe.java' }
    & "$qcJdk/javac.exe" -encoding UTF-8 -cp $qcClasspath -d .local @qcSources
    if ($LASTEXITCODE -ne 0) { throw 'Probe compilation failed' }
    $env:QC_LOG_PATH = (Join-Path $qcRoot ".local/$Probe-logs").Replace('\','/')
    & "$qcJdk/java.exe" -cp $qcClasspath $Probe @ProbeArguments
    if ($LASTEXITCODE -ne 0) { throw "$Probe failed" }
} finally { Pop-Location }
