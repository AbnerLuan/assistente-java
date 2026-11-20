# 11b — Central: pendências, revisão do mês e os envios que a Central dispara

## Objetivo

Completar a integração com a Central depois da 11a: as quatro ferramentas de pendência (to-do, RN-104), a consulta da
revisão de um mês fechado (`central_revisao`) e as duas rotinas de fundo do PESSOAL que mandam mensagem ao dono no
WhatsApp, a dos lembretes das pendências (RN-103) e a das revisões do mês (RN-110).

Com isso o Java cobre o `central.py` inteiro. A Central nunca envia mensagem: o assistente envia **uma vez só**, sob o
lock da conversa, e marca na Central.

Nenhum teste nem script fala com a Central real ou com o WhatsApp real. A Central é falsa no loopback, e a
`EvolutionFalsa` registra o que seria enviado.

## Decisões

- **D1. Recorte** (recomendação, regra de autonomia, 2026-11-20; a divisão está na D1 da 11a). Entram:
  - de `C:\Git\Assistente\central.py`:
    - `_mes_anterior` e `central_revisao` (`:853-875`);
    - as pendências (`:880-985` e `:1019-1080`): constantes, `_unidades_utf16`, `_tem_surrogate_solto`, `_titulo`,
      `_observacao`, `_prioridade`, `_status_pendencia`, `_lembrar_em`, `_id_pendencia`, `_resultado_da_pendencia` e
      as quatro ferramentas. `_hora_local` e `_linhas_das_pendencias` já vieram na 11a;
    - a rotina dos lembretes (`:1081-1327`);
    - a rotina das revisões e a volta (`:1328-1491`);
    - os schemas de `central_revisao` e das pendências (`:1811-1920`) e os executores (`:1939-1946`);
  - de `C:\Git\Assistente\db.py:770-868`: reservas de `central_lembrete` e `central_revisao`, contagem e os dois
    expurgos;
  - de `C:\Git\Assistente\main.py`: a subida e o desligamento da rotina (`:126-134`, `:159-173`) e o prazo
    `PRAZO_LEMBRETES_NO_DESLIGAMENTO` (`:60-63`).

  Somam **~660 linhas** de Python (não vazias, sem comentário e sem docstring), contadas por script:
  - `central.py`: ~572, das quais 110 de schema;
  - `db.py`: ~60;
  - `main.py`: ~30.
