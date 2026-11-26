param([ValidateSet("on","off")][string]$Tracer="off", [switch]$CachedLaunch, [switch]$Vision, [switch]$StalledModel)
$ErrorActionPreference='Stop'
$multi = "$env:USERPROFILE\Desktop\MultiMC"
$game = "$multi\instances\CompanionLab\.minecraft"
if (!(Test-Path "$game\companion-test-copy")) { throw "Expected a marked disposable CompanionLab copy" }
function TestGame { Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" | Where-Object { $_.CommandLine -match 'instances[\\/]CompanionLab[\\/]' } }
if (TestGame) { throw 'Disposable instance is running' }
$jar = Join-Path $PSScriptRoot '..\bots\build\libs\tekkitbots-2.1.2.jar'
Copy-Item $jar "$game\mods\tekkitbots-2.1.2.jar" -Force
$botConfig="$game\config\tekkitbots.cfg"
$text=Get-Content -Raw $botConfig
$names=if ($Vision) { "        Ash`r`n" } else { "" }
$visionSetting="    S:visionBots <`r`n" + $names + "     >"
if ($text -match '(?ms)^    S:visionBots <.*?^ +>') {
    $text=$text -replace '(?ms)^    S:visionBots <.*?^ +>', $visionSetting
} else {
    $text=$text.Replace("behaviour {","behaviour {`r`n$visionSetting")
}
$text.Replace('B:autoPull=true','B:autoPull=false') | Set-Content $botConfig
$cfg="$game\config\betapt.properties"
(Get-Content $cfg) -replace '^enabled=.*',('enabled='+($Tracer -eq 'on').ToString().ToLowerInvariant()) | Set-Content $cfg
New-Item -Type Directory -Force "$game\tekkitbots-test","$game\tekkitsmp-test" | Out-Null
$sections = if ($StalledModel) { 'companion,forestry,stalled' } else { 'companion,forestry' }
Set-Content "$game\tekkitbots-test\run" "quick only=$sections"
Set-Content "$game\tekkitsmp-test\run" 'quick'
$started=Get-Date
$helpers=Join-Path $PSScriptRoot '..\..\tools'
Start-Process powershell -WindowStyle Hidden -ArgumentList '-NoProfile','-File',"$helpers\bot-runners\keepback-instance.ps1",'-Instance','CompanionLab'
if ($CachedLaunch) {
    $arguments = Join-Path (Split-Path $game) 'game.args'
    if (!(Test-Path $arguments)) { throw "This PC's cached CompanionLab launch arguments are missing" }
    Start-Process "$multi\java\jdk-25.0.5+8-jre\bin\javaw.exe" -WindowStyle Hidden -WorkingDirectory $game -ArgumentList ('@"'+$arguments+'"')
} else {
    Start-Process "$multi\MultiMC.exe" -WindowStyle Hidden -ArgumentList '-l','CompanionLab'
}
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
Get-Content $report.FullName
if (!(Select-String -LiteralPath $report.FullName -Pattern 'Done in .* 0 failed$' -Quiet)) { exit 1 }
