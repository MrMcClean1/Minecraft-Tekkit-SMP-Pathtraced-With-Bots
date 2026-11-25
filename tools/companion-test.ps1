param([ValidateSet('on','off')][string]$Tracer='off')
$ErrorActionPreference='Stop'
$multi = "$env:USERPROFILE\Desktop\MultiMC"
$game = "$multi\instances\CompanionTest\.minecraft"
if (!(Test-Path "$game\companion-test-copy")) { throw "Expected a marked disposable CompanionTest copy" }
function TestGame { Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" | Where-Object { $_.CommandLine -match 'instances[\\/]CompanionTest[\\/]' } }
if (TestGame) { throw 'Disposable instance is running' }
$jar = Join-Path $PSScriptRoot '..\bots\build\libs\tekkitbots-2.1.2.jar'
Copy-Item $jar "$game\mods\tekkitbots-2.1.2.jar" -Force
$cfg="$game\config\betapt.properties"
(Get-Content $cfg) -replace '^enabled=.*',('enabled='+($Tracer -eq 'on').ToString().ToLowerInvariant()) | Set-Content $cfg
New-Item -Type Directory -Force "$game\tekkitbots-test","$game\tekkitsmp-test" | Out-Null
Set-Content "$game\tekkitbots-test\run" 'quick only=companion,forestry'
Set-Content "$game\tekkitsmp-test\run" 'quick'
$started=Get-Date
$helpers=Join-Path $PSScriptRoot '..\..\tools'
Start-Process powershell -WindowStyle Hidden -ArgumentList '-NoProfile','-File',"$helpers\bot-runners\keepback-instance.ps1",'-Instance','CompanionTest'
Start-Process "$multi\MultiMC.exe" -WindowStyle Hidden -ArgumentList '-l','CompanionTest','--offline'
$proc=$null
$peak=0
try {
    do {
        Start-Sleep 2
        if (!$proc) {
            $proc=TestGame | Select-Object -First 1
            if ($proc) { Start-Process powershell -WindowStyle Hidden -ArgumentList '-NoProfile','-File',"$helpers\mute-test-game.ps1",'-ProcessId',$proc.ProcessId }
            elseif (((Get-Date)-$started).TotalMinutes -gt 3) { throw 'Launcher did not start disposable game' }
        } elseif (!(Get-Process -Id $proc.ProcessId -ErrorAction SilentlyContinue)) { break }
        $sample=nvidia-smi --query-gpu=memory.used --format=csv,noheader,nounits
        $peak=[Math]::Max($peak,[int]$sample)
        $report=Get-ChildItem "$game\tekkitbots-test\*\report.txt" | Where-Object LastWriteTime -ge $started | Sort-Object LastWriteTime | Select-Object -Last 1
        if ($report -and (Select-String -LiteralPath $report.FullName -Pattern 'passed.*failed' -Quiet)) { break }
    } while (((Get-Date)-$started).TotalMinutes -lt 18)
} finally {
    if ($proc) { TestGame | Where-Object ProcessId -eq $proc.ProcessId | ForEach-Object { Stop-Process -Id $_.ProcessId -Force } }
}
if (!$report) { throw 'No fresh bot report' }
"Device-wide peak sampled every two seconds: $peak MiB; tracer $Tracer"
Get-Content $report
