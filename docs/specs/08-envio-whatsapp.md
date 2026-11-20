# 08 — Envio no WhatsApp: canal por número, trava de envio e o tratador do PESSOAL sem LLM

## Objetivo

Portar para Java o canal de envio do Python (`canal.py`, a trava de envio de `locks.py` e o `CanalDaMensagem` de
`roteamento.py`) e ligar o `TratadorDeMensagem` da spec 03 ao que o Python faz com a mensagem **sem chamar LLM**:
autorização, filtro de grupo por menção, recusas de áudio e de imagem, comandos (`LIMPAR`, `ANOTAR`, `MEMORIA`,
`ESQUECER`), aviso de limite diário e o disparo dos lembretes. Todo envio sai pela instância da Evolution do número da
conversa, sob o lock da conversa, com `mensagem_enviada` gravada antes de soltar o lock (garantia 9) e sem efeito
repetido para o mesmo `wa_msg_id` (garantia 7). O que pede LLM (o laço do agente, a transcrição e o serviço) fica atrás
de ganchos que a spec 10 preenche. Nenhum teste nem script fala com a Evolution real: tudo vai para a Evolution falsa no
loopback, que registra o que "foi enviado".

## Decisões

- **D1. Recorte** (recomendação, regra de autonomia, 2026-11-20). Entram:
  - `C:\Git\Assistente\canal.py`, menos o que já existe no Java ou vai para outra spec (D2): envios em dúvida
    (`:43-96`), `Envio` (`:99-112`), o protocolo `Canal` (`:115-129`), `_id_da_resposta` (`:132-139`) e o
    `EvolutionCanal` com `_url`, `_de_outro_perfil`, `enviar_texto`, `_manter_digitando`, `digitando`, `baixar_midia`,
    `_telefone_na_evolution` e `ids_do_bot` (`:178-275`, `:294-322`, `:355-381`);
  - `C:\Git\Assistente\locks.py:59-109`: a trava de envio por destino (`de_envio`, `envios_em_curso`,
    `quantas_travas_de_envio`), que a D9 da spec 03 deixou para cá;
  - `C:\Git\Assistente\roteamento.py`:
    - `_texto_simples`, `_eco_de_envio_em_curso` e o `CanalDaMensagem` (`:33-103`), mais o `Contexto` (`:105-114`);
    - as duas chamadas a `_eco_de_envio_em_curso` do caminho do PESSOAL (`:390` e `:415`), pendentes desde a D9 da
      spec 03;
    - `destinos_do_perfil` no PESSOAL (`:241-252`) e o `_tratar_mensagem` inteiro (`:426-520`);
  - `C:\Git\Assistente\agentes.py`, a parte sem LLM:
    - o disparo dos lembretes: `disparar_lembrete`, `_disparar_em_tarefa`, `encerrar_lembretes` e
      `verificar_lembretes` (`:84-178`), mais a subida e o desligamento do laço (`main.py:124-125`, `:157-170`);
    - os comandos no WhatsApp: `comando` e `executar_comando` (`:746-795`);
    - o limite diário: `AVISO_LIMITE` e `limite_atingido` (`:798-821`);
    - o começo do `responder`, até antes do `carimbo_agora` e da chamada ao Claude: agente inexistente ou inativo,
      comandos, limite e as três recusas de imagem (`:1027-1081`).
  - As funções do `db.py` que esse caminho chama: `registrar_enviada` (`:719-724`), `tocar_conversa` (`:311-312`),
    `eh_admin` (`:329-333`), `marcar_aviso_de_limite` (`:602-610`), `gravar_telefone_numero`/`gravar_bot_lid_numero`
    (`:171-178`) e as de lembrete (`:676-698`). `limpar_contexto`, fatos e `gasto_desde` já estão no Java (spec 06).

  Somam **~540 linhas** de Python (não vazias, sem comentário e sem docstring): canal ~211, trava de envio ~29,
  `roteamento.py` ~137 e `agentes.py` ~160. O roteiro previa ~450 sem os comandos, o limite e os lembretes, que vêm
  da spec 10 (D2).
- **D2. O corte entre canal e cérebro**, conferido função por função. "Canal" é o que fala com a Evolution ou decide
  se, por onde e quando uma mensagem sai. "Cérebro" é o que pede LLM ou serviço externo. Ficam fora da 08:
  - **spec 10**: `agentes.responder` do `carimbo_agora` em diante (`agentes.py:1083-1112`: montar o turno, `digitando`
    em volta do `conversar`, enviar a resposta, gravar o par, extração e resumo); `encaminhar_para_servico` e
    `postar_no_servico` (`roteamento.py:122-179`); a transcrição de áudio (`whatsapp.transcrever`, `whatsapp.py:134-158`:
    o motor no Java, faster-whisper ou outro, é decisão da 10); as ferramentas de lembrete (`criar`, `listar`,
    `cancelar`), que só o LLM chama;
  - **spec 11**: os envios da Central (`central.py:1178-1190` e `:1362-1370`), que vão usar o canal e a trava desta
    spec;
  - **spec 12**: `_processar_no_modulo`, `_comando_do_colaborador` e o consumo de `eco_em_duvida` no ATENDIMENTO
    (`roteamento.py:612-720`); o `ProcessadorDoAtendimento` continua o esqueleto da spec 03;
  - **spec 16**: `verificar_whatsapp` (`canal.py:324-353`), cujo único chamador é o envio em massa;
  - **já portado**: `estado_conexao` (`canal.py:277-292`) está no `/api/status` da spec 05 (`painel/StatusController`)
    e não é movido; `telefone_do_jid`, `identidade`, `lid_do_jid` e `normalizar_lid` estão em `webhook/Jids` e
    `numeros/banco/Lids` (spec 03).

  **Movido**: da spec 10 para a 08, os comandos, o limite diário, o começo do `responder` e o disparo dos lembretes
  (~160 linhas, nenhuma chama LLM). Da 08 para a 10, a transcrição. Da 08 para a 16, `verificar_whatsapp`.
- **D3. Não há envio de mídia no Python.** O `canal.py` só envia texto (`/message/sendText`) e a presença "digitando"
  (`/chat/sendPresence`). Mídia só é **baixada** (`/chat/getBase64FromMediaMessage`, `canal.py:264-275`). A 08 porta
  exatamente isso e não cria `sendMedia`: um envio de mídia seria produto novo, fora da migração (garantia 1).