- **D2. Ferramentas de pendência** (`central.py:879-1079`).
  - **Ordem em toda ferramenta:**
    1. `_conferir` (11a, D10);
    2. a validação local, sem rede;
    3. o pedido.
  - **`central_pendencia_criar(titulo, observacao, prazo, prioridade, lembrar_em)`**, todos opcionais na assinatura do
    Python (D12 da 11a). `titulo`:
    - não texto, ou vazio depois do `strip()`: `Informe o título da pendência. (código: RN-101)`;
    - `splitlines()` do Python com mais de uma linha: `:907`;
    - caractere `Cc`: `:909`;
    - surrogate solto (categoria `Cs`, ou seja, `char` substituto sem par no Java): `:911`;
    - mais de 200 unidades UTF-16 (o `length()` do Java; emoji vale dois): `:914-915`.

    A ordem das conferências é essa.
  - **`observacao`:**
    - `null` não vai;
    - não texto: `Observação inválida: mande um texto.`;
    - depois do `strip`, surrogate solto dá `:927` e mais de 1.000 unidades dá `:930`;
    - vazia não vai.
  - **`prazo`:** `_data_iso` da 11a. **`prioridade`:** `strip().upper()` em `NORMAL`/`ALTA`, senão `:938`, com `repr`.
    `null` e texto só de espaço não vão.
  - **`lembrar_em`** (`_lembrar_em`, `:949-973`):
    - o texto com `strip` precisa casar `_DATA_HORA` (`:889`) e ser lido pelo `nucleo/FromIsoFormat` da 11a;
    - fuso acima de 18 h em módulo é recusado;
    - qualquer falha dá `Horário do lembrete inválido (<repr>): use AAAA-MM-DDTHH:MM, no horário de Brasília (ex.:
      2026-10-22T08:00), ou com o fuso (2026-10-22T08:00:00-03:00).`;
    - sem fuso, vale `America/Sao_Paulo`;
    - antes de `agora_utc + 60 s` (do `Clock`) dá `O lembrete precisa ser para agora ou depois. (código: RN-103)`
      (`:885`);
    - com fuso, sai o texto original com o 11º caractere trocado por `T`; sem fuso, sai
      `isoformat(timespec="seconds")` com o deslocamento de São Paulo (`2026-10-22T08:00:00-03:00`).
  - O corpo vai na ordem `titulo`, `observacao`, `prazo`, `prioridade` e `lembrarEm`, e o pedido é `POST /pendencias`
    pelo `_gravar` da 11a. A chave, a retentativa, o 409 e o replay são os da D6 e da D7 da 11a.
  - **Saída** (`_resultado_da_pendencia`, `:1019-1028`):
    - 409 reutilizada: `Já estava feito na Central (esta mensagem já tinha sido processada): <descricao>. Chave:
      <chave>. Não repita.`;
    - replay: `Já estava feito na Central (repetição desta mesma mensagem)`;
    - senão, `Criada na Central`;
    - depois vêm `: <descricao ou pendência>.`, ` Id da pendência: <id>.` quando o `id` é inteiro, e ` Chave (para
      central_desfazer): <chave>`.
  - **`central_pendencias(status, ate)`:**
    - `status` passa por `strip().upper().replace(" ", "_")` e precisa estar em `A_FAZER`/`FEITO`/`TODAS` (este manda
      `todas`), senão `:945`;
    - `ate` passa por `_data_iso`;
    - o pedido é `GET /pendencias` pelo `_consultar`;
    - a saída é o `texto` ou `A Central não devolveu o texto da lista.`, e com itens acrescenta `\n\nItens (o id serve
      para concluir ou reabrir):\n` e as linhas.
  - **`central_pendencia_concluir(id)`/`central_pendencia_reabrir(id)`:**
    - `id` pelo `_inteiro` de 1 a 2^63-1, senão `Id da pendência inválido (<repr>): use o número inteiro positivo que
      aparece na listagem (central_pendencias).`;
    - o pedido é `POST /pendencias/<id>/<ação>` **sem corpo**, com `Idempotency-Key` e assinatura `caminho + "null"`;
    - o rótulo do log é `/pendencias/{id}/<ação>`;
    - a saída usa `Feito na Central`.
  - O `operacao` da resposta não é lido: valor novo é aceito (CA19.9).
- **D3. `central_revisao(*, competencia=None)`** (`central.py:853-874`).
  - Primeiro o `_conferir`.
  - Sem competência, ou só espaço, vale o mês anterior a `hoje()` do `Clock` (de janeiro, dezembro do ano anterior).
    Depois passa pelo `_competencia`.
  - O pedido é `GET /revisoes/<competencia>`, com o rótulo `/revisoes/{competencia}`, sem chave e sem consumir número
    do turno.
  - **Resposta:**
    - 404 com `erro` `revisao_inexistente`: `A revisão de MM/AAAA ainda não existe: ela é gerada quando o mês é fechado
      no Fluxo da Central.`;
    - outro 404: `Essa consulta ainda não está disponível na Central.`;
    - ≥ 400: o erro da 11a;
    - senão, o `texto` com `strip`, ou `A Central não devolveu o texto dessa revisão.`;
    - não marca como enviada.
- **D4. Destino dos envios** (`_destino_dos_lembretes`, `central.py:1101-1137`).
  - As rotinas só rodam com URL, token **e** `CENTRAL_NUMERO` não vazios (`lembretes_configurados`). Sem
    `CENTRAL_NUMERO`, o `MEU_JID` não serve de reserva aqui.
  - A cada volta, o destino é recalculado:
    - dono inválido;
    - número principal ausente, inativo ou `desconectado`;
    - conversa do dono ausente, não autorizada ou sem `conversaPermitida`.

    Cada motivo dá o seu WARNING (`:1118`, `:1123`, `:1128` e `:1134`), **no máximo uma vez por hora por motivo**,
    pelo `Monotonico` (`_avisar_de_hora_em_hora`, `:1105-1110`).
  - O envio sai **só** para a conversa do dono no número principal (garantias 3 e 8).
