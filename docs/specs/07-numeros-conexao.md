# 07 — Números: conectar novo, QR, reconectar e a estabilidade da conexão (spec 35)

## Objetivo

Portar para Java as 3 rotas de Números que a spec 02 deixou no Python (`POST /api/numeros/conectar-novo`,
`GET /api/numeros/{id}/qr` e `POST /api/numeros/{id}/reconectar`) junto com a máquina de conexão das specs 35, 35b e
35c do Python. A máquina inclui o `connect` com lock e janelas, o QR só em memória, o `connection.update` com último
ativo, motivo da queda e conflito 440, a sessão perdida, a reconexão automática, o pareamento duplicado e a
verificação periódica com o healthchecks. Com isso, `/api/numeros` fica completo no Java e `motivo`,
`proxima_tentativa` e `aviso` deixam de sair sempre `null`. Nada desta fatia envia mensagem no WhatsApp nem chama
LLM: toda a conversa externa é com as rotas administrativas da Evolution e com o ping do healthchecks, sempre
simulados no loopback nos testes.

## Decisões

- **D1. Recorte** (recomendação, regra de autonomia, 2026-11-20). Entram:
  - `C:\Git\Assistente\numeros.py`:
    - `sincronizar_todos` (`:136-149`);
    - `_motivo_da_queda`, `atualizar_status`, `guardar_qr`, `_qr_sem_pareamento` e `_marcar_sessao_perdida`
      (`:152-234`);
    - o estado em memória e `iniciar_conexao` (`:259-399`);
    - criação e pareamento: `qr_saida`, `_marcar_conectado`, `_mesmo_token`, `_desfazer_criacao`,
      `_apagar_numero_criado`, `conectar_novo`, `qr_do_numero` e `reconectar` (`:402-576`);
    - os efeitos em memória de `consultar_status`, `desconectar` e `excluir` (`:579-619`), cujas rotas já
      existem;
    - a verificação periódica: `_reconectar_sozinho`, `_verificar_pareamento_duplicado`, `situacao`,
      `verificar_numeros`, `_pingar` e `verificar_periodicamente` (`:622-818`).
  - `C:\Git\Assistente\evolution_admin.py`: `_qr_de`, `qr_do_evento`, `token_de`, `criar`, `instancias` e `qr`
    (`:20-21`, `:70-91`, `:123-193`), mais a exceção `InstanciaJaExiste`.
  - `C:\Git\Assistente\rotas.py`:
    - `numero_saida` com `situacao` (`:1685-1692`);
    - o 409 `Conexão sendo criada pelo painel` no `POST /api/numeros` (`:1741-1743`), que a spec 02 listou mas o
      Java não tem;
    - as rotas `conectar-novo` (`:1791-1804`), `/qr` (`:1807-1813`) e `/reconectar` (`:1835-1841`).
  - `C:\Git\Assistente\roteamento.py:361-363`: `qrcode.updated` vai para `guardar_qr`. A D5 da spec 03 fica revogada.

  Somam **~617 linhas** de Python (não vazias, sem comentário e sem docstring). Tirando o que a spec 02 já portou
  (`buscar`, `existe`, `estado`, `consultar_status`, `desconectar` e `excluir`, ~50 linhas), sobram **~570 novas**.
  O roteiro previa ~350 porque não contava a verificação periódica (~165 linhas), e ela entra porque a "reconexão"
  do recorte é feita por ela (D3 da 35).
- **D2. O que vai para outra spec.** Conferido função por função: nada do recorte envia mensagem no WhatsApp (spec
  08) nem chama LLM (spec 10). Saem do recorte:
  - `evolution_admin.listar_grupos`/`_grupos_de` (`:233-272`): servem só a `GET /api/atendimento/numeros/{id}/grupos`
    e vão para a **spec 14**;
  - o detector de laço da VPS (`deploy/monitorar.sh`, CA35.6, que reinicia o container da Evolution) é infra e vai
    para a **spec 18**;
  - a tag do topo no ATENDIMENTO (CA35b.5 e CA35b.6): o `/api/status` já foi portado na **spec 05**, e a tela não
    muda;
  - o expurgo diário de `webhook_evento` e `mensagem_enviada` (pendência da spec 03) continua pendente e não entra
    aqui: não é tarefa de Números;
  - o aviso por WhatsApp quando um número cai não existe no Python (fora do escopo da 35) e não é criado.
- **D3. Estado da conexão numa peça só** (`numeros/conexao/EstadoDasConexoes`). Ela guarda tudo o que o Python
  mantém em dicionários de módulo (`numeros.py:276-286`, `:411-413` e `:633`): último `connect`, último ativo, QR
  atual, motivo da queda, reconexão (`n`, `devido`, `respondidas`, `proxima`), marcas de 440, último log de conflito,
  avisos de duplicado, origem do `connect`, sessão perdida já logada, pareamentos, instâncias em criação e ciclos
  sem resposta.
  - Substitui a `SessoesEncerradas` da spec 02: a marca de sessão encerrada passa a ser o motivo `401`/`loggedout`
    guardado, como `sessao_encerrada()` (`:344-346`).
  - Começa vazia a cada subida e nunca vai para o banco (garantia 2).
  - O Python é de uma thread só, então cada função sem `await` é atômica. No Java, cada operação que o Python faz sem
    `await` vira uma seção crítica (monitor da peça), curta e nunca segurando chamada HTTP nem conexão do banco.
  - `reiniciar` e `esquecer(numero)` seguem `reiniciar_estado` (`:289-294`) e `_esquecer` (`:297-303`), inclusive no
    que cada um **não** limpa: `_esquecer` não tira `_pareamentos` (quem tira é `excluir`, `:616`) e
    `reiniciar_estado` não zera `_pareamentos`, `_criando` nem `_ciclos_sem_resposta`. Os testes chamam `reiniciar`
    entre casos, como a fixture `estado_dos_numeros_zerado`.