- **D4. Canal por número** (`canal/`).
  - `Canais.doNumero(numero)` é a única forma de obter um canal (`canal.py:379-381`). Os testes trocam a Evolution
    (falsa no loopback), nunca o canal.
  - Toda operação confere, antes de chamar a Evolution, se a instância é deste perfil (`_de_outro_perfil`,
    `canal.py:187-193`). A do outro perfil não chama, grava o ERROR `Instância <i> é do outro perfil (o atendimento só
    opera atend-*): <ação> recusado, a Evolution não foi chamada` e devolve a falha da operação: `Envio(false)`,
    presença nenhuma, `byte[0]` no download, conjunto vazio em `idsDoBot`.
  - `Envio(ok, waMsgId, incerto, recusado)`. `incerto` e `recusado` ficam fora do `equals`, como o
    `field(compare=False)` do Python.
  - Classificação da falha do `sendText` (`canal.py:208-215`), com os nomes do httpx traduzidos para o Apache
    HttpClient 5 do `ClienteHttp`:
    - **conexão recusada ou nome que não resolve** (`httpx.ConnectError`): `incerto=false`, `recusado=false`;
    - **status 4xx, inclusive 3xx** (o `raise_for_status` do httpx recusa tudo fora de 2xx): `recusado=true`,
      `incerto=false`;
    - **o resto** (5xx, timeout de leitura, **timeout de conexão**, queda depois de conectar, corpo cortado):
      `incerto=true`, e o envio entra nos envios em dúvida (D8). O timeout de conexão é incerto no Python porque
      `ConnectTimeout` não é `ConnectError`; o Java segue igual.
  - Timeouts por leitura do `ClienteHttp`: envio 15 s, mídia 30 s, presença 13 s (`DELAY_DIGITANDO_MS/1000 + 5`),
    `fetchInstances` 10 s (`canal.py:30-38`). Sem retry nem redirect.
  - `apikey` só no header. Nem ela nem o texto da mensagem vão para o log (o Python loga o jid e a instância).
- **D5. Garantia 9: envio sob o lock, registro antes de soltar.**
  - Quem envia numa conversa segura `LocksDeConversa` (spec 03) durante o envio. `enviarTexto` só volta depois de
    gravar o `key.id` em `mensagem_enviada` (`INSERT ... ON CONFLICT DO NOTHING`, `db.py:719-724`). Assim o eco
    `fromMe` do envio, que pega o mesmo lock para ser avaliado, sempre encontra o registro.
  - Ordem fixa: lock da conversa e só depois a trava de envio do destino, nunca o contrário (`locks.py:76-81`).
  - Nenhuma conexão do banco fica segura durante a chamada HTTP (o pool é de 1, spec 03).
  - Quem chama `enviarTexto` sem segurar o lock de `(numero_id, jid)` é erro de programação. O Python só documenta
    (`canal.py:196-197`); o Java confere: `LocksDeConversa` passa a saber qual thread segura cada vaga, e
    `enviarTexto` lança `IllegalStateException` se a vaga do destino não estiver com a thread atual. É desvio
    interno, sem efeito no contrato. Um envio que de propósito não segura o lock (se as specs 11, 12 ou 16 acharem
    um no Python) usa a variante explícita `enviarTextoSemLock`, com o motivo no código.
- **D6. Garantia 7: idempotência pelo `wa_msg_id`.** O Python não repete envio: a idempotência é o dedupe do evento
  (`webhook_evento`, spec 03) antes de qualquer efeito.
  - O mesmo `key.id` entregue de novo pela Evolution (retry, entrega dupla, 20 simultâneos) produz no máximo **um**
    tratamento: uma resposta, um fato do `ANOTAR`, uma limpeza do `LIMPAR`, um aviso de limite.
  - Um tratamento que falhou no meio (envio com timeout, exceção) **não** é refeito pelo retry: o evento já está em
    `webhook_evento`. É o comportamento do Python e fica assim.
  - `mensagem_enviada` tem `UNIQUE(numero_id, wa_msg_id)`: o mesmo `key.id` devolvido duas vezes pela Evolution grava
    uma linha.
  - Lembrete: marcado como disparado **só depois** do envio confirmado. Se o envio sai e o processo cai antes do
    `marcar_disparado`, o lembrete sai de novo na próxima subida (pelo menos uma vez, como no Python,
    `agentes.py:132-136`).
- **D7. Ordem de chegada por conversa** (pendência da spec 03, "bloqueia a spec do canal"). O Python não tem `await`
  antes do lock, então dois webhooks da mesma conversa entram no lock na ordem em que chegaram. No Java, as consultas
  antes do lock disputam a conexão e podem inverter a ordem. Solução: `webhook/FilaDaConversa`.
  - O receptor, na thread do pedido e antes de responder, calcula a chave `(numero_id, resolver_jid(key))` do
    `messages.upsert` (cálculo puro, sem banco) e põe o evento numa fila FIFO dessa chave. Uma thread virtual por chave
    consome a fila, um evento por vez, e a entrada some do mapa quando a fila esvazia.
  - Evento sem jid válido, `connection.update`, `qrcode.updated` e eventos ignorados não entram em fila.
  - A fila só ordena os eventos do webhook entre si. Outros donos do lock (lembretes, e depois Central e agendador)
    continuam disputando o `LocksDeConversa` como no Python.
  - Vale nos dois perfis (a ordem do ATENDIMENTO também é a do lock, `roteamento.py:658`).
- **D8. Envios em dúvida** (`canal.py:43-96`). Em memória, por `(numero_id, identidade(jid) ou jid)`, com o texto e o
  instante monotônico; vencem em 600 s (`EM_DUVIDA_S`, comparação `agora - t < 600`). `ecoEmDuvida` consome um
  registro por eco e nunca casa texto vazio. Registram: o envio incerto (D4) e o envio `ok` sem `key.id`. No PESSOAL
  ninguém consome (o `fromMe` sem registro é ignorado como mensagem do celular, `roteamento.py:407-411`); o consumidor
  é o ATENDIMENTO (spec 12). Usa o `nucleo/Monotonico` da spec 07 (D5 da 07).
- **D9. Trava de envio e eco de envio em curso** (`locks.py:59-109`, `roteamento.py:43-60`). `nucleo/TravasDeEnvio`:
  - uma trava justa por jid do destino, comum a todos os números; enquanto segura, guarda `(numero_id, texto)` do envio
    em curso; a entrada sai do mapa quando ninguém segura nem espera;
  - todo envio desta spec (resposta, aviso, recusa, lembrete) pega a trava desde antes do POST até depois do registro;
  - `_eco_de_envio_em_curso` entra nas duas conferências do PESSOAL (fora e dentro do lock): mensagem cujo texto
    simples (`conversation` ou `extendedTextMessage.text`) é o de um envio em curso de **outro** número para cá (o
    grupo, ou o telefone/LID deste número) é ignorada como mensagem de outro número do bot.