- **D5. Envio sob o lock, uma vez só** (`_enviar_lembrete`/`_enviar_revisao`, `central.py:1171-1194` e `:1358-1376`;
  garantias 7 e 9).
  - **Ordem fixa:**
    1. pega o `LocksDeConversa` de `(numero_id, jid)` e depois a `TravasDeEnvio` do jid com o texto, como a spec 08
       manda;
    2. só então reserva no banco: `INSERT ... ON CONFLICT DO NOTHING`, com `reservado_em` = `agora()` local em
       `isoformat(timespec="seconds")`, o mesmo do `db.agora()`. Reserva que já existia dá `OCUPADO`, sem envio;
    3. envia por `Canais.doNumero(numero).enviarTexto(jid, texto, conversaId)` (spec 08), que grava `mensagem_enviada`
       antes de voltar;
    4. `Envio.ok` dá `ENVIADO` e grava `enviado_em`. `incerto` dá `INCERTO_NO_ENVIO`, e a reserva fica. O resto dá
       `FALHOU`: a reserva é apagada (só se `enviado_em` for nulo), e a próxima volta tenta de novo.
  - Exceção inesperada do canal: WARNING `Lembrete da pendência <id>: o envio falhou com <nome>` (`:1186`) ou `Revisão
    <c>: o envio falhou com <nome>` (`:1368`). A spec 08 não lança em falha de rede, então essa exceção é sempre
    incerta (`_falha_certa`, `:1163-1168`).
  - **Interrupção** (desligamento, D9) no meio do envio vale como o `CancelledError` do Python: a reserva fica como
    está, nada é marcado e a interrupção segue. Ela **não** é tratada como `FALHOU`.
- **D6. Desfecho por reserva** (`_tratar_lembrete`/`_tratar_revisao`, `central.py:1222-1249` e `:1400-1420`).
  - Com reserva já existente:
    - `enviado_em` preenchido: só marca na Central (`MARCADO`);
    - `reservado_em` anterior a `agora - 300 s` (`PRAZO_DE_UM_ENVIO`), por comparação de texto como no Python: WARNING
      `:1232` ou `:1408`, só marca e não reenvia (`MARCADO`);
    - senão, `OCUPADO`, e nada é marcado.
  - Sem reserva:
    - lembretes com 10 ou mais reservas desde `agora - 3600 s` dão `ADIADO` (`LIMITE_LEMBRETES_POR_HORA`). As revisões
      não têm esse limite (têm o da D8);
    - senão, envia (D5): `FALHOU` dá o WARNING `:1243`/`:1415`; `INCERTO_NO_ENVIO` dá `:1245-1246`/`:1417`;
      `ENVIADO` e `INCERTO_NO_ENVIO` marcam na Central.
- **D7. Marcação na Central** (`_marcar_na_central`/`_marcar_revisao_na_central`, `central.py:1197-1215` e
  `:1379-1397`).
  - O pedido é `POST /pendencias/<id>/lembrete-enviado` ou `POST /revisoes/<competencia>/enviada`, **sem corpo, sem
    `Idempotency-Key` e sem ação**. Um timeout aqui é `ErroCentral` simples, não incerto.
  - **Desfechos:**
    - `ErroCentral`: WARNING `:1204`/`:1386`, com a mensagem passada pelo `SemToken`, e nada mais;
    - 404: WARNING `:1208`/`:1390`, e grava `marcado_em` local (a pendência ou a revisão sumiu);
    - outro ≥ 300: WARNING `:1212-1213`/`:1394-1395`, com o texto do erro passado pelo `SemToken`;
    - sucesso: `marcado_em = coalesce(marcado_em, agora())`.