- **D4. O `connect` só sai por um lugar** (`iniciar_conexao`, D1 da 35). Há um lock justo por instância (`ReentrantLock(true)` num
  mapa), segurado durante a chamada à Evolution, como o `asyncio.Lock` do Python. Só `iniciar_conexao` chama `GET
  /instance/connect`. As regras, na ordem de `numeros.py:360-399`, são:
  - instância do outro perfil lança antes do lock;
  - origem `painel`, quando o motivo não é `automática`, e o pareamento (`iniciar`/`manter`) limpam o motivo da queda
    e a reconexão dentro do lock;
  - consulta o estado se o chamador não passou;
  - `open` devolve `open`; estado diferente de `close` devolve `connecting` com o QR vigente;
  - `close` com `connect` há menos de 60 s, ou atividade há menos de 30 s, devolve `close` com o QR vigente;
  - senão, marca o `connect` **antes** da chamada (a falha também conta) e chama.

  O resultado do `connect` automático com QR é sessão perdida (35c D1).
- **D5. Relógio monotônico injetável** (`nucleo/Monotonico`, em nanossegundos, como `relogio.monotonico()`). Em
  produção é `System.nanoTime()`. Nos testes, um `MonotonicoDeTeste` anda junto com o `RelogioDeTeste.avancar` e
  nunca volta, como o `RelogioFixo` (`tests/conftest.py:509-544`). As comparações são as do Python, sinal por sinal:
  `< 60 s`, `< 30 s`, `> 300 s` do prazo do pareamento, `> 60 s` do QR em memória, `<= 300 s` da janela de 440 e
  `>= 1800 s` do log de conflito. Com inteiros de nanossegundo, as bordas ficam exatas. A hora do calendário
  (`expira_em`, `proxima_tentativa`, `status_em`, o `desde HH:MM`) continua vindo do `Clock`.
- **D6. Criação serializada.** O Python checa `_criando` e o banco e marca `_criando` sem `await` no meio
  (`numeros.py:481-483`). O `POST /api/numeros` faz a checagem do banco, a de `_criando` e o `INSERT` também sem
  `await` (`rotas.py:1739-1752`). No Java, essas duas seções usam o mesmo monitor (`EstadoDasConexoes.criacao`).
  Assim, `POST /api/numeros` e `conectar-novo` simultâneos dão os mesmos resultados possíveis do Python: o POST ganha
  e o conectar-novo dá 409 sem tocar a Evolution, ou o conectar-novo ganha e o POST dá 409 `Conexão sendo criada
  pelo painel`. Nunca ocorre a criação na Evolution desfeita por `UNIQUE`. `_criando` sai num `finally`.
- **D7. Token da criação.** São 32 bytes do `SecureRandom` em base64url sem `=` (43 caracteres), como
  `secrets.token_urlsafe(32)` (`numeros.py:485`). Cada criação gera um token novo. Ele vai só no corpo do
  `POST /instance/create`, nunca em log, banco ou resposta (garantia 5). `_mesmo_token` compara os bytes UTF-8 em
  tempo constante (`MessageDigest.isEqual`).
  - `token_de` aceita `token`, `hash` texto e `hash.apikey` (`evolution_admin.py:123-133`).
  - `_desfazer_criacao` só exclui com o token igual, a instância listada e não pareada (`connectionStatus` diferente
    de `open` e sem `ownerJid`).
  - Na dúvida não exclui, e cada motivo vai para o log com o texto de `numeros.py:438-463`.
- **D8. A marca de sessão encerrada segue o Python, não a D8 da spec 02.** A spec 02 limpava a marca no `/status`
  que encontrava `open`. O Python não faz isso: `consultar_status` só tira o pareamento (`numeros.py:593-594`), e a
  marca só sai com `connection.update` `open`, com as ações do painel (`/qr`, `/reconectar`, `conectar-novo`, via
  `pareamento`) e com a exclusão. Como `situacao` só mostra o motivo fora do `conectado`, a diferença aparece quando
  o número volta a cair. Vale o Python (garantia 1).
  - `desconectar` passa a fazer o que `numeros.py:599-607` faz: tira pareamento e reconexão, grava o motivo 401 e
    apaga o QR.
  - `excluir` tira o pareamento e chama `esquecer` (`:616-617`).
  - O `connection.update` do Java (spec 03, `ProcessadorDoWebhook.atualizarStatus`) passa a seguir
    `atualizar_status` inteiro (`:165-191`):
    - último ativo, menos no `close` com 401 ou `loggedout`;
    - o `open` apaga QR, motivo e reconexão;
    - o `close` grava o motivo, menos quando a sessão já está encerrada e o motivo novo não é logout (35b);
    - o 440 conta como conflito em qualquer estado.
- **D9. Tarefas de fundo** (`sincronizar_todos` e `verificar_periodicamente`, `main.py:135-139`). O Java sobe as duas
  como o Python, numa thread virtual cada:
  - a sincronização roda uma vez, logo depois da subida, sem segurá-la;
  - a verificação espera 5 min, roda um ciclo e espera de novo (atraso fixo); uma exceção no ciclo só vai para o
    log, e o laço continua.

  Uma chave liga as duas: `assistente.numeros.tarefas-de-fundo` (padrão `true`, `false` no `application-test.yml`).
  É o mesmo que a fixture `sem_loop_de_lembretes` do Python faz (`tests/conftest.py:470-482`): quem testa chama
  `sincronizarTodos()` e `verificarNumeros()` direto. Sem a chave, a sincronização da subida poluiria a
  `EvolutionFalsa` compartilhada dos testes.
- **D10. Healthchecks** (`HC_NUMEROS_URL`, `numeros.py:630`). A propriedade é
  `assistente.hc-numeros-url=${HC_NUMEROS_URL:}`, com strip e sem `/` no fim. Vazia, não pinga.
  - Sucesso: `GET {url}`. Problema: `POST {url}/fail` com `Desconectados: <lista>` em `text/plain; charset=utf-8`.
  - O timeout é de 10 s, e uma falha só vira WARNING (`:804-807`).
  - A URL é segredo de quem pinga (garantia 5): nunca vai para o log, nem no erro.
  - Nos testes, aponta para o loopback, no `application-test.yml` (`SemRedeTest`) e num servidor falso.
