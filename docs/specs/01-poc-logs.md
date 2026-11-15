# Spec 01: Prova de conceito: leitura dos Logs em Java

## Objetivo

Medir o custo real da migração do backend para Java antes de decidir o resto. A entrega porta para Spring Boot a
**leitura dos logs** do painel (`GET /api/logs` e `GET /api/logs/origens`, spec 30 do Python), com a mesma
autenticação, a mesma permissão, a mesma auditoria e o mesmo JSON, lendo o mesmo SQLite. No fim, um relatório diz
quanto tempo e quantos testes custou e o que isso projeta para o backend inteiro.

## Decisões

- **D1. Recorte** (recomendação, dono delegou em 2026-11-15). Só a leitura: as duas rotas, a checagem do token, a
  checagem da função `logs` e a auditoria da leitura. A gravação dos logs (o handler da fila, o teto diário, a
  máscara de segredos e o expurgo) continua no Python. É o recorte que exercita as peças de toda rota do painel
  (token, permissão, SQL e escrita na auditoria) sem tocar nas garantias de mensagem.
- **D2. Mesmo banco e mesmo schema.** Lê e grava o SQLite do Python (`MEMORIA_DB`). Os testes criam um SQLite
  temporário a partir de `src/test/resources/banco/schema-python.sql`, que foi gerado pelas migrações do Python
  (versão 17) e não se edita à mão. O Java não cria nem altera tabela.
- **D3. Contrato idêntico.** Mesmos nomes de parâmetro, padrões, limites, status e corpo. Erro sai como o FastAPI:
  `{"detail": "<texto>"}` (401 e 403), e o 401 leva `WWW-Authenticate: Bearer`. Para 422, basta o status com um
  corpo `{"detail": ...}`: o painel só lê o status.
- **D4. Token** igual ao `checar_token` do Python: `Authorization: Bearer <jwt>` HS256 com `JWT_SECRET`, com `exp`
  e `sub` obrigatórios. `sub = "admin"` é o dono. `sub = "u:<id>"` (regex `u:([1-9][0-9]{0,17})`) exige a claim
  `v` inteira (booleano não vale), igual a `painel_usuario.versao_sessao`, com o usuário existente e ativo.
  Qualquer outro caso: 401 "Token inválido ou expirado". Sem o header ou com um esquema diferente de Bearer: 401
  "Token ausente: faça login em /api/auth/login".
- **D5. Permissão** igual ao `conferir_permissao` para a função `logs`, nível `ver`: o dono pode tudo; o usuário
  precisa da permissão em `painel_permissao`, lida do banco a cada pedido. Sem ela: 403 com o mesmo texto do
  Python.
- **D6. Auditoria** igual à D8 da spec 30 do Python: a leitura feita por um usuário ou pelo dono grava uma linha
  em `painel_auditoria` (`GET`, `/api/logs`, o alvo com os filtros usados, sem o texto da busca nem a origem,
  status 200). Com `auto=1`, a linha só é dispensada se já houver qualquer leitura de logs desse usuário (o dono
  é `usuario_id` nulo) nos últimos 15 min. Falha ao gravar a auditoria não muda a resposta e vai para o log.
- **D7. Tempo** por um `java.time.Clock` injetado. Os testes fixam o relógio.
- **D8. Sem nada de produção:** sem CI, sem Dockerfile e sem deploy nesta entrega.

## Escopo