- **D8. Voltas** (`verificar_lembretes_uma_vez`, `verificar_revisoes_uma_vez` e `_volta_da_rotina`, `central.py:1252-1289`,
  `:1423-1490`).
  - **Lembretes:**
    - `GET /pendencias/lembretes`. `ErroCentral` dá o WARNING `Lembretes da Central: <msg sem token>`, e ≥ 300 dá
      `Lembretes da Central: HTTP <n> (<texto sem token>)`. Os dois devolvem 0;
    - para cada item de `itens` (lista, ou nada), na ordem, e sem começar outro com `parar` ligado:
      - a chave é `(id, lembrarEm normalizado)` (`_chave_do_lembrete`, `:1140-1154`): `id` inteiro e positivo e
        `lembrarEm` texto com `strip`. Pelo `FromIsoFormat`, sem fuso vale São Paulo, e a saída é
        `astimezone(UTC).isoformat(timespec="seconds")` (`...+00:00`); ilegível fica cru. Item sem chave dá o aviso
        horário `:1274`;
      - o texto é `Lembrete: <texto ou titulo ou pendência da Central>`, mais `\n<observacao>` se houver (`:1157-1160`);
      - exceção num item dá o WARNING `:1281` e segue para o próximo.
    - Com adiados, o aviso horário `:1287` (`%d adiado(s) ... limite de 10 por hora`).
    - Devolve quantos foram `ENVIADO`.
    - Data que estoura o intervalo 1..9999 do `datetime` na conversão para UTC (`OverflowError`) acontece **fora** do
      try por item no Python e derruba a volta dos lembretes. A volta das revisões segue (log `:1484`), e o Java
      reproduz isso.
    - `id` acima de 2^63-1 falha no item, no `sqlite3` do Python (`OverflowError`). O Java confere o limite e falha o
      item com o mesmo nome no WARNING.
  - **Revisões:**
    1. Só na janela das 08:00 às 21:59 de São Paulo, pelo `Clock`.
    2. Só se passaram 600 s, pelo `Monotonico`, desde a última consulta deste processo. A primeira volta consulta.
    3. Só com destino (D4). O instante da consulta é guardado só depois do destino.
    4. `GET /revisoes/pendentes`, que aceita lista. Erro, ≥ 300 ou corpo que não é lista dão os WARNINGs `:1441`,
       `:1444` e `:1447`, e devolvem 0.
    5. Item válido (`_chave_da_revisao`, `:1344-1355`): `competencia` casando `AAAA-MM` e `geradaEm` texto não vazio,
       com `strip`. Inválido dá o aviso horário `:1453`.
    6. Os itens são ordenados por `(competencia, geradaEm)`, comparando pontos de código, como o `sort` do Python.
    7. Texto vazio dá o aviso horário `:1463`, sem envio nem marcação.
    8. Depois de 3 tentativas novas na volta (`ENVIADO`, `FALHOU` ou `INCERTO_NO_ENVIO`), só seguem os itens que já
       têm reserva (`:1465-1467`).
    9. Exceção num item dá o WARNING `:1471`.
  - **A volta** roda os lembretes e depois as revisões. Um lado com exceção (ERROR `:1484`/`:1490`) não impede o outro,
    e com `parar` ligado as revisões não começam.
- **D9. Laço, subida e desligamento** (`central.py:1292-1326`, `main.py:126-134` e `:159-173`).
  - **Peça:** `central/RotinaDaCentral` (`SmartLifecycle`), só no PESSOAL e só com a D4 configurada na subida
    (`test_ciclo_de_vida_pessoal_sem_configuracao_nao_cria`).
  - **Laço:**
    - numa thread virtual, espera 60 s **antes** de cada volta, inclusive da primeira;
    - roda a volta numa tarefa própria, e exceção da volta só vai ao ERROR `Falha ao verificar os lembretes da
      Central` (`:1304`);
    - uma volta por vez no processo.
  - **Desligamento,** na mesma fase do `DisparoDeLembretes` da spec 08, com os dois prazos correndo juntos:
    1. para de agendar e liga `parar`, para a volta em curso não começar outro item;
    2. espera a volta em curso até `PRAZO_LEMBRETES_NO_DESLIGAMENTO` = 20 s;
    3. passado o prazo, interrompe a volta e grava o WARNING `A volta dos lembretes da Central não terminou em 20 s e foi
       cancelada` (`:1325`).

    A reserva interrompida fica (D5) e não sai de novo na próxima subida: depois de 300 s, só é marcada.
  - **Chave** `assistente.central.tarefas-de-fundo`: padrão `true`, e `false` no `application-test.yml`, como a D9 da
    spec 07 e a D14 da spec 08. Os testes chamam `verificarLembretesUmaVez(parar)`, `verificarRevisoesUmaVez(parar)` e
    `volta(parar)` direto.
- **D10. Banco** (`central/RepositorioDaCentral`, `db.py:770-868`, garantia 2).
  - Tabelas `central_lembrete` e `central_revisao`, sem migração. As consultas são as do Python, inclusive o
    `ON CONFLICT DO NOTHING`, o `DELETE ... AND enviado_em IS NULL` e o `coalesce(marcado_em, ?)`.
  - A reserva guarda o `conversa_id`, mas a chave dela não depende da conversa. Apagar a conversa não reenvia
    (`test_reserva_sobrevive_a_conversa_apagada_e_nao_reenvia`).
  - **Expurgo:** `expurgarLembretes()` apaga as reservas com `marcado_em` anterior a 90 dias, e `expurgarRevisoes()`
    as anteriores a 400 dias. Os dois entram com teste.

    A **chamada diária** (`main.py:74-88`) não entra. Ela vai para a pendência já aberta do expurgo diário (spec 03),
    que ganha estas duas chamadas e os INFOs `Expurgo: <n> lembrete(s) da Central antigos apagados` e `Expurgo: <n>
    revisão(ões) da Central antigas apagadas`. Nada de produção depende disso antes do corte (spec 18).