- **D11. Cliente da Evolution.** O `ClienteEvolution` ganha `criar`, `qr`, `instancias` e os leitores puros `qrDe`,
  `qrDoEvento` e `tokenDe`, com o mesmo `ClienteHttp` (15 s, um pedido, sem retry nem redirect).
  - **`criar`**: o corpo é exatamente `{"instanceName", "token", "integration": "WHATSAPP-BAILEYS", "qrcode": true}`.
    - O `LICENSE_REQUIRED` em qualquer parte do corpo vem antes de tudo.
    - 400, 403 ou 409 com `already in use` no corpo, sem diferenciar maiúsculas, dão `InstanciaJaExiste`.
    - Os outros status não 2xx dão `ErroEvolution`.
    - Um 2xx com corpo que não é JSON devolve QR nulo, não erro (`:136-151`).
  - **`qr`**: 404 dá `InstanciaInexistente`; um corpo que não é objeto dá `ErroEvolution`; `instance.state == "open"`
    devolve `open`.
  - **`instancias`**: devolve só `name`, `ownerJid` e `connectionStatus`, sem o token. Um item sem nome é pulado.
  - **QR válido**: só data URL de imagem `png|jpeg|webp|gif` em base64, ou base64 puro, que ganha o prefixo
    `data:image/png;base64,`. Qualquer outra coisa vira nulo (`:20-21`, `:70-89`).
  - Nenhum corpo de resposta vai para o log.
- **D12. Ordem das validações e respostas** (igual à do FastAPI, D9 da spec 06).
  - **`conectar-novo`**:
    1. 422 do `NumeroIn` (corpo antes do token, D10 da spec 02);
    2. 422 do outro perfil (`recusar_instancia_de_outro_perfil`);
    3. destino (`validar_destino`, 422 ou 409);
    4. 409 `InstanciaJaExiste`, sem tocar a Evolution se a instância já está no bot ou em criação;
    5. Evolution.
  - **`/qr` e `/reconectar`**: 422 do `{id}`, 404 `Número não encontrado`, 409 do outro perfil e só então a
    Evolution.
  - **Erros da Evolution**: 502 `{"ok": false, "erro": <codigo>}` (`rotas.py:1787-1788`), sem `detail`.
  - **Permissão**: as três rotas pedem `numeros` `editar`, inclusive o GET `/qr` (`permissoes.py:63-66`, achado do
    revisor em `test_spec13_permissoes.py:357-382`; o catálogo do Java já tem).
  - **Auditoria**: `conectar-novo` (alvo `null`) e `/reconectar` (`{"id": N}`) são auditados com o status real. O GET
    `/qr` não é, como todo GET.
- **D13. QR.**
  - Fica só em memória, por 60 s (`VALIDADE_QR_EM_MEMORIA`), e é apagado no `open`, no `desconectar` e na sessão
    perdida.
  - A resposta leva `{"base64": <data URL>, "expira_em": <agora + 20 s>}`, com `expira_em` no `isoformat` em
    segundos, sem fuso (`numeros.py:405`, `:416-419`).
  - Nunca vai para log, banco, `GET /api/numeros` ou auditoria. Payload de `qrcode.updated` sem QR utilizável dá
    WARNING sem o conteúdo (`:201`).
- **D14. Garantias que valem aqui.**
  - **1 (contrato)**: rotas, status e corpos dos dois OpenAPI, e `motivo`/`proxima_tentativa`/`aviso` com os valores
    do Python.
  - **2 (schema)**: nenhuma tabela nova. O estado da conexão vive em memória (D3), e o número usa as colunas que já
    existem.
  - **5 (segredos)**: token da criação, `hash` da Evolution, QR, `apikey`, token do webhook e `HC_NUMEROS_URL` fora
    de log, resposta e banco.
  - **8 (perfis)**: cada perfil só cria, conecta, reconecta, guarda QR, atualiza status, verifica e avisa as próprias
    instâncias (`atend-*` no ATENDIMENTO, as outras no PESSOAL; CA35.10 e CA35b.7). O aviso de duplicado cita só o
    nome da outra instância, mesmo que seja do outro perfil, e nunca o telefone.
  - **3 (isolamento)**: o estado é por instância ou por `numero_id`, e o QR ou a reconexão de um número nunca aparece
    no outro.
  - **4 (webhook)**: `qrcode.updated` e `connection.update` respondem 200 `{"ok": true}` com qualquer payload
    autenticado, e uma falha no processamento só vai para o log.
- **D15. Paridade e tempo.** As janelas de 30 s e 60 s, o prazo de 5 min e a verificação periódica dependem do
  monotônico de cada processo, que o script não controla. Por isso a paridade só usa casos que terminam dentro das
  janelas, com um número diferente para cada `connect` esperado. A sequência de cada lado roda em menos de 30 s, e o
  script confere isso. Bordas de tempo, reconexão automática, conflito por janela, healthchecks e verificação
  ficam nos testes com `Monotonico`/`Clock` de teste. É a mesma divisão das specs 02 e 03.
- **D16. Herdado das specs anteriores**:
  - corpo antes do token, teto de 1 MiB, UTF-8 inválido dá 400 e o 422 sai no formato do pydantic;
  - `{id}` fora de 1..2^63-1 dá 422;
  - `NumeroIn` ignora extras e usa `Instancia` e `Nome` (spec 02);
  - `validar_destino` é o `DestinosDeNumero.validar`, e o gancho do ATENDIMENTO é o `GanchoNumeroCriado`, que
    `conectar-novo` chama depois do sucesso (`rotas.py:1803`);
  - token no log mascarado (D6 da spec 03);
  - logs com o nome simples da exceção (`getSimpleName`) onde o Python põe `type(e).__name__`: o log não é contrato,
    e os nomes do httpx não são reproduzidos aqui.

## Escopo

- **`POST /api/numeros/conectar-novo`** (`rotas.py:1791-1804`, `numeros.py:473-542`). O corpo é o `NumeroIn`. Em caso
  de sucesso:
  - a Evolution recebe, nesta ordem, `GET fetchInstances?instanceName=`, `POST /instance/create`,
    `POST /webhook/set/{inst}` e `GET /instance/connectionState/{inst}`;
  - o número é gravado com status `conectando`, `status_em` e `criado_em` do `Clock`;
  - o pareamento começa antes do webhook e recomeça depois dele;
  - a criação conta como `connect`, e o QR dela vira o QR atual;
  - o gancho `numero_criado` roda;
  - a resposta é 201 `{"numero": numero_saida, "qr": qr_saida | null}`;
  - se a Evolution diz `open`, o número é marcado `conectado` e `qr` sai `null`.

  Nas falhas:
  - `InstanciaJaExiste` dá 409;
  - `ErroEvolution` no `fetch` ou no `create`: o `create` com falha que não é licença nem `already in use` passa por
    `_desfazer_criacao` antes, e a resposta é 502;
  - `INSERT` que falha: desfaz, e o `UNIQUE` dá 409;
  - webhook não sincronizado: apaga o número, desfaz e dá 502 `evolution_indisponivel`;
  - `ErroEvolution` no estado depois da criação: 201 com o QR da criação.
