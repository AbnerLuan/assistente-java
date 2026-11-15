# 03 — Receptor do webhook da Evolution, com dedupe e lock por conversa

## Objetivo

Portar para Java a entrada do caminho da mensagem: o webhook que a Evolution chama a cada evento, com autenticação por
número, resposta imediata, processamento em segundo plano, idempotência pelo `wa_msg_id` e o lock por conversa. A
fatia para no ponto em que a mensagem seria tratada (agente, serviço ou módulo), que fica atrás de uma interface. Mede
o custo da concorrência, o fator que a projeção ainda não mediu, e fixa o modelo de concorrência de que o canal, os
envios, o agendador e os agentes vão depender.

## Decisões

- **D1. Recorte** (recomendação do inventário, dono aceitou as recomendações em 2026-11-15). Entram `POST /webhook`
  (410) e `POST /webhook/evolution/{instancia}/{token}` com o `processar` de `C:\Git\Assistente\roteamento.py:255-424`:
  autenticação, perfil, número inativo, JSON, `instance`, 200 antes de processar, `connection.update`, dedupe,
  `resolver_jid`, filtro de outro número do bot, conversa pendente, lock por conversa, eco do próprio envio e o ponto
  de entrega. O tratamento da mensagem (`_tratar_mensagem` no PESSOAL, `_processar_no_modulo` no ATENDIMENTO) fica atrás
  de interfaces que esta entrega só chama.
- **D2. Não vai para produção sozinha.** O lock e a trava de envio vivem em memória: o receptor só troca de processo
  junto com todos os que enviam (bloco 3 do inventário). Até lá, o Python continua recebendo o webhook.
- **D3. Concorrência.** A resposta sai antes do processamento, como o `BackgroundTasks` do FastAPI. O processamento
  roda num executor de threads virtuais, nunca na thread do pedido, e nenhuma exceção escapa dele (vai para o log). O
  lock por conversa é por `(numero_id, jid)`, justo (ordem de chegada), **não reentrante**, e a entrada some do mapa
  quando ninguém segura nem espera (`locks.py:15-58`); com `espera`, desiste no prazo sem deixar a vaga presa. Ele fica
  no `nucleo/`, porque todo envio futuro vai usá-lo. A trava de envio por destino (`locks.py:59-105`) e a lista de
  envios em curso também, vazias até alguém enviar.
- **D4. `connection.update`** grava o status como na spec 02 (`db.atualizar_status_numero`, com telefone e LID do
  `wuid`) e mantém a marca de sessão encerrada da D8 da spec 02 (marca com `close` + `statusReason` 401 ou
  `loggedout`; limpa com `open`). O resto do estado da spec 35 (último ativo, conflito 440, reconexão) fica fora.
- **D5. `qrcode.updated`** é aceito e ignorado (log em DEBUG) até a spec que completar os Números (`/qr`, que é quem o
  lê). Registrado como pendência.
- **D6. Token fora do log** como `main.py:35-57`: qualquer texto de log com `/webhook/evolution/<instancia>/<token>`
  sai com `[token]` no lugar do token, e `Bearer <valor>` vira `Bearer [token]`. Vale para todo log da aplicação.
- **D7. Mesmo banco, sem schema novo.** `webhook_evento` (dedupe), `numero`, `conversa` (pendente), `mensagem_enviada`
  (eco) e as tabelas filhas já existem no schema do Python.