- **D11. Token** (garantia 5). Todo log das rotinas que leva texto de erro da Central passa pelo `SemToken` da 11a, e o
  `TokenNoLog` troca o valor do token por `***` (11a, D9). O texto enviado ao dono vem da Central (`texto`/`titulo`/
  `observacao` do item) e não passa pelo `SemToken`, como no Python. A Central não manda o token no item.
- **D12. Ferramentas e schemas.** O `exportar_ferramentas_central.py` regrava `central/ferramentas.json` com as 21, na
  ordem do Python: as 16 da 11a, `central_revisao` e as quatro de pendência. Os executores entram no mesmo
  `FerramentasDaCentral`. Os testes parametrizados da 11a passam a cobrir as 21 sem mudança.
- **D13. Paridade** (`scripts/paridade/paridade_central.py --parte b`, portas **19100-19199**):
  - Central falsa 19101;
  - Anthropic falsa 19102;
  - Evolution falsa 19103;
  - Python 19110 e Java 19120.

  Detalhes na Verificação ponta a ponta.
  - Os laços do Python têm intervalo fixo (60 s, e 600 s para as revisões), então cada lado sobe sozinho, espera as
    voltas e é parado antes do outro.
  - A janela das revisões usa a hora real nos dois processos, e o relógio do Python não é controlável de fora. A parte
    das revisões só roda entre 08:00 e 21:59 de São Paulo. Fora dela, o script termina com erro e diz quando rodar: a
    paridade não passa "pulando". As bordas da janela ficam nos testes com `RelogioDeTeste`.
- **D14. Contrato** (D17 da 11a). Os caminhos usados aqui estão no OpenAPI copiado. `lembrete-enviado` e `enviada` não
  declaram `Idempotency-Key` nem corpo (CA34.9 e CA19.10), e o teste confere isso.
- **D15. Herdado.**
  - `Clock` para `agora()`, `hoje()`, `agora_utc()` e a hora de São Paulo; `Monotonico` para os 600 s e o aviso
    horário.
  - Logs com o nome do httpx onde o Python põe `type(e).__name__`.
  - JIDs sintéticos.
  - Nenhuma rota nova.

## Escopo

- `central/`:
  - `PendenciasDaCentral` (as quatro ferramentas e as validações) e `RevisaoDaCentral` (`central_revisao`);
  - `LembretesDaCentral` e `RevisoesDaCentral` (voltas, desfechos e marcação);
  - `RotinaDaCentral` (laço, subida e desligamento);
  - `RepositorioDaCentral`.
- `central/ferramentas.json` com as 21 (D12).
- `CentralFalsa` com `/pendencias/lembretes`, `lembrete-enviado`, `/revisoes/pendentes`, `/revisoes/{c}` e
  `/revisoes/{c}/enviada`.
- Na `EvolutionFalsa`: resultado por envio (ok, 400, 500, silêncio e atraso).
- `scripts/paridade/paridade_central.py --parte b` e o `central_falsa.py` com as rotas acima.
- `docs/poc-medicao.md`: seção da fatia 11b. `docs/pendencias.md`: decisões e a pendência do expurgo atualizada (D10).

## Fora do escopo

- A chamada diária do expurgo (D10, pendência da spec 03).
- `X-Dry-Run`, retry automático e mudança no contrato ou no repo da Central.
- Envio de mídia; qualquer envio fora da conversa do dono no número principal.
- O deploy (spec 18), schema, rota nova e painel.

## Arquivos e interfaces

- **`central/RepositorioDaCentral`**:
  - lembretes: `lembrete(id, em)`, `reservarLembrete(id, em, conversaId)`, `liberarLembrete`, `marcarLembreteEnviado`,
    `marcarLembreteNaCentral`, `lembretesReservadosDesde(String)` e `expurgarLembretes()`;
  - revisões: os mesmos para `revisao(competencia, geradaEm)`, e `expurgarRevisoes()`.
- **`central/LembretesDaCentral`**: `int verificarUmaVez(AtomicBoolean parar)`.
- **`central/RevisoesDaCentral`**: `int verificarUmaVez(AtomicBoolean parar)`.
- **`central/RotinaDaCentral`**: `volta(parar)` e `SmartLifecycle`.
- **Desfechos:** `enum Desfecho { ENVIADO, FALHOU, INCERTO, OCUPADO, MARCADO, ADIADO }`.
- **Propriedades:** `assistente.central.tarefas-de-fundo=true`; no `application-test.yml`, `false`.
- **Tabelas**, sem migração: `central_lembrete` e `central_revisao` (escrita); `numero`, `conversa` e
  `mensagem_enviada` (pela spec 08).