- **D10. O tratador do PESSOAL** (`webhook/TratadorDoPessoal`, o `_tratar_mensagem`), chamado dentro do lock com a
  conversa relida. Faz, na ordem de `roteamento.py:426-520`:
  1. `tocar_conversa` (grava `ultima_mensagem_em`), mesmo se a conversa não está autorizada;
  2. não autorizada: INFO `Ignorada: conversa <jid> não autorizada` e para;
  3. número sem telefone gravado: `idsDoBot` antes de qualquer envio (descobre e grava telefone ou LID);
  4. extrai o texto (`conversation`, `extendedTextMessage.text`, legenda da imagem) e trata o grupo: sem
     `responder_sempre`, só segue se o bot foi mencionado (`mentionedJid`) ou respondido (`participant` do
     `contextInfo`); tira a menção do bot do texto e normaliza espaços por linha; em grupo, recua as linhas
     (`recuar_linhas`, com o `splitlines` do Python);
  5. monta a `Entrada` (`whatsapp.py:98-127`);
  6. imagem: tipo `imagem` e `mimetype` (`str(mimetype or "image/jpeg").split(";")[0]`);
  7. áudio: duração ausente, não numérica, bool ou negativa (inclusive NaN) responde `Não consegui entender o áudio.
     Tenta de novo ou escreve.` (`roteamento.py:494`); acima de 120 s responde `Áudio longo demais: o máximo é 2
     minutos. Manda um mais curto ou escreve.` (`:498`), as duas sem baixar; senão baixa, chama o `Transcritor` (D11)
     e, sem texto, responde de novo `Não consegui entender o áudio...` (`:510`);
  8. outro tipo sem texto (figurinha, vídeo, só menção) para sem nada;
  9. destino: `AGENTE` vai para a `RespostaDoAgente` (D12), `SERVICO` para o gancho `EncaminhamentoAoServico` (spec 10);
     outro valor dá o WARNING `Conversa <jid> autorizada, mas sem destino válido (<repr>)` (`:518`).

  Todo envio daqui sai pelo `CanalDaMensagem` (`roteamento.py:63-102`): dentro da trava de envio, confere de novo se
  a mensagem é de outro número do bot e, se for (ou se a conferência falhar), descarta com o INFO `Resposta à mensagem
  <id> descartada: ela é de outro número do bot (instância <i>)` e devolve `Envio(false)`.
- **D11. Ganchos da spec 10**, interfaces com implementação padrão nesta entrega:
  - `CerebroDoAgente.continuar(contexto, entrada, imagem)`: chamado onde o Python chamaria `conversar`; padrão só
    registra em DEBUG e não envia nada;
  - `EncaminhamentoAoServico.encaminhar(contexto, entrada)`: padrão só registra em DEBUG;
  - `Transcritor.transcrever(bytes)`: padrão lança `TranscricaoIndisponivel`, que cai no `except` do Python
    (`roteamento.py:505-506`): ERROR `Falha ao baixar ou transcrever o áudio` e a resposta `Não consegui entender o
    áudio...`. É o mesmo efeito do Whisper com falha. A 10 troca pelo motor real.

  Nos testes, versões `@Primary` registram o que receberam. O cérebro de teste pode responder pelo canal do contexto,
  para portar os testes de ping-pong entre números.
- **D12. Destino AGENTE sem LLM** (`agentes/RespostaDoAgente`, `agentes.py:1027-1081`):
  - agente inexistente ou inativo: WARNING `Conversa <jid> aponta para o agente <id>, inexistente ou inativo` e para;
  - **comandos**: fora de imagem e, em grupo (pelo `tipo_jid` da conversa), só de admin (`eh_admin(autor_jid)`; autor
    `""` nunca é admin). Exceção no comando vira a resposta `Deu problema ao executar o comando.` (`:1045`). Comando
    reconhecido: envia a resposta e para;
  - **limite diário** (`:801-821`), depois dos comandos: sem limite, segue. `gasto_desde(id, hoje) < limite`, segue.
    Senão, se `marcar_aviso_de_limite` já marcou hoje, INFO `... mensagem ignorada` e para. Se marcou agora, envia
    `Limite diário de uso atingido. Volto a responder amanhã.` (`:798`). Se o envio falha, volta `limite_avisado_em`
    ao valor lido. Exceção na conferência: ERROR e segue (`:1053-1056`);
  - **imagem**: `mimetype` fora de jpeg/png/gif/webp responde `Esse formato de imagem eu não consigo ler.` (`:1070`);
    falha no download responde `Não consegui baixar a imagem. Tenta mandar de novo.` (`:1076`); mais de 5 MiB
    (`5 * 1024 * 1024`) responde `Imagem grande demais: o máximo é 5 MB.` (`:1079`);
  - o resto vai para o `CerebroDoAgente`, com os bytes da imagem quando houver.
- **D13. Comandos** (`agentes/ComandosDoWhatsapp`, `agentes.py:746-795`), com a semântica de texto do Python
  (`nucleo/PythonTexto`):
  - `comando`: `strip()` e `split(maxsplit=1)` com o espaço Unicode do Python; nome com `strip(".,:;!?")` e `upper()`;
  - `LIMPAR` só sem argumento (`limpar_contexto`); com argumento não é comando;
  - `ANOTAR` sem argumento responde `Uso: ANOTAR <o que devo guardar>`; com argumento grava o fato (`origem
    "manual"`) e responde `Anotado como fato <n>.` com o total de fatos;
  - `MEMORIA` ou `MEMÓRIA`: `Ainda não guardei nenhum fato.` ou `Fatos guardados:\n1. ...`;
  - `ESQUECER`: sem fatos, `Não há fatos guardados para esquecer.`; o argumento passa por `strip(".,;!? ")`,
    `isdecimal()` (dígito decimal de qualquer escrita, como o árabe-índico) e `int()`, que recusa mais de 4.300
    dígitos (vira 0); fora de 1..N, `Uso: ESQUECER <número de 1 a N>. Mande MEMORIA para ver a lista.`; senão apaga e
    responde `Esqueci: <texto>`;
  - fatos e limpeza pelo `RepositorioDeConversas` da spec 06, sempre pelo `conversa_id` (garantia 3).
- **D14. Lembretes** (`agentes/DisparoDeLembretes`, `agentes.py:84-178`), só no PESSOAL:
  - `verificarUmaVez()`: lista os vencidos (`db.lembretes_vencidos`, conversa autorizada, por `disparar_em`) e dispara
    cada um que não está em andamento numa thread virtual própria; espera o ciclo até 30 s, e o que ficar preso segue
    sozinho. O laço repete a cada 30 s; exceção do ciclo só vai para o log;
  - `disparar`: número do outro perfil grava o ERROR uma vez por lembrete e não mexe nele; número inexistente,
    inativo ou `desconectado` não envia, e passadas 24 h cancela com WARNING; senão monta `⏰ Lembrete: <texto>`, com
    `\n(era para dd/MM às HH:mm; eu estava fora do ar)` se atrasou mais de 5 min (`agentes.py:107-110`), pega o lock da
    conversa, relê se continua pendente, pega a trava de envio, envia pelo canal do número (sem `CanalDaMensagem`) e
    só com `Envio.ok` marca `disparado_em`;
  - **desligamento** (`main.py:157-170`): para o laço primeiro; espera os disparos em andamento até 20 s
    (`PRAZO_LEMBRETES_NO_DESLIGAMENTO`) e interrompe o resto, com o WARNING `<n> disparo(s) de lembrete não
    terminaram em 20 s e foram cancelados`; um disparo interrompido no meio grava o WARNING `Disparo do lembrete <id>
    cancelado no meio (desligamento do bot)` e não marca;
  - chave `assistente.lembretes.tarefas-de-fundo` (padrão `true`, `false` no `application-test.yml`), como a D9 da
    spec 07 e a fixture `sem_loop_de_lembretes` do Python. Os testes chamam `verificarUmaVez()` direto.
