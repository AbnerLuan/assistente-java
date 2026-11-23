# 16 — ATENDIMENTO: envio em massa (lotes, trabalhador, prévia, pausar, retomar e cancelar)

## Objetivo

Portar para Java o envio em massa do ATENDIMENTO (spec 26 do Python): o mesmo texto a uma lista de telefones, um de
cada vez, com intervalo aleatório, só dentro de uma janela de horário e com teto por número por dia. Ao fim da 16, a
tela "Envio em massa" do painel Angular, sem mudança, funciona contra o Java: prévia da lista, criação do lote,
acompanhamento, pausa, retomada e cancelamento. O trabalhador que envia os itens roda no Java com todo o estado no
banco e sobrevive a reinício sem mandar a mesma mensagem duas vezes ao mesmo destinatário.

Este é o caminho de maior risco de mandar WhatsApp de verdade. Nenhum teste, script ou paridade fala com a Evolution
real: só a `EvolutionFalsa` no loopback, que registra cada `sendText` (CA16.1).

## Decisões

- **D1. Recorte numa spec só** (recomendação, regra de autonomia, 2026-11-20). O recorte soma **~591 linhas** de
  Python, contando linhas não vazias, sem comentário e sem docstring (o mesmo script da 12 a 15). Fica abaixo do teto de
  ~900, então não há 16a/16b.
  - `C:\Git\Assistente\modulos\atendimento\envio_massa.py` inteiro, 481 linhas: telefones e prévia (`:75-139`),
    validação (`:142-176`), criar, listar, detalhe, pausar, retomar e cancelar (`:179-336`), estado do lote
    (`:339-382`), janela, teto e recuperação (`:385-463`), um envio (`:466-608`) e o trabalhador (`:611-649`).
  - `rotas_envio.py` inteiro, 78 linhas: `PreviaIn`, `LoteIn` e as 7 rotas.
  - `canal.py:324-353`, 25 linhas: `verificar_whatsapp`, mandado para cá pela D2 da spec 08 (o único chamador é o
    envio em massa) e `TIMEOUT_VERIFICAR = 10` (`canal.py:34`).
  - `main.py:144-153` e `:183-185`, 7 linhas: a subida do trabalhador só no ATENDIMENTO e o `encerrar` no desligamento.
- **D2. `tarefas.py` não tem nada do envio em massa.** O pedido manda trazer "o que sobrar de `tarefas.py` que seja do
  envio em massa". Conferido função por função: o arquivo inteiro é dos comandos do colaborador (spec 27 do Python).
  Já foi repartido entre a 12a (`numero_de_comandos`, `jid_e_do_numero_de_comandos`), a 13b (o resto, D2 da 13b) e a
  14 (`normalizar_autorizados`, `autorizados_json`). Nada vem para a 16.
- **D3. O que já está no Java (ou nas specs anteriores) e só é reaproveitado, sem duplicar regra:**
  - **14:** `EnvioPeloPainel.enviarNaConversa(conversa, numero, texto, registrar, espera, reservar)` (`envio.py:109-134`)
    e `Recusa` com os códigos `conversa_nao_autorizada`, `numero_indisponivel` e `conversa_ocupada`;
    `EnvioPeloPainel.validarTexto` e `validarChave` (`envio.py:68-89`). A 16 não toca em `envio.py`.
  - **12a:** `EstadoDaConversa.registrarEnvioEmMassa(conversa, numero, texto, waMsgId, loteId, dentro)`
    (`estado.py:306-323`), `abrirConversa`, `linha` e `garantirLinha`; `BloqueiosDeContato.bloqueado`;
    `ComandosDoAtendente.formasDoTelefone` (`comandos.py:40-48`); `Retencao` (o expurgo de 90 dias dos lotes
    encerrados, `retencao.py:91`, e a exclusão por titular dos itens, `retencao.py:173-174`); `@NoPerfilAtendimento`;
    a chave `assistente.atendimento.tarefas-de-fundo`.
  - **08:** `Canais.doNumero`, `CanalDoNumero`, `CanalEvolution`, `Envio(ok, waMsgId, incerto, recusado)` com a
    classificação da D4 da 08, `TravasDeEnvio`, `LocksDeConversa` (com espera e `ConversaOcupada`), o registro em
    `mensagem_enviada` e a conferência `_de_outro_perfil`.
  - **06:** `RepositorioDeConversas.conversaPorJid(numeroId, jid)`; `JsonDoPython` para o formato cru.
  - **04/05:** `CatalogoDePermissoes` (já tem `atendimento_envio_massa` com as 7 rotas, `permissoes.py:121-129`),
    `Pydantic`, `CorpoDoPedido`, `AuditoriaDeEscritas`, `@SoNoAtendimento`, `Sessao` (quem criou).
  - **07:** `nucleo/Monotonico` e o `MonotonicoDeTeste` que anda junto com o `RelogioDeTeste`.
  - **03:** `webhook/Jids.telefoneDoJid` (o `telefone_do_jid` do `verificar_whatsapp`).
- **D4. Trava absoluta: nenhum WhatsApp real.** Regra do dono, sem exceção, reforçada aqui porque um lote de 500
  telefones é o pior caso possível de envio indevido.
  - Nos testes, a Evolution é a `EvolutionFalsa` no loopback (porta efêmera), que registra cada pedido (caminho,
    instância, corpo) e responde como a Evolution. Ela ganha `POST /chat/whatsappNumbers/{instancia}` (D9).
  - **Trava dupla na subida**, além da do canal da 08 (D16 da 08):
    - o `TrabalhadorDoEnvioEmMassa`, ao subir com `assistente.sem-rede=true` (o profile `test` já a define), confere
      que o host de `assistente.evolution-url` é `127.0.0.1` ou `localhost` e, se não for, derruba a subida com
      `Envio em massa: assistente.evolution-url fora do loopback com assistente.sem-rede=true; a subida foi recusada`
      (sem o valor da URL);
    - `assistente.atendimento.tarefas-de-fundo=false` no profile de teste (12a), então o laço nunca roda sozinho nos
      testes: eles chamam `ciclo()`.
  - Telefones sempre sintéticos (`55119000000NN`, `5542911110000`, `5542922220000`, DDD 31 só nos casos de nono
    dígito), como os do Python.
  - A paridade recusa rodar fora do loopback e confere, no fim, que todo `sendText` recebido pela falsa foi para um
    telefone do seed (D15).
- **D5. Ritmo: o `Clock` decide quando, o `Monotonico` decide o passo do laço.**
  - **`Clock`** (tudo o que fica gravado e sobrevive a reinício, como o `relogio.agora()` do Python): `proximo_envio_em`,
    `reservado_em`, `enviado_em`, a janela (hora local do processo, `envio_massa.py:388-396`), o teto do dia
    (`relogio.hoje()`, `:399-407`) e o prazo de 300 s do item `enviando` (`:410-418`). O texto gravado é
    `LocalDateTime.now(clock)` em segundos, `AAAA-MM-DDTHH:MM:SS`, e as comparações são de texto, como no SQL do Python.
  - **`Monotonico`** (o que só vive no processo): a pausa de `CICLO_S = 5` s entre dois ciclos (`:638`) e o prazo do
    `encerrar` no desligamento (`:641-649`). O Python usa o `asyncio.sleep` e o `asyncio.wait(timeout=)`; o Java usa a
    interface `atendimento/envios/PausaDoTrabalhador` (`esperar(Duration)`, com `LockSupport.parkNanos` contra o
    `Monotonico` na produção) e um prazo contado no `Monotonico`.
  - **Sorteio injetável:** o `_aleatorio = random.SystemRandom()` (`:61`) vira a interface `Sorteio.randint(a, b)`
    (`[a, b]` inclusivo), com `SecureRandom` na produção. Os testes trocam pelo `SorteioDeTeste`, porte da classe
    `Aleatorio` dos testes do Python (`randint(0, x)` devolve `zero`, os outros devolvem `intervalo` ou o mínimo, e as
    chamadas ficam registradas). A **ordem das chamadas** é a do Python: uma em `criar` (`:221`), uma em cada
    `_agendar_aleatorio` (`:357`), uma em cada adiamento por janela ou teto (`:454`) e uma em `retomar` (`:310`).
  - **Sem sleeps reais nos testes:** nenhum `Thread.sleep`, nenhum `CICLO_S` real. O tempo anda pelo `RelogioDeTeste`
    (`avancar`, `definir`); o laço anda pela `PausaDeTeste`, que não dorme e conta as voltas; a espera por um envio em
    curso é por trava (`CountDownLatch`) da `EvolutionFalsa` no modo "segura". Prazo só aparece como teto de espera de
    trava, nunca como o que faz o teste passar.
