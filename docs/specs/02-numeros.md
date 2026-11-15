# 02 — Números em Java, com a Evolution simulada

## Objetivo

Calibrar o fator de custo da migração numa fatia com **escrita e efeito externo** (a spec 01 só lia). A entrega porta
para Java 7 das 10 rotas de `/api/numeros` (specs 02 e 03 do Python), com o cliente da Evolution testado contra uma
Evolution falsa no loopback, e traz para o `nucleo/` as peças que toda rota de escrita vai usar: auditoria automática
das escritas, perfil, validação de corpo no formato do pydantic e as pragmas do SQLite iguais às do Python.

## Decisões

- **D1. Recorte** (dono, 2026-11-15, recomendação aceita). Entram `GET /api/numeros`, `POST /api/numeros`,
  `PATCH /api/numeros/{id}`, `DELETE /api/numeros/{id}`, `POST /api/numeros/{id}/sincronizar-webhook`,
  `GET /api/numeros/{id}/status` e `POST /api/numeros/{id}/desconectar`. Ficam no Python: `conectar-novo`, `/qr` e
  `/reconectar`, que dependem da máquina de conexão da spec 35.
- **D2. Evolution simulada** (dono, 2026-11-15, recomendação aceita). Os testes usam um servidor HTTP falso de verdade
  no loopback (`com.sun.net.httpserver.HttpServer` em `127.0.0.1`, porta aleatória), no estilo da `EvolutionFalsa` de
  `C:\Git\Assistente\tests\painel\test_spec03_numeros.py:49-212`. Ele simula as rotas do recorte, confere o header
  `apikey`, registra os pedidos e injeta falhas (500 com corpo que ecoa segredo, timeout, conexão recusada, JSON
  inválido, `LICENSE_REQUIRED`, 404). Não se usa `MockRestServiceServer`, porque ele não exercita timeout nem socket.
- **D3. 422 de corpo** (decidido pelo código, 2026-11-15, dentro das recomendações aceitas; corrigido no mesmo dia
  pela paridade). O painel mostra a lista de validação do FastAPI como `campo: msg`
  (`C:\Git\Assistente\frontend\src\app\shared\erro.ts:10-34`). O 422 de corpo e de caminho dos Números sai como o
  handler `erro_de_validacao` do Python (`C:\Git\Assistente\main.py:235-244`): `{"detail": [{"loc", "msg", "type"}]}`
  com só essas 3 chaves, nesta ordem, e `type`/`loc`/`msg` iguais aos do pydantic v2. Não saem `input`, `ctx` nem
  `url`, e o surrogate solto é tirado de `loc` e `msg` como `sem_surrogate`. JSON inválido sai
  `{"loc": ["body", <posição do erro>], "msg": "JSON decode error", "type": "json_invalid"}`. Os 422 de regra
  (`validar_destino` e perfil) saem como `{"detail": "<texto do Python>"}`. O 422 dos Logs (spec 01, texto fixo) não
  muda.
- **D4. SQLite igual ao Python** (decidido pelo código, 2026-11-15; fecha a pendência da spec 01). Toda conexão do
  Java liga as mesmas pragmas de `C:\Git\Assistente\db.py:72-74`: `journal_mode=WAL`, `busy_timeout=5000` e
  `foreign_keys=ON`. O pool continua com 1 conexão. Sem `foreign_keys`, a cascata na exclusão e o 409 de "número tem
  conversas" não acontecem.
- **D5. Auditoria das escritas** igual ao middleware do Python (`main.py:190-216`, `rotas.py:169-208`). Todo
  POST/PUT/PATCH/DELETE autenticado grava uma linha em `painel_auditoria` depois da resposta, com o status real
  (inclusive 422 e 500). A rota é o modelo (`/api/numeros/{id}`) e o `alvo` é `{"id": N}` só com os ids do caminho.
  Pedido sem token, ou com token inválido, não grava. Os GETs não são auditados por esse filtro. A gravação usa o
  lock da `Auditoria` (spec 01). A auditoria da leitura dos Logs continua como está.