- **D15. JSON do webhook como o `json.loads`.** O receptor da spec 03 recusa `NaN`, `Infinity` e `-Infinity` crus,
  que o Python aceita (`test_audio_nan_cru_no_json`). O leitor do webhook passa a aceitá-los
  (`ALLOW_NON_NUMERIC_NUMBERS`); o resto do contrato do receptor não muda. Só vale para `/webhook/evolution/...`; o
  painel continua com o leitor estrito das specs 02 e 06.
- **D16. Trava absoluta: nada sai para o WhatsApp de verdade.** Regra do dono, sem exceção:
  - nos testes, a Evolution é a `EvolutionFalsa` no loopback (porta efêmera), que registra cada pedido e responde como
    a Evolution; `assistente.evolution-url` do profile de teste é `http://127.0.0.1:1` e o `SemRedeTest` continua
    exigindo loopback;
  - no profile `test`, o canal recusa subir se `assistente.evolution-url` não for `127.0.0.1`/`localhost` (falha a
    subida, não o envio);
  - a paridade usa só `evolution_falsa.py` em `127.0.0.1:18701`, recusa rodar se `EVOLUTION_URL` não for esse
    endereço e não lê `.env` nenhum (padrão dos scripts anteriores);
  - JIDs e telefones sempre sintéticos (`55000000000NN`).
- **D17. Herdado**: `Clock` injetado para hora do calendário (`agora()`, `hoje()`, `disparar_em`); `Monotonico` (spec
  07) para os prazos de memória; logs com `getSimpleName()` onde o Python põe `type(e).__name__`; token mascarado no
  log (D6 da spec 03); nenhuma tabela nova (garantia 2).

## Escopo

- **Canal** (`canal/`): `Envio`, `CanalDoNumero` e `CanalEvolution` com `enviarTexto`, `digitando`, `baixarMidia` e
  `idsDoBot` (D3, D4); `Canais.doNumero`; `EnviosEmDuvida` (D8).
  - `enviarTexto(jid, texto, conversaId)`: `POST {url}/message/sendText/{instancia}` com `{"number": jid, "text":
    texto}` e o header `apikey`; `key.id` texto não vazio da resposta vira `waMsgId` e é gravado (D5); sem `key.id`,
    WARNING `A Evolution não devolveu o key.id do envio para <jid>: o eco será reconhecido pelo texto`, envio em dúvida
    e `Envio(ok=true, waMsgId=null)`; falha conforme a D4, com o ERROR `Falha ao enviar mensagem pela Evolution
    (instância <i>) para <jid>`; falha ao gravar o registro só gera ERROR `Falha ao registrar o envio <id> para <jid>`
    e o envio vale.
  - `digitando(jid)`: um `AutoCloseable` que, numa thread virtual, repete `POST /chat/sendPresence/{inst}` com
    `{"number", "presence": "composing", "delay": 8000}`, esperando o resto dos 8 s quando a Evolution volta antes; falha
    só vira DEBUG; fechar interrompe e espera a thread. Primeiro uso real na spec 10.
  - `baixarMidia(key)`: `POST /chat/getBase64FromMediaMessage/{inst}` com `{"message": {"key": key}, "convertToMp4":
    false}`; devolve os bytes do `base64` com a decodificação tolerante do `b64decode` (ignora caractere fora do
    alfabeto; preenchimento errado é erro); falha HTTP ou corpo sem `base64` lança.
  - `idsDoBot()`: telefone do número (do banco ou, sem ele, do `ownerJid` do `fetchInstances?instanceName=`, gravado
    em `numero.telefone`) e `bot_lid`; `ownerJid` que já é LID diferente do gravado vira `bot_lid`; falha na Evolution
    só gera log e devolve o que tiver (`canal.py:294-322`, `:355-376`).
- **Trava de envio** (`nucleo/TravasDeEnvio`, D9) e o `CanalDaMensagem` (D10).
- **Webhook**: `FilaDaConversa` (D7); o eco de envio em curso nas duas conferências do PESSOAL (D9);
  `NumeroDoWebhook` com `telefone` e `bot_lid`; o leitor com `NaN` (D15).
- **Tratador do PESSOAL** (D10), destinos, `Entrada`, `ContextoDaMensagem` e os ganchos da D11.
- **Destino AGENTE sem LLM** (D12), comandos (D13) e limite diário.
- **Lembretes** (D14), com o laço e o desligamento.
- **`EvolutionFalsa` de teste e `scripts/paridade/evolution_falsa.py`**: `sendText`, `sendPresence` e
  `getBase64FromMediaMessage` (ver Testes exigidos), sem mudar o que as paridades 02, 03 e 07 usam.
- **`scripts/paridade/paridade_envio.py`** (portas 18700-18799) e a seção da fatia em **`docs/poc-medicao.md`**.
- **`docs/pendencias.md`**: fecha as pendências da spec 03 sobre ordem de chegada, eco de envio em curso e trava de
  envio; abre a do motor de transcrição (spec 10).

## Fora do escopo

- Tudo o que a D2 manda para as specs 10, 11, 12 e 16: LLM, serviço, transcrição real, ferramentas de lembrete,
  Central, ATENDIMENTO (`ProcessadorDoAtendimento` continua esqueleto) e `verificar_whatsapp`.
- Envio de mídia (D3), retry de envio, fila persistente de envios.
- Expurgo de `webhook_evento` e `mensagem_enviada` (pendência da spec 03, continua aberta).
- Mudança de schema, no repo Python, no `/api/status` ou em rota do painel. Nenhuma rota HTTP nova.

## Arquivos e interfaces

- **`canal/`** (pacote novo): `Envio` (record), `CanalDoNumero` (interface), `CanalEvolution`, `Canais`
  (`doNumero(NumeroDoCanal)`), `NumeroDoCanal` (record: `id`, `instancia`, `telefone`, `botLid`, `ativo`, `status`),
  `EnviosEmDuvida` (`registrar`, `ecoEmDuvida`, `quantos`).
- **`nucleo/TravasDeEnvio`**: `<T> T comTrava(String jid, long numeroId, String texto, Supplier<T>)`,
  `List<EnvioEmCurso> emCurso()`, `int quantas()`. `LocksDeConversa` ganha o que a D5 precisa para o canal conferir
  que a vaga está segura.