- **D6. Concorrência e atomicidade iguais às do asyncio** (D6 da 12a e da 14). O Python é de uma thread só, e cada
  trecho sem `await` é atômico. No Java, cada um vira **uma transação `BEGIN IMMEDIATE`** na conexão única, e nenhuma
  conexão fica segura durante HTTP:
  - `criar` inteiro, da busca pela chave à inserção dos itens (`:200-227`): duas requisições com a mesma chave dão um
    201 e um 200; duas chaves no mesmo número dão um 201 e um 409 `lote_ativo_no_numero`;
  - `pausar`, `retomar` e `cancelar`, cada um com a leitura do lote e a escrita juntas;
  - no ciclo: `recuperar_vencidos` (`:410-418`), `pausar_desconectados` (`:421-426`) e, por lote candidato, a decisão de
    `_devidos` com o compare-and-set de `_tomar` (`:429-463`);
  - no envio de um item: a leitura de lote, número e item antes da verificação; depois da verificação, o trecho de
    `bloqueado`, `conversa_por_jid`/`abrir_conversa`, `linha`, `_pular` e o `UPDATE` de `jid`/`conversa_id`
    (`:501-517`); o `reservar` sob o lock (`:519-527`); o `registrar` dentro da transação do `registrarEnvioEmMassa`;
    `_desfecho` (`:562-588`), `_recusa` (`:549-559`) e `_depois_do_erro` (`:591-598`).
  - O ciclo processa os lotes devidos **em paralelo, um item por lote**, cada um numa thread virtual
    (`asyncio.create_task`, `:622-628`), e espera todos. `_em_curso` vira um conjunto concorrente de `Future`.
  - O lote é tomado por compare-and-set em `proximo_envio_em` (`:429-435`) e o item por `UPDATE ... WHERE estado =
    'pendente' AND EXISTS (lote em_andamento)` (`:519-527`). Isso vale entre threads e entre processos (D10).
- **D7. Idempotência por destinatário (garantia 7).** Cada item sai **no máximo uma vez**:
  - `UNIQUE (lote_id, telefone)` no schema (migração 0013) e a normalização que deduplica antes de gravar;
  - toda transição do item é guardada pelo estado de origem (`_fim_do_item`, `:376-382`): nunca volta nem repete;
  - um item `enviando` só volta a `pendente` quando a conexão **nem abriu** (`Envio` com `ok`, `incerto` e `recusado`
    falsos, `:578-587`), isto é, quando nada saiu. Abortar ou interromper um envio em curso **nunca** é classificado
    assim (D8);
  - um item `enviando` deixado para trás vira `incerto` com motivo `interrompido` depois de 300 s e nunca é reenviado
    (`:410-418`);
  - o `wa_msg_id` da Evolution fica no item e na `mensagem`, e a `mensagem_enviada` gravada pelo canal antes de soltar
    o lock faz o eco `fromMe` ser ignorado (garantia 9, CA16.11).
- **D8. Cancelamento e desligamento.**
  - O `CancelledError` do Python vira a interrupção da thread virtual mais o `abort()` do pedido HTTP em curso, pelo
    `Cancelavel` do `ClienteHttp` (D6 da 12b). **Depois do cancelamento nada é gravado**: o item fica `enviando`, como
    no Python (`:641-649`), e a próxima subida o recolhe como `incerto` passado o prazo.
  - O desligamento é o `stop()` de um `SmartLifecycle` (`TrabalhadorDoEnvioEmMassa`), na fase depois do agendador
    (12b) e dos comandos (13b), como `main.py:177-185`: para o laço, espera os envios em curso até `PRAZO = 20` s
    (`PRAZO_LEMBRETES_NO_DESLIGAMENTO`, `main.py:63`) contados no `Monotonico`, e cancela o resto.
  - Nenhuma vaga de `LocksDeConversa` nem trava de `TravasDeEnvio` fica presa depois de cancelar (o `assert
    locks.quantos() == 0` da fixture do Python).
- **D9. `verificarWhatsapp` no canal** (`canal.py:324-353`). `CanalDoNumero.verificarWhatsapp(List<String>)` devolve
  `Map<String, String>` ordenado (telefone para jid, ou `null`):
  - `POST {url}/chat/whatsappNumbers/{instancia}` com `{"numbers": [...]}`, header `apikey`, timeout por leitura de
    10 s, sem retry;
  - status fora de 2xx lança; corpo que não é lista lança (`resposta inesperada ao verificar telefones`, `:340`), nunca
    vira "ninguém tem WhatsApp";
  - itens que não são objeto são ignorados; só conta `exists` igual a `true` (o bool JSON, não `"true"` nem `1`) com
    `jid` que passa no `telefoneDoJid`; a chave é `number` só com dígitos ASCII ou, sem ele, o telefone do jid;
  - com um telefone e uma resposta só, o jid achado vale mesmo se o `number` vier sem o nono dígito (`:350-352`);
  - instância do outro perfil lança **sem chamar**, com o ERROR da 08 e a ação `verificar telefones` (`:327-328`).
- **D10. Dois trabalhadores ao mesmo tempo** (dois processos no mesmo SQLite, ou dois `ciclo()` concorrentes). O
  Python garante um envio por item pelo compare-and-set (`test_ca26_5_dois_*`). O Java herda a mesma garantia pelo SQL
  e prova com threads reais. Não se cria trava em memória extra: a garantia tem de valer também entre processos.
- **D11. Telefones** (`envio_massa.py:78-135`).
  - Os dígitos são só `0-9` ASCII (`re.sub(r"[^0-9]", "", ...)`): `٣` e outros dígitos Unicode somem.
  - O valor em branco depois do `strip()` do Python (espaços Unicode inclusos, `PythonTexto`) é ignorado em silêncio.
  - O valor recusado volta cortado em 40 pontos de código (`str(valor)[:40]`), nunca em unidades UTF-16.
  - Os telefones do bot são os de **todos** os números com `telefone` gravado, em todas as formas de
    `formasDoTelefone` (`:101-108`).
- **D12. Formato da resposta igual ao do Python** (garantia 1), comparado em texto cru na paridade:
  - **lote** (`_saida`, `:246-254`), nesta ordem: `id`, `numero_id`, `numero_apelido`, `nome`, `estado`, `pausa_motivo`,
    `proximo_envio_em`, `intervalo_min_s`, `intervalo_max_s`, `janela_inicio`, `janela_fim`, `falhas_seguidas`, `login`,
    `criado_em`, `encerrado_em`, `total` e `contagens`;
  - **detalhe** (`:285-286`): o lote, mais `texto`, `itens` e `proxima_pagina`. Cada item: `ordem`, `telefone`,
    `estado`, `motivo`, `tentativas`, `conversa_id`, `enviado_em`;
  - **`contagens`**: `{estado: n}` na ordem em que o `GROUP BY lote_id, estado` devolve as linhas. O Java acrescenta
    `ORDER BY lote_id, estado`, que é a ordem do índice `ix_atendimento_envio_item_fila` usado pelo Python; a paridade
    em texto cru confirma. Se divergir, vale a ordem do Python;
  - **prévia** (`rotas_envio.py:66-68`): `validos`, `invalidos` (`[{valor, motivo}]`), `duplicados`, `do_bot` e
    `duracao_estimada_s`;
  - `duracao_estimada_s` é o `round()` do Python, **arredondamento bancário**: `round(q * (min + max) / 2)`. Com
    `q=1, 30, 41` dá 36 (35,5 vai para o par), e com `q=1, 30, 43` dá 36 (36,5 vai para o par);
  - JSON compacto, UTF-8 sem escape (o `JSONResponse` do Starlette), como a D8 da 14.
- **D13. Ordem das validações igual à do FastAPI.**
  1. O 422 do caminho, da query e do corpo, numa lista só, com `extra_forbidden` por último, só com `loc`, `msg` e
     `type` (sem `input`: é isso que garante o "sem eco" de CA26.13).
  2. As regras de `criar`, na ordem do código (`:190-215`): `validar_chave` **antes** de `validar_texto` (o inverso da
     rota da 14), aceite, intervalo, janela, nome, a chave já existente (antes da lista e do número), a lista
     normalizada, e por fim número e lote ativo dentro da transação.
  3. Na prévia (`rotas_envio.py:61-65`): intervalo, depois número. A janela não é validada.
- **D14. Perfis, permissões e auditoria** (D11 da 14, reaplicada).
  - Os beans novos levam `@NoPerfilAtendimento`; as rotas levam `@SoNoAtendimento`. No PESSOAL, toda rota do recorte dá
    404 `{"detail": "Not Found"}` antes do token, mesmo com a função gravada no banco, e o trabalhador nem existe.
  - `atendimento_envio_massa`: `ver` para `GET /envios` e `GET /envios/{id}`; `editar` para a prévia, a criação e as
    três transições. Quem só tem `atendimento_envio` (o envio pela conversa da 14) recebe 403.
  - Toda escrita grava `painel_auditoria` com o status real, inclusive 4xx. O `alvo` leva só os ids do caminho
    (`{"id": n}` nas transições; nada no `POST /envios` e na prévia), nunca o corpo nem telefone.
  - Quem criou: `usuario_id` e `login` da sessão; o dono grava `usuario_id = null` e `login = 'master'`
    (`rotas_envio.py:73`).