- **D8. Tempo** pelo `Clock` injetado, e a espera do lock por relógio monotônico.
- **D9. Decisões da fase vermelha** (orquestrador, 2026-11-15, pela regra de autonomia):
  - instância do outro perfil responde 200 antes de procurar o número (desconhecida também), como o Python;
  - `instance: null` no corpo vale como ausente; `event` só de espaços é evento desconhecido, sem WARNING;
  - `//` no lugar da instância pode dar 400 no Java (o servlet barra antes do controller; o Python dá 404/405);
  - o filtro de token (D6) mascara também a mensagem da exceção e da causa, mais rígido que o Python;
  - o eco de envio em curso de outro número (`_eco_de_envio_em_curso`) **sai desta entrega**: a lista de envios em
    curso só é preenchida por quem envia, que ainda não existe no Java; a API e os testes vêm com a spec do canal;
  - mensagem de um jid que já é conversa (inclusive pendente, não autorizada) vai ao `TratadorDeMensagem`, que decide
    pela autorização, como o `_tratar_mensagem` do Python.
  - a marca de sessão encerrada só sai com `open`; `connecting` e `close` com outro motivo a mantêm (35b do Python);
  - no ATENDIMENTO, grupo, `fromMe`, eco e envio de outro número chegam ao `ProcessadorDoAtendimento`: quem classifica é
    o módulo (`roteamento.py:372-380`), não o receptor;
  - em conversa individual, `MensagemRecebida.autor` é o próprio jid (`resolver_autor`).
  - "ordem de chegada" (CA03.10) nesta entrega é a ordem da fila do lock: cada evento corre na sua thread virtual e as
    consultas antes do lock disputam a conexão única, então dois webhooks seguidos da mesma conversa podem entrar no
    lock invertidos (o Python não tem `await` antes do lock). Sem efeito agora (tratador é esqueleto, D2), mas a spec
    do canal precisa garantir a ordem do Python (por exemplo, fila de vez por conversa reservada antes das consultas)
    antes de qualquer tratamento real (revisor da spec 03, decisão do orquestrador).

## Escopo

- `POST /webhook`: 410 `{"ok": false}` e o WARNING do Python, sem autenticação.
- `POST /webhook/evolution/{instancia}/{token}`, na ordem de `roteamento.py:299-332`:
  - token errado ou instância desconhecida: 401 `{"ok": false}`, mesma resposta, sem detalhe (`numeros.token_valido`,
    já em `WebhookDosNumeros.tokenConfere`);
  - daí em diante, autenticado, **sempre 200 `{"ok": true}`**: instância do outro perfil (ignora com WARNING), falha ao
    buscar o número (log), número inativo, corpo que não é JSON, JSON que não é objeto, `instance` no corpo diferente
    da URL (ignora com WARNING); só então agenda o processamento.
  - Sem sessão do painel, sem auditoria das escritas e fora do "corpo antes do token" do painel (D10 da spec 02).
- Processamento (`roteamento.py:335-424`), em segundo plano:
  - evento: ausente vale `messages.upsert`; inválido (presente, vazio ou não texto) é ignorado com WARNING; normalizado
    (`MESSAGES_UPSERT` → `messages.upsert`); outros eventos ignorados.
  - `connection.update` (D4) e `qrcode.updated` (D5).
  - dedupe: `key.id` texto não vazio → `INSERT … ON CONFLICT DO NOTHING` em `webhook_evento` (`db.py:709-716`); repetido
    para aqui; sem `key.id`, segue sem dedupe (WARNING).
  - `resolver_jid` (`@lid` → `remoteJidAlt`; `whatsapp.jid_valido`) e `resolver_autor`; jid inválido para aqui.
  - ATENDIMENTO: entrega ao `ProcessadorDoAtendimento` e para.
  - PESSOAL: outro número do bot (`enviada_por_algum_numero` ou `autor_e_do_bot`, ou eco de envio em curso de outro
    número fica para a spec do canal, D9) é ignorado; conversa inexistente vira pendente (`registrar_pendente`, com `limpar_nome` do `pushName` e
    `tipo_jid` grupo/individual), exceto `fromMe`; com conversa, pega o lock da conversa e, dentro dele: `fromMe` é eco
    (`foi_enviada_pelo_bot`) ou mensagem do próprio celular, ambos ignorados; confere de novo outro número do bot;
    relê a conversa; entrega ao `TratadorDeMensagem`.
- `nucleo/LocksDeConversa` (D3). A trava de envio por destino e a lista de envios em curso ficam para a spec do canal (D9).
- Filtro de token no log (D6).
- `scripts/paridade/`: paridade do receptor (status e corpo da resposta, `webhook_evento`, `conversa` pendente,
  `numero` depois de `connection.update`), com o tratamento desligado nos dois lados (ver Verificação).