- **`webhook/`**: `FilaDaConversa`; `CanalDaMensagem`; `TratadorDoPessoal` (implementa `TratadorDeMensagem`, substitui o
  bean de `TratadoresPadrao` no PESSOAL); `Entrada` (record com `paraServico()`); `ContextoDaMensagem` (conversa,
  número, canal); `Transcritor` e `EncaminhamentoAoServico` (interfaces, D11); `ProcessadorDoWebhook` com o eco em
  curso; `BancoDoWebhook` com `tocarConversa`, a conversa completa e o número com telefone e LID; `ReceptorDoWebhook`
  com a fila e o `NaN`.
- **`agentes/`**: `RespostaDoAgente`, `ComandosDoWhatsapp`, `LimiteDiario`, `CerebroDoAgente` (interface, D11),
  `DisparoDeLembretes` (com `SmartLifecycle` para o laço e o desligamento).
- **Propriedades**: `assistente.lembretes.tarefas-de-fundo=true`; no `application-test.yml`, `false`.
- **Tabelas**, sem migração: `mensagem_enviada`, `conversa` (`ultima_mensagem_em`, `contexto_desde_id`, `janela_desde_id`,
  `resumo*`, `limite_avisado_em`), `fato`, `admin`, `uso` (leitura), `lembrete`, `numero` (`telefone`, `bot_lid`),
  `webhook_evento` (spec 03).
- **Testes**: `ca08_N_...`, com `// port: <arquivo>::<teste>` nos portados.

## Critérios de aceite

- **CA08.1 Trava absoluta** (D16). Com a suíte inteira e a paridade rodadas:
  - nenhum pedido sai para fora do loopback: o `SemRedeTest` passa, o canal no profile `test` recusa subir com
    `assistente.evolution-url=http://exemplo.invalid` e todo `sendText` da suíte aparece no registro da
    `EvolutionFalsa`;
  - `paridade_envio.py` termina com erro, antes de subir qualquer lado, se `EVOLUTION_URL` não for
    `http://127.0.0.1:18701`, e nunca carrega `.env`;
  - nenhum JID fora do padrão sintético aparece em fixture, teste ou script.
- **CA08.2 Envio com sucesso.** `enviarTexto("5500000000002@s.whatsapp.net", "olá 👋", 7)` faz um `POST
  /message/sendText/teste` com `{"number": "5500000000002@s.whatsapp.net", "text": "olá 👋"}` e `apikey` certa; a falsa
  responde `{"key": {"id": "BOT1"}}`; o retorno é `Envio(ok=true, waMsgId="BOT1")` e há uma linha `(numero_id, "BOT1",
  7, enviada_em)` em `mensagem_enviada` **antes** do retorno. Texto de 60 mil caracteres com emoji e acentos chega
  igual (`test_envio_com_unicode_e_texto_enorme`). `conversaId` nulo grava `NULL`.
- **CA08.3 Falhas do envio** (D4). Nenhuma lança; todas gravam o ERROR de `canal.py:209` e nada em `mensagem_enviada`:
  - recusa de conexão: `ok=false`, `incerto=false`, `recusado=false`, sem envio em dúvida;
  - 400, 404 e 302: `recusado=true`, `incerto=false`, sem envio em dúvida;
  - 500, timeout de leitura (falsa que dorme 20 s; o envio desiste em 15 s) e conexão fechada depois do pedido:
    `incerto=true` e um envio em dúvida `(numero, jid, texto)`.
- **CA08.4 Sem `key.id`.** Resposta 200 sem `key`, com `key.id` vazio, numérico ou corpo que não é JSON: `Envio(ok=true,
  waMsgId=null)`, o WARNING de `canal.py:218`, um envio em dúvida e nada em `mensagem_enviada`
  (`test_ca02_13_envio_sem_key_id`).
- **CA08.5 Registro que falha.** Com o `INSERT` em `mensagem_enviada` falhando, o envio continua `ok` com o `waMsgId` e
  grava o ERROR `Falha ao registrar o envio BOT1 para <jid>` (`canal.py:225`).
- **CA08.6 Outro perfil** (garantia 8, D4). No ATENDIMENTO, o canal de `teste` e, no PESSOAL, o de `atend-teste` não
  fazem pedido nenhum em `enviarTexto`, `digitando`, `baixarMidia` e `idsDoBot`, gravam o ERROR de `canal.py:191` com a
  ação e devolvem a falha de cada um. Cinquenta chamadas concorrentes nunca lançam
  (`test_barreira_canal_real_concorrente_nunca_levanta`); a instância do próprio perfil chama normalmente.
- **CA08.7 Digitando.** Dentro do bloco, a falsa recebe `sendPresence` com `{"number", "presence": "composing",
  "delay": 8000}`; com a falsa respondendo na hora, o intervalo entre dois pedidos é de 8 s ou mais (sem martelar);
  falha da Evolution nunca propaga nem atrasa o bloco; dois jids simultâneos têm laços independentes; ao fechar, nenhum
  pedido novo sai (`test_digitando_*` de `test_qa_historico.py`).
- **CA08.8 Baixar mídia.** Devolve os bytes do `base64` da resposta; base64 com caracteres estranhos no meio é
  decodificado como o `b64decode`; 500, timeout, corpo sem `base64` ou com preenchimento errado lançam.
- **CA08.9 `idsDoBot`.** Com telefone gravado, não consulta a Evolution. Sem telefone, consulta `fetchInstances` uma
  vez, grava o telefone do `ownerJid` e devolve `{"<tel>@s.whatsapp.net", "<lid>@lid"}`; `ownerJid` LID grava `bot_lid`
  e não telefone; LID igual ao gravado não regrava; `ownerJid` estranho ou Evolution fora não quebra nem grava
  (`test_v2_owner_jid_*`).
- **CA08.10 Envios em dúvida** (D8). Registro casa uma vez por eco, só no mesmo número e na mesma identidade de chat;
  texto vazio nunca casa; vence aos 600 s do `Monotonico` (599 s casa, 600 s não); dois registros iguais casam dois ecos
  e o terceiro não (`test_a_*` de `test_revisao_final_05_07.py`). No PESSOAL, um `fromMe` com o mesmo texto **não**
  consome o registro (`test_qa_rf_a_pessoal_nao_consome_o_registro`).
- **CA08.11 Trava de envio e eco em curso** (D9).
  - Dois números enviando ao mesmo jid ao mesmo tempo nunca têm dois `sendText` abertos para ele (a falsa mede a
    concorrência por destino); jids diferentes não se bloqueiam; o mapa volta a zero.
  - Com o número B enviando `oi` para o telefone de A (falsa segurando o `sendText`), um `messages.upsert` em A com
    texto `oi` vindo de B é ignorado com o INFO de `roteamento.py:391`, sem pendente e sem tratamento; com outro texto,
    segue (`test_ca02_14_v2_corrida_entrega_antes_do_registro_*`).
- **CA08.12 Garantia 9: eco durante o envio.** A falsa, ao receber o `sendText`, entrega ao Java o webhook `fromMe` com
  o mesmo `key.id` **antes** de responder. O eco espera o lock, encontra `BOT<n>` em `mensagem_enviada` e é ignorado
  (DEBUG `Eco do envio <id> ignorado`); nada é tratado nem respondido. O mesmo vale para o eco que chega depois de a
  conversa ser apagada (`test_apagar_conversa_mantem_eco_reconhecido`). Todo `sendText` desta spec acontece com o lock
  da conversa seguro (`test_todo_envio_sob_o_lock`), e `enviarTexto` sem o lock lança `IllegalStateException` (D5).