- **`GET /api/numeros/{id}/qr`** (`numeros.py:545-563`):
  - **estado da Evolution `open`**: marca `conectado` e devolve `{"status": "conectado", "qr": null}`;
  - **pareamento iniciado há mais de 5 min**: `{"status": "desconectado", "qr": null}`, sem `connect`. O pareamento
    começa no primeiro `/qr` se ainda não havia;
  - **nos outros casos**: chama `iniciar_conexao` com o estado consultado e o pareamento `manter`. Se o resultado for
    `open`, marca `conectado`. Se não, grava `conectando` e devolve `{"status": "conectando", "qr": qr_saida}`.
- **`POST /api/numeros/{id}/reconectar`** (`numeros.py:566-576`): `iniciar_conexao` com o motivo `manual` e o
  pareamento `iniciar`, que reinicia o prazo. Devolve `conectado` ou `conectando`, como o `/qr`.
- **`POST /api/numeros`**: dá 409 `Conexão sendo criada pelo painel` (`rotas.py:1743`) quando há `conectar-novo` em
  andamento com a mesma instância (D6).
- **`numero_saida`**: `motivo`, `proxima_tentativa` e `aviso` vêm de `situacao` (`numeros.py:710-724`), em toda rota
  que devolve o número (lista, cadastro, PATCH, desconectar, `conectar-novo`).
- **Webhook**: o `qrcode.updated` chama `guardar_qr`, e o `connection.update` chama `atualizar_status` inteiro (D8),
  ambos no `ProcessadorDoWebhook`, com a conferência de perfil de `do_perfil`.
- **Verificação periódica** (`verificar_numeros`, `numeros.py:727-790`), com a reconexão automática (D3 da 35 e 35c),
  o conflito (D4 da 35), o pareamento duplicado (D5 da 35) e o ping do healthchecks. Mais a sincronização na subida
  e o laço (D9).
- **`EvolutionFalsa` de teste e `scripts/paridade/evolution_falsa.py`** ganham `create`, `connect`, o fetch sem
  filtro e os controles da D2 da spec 02 para as rotas novas (ver Testes exigidos). As paridades 02 e 03 continuam
  passando sem mudança.
- **`scripts/paridade/paridade_numeros_conexao.py`** (portas 18600-18699).
- **`docs/poc-medicao.md`**: seção da fatia 07.

## Fora do escopo

- `listar_grupos` (spec 14), `deploy/monitorar.sh` (spec 18), o `/api/status` e a tag do topo (já na spec 05), o
  expurgo diário (pendência da spec 03) e qualquer envio no WhatsApp ou chamada de LLM (D2).
- Persistir motivo, contadores ou QR no banco (o Python também não persiste; fora do escopo da 35, 35b e 35c).
- Mudar `ESPERAS_RECONEXAO`, as janelas da D1 da 35, o polling do painel ou a tela de Números.
- O bootstrap do número principal a partir de `EVOLUTION_INSTANCE` (`db.py:179-200`), que continua no Python.
- Mudança de schema, no repo Python ou no firewall do Spring.

## Arquivos e interfaces

- **`numeros/conexao/`** (nomes finais a critério do implementador):
  - `EstadoDasConexoes` (D3), com o monitor `criacao` (D6) e o mapa de locks por instância (D4);
  - `MaquinaDeConexao`: `iniciarConexao(numero, motivo, estado, pareamento)` →
    `ResultadoDaConexao(estado, qr)`, `guardarQr`, `atualizarStatus`, `situacao(numero)` →
    `{motivo, proximaTentativa, aviso}`, `desconectar`, `excluir` e `consultarStatus`;
  - `CriacaoDeNumero`: `conectarNovo`, `desfazerCriacao`;
  - `VerificacaoDosNumeros`: `verificarNumeros()`, `reconectarSozinho`, `verificarPareamentoDuplicado`,
    `sincronizarTodos()`, o laço (D9) e o `Healthchecks` (D10).
- **`numeros/evolution/ClienteEvolution`**: `criar(instancia, token)` → QR ou `null`, `qr(instancia)` →
  `(estado, qr)`, `instancias()`, mais `qrDe`, `qrDoEvento` e `tokenDe`. Nova `InstanciaJaExiste` (não é
  `ErroEvolution`).
- **`numeros/NumerosController`**: as 3 rotas, o 409 de criação em andamento e o `saida` lendo `situacao`.
  **`numeros/banco/SaidaDoNumero`**: recebe a situação inteira. `SessoesEncerradas` é removida (D3).
- **`webhook/ProcessadorDoWebhook`**: `qrcode.updated` e `connection.update` delegam à `MaquinaDeConexao`.
- **`nucleo/Monotonico`** (D5); nos testes, `MonotonicoDeTeste` ligado ao `RelogioDeTeste`.
- **`application.properties`**: `assistente.hc-numeros-url=${HC_NUMEROS_URL:}` e
  `assistente.numeros.tarefas-de-fundo=true`. **`application-test.yml`**: `hc-numeros-url: http://127.0.0.1:1` e
  `numeros.tarefas-de-fundo: false`.
- **Tabelas**, só lidas ou escritas e sem migração: `numero` e `atendimento_config` (gancho), mais `conversa` na
  contagem e `painel_auditoria`.
- **Testes**: `ca07_N_...`, com a marca `// port: <arquivo>::<teste>` nos portados.

## Critérios de aceite

- **CA07.1 Conectar novo: sucesso.**
  - Dado o PESSOAL com a instância `joao-vendas` fora do bot e da Evolution, `POST /api/numeros/conectar-novo` com
    `{"instancia": "joao-vendas", "apelido": "João"}` dá 201 `{"numero": {...}, "qr": {"base64":
    "data:image/png;base64,...", "expira_em": "<agora+20s>"}}` (`rotas.py:1804`, `numeros.py:416-419`).
  - O `numero` tem o formato de `numero_saida`, com `status` `conectando` e `motivo`, `proxima_tentativa` e `aviso`
    `null`.
  - A Evolution recebe exatamente `fetch`, `create`, `webhook/set` e `connectionState`, nesta ordem (D11).
  - O `create` leva o corpo da D11, com um token de 43 caracteres base64url; o webhook/set leva o corpo e o token
    HMAC da spec 02.
  - Com `destino_padrao` válido, as 3 colunas são gravadas.
  - No ATENDIMENTO, com `atend-joao`, a linha de `atendimento_config` é criada.
  - Um apelido com emoji e acentos é preservado.
