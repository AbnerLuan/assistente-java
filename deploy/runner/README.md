# Runners do GitHub Actions no PC (spec 18g)

Os minutos hospedados acabaram; os jobs rodam em 4 containers Linux no Docker Desktop (labels `self-hosted,linux,pc-abner`).

- Ligar (primeira vez ou depois de apagar os volumes): `pwsh deploy/runner/registrar.ps1`. Depois disso, `docker compose up -d` em
  `deploy/runner/` basta (a configuração fica nos volumes).
- Desligar: `docker compose down` em `deploy/runner/` (os runners ficam offline; o CI só roda com o PC ligado).
  Para esquecer de vez: `docker compose down -v` e apague os runners em Settings > Actions > Runners.
- Mandar o CI para o PC: `gh variable set RUNNER_LINUX --body '["self-hosted","linux","pc-abner"]'`
- Voltar ao GitHub: `gh variable delete RUNNER_LINUX`
- Ver: `gh api repos/AbnerLuan/assistente-java/actions/runners`

Segurança: os containers montam `/var/run/docker.sock`, ou seja, quem controla um job controla o Docker do PC. Por isso o repo é
privado e o CI não deve rodar PR de fork. Os runners não são efêmeros (o workspace é reaproveitado entre jobs).