- **CA08.13 Dois eventos da mesma conversa** (D7). Dez webhooks `ANOTAR item <k>` da mesma conversa, enviados em
  sequência rápida (cada um só depois do 200 do anterior), dão os fatos 1..10 na ordem de `k`, as respostas `Anotado
  como fato 1.` a `10.` na falsa nessa ordem e nunca dois `sendText` da conversa abertos ao mesmo tempo
  (`@RepeatedTest`). Dez conversas diferentes com o cérebro de teste bloqueado entram todas ao mesmo tempo
  (`test_10_conversas_simultaneas_nao_se_bloqueiam`); o mesmo jid em dois números não compartilha lock nem fila.
  Um lembrete da conversa, disparado durante o tratamento, espera o lock e sai depois da resposta.
- **CA08.14 Retry da Evolution** (D6). O mesmo `messages.upsert` (`key.id` `M1`, `ANOTAR x`) entregue 2 vezes em
  sequência e 20 vezes ao mesmo tempo, inclusive enquanto o primeiro ainda está no `sendText`, dá: 20 respostas `200
  {"ok": true}`, uma linha em `webhook_evento`, um fato, um `sendText` e uma linha em `mensagem_enviada`. O mesmo para
  `LIMPAR` (uma limpeza) e para o aviso de limite (um aviso). Um retry depois de um envio que falhou também não
  reprocessa.
- **CA08.15 Falha no meio do envio.**
  - `ANOTAR x` com o `sendText` em timeout: o fato **fica** gravado (o comando roda antes do envio), o ERROR de
    `canal.py:209` sai, o envio fica em dúvida, nada vai para `mensagem_enviada`, o lock é solto (a próxima mensagem da
    conversa é tratada) e o webhook já respondeu 200. O `fromMe` desse envio que chega depois, sem registro, é ignorado
    como mensagem do celular.
  - Aviso de limite com o envio falhando: `limite_avisado_em` volta ao valor anterior e a próxima mensagem avisa de novo
    (`test_aviso_que_nao_chegou_e_tentado_de_novo`).
  - Lembrete com envio falhando: não marca e sai no ciclo seguinte (`test_lembrete_falha_de_envio_tenta_de_novo`).
  - Evolution fora durante uma rajada: o processamento seguinte continua (`test_evolution_fora_do_ar_no_envio_nao_derruba_o_worker`).
- **CA08.16 Origem conferida antes de cada envio** (`CanalDaMensagem`). Mensagem cujo `key.id` passa a constar em
  `mensagem_enviada` de outro número, ou cujo autor passa a ser telefone/LID de um número, **enquanto** a resposta é
  gerada (cérebro de teste que grava isso antes de responder), tem a resposta descartada com o INFO de
  `roteamento.py:99-100` e `Envio(false)`; falha na conferência também descarta. Os cenários de ping-pong dos dois
  números (grupo com `responder_sempre`, individual, LID sem `remoteJidAlt`, telefones descobertos pelo
  `fetchInstances`) terminam com no máximo uma resposta, e o controle sem o filtro vira ping-pong
  (`test_ca02_14_*`).
- **CA08.17 Tratador: autorização e destino.**
  - Conversa não autorizada: `ultima_mensagem_em` atualizada, INFO de `roteamento.py:437`, nenhum envio, nenhum comando
    executado (`test_nao_autorizada_nao_executa_comando`), nenhum áudio avisado nem baixado.
  - Destino nulo ou desconhecido no banco: WARNING de `roteamento.py:518`, nada enviado.
  - `SERVICO`: o gancho recebe a `Entrada` com `paraServico()` no formato de `whatsapp.py:117-127`; o limite não se
    aplica (`test_destino_servico_ignora_limite`).
- **CA08.18 Grupo.**
  - Sem `responder_sempre`: sem menção nem resposta ao bot, nada acontece e nada é gravado; menção a outra pessoa ou
    ao outro número do bot não conta; resposta (`participant`) ao bot conta; `contextInfo` malformado não quebra;
    `idsDoBot` vazio ignora (`test_grupo_*` de `test_webhook.py`).
  - Com menção, a menção do bot sai do texto, os espaços de cada linha são normalizados e, em grupo, as linhas ficam
    recuadas com `"\n  "`; só menção, sem texto, para sem nada; corpo só de quebras não chama ninguém
    (`test_volta5.py`).
  - Com `responder_sempre`, segue sem menção.
- **CA08.19 Áudio** (D10, D11). Duração ausente, texto, bool, negativa ou `NaN` cru no JSON: `Não consegui entender o
  áudio. Tenta de novo ou escreve.` sem baixar (`roteamento.py:494`); 120 s segue e 121 s ou `Infinity` dá `Áudio longo
  demais...` sem baixar (`:498`); zero segundos baixa. Válido: baixa uma vez, chama o `Transcritor` e entrega a
  transcrição (recuada em grupo) ao destino; transcrição vazia, só quebras ou falha respondem `Não consegui
  entender...` (`:510`); com o `Transcritor` padrão (indisponível), a resposta é essa e o ERROR de `:506` sai.
  Áudio de jid desconhecido ou conversa não autorizada não baixa nem avisa.
- **CA08.20 Tipos sem texto.** Figurinha, vídeo sem legenda, `message` ausente ou de tipo estranho e `messageType` não
  texto param sem envio e sem erro (`test_mensagem_sem_texto_ou_tipo_estranho_nao_quebra`).
- **CA08.21 Agente.** Destino `AGENTE` com agente inexistente ou inativo: WARNING de `agentes.py:1035`, nada enviado.
- **CA08.22 Comandos** (D13), cada um com a resposta exata de `agentes.py:762-791`:
  - `LIMPAR` zera `contexto_desde_id`/janela/resumo sem apagar mensagens; `limpar` com pontuação de áudio (`Limpar.`)
    também; `LIMPAR tudo` vai ao cérebro; o de um jid não afeta outro;
  - `ANOTAR` sem argumento ou só espaços responde o uso; com argumento multilinha grava o texto (recuado em grupo) e
    responde a contagem;
  - `MEMORIA`/`MEMÓRIA` lista na ordem;
  - `ESQUECER` sem fatos, sem argumento, `0`, `N+1`, `-1`, `1.5`, `١` (árabe-índico, vale 1), `²` (não é decimal),
    5.000 dígitos (vira 0) e número na linha seguinte em grupo, com as respostas de `:780-791`;
  - comandos não gravam mensagem (`mensagem` sem linha nova) e nunca chamam o cérebro;
  - imagem com legenda `LIMPAR` não executa (`test_imagem_com_legenda_comando_nao_executa`);
  - exceção no comando responde `Deu problema ao executar o comando.` (`:1045`).