- **CA07.2 Conectar novo: já conectado na criação.** Se o `connectionState` depois do `create` dá `open`, a resposta
  é 201 com `"qr": null` e `numero.status` `conectado`, com `status_em` renovado pela regra de
  `atualizar_status_numero` (`numeros.py:536-538`).
- **CA07.3 Conectar novo: 409.** Todos dão 409 `{"detail": "Conexão já existe no assistente ou no serviço de
  WhatsApp: se ela foi criada fora do painel, cadastre-a em POST /api/numeros"}` (`rotas.py:1799-1800`):
  - instância já no bot, sem nenhum pedido à Evolution;
  - instância já listada pelo `fetch`, sem `create`;
  - `create` com 400, 403 ou 409 e `already in use` (variantes de caixa), sem `delete`;
  - duas chamadas simultâneas com a mesma instância dão um 201 e um 409, e cinco dão um 201 e quatro 409, com um
    `create` só;
  - instâncias diferentes simultâneas dão todas 201;
  - `INSERT` recusado pelo `UNIQUE` depois do `create` desfaz pelo token (CA07.6) e dá 409.

  Nenhuma linha fica em `numero` além da que já existia.
- **CA07.4 Conectar novo: validação antes da Evolution** (D12). Nenhum desses casos faz pedido à Evolution nem grava:
  - instância fora do regex ou com mais de 40 caracteres, apelido vazio e corpo malformado dão o 422 do pydantic;
  - `atend-*` no PESSOAL dá 422 `Conexões atend-* são do atendimento: use outro identificador`, e sem `atend-` no
    ATENDIMENTO dá 422 `No atendimento, o identificador da conexão começa por 'atend-'` (`rotas.py:1702-1703`);
  - destino inexistente ou inválido dá os 422/409 de `validar_destino`.
- **CA07.5 Conectar novo: falhas da Evolution.**
  - **Evolution fora no `fetch`** (timeout, recusa ou 500): 502 `{"ok": false, "erro": "evolution_indisponivel"}`,
    sem `create` e sem nada gravado.
  - **`create` com licença**: 502 `evolution_licenca`, sem `delete`.
  - **`create` com 500, timeout ou queda depois de criar**: `_desfazer_criacao` roda (CA07.6) e a resposta é 502
    `evolution_indisponivel`. Repetir depois de um timeout que não criou dá 201.
  - **Webhook/set falha, ou `BOT_URL_INTERNA` vazio**: o número é apagado, a criação desfeita e a resposta é 502
    `evolution_indisponivel`. Repetir depois funciona (`test_ca03_2_depois_do_rollback_da_para_tentar_de_novo`).
  - **`connectionState` falha depois de criado**: 201 com o QR da criação, e o número fica `conectando`.
- **CA07.6 Desfazer a criação** (D7). Só exclui quando os três itens abaixo valem juntos:
  - o `fetch` lista a instância;
  - o token dela (em qualquer dos 3 formatos) é igual ao desta criação;
  - ela não está pareada (`connectionStatus` diferente de `open` e sem `ownerJid`).

  Nos casos abaixo não exclui e grava o ERROR `Instância <i> não excluída ao desfazer a criação: <motivo> (exclua
  pelo Manager se for sua)` (`numeros.py:438`):
  - token diferente, inclusive o nosso com prefixo ou sufixo: o motivo é `não dá para confirmar que foi criada por
    este bot` (`:448`);
  - instância pareada: `está pareada com um aparelho` (`:451`);
  - não listada: `a Evolution não a listou` (`:445`);
  - `fetch` fora: `a Evolution não respondeu (<Exceção>)` (`:442`).

  O `delete` com 404 dá o WARNING de possível órfã (`:462-463`). A falha de outra criação nunca exclui uma instância
  já criada. O token da criação nunca aparece em log, banco ou resposta, e cada criação usa um token novo.
- **CA07.7 Cadastro durante a criação** (D6). Com `conectar-novo` de `joao-vendas` em andamento,
  `POST /api/numeros` com a mesma instância dá 409 `{"detail": "Conexão sendo criada pelo painel"}` (`rotas.py:1743`),
  sem gravar nem chamar a Evolution. Depois que a criação termina com falha, o mesmo POST dá 201. Na corrida entre
  os dois, o resultado é um dos dois da D6, e nunca há `create` desfeito por `UNIQUE`.
- **CA07.8 QR.**
  - **Evolution `open`**: `{"status": "conectado", "qr": null}`, e o número fica `conectado` (`numeros.py:552-554`).
  - **Estado `connecting`**: devolve o QR do `qrcode.updated` ou da última resposta do `connect`, sem chamar
    `connect`. Um QR novo do webhook substitui o anterior, e sem QR a resposta é `"qr": null`, com status
    `conectando` gravado (`:562-563`).
  - **Estado fora do mapa**: segue o caminho do `connecting`, sem `connect` (`test_ca35_1_qr_com_estado_desconhecido_nao_chama_connect`).
  - **Estado `close`**: um `connect` só, respeitando a D4.
  - **Prazo do pareamento**: até 5 min devolve QR; passado, `{"status": "desconectado", "qr": null}` (`:556-557`),
    sem `connect`. Se a Evolution disser `open` depois do prazo, conta como conectado.
  - **Base64 malicioso ou de tipo errado** (`data:text/html`, `javascript:`, objeto, número): `"qr": null`.
  - **Isolamento**: o `/qr` de um número não muda outro.
  - **Polling**: o painel consultando a cada 3 s com `connecting` nunca gera `connect` (CA35.1).
- **CA07.9 Reconectar.**
  - Com a instância `close` e fora das janelas: um `connect`, com a resposta 200 `{"status": "conectando", "qr":
    {...}}` e o prazo do pareamento reiniciado.
  - Com a Evolution já `open`: `{"status": "conectado", "qr": null}`.
  - O reconectar limpa a marca de sessão encerrada e a reconexão automática antes do `connect`, dentro do lock
    (35b.3, 35c.2).