- **Testes:** `ca11b_N_...`, com `// port: <arquivo>::<teste>`.

## Critérios de aceite

- **CA11b.1 Trava** (D13, regra do dono).
  - Na suíte inteira e na paridade, todo envio aparece no registro da `EvolutionFalsa` ou da `evolution_falsa.py`, e
    todo pedido à Central aparece no da `CentralFalsa` ou da `central_falsa.py`.
  - `paridade_central.py --parte b` recusa rodar com URL fora das portas dela e não lê `.env`.
  - Nenhum envio sai para jid que não seja o do dono sintético.
- **CA11b.2 Pendências: oferta e chave** (D2).
  - As quatro ferramentas e `central_revisao` são oferecidas só ao agente com `central`, na conversa do dono no
    principal. Fora dela não são oferecidas, e a execução direta recusa com `central.py:206-207` **antes** de validar,
    sem rede.
  - Criar, concluir e reabrir mandam `Idempotency-Key` `<wa_msg_id>:<n>`. Listar não manda chave nem consome número.
  - A retentativa depois de timeout no mesmo turno reusa a chave, e duas mensagens simultâneas não misturam chaves.
  - Sem mensagem, a chave é aleatória mas presente.
  - O 409 `chave_reutilizada` devolve `Já estava feito na Central (esta mensagem já tinha sido processada): ...`
    (`central.py:1023-1024`).
- **CA11b.3 Pendências: validação local** (D2). Cada entrada dá o texto exato, sem nenhum pedido:
  - `titulo` ausente, vazio, com `\n`, `\u2028`, `\x1c`, `\x07` e surrogate solto (`central.py:904-911`);
  - 200 caracteres com emoji contando dois, e 201 (`:914-915`);
  - `observacao` numérica, com surrogate solto e com 1.001 unidades;
  - prioridade e status inválidos com o `repr` do Python (`:938`, `:945`);
  - `prazo` e `ate` inexistentes (`2026-02-30`);
  - `id` `0`, `-1`, `1.5`, `"abc"`, `true` e `2^63` (`:981-982`).
- **CA11b.4 `lembrar_em`** (D2), com o `RelogioDeTeste` em `2026-10-22T10:00-03:00`:
  - `2026-10-22T11:00` vira `2026-10-22T11:00:00-03:00`;
  - `2026-10-22 11:00:00Z` vira `2026-10-22T11:00:00Z`;
  - `2026-10-22T10:00:30` dá `O lembrete precisa ser para agora ou depois. (código: RN-103)`, por estar a menos de 60 s;
  - `+19:00`, `2026-13-01T08:00` e `amanhã 8h` dão o texto de `central.py:962-963`.
- **CA11b.5 Respostas das pendências** (D2).
  - A criação devolve `Criada na Central: <descricao>. Id da pendência: <id>. Chave (para central_desfazer): <chave>`.
  - O replay devolve `Já estava feito na Central (repetição desta mesma mensagem)`.
  - A listagem com 51 itens mostra 50 e `… e mais 1`, com id, `feita`, observação e lembrete em hora de São Paulo.
  - `operacao` desconhecida é aceita.
  - Os erros 422 com `codigo` `RN-101`/`RN-103` chegam como `<mensagem> (código: RN-10x)`, sem o token.
  - Timeout, conexão recusada, queda, 5xx e JSON inválido seguem o CA11a.5 e o CA11a.6.
- **CA11b.6 `central_revisao`** (D3).
  - Sem competência, com `hoje()` em `2026-01-15`, pede `/revisoes/2025-12`.
  - Com `2026-09` e `texto` de 1.500 caracteres com emoji, devolve o texto inteiro.
  - 404 `revisao_inexistente` dá `A revisão de 09/2026 ainda não existe: ...`, e outro 404 dá `central.py:871`.
  - `2026-13` dá o erro de competência sem rede.
  - Não manda `Idempotency-Key`, não consome numeração do turno e não chama `/enviada`.