- **D6. Perfil** vem da variável `PERFIL` (`PESSOAL` ou `ATENDIMENTO`), com as mesmas regras de
  `C:\Git\Assistente\perfil.py` que valem para o recorte. O ATENDIMENTO só opera instâncias `atend-*` e o PESSOAL nunca
  as opera. Perfil desconhecido, ou `EVOLUTION_INSTANCE` do outro perfil, derruba a subida. A trava das variáveis
  `CENTRAL_*` entra junto, porque é a mesma validação de subida.
- **D7. Segredos.** O `WEBHOOK_SECRET` com menos de 32 bytes derruba a subida (`numeros.validar_segredo`). O token do
  webhook (`base64url(HMAC-SHA256(WEBHOOK_SECRET, instancia))`, sem `=`) é só calculado: nunca vai para o banco, o
  log ou a resposta. O log da Evolution nunca leva o corpo da resposta, a `apikey` nem a URL do webhook.
- **D8. Estado em memória mínimo.** O `motivo: "sessao_encerrada"` depois de `desconectar` vem de um mapa em memória
  (instância → encerrada), limpo no `DELETE` e no `/status` que encontrar `open`. `proxima_tentativa` e `aviso`
  saem `null`, porque a máquina de reconexão fica fora.
- **D9. Tempo** pelo `Clock` injetado, como na spec 01.

## Escopo

- As 7 rotas da D1, com os mesmos modelos, limites, status e corpos do Python (`rotas.py:1637-1858`):
  - `Instancia` (`^[a-z0-9_-]{1,40}$`) e `Nome` (strip, depois 1 a 100 caracteres).
  - `NumeroIn` ignora campos extras. `NumeroUpdate` tem `extra=forbid`; seu `bot_lid` (`^[0-9]{1,30}(@lid)?$` depois
    do strip, ou `null`) passa por `normalizar_lid`.
  - `Id` vai de 1 a 2^63-1.
  - A saída do número segue `numero_saida`: `id`, `instancia`, `apelido`, `telefone`, `status`, `status_em`,
    `principal`, `ativo`, `destino_padrao`, `conversas`, `motivo`, `proxima_tentativa` e `aviso`, sem `bot_lid`. O
    POST acrescenta `webhook_sincronizado`.
- Os erros do Python, com os textos de `rotas.py`:
  - 404 "Número não encontrado".
  - 409 "Conexão já cadastrada", "Conexão sendo criada pelo painel", "O número principal não pode ser excluído",
    "O número tem conversas…", "O número ganhou conversas durante a exclusão…" e "A conexão deste número é do outro
    perfil…".
  - Os 422 de `validar_destino` e do perfil.
  - 502 `{"ok": false, "erro": "evolution_indisponivel" | "evolution_licenca" | "instancia_inexistente_na_evolution"}`,
    sem `detail`.
- O PATCH acha o número por `numero_existente`, mesmo que seja do outro perfil. As rotas que tocam a Evolution usam
  `numero_do_perfil`, que dá o 409 do outro perfil.
- Cliente da Evolution (`evolution_admin.py`):
  - Base `EVOLUTION_URL` e header `apikey: EVOLUTION_KEY`, com timeout de 15 s.
  - `LICENSE_REQUIRED` em qualquer parte do corpo vale como erro de licença antes do status. Status não 2xx e JSON
    inválido viram erro da Evolution.
  - Chamadas: `buscar`/`existe` (fetchInstances), `estado` (connectionState), `desconectar` (logout, idempotente com
    "not connected") e `excluir` (404 conta como sucesso).
- `sincronizar_webhook` (`numeros.py:98-133`):
  - `POST {EVOLUTION_URL}/webhook/set/{inst}`, com timeout de 10 s e o mesmo corpo do Python
    (`{BOT_URL_INTERNA}/webhook/evolution/{inst}/{token}`, `byEvents:false`, `base64:false` e os 3 eventos).
  - Devolve um booleano e nunca lança.
  - Não chama nada quando a instância é do outro perfil ou quando `BOT_URL_INTERNA` está vazio.