- **CA07.10 Regras do connect** (D4, CA35.2 e CA35.3):
  - duas ou cinquenta chamadas simultâneas dão um `connect` só;
  - `/qr` e verificação periódica em corrida dão um `connect` só;
  - instâncias diferentes não se bloqueiam;
  - um `connect` a 59 s do anterior não sai, e a 60 s sai;
  - só o estado `close` chama;
  - um `connect` que falhou também conta para a janela;
  - o lock é liberado depois de erro;
  - um `connection.update` `open` ou `connecting` (ou um `qrcode.updated`) há menos de 30 s segura o `connect`;
  - um `close` com 401 ou `loggedout` não renova essa janela;
  - o cenário do diagnóstico (QR lido; `close`, `connecting` e `open` em 4 s, com `/qr` a cada 3 s) dá um `connect`
    só.
- **CA07.11 `qrcode.updated`** (D13, 35b D1).
  - Formatos: `{"qrcode": {"base64"}}`, `{"base64"}` e `{"qrcode": "<b64>"}` guardam o QR; qualquer outro dá o
    WARNING `qrcode.updated da instância <i> sem QR utilizável: ignorado` (`numeros.py:201`) e não apaga o QR
    válido.
  - O QR expira em 60 s, um QR novo renova o prazo e o `open` apaga.
  - QR sem pareamento (nenhum pareamento dentro de 5 min, ou último `connect` automático) marca a sessão perdida,
    não é servido e dá uma vez por instância o WARNING `Instância <i>: a sessão não existe mais na Evolution (pediu
    QR sem pareamento): leia o QR de novo` (`:233-234`).
  - QR no pareamento pelo `/qr`, pelo `/reconectar`, pelo `conectar-novo` (inclusive durante o webhook/set da criação)
    ou no limite exato do prazo não marca.
  - O webhook responde 200 `{"ok": true}` com payload válido, inválido ou de outro perfil; com token errado, 401 e
    nada guardado.
  - O QR nunca vai para banco nem log.
- **CA07.12 `connection.update`** (D8). As transições seguem `numeros.py:165-191`:
  - o motivo vem de `statusReason`: inteiro, texto de dígitos (`"440"`) ou texto em minúsculas (`loggedOut` vira
    `loggedout`); bool e vazio não contam;
  - `close` com 401 ou `loggedout` deixa `motivo: "sessao_encerrada"` em `GET /api/numeros`;
  - um `close` de queda depois disso não apaga a marca, e uma queda sobre outra troca o motivo;
  - `open` limpa QR, motivo e reconexão;
  - o status, o telefone e o LID gravados seguem a spec 03;
  - um payload sem nada não quebra.
- **CA07.13 Conflito 440** (CA35.5).
  - Contagem: nove `connection.update` com 440 em 5 min não alertam, dez alertam; um 440 na borda exata de 300 s
    ainda conta.
  - O ERROR `Conflito de sessão na instância <i>: <n> conexões substituídas em 5 min` (`numeros.py:330`) sai no máximo
    uma vez a cada 30 min.
  - Só o 440 conta, em texto também e com qualquer estado, e o conflito de uma instância não conta para outra.
  - Com o conflito ativo, `motivo` é `conflito` (antes de `sessao_encerrada`), a reconexão automática fica suspensa
    e a verificação manda `POST <hc>/fail` com `... (conflito de sessão)` (`:769`).
  - O conflito acaba quando a janela esvazia.
- **CA07.14 Reconexão automática** (CA35.4, 35b, 35c).
  - **Quando tenta**: um número ativo com `close` cuja queda não foi logout ganha `connect` com motivo `automática`.
  - **Esperas**: 1, 2, 5, 10 e 30 min, que voltam ao começo com `open`.
  - **Na saída**: `motivo: "reconectando"` e `proxima_tentativa` no `isoformat` sem fuso (`:722-723`).
  - **Quando não tenta**: 401, `loggedout`, desconectar pelo painel, conflito ativo, pareamento em andamento,
    número conectado, `connecting` ou inativo, e instância do outro perfil.
  - **Connect com QR na resposta** (35c D1): sessão perdida; o QR não é guardado e nenhum `connect` sai depois.
  - **Connect sem QR** (35c D2): a 6ª reconexão respondida sem `open` marca a sessão perdida com o WARNING
    `Instância <i>: 6 reconexões automáticas sem conectar: leia o QR de novo`, e a 7ª não sai. Na 5ª ainda não marca.
  - **Contador**: um `connect` que falha não conta nem zera (5 respondidas, 3 falhas e 1 respondida marcam na
    última). `open`, ação do painel e exclusão zeram o contador.
  - **Logs**: cada `connect` automático grava o INFO `Instância <i>: connect automático respondeu com QR|sem QR`
    (`:393`), e a falha grava o ERROR `Reconexão automática da instância <i> falhou: <Exceção>` (`:662`), sem
    derrubar o ciclo.
- **CA07.15 Pareamento duplicado** (CA35.7).
  - **Com duplicado**: com o mesmo `ownerJid` em duas instâncias conectadas, cada uma recebe o `aviso` `Este celular
    também está conectado na instância <outras, por nome, separadas por ", ">` (`numeros.py:702`), também quando a
    outra é de fora do banco.
  - **Sem duplicado** (ou depois que ele acaba): `aviso` `null`.
  - **Log**: o WARNING sai só quando o aviso muda.
  - **Quando não consulta ou não avisa**: sem número conectado, nenhum `fetchInstances`; `fetchInstances` fora mantém
    os avisos; `ownerJid` ausente ou estranho não avisa.
  - **Dados**: nunca há telefone no aviso. `instancias()` devolve só `name`, `ownerJid` e `connectionStatus`, e uma
    resposta ruim dá `ErroEvolution`.
- **CA07.16 Verificação e healthchecks** (CA03.5 da spec 03 do Python, D10).
  - **Pings**: com todos os ativos conectados, `GET <hc>`; com algum fora do ar há mais de 5 min, `POST <hc>/fail`
    com `Desconectados: <apelido> (desde HH:MM)`; a menos de 5 min, sem ping; oscilando entre `connecting` e `close`,
    o alerta sai mesmo assim (o `status_em` não renova).
  - **Evolution sem resposta**: só no 3º ciclo seguido entra `<apelido> (Evolution sem resposta)`. Desativar o número
    zera os ciclos.
  - **Casos de borda**: um `status_em` ilegível dá `(desde horário desconhecido)`. Zero números, zero ativos, um
    número e dez números, com três fora, dão um ping só por ciclo.
  - **Sem `HC_NUMEROS_URL`**: atualiza o status sem pingar.
  - **Healthchecks fora do ar** (timeout ou 500): só dá WARNING, e o ciclo termina.
  - **Concorrência**: dois ciclos concorrentes não duplicam o alerta.
  - **Log**: a URL do healthchecks nunca aparece no log.
  - **Laço**: espera 5 min antes do primeiro ciclo e sobrevive a uma exceção (D9).