- **D15. Paridade** em `scripts/paridade/paridade_envio_massa.py`, portas **19600-19699**. Os detalhes estão na
  Verificação. Como o script não controla o `Clock` nem o `Monotonico` dos processos, ele **puxa o lote** pelo banco
  (`UPDATE atendimento_envio_lote SET proximo_envio_em = <agora - 1 s>`) e espera o ciclo de 5 s do próprio servidor.
  Os casos de borda de tempo (300 s, virada de janela e de dia, intervalo sorteado) ficam só nos testes com o relógio de
  teste, como a D15 da 07.
- **D16. Logs** com o texto do Python e `getSimpleName()` no lugar de `type(e).__name__`:
  - INFO `Envio em massa: lote <id> criado com <n> destinatário(s) no número <numero_id>` (`:228-229`);
  - WARNING `Envio em massa: a verificação de telefone falhou no lote <id> (<Exceção>)` (`:498`);
  - ERROR com a pilha `Envio em massa: falha inesperada no lote <id>` (`:606`), `Envio em massa: falha ao recolocar o
    lote <id>` (`:598`) e `Envio em massa: falha no ciclo do trabalhador` (`:637`);
  - os da 12a (`estado.py:322`), da 14 (`envio.py:130-131`) e da 08 (envio e outro perfil).

  Nunca vão para o log, para o corpo de resposta, para `painel_auditoria`, `atendimento_evento` nem
  `mensagem_enviada`: o texto do lote, os telefones, o token, a `apikey` da Evolution e a mensagem da exceção.
  **Divergência conhecida, herdada:** o ERROR de falha do `sendText` da 08 (`canal.py:209`) leva o jid. O Python marca
  isso como `xfail(strict=True)` (pendência 3 da spec 26 do Python); o Java segue o Python e o teste portado documenta o
  comportamento atual (CA16.19).
- **D17. Testes portados com troca de preparo** (D14 da 14).
  - O `CanalFalso` do Python vira a `EvolutionFalsa` com roteiro (`whatsappNumbers` por telefone, `sendText` por
    resultado). O `script` (fila de `Envio` devolvidos) vira o roteiro da falsa: 2xx com `key.id`, 4xx (recusado), 5xx
    (incerto), fechar a conexão depois do pedido (incerto) e `segura` (até o teste soltar).
  - **A exceção é o envio cuja conexão nem abre** (`Envio(False, None)` puro): com uma URL só, a falsa não consegue
    recusar a conexão do `sendText` e aceitar a do `whatsappNumbers`. Para os 4 testes desse caso
    (`test_ca26_10_falha_de_conexao_*`, `conexao_falha_duas_vezes_*`, `test_ca26_13_logs_*` e
    `test_ca26_10_canal_real_conexao_que_nao_abre_*`), o teste usa `CanaisComRoteiro`, um `@Primary` só de teste que
    delega ao canal real e devolve o `Envio` roteirizado no `enviarTexto`. Continua sem rede fora do loopback. Para o
    canal real, o caso é coberto com a falsa desligada (porta fechada) só no `enviarTexto` direto (CA08.3).
  - `asyncio.run(ciclo())` vira `trabalhador.ciclo()`; `asyncio.gather` de três ciclos vira três threads com uma
    barreira; `rodar()` com `CICLO_S=0.01` e `sleep(0.3)` vira `rodar()` com a `PausaDeTeste` parando depois de N
    voltas.
  - Os testes que leem arquivos do Python (migração 0013) não se portam. O que confere que o módulo não importa o
    cliente da Anthropic vira uma varredura do código Java do pacote.

## Escopo

- **Rotas** (`atendimento/envios/EnviosController`), iguais a `docs/contrato/openapi-python-atendimento.json`:
  - `GET /api/atendimento/envios?numero_id=&estado=&limite=` (`estado` em `em_andamento|pausado|cancelado|concluido`,
    `limite` 1..200, padrão 50), ordem `l.id DESC`;
  - `POST /api/atendimento/envios/previa` com `PreviaIn`;
  - `POST /api/atendimento/envios` com `LoteIn`, 201 (novo) ou 200 (mesma chave), corpo do detalhe com `limite=1`;
  - `GET /api/atendimento/envios/{id}?limite=&depois_de=` (`limite` 1..200, padrão 50; `depois_de` ≥ -1, padrão -1);
  - `POST /api/atendimento/envios/{id}/pausar`, `/retomar` e `/cancelar`, com o detalhe (`limite=1`).
- **Modelos** (`ModelosDoEnvio`, lidos pelo `Pydantic`, `extra="forbid"`):
  - `PreviaIn`: `numero_id` (`Id`), `numeros` (lista de texto de até 40, até 2000 itens), `intervalo_min_s` e
    `intervalo_max_s` (`StrictInt`, padrões 30 e 200);
  - `LoteIn`: `chave` (≤ 128), `numero_id`, `nome` (≤ 200 ou `null`), `texto` (≤ 16384), `numeros`, `intervalo_min_s`
    e `intervalo_max_s` (`StrictInt`, obrigatórios), `janela_inicio` e `janela_fim` (≤ 5) e `aceite` (`StrictBool`).
- **Regra** (`EnvioEmMassa`): `normalizar`, `duracaoEstimadaS`, `validarJanela`, `validarIntervalo`,
  `numeroEmCondicoes`, `criar`, `listar`, `detalhe`, `pausar`, `retomar`, `cancelar`, `enviadosHoje`, com as constantes
  de `:25-58` e `ErroEnvio(codigo, status)`.
- **Telefones** (`TelefonesDoEnvio`): `umTelefone`, `telefonesDoBot` (D11).
- **Trabalhador** (`TrabalhadorDoEnvioEmMassa`, `SmartLifecycle`): `recuperarVencidos`, `pausarDesconectados`,
  `tomar`, `devidos`, `enviarProximo`, `pular`, `recusa`, `desfecho`, `depoisDoErro`, `processar`, `ciclo`, `rodar`,
  `encerrar`, mais `Sorteio`, `PausaDoTrabalhador` e a trava da D4.
- **Canal:** `CanalDoNumero.verificarWhatsapp` e a implementação no `CanalEvolution` (D9).
- **Testes:** a `EvolutionFalsa` (Java) e `scripts/paridade/evolution_falsa.py` ganham `whatsappNumbers` com roteiro e
  o modo `segura` no `sendText`; `SorteioDeTeste`, `PausaDeTeste`, `CanaisComRoteiro`; os portados (Testes exigidos).
- **Paridade e medição:** `scripts/paridade/paridade_envio_massa.py` e a seção da fatia 16 no `docs/poc-medicao.md`.

## Fora do escopo

- `envio.py` e a rota `POST /conversas/{id}/mensagens` (14); qualquer mudança em `enviarNaConversa`.
- `registrar_envio_em_massa`, abrir conversa, bloqueio, silenciada e o tratamento do eco no webhook (12a): aqui só se
  chamam. A retenção e a exclusão por titular (12a e 14): aqui só os testes de regressão das tabelas do lote (CA16.20).
- O agendador (12b, D2 da 12a), a assistente técnica (17), o gateway e o envelope do pedido (13a). O teste
  `test_ca25_12_v2_envelope_do_pedido_e_previa_*` que a D2 da 15 apontou "para a 16" não é do envio em massa: monta o
  envelope do pedido (`gateway.montar_envelope`) e a prévia dos indicadores; fica com a 13a e a 15 (pendência aberta).
- `tarefas.py` (D2). Envio de mídia em massa (o Python não tem). Mudança de schema, do painel ou do contrato.
- Tirar o jid do ERROR de falha do `sendText` (D16): seria mudar o Python primeiro.

## Arquivos e interfaces

- **`atendimento/envios/`** (pacote novo; todo bean leva `@NoPerfilAtendimento`, toda rota `@SoNoAtendimento`):
  - `EnviosController`, `ModelosDoEnvio` (`PreviaIn`, `LoteIn`), `EnvioEmMassa`, `TelefonesDoEnvio`, `ErroEnvio`;
  - `TrabalhadorDoEnvioEmMassa` (`int ciclo()`, `void rodar()`, `void encerrar(Duration prazo)`, `SmartLifecycle`);
  - `Sorteio` (`int randint(int a, int b)`) com `SorteioSeguro`; `PausaDoTrabalhador` com `PausaMonotonica`.
- **Alterados:**
  - `canal/CanalDoNumero` e `canal/CanalEvolution`: `verificarWhatsapp` (D9);
  - a `EvolutionFalsa` de teste e `scripts/paridade/evolution_falsa.py` (D17).
- **Configuração:** nenhuma chave nova. O trabalhador usa `assistente.atendimento.tarefas-de-fundo` (12a) e
  `assistente.sem-rede` (já no `application-test.yml`). O `SemRedeTest` não muda: a Evolution já está no loopback.