- A ordem de gravação de cada operação é a do Python:
  - **Cadastrar**: INSERT, depois o gancho `numero_criado` (só no ATENDIMENTO: `INSERT … ON CONFLICT DO NOTHING` em
    `atendimento_config`; falha só vira log) e por fim o webhook/set. Com a Evolution fora: 201 com
    `webhook_sincronizado: false`, e a linha fica.
  - **status**: chama `estado` e, se o número está conectado e ainda sem telefone, chama `buscar` (o `ownerJid` vira
    telefone ou LID). O status é mapeado (`open`→`conectado`, `connecting`→`conectando`, `close`→`desconectado`; fora
    do mapa não grava) e gravado com a regra de `db.atualizar_status_numero` (`db.py:157-168`).
  - **desconectar**: Evolution primeiro, depois a memória, depois o banco. Com a Evolution fora: 502, e nada é gravado.
  - **excluir**: Evolution primeiro, depois `DELETE FROM numero`. Se a FK de `conversa` recusar, sai 409, e a
    exclusão na Evolution não é desfeita, como no Python.
- `validar_destino` (`rotas.py:1345-1368`) por perfil. No PESSOAL os tipos são de `agente` e `servico`. No
  ATENDIMENTO o único tipo é `MODULO`, com os nomes de `modulos.REGISTRADOS` do perfil.
- `nucleo/`:
  - Filtro de auditoria das escritas (D5).
  - `Perfil` (D6).
  - Validação de corpo com 422 no formato do pydantic (D3).
  - As pragmas do SQLite (D4).
  - A função `numeros` (níveis `ver` e `editar`, nos dois perfis) no catálogo de `Permissoes`.
- `scripts/paridade/`: o mesmo SQLite sintético e a mesma Evolution falsa servem ao Python e ao Java, para comparar
  as 7 rotas.
- `docs/poc-medicao.md`: uma seção da fatia 02, com tempo, tokens, testes portados e novos, linhas Java/Python e o
  fator observado contra o 2–3× projetado.

## Fora do escopo

- `conectar-novo`, `/qr`, `/reconectar`, `iniciar_conexao` e as janelas e o lock por instância da spec 35.
- O receptor do webhook (`/webhook/evolution/...`), `sincronizar_todos` na subida, a verificação periódica, a
  reconexão automática, o ping do healthchecks (`HC_NUMEROS_URL`) e o reconhecimento de autor do bot.
- A criação do número principal a partir da `EVOLUTION_INSTANCE` (bootstrap de `db.py:179-200`): o Python continua
  fazendo. O Java só lê a coluna `principal`.
- A máscara dos tokens dos números no registro de logs (`registro_logs.py`).
- Qualquer mudança de schema ou no repo Python. Login e as demais rotas do painel.

## Arquivos e interfaces

- `src/main/resources/application.properties`, com novas chaves sem padrão onde o Python exige a variável:
  - `assistente.perfil=${PERFIL:PESSOAL}` (ausente vale PESSOAL; vazio ou em branco derruba a subida, como `perfil.ler`)
  - `assistente.evolution-url=${EVOLUTION_URL}`
  - `assistente.evolution-key=${EVOLUTION_KEY}`
  - `assistente.evolution-instance=${EVOLUTION_INSTANCE:}`
  - `assistente.webhook-secret=${WEBHOOK_SECRET}`
  - `assistente.bot-url-interna-url=${BOT_URL_INTERNA:}`
  - As pragmas da D4 vão na URL ou nas propriedades do sqlite-jdbc.
- `src/test/resources/application-test.yml` e `application.properties` de teste: as URLs no loopback
  (`127.0.0.1:1`; cada teste sobrescreve com a porta da Evolution falsa) e segredos sintéticos. O `SemRedeTest` pega
  toda chave `*-url` nova.