- **CA08.23 Comandos em grupo.** Só admin (`admin.jid` igual ao autor, inclusive vindo de `participantAlt` quando o
  `participant` é LID) executa; não admin e autor `""` mandam o texto ao cérebro; linha de admin vazia não libera
  autor inválido; admin removido pela API perde o comando; o fato vai para a conversa do grupo
  (`autoria/test_volta3.py`, `test_volta4.py`).
- **CA08.24 Limite diário** (D12). `NULL` é ilimitado; `0` bloqueia desde a primeira; abaixo do limite segue ao cérebro;
  no limite, o primeiro do dia recebe `Limite diário de uso atingido. Volto a responder amanhã.` (`agentes.py:798`) e
  os seguintes só o INFO `... mensagem ignorada`; gasto de ontem não conta e aviso de ontem não cala hoje; o aviso de
  um jid não cala o outro; 10 mensagens simultâneas no limite dão um aviso; comandos funcionam com o limite estourado;
  imagem com limite estourado não baixa; limite novo ainda estourado avisa de novo uma vez.
- **CA08.25 Imagem** (D12). `image/bmp` responde `Esse formato de imagem eu não consigo ler.` sem baixar; download com
  500 responde `Não consegui baixar a imagem. Tenta mandar de novo.`; 5 MiB + 1 byte responde `Imagem grande demais: o
  máximo é 5 MB.`; exatamente 5 MiB segue ao cérebro com os bytes; `mimetype` `image/png; codecs=x` vale `image/png`.
  Em grupo, nenhuma recusa grava mensagem.
- **CA08.26 Ganchos** (D11). Com os padrões, mensagem autorizada de texto comum para AGENTE ou SERVICO não envia nada
  e grava só o DEBUG; os ganchos de teste recebem `ContextoDaMensagem` e `Entrada` com `jid`, `tipo_jid`, `autor_jid`,
  `autor_nome` (pushName limpo, ou o número, ou `Participante`), `tipo`, `texto`, `mensagem_id` e `timestamp`
  (`isinstance(..., int)` do Python, bool incluso).
- **CA08.27 Lembretes: disparo** (D14).
  - Vencido e autorizado: um `sendText` `⏰ Lembrete: <texto>` pela instância do número da conversa, uma vez,
    `disparado_em` gravado; atrasado mais de 5 min, com a linha `(era para dd/MM às HH:mm; eu estava fora do ar)`;
    futuro, cancelado ou de conversa desautorizada não sai.
  - Número inativo, `desconectado` ou inexistente: não envia nem marca; depois de 24 h, cancela com o WARNING de
    `agentes.py:103-104`; status `conectando` ou `desconhecido` envia.
  - Cancelado enquanto esperava o lock: não sai.
  - Número do outro perfil: não envia, não mexe no lembrete e grava o ERROR de `agentes.py:98-99` uma vez por
    lembrete, mesmo com vários ciclos.
  - Limite estourado não segura lembrete; lembrete em grupo não grava no histórico.
- **CA08.28 Lembretes: laço e desligamento.** 50 lembretes de 50 conversas saem num ciclo; com o lock de uma conversa
  preso, os outros 49 saem e o preso não é disparado de novo pelo ciclo seguinte; três (e cinco, com canal lento) da
  mesma conversa saem em ordem e uma vez cada; exceção num disparo ou ao listar não derruba o laço. No desligamento, o
  disparo dentro do prazo é marcado, o preso é interrompido aos 20 s, não marcado e logado, e o lembrete esperando o
  lock não marca. Com a chave desligada, nada roda; ligada, roda só no PESSOAL.
- **CA08.29 Perfis** (garantia 8). No ATENDIMENTO não há laço de lembretes nem `TratadorDoPessoal`; no PESSOAL nenhum
  envio sai por instância `atend-*`.
- **CA08.30 Isolamento** (garantia 3). A mesma pessoa em dois números: `ANOTAR` em um não aparece no `MEMORIA` do
  outro; a resposta sai pela instância do número que recebeu (`/message/sendText/beta`), e o eco real do envio de B é
  reconhecido só em B. Nenhuma consulta nova filtra só por `jid`.
- **CA08.31 Webhook sempre 200** (garantia 4, D15). Envio que falha, exceção no tratador, cérebro de teste que lança e
  Evolution fora nunca mudam o `200 {"ok": true}`; o lock e a fila são soltos. Corpo com `NaN`, `Infinity` e
  `-Infinity` crus é processado como no Python.
- **CA08.32 Segredos** (garantia 5). Com o log capturado, a `apikey`, o token do webhook e o texto das mensagens
  enviadas não aparecem no log.
- **CA08.33 Contrato e herdados.** Nenhuma rota nova nem mudada (os OpenAPI continuam batendo); as paridades das specs
  02, 03 e 07 continuam com 0 diferenças.

## Testes exigidos

- **Integração** (`TesteDeIntegracao`, SQLite temporário, `RelogioDeTeste` + `MonotonicoDeTeste`, `EvolutionFalsa` no
  loopback), entrando pelo receptor do webhook e esperando o processamento, para CA08.2 a CA08.31 nos dois perfis.
  - `@Primary` de teste para `CerebroDoAgente`, `EncaminhamentoAoServico` e `Transcritor`, que gravam o que receberam,
    podem bloquear, lançar ou responder pelo canal do contexto.
  - Concorrência real (`CountDownLatch`, `@RepeatedTest`) em CA08.11 a CA08.14, CA08.24 e CA08.28.
- **`EvolutionFalsa` (Java) e `evolution_falsa.py`** ganham:
  - `sendText`: registra `(instância, number, text)`, devolve `{"key": {"id": "BOT<n>"}}` (n por processo), mede a
    concorrência por destino e aceita modos `sem_key_id`, `nao_json`, `400`, `302`, `500`, `timeout` (registra e dorme
    20 s), `recusada` (fecha sem responder) e um gancho "antes de responder" (para o eco da CA08.12 e as corridas da
    CA08.11);
  - `sendPresence`: registra e pode segurar o `delay`;
  - `getBase64FromMediaMessage`: devolve `{"base64": ...}` de bytes configurados (inclusive 5 MiB + 1) ou falha;
  - `fetchInstances?instanceName=` com `ownerJid` configurável (já existe na spec 02).
- **Unitários**: `Envio` (igualdade sem `incerto`/`recusado`), `EnviosEmDuvida`, `TravasDeEnvio`, `ComandosDoWhatsapp`
  (tabela de entradas Unicode), `FilaDaConversa` (FIFO, limpeza do mapa) e a classificação de falhas.