- **CA11b.7 Envio do lembrete sob o lock** (D5, garantia 9). Com um item `{"id": 7, "texto": "Pagar IPVA",
  "observacao": "cota única", "lembrarEm": "2026-10-22T11:00:00Z"}`, a volta:
  - reserva antes do envio;
  - com o lock da conversa e a trava de envio seguros, faz um `sendText` para o jid do dono com `Lembrete: Pagar
    IPVA\ncota única`;
  - grava `mensagem_enviada` antes de soltar o lock, depois `enviado_em`, e depois chama `POST
    /pendencias/7/lembrete-enviado` sem corpo e sem `Idempotency-Key`, com `marcado_em`;
  - devolve 1.

  Uma resposta longa segurando o lock da conversa atrasa o lembrete, e não o contrário (lock de outra conversa não
  espera).
- **CA11b.8 Nada sai duas vezes** (D5, D6, garantia 7).
  - A mesma pendência com `lembrarEm` em `...T08:00:00-03:00` e `...T11:00:00Z` envia uma vez.
  - Duas voltas concorrentes, com a primeira `certa`, `ok` ou `incerta`, nunca marcam envio em andamento nem enviam
    duas vezes (`test_duas_voltas_concorrentes_nunca_marcam_envio_em_andamento`).
  - Envio `incerto` (500 ou silêncio na Evolution) não reenvia e marca. Envio recusado (400) libera a reserva e
    reenvia na próxima volta.
  - Reserva com `enviado_em` e marcação falha só remarca.
  - Reserva sem desfecho há 301 s só marca, com o WARNING `central.py:1232`. Com 299 s, dá `OCUPADO`.
  - O processo reiniciado (bean novo) com a reserva no banco não reenvia.
- **CA11b.9 Limite** (D6). Com 12 itens novos, envia 10 e adia 2, com o WARNING `Lembretes da Central: 2 adiado(s) para
  a próxima hora, limite de 10 por hora` uma vez por hora. Com o relógio uma hora à frente, envia os 2.
- **CA11b.10 Central fora do ar ou malformada na rotina** (D7, D8).
  - Timeout, recusa e 500 no `GET /pendencias/lembretes` dão o WARNING `central.py:1263`/`:1266` sem o token e
    devolvem 0, sem envio.
  - `itens` que não é lista, item sem `id`, `id` `0`, `true` ou `"7"`, e `lembrarEm` vazio são ignorados, com o aviso
    `:1274` uma vez por hora.
  - Exceção num item não segura os outros.
  - Falha no `lembrete-enviado`: timeout, 500 e 409 dão só WARNING, e a próxima volta remarca. 404 marca localmente.
  - Ecoar o token na mensagem de erro não leva o token ao log.
  - `lembrarEm` que estoura o `datetime` para a volta dos lembretes, mas as revisões rodam (D8).
- **CA11b.11 Revisões** (D8), com o `RelogioDeTeste`:
  - às 07:59 e às 22:00 de São Paulo não consulta; às 08:00 e às 21:59, consulta;
  - duas voltas em 599 s consultam uma vez, e em 600 s, duas;
  - 5 revisões pendentes, fora de ordem, saem em ordem de `(competencia, geradaEm)`, três na primeira consulta e duas
    na seguinte;
  - item com `competencia` `2026-9`, `../x` ou sem `geradaEm` é ignorado, com aviso horário;
  - texto vazio não é enviado nem marcado;
  - corpo que não é lista dá `central.py:1447`;
  - revisão regerada (`geradaEm` novo, `atualizada: true`) sai de novo;
  - o envio segue o CA11b.7 e o CA11b.8 com `central_revisao` e `POST /revisoes/<c>/enviada`.
- **CA11b.12 Destino** (D4). Sem `CENTRAL_NUMERO`, com número principal inativo ou `desconectado`, ou com a conversa
  do dono ausente ou não autorizada, nada é enviado nem consultado, com o WARNING do motivo uma vez por hora. Nenhum
  envio vai para outra conversa, outro número ou grupo.
- **CA11b.13 Laço e desligamento** (D9).
  - O laço espera o intervalo antes da primeira volta e sobrevive a exceção da volta.
  - O desligamento com um envio em curso de 2 s termina o envio, marca e não começa o próximo item.
  - Com prazo de 1 s e envio de 5 s, a volta é interrompida, grava o WARNING `central.py:1325` e não reenvia na volta
    seguinte.
  - `parar` ligado antes da volta não começa nenhum item.
  - No ATENDIMENTO não há rotina, ferramenta nem consulta.
  - No PESSOAL sem uma das três variáveis, a rotina não é criada.
- **CA11b.14 Expurgo** (D10). `expurgarLembretes()` apaga só os marcados há mais de 90 dias, e `expurgarRevisoes()` só
  os marcados há mais de 400. Os sem `marcado_em` ficam.