- `docs/poc-medicao.md`: seção da fatia 03, com o fator de concorrência observado.

## Fora do escopo

- O tratamento da mensagem: agentes e LLM, serviço (`postar_no_servico`), módulo de atendimento (`estado.py`,
  agendador, provedores), áudio, imagem, menção em grupo, comandos, lembretes.
- Envio pelo WhatsApp, `canal.enviar_texto`, gravação de `mensagem_enviada` (só é lida aqui).
- `qrcode.updated` com efeito (D5), o resto do estado da spec 35, `/qr`, `/reconectar`, `conectar-novo`.
- Expurgo de `webhook_evento` e `mensagem_enviada` (tarefas agendadas).
- Login e qualquer outra rota de painel. Mudança de schema ou no repo Python.

## Arquivos e interfaces

Os tipos abaixo são o contrato e já existem como esqueleto no commit desta spec (para os testes compilarem); a
implementação é da entrega.

- `webhook/ReceptorDoWebhook` (controller das duas rotas, `@SemSessao`).
- `webhook/ProcessadorDoWebhook` (o `processar`, em segundo plano).
- `webhook/TratadorDeMensagem` (interface): `void tratar(MensagemRecebida m)`, chamado dentro do lock, no PESSOAL.
  Implementação padrão desta entrega: só registra em DEBUG.
- `webhook/ProcessadorDoAtendimento` (interface): `void processar(MensagemRecebida m)`, no ATENDIMENTO. Padrão: só
  registra em DEBUG.
- `webhook/MensagemRecebida` (record): `numeroId`, `instancia`, `conversaId` (nulo no ATENDIMENTO), `jid`, `autor`,
  `waMsgId` (pode ser nulo), `deMim`, `data` (o `JsonNode` de `data`).
- `nucleo/LocksDeConversa`: `<T> T comLock(long numeroId, String jid, Supplier<T>)`, a variante com espera máxima
  (lança `ConversaOcupada`), `boolean ocupado(long, String)` e `int quantos()`.
- `webhook/Jids` (`jid_valido`, `resolver_jid`, `resolver_autor`, `identidade`, `telefone_do_jid`, `lid_do_jid`,
  `limpar_nome`), portados de `whatsapp.py` e `canal.py`.
- Filtro de log: um `TurboFilter`/conversor do Logback ou equivalente em `nucleo/`.
- Testes em `src/test/java/.../webhook/` (nome do método com o CA: `ca03_N_...`).

## Critérios de aceite

- **CA03.1 Autenticação.** Token errado, token de outra instância e instância desconhecida dão 401 `{"ok": false}`
  idênticos; `/webhook` dá 410 `{"ok": false}`; nenhum deles grava nada nem chama o processamento.
- **CA03.2 Sempre 200 autenticado.** Com token certo: instância do outro perfil, número inativo, corpo vazio, não JSON,
  JSON que não é objeto, `instance` diferente e falha ao ler o número dão 200 `{"ok": true}` sem processar; o resto
  dá 200 e processa. Uma exceção no processamento nunca muda a resposta.
- **CA03.3 Resposta antes do processamento.** Com um `TratadorDeMensagem` que bloqueia, a resposta 200 sai mesmo
  assim (em menos de 1 s), e o tratamento roda depois em outra thread.
- **CA03.4 Eventos.** Ausente vale mensagem; `MESSAGES_UPSERT` e `messages.upsert` são o mesmo; vazio ou não texto é
  ignorado com WARNING; evento desconhecido é ignorado.
- **CA03.5 `connection.update`** (D4). `open`/`connecting`/`close` gravam o status com a regra da spec 02 e o telefone
  ou LID do `wuid`; `close` com `statusReason` 401 ou `loggedout` marca a sessão encerrada (o `GET /api/numeros` mostra
  `motivo: "sessao_encerrada"`); `open` limpa.