- `nucleo/`, a critério do implementador: `Perfil`, `AuditoriaDeEscritas` (filtro), validação/422 pydantic e as
  pragmas.
- `numeros/`: controller, consulta/gravação (`JdbcClient`), `ClienteEvolution` (`RestClient` ou `HttpClient` com os
  timeouts da Evolution), webhook/token e o estado em memória (D8).
- Testes em `src/test/java/.../numeros/` (com a `EvolutionFalsa` no pacote de teste) e `.../nucleo/`, com o nome do
  CA no método (`ca02_N_...`).
- Tabelas, só lidas ou escritas, sem migração: `numero`, `conversa` (contagem e FK), `agente` e `servico` (destino),
  `atendimento_config`, `painel_auditoria`, `painel_permissao` e as tabelas filhas por cascata.

## Critérios de aceite

- **CA02.1 Permissão e token.**
  - As 7 rotas exigem o token da spec 01 e a função `numeros`: os GETs (lista e `/status`) com `ver`, as escritas com
    `editar`.
  - Usuário com só `ver` recebe 403 `{"detail": "numeros"}` nas escritas. O dono passa.
  - A função vale nos dois perfis.
- **CA02.2 Listar.** `GET /api/numeros` devolve os números por `principal DESC, id`, com os campos de `numero_saida`,
  `conversas` contando as conversas do número e `bot_lid` ausente.
- **CA02.3 Cadastrar.**
  - `POST /api/numeros` válido grava com status `desconhecido` e `status_em` nulo, chama o webhook/set com o corpo e
    o token HMAC do Python e responde 201 com `webhook_sincronizado: true`.
  - Com a Evolution fora, ou com `BOT_URL_INTERNA` vazio: 201 com `false`, e a linha gravada.
  - `principal` e `ativo` no corpo são ignorados.
  - Instância duplicada dá 409 "Conexão já cadastrada".
  - No ATENDIMENTO, o gancho cria a linha de `atendimento_config`; com falha nele, a resposta continua 201.
- **CA02.4 Validação (D3).**
  - `instancia` fora do regex ou com mais de 40 caracteres, `apelido` vazio depois do strip ou com mais de 100,
    campo extra no PATCH, `apelido`/`ativo` nulos no PATCH, `bot_lid` inválido e `id` 0 ou acima de 2^63-1 dão 422.
  - O corpo é a lista do handler do Python (D3: só `loc`, `msg` e `type`), com os valores iguais aos do Python, conferidos contra o FastAPI na
    paridade.
- **CA02.5 Perfil (D6).**
  - No ATENDIMENTO, cadastrar instância sem `atend-` dá 422 com o texto do Python. No PESSOAL, cadastrar `atend-*`
    dá 422 com o outro texto.
  - Operar (sincronizar, status, desconectar, excluir) número do outro perfil dá 409, sem chamar a Evolution.
  - Perfil desconhecido, `EVOLUTION_INSTANCE` do outro perfil ou `CENTRAL_*` no ATENDIMENTO impedem a subida.
- **CA02.6 Destino.** `destino_padrao` passa por `validar_destino` no cadastro e no PATCH:
  - Tipo desconhecido, id ausente ou indevido, módulo desconhecido e alvo inexistente dão 422 com os textos do Python.
  - Alvo inativo dá 409.
  - `destino_padrao: null` no PATCH limpa as 3 colunas.
- **CA02.7 Atualizar.**
  - O PATCH muda só os campos enviados. `ativo` vira 0/1 e `bot_lid` é normalizado com `@lid`.
  - Número inexistente dá 404. Número do outro perfil é encontrado e atualizado (`numero_existente`).
- **CA02.8 Sincronizar webhook.**
  - Devolve 200 `{"ok": true}` com o webhook/set feito.
  - Com a Evolution fora (timeout de 10 s, recusa, 500): 502 `{"ok": false, "erro": "evolution_indisponivel"}`.
  - Repetir é idempotente (mesmo corpo).
