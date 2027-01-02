# Runners do GitHub Actions no PC (spec 18g)

Os minutos hospedados acabaram; os jobs rodam em 4 containers Linux no Docker Desktop (labels `self-hosted,linux,pc-abner`).

- Ligar (primeira vez ou depois de apagar os volumes): `pwsh deploy/runner/registrar.ps1`. Depois disso, `docker compose up -d` em
  `deploy/runner/` basta (a configuração fica nos volumes).
- Desligar: `docker compose down` em `deploy/runner/` (os runners ficam offline; o CI só roda com o PC ligado).
  Para esquecer de vez: `docker compose down -v` e apague os runners em Settings > Actions > Runners.
- Mandar o CI para o PC: `gh variable set RUNNER_LINUX --body '["self-hosted","linux","pc-abner"]'`
- Voltar ao GitHub: `gh variable delete RUNNER_LINUX`
- Ver: `gh api repos/AbnerLuan/assistente-java/actions/runners`

Segurança: os containers montam `/var/run/docker.sock`, ou seja, quem controla um job controla o Docker do PC. Por isso só
ligue os runners com o repo privado (o `registrar.ps1` recusa repo público; o `docker compose up -d` direto não confere) e o CI não deve rodar PR de fork. Os runners não são efêmeros (o workspace é reaproveitado entre jobs).

Testcontainers (spec F1a): os testes do PostgreSQL sobem um container pelo daemon do host (`docker.sock`). Dentro do container do runner a porta
publicada do container irmão não está em `localhost` (e a imagem do runner não tem `ip route` para o Testcontainers achar o gateway), então o
passo "Testcontainers" do job `backend` (`.github/workflows/deploy.yml`) aponta `TESTCONTAINERS_HOST_OVERRIDE` para `host.docker.internal` quando
o job roda num container; no runner hospedado ele não faz nada. Conferido no Docker Desktop do PC: dentro do runner `host.docker.internal:<porta
publicada>` conecta e `localhost` recusa. O `postgres:16-alpine` e o `testcontainers/ryuk` ficam no cache de imagens do Docker do PC depois da
primeira vez; o Ryuk recolhe os containers de teste no fim de cada JVM.
