# Spec 18g: registra e sobe os 4 runners do PC. Precisa do gh autenticado (com permissão de admin no repo) e do Docker.
# O token de registro (vale 1 h) passa só por variável de ambiente deste processo; nunca é impresso nem gravado.
$ErrorActionPreference = 'Stop'
$repo = 'AbnerLuan/assistente-java'
Set-Location $PSScriptRoot
try {
    $env:RUNNER_TOKEN = (gh api -X POST "repos/$repo/actions/runners/registration-token" --jq .token)
    if (-not $env:RUNNER_TOKEN) { throw 'gh não devolveu o token de registro' }
    docker compose up -d --build
    if ($LASTEXITCODE -ne 0) { throw 'docker compose falhou' }
} finally {
    Remove-Item Env:RUNNER_TOKEN -ErrorAction SilentlyContinue
}
Start-Sleep -Seconds 20
gh api "repos/$repo/actions/runners" --jq '.runners[] | "\(.name)\t\(.status)\t\([.labels[].name] -join ",")"'