- **CA03.6 Dedupe.** O mesmo `key.id` no mesmo número é tratado uma vez só; 20 entregas simultâneas do mesmo evento
  dão uma linha em `webhook_evento` e um tratamento; o mesmo `key.id` em números diferentes vale para cada um; sem
  `key.id`, segue sem dedupe.
- **CA03.7 Jid.** `@lid` usa `remoteJidAlt`; `status@broadcast`, canais, parte local vazia e lixo param o
  processamento; em grupo, o autor vem de `participant`/`participantAlt`, e autor inválido vira `""` sem parar.
- **CA03.8 Outro número do bot** (PESSOAL). Mensagem cujo `key.id` está em `mensagem_enviada` de qualquer número, ou
  cujo autor é telefone/LID de algum número cadastrado, é ignorada: sem pendente, sem tratamento. Conferido de novo
  dentro do lock.
- **CA03.9 Pendente** (PESSOAL). Jid sem conversa no número vira pendente (`grupo`/`individual`, apelido do `pushName`
  limpo só em individual); `fromMe` sem conversa não vira pendente; a mesma conversa em outro número não conta
  (garantia 3).
- **CA03.10 Lock por conversa.** Mensagens da mesma conversa são tratadas uma por vez e na ordem de chegada;
  conversas diferentes (outro jid ou o mesmo jid em outro número) não se bloqueiam; o lock não é reentrante; o mapa
  volta a zero quando ninguém segura nem espera; com espera máxima, desiste no prazo sem deixar vaga presa.
- **CA03.11 Eco** (PESSOAL). `fromMe` com `key.id` em `mensagem_enviada` do próprio número é eco e não é tratado;
  `fromMe` sem registro (o celular) também não; a conversa é relida dentro do lock (apagada no meio, não trata).
- **CA03.12 Atendimento.** No ATENDIMENTO, depois do dedupe e do jid, a mensagem vai para o `ProcessadorDoAtendimento`
  com os campos certos, e o caminho do PESSOAL (pendente, lock, tratador) não roda.
- **CA03.13 Token fora do log** (D6). Nenhuma linha de log da aplicação (inclusive o log de acesso, se houver, e as
  exceções) contém o token do webhook ou um `Bearer <valor>`; o caminho aparece com `[token]`.
- **CA03.14 Contrato.** As duas rotas existem com os métodos e parâmetros de `docs/contrato/openapi-python-*.json`.

## Testes exigidos

- Integração por MockMvc (`TesteDeIntegracao`/`TesteBase`), SQLite temporário, `Clock` fixo, com `TratadorDeMensagem` e
  `ProcessadorDoAtendimento` de teste (`@Primary`) que gravam o que receberam e podem bloquear, para CA03.1 a CA03.12;
  CA03.6, CA03.10 e CA03.3 com concorrência real (`CountDownLatch`, 20+ pedidos, `@RepeatedTest`).
- Unitários do `LocksDeConversa` (justiça, não reentrância, limpeza, espera) e dos `Jids`.
- CA03.13 com `OutputCaptureExtension`, token sintético único.
- Portados de `C:\Git\Assistente\tests\webhook\test_spec02_canal.py` (receptor, corpo, dedupe, eco, lock, isolamento,
  outro número do bot, `connection.update`), `tests/test_webhook.py` e a validação de jid de `tests/test_volta1.py` e
  `test_volta2.py`, os que cabem no recorte (a medição conta quantos).
- Dado sintético: instâncias `teste`/`atend-teste`, JIDs `5500000000001@s.whatsapp.net`, LIDs `100000000000001@lid`.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde.
- Paridade com SQLite sintético e a Evolution falsa: os mesmos webhooks (válidos, repetidos, inválidos, de outro perfil,
  inativos, `connection.update`, pendentes) contra o Python e o Java; comparar status e corpo, `webhook_evento`,
  `conversa` (pendentes) e `numero`. No Python, o tratamento real chamaria agente/serviço: a paridade usa só jids sem
  conversa (pendente), `fromMe`, eco, outro número do bot e eventos que param antes do tratamento, e espera o
  processamento terminar antes de comparar o banco.
- `docs/poc-medicao.md` com a seção da fatia 03.