- **CA08.1**: `SemRedeTest` e um teste de subida com a URL fora do loopback; o script confere o `EVOLUTION_URL`.
- **CA08.32** com `OutputCaptureExtension` e valores sintéticos únicos.
- **Portados de `C:\Git\Assistente\tests\`** (contagem por função `test_`, sem expandir o `parametrize`; "em parte"
  é o teste que chega ao Claude ou ao serviço, portado até o gancho):
  - `webhook/test_spec02_canal.py`: **55** (envio, eco, lock, isolamento, ping-pong `ca02_14_*` e `v2_*`, `owner_jid`,
    lembretes `ca02_7_*`, `lembrete_*`, `v1_*`, `v2_encerrar_*` e `v2_lifespan_*`). Ficam fora: os já portados nas
    specs 02 e 03, Central (`ca02_8_*`, spec 11), expurgo (pendência), subida e sincronização (spec 07), `/api/status`
    (spec 05) e `v2_prazo_do_desligamento_menor_que_o_stop_grace_period` (deploy, spec 18);
  - `webhook/test_webhook.py`: **27** (áudio, imagem, grupo, autorização, destino; 4 em parte). Fora:
    `mensagem_autorizada_responde_e_grava`, `imagem_sem_legenda_grava_so_marcador` e `unicode_no_texto` (spec 10) e
    os do receptor (spec 03);
  - `webhook/test_volta1.py`: **11** (áudio e `ESQUECER`; 2 em parte);
  - `webhook/test_volta2.py`: **7** (`ESQUECER` gigante, admin parecido, LID quase igual, grupo com hífen);
  - `agente/test_agente.py`: **16** (comandos, inclusive em grupo; 1 em parte);
  - `agente/test_concorrencia_lembretes.py`: **7** (5 de lembrete e 2 de mensagens simultâneas, em parte);
  - `agente/test_qa_custos.py`: **12** (limite; 1 em parte);
  - `agente/test_qa_volta1.py`: **1**; `agente/test_qa_historico.py`: **5** (4 `digitando_*` e
    `comando_e_limite_nao_mandam_digitando`);
  - `autoria/test_volta3.py`: **7**; `autoria/test_volta4.py`: **1**; `autoria/test_volta5.py`: **13** (6 em parte);
    `autoria/test_volta7_qa.py`: **3**;
  - `mensagens/test_volta8_qa.py`: **1**; `mensagens/test_volta8_qa3.py`: **1**; `banco/test_relogio.py`: **1**;
  - `atendimento/test_revisao_final_05_07.py`: **6** (`test_a_canal_*`, `cada_envio_reconhece_um_eco_so`,
    `registro_vence_em_10_minutos`, `registro_e_do_numero_e_do_chat`); `atendimento/test_qa_revisao_final.py`: **3**
    (`texto_vazio_nunca_casa`, `eco_em_duvida_depois_do_prazo`, `pessoal_nao_consome_o_registro`);
  - `test_spec04_atendimento.py`: **6** (`test_barreira_*`).

  Somam **183 portados** (~16 em parte). Os testes do Python usam um `CanalFalso` em memória; no Java viram
  cenários da `EvolutionFalsa` HTTP, que exercitam o canal real. A lista final vai para a seção da fatia em
  `docs/poc-medicao.md`.
- **Dado sintético**: instâncias `teste`, `beta`, `atend-teste`; JIDs `55000000000NN@s.whatsapp.net`, grupos
  `120363000000000NN@g.us`, LIDs `1000000000000NN@lid`; chave `chave-evolution-falsa`; nenhum dado real.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01-07.
- **`scripts/paridade/paridade_envio.py`**, com o Python do `.venv` do repo Python, nos dois perfis, termina com
  `TOTAL DIFERENÇAS: 0`.
  - Portas reservadas 18700-18799: Evolution falsa 18701, Anthropic sentinela 18702 (registra qualquer pedido; o script
    exige **zero**), serviço sentinela 18703 (idem), Python 18710 e Java 18720. No fim, nada escutando nessas portas.
  - Ambiente sintético dos scripts anteriores (importa `paridade_numeros.py`), com `ANTHROPIC_BASE_URL` na sentinela,
    `EVOLUTION_URL=http://127.0.0.1:18701` conferido antes de subir (CA08.1) e banco novo fora dos repos (recusa
    `memoria.db*`). Cada lado recebe uma cópia do mesmo banco semeado, roda a sequência e é derrubado.
  - Semeadura: números `teste` (sem telefone, para o `fetchInstances`) e `beta`; agente ativo e inativo; conversas
    autorizada, não autorizada, de grupo sem e com `responder_sempre`, com destino nulo e com agente inativo; um admin;
    fatos; `uso` de hoje acima do limite numa conversa; lembretes vencido, atrasado, futuro, cancelado, de conversa
    desautorizada e de número inativo há mais de 24 h (disparados na subida pelo laço, que fica ligado na paridade).
  - Sequência, por perfil (no ATENDIMENTO, só a prova de que nada sai pelo tratador do PESSOAL nem pelo laço de
    lembretes):
    - comandos: `LIMPAR`, `LIMPAR.`, `ANOTAR` (sem e com argumento, multilinha), `MEMORIA`, `MEMÓRIA`, `ESQUECER` (0,
      1, N+1, `١`, gigante), em individual e em grupo (admin e não admin com menção);
    - limite: primeira e segunda mensagem no limite, comando com o limite estourado;
    - áudio sem duração, `NaN`, longo; imagem `image/bmp`, download com 500 e 5 MiB + 1;
    - não autorizada, destino nulo, agente inativo, grupo sem menção, figurinha;
    - retry: o mesmo `ANOTAR` entregue duas vezes;
    - falhas: `sendText` com 500 e sem `key.id` (`ANOTAR` grava, nada em `mensagem_enviada`).
  - Compara, por caso: o status e o corpo do webhook; os pedidos recebidos pela Evolution falsa (método, caminho, corpo,
    `apikey_ok`), em ordem; e as tabelas `mensagem_enviada` (`numero_id`, `wa_msg_id`, `conversa_id`), `fato` (texto,
    origem, conversa), `conversa` (`contexto_desde_id`, `janela_desde_id`, `resumo`, `limite_avisado_em`),
    `lembrete` (`disparado_em` vira `<marcado>`/`null`, `cancelado`), `numero` (`telefone`, `bot_lid`),
    `webhook_evento` e `mensagem` (contagem). Normalizações: só horários (`<ts>`) e o contador `BOT<n>`, que a falsa
    zera a cada lado.
  - Casos que chegariam ao Claude, ao serviço ou ao Whisper ficam fora da paridade (D11) e a sentinela prova isso.
- `docs/poc-medicao.md` ganha a seção **"Fatia 08: envio no WhatsApp, trava de envio e tratador sem LLM"**, no formato
  da fatia 05: suíte (execuções e falhas), paridade (passos por perfil, diferenças, zero pedidos às sentinelas),
  tamanho (linhas Java de produção contra as ~540 do Python, D1), portados (183, com a lista) e novos, achados do QA,
  do revisor e da paridade, tabela de tempo e tokens por etapa e o custo por linha comparado às fatias 02, 03 e 05. O
  esperado é perto de 1× da fatia 02 (concorrência e Evolution), e o fator observado vai para a seção.