- `GET /api/logs` com `nivel` (`INFO`|`WARNING`|`ERROR`, padrão `INFO`, é o mínimo), `origem` (até 200, padrão
  `^[A-Za-z0-9_.\-]+$`, prefixo do logger), `busca` (até 200, na mensagem ou no traceback, com `%`, `_` e `\`
  escapados), `desde` e `ate` (ISO, até 40; `ate` só com a data vale o dia inteiro; data inválida é 422),
  `antes_de` (inteiro de 1 ao maior INTEGER do SQLite), `limite` (1 a 500, padrão 200) e `auto` (booleano).
  Resposta: `{"itens": [{id, criado_em, nivel, origem, mensagem, traceback}], "proximo": <id ou null>}`, os mais
  novos primeiro, com a mesma estratégia de consulta do Python (limites de id pelo período e uma consulta por
  nível quando o mínimo não é INFO).
- `GET /api/logs/origens`: `{"itens": [...]}`, as origens distintas dos últimos 7 dias (`DIAS_RETENCAO`), em
  ordem, até 500.
- Filtro do token, checagem da permissão, auditoria e respostas de erro no formato do FastAPI.
- `docs/poc-medicao.md`: tempo gasto por etapa, número de testes portados e a projeção para o backend inteiro.

## Fora do escopo

- Gravação dos logs, expurgo, máscara de segredos e teto diário.
- Login (`/api/auth/login`), renovação do token e as demais rotas.
- Rate limit, `checar_configuracao`, passe do master e separação dos perfis (não muda nada para estas rotas).
- Servir o painel, CI, Docker, deploy e remoto no GitHub.
- Mudar o repo Python.

## Arquivos e interfaces

- `pom.xml` (já com `sqlite-jdbc`), `src/main/resources/application.properties` (`MEMORIA_DB`, `JWT_SECRET`).
- `src/main/java/br/com/confirmia/assistente/` em pacotes por módulo: `nucleo/` (token, permissão, auditoria,
  erros, relógio) e `logs/` (controller e consulta). Os nomes das classes ficam a critério do implementador.
- Testes em `src/test/java/...`, com o nome do CA no método (`ca01_3_...`).

## Critérios de aceite

- **CA01.1** Token: sem o header, ou com um esquema diferente de Bearer, dá 401 "Token ausente...". Dá 401 "Token
  inválido ou expirado" com o `WWW-Authenticate: Bearer` para: assinatura errada, `alg` diferente de HS256
  (inclusive `none`), `exp` vencido, `exp` ou `sub` ausentes, `sub` fora do padrão, `v` ausente, booleana ou
  diferente de `versao_sessao`, e usuário inexistente ou inativo. `sub = "admin"` passa.
- **CA01.2** Permissão: o dono passa. O usuário com `logs`/`ver` passa. O usuário sem ela recebe 403 com o texto
  do Python, nas duas rotas.
- **CA01.3** Filtros e paginação de `/api/logs` com os mesmos resultados do Python: nível mínimo (WARNING traz
  WARNING, ERROR e CRITICAL), prefixo de origem, busca na mensagem ou no traceback com curingas escapados,
  `desde`/`ate` (com e sem hora), `antes_de`, `limite` e `proximo` (null na última página). Período sem registros
  dá itens vazios.
- **CA01.4** Validação: `nivel` fora da lista, `origem` com caractere fora do padrão ou acima de 200, `busca`
  acima de 200, `limite` 0 ou 501, `antes_de` 0 e data inválida dão 422, sem tocar o banco.
- **CA01.5** Auditoria (D6): uma linha por leitura manual, com o alvo sem o texto da busca nem a origem; `auto=1`
  sem leitura recente grava com `"auto": 1`, e com leitura recente (até 15 min) não grava. A janela é por usuário
  (o dono é nulo). Falha ao gravar a auditoria ainda responde 200.
- **CA01.6** `/api/logs/origens`: distintas, em ordem, só dos últimos 7 dias, até 500.
- **CA01.7** Contrato: os parâmetros de `/api/logs` e `/api/logs/origens` aceitos pelo Java são exatamente os de
  `docs/contrato/openapi-python-atendimento.json`, com os mesmos limites. O teste lê o JSON.
- **CA01.8** Testes sem rede e sem banco real: SQLite temporário por teste, criado do `schema-python.sql`.

## Testes exigidos

- MockMvc (`@SpringBootTest` + `@AutoConfigureMockMvc`) com SQLite temporário, tokens assinados no teste e o
  `Clock` fixo.
- Os casos de `C:\Git\Assistente\tests\painel\test_spec30_logs.py` que cabem no recorte, portados um a um (a
  medição conta quantos).
- Quebra: unicode e `\x00` na busca, `%` e `_` literais, 500 registros com o mesmo `criado_em`, token com `v: true`,
  `antes_de` no maior INTEGER do SQLite.

## Verificação ponta a ponta

- `./mvnw.cmd -q -B test` verde.
- Local, com um **SQLite sintético** (nunca o real): subir o Java com `MEMORIA_DB` apontando para uma cópia de
  banco de smoke, e o Python no mesmo banco, então comparar as respostas de `/api/logs` com os mesmos filtros e o
  mesmo token. Elas devem bater, exceto pela ordem das chaves.
- `docs/poc-medicao.md` preenchido.