- **Tabelas** (sem DDL, garantia 2): `atendimento_envio_lote` e `atendimento_envio_item` (migração 0013 do Python);
  `numero`, `conversa`, `mensagem`, `mensagem_enviada` (pelo canal), `atendimento_conversa`, `atendimento_evento`,
  `bloqueio_contato` e `painel_auditoria`. Nenhum número de migração é reservado.
- **Testes:** `atendimento/envios/*Test` sobre a `BaseDoAtendimento` da 12a, com `ca16_N_...` no nome e
  `// port: <arquivo>::<teste>` nos portados.

## Critérios de aceite

Os textos citados estão em `C:\Git\Assistente\modulos\atendimento\envio_massa.py` (sem prefixo) ou no arquivo
indicado. Todo `detail` vai como `{"detail": "<código>"}`, só o código (`rotas_envio.py:45-46`).

- **CA16.1 Trava absoluta: nenhum WhatsApp real** (D4). Com a suíte inteira e a paridade rodadas:
  - todo `POST /message/sendText/...` e `POST /chat/whatsappNumbers/...` da suíte aparece no registro de uma
    `EvolutionFalsa` no loopback; nenhum pedido sai para fora de `127.0.0.1`/`localhost` (`SemRedeTest` verde);
  - um contexto com `assistente.perfil=ATENDIMENTO`, profile `test` e `assistente.evolution-url=https://evolution.exemplo.invalid`
    **não sobe**: a exceção traz a mensagem da D4 e não traz o valor da URL. O mesmo com
    `assistente.atendimento.tarefas-de-fundo=true` (a trava do trabalhador vale mesmo com o laço ligado);
  - no profile `test`, `assistente.atendimento.tarefas-de-fundo` é `false` e o laço não roda: depois de criar um lote e
    esperar o `CICLO_S` no `MonotonicoDeTeste`, a falsa registra **zero** `sendText` até o teste chamar `ciclo()`;
  - `paridade_envio_massa.py` termina com erro, **antes de subir qualquer lado**, se `EVOLUTION_URL` não for
    `http://127.0.0.1:19601`, se houver `.env` no diretório, se o banco for `memoria.db*` ou se algum telefone do seed
    não for sintético; no fim, falha se a falsa recebeu `sendText` para telefone fora do seed;
  - nenhum telefone fora do padrão sintético aparece em fixture, teste ou script (varredura).
- **CA16.2 Catálogo, permissões e perfis** (D14, `permissoes.py:121-129`, CA26.1 e CA26.2).
  - As 7 rotas estão no catálogo, com `ver` nos dois `GET` e `editar` nos cinco `POST`; nenhuma rota de `/envios` fica
    sem par, e o `validar` do catálogo aceita a subida.
  - Sem token, ou com token expirado, dá 401, e nenhum lote é criado.
  - Usuário sem a função (mesmo com `atendimento_envio` e `atendimento_fila` em editar) dá 403
    `atendimento_envio_massa` nas 7 rotas, sem efeito; `/api/eu` não traz a função.
  - Com `ver`: os `GET` dão 200, a prévia, a criação e as transições dão 403, e o lote fica `em_andamento`. Com
    `editar`: tudo passa, e `/api/eu` traz `editar`.
  - O lote do dono grava `login = 'master'` e `usuario_id` nulo; o do usuário grava o login e o id dele, e `aceite_em`.
  - No PESSOAL, as 7 rotas dão 404 `Not Found` antes do token, mesmo com a função gravada no banco; `/api/eu` não traz a
    função; o bean `TrabalhadorDoEnvioEmMassa` não existe no contexto. No ATENDIMENTO ele existe e o `stop()` chama o
    `encerrar`.
- **CA16.3 Normalização e prévia** (`:78-139`, `rotas_envio.py:58-68`, CA26.3).
  - Celular aceito com e sem `55`, com máscara (`(11) 90000-0001`, `+55 11 9...`): sai `55` + DDD + 9 dígitos. Fixo com
    8 dígitos começando por 2 a 5 é aceito.
  - Recusados com o motivo: `sem_digitos` (`:82`), `fora_do_brasil` (`:87`), `tamanho_invalido` (`:89`),
    `ddd_invalido` (DDD com `0`, `:92`) e `numero_invalido` (`:95`, `:97`). O `valor` volta cortado em 40 pontos de
    código.
  - Repetidos depois de normalizar entram uma vez, na ordem; cada repetição vai a `duplicados`.
  - O telefone de qualquer número do bot fica fora e vai uma vez a `do_bot`, com e sem o nono dígito (bot com 12 e
    entrada com 13, e o inverso). Um lote só com o telefone do bot dá 422 `sem_destinatarios`.
  - Valores em branco são ignorados; dígitos não ASCII não viram telefone; unicode de controle e surrogate escapado não
    dão 500 (o surrogate dá o 422 `string_unicode` da D16 da 14).
  - A prévia devolve o formato da D12 e **não grava nada** (tabelas iguais antes e depois). Sem `intervalo_*`, usa 30 e
    200. `intervalo_invalido` (422) vem antes de `numero_nao_encontrado` (404) e `numero_indisponivel` (409).
  - 2000 valores de 40 caracteres passam; 2001 valores ou um valor de 41 dão 422 do pydantic, sem eco.
  - `duracao_estimada_s` segue o arredondamento bancário (D12).
- **CA16.4 Criação: validação e ordem** (`:186-230`, D13, CA26.4).
  - Cria com os válidos na ordem, itens `pendente` com `ordem` 0..n-1, lote `em_andamento` com `proximo_envio_em =
    agora + randint(0, intervalo_min_s)` e INFO de `:228-229`. Responde 201 com o detalhe e um item só (`limite=1`).
  - O texto passa pelo `validarTexto` da 14 (strip, 10.000 pontos de código, controle e surrogate): inválido dá 422
    `texto_invalido` (`:194`). A chave que não é UUID v4 dá 422 `chave_invalida` (`:194`); maiúscula vira a mesma
    chave. Com chave **e** texto inválidos, sai `chave_invalida` (a chave é validada primeiro).
  - `aceite` diferente de `true` dá 422 `aceite_obrigatorio` (`:196`); `"true"`, `1` e `null` dão 422 `bool_type` do
    pydantic, sem eco.
  - `intervalo_invalido` (`:161`): mínimo abaixo de 30, máximo acima de 3600, ou máximo menor que mínimo + 10.
    `"30"`, `30.0` e `true` dão 422 `int_type`.
  - `janela_invalida` (`:148`, `:155`): fora de `HH:MM` 00-23/00-59, início antes de 06:00, fim depois de 22:00, ou menos
    de 60 minutos. Texto acima de 5 dá 422 `string_too_long`.
  - `nome` com strip e cortado em 100; em branco vira `null`; com surrogate escapado não dá 500.
  - Sem válidos dá 422 `sem_destinatarios` (`:207`); 500 válidos passam e 501 dão 422 `muitos_destinatarios`
    (`:209`).
  - Número inexistente dá 404 `numero_nao_encontrado` (`:166`); inativo, `desconectado` ou `conectando` dá 409
    `numero_indisponivel` (`:168`).
  - Campo extra dá `extra_forbidden`; corpo malformado dá 422. Em todo erro, nenhum lote nem item é gravado.
- **CA16.5 Criação: idempotência pela chave e um lote ativo por número** (`:200-215`, D6).
  - A mesma chave devolve o mesmo lote com **200**, sem criar outro, mesmo depois de encerrado e mesmo com o número já
    desconectado (a chave é conferida antes do número).
  - A mesma chave com outro texto ou outro número dá 409 `chave_reutilizada` (`:203`).
  - Um lote `em_andamento` ou `pausado` no número dá 409 `lote_ativo_no_numero` (`:215`) a qualquer outra chave; depois
    de cancelado ou concluído, o número fica livre.
  - **Concorrência:** 10 threads com a mesma chave dão um 201 e nove 200, um lote só; 10 chaves diferentes no mesmo
    número dão um 201 e nove 409.
- **CA16.6 Leitura** (`:257-286`, `rotas_envio.py:49-88`).
  - `GET /envios` traz os lotes em `id DESC` com o formato da D12, sem `texto`; `contagens` e `total` batem com os
    itens; filtros `numero_id` e `estado`, sozinhos e juntos; `[]` sem lotes.
  - `GET /envios/{id}` traz o `texto`, os itens a partir de `depois_de` em ordem e `proxima_pagina` igual à última
    `ordem` quando a página veio cheia, senão `null`. Seguir `proxima_pagina` percorre tudo sem repetir.
  - 422: `estado=qualquer`, `limite` 0 ou 201, `numero_id=abc`, `depois_de=-2`, `{id}` 0 ou acima de 2^63-1.
    `GET /envios/previa` dá 422 (é o `{id}`), não 405. Lote inexistente dá 404 `lote_nao_encontrado`
    (`rotas_envio.py:87`).
  - A resposta nunca traz `chave`, `apikey`, `senha_hash` nem `usuario_id`.