- **CA07.17 Saída de `/api/numeros`** (CA35.9).
  - **Em repouso**: as três chaves (`motivo`, `proxima_tentativa` e `aviso`) saem `null`.
  - **`motivo`**: segue a precedência `conflito`, `sessao_encerrada`, `reconectando` (`numeros.py:715-723`) e só
    aparece fora do `conectado`. `aviso` aparece em qualquer status.
  - **Sem segredo**: nenhuma rota de Números traz QR, token ou hash, fora a resposta de `conectar-novo`, `/qr` e
    `/reconectar` (que trazem só o QR).
  - **Número excluído**: esquece o estado, e um número novo com a mesma instância começa limpo.
- **CA07.18 Rotas da spec 02 com o estado novo** (D8).
  - **`desconectar`**: grava o motivo 401, para a reconexão automática e apaga o QR.
  - **`/status` com `open`**: tira o pareamento e não limpa a marca. Um `close` depois mostra `sessao_encerrada` de
    novo, como no Python.
  - **`DELETE`**: limpa o pareamento.
  - Os testes `ca02_*` que dependiam da limpeza no `/status` são alinhados ao Python.
- **CA07.19 Tarefas de fundo** (D9).
  - **Chave ligada**: com `assistente.numeros.tarefas-de-fundo=true`, a subida sincroniza o webhook de todos os
    números ativos do perfil, por `principal DESC, id`, sem esperar a Evolution. A Evolution fora só gera log, e a
    aplicação sobe. A verificação também é agendada.
  - **Chave desligada**: nenhuma das duas roda, e nenhum pedido sai na subida.
- **CA07.20 Perfis** (garantia 8, CA35.10).
  - **Um perfil não opera o outro**: no ATENDIMENTO, nada reconecta, guarda QR, atualiza status, verifica ou avisa um
    número do PESSOAL, e vice-versa. O `iniciarConexao` de instância do outro perfil lança, sem pedido nenhum.
  - **Rotas sobre número do outro perfil**: `/qr` e `/reconectar` dão 409 `A conexão deste número é do outro perfil:
    esta instalação não a opera` (`rotas.py:1715`), sem pedido nenhum, com o ERROR `Instância <i> é do outro perfil
    ...` no log.
  - **Número inexistente**: 404 em todas as rotas de Números, sem Evolution.
- **CA07.21 Segredos** (garantia 5). Com o log capturado, o QR (do `create`, do `connect`, do `qrcode.updated` e o
  ecoado num 500), o `hash`, o token da criação, a `apikey`, o token do webhook e a `HC_NUMEROS_URL` não aparecem no
  log, no banco (`numero`, `painel_auditoria`, `log`) nem em respostas além das da CA07.17.
- **CA07.22 Permissões e auditoria.**
  - **Permissão**: as três rotas pedem `numeros` `editar`. Um usuário só com `ver` recebe 403 `{"detail":
    "numeros"}` no `/qr`, sem pedido à Evolution e sem mudar o status (`test_spec13_permissoes.py:363-382`).
  - **Token**: sem token, 401.
  - **Auditoria**: `conectar-novo` e `/reconectar` gravam uma linha com o status real (201, 409, 422, 502). O GET
    `/qr` não grava.
- **CA07.23 Contrato e herdados.**
  - Caminhos, métodos, parâmetros e corpos das 3 rotas são os de `docs/contrato/openapi-python-*.json` nos dois
    perfis, e o `validar` do catálogo aceita a subida.
  - Valem a D10 da spec 02 (corpo antes do token), o 413, o 400 de UTF-8 e o 422 de `{id}` (D16).
  - A paridade dos Números (spec 02) e do webhook (spec 03) continua com 0 diferenças.

## Testes exigidos

- **Integração por MockMvc** (`TesteDeIntegracao`), com SQLite temporário, `RelogioDeTeste` + `MonotonicoDeTeste` e a
  `EvolutionFalsa` no loopback, para CA07.1 a CA07.23 nos dois perfis.
  - Concorrência real (`CountDownLatch`, `@RepeatedTest`) em CA07.3, CA07.7 e CA07.10, com o `create`/`connect` da
    falsa atrasado para abrir a janela.
  - O webhook (CA07.11 e CA07.12) entra pelo receptor da spec 03 e espera o processamento em segundo plano.
- **`EvolutionFalsa` (Java) e `evolution_falsa.py` (paridade)**, no modelo de `tests/painel/test_spec03_numeros.py:40-212`:
  - `create`: guarda o `token` do corpo, responde 201 com `hash` e `qrcode.base64`, dá 403 `already in use` para
    nome existente e aceita atraso e callback de depois de criar (para abrir já `open`);
  - `connect`: QR sequencial (`qr(n)`), `open` se a instância está aberta e a opção `qrNoConnect=false` (35c D5);
  - `fetch` sem filtro (`instancias`), formato do token (`token`, `hash`, `hash_apikey`) e `fetchVazio`;
  - falhas por rota (`500` com QR e hash no corpo, `timeout`, `recusada`, `nao_json`, `inesperado`, `licenca`,
    `404`);
  - um healthchecks falso no loopback (registra GET/POST e o corpo, com status e timeout configuráveis).
- **Unitários**:
  - `qrDe`/`qrDoEvento`: data URL de cada tipo, base64 puro, `=` de preenchimento, lixo, tipos errados e vazio;
  - `tokenDe` nos 3 formatos;
  - `_motivo_da_queda`;
  - `EstadoDasConexoes` (`reiniciar`/`esquecer` limpando exatamente o que o Python limpa);
  - as bordas de tempo com o `MonotonicoDeTeste`.
- **CA07.21** com `OutputCaptureExtension` e valores sintéticos únicos (QR `iVBORw0KGgoQRSEGREDO...`, `HASHSEGREDO...`
  e a URL `http://127.0.0.1:<porta>/hc-segredo-...`).
