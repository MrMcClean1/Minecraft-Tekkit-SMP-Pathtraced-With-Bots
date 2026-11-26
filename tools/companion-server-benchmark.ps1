# Run on the machine hosting Ollama. Uses the installed model and localhost only.
$ErrorActionPreference = 'Stop'
$url = 'http://127.0.0.1:11434'
$model = 'qwen3.5:4b'
if ($model -notin (Invoke-RestMethod "$url/api/tags").models.name) {
    throw "$model is missing from the local Ollama installation."
}
$body = @{
    model = $model
    stream = $false
    think = $false
    keep_alive = '5m'
    options = @{ num_ctx = 1024; num_thread = 4; num_predict = 90; temperature = 0.8 }
    messages = @(
        @{role='system'; content='You decide what a Minecraft bot does next. You get its situation and a numbered list of options. Staying alive comes first: with low health, at night far from home, near hostile mobs or with no food, pick the option that fixes that (heal, go home, get food). Then help a teammate, then advance its quest or job. If a job just failed, choose useful work that avoids the same obstacle. Answer with JSON only: {"pick": <option number>, "why": <a few words>, "move": "careful"|"normal"|"fast", "say": <one short line in the bot''s voice, or empty>}.'}
        @{role='user'; content='Cody has 20 health, zero food, two logs and one sapling. His route to a destination just failed. Options: 1. Stay idle. 2. Punch a tree. 3. Get food. 4. Explore.'}
    )
} | ConvertTo-Json -Depth 5
$warm = @()
for ($i = 0; $i -le 5; $i++) {
    $timer = [Diagnostics.Stopwatch]::StartNew()
    $answer = Invoke-RestMethod "$url/api/chat" -Method Post -ContentType application/json -Body $body -TimeoutSec 120
    $timer.Stop()
    $pick = ($answer.message.content | ConvertFrom-Json).pick
    if ($pick -ne 3) { throw "Expected food, got $($answer.message.content)" }
    if ($i -gt 0) { $warm += $timer.ElapsedMilliseconds }
}
$loaded = (Invoke-RestMethod "$url/api/ps").models | Where-Object name -eq $model
if (!$loaded) { throw 'Model runner missing from /api/ps after inference.' }
[pscustomobject]@{
    Model = $model
    WarmMedianMs = ($warm | Sort-Object)[2]
    ModelVramMiB = [math]::Round($loaded.size_vram / 1MB)
    RunnerContext = $loaded.context_length
    WarmPicksCorrect = '5/5'
}