- **CA16.7 Trabalhador: um item por ciclo, na ordem, até concluir** (`:429-463`, `:479-546`, `:611-629`).
  - Cada ciclo envia no máximo **um** item por lote devido, o de menor `ordem` pendente; `ciclo()` devolve quantos lotes
    processou.
  - Com 3 telefones e o relógio avançando, a falsa recebe exatamente 3 `sendText`, na ordem, pela instância do número do
    lote, com o texto do lote. Cada item fica `enviado` com `wa_msg_id`, `mensagem_id` e `enviado_em`. O lote vira
    `concluido` com `encerrado_em` e `proximo_envio_em` nulo. Mais ciclos não enviam nada.
  - Antes de `proximo_envio_em` nenhum ciclo envia (29 ciclos de 1 s com o intervalo 30 dão zero; o 30º envia).
  - `_tomar` é compare-and-set: com a mesma "fotografia" do lote, a primeira tomada vale e a segunda não, e
    `proximo_envio_em` passa a agora + 120 s (`TOMADO_POR_S`, `:53`).
  - Um lote com item `enviando` não é devido (`:442`).
- **CA16.8 Ritmo pelo `Clock` e pelo `Monotonico`, sem sleeps** (D5, CA26.6).
  - Depois de cada envio, `proximo_envio_em = agora + randint(min, max)` no `Clock`, com o `SorteioDeTeste` registrando
    `(min, max)` (`:357`). Com o `SorteioSeguro` e o relógio andando de 1 em 1 s por 400 s, 7 envios saem com
    intervalos entre `min` e `max` e o primeiro em até `min` s.
  - Depois de pular um item, o próximo vem em 5 s (`APOS_PULO_S`, `:48`); depois de lock ocupado, Evolution fora ou
    conexão que não abriu, em 60 s (`NOVA_TENTATIVA_S`, `:46`).
  - `rodar()` chama `ciclo()`, depois `PausaDoTrabalhador.esperar(5 s)`, e repete; uma exceção no ciclo grava o ERROR de
    `:637` e o laço continua. A `PausaDeTeste` prova as voltas e as durações pedidas sem dormir.
  - Nenhum teste da 16 usa `Thread.sleep`, e a suíte da 16 inteira roda em menos de 60 s (o Python simula horas de
    relógio). Isso é conferido por varredura do código de teste do pacote.
- **CA16.9 Janela e teto do dia** (`:385-407`, `:451-460`, CA26.6).
  - Fora da janela nada sai, e `proximo_envio_em` vai para a próxima abertura (hoje, se ainda não abriu; senão amanhã)
    mais `randint(0, min)`. Às 21:00 com janela 08:00-20:00 e sorteio 0: `2026-10-13T08:00:00`; com sorteio 17,
    `2026-10-13T08:00:17`, e às 08:00:16 nada sai, às 08:00:17 sai.
  - A janela é do lote (12:00-14:00 vale), o início é inclusivo e o fim exclusivo (o envio das 19:59 sai, às 20:00 não).
  - O teto é de 500 envios por número por dia local, somando os lotes, contando `enviando`, `enviado` e `incerto` pelo
    `reservado_em` do dia. O 500º sai, o 501º espera a abertura do dia seguinte. Não contam o dia anterior, outro
    número nem os pulados. À meia-noite o teto zera.
  - Pausar e retomar não encurtam o intervalo: `proximo_envio_em = max(agora + randint(0, min), o já marcado)`
    (`:309-312`). Depois de uma pausa longa, vale `agora + randint(0, min)`.
- **CA16.10 Verificação do WhatsApp e pulos** (D9, `:494-517`, CA26.8).
  - O trabalhador pergunta à Evolution **só o telefone do item**, pela instância do número do lote, e usa o jid que ela
    devolve (com o nono dígito resolvido) para a conversa e o `sendText`.
  - Sem WhatsApp: item `pulado` com motivo `sem_whatsapp` (`:503`), nada enviado. Lista toda sem WhatsApp conclui sem
    enviar. Pulados seguidos (mais de cinco) **não** pausam o lote nem contam como falha.
  - Contato bloqueado **neste** número: `pulado`/`bloqueado` (`:506`); bloqueado em outro número não pula.
  - Conversa existente `silenciada`: `pulado`/`silenciada` (`:514`), sem mensagem; silenciada em outro número não pula.
  - Evolution fora na verificação (500, corpo que não é lista, falha de rede, outro perfil): o item **não** é consumido
    (continua `pendente`, `tentativas` 0), o lote espera 60 s, sem pausar nem somar falha, com o WARNING de `:498` só com
    o nome da exceção. Muitas vezes seguidas não queimam o item.
  - O parser do canal real cobre os casos da D9 (nono dígito, itens malformados, 200 que não é lista, outro perfil sem
    pedido).
- **CA16.11 Envio sob o lock e registro antes de soltar** (garantia 9, `:519-540`, CA26.7 e CA26.9).
  - O envio passa pelo `enviarNaConversa` da 14: confere a conversa sem lock, pega o lock da conversa (espera 20 s) e a
    trava de envio do destino, chama `reservar` (item `enviando`, `reservado_em`, `tentativas + 1`, só se o lote ainda
    está `em_andamento`) e envia. Durante o `sendText`, o lock e a trava estão seguros; `mensagem_enviada` tem o
    `key.id` antes de o lock ser solto.
  - Com sucesso, `registrarEnvioEmMassa` grava, na mesma transação, a `mensagem` papel `atendente` (texto escapado pelo
    `escaparDigitado`, mostrado no painel como o original), o evento `envio_em_massa` com `{"lote_id", "wa_msg_id"}`, e
    o item `enviado` com `mensagem_id` e `wa_msg_id`. O estado da conversa e `ultimo_humano_em` não mudam; nenhum
    pedido sombra é criado.
  - A conversa do par `(numero_id, jid)` é criada se não existe e reaproveitada se existe (estado `humano` continua). O
    mesmo telefone em dois números são duas conversas.
  - O eco `fromMe` do envio, pelo webhook da 12a, inclusive o eco tardio com o mesmo id, não vira mensagem do
    colaborador nem muda o estado.
  - **Lock ocupado** (espera injetada curta): o item volta a `pendente` sem `tentativas` nem falha, e o lote tenta de
    novo em 60 s exatos (59 s não envia, 60 s envia).
  - Um envio do lote e um envio pelo painel (14) no mesmo jid não se atropelam: um por vez, sob o mesmo lock.
  - A resposta do cliente depois do lote segue o fluxo normal da 12a.
- **CA16.12 Falha da Evolution no meio do lote** (`:549-598`, CA26.10). Num lote de vários itens, com a falsa
  roteirizada a cada `sendText`:
  - **4xx** (recusado): item `falhou`/`recusado` (`:575`), sem nova tentativa, `falhas_seguidas + 1`, próximo no
    intervalo sorteado;
  - **5xx, timeout de leitura ou conexão fechada depois do pedido**: item `incerto` com `enviado_em`
    (`:571`), **nunca reenviado**, `falhas_seguidas + 1`, próximo no intervalo sorteado;
  - **conexão que não abriu** (`CanaisComRoteiro`, D17): item volta a `pendente` e tenta em 60 s; na 3ª tentativa vira
    `falhou`/`tentativas` (`:582`); duas falhas e depois sucesso dão um envio só;
  - **5 falhas seguidas** pausam o lote com `pausa_motivo = 'falhas_seguidas'` (`:364`), e o 6º item não sai. Um sucesso
    no meio zera a contagem; um pulado não zera nem conta;
  - **conversa recusada** pelo `enviarNaConversa` (`conversa_nao_autorizada`, conversa do par que não é do
    atendimento): item `falhou`/`conversa_indisponivel` (`:554`), sem `sendText`;
  - **exceção inesperada** do canal: item `incerto`/`interrompido` com `enviado_em` (`:594`), ERROR de `:606`, e o laço
    segue para os outros lotes; o ciclo sobrevive a exceção na própria regra;
  - **falha ao gravar o histórico** depois do envio: o item fica `enviado` (`:563-569`), o `wa_msg_id` é gravado, o
    ERROR da 14 sai, e nada é reenviado.
  - Em todos os casos, a falsa registra exatamente um `sendText` por item `enviado`, `incerto` ou `falhou`/`recusado`, e
    nenhum por item `pulado`, `cancelado` ou `pendente`.