- **CA07.23** lendo o OpenAPI, como `ContratoDeNumerosBase`.
- **Portados de `C:\Git\Assistente\tests\`** (contagem por função `test_`, sem expandir o `parametrize`):
  - `painel/test_spec03_numeros.py`: **92** dos 116. Os outros 24 já foram portados na spec 02. Os 92 são:
    - 49 de `conectar-novo`, com corridas, `volta1_create_*` e `volta2_*`;
    - 12 de `/qr` e `/reconectar`;
    - 22 da verificação e do healthchecks (`ca03_5_*`, `verificacao_*`, `borda2`, `borda4`, `lifespan` e `laco`);
    - `ca03_7_rotas_com_evolution_fora_502` (as rotas novas) e `delete_limpa_pareamento`;
    - os 7 `volta1_status_em_*`, que reforçam a regra do `status_em` também pelo `connection.update`.
  - `painel/test_spec35_numeros_estaveis.py`: **87**, todos (o CA35.6 do `monitorar.sh` não tem teste aqui).
  - `painel/test_spec35b_sessao_perdida.py`: **23** dos 25. Os 2 do `ca35b_5` são do `/api/status` e da spec 05.
  - `painel/test_spec35c_sessao_perdida_sem_evento.py`: **15**, todos.
  - `painel/test_spec15_textos.py`: **8**. São 4 diretos (`ca15_2_conectar_novo_*` ×3 e
    `ca15_2_cadastrar_durante_conectar_novo_409`) e 4 só na parte de `/qr` ou `/reconectar`: `ca15_2_id_inexistente_404`,
    `ca15_2_502_instancia_sumida_*`, `ca15_3_log_de_falha_cita_evolution` e `ca15_3_log_de_instancia_do_outro_perfil_*`.
  - `painel/test_spec13_permissoes.py`: **2** (`test_achado_qr_*`).
  - `atendimento/test_spec08_retencao_titular.py`: **2**, só na parte de `/qr` e `/reconectar`
    (`ca08_8_numero_inexistente_*` e `ca08_8_instancia_do_pessoal_*`).

  Somam **229 portados** (219 diretos e 10 só em parte). Os testes do Python que fazem `monkeypatch` de
  `evolution_admin` viram cenários da `EvolutionFalsa`. Os que mexem em `numeros._criando` ou no estado interno usam
  a API do `EstadoDasConexoes`. A lista final vai para a seção da fatia em `docs/poc-medicao.md`.
- **Dado sintético**: instâncias `teste`, `joao-vendas`, `atend-teste` e `atend-joao`; chave
  `chave-evolution-falsa`; `ownerJid` `5500000000001@s.whatsapp.net`/`100000000000001@lid`; nenhum dado real.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01-06.
  - Os testes `ca02_*` e `ca03_*` que mudam por causa da D8 são alinhados ao Python e listados no relatório.
- **`scripts/paridade/paridade_numeros_conexao.py`**, rodado com o Python do `.venv` do repo Python, nos dois perfis,
  deve terminar com `TOTAL DIFERENÇAS: 0`. Ambiente e portas:
  - portas reservadas 18600-18699: Evolution falsa 18601, healthchecks falso 18602 (só na subida: a verificação de
    5 min não roda na paridade, D15), Python 18610 e Java 18620. No fim, o script confere que nada ficou escutando
    nessas portas;
  - ambiente sintético dos scripts anteriores (importa `paridade_numeros.py`): `WEBHOOK_SECRET` de 32+ bytes,
    `BOT_URL_INTERNA=http://bot.invalid`, `HC_NUMEROS_URL` no falso, fuso America/Sao_Paulo, e banco novo fora dos
    repos (recusa `memoria.db*`);
  - a Evolution falsa é zerada depois da subida, porque o Python e o Java sincronizam na subida (D9).

  Sequência, por perfil e por lado:
  - **Conectar novo**:
    - ok com destino;
    - já no bot, já na Evolution e `already in use`;
    - instância, apelido ou perfil inválidos;
    - licença;
    - `create` com 500, com o desfazer pelo token;
    - webhook/set com 500 (apaga e desfaz) e `connectionState` com 500 (201 com o QR da criação);
    - já `open` na criação.
  - **QR, com um número diferente para cada `connect` esperado**:
    - cadastrar por `POST /api/numeros` (Evolution `close`);
    - `/qr` (um `connect`) e `/qr` de novo (sem `connect`, o mesmo QR);
    - `qrcode.updated` pelo webhook e `/qr` (o QR novo);
    - `connection.update` `open` e `/qr` (`conectado`).
  - **Reconectar**: com `close` (um `connect`); de novo logo em seguida (sem `connect`); depois de `desconectar`
    (limpa `sessao_encerrada`).
  - **Webhook e estado**:
    - `qrcode.updated` numa instância sem pareamento (`motivo: sessao_encerrada` no `GET /api/numeros`);
    - `connection.update` `close` 408 (motivo `null`) e dez 440 (`motivo: conflito`);
    - payload de QR inválido.
  - **Erros**: 404, 409 do outro perfil, 422, 401 sem token, 403 do usuário só com `ver` no `/qr`, e `POST
    /api/numeros` repetido.

  A comparação:
  - **O que compara**: status e corpo; os pedidos recebidos pela Evolution falsa (método, caminho, query e corpo);
    e as tabelas `numero`, `atendimento_config` e `painel_auditoria`.
  - **Normalizações** (só estas):
    - `expira_em` e `status_em` viram `<novo>`/`<igual>`, como na spec 02;
    - o `token` do corpo do `create` vira `<43 base64url>`, e o script confere o formato e que o desfazer só exclui
      quando a falsa devolve o mesmo token;
    - o QR é comparado pelo número de sequência da falsa.
- `docs/poc-medicao.md` ganha a seção **"Fatia 07: conectar novo, QR, reconectar e estabilidade da conexão"**, no
  formato da fatia 05:
  - suíte (execuções e falhas) e paridade (passos por perfil, diferenças);
  - tamanho (linhas Java de produção contra as ~570 novas do Python, D1);
  - portados (229, com a lista) e novos;
  - achados do QA, do revisor e da paridade;
  - tabela de tempo e tokens por etapa (vermelho, verde, revisão);
  - custo por linha de Python comparado às fatias 02 e 05. O esperado é perto de 1× da fatia 02 (estado concorrente
    e Evolution), e o fator observado vai para a seção.