- **CA02.9 Status.**
  - Mapeia o estado da Evolution e grava com a regra do `atualizar_status_numero`: `status_em` só muda ao cruzar
    conectado/não conectado ou se era nulo, e o telefone só entra por coalesce, vindo do `ownerJid` quando o número
    está conectado e ainda sem telefone.
  - Estado fora do mapa não grava.
  - Os erros dão 502 com o código. Instância ausente na Evolution dá 502 `instancia_inexistente_na_evolution`.
- **CA02.10 Desconectar.**
  - Faz logout na Evolution, depois grava `desconectado` e responde o número com `motivo: "sessao_encerrada"`.
  - "not connected" conta como sucesso.
  - Com a Evolution fora: 502, e nada é gravado.
- **CA02.11 Excluir.**
  - O principal dá 409. Número com conversa, mesmo inativa, dá 409.
  - Sem conversa: exclui na Evolution (404 conta como sucesso) e no banco, com as filhas saindo por cascata (D4), e
    responde `{"ok": true}`.
  - Conversa criada entre a checagem e o DELETE dá o 409 "ganhou conversas".
  - Com a Evolution fora: 502, e o número fica.
- **CA02.12 Evolution.**
  - Todo pedido leva `apikey`, com timeout de 15 s (10 s no webhook).
  - `LICENSE_REQUIRED` no corpo dá `evolution_licenca`, mesmo com status 2xx. JSON inválido e status inesperado dão
    `evolution_indisponivel`.
  - Nenhum pedido vai para rota fora do recorte (`/message/*`, `/chat/*`) nem para outro host.
- **CA02.13 Auditoria das escritas (D5).**
  - Cada POST/PATCH/DELETE autenticado grava uma linha com o método, a rota-modelo, `alvo` `{"id": N}` (ou nulo no
    POST da lista) e o status real, inclusive 409, 422, 502 e 500.
  - Sem token ou com token inválido: nenhuma linha.
  - GETs, inclusive `/status`, não gravam.
  - Escritas simultâneas gravam uma linha cada, sem `table is locked`.
- **CA02.14 Segredos (D7).**
  - `WEBHOOK_SECRET` curto ou ausente impede a subida.
  - O token do webhook, a `apikey`, o `WEBHOOK_SECRET` e o corpo de erro da Evolution (mesmo um 500 que ecoa QR ou
    hash) não aparecem no log capturado, no banco nem nas respostas.
- **CA02.15 SQLite (D4).** A conexão do Java tem `foreign_keys=1`, `journal_mode=wal` (em banco de arquivo) e
  `busy_timeout=5000`, conferidos por `PRAGMA` no teste.
- **CA02.16 Contrato.** Os caminhos, os métodos, os parâmetros e os esquemas de corpo das 7 rotas são exatamente os de
  `docs/contrato/openapi-python-{atendimento,pessoal}.json`. O teste lê o JSON.

## Testes exigidos

- Integração por MockMvc (`TesteDeIntegracao`), com o SQLite temporário da spec 01, o `Clock` fixo e a
  `EvolutionFalsa` no loopback, por CA:
  - CA02.1 a CA02.11 e CA02.13.
  - CA02.5 com os dois perfis: contexto por perfil ou propriedade sobrescrita.
  - CA02.15 consultando `PRAGMA`, inclusive num banco de arquivo temporário.
- Unitários:
  - CA02.12 no `ClienteEvolution` contra a `EvolutionFalsa`: timeout com atraso, recusa e cada falha da D2.
  - O token HMAC, comparado com o valor que o Python dá para entradas sintéticas.
  - A subida que falha (CA02.5 e CA02.14) com `ApplicationContextRunner`.