- **CA16.13 Pausar, retomar e cancelar, inclusive no meio** (`:296-336`, CA26.11 e CA26.5).
  - Transições válidas: `pausar` só de `em_andamento` (`pausa_motivo = 'manual'`); `retomar` só de `pausado` (zera
    `falhas_seguidas` e o motivo, e exige o número conectado: 404 `numero_nao_encontrado` ou 409
    `numero_indisponivel`); `cancelar` de `em_andamento` ou `pausado`. O resto dá 409 `transicao_invalida` (`:299`,
    `:307`, `:325`); `concluido` não aceita nenhuma. Lote inexistente dá 404 `lote_nao_encontrado` (`:292`); `{id}`
    inválido dá 422. Cada rota devolve o detalhe com `limite=1`.
  - Cancelar marca os pendentes `cancelado`/`cancelado` (`:329`), grava `encerrado_em`, zera `proximo_envio_em` e libera
    o número para outro lote.
  - **No meio da verificação** (a falsa segura o `whatsappNumbers` e o teste pausa ou cancela): nada é enviado, o item
    continua `pendente` (pausa) ou fica `cancelado`; retomado, cada item sai uma vez.
  - **No meio do envio** (a falsa segura o `sendText`): o item em curso **termina** (`enviado`), nada mais sai até
    retomar; cancelado com item `enviando`, o `enviando` termina e os pendentes ficam cancelados.
  - Pausado não envia mesmo depois de muito tempo. Pausar e retomar 6 vezes num lote de 20 dão exatamente 20
    `sendText`, um por telefone.
  - Duas ações concorrentes (pausar e cancelar em threads) deixam um estado coerente: o lote termina `cancelado` ou
    `pausado`, nunca com item pendente num lote `cancelado`.
- **CA16.14 Número que cai no meio** (`:421-426`, `:483-486`, `:551-552`).
  - Número `desconectado` ou inativo no meio do lote: o ciclo pausa com `numero_desconectado`, sem `sendText`.
    `conectando` não pausa. A retomada exige `conectado`.
  - O número que cai durante o envio (a recusa `numero_indisponivel` do `enviarNaConversa` sob o lock) pausa o lote; o
    item continua `pendente`.
- **CA16.15 Reinício do processo no meio, sem mandar duas vezes** (garantia 7, D7, D8, CA26.5).
  - **Item `enviando` antigo** (reservado há 301 s) na subida: vira `incerto`/`interrompido`, soma uma falha e **nunca**
    vai à falsa; o próximo item segue.
  - **Item `enviando` recente** (10 s): espera; o lote não envia o próximo até o prazo. Em 300 s exatos ainda não
    venceu (`reservado_em < agora - 300` em texto); em 301 s vence.
  - **Queda depois do `sendText` e antes do registro:** a falsa segura o `sendText`, o teste chama
    `encerrar(Duration.ZERO)` (o envio é cancelado, D8) e descarta o trabalhador; um **novo** `TrabalhadorDoEnvioEmMassa`
    sobre o mesmo banco, com o relógio + 301 s, recolhe o item como `incerto`. Depois de mais 5 ciclos, a falsa registrou
    **um** `sendText` para o primeiro telefone e um para o segundo.
  - O cancelamento nunca vira "conexão que não abriu" (o item nunca volta a `pendente` depois de reservado e abortado).
  - **Desligamento:** o envio que termina dentro do prazo é esperado (item `enviado`, `_em_curso` vazio); o que não
    termina é cancelado, e o item fica `enviando` até a próxima subida. `encerrar` sem nada em curso volta logo. Nenhuma
    vaga de lock nem trava fica presa.
- **CA16.16 Concorrência entre trabalhadores** (D6, D10).
  - Três `ciclo()` simultâneos (barreira) no mesmo lote: um processa, a soma dá 1, a falsa registra um `sendText`.
  - Dois `rodar()` simultâneos com a `PausaDeTeste` e o relógio parado: cada lote envia o primeiro item uma vez, cada um
    pela sua instância.
  - Outro processo marca o item `enviado` durante a verificação: o `reservar` não acha `pendente`, nada é enviado.
  - Repetido 20 vezes (`@RepeatedTest`), sem nenhuma duplicata.
- **CA16.17 Isolamento por número** (garantia 3).
  - Dois lotes em `atend-a` e `atend-b` com textos diferentes: cada `sendText` sai pela instância do seu número com o
    seu texto; a conversa de um telefone de A não aparece em B.
  - Pausar, cancelar e desconectar o número A não tocam o lote de B (tabelas de B iguais antes e depois).
  - Falhas seguidas em A pausam só A; B conclui.
  - O teto do dia, o bloqueio, a silenciada e o "lote ativo" são por `numero_id`; nenhuma consulta do recorte filtra só
    por `jid` ou só por `telefone` (conferido no revisor).
- **CA16.18 Custo zero de IA** (CA26.12). Nenhum teste da 16 faz `POST /v1/messages` à `AnthropicFalsa`, nenhuma linha
  de `uso` é gravada, nenhum `responder_em` nem pedido sombra é agendado e nada vai ao endpoint ou ao gateway da
  empresa (as falsas sentinela terminam com zero). Nenhuma classe de `atendimento/envios/` referencia
  `ClienteAnthropic`, `EmpresaDoAtendimento` nem o agendador (varredura do código Java).
- **CA16.19 Nada sensível em log, resposta ou banco** (D16, CA26.13). Num roteiro com sucesso, incerto, recusado,
  conexão que não abriu, sem WhatsApp, Evolution levantando exceção com o texto e o token na mensagem, retomar, pausar,
  cancelar e os erros 422 e 409:
  - o log não contém o texto do lote, nenhum telefone da lista, `99999`, o token nem a `apikey`, **exceto** o jid no
    ERROR de falha do `sendText` da 08 (divergência herdada, D16), que o teste confere estar lá, como o `xfail` do
    Python;
  - nenhuma resposta contém o texto, telefone, token ou `apikey`; o 422 não ecoa `MARCA26JANELA`, `MARCA26ACEITE` nem o
    valor de 41 dígitos;
  - `painel_auditoria`, `atendimento_evento` e `mensagem_enviada` não contêm o texto nem telefone; o lote não contém a
    `apikey`.
- **CA16.20 Retenção e titular nas tabelas do lote** (regressão da 12a e da 14, CA26.14).
  - O expurgo diário apaga o lote `cancelado` ou `concluido` encerrado há mais de 90 dias, com os itens (cascata); o
    ativo e o recente ficam; a conversa e a mensagem ficam.
  - A exclusão por titular apaga os itens do telefone **no número**, pelo `jid` ou pelas formas do telefone (com e sem o
    nono dígito, nos dois sentidos), em vários lotes; o mesmo telefone em outro número fica; telefone parecido não
    apaga; pela rota `DELETE /contatos/...` da 14 também.
- **CA16.21 Herdados** (D16 da 14): 413 acima de 1 MiB, 400 para UTF-8 inválido antes do token, `string_unicode` para
  surrogate escapado, nenhum `input` no 422 e `Id` fora de 1..2^63-1 dá 422, nas 5 rotas `POST`.
- **CA16.22 Contrato e formato cru** (D12). Parâmetros, corpos e status das 7 rotas iguais a
  `docs/contrato/openapi-python-atendimento.json`. Com `Clock` e `Sorteio` fixos, o corpo do Java é **byte a byte** o do
  Python (texto da sonda feita no Python) para: a prévia com cada motivo e `duracao_estimada_s` de 35,5 e 36,5; o
  detalhe de um lote com itens em todos os estados; a lista com `contagens` de vários estados; o nome `Zé Ñandu` em
  UTF-8 sem escape.
- **CA16.23 Paridade** `TOTAL DIFERENÇAS: 0` (Verificação), com a falsa conferindo a trava do CA16.1.

## Testes exigidos

- **Unitários:**
  - `TelefonesDoEnvio.umTelefone` (cada motivo, 10/11/12/13 dígitos, DDD com zero, fixo 2-5, celular 9, dígito Unicode,
    tipos que não são texto) e `normalizar` (ordem, duplicados, bot com e sem nono dígito, branco Unicode);
  - `EnvioEmMassa.duracaoEstimadaS` (meio para o par), `validarJanela` (bordas 06:00, 22:00, 60 e 59 minutos, `24:00`,
    `8:00`), `validarIntervalo` (29, 30, 3600, 3601, folga 9 e 10);
  - o parser do `verificarWhatsapp` com a falsa (todos os casos da D9);
  - `SorteioDeTeste`, `PausaDeTeste` e a trava da D4.
- **Integração** (`TesteDeIntegracao`, `BaseDoAtendimento` da 12a, `MockMvc` com sessão, profile `test`):
  - `EvolutionFalsa` com roteiro para `whatsappNumbers` e `sendText` (D17), modo `segura` com `CountDownLatch`;
  - `RelogioDeTeste` + `MonotonicoDeTeste` para todo o tempo (D5), `SorteioDeTeste` injetado;
  - threads reais com barreira para CA16.5, CA16.13 e CA16.16;
  - um contexto à parte (`ApplicationContextRunner` ou `SpringApplication` com propriedades) para a subida recusada do
    CA16.1;
  - comparação de tabelas inteiras para CA16.17 e texto cru para CA16.22.
