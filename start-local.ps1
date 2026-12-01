param([switch]$Build)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$localDir = Join-Path $PSScriptRoot '.local'
$config = Join-Path $localDir 'application-local.yml'
if (!(Test-Path -LiteralPath $config)) {
    throw 'Missing .local/application-local.yml. See LOCAL-RUN.md.'
}
$jdkRoot = 'D:\Program Files (x86)\jdk-21'
$mavenCmd = 'D:\software\IDE\IDEA\IntelliJ IDEA 2025.1.7.2\plugins\maven\lib\maven3\bin\mvn.cmd'
$javaCmd = Join-Path $jdkRoot 'bin\java.exe'
if (!(Test-Path -LiteralPath $javaCmd)) { throw 'Configure the installed JDK path in start-local.ps1.' }
$env:JAVA_HOME = $jdkRoot
$env:QC_LOG_PATH = (Join-Path $localDir 'logs').Replace('\', '/')
New-Item -ItemType Directory -Force -Path $localDir, $env:QC_LOG_PATH, (Join-Path $localDir 'uploads') | Out-Null
if ($Build) {
    & $mavenCmd -B -ntp -DskipTests package
    if ($LASTEXITCODE -ne 0) { throw 'Maven build failed.' }
}
$jarPath = Join-Path $PSScriptRoot 'ruoyi-admin\target\ruoyi-admin.jar'
if (!(Test-Path -LiteralPath $jarPath)) { throw 'Build the project first with -Build.' }
$probe = [System.Net.Sockets.TcpClient]::new()
try {
    $probe.Connect('127.0.0.1', 8088)
    throw 'Port 8088 is already in use. Check whether the application is already running.'
} catch [System.Net.Sockets.SocketException] {
    # No listener: continue startup.
} finally { $probe.Dispose() }
$process = Start-Process -FilePath $javaCmd -ArgumentList @(
    '-jar', ('"' + $jarPath + '"'),
    '--spring.profiles.active=druid,local',
    '--spring.config.additional-location=optional:file:./.local/'
) -WorkingDirectory $PSScriptRoot -WindowStyle Hidden -PassThru `
  -RedirectStandardOutput (Join-Path $localDir 'console.log') `
  -RedirectStandardError (Join-Path $localDir 'console-error.log')
$process.Id | Set-Content -LiteralPath (Join-Path $localDir 'app.pid')
@{ pid = $process.Id; startTicks = $process.StartTime.ToUniversalTime().Ticks; executable = $javaCmd } |
    ConvertTo-Json | Set-Content -LiteralPath (Join-Path $localDir 'app-process.json')
Write-Host "Started PID $($process.Id). URL: http://127.0.0.1:8088"
Write-Host "Startup log: $localDir\console.log"