- CA02.14 com o log capturado (`OutputCaptureExtension`), procurando os valores sintéticos dos segredos e do QR/hash.
- CA02.16 lendo o OpenAPI, como `ContratoDeLogsTest`.
- Portados um a um, com a medição contando quantos:
  - Os 26 de `C:\Git\Assistente\tests\webhook\test_spec02_canal.py` (~1480-1800).
  - De `C:\Git\Assistente\tests\painel\test_spec03_numeros.py`, os de status, desconectar, delete, 502/404/422/401 e
    segredo fora do log (~35–40 funções).
- Quebra:
  - Unicode e emoji no `apelido` (o limite conta pontos de código).
  - `instancia` com maiúsculas ou espaço.
  - `id` no maior INTEGER.
  - 20 PATCH simultâneos (uma linha de auditoria cada).
  - A Evolution devolvendo 200 com corpo vazio.
  - O DELETE com a FK recusando depois do sucesso na Evolution.
- Dado sempre sintético: instâncias `teste`/`atend-teste`, chave `chave-evolution-falsa` e JIDs
  `5500000000001@s.whatsapp.net`. Nenhuma rede além do loopback.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, com os totais.
- Paridade local com um **SQLite sintético** (nunca o real) e a Evolution falsa servindo os dois:
  - Subir o Python e o Java com o mesmo `MEMORIA_DB`, a mesma `EVOLUTION_URL` (a falsa), o mesmo `WEBHOOK_SECRET`
    sintético e o mesmo `PERFIL`, nos dois perfis.
  - Rodar a mesma sequência nas 7 rotas: listar, cadastrar, PATCH, sincronizar, status, desconectar e excluir, além
    dos 404/409/422/502.
  - Comparar status e corpo, que devem bater exceto pela ordem das chaves, e os pedidos que a Evolution falsa
    recebeu, com o mesmo corpo do webhook/set e o mesmo token.
- `docs/poc-medicao.md` com a seção da fatia 02 e o fator observado.

## Adendo: pendências do revisor (2026-11-15)

Fecha as duas pendências que a revisão da spec 02 deixou (dono aceitou as recomendações em 2026-11-15). Mesmo escopo de
rotas; nada do "Fora do escopo" entra.

- **D10. Corpo antes do token** (achado 2). Como o FastAPI (`fastapi/routing.py:430-470` do `.venv` do Python), o corpo
  das rotas de escrita dos Números é lido e validado como JSON **antes** das dependências (token e permissão), com a
  mesma regra de `Content-Type` (`strict_content_type`, ligado por padrão): só vale como JSON com `Content-Type`
  `application/json` ou `*+json`; sem `Content-Type` ou com outro tipo, o corpo não é JSON e cai na validação do modelo.
  A auditoria (D5) segue o status final; pedido sem token continua sem linha de auditoria.
- **D11. Resposta que trava** (achado 4). Resposta da Evolution que manda status e headers e para no meio do corpo
  respeita o mesmo timeout por leitura (15 s no cliente, 10 s no webhook/set) e dá o erro de Evolution indisponível,
  sem nova tentativa.

- **CA02.17** (D10) Dado um POST ou PATCH dos Números, quando o corpo é JSON inválido, então a resposta é o 422
  `json_invalid` do Python mesmo sem token (o Python não chega ao 401) e mesmo com usuário só `ver` (não chega ao 403);
  com token válido a linha de auditoria leva 422; sem token, nenhuma linha. Com `Content-Type` ausente ou não JSON e
  corpo JSON válido, a resposta é a do Python (status e corpo conferidos no código do FastAPI e na paridade).
- **CA02.18** (D11) Dado que a Evolution responde status e headers e não termina o corpo, quando o painel chama
  `/status` (ou o cadastro dispara o webhook/set), então a resposta sai em ~15 s com 502 `evolution_indisponivel` (ou
  201 com `webhook_sincronizado: false` em ~10 s), com exatamente 1 pedido recebido pela Evolution.

Testes: integração com MockMvc e a `EvolutionFalsa` (modo "headers e silêncio"); a paridade ganha os casos do CA02.17.