- **Portados de `C:\Git\Assistente\tests\`**, por função `test_`, sem expandir o `parametrize`, com `// port:` no Java:
  - `atendimento/test_spec26_envio_massa.py`: **158** de 163. Não se portam os 5 da migração 0013 (`:2316-2401`), que
    leem arquivos do Python. Por grupo: CA26.1 7, CA26.2 4, CA26.3 14, CA26.4 24, CA26.5 13, CA26.6 14, CA26.7 5,
    CA26.8 10, CA26.9 8, CA26.10 13, CA26.11 10, CA26.12 3, CA26.13 5, canal real 10, desligamento 3, isolamento e
    leitura 7, CA26.14 (expurgo e titular) 8. Adaptados pela D17: os 2 de subida do trabalhador (`:328`, `:347`), a
    varredura de import (`:1833`), o `xfail` do log (`:1905`), os 2 `rodar` (`:854`, `:1660`), os 3 do desligamento e
    os 4 de conexão que não abre;
  - `painel/test_spec15_textos.py`: **1** (o `detail` dinâmico `e.codigo` de `rotas_envio.py`, conferido como código
    fixo de `ErroEnvio`);
  - `painel/test_spec13_permissoes.py`: **0** novos; as varreduras `test_ca13_2`, `_3`, `_4` e `_6` portadas na 14
    percorrem o catálogo inteiro e passam a alcançar as 7 rotas de `/envios` (conferir na fase vermelha).

  Somam **159 portados**. Nenhum outro arquivo de teste do Python cita `envio_massa`, `rotas_envio`,
  `atendimento_envio_lote`/`_item` ou `verificar_whatsapp` (conferido por busca).
- **Novos:**
  - CA16.1: a subida recusada (duas variações) e a varredura de telefones sintéticos;
  - CA16.5: 10 threads com a mesma chave e com chaves diferentes;
  - CA16.15: o reinício com um trabalhador novo sobre o mesmo banco e o abort que não volta a `pendente`;
  - CA16.16: `@RepeatedTest(20)` da corrida;
  - CA16.8: a varredura de `Thread.sleep`;
  - CA16.22: texto cru.
- **Dado sintético:** os telefones da D4, chaves UUID v4 fixas (`0000NNNN-1111-4111-8111-111111111111`), o texto
  `Olá! Promoção MARCA26TEXTO só hoje.`, instâncias `atend-a`/`atend-b`. Nenhum dado real.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01-15.
- **`scripts/paridade/paridade_envio_massa.py`**, com o Python do `.venv` do repo Python:
  - **Portas** 19600-19699: Evolution falsa **19601**, Anthropic falsa sentinela 19602, empresa falsa sentinela 19603,
    Python **19610** e Java **19620**.
  - **Um lado por vez**, sobre cópias do mesmo seed num banco novo fora dos repos, porque o trabalhador grava e a falsa
    registra os pedidos. A falsa é zerada entre os lados.
  - **Recusa rodar**, antes de subir qualquer lado (CA16.1):
    - `EVOLUTION_URL` diferente de `http://127.0.0.1:19601`; `ANTHROPIC_BASE_URL` diferente de
      `http://127.0.0.1:19602`; `ATENDIMENTO_LLM_URL` diferente de `http://127.0.0.1:19603` ou
      `ATENDIMENTO_LLM_AUTH_VALOR` no ambiente;
    - `.env` no diretório, banco `memoria.db*`, telefone do seed fora de `55119000000NN`/`554291111`/`554292222`;
    - a porta 19601 não respondendo a assinatura da `evolution_falsa.py` (`GET /_controle/ping`);
    - hora local fora de 06:20-21:40 (a janela mais larga é 06:00-22:00 e a corrida leva minutos).
  - **Ambiente:** `PERFIL=ATENDIMENTO`, `TZ=America/Sao_Paulo`, segredos sintéticos;
    `assistente.atendimento.tarefas-de-fundo=true` no Java, como o Python; `RETENCAO_*_DIAS=3650`.
  - **Seed:** números `atend-a` e `atend-b` conectados, `atend-c` desconectado e `atend-d` inativo; um número com 499
    itens `enviado` de hoje (teto); conversa `silenciada` e bloqueio para telefones da lista; um lote `concluido` e um
    `cancelado` antigos; um item `enviando` com `reservado_em` de 10 min atrás num lote `em_andamento` (recuperação na
    subida); `meta.atendimento_vivo_em` e nada para o agendador. Usuários como na paridade da 14.
  - **Sequência** (o script **puxa o lote** pelo banco e espera até 20 s o `sendText` na falsa ou a mudança do item):
    1. a subida: o item `enviando` antigo vira `incerto`/`interrompido` sem `sendText`;
    2. as leituras: lista com cada filtro, detalhe com paginação até o fim, `GET /envios/previa` 422;
    3. a prévia com cada motivo, duplicados, `do_bot`, o arredondamento e cada erro;
    4. a criação: 201, a mesma chave 200, `chave_reutilizada`, `lote_ativo_no_numero`, cada 422 e 409 de CA16.4;
    5. um lote de 4 telefones em `atend-a`: sem WhatsApp (roteiro da falsa), bloqueado, silenciada e um normal; depois
       um lote de 5 com a falsa em 200, 500 (incerto), 400 (recusado), fechar a conexão (incerto) e 200 sem `key.id` (enviado, sem `wa_msg_id`, como no `canal.py`);
    6. pausar no meio, puxar (nada sai), retomar, puxar (sai), cancelar com pendentes;
    7. 5 recusas seguidas pausam com `falhas_seguidas`; retomar zera;
    8. desconectar o número no banco no meio: pausa com `numero_desconectado`; retomar dá 409;
    9. o teto: o 500º sai, o 501º fica com `proximo_envio_em` na abertura de amanhã;
    10. fora da janela: um lote com janela fechada agora fica `pendente` com `proximo_envio_em` na próxima abertura;
    11. **reinício no meio**: a falsa segura o `sendText` do 1º item de um lote de 2; o script mata o processo
        (`taskkill /F`/`kill -9`), volta o `reservado_em` do item em 301 s pelo banco, solta a falsa, sobe o mesmo lado
        de novo e puxa o lote. O 1º item fica `incerto` e a falsa tem **um** `sendText` para ele; o 2º sai uma vez;
    12. dois lotes em `atend-a` e `atend-b` ao mesmo tempo (isolamento);
    13. 401, os 403 de `ver` e de quem não tem a função, 404 de lote, PESSOAL não entra (só o ATENDIMENTO sobe).
  - **Compara:**
    - status e o **texto cru** de cada corpo;
    - os pedidos recebidos pela falsa (caminho, instância, `apikey` presente, corpo JSON), em ordem;
    - no fim, as tabelas `atendimento_envio_lote`, `atendimento_envio_item`, `conversa`, `mensagem`,
      `mensagem_enviada`, `atendimento_conversa`, `atendimento_evento` e `painel_auditoria`.

    Só se normalizam os horários gerados (`AAAA-MM-DDTHH:MM:SS`). Os sorteados (`proximo_envio_em`) são comparados até
    o minuto quando a regra fixa o minuto (abertura da janela, teto) e mascarados nos outros casos. O `wa_msg_id` da
    falsa é determinístico pela ordem dos pedidos.
  - **Termina com erro** se a Anthropic falsa receber `POST /v1/messages`, se a empresa falsa receber qualquer pedido, se
    algum pedido sair do loopback ou se a falsa registrar `sendText` para telefone fora do seed.
  - Deve dar `TOTAL DIFERENÇAS: 0`.
  - Ficam só nos testes, com o relógio de teste e threads: bordas de 300 s, viradas de janela e de dia, intervalo
    sorteado, lock ocupado, concorrência entre trabalhadores e o desligamento com prazo.
- **`docs/poc-medicao.md`**, seção "Fatia 16: envio em massa do atendimento (2026-11-..)", no formato da fatia 06:
  - uma frase do recorte (7 rotas de `/api/atendimento/envios`, o trabalhador e o `verificar_whatsapp`, ~591 linhas de
    Python);
  - a suíte (execuções, falhas e tempo; o tempo da suíte da 16 sozinha, para o CA16.8) e a paridade (passos,
    `TOTAL DIFERENÇAS`, tabelas iguais, texto cru e o reinício no meio com um `sendText` por item);
  - o tamanho: linhas de produção sem comentário contra ~591 do Python, e o fator;
  - os achados do QA, do implementador e do revisor, e o que seguiu o Python;
  - a lista dos testes Python portados por arquivo (159), com os adaptados da D17;
  - a tabela de etapas (spec, vermelho, verde e paridade, revisor e correções, total) com relógio e tokens;
  - o custo por linha de Python, com e sem a spec.
  - Fator esperado: perto de 0,6× nas rotas e na prévia, e perto de 1,5× a 2× no trabalhador (transações, threads,
    cancelamento e os testes de concorrência e reinício).

## Interface esperada pelos testes (fase vermelha)

Testes em `src/test/java/br/com/confirmia/assistente/atendimento/envios/` (pacote de produção
`br.com.confirmia.assistente.atendimento.envios`, salvo onde dito). Base: `BaseDoEnvioEmMassa` sobre a `BaseDoAtendimento` da 12a (e
não sobre a `BaseDoPainelDoAtendimento` da 14: o `@AfterEach` dela chama `assentar()`, que dorme 400 ms e estouraria os 60 s da CA16.8;
a base da 16 copia só o que usa: `Resp`, `http`, `get`/`post`/`delete`, `tokenDe`). HTTP por `MockMvc` com `/api/atendimento/envios`,
Evolution SEMPRE a `EvolutionFalsa` (loopback), Anthropic só sentinela, relógio pelo `RelogioDeTeste` (o monotônico anda junto).

