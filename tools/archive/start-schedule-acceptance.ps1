param([ValidateRange(1024,65535)][int]$Port=8090)
$ErrorActionPreference='Stop'
$qcRoot=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$qcJar=Join-Path $qcRoot '.local/ruoyi-admin-schedule-package.jar'
$qcManifest=Join-Path $qcRoot '.local/schedule-package-20261205/candidate.sha256'
if(!(Test-Path -LiteralPath $qcJar) -or !(Test-Path -LiteralPath $qcManifest)){throw 'Build and verify the schedule/package candidate first.'}
if((Get-FileHash -LiteralPath $qcJar -Algorithm SHA256).Hash -ne (Get-Content -LiteralPath $qcManifest -Raw).Trim()){throw 'Candidate hash does not match the verified build.'}
if(!(Test-Path -LiteralPath (Join-Path $qcRoot '.local/application-local.yml'))){throw 'Local database credentials have not been configured.'}
$qcSocket=New-Object System.Net.Sockets.TcpClient
try{$qcConnected=$qcSocket.ConnectAsync('127.0.0.1',$Port);if($qcConnected.Wait(500) -and $qcSocket.Connected){throw "Port $Port is already in use; keep that service running and choose a different port."}}catch [System.AggregateException]{}finally{$qcSocket.Dispose()}
$qcJava=if($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin/java.exe'))){Join-Path $env:JAVA_HOME 'bin/java.exe'}else{'D:/Program Files (x86)/jdk-21/bin/java.exe'}
if(!(Test-Path -LiteralPath $qcJava)){throw 'Set JAVA_HOME to a JDK 17 or newer installation.'}
$qcDatabase='ca_report_verify_20261202_closeout_v2'
$qcArguments=@('-jar',$qcJar,'--spring.profiles.active=druid,local,qc-acceptance','--spring.config.additional-location=optional:file:./.local/',
    '--server.address=127.0.0.1',"--server.port=$Port",'--spring.quartz.auto-startup=false','--qc.workflow.v2.enabled=false',
    '--qc.acceptance.enabled=true','--qc.acceptance.start-date=2026-03-05',
    "--ruoyi.profile=$($qcRoot.Replace('\','/'))/.local/verify-uploads",
    "--spring.datasource.druid.master.url=jdbc:mysql://127.0.0.1:3306/$($qcDatabase)?useUnicode=true&characterEncoding=utf8&useSSL=false&serverTimezone=GMT%2B8")
$qcQuotedArguments=$qcArguments | ForEach-Object {'"'+$_.Replace('"','\"')+'"'}
$qcPreviousLog=$env:QC_LOG_PATH
try{
    $env:QC_LOG_PATH=(Join-Path $qcRoot '.local/schedule-package-acceptance-logs').Replace('\','/')
    $qcProcess=Start-Process -FilePath $qcJava -ArgumentList $qcQuotedArguments -WorkingDirectory $qcRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $qcRoot '.local/schedule-package-acceptance.out.log') -RedirectStandardError (Join-Path $qcRoot '.local/schedule-package-acceptance.err.log')
    $qcRuntime=@{process_id=$qcProcess.Id;port=$Port;base_url="http://localhost:$Port";login_page_ready=$false;candidate_sha256=(Get-FileHash -LiteralPath $qcJar).Hash.ToLower();started_at=(Get-Date).ToString('o')}
    [System.IO.File]::WriteAllText((Join-Path $qcRoot '.local/schedule-package-20261205/runtime.json'),($qcRuntime | ConvertTo-Json),(New-Object System.Text.UTF8Encoding($false)))
    Write-Output "Started isolated acceptance service (PID $($qcProcess.Id)). Existing IDEA services were not stopped."
    Write-Output "After startup, open http://localhost:$Port/qc/schedule and http://localhost:$Port/qc/acceptance (separate browser cookies from 127.0.0.1)."
}finally{$env:QC_LOG_PATH=$qcPreviousLog}
