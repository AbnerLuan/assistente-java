# Inventário do que ainda depende do repo Python

Levantado na spec 20 (2026-11-23), na `main` em `31bffbb`. Decisão do dono: o repo Java é dono de tudo e o repo
Python (`AbnerLuan/assistente`, local `C:\Git\pessoal\assistente-py`) é esquecido. Coluna **Destino**: a spec que
resolve ou "fica", com o motivo.

## Situação depois da spec 20

Nenhum teste Java e nada em `src/main` lê o repo Python ou a extração do commit `2615734` em tempo de execução. A
suíte Maven e os testes Python deste repo passam sem o repo Python na máquina. O que ainda depende dele de verdade
é o **build da imagem** (painel e guias) e a **origem** de arquivos congelados.

## Produção e build

| Item | Hoje | Dono passa a ser | Destino |
|---|---|---|---|
| Painel Angular | `deploy/painel-ref` (SHA de `2615734`) + secret `PYTHON_REPO_KEY`: o job `imagem`/`publicar` faz checkout esparso de `frontend/` do repo Python e o `Dockerfile` roda `npm ci` e `ng build` | este repo (`painel/` ou `frontend/`) | **RESOLVIDO na 20b**: painel em `frontend/` (byte a byte de `2615734`), job `painel` na esteira, imagem sem o repo Python |
| Guias servidos pela API (`guia.md`, `guia-atendimento.md`, `contrato-gateway-empresa.md`) | vêm de `docs/` do repo Python no mesmo checkout e vão para `/app/docs` | este repo | **RESOLVIDO na 20b**: em `docs/guias/`, copiados para `/app/docs` pelo `Dockerfile` |
| `deploy/ci/painel-stub` | painel sintético usado nos PRs sem a chave | este repo | **RESOLVIDO na 20b**: removido (com o `deploy/painel-ref`) |
| Secret `PYTHON_REPO_KEY` e job `chave` | condição para publicar | — | **RESOLVIDO na 20b**: removidos do workflow (apagar o secret no GitHub é do dono, depois do merge) |
| Schema do banco (versão 17) | criado pelas migrações do Python; o Java só confere (`ConferenciaDoSchema`, `SCHEMA_ESPERADO=17` em `deploy/vps/comum.sh`) | este repo | **fica** até a fundação multi-cliente (Flyway, PostgreSQL); mudança antes disso só por spec |
| `src/test/resources/banco/schema.sql` (era `schema-python.sql`) | cópia estática do schema 17, sem gerador; usado por `TesteBase`, `BancoDeTesteTest`, `ConferenciaDoSchemaTest` e pela prova da imagem (`deploy.yml`, job `publicar`) | este repo (desde a spec 20 o guarda não o protege mais) | **RESOLVIDO na 20c**: renomeado para `schema.sql` (cabeçalho sem a ordem de regenerar do Python); **fundação**: substituído pelas migrações Flyway |
| `deploy/vps/trocar.sh` (volta para a pilha Python em `/opt/assistente` na VPS) | rollback da troca do PESSOAL | — | **RESOLVIDO na 20c**: removido, junto com o marcador `.trocado` e o modo "antes da troca" do deploy; o rollback é só o da imagem (`:anterior`) |
| `deploy/vps/referencia/{Caddyfile.python,docker-compose.python.yml}` | cópias da infra do Python, conferidas por SHA em `deploy/tests/test_caddy.py` e `test_compose.py` | — | **RESOLVIDO na 20c**: removidas, com os testes de igualdade |
| `deploy/homologacao/` (`preparar.py`, `entrada.sh`, `override-python.yml`) | ensaio da troca Python → Java numa VPS falsa; constrói o Python da extração `2615734` | — | **RESOLVIDO na 20c**: `deploy/homologacao/` inteiro removido (a rede do deploy é a prova da imagem no `publicar` e o rollback); homologação só do Java, se fizer falta, é spec nova |
| Transcritor (`transcritor/`, faster-whisper) | serviço Python próprio deste repo, imagem própria | este repo | **fica** em Python (decisão do dono, 2026-11-23): serviço isolado atrás de HTTP, ecossistema do Whisper é Python |
| `scripts/ci_conferir.py` | cópia do script do Python (o teste de SHA CA18.64 saiu na spec 20) | este repo | **fica**, já é deste repo |

## Testes e dados de teste

| Item | Hoje | Destino |
|---|---|---|
| `scripts/paridade/**` | sobe Python e Java e compara | **apagado na spec 20** |
| Geradores `src/test/resources/python/*.py`, `passe/gerar_jiter_casos.py` | precisavam do repo Python | **apagados na spec 20** |
| Fixtures e oráculos gerados do Python (`catalogo-python.json`, `central/*-python*.json`, `atendimento/oraculo-*.json`, `painel/oraculo-18b.json`, `passe/jiter-casos.json`, `indicadores/*`) | dado de teste congelado, lido pelos testes | **fica** como dado de teste; nomes e o que protegem entram na auditoria (21) e nas specs 23+ |
| `docs/contrato/openapi-{pessoal,atendimento}.json` | exportados do FastAPI; desde a spec 20 são o contrato do Java (`ContratoDasRotas*Test`) | **fica**, dono este repo |
| `docs/contrato/integracao-openapi.json` | contrato Central ↔ Assistente, SHA conferido em `CentralContratoTest` e `CentralContrato11cTest` | **fica**: o dono é a Central (spec 09 dela) |
| Testes que conferiam a migração (`CentralTravas11cTest`, `Paridade*Test`, métodos de script nas classes de trava) | liam `CLAUDE.md` e os scripts de paridade | **removidos na spec 20** |
| Comentários `py:...`, "como no Python" e classes com Python no nome | só texto e nomes | auditoria (21) e specs 23+ |

## Configuração do Claude Code

| Item | Destino |
|---|---|
| `.claude/guarda.json`: proteção do `schema-python.sql` | **removida na spec 20** (`memoria.db*` continua protegido) |
| `.claude/papeis/qa.md`: "casos a portar do `assistente-py\tests`" | **removido na spec 20** |