**Estáticos, sem Spring** (`UnidadesDoEnvioTest`):

- `TelefonesDoEnvio.umTelefone(Object) -> TelefonesDoEnvio.Um` (record `Um(String telefone, String motivo)`; um dos dois é nulo). Tipo que
  não é `String` = `sem_digitos`. Só dígitos ASCII `0-9` (D11).
- `EnvioEmMassa.duracaoEstimadaS(int quantidade, int min, int max) -> long` (arredondamento bancário), `EnvioEmMassa.validarJanela(Object
  inicio, Object fim)` e `EnvioEmMassa.validarIntervalo(Object min, Object max)`: lançam `ErroEnvio`; tipo que não é `String` (janela) ou
  `Integer` (intervalo) é inválido.
- `ErroEnvio extends RuntimeException`: `ErroEnvio(String codigo, int status)`, `codigo()`, `status()`, `getMessage() == codigo`.
- `Sorteio { int randint(int a, int b); }` (`[a, b]` inclusivo), `SorteioSeguro implements Sorteio` (`new SorteioSeguro()` sem argumentos;
  `@Component`), `PausaDoTrabalhador { void esperar(Duration); }` (implementação `PausaMonotonica`).
- `TrabalhadorDoEnvioEmMassa.conferirTrava(String evolutionUrl, boolean semRede)` (estático): com `semRede` e host diferente de
  `127.0.0.1`/`localhost` lança `IllegalStateException` com a mensagem exata da D4, sem o valor da URL (a trava do canal da 08 pode
  derrubar a subida antes; o teste de contexto só exige `assistente.evolution-url` na pilha e o valor da URL ausente).

**Beans** (todos `@NoPerfilAtendimento`; no PESSOAL `Class.forName(...)` existe mas `getBeanNamesForType` é vazio):

- `EnvioEmMassa` (bean): `normalizar(List<?>) -> EnvioEmMassa.Normalizado(List<String> validos, List<Invalido> invalidos, List<String>
  duplicados, List<String> doBot)`, com `Invalido(String valor, String motivo)`; `enviadosHoje(long numeroId)` (int ou long).
- `TrabalhadorDoEnvioEmMassa` (bean, `SmartLifecycle`, construtor sem efeito colateral: os testes criam outros com
  `getAutowireCapableBeanFactory().createBean(TrabalhadorDoEnvioEmMassa.class)` para "reiniciar" e para os dois `rodar()`; a trava da D4
  roda só no `start()`): `int ciclo()`, `void rodar()` (termina quando a thread é interrompida; uma exceção no ciclo grava o ERROR
  `Envio em massa: falha no ciclo do trabalhador` e o laço segue), `void encerrar(Duration prazo)` (prazo contado no `Monotonico`; com
  `Duration.ZERO` cancela o envio em curso na hora), `void recuperarVencidos()`, `void pausarDesconectados()`, `List<Long> devidos()`
  (ids dos lotes devidos, já tomando a decisão de janela/teto sem tomar o lote), `boolean tomar(long loteId, String proximoEnvioEmLido)`
  (o compare-and-set) e `int quantosEmCurso()`. `stop(Runnable)` chama `encerrar`.
- `@Primary` de teste: `SorteioDeTeste` (`zero`, `intervalo` — `null` = o mínimo —, `delegado`, `chamadas`), `PausaDeTeste`
  (`paraDepoisDe`, `voltas`, `pedidas`, `aoEsperar`; interrompe a thread depois de N voltas) e a `EsperaDoLockDeTeste` da 14 (a espera do
  lock do `enviarNaConversa` lida a cada envio).
- `CanaisComRoteiro` (teste, pacote `...canal`): `@Primary` subclasse de `Canais`; **`Canais` não pode ser `final` e o construtor de 9
  argumentos (url, chave, perfil, jdbc, relogio, monotonico, emDuvida, locks, ambiente) fica acessível ao pacote `canal`**. Embrulha o
  `CanalDoNumero` num `Proxy` e devolve o `Envio`/lança a exceção da fila só no `enviarTexto`/`enviarTextoSemLock`.
- `CanalDoNumero.verificarWhatsapp(List<String>) -> Map<String, String>` (ordenado; telefone para jid ou `null`), D9. Erro de corpo que não é
  lista: exceção com `resposta inesperada ao verificar telefones`. Instância de outro perfil: lança sem chamar e grava o ERROR da 08 com a
  ação `verificar telefones`.
- Rotas em `/api/atendimento/envios` (as 7 do contrato). `{id}` e `numero_id` como `Id` (1..2^63-1).

**Mudanças em código de teste compartilhado** (já feitas neste commit):

- `numeros/EvolutionFalsa`: rota `numeros` (`POST /chat/whatsappNumbers/{instancia}`; padrão: todos têm WhatsApp, jid = `telefone@s.whatsapp.net`),
  `semWhatsapp(String...)`, `jidDoTelefone(tel, jid)`, `corpoDosNumeros(json)` (corpo cru), `falhar("numeros", modo)` com os genéricos
  (`500`, `404`, `403`, `nao_json`, `derrubar`, `vazio`) mais `objeto`, `string`, `nulo` e `numero` (200 que não é lista);
  `roteiroDoSendText(String...)` (fila: `ok`, `400`, `500`, `recusada`, `sem_key_id`), `sendTextDoDestino(telefoneOuJid, modo)` e
  `segurar(rota)` (`Segura.aguardarChegada()`/`soltar()`, por `CountDownLatch`; `zerar()` solta tudo). `scripts/paridade/evolution_falsa.py`
  e `paridade_envio_massa.py` **não** foram escritos nesta fase (a paridade é a CA16.23).

**Comportamentos que os testes fixam e que a spec deixa implícitos** (conferir na implementação):

- Modo do sendText: `400`/`404` = recusado (falhou/recusado), `500` e conexão fechada depois do pedido = incerto; 200 sem `key.id` = enviado (sem `wa_msg_id`, decisão da fase verde em `docs/pendencias.md`).
- `ciclo()` pode propagar a exceção do banco (o `rodar()` a captura e loga); `processar` por lote captura a do lote.
- O ERROR da falha de gravação do histórico é o da 14 (contém `falha ao registrar o envio`).
- O log de exceção do canal não leva a mensagem da exceção (CA16.19 exige que o texto e o token não apareçam, mesmo quando a exceção os traz).
- Conversa da `semearConversa` (12a) vale como "conversa existente do par": `MODULO`/`atendimento`, autorizada.
- A trava `numeroEstado` do lote durante a verificação é lida de novo sob o lock pelo `enviarNaConversa` (`numero_indisponivel` pausa o lote).

### Dúvidas da spec (decididas pela recomendação nos testes)

1. **O limite de texto é o da 14 (10.000 pontos de código), não o 4.096 do teste Python.** O teste `texto_invalido` usa 10.001 caracteres e
   o de limite usa 10.000.
2. **CA16.19 x CA16.6:** o detalhe devolve `texto` e `telefone` por contrato; a CA16.19 ("nenhuma resposta contém o texto, telefone...")
   só vale para as respostas de erro e da prévia sem eco, como no Python (`test_ca26_13_*`). Testadas só as de erro.
3. **CA16.19, jid no ERROR:** o log do cenário é filtrado dos registros ERROR que levam o jid do destino que falhou (D16, divergência herdada);
   o teste exige que haja pelo menos um (documenta o `xfail(strict)` do Python).
4. **Timeout de leitura de 10 s do `verificarWhatsapp` e o 5xx por timeout do sendText** não são conferidos: seria espera real (o modo `timeout` da
   falsa dorme 20 s). O 5xx/fechar conexão cobre o `incerto`; o timeout fica para o revisor.
5. **Os 158 testes Python não estão função a função:** os `parametrize` viraram `@ParameterizedTest` ou laços dentro de um teste, e os de
   concorrência/segurar viraram `@RepeatedTest(20)` ou latch. Cada teste portado leva `// port: <teste Python>`. Não portados (D17): os 5 da
   migração 0013.
6. **CA16.22 sem a sonda do Python:** o texto cru foi montado pelas regras da D12 (prévia, detalhe recém-criado, contagens em ordem alfabética
   dos estados, `Zé Ñandu`). A paridade (CA16.23) fecha o byte a byte.
7. **`ca16_1` do contexto recusado:** a mensagem exata da D4 só é conferida na unidade estática `conferirTrava` (a do canal pode vir antes).
8. **Telefones da varredura (CA16.1):** além de `55119000000NN`, `5542911110000`/`5542922220000` e DDD 31, a varredura aceita os exemplos de formato
   herdados do Python (`5511987654321`, `551134567890`, ...), todos sintéticos.
