# Spec 18g: registra e sobe os 4 runners do PC. Precisa do gh autenticado (com permissão de admin no repo) e do Docker.
# O token de registro (vale 1 h) passa só por variável de ambiente deste processo; nunca é impresso nem gravado.
$ErrorActionPreference = 'Stop'
$repo = 'AbnerLuan/deuretorno-app'
Set-Location $PSScriptRoot
# Os runners montam o docker.sock: em repo público, um PR de fork poderia controlar o Docker do PC. Na dúvida, não registra.
$privado = gh api "repos/$repo" --jq .private
if ($LASTEXITCODE -ne 0 -or $privado -ne 'true') { throw "o repo $repo não está privado: runner no PC só com o repo privado" }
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
