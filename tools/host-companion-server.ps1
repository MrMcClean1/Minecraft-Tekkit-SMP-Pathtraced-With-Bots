# Place beside start-server.cmd on the portable server host.
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$stopFile = Join-Path $PSScriptRoot 'stop.request'
if (Test-Path $stopFile) { throw 'Remove the outstanding stop.request before starting.' }
if (Get-NetTCPConnection -LocalPort 25565 -State Listen -ErrorAction SilentlyContinue) {
    throw 'Port 25565 is already in use.'
}
$modelRoot = Split-Path $PSScriptRoot
if (!(Get-NetTCPConnection -LocalPort 11434 -State Listen -ErrorAction SilentlyContinue)) {
    Start-Process cmd.exe -WorkingDirectory $modelRoot -ArgumentList '/d /c start-ollama.cmd' -WindowStyle Hidden -RedirectStandardOutput "$modelRoot/host-model.out" -RedirectStandardError "$modelRoot/host-model.log"
}
$ready = $false
foreach ($attempt in 1..60) {
    try { $ready = 'qwen3.5:4b' -in (Invoke-RestMethod http://127.0.0.1:11434/api/tags -TimeoutSec 2).models.name } catch {}
    if ($ready) { break }
    Start-Sleep 1
}
if (!$ready) { throw 'Local Qwen model failed its readiness check.' }
$info = New-Object Diagnostics.ProcessStartInfo
$info.FileName = $env:ComSpec
$info.Arguments = '/d /c start-server.cmd > console.log 2>&1'
$info.WorkingDirectory = $PSScriptRoot
$info.UseShellExecute = $false
$info.CreateNoWindow = $true
$info.RedirectStandardInput = $true
$server = [Diagnostics.Process]::Start($info)
while (!$server.WaitForExit(2000)) {
    if (Test-Path $stopFile) {
        $server.StandardInput.WriteLine('stop')
        $server.StandardInput.Flush()
        $server.WaitForExit()
        Remove-Item -LiteralPath $stopFile
        break
    }
}
exit $server.ExitCode