- **CA11b.15 Contrato** (D14). Os 5 `test_ca34_9_*` e os 4 `test_ca19_10_*` passam sobre o OpenAPI copiado: caminhos,
  métodos, `RevisaoItem`, ausência de `Idempotency-Key` e de corpo nas marcações, e o corpo da criação dentro do
  `PendenciaRequest`.
- **CA11b.16 Paridade** (D13). `paridade_central.py --parte b`, dentro da janela, termina com `TOTAL DIFERENÇAS: 0`.

## Testes exigidos

- **Unitários:** validações das pendências, `_chave_do_lembrete`, `_chave_da_revisao`, texto do lembrete e
  `_mes_anterior`.
- **Integração** (`TesteDeIntegracao`, profile `test`):
  - `CentralFalsa` (11a) com as listas de lembretes e revisões e as marcações;
  - `EvolutionFalsa` com resultado e atraso por envio;
  - `RelogioDeTeste` e `MonotonicoDeTeste`;
  - concorrência com threads reais.

  A volta é chamada direto (D9). O desligamento é testado pelo `stop()` do `SmartLifecycle` com prazo configurável no
  teste.
- **Portados de `C:\Git\Assistente\tests\`** (por função `test_`, sem expandir o `parametrize`):
  - `agente/test_spec19_pendencias_central.py`: **122** de 126. Os 3 `test_ca19_9_resumo_*` foram para a 11a, e
    `test_guia_explica_pendencias_e_lembrete` lê o guia do Python e não se porta;
  - `agente/test_spec34_revisao_central.py`: **91** (todos). Os de ciclo de vida do ATENDIMENTO viram contexto com
    `PERFIL=ATENDIMENTO`, e a recusa de `CENTRAL_*` reaproveita o teste do `nucleo/Perfil` da spec 04;
  - `agente/test_contrato_central.py`: **5** (`test_ca34_9_*`).

  Somam **218 portados**.
- **Dado sintético:** dono `5500000000001`, `CENTRAL_NUMERO=5500000000001`, ids de pendência de 1 a 99 e textos
  inventados.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01-11a.
- **`scripts/paridade/paridade_central.py --parte b`**:
  - **Portas** 19100-19199: Central falsa 19101, Anthropic falsa 19102, Evolution falsa 19103, Python 19110 e Java
    19120.
  - **Ambiente:** o mesmo da 11a, com `CENTRAL_NUMERO=5500000000001` e `assistente.central.tarefas-de-fundo=true` no
    Java.
  - **Recusa rodar** fora das portas, com `.env` ou fora da janela das 08:00 às 21:59 de São Paulo (D13).
  - **Ferramentas, pelo laço** e pelo roteiro da Anthropic falsa, como na 11a:
    - criar com cada forma de `lembrar_em`;
    - os erros locais do CA11b.3;
    - listar com 51 itens;
    - concluir, reabrir, 409 e replay;
    - `central_revisao` com e sem competência, e os dois 404.

    Compara os pedidos à Central, os `tool_result` e o `tools` com as 21 iguais.
  - **Rotinas:** cada lado sobe sozinho com o mesmo seed. A Central falsa serve:
    - 12 lembretes: dois iguais em formatos diferentes, um sem id, um com `lembrarEm` ilegível, um cujo envio a
      Evolution falsa recusa (400) e um que fica em silêncio (`incerto`);
    - 5 revisões fora de ordem, uma sem texto e uma com competência inválida;
    - `lembrete-enviado` com 404 numa pendência e 500 noutra.

    O script espera duas voltas de lembretes (~130 s) e uma consulta de revisões, e para o lado. Depois zera a falsa e
    roda o outro lado.
  - **Compara:**
    - a sequência de pedidos à Central (método, caminho, cabeçalhos e corpo);
    - os `sendText` (número e texto, em ordem);
    - as tabelas `central_lembrete`, `central_revisao` e `mensagem_enviada`, com os horários normalizados;
    - os WARNINGs dos dois lados, por texto, sem horário.
- **`docs/poc-medicao.md`, seção "Fatia 11b: pendências, revisão do mês e envios da Central"**, com:
  - suíte e paridade (passos, voltas e diferenças);
  - tamanho contra ~660 linhas de Python;
  - portados contra novos;
  - achados e divergências aceitas;
  - etapas com relógio e tokens;
  - o fator por linha, comparado com a 11a e a 08 (envio sob lock).
