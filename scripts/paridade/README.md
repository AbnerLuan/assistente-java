# Paridade Python × Java

Compara, com o **mesmo SQLite sintético**, as respostas do backend em Python e do Java. Nunca use o banco real.

1. Gere um banco migrado pelo Python: suba o Python uma vez com `MEMORIA_DB` apontando para um arquivo novo
   (variáveis falsas, Evolution inexistente em `http://127.0.0.1:9`) e derrube. `subir_python.py` sobe o
   `main:app` do repo Python sem carregar o `.env` real.
2. `python paridade_logs.py <db> preparar` insere 700 logs sintéticos e imprime o maior id (TETO).
3. Suba o Python (porta 8765) e o Java (8766, `java -jar target/*.jar --server.port=8766`) com o mesmo
   `MEMORIA_DB` e o mesmo `JWT_SECRET` sintético (o do script), fuso America/Sao_Paulo.
4. `PYTHONIOENCODING=utf-8 python paridade_logs.py <db> comparar <TETO>`: precisa terminar com
   `TOTAL DIFERENÇAS: 0`. Use o Python do `.venv` do repo Python (tem o PyJWT).

Resultado em 2026-11-15 (spec 01): 0 diferenças em 42 verificações.

## Números (spec 02): 7 rotas de `/api/numeros`, Python x Java, com a Evolution falsa

Portas reservadas: Evolution falsa 18101, Python 18110, Java 18120. Tudo sintético: o script monta um ambiente limpo
(`PERFIL`, `MEMORIA_DB`, `JWT_SECRET` do script, `ADMIN_PASSWORD`, `MEU_NUMERO`, `EVOLUTION_URL`=falsa,
`EVOLUTION_KEY=chave-evolution-falsa`, `EVOLUTION_INSTANCE=teste|atend-teste`, `WEBHOOK_SECRET` de 32+ bytes,
`BOT_URL_INTERNA=http://bot.invalid`, HOME sintético). Nada do ambiente real nem do `.env`.

1. Gere o jar do Java: `./mvnw.cmd -q -B package -DskipTests` (ou passe `--jar`).
2. Rode, com o Python do `.venv` do repo Python, passando um arquivo `.db` NOVO numa pasta fora dos dois repos
   (o script recusa `memoria.db*` e caminhos dentro dos repos):

   `C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe scripts\paridade\paridade_numeros.py C:\Temp\paridade
umeros.db comparar`

   `--detalhes` imprime status, corpo e pedidos de cada passo; `--jar caminho.jar` escolhe o jar; `--so-python` sobe o
   Python nos dois lados (valida a sequência e a comparação consigo mesma).
3. O script faz sozinho, para PESSOAL e depois ATENDIMENTO, e para cada lado (Python, Java): cria o banco migrado pelo
   Python, semeia agentes e serviços sintéticos (ids 101 ativo e 102 inativo), sobe o servidor, zera a Evolution falsa,
   roda a mesma sequência e derruba o servidor. Termina com `TOTAL DIFERENÇAS: N` (precisa ser 0); um passo com status
   diferente do esperado pela spec aparece com `!! ESPERADO`.
4. A sequência: listar; cadastrar (ok, duplicado, extras ignorados, Evolution fora, 422 de instância/apelido/corpo,
   perfil errado, destinos); PATCH (campos, `bot_lid`, 404, 422 do pydantic, destino); sincronizar (ok, idempotente,
   500, fora, licença); status (open, close, connecting, fora do mapa, `@lid`, 404, licença, 500, JSON inválido, corpo
   vazio, fora); desconectar (ok, "not connected", 500, fora, licença, 404); excluir (principal, com conversa, outro
   perfil, 500, fora, 404 da Evolution conta, ok); mais 401 sem token e 409 do outro perfil. Compara status, corpo, os
   pedidos recebidos pela Evolution falsa (método, caminho, query, corpo, `apikey_ok`) e o estado final do banco
   (`numero`, `atendimento_config`, `conversa`, `painel_auditoria`).
5. Normalizações (o resto é comparado como vem): ordem das chaves; `status_em` vira `<novo>`/`<igual>` (relógios
   diferentes, mas a regra de só mudar ao cruzar conectado/não conectado continua conferida); nos dumps do banco,
   `status_em` vira `<ts>`. A `apikey` nunca é gravada, só se estava certa.
6. `evolution_falsa.py` também roda sozinha (`python evolution_falsa.py 18101`); o controle fica em `/_controle/*`
   (reset, pedidos, instancias, falhas; modos 500, 404, licenca, not_connected, nao_json, vazio, recusada, timeout).
   O Python reenvia o webhook do principal na subida (`sincronizar_todos`); o script descarta esse pedido antes da
   sequência.

`subir_python.py` aceita `PARIDADE_PORTA` (padrão 8765, a da paridade dos logs).

## Receptor do webhook (spec 03): `paridade_webhook.py`

Portas reservadas: 18200 a 18299 (Evolution falsa 18201, Python 18210, Java 18220). Mesmo ambiente sintético do script
dos Números (`paridade_numeros.py` é importado: `subir`, `pedir`, `ambiente`, `evolution_falsa.py`, `subir_python.py`).

1. `./mvnw.cmd -q -B package -DskipTests` e depois, com o Python do `.venv` do repo Python:

   `C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe scripts\paridade\paridade_webhook.py C:\Temp\paridade-webhook\webhook.db comparar`

   `--so-python` valida a sequência e a comparação do Python consigo mesmo; `--jar` escolhe o jar; `--detalhes`
   imprime o corpo de cada resposta. O banco é um arquivo novo FORA dos dois repos. Leva cerca de 7 minutos por lado
   (cada caso espera o processamento em segundo plano: 1 s no mínimo, até 10 s quando o Python deve mudar o banco).
2. Para PESSOAL e ATENDIMENTO, e para cada lado: banco migrado pelo Python, semeado com `beta` (ativo), `inativo`, um
   número do outro perfil (`fora`), uma conversa não autorizada do principal e duas linhas em `mensagem_enviada` (uma
   de cada número); sobe o servidor, manda os MESMOS webhooks e tira, depois de cada caso, uma foto do estado.
3. Casos: `POST /webhook` (410); token errado, de outra instância, unicode, instância desconhecida; outro perfil;
   inativo; corpo não JSON, vazio, array, null, UTF-8 inválido, formulário; `instance` diferente, nula, ausente;
   `connection.update` (open com wuid e `@lid`, close 401, 408, `loggedOut`, connecting, estado fora do mapa, sem
   state, sem data); eventos desconhecidos, vazio, sem texto, `qrcode.updated`; mensagens (dedupe, jid inválido, jid
   novo vira pendente, sem `key.id`, `fromMe` sem conversa, eco por `mensagem_enviada`, outro número do bot, a mesma
   conversa em dois números, `@lid` com `remoteJidAlt`, grupo).
4. Só entram casos que o Python descarta antes do tratamento real (agente, serviço, módulo): conversa nova só vira
   pendente, a cadastrada é não autorizada, e no ATENDIMENTO só grupo, jid inválido, tipo não suportado, eco, outro
   número do bot e dedupe. Fora: o eco de envio em curso (D9) e conversa individual no ATENDIMENTO.
5. Compara, por caso, status, corpo, as tabelas `webhook_evento`, `conversa` (sem horários) e `numero` (status,
   telefone, `bot_lid`, `ativo`) e o `GET /api/numeros` (status, telefone, `motivo`). Sem normalização nenhuma.
   Termina com `TOTAL DIFERENÇAS: N` e confere que nada ficou escutando nas portas 18200-18299.

## Conversas, custos e admins (spec 06): `paridade_conversas.py`

Portas reservadas: 18500 a 18599 (Python 18510, Java 18520, Evolution falsa 18550, só para a subida dos dois lados:
nenhuma rota do recorte chama a Evolution, a Anthropic nem a Central). Mesmo ambiente sintético dos outros scripts, com
`MEU_NUMERO=5500000000001`.

1. `./mvnw.cmd -q -B package -DskipTests` e depois, com o Python do `.venv` do repo Python (sem `-I`: o script importa
   `evolution_falsa.py` da própria pasta):

   `C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe scripts\paridade\paridade_conversas.py C:\Temp\paridade\conversas.db comparar`

   `--detalhes`, `--jar`, `--so-python` e `--perfil` valem como no `paridade_painel.py`.
2. Para PESSOAL e ATENDIMENTO, em cada lado, o script cria o banco migrado pelo Python e semeia pelo SQLite: usuários
   (leitor, editor, nada), um segundo número, agentes e serviços ativos e inativos (101/102, 201/202), conversas
   pendente, autorizadas, de grupo e do mesmo jid em outro número, mensagens (carimbo, cabeçalho de grupo, marcadores,
   escape, blocos JSON), `meta` e `historico_migrado`, `uso` em hoje, 1, 2, 3, 6 e 7 dias atrás, mês passado, conversa
   apagada e sem conversa, fatos, perfil, resumo e admins.
3. A sequência (410 passos): lista com filtros e 422 da query; detalhe; cadastro (novo, existente, cada erro de destino,
   ordem jid, número e destino, apelido); edição (cada caso, `limite_diario_usd` com `NaN`, `Infinity` e `1e400` crus);
   destino; limpar; mensagens com paginação completa e as variações da migração; fatos; perfil; resumo; custos com `dias`
   1, 7, 30, 366 e os inválidos; admins; apagar conversa (com `/api/custos` antes e depois); 401 e 403 por perfil.
4. Compara status, corpo JSON (ordem das chaves ignorada) e, nos passos de custos e de limite, o texto cru do corpo (o
   `repr` de float do Python) com a ordem das chaves. No fim compara as tabelas `conversa`, `fato`, `perfil`, `admin`,
   `mensagem` e `painel_auditoria`. Só normaliza horários gerados na hora (começam pela data de hoje).

Resultado em 2026-11-20 (spec 06): 410 passos por perfil, `TOTAL DIFERENÇAS: 0`.

## Cérebro do PESSOAL (spec 10): `paridade_cerebro.py`

Portas reservadas: 18800 a 18899 (Evolution falsa 18801, Anthropic falsa 18802, serviço falso 18803, transcritor falso 18804,
Python 18810, Java 18820). Tudo sintético, só no loopback: nada de Anthropic, Evolution, serviço ou Whisper reais.

1. `./mvnw.cmd -q -B package -DskipTests` e depois, com o Python do `.venv` do repo Python, as três variáveis EXATAMENTE assim
   (o script recusa, antes de subir qualquer lado, qualquer outro valor ou variável ausente) e um `.db` NOVO fora dos dois repos:

   `set ANTHROPIC_BASE_URL=http://127.0.0.1:18802`<br>
   `set EVOLUTION_URL=http://127.0.0.1:18801`<br>
   `set TRANSCRITOR_URL=http://127.0.0.1:18804`<br>
   `C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe scripts\paridade\paridade_cerebro.py C:\Temp\paridade\cerebro.db comparar`

   `--detalhes`, `--jar` e `--so-python` valem como nos outros. Leva cerca de 15 minutos (o serviço que trava espera os 10 s
   do prazo total em cada lado).
2. O ambiente é o sintético dos outros scripts (`paridade_numeros.py`), mais `ANTHROPIC_API_KEY` sintética. O `.env` nunca é
   lido: `subir_python_cerebro.py` (e os outros `subir_python*.py`) trocam `dotenv.load_dotenv` antes de importar o `main` e
   conferem, sem imprimir valor, que as chaves que só existem no `.env` real não chegaram ao processo. Esse Python também troca
   `whatsapp.transcrever` por um cliente do transcritor falso (mesmo contrato da D12): ele nunca carrega o faster-whisper.
3. `anthropic_falsa.py` responde por um roteiro idêntico para os dois lados, escolhido pelo marcador `#caso:<nome>` no texto da
   última mensagem do usuário (o Haiku da memória, pelo começo do prompt). Registra cada pedido (corpo JSON inteiro, versão da
   API e se a chave bate, nunca o valor). Roda sozinha: `python anthropic_falsa.py 18802`.
4. Sequência no PESSOAL (45 casos): resposta individual e em grupo (com e sem `responder_sempre`), agente sem ferramentas,
   `claude-haiku-4-5` e modelo desconhecido; cada ferramenta (criar válido, passado, `ontem`, sem `quando`, com `jid`, `quando`
   número; listar; cancelar próprio, de outro, `"abc"` e `1.9`; buscar com acento, curinga, `ß`, limite lixo, sem termos e com
   `jid`); ferramenta desabilitada e inventada; `pause_turn` com `web_search`; laço de 10 `tool_use`; texto vazio; 400, 429 com
   `retry-after: 1` e 500 três vezes; imagem com legenda; áudio para o agente e para o serviço; extração e resumo disparados;
   serviço com `reply`, sem `reply`, 500, da rede interna sem permissão e que trava; comando que vai como texto ao serviço.
   No ATENDIMENTO só a prova de que nada chega à Anthropic, ao serviço nem ao transcritor.
5. Compara, por caso, em texto canônico (chaves ordenadas; `1`, `1.0` e `true` diferem): status, corpo do webhook (cru), os
   pedidos da Anthropic falsa (em ordem), os `sendText` da Evolution, os pedidos ao serviço e ao transcritor e as tabelas
   `mensagem`, `fato`, `lembrete`, `conversa` (resumo, versão e janelas) e `uso` (todas as colunas, `custo_usd` pelo `repr`).
   Só normaliza o carimbo `[<dia>, dd/MM/yyyy HH:mm]` e o `Hoje é dd/MM/yyyy` da extração. O "digitando…" é só informativo
   (corrida de tempo no Python). Termina com `TOTAL DIFERENÇAS: N` e confere que nada ficou escutando nas portas 18800-18899.

Resultado em 2026-11-20 (spec 10): 45 casos no PESSOAL e 2 no ATENDIMENTO, `TOTAL DIFERENÇAS: 0`; 72 pedidos à Anthropic falsa em cada lado do PESSOAL e zero no ATENDIMENTO.

## Passe entre painéis (spec 09): `paridade_passe.py`

Portas reservadas: 18900 a 18999 (Python PESSOAL 18910, ATENDIMENTO 18911; Java 18920 e 18921; subidas inválidas e migração 18930 e 18931). Ambiente do `paridade_sessao.py` (importado), sem `.env`, mais `PAINEL_MASTER_SECRET` sintético nos quatro processos, um `JWT_SECRET` por perfil e `PAINEL_OUTRO_URL` `https://*.paridade.invalid` (nunca acessada). `subir_python_passe.py` é o `subir_python.py` sem a recusa de `PAINEL_*` no ambiente.

`C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe scripts\paridade\paridade_passe.py C:\Temp\paridade-passe\passe.db comparar [--so-python] [--jar x.jar] [--detalhes] [--fases ABCDE]`

Fases: **A** a mesma sequência no par Python e no par Java (emitir/trocar nos dois sentidos, replay, o próprio perfil, os 14 cabeçalhos do emitir, usuário 403, GET 405, ~90 forjados gerados com o segredo mestre e o relógio do momento, relógio, `jiter-casos.json`, 4096/4097 bytes, 10 MB chunked, `Content-Length` estranho só pelo status, campo extra, `text/plain`, sem tipo, sessão como passe e passe como Bearer); **B** cruzado nos quatro sentidos; **C** anti-replay com Python e Java ATENDIMENTO no mesmo SQLite; **D** bloqueio (5 recusas, 429 com `Retry-After`, login certo, 10 MB, 20 IPs, 3 senhas + 2 passes); **E** desligado e as 20 configurações inválidas (os dois processos saem, a saída cita a variável e nunca o valor). O bloqueio é em memória e o limite global é de 20 falhas por minuto: o destino é reiniciado a cada 14 falhas. O passe nunca é gravado em arquivo; o relatório só mostra fatos do passe (cabeçalho, ordem das claims, `exp-iat`, formato do `jti`, prefixo da URL).

## Central (spec 11a): `paridade_central.py`

Portas reservadas: 19000 a 19099 (Central falsa 19001, Anthropic falsa 19002, Evolution falsa 19003, Python 19010, Java 19020). O script recusa rodar, antes de subir qualquer lado, se `CENTRAL_URL`, `ANTHROPIC_BASE_URL`, `EVOLUTION_URL` ou `TRANSCRITOR_URL` do ambiente de quem o chama não forem exatamente os endereços acima, e não lê `.env`. O token da Central é sintético (`tok-sintetico-paridade-central-0001`).

```
set CENTRAL_URL=http://127.0.0.1:19001 & set ANTHROPIC_BASE_URL=http://127.0.0.1:19002 & set EVOLUTION_URL=http://127.0.0.1:19003 & set TRANSCRITOR_URL=http://127.0.0.1:19004
C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe scripts\paridade\paridade_central.py C:\Temp\par11a\par.db comparar --jar C:\Temp\par11a\app.jar [--so-python] [--detalhes]
```

`central_falsa.py` é a Central de mentira (http.server no loopback): registra o que a paridade compara (método, alvo cru, `Authorization`, `Idempotency-Key`, `Content-Type`, `Content-Length` e bytes do corpo) e responde por roteiro (status, cabeçalhos, JSON, texto, bytes, dormir, fechar a conexão, linha de status inválida, corpo cortado, eco do token com `{{AUTH}}` e `{{TOKEN}}`); com a fila vazia imita a RN-91 (replay, 409 `chave_reutilizada`) e o desfazer-último. Os pedidos das tarefas de fundo do Python (lembretes e revisões) respondem vazio e não entram na comparação. `exportar_ferramentas_central.py` grava (`escrever --todas`) ou confere (`conferir`) as 37 de `src/main/resources/central/ferramentas.json` contra o `FERRAMENTAS_CENTRAL` do Python (extração da D2); a paridade o roda antes de subir qualquer lado e confere o SHA-256 de `docs/contrato/integracao-openapi.json` nos dois repos.

Cada caso é uma mensagem do dono com `wa_msg_id` `PAR-<caso>` e a Anthropic falsa pede as `central_*` (casos `#caso:central-<nome>`). Compara, por caso, o webhook, os pedidos à Anthropic (o `tools` inteiro, com as 37), os pedidos à Central, os `sendText` e as tabelas `mensagem`, `mensagem_enviada` e `uso`. Roda com `CENTRAL_NUMERO` vazio (todos os casos) e com `5500000000001` (os casos de dono).

Resultado em 2026-11-20 (spec 11a): 120 casos com `CENTRAL_NUMERO` vazio e 4 com `5500000000001`, `TOTAL DIFERENÇAS: 0`; 114 pedidos à Central falsa em cada lado na primeira rodada e 3 na segunda.

## Central, pendências e rotinas de envio (spec 11b): `paridade_central.py --parte b`

Portas reservadas: 19100 a 19149 (Central falsa 19101, Anthropic falsa 19102, Evolution falsa 19103, Python 19110, Java 19120). Mesmas regras da parte a: o script recusa rodar, antes de subir qualquer lado, se `CENTRAL_URL`, `ANTHROPIC_BASE_URL`, `EVOLUTION_URL` ou `TRANSCRITOR_URL` não forem exatamente os endereços da faixa 19100 (`19101`, `19102`, `19103`, `19104`), e não lê `.env`. Recusa também fora da janela das revisões (08:00 a 21:59 de São Paulo, com folga de 20 min para a rodada): a janela usa a hora real nos dois processos, e a paridade não passa "pulando".

```
set CENTRAL_URL=http://127.0.0.1:19101 & set ANTHROPIC_BASE_URL=http://127.0.0.1:19102 & set EVOLUTION_URL=http://127.0.0.1:19103 & set TRANSCRITOR_URL=http://127.0.0.1:19104
C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe scripts\paridade\paridade_central.py --parte b --db C:\Temp\par11b\par.db --jar C:\Temp\par11b\app.jar [--so-python] [--detalhes]
```

Duas fases, cada lado sobe sozinho e é parado antes do outro:

1. **Ferramentas pelo laço** (`CENTRAL_NUMERO=5500000000001`): criar (cada forma de `lembrar_em`, os erros locais, os limites, 409, replay, 422 RN-101, 500 com retentativa), listar (filtros, 51 itens), concluir, reabrir (ids inválidos, 409, replay, 404, `operacao` nova) e `central_revisao` (com e sem competência, os dois 404, erro, inválida), pela Anthropic falsa, com as 37 ferramentas no `tools`.
2. **Rotinas**: a Central falsa entra no modo rotinas (`PUT /_controle/rotinas`) com 13 lembretes (dois iguais em formatos diferentes, um sem id, um com `lembrarEm` ilegível, um que a Evolution falsa recusa com 400, um que fica em silêncio, marcação com 404 e com 500, e um além do limite de 10 por hora) e 7 revisões fora de ordem (uma sem texto, uma com competência inválida; só 3 saem por consulta; a marcação de uma dá 404). A Evolution falsa recebe o resultado de cada `sendText` (`PUT /_controle/envios`). O script espera duas voltas dos lembretes (o laço espera 60 s antes de cada volta: ~140 s por lado) e uma consulta das revisões.

Compara a sequência de pedidos à Central (método, alvo, `Authorization`, `Idempotency-Key`, `Content-Type`, `Content-Length` e bytes do corpo, cada um também pelo validador do contrato), os `sendText` (número e texto, em ordem), as tabelas `central_lembrete`, `central_revisao` e `mensagem_enviada` (horários só como presentes ou ausentes) e os WARNINGs das rotinas, por texto e sem horário. Termina com `TOTAL DIFERENÇAS: N`.

## ATENDIMENTO, núcleo (spec 12a): `paridade_atendimento.py --parte a`

Portas reservadas: 19200 a 19299 (Evolution falsa 19201, Anthropic falsa 19202 como SENTINELA, Python 19210, Java 19220). O script recusa rodar, antes de subir qualquer lado, se `EVOLUTION_URL` ou `ANTHROPIC_BASE_URL` do ambiente de quem o chama não forem exatamente `http://127.0.0.1:19201` e `http://127.0.0.1:19202`, se houver qualquer `ATENDIMENTO_LLM_*` no ambiente (o valor nunca é impresso), se houver um `.env` no diretório de trabalho (nunca é lido) ou se o banco for um `memoria.db*`. Exige a máquina em UTC-3: a variável `TZ` não é passada aos lados (o runtime do Windows lê `America/Sao_Paulo` como UTC e o Python ficaria 3 h adiante do Java, que usa `-Duser.timezone`).

```
C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe scripts\paridade\paridade_atendimento.py --parte a --db C:\Temp\par12a\par.db --jar C:\Temp\par12a\app.jar [--so-python] [--detalhes]
```

Um lado por vez, cada um num banco novo migrado pelo Python e semeado igual: um número por modo (`ia_primeiro`, `humano_primeiro`, `so_fora_do_horario` dentro e fora do horário, `sombra`, `desligado`), todos com `agrupamento_s=3600` e `carencia_s=7200` e `ATENDIMENTO_PROVEDOR=nuvem` com chave sintética (para o `responder_em` ser gravado e nada vencer), grupo interno e alerta de 10 min, bloqueios, uma conversa em humano há 31 min, uma aguardando há 9 min 30 s (o realerta sai 60 s depois da subida) e uma antiga com destino `AGENTE`; `meta.atendimento_vivo_em` com a hora da subida, para o Python não aplicar a retomada da queda (que é da 12b).

A sequência (60 casos pelo webhook) cobre cliente novo (texto, `extendedTextMessage`, imagem, mídias, áudio longo e sem duração), atendente, eco, `fromMe` sem `key.id`, grupo, tipos ignorados, os comandos `#ia` e `#silenciar` no próprio chat (inclusive o nono dígito e o contato bloqueado), a volta à IA por tempo, o bloqueio, as conversas que não são do módulo e o `responder_em` de cada modo; depois espera o realerta. Compara por caso o status, o corpo e as tabelas `conversa`, `mensagem`, `atendimento_conversa`, `atendimento_evento`, `atendimento_config`, `bloqueio_contato` e `mensagem_enviada` (horários só como presentes ou ausentes; `responder_em` como diferença para o `ultimo_cliente_em`, em múltiplos de 10 s) e, no fim, os `sendText` (instância, jid e texto, o "há N min" normalizado), os logs do módulo (INFO, WARNING e ERROR) e que a Anthropic falsa não recebeu pedido algum. Termina com `TOTAL DIFERENÇAS: N`.

## ATENDIMENTO, pedido, IA na nuvem e agendador (spec 12b): `paridade_atendimento.py --parte b`

As mesmas portas (Evolution falsa 19201, Anthropic falsa 19202, Python 19210, Java 19220) e as mesmas recusas da parte a, antes de subir qualquer lado: `EVOLUTION_URL` e `ANTHROPIC_BASE_URL` exatamente nas falsas, nenhum `ATENDIMENTO_LLM_*` (não há empresa nesta paridade), nenhum `.env` no diretório de trabalho, banco que não seja `memoria.db`.

```
C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe scripts\paridade\paridade_atendimento.py --parte b --db C:\Temp\par12b\par.db --jar C:\Temp\par12b\app.jar [--so-python] [--detalhes]
```

Ambiente dos lados: `ATENDIMENTO_PROVEDOR=nuvem`, `ANTHROPIC_API_KEY` sintética, `ANTHROPIC_BASE_URL` na falsa e, no Java, `assistente.atendimento.tarefas-de-fundo=true`; `agrupamento_s=1` e `carencia_s=3`. A Anthropic falsa responde por roteiro, escolhido pelo marcador `#caso-N` no texto do cliente (igual nos dois lados): `responder` com 1 e com 3 mensagens, `transferir` com e sem `mensagem_cliente`, `nao_responder`, fora do contrato (duas vezes dá `erro_ia`), 500 com `x-should-retry: false` e `max_tokens`.

Seed (depois da migração do Python): um número por modo (`sombra`, `ia_primeiro`, `humano_primeiro`, `so_fora_do_horario` fora do horário), um com `max_respostas_hora=1`, um com `limite_diario_usd` já gasto, uma conversa com 12 respostas da IA seguidas, uma conversa `@lid` sem telefone e, para a recuperação, com `meta.atendimento_vivo_em` de 1 min atrás: um pedido real aberto há 5 min, um aberto há 20 min, um `enviando`, uma resposta sem envio há 3 min e uma conversa com a marca `enviando:muitos_turnos`. Sequência: a subida (recuperação e aviso), os webhooks dos casos, a espera até as falsas ficarem 15 s sem pedido e o desligamento.

Compara os pedidos à Anthropic falsa (corpo JSON inteiro, `enviado_em` e `enviada_em` sem hora), a sequência de `sendPresence` e `sendText` por instância e jid (no grupo interno, só o conjunto: os avisos de conversas diferentes chegam na ordem em que cada tarefa termina), as tabelas `atendimento_pedido` (`pedido_id`, horários e `duracao_ms` normalizados; os ids de mensagem viram a posição na conversa), `mensagem`, `atendimento_conversa`, `atendimento_evento`, `mensagem_enviada` e `uso` (`custo_usd` como vem) e os WARNING e ERROR do módulo, por texto, sem horário. `--so-python` sobe o Python nos dois lados (valida a sequência e a comparação). Termina com `TOTAL DIFERENÇAS: N`.

## Raiz do Python da Central (spec 11c, D2): a extração do commit 2615734

Os scripts da Central (`paridade_central.py`, `exportar_ferramentas_central.py`, `subir_python*.py` e os geradores de fixture) **não leem o working tree** do repo Python (`C:\Git\pessoal\assistente-py`, que pode estar numa branch antiga). Eles leem uma extração do commit `2615734` da `main` dele, fora dos dois repos, com os fins de linha em LF (sem os `-c`, o `archive` converte para CRLF nesta máquina e o SHA-256 do `central.py` não bate):

```
git -C C:\Git\pessoal\assistente-py -c core.autocrlf=false -c core.eol=lf archive 2615734 | tar -x -C C:\Temp\par11c\python
```

A raiz vem de `--raiz-python <pasta>` ou da variável `ASSISTENTE_PY_RAIZ`; sem uma das duas o script recusa rodar, e recusa também se o SHA-256 do `central.py` (`9613464a977655a5458c83e9489d08397e9dcdc5c69cf8b8aab9db6676286924`) ou do `docs/contrato/integracao-openapi.json` (`456adc58e8b44abc561e4691f1e0460deaec5b2a14a9a9f635a39c01dd9e975f`) da raiz não bater. O interpretador é o `.venv\Scripts\python.exe` do repo Python, chamado com `-I`.

## Central, gastos fixos, edições e investimentos (spec 11c): `paridade_central.py --parte c`

Portas reservadas: 19150 a 19199 (Central falsa 19151, Anthropic falsa 19152, Evolution falsa 19153, transcritor 19154 só para a recusa de endereço, Python 19160, Java 19170); a reserva da parte b passa a 19100 a 19149 e a `FAIXA` do script é `BASE_DAS_PORTAS + 49` nas partes b e c. O script recusa rodar, antes de subir qualquer lado, se `CENTRAL_URL`, `ANTHROPIC_BASE_URL`, `EVOLUTION_URL` ou `TRANSCRITOR_URL` não forem exatamente os endereços da faixa 19150, se faltar a raiz do Python ou o SHA-256 dela não bater (D2) e se a hora estiver entre 23:50 e 00:10 de São Paulo (o "hoje" dos dois processos é o relógio real e precisa ser o mesmo dia). Não lê `.env`.

```
set CENTRAL_URL=http://127.0.0.1:19151 & set ANTHROPIC_BASE_URL=http://127.0.0.1:19152 & set EVOLUTION_URL=http://127.0.0.1:19153 & set TRANSCRITOR_URL=http://127.0.0.1:19154
C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I scripts\paridade\paridade_central.py --parte c --raiz-python C:\Temp\par11c\python --db C:\Temp\par11c\par.db --jar C:\Temp\par11c\app.jar [--so-python] [--detalhes]
```

Roda com `CENTRAL_NUMERO` vazio (o dono vem do `MEU_NUMERO=5500000000001`, e as rotinas de fundo não sobem), token sintético `tok-sintetico-paridade-central-0001` e fuso America/Sao_Paulo. Os casos usam datas fixas (passado `2020-01-15`, futuro `2099-01-15`, lembrete `2099-01-15T08:00`) e, onde o padrão é a data de hoje, comparam a que cada lado preencheu. Cobre as 16 ferramentas novas (sucesso com os `ARGS` do `test_qa_central.py`, padrões omitidos e explícitos equivalentes, duas escritas na mesma resposta, PATCH e DELETE no mesmo id, PUT do saldo zero, `limpar`, uma recusa local por regra de validação, os 422 novos, "Nada mudou", 409, replay, retentativas depois de 429 e de timeout, falhas, corte por item inteiro, catálogo com ativos, resumo e pendências com o texto novo, eco do token e conversas que não são do dono). Compara os pedidos à Central (método, alvo cru, `Authorization`, `Idempotency-Key`, `Content-Type`, `Content-Length` e bytes do corpo, cada um também pelo validador do contrato, que cobre POST, PUT, PATCH, `null` do `limpar` e DELETE sem corpo), os `tool_result`, o `tools` inteiro, os `sendText` e as tabelas `mensagem`, `mensagem_enviada` e `uso`. Termina com `TOTAL DIFERENÇAS: N`. As partes a e b rodam de novo com a mesma raiz e o `tools` inteiro.

## ATENDIMENTO, transporte da empresa e integração técnica (spec 13a e 13b): `paridade_gateway.py --parte a|b`

Portas reservadas: 19300 a 19399 (Evolution falsa 19301, empresa falsa v1 em HTTP 19302, gateway falso em HTTPS 19303, Python 19310, Java 19320;
19309 é o Anthropic "falso" da parte `b`, onde nada escuta). `empresa_falsa.py` é o mesmo processo nos dois lados (v1 e gateway, com o par TLS
sintético gerado na hora). Nada de rede real, de WhatsApp real nem de dado real.

**Trava.** O script recusa rodar, antes de subir qualquer lado, se `EVOLUTION_URL`, `ATENDIMENTO_LLM_URL` ou `ATENDIMENTO_GATEWAY_URL` do ambiente de
quem o chama não forem exatamente `http://127.0.0.1:19301`, `http://127.0.0.1:19302/base` e `https://127.0.0.1:19303/api`, se houver `ANTHROPIC_*` no
ambiente, um `.env` no diretório de trabalho, ou um banco `memoria.db*`/dentro dos repos. O fuso da máquina precisa ser America/Sao_Paulo. Os lados
recebem um ambiente montado do zero (sem `.env`). Como nos scripts da Central, a raiz do Python é a extração do commit `2615734`
(`--raiz-python C:\Temp\par11c\python` ou `ASSISTENTE_PY_RAIZ`).

Rodar (jar do Java em `target\`, gerado por `./mvnw.cmd -q -B -DskipTests package`):

```
set EVOLUTION_URL=http://127.0.0.1:19301
set ATENDIMENTO_LLM_URL=http://127.0.0.1:19302/base
set ATENDIMENTO_GATEWAY_URL=https://127.0.0.1:19303/api
set PYTHONIOENCODING=utf-8
C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -u -I scripts\paridade\paridade_gateway.py --parte b --raiz-python C:\Temp\par11c\python --jar target\assistente-0.0.1-SNAPSHOT.jar --db C:\Temp\par13\gwb\par.db
```

`--so-python` sobe o Python nos dois lados (valida a sequência), `--detalhes` imprime os resultados completos. Termina com `TOTAL DIFERENÇAS: N`
(precisa ser 0) e lista as portas da faixa ainda escutando (nenhuma).

**Parte `a` (13a): o transporte.** Cada lado sobe duas vezes (síncrono, com a credencial na URL e `ATENDIMENTO_LLM_AUTH_VALOR` sentinela, e gateway) sobre
um banco novo do mesmo seed, e um webhook por caso (`#caso-N` no texto) pede à empresa falsa um comportamento. Compara o que a empresa falsa recebeu
(cabeçalhos e corpo/envelope decifrado), `atendimento_pedido`, `mensagem`, `mensagem_enviada`, `atendimento_conversa`, `atendimento_evento`, os envios
da Evolution, as linhas de log "Endpoint/Gateway da empresa", as chamadas diretas ao callback `/gateway/retorno` e a varredura da sentinela.

**Parte `b` (13b): rotas de integração e comandos do colaborador.** Três configurações, um lado por vez, cada uma num banco novo do mesmo seed:
`nuvem` (`ATENDIMENTO_PROVEDOR=nuvem`, chave sintética e URL do Anthropic na 19309; nenhum webhook de cliente), `sincrono` e `gateway`.

- *Seed* (`semear_b`): 25 pedidos com erro (`provedor` e `transporte` misturados, 21 de empresa+gateway e 23 de empresa, a credencial inteira e cruzando o
  corte de 300, 2.000 caracteres e unicode) e 2 sem erro; um número de comandos com telefone e dois autorizados (um deles chega sem o nono dígito); o
  corporativo `atend-emp`, mais um segundo e um desativado; quatro usuários do painel (`ver`, `editar`, sem função e de outra função); dois comandos
  abertos para a recuperação da subida (criados há 10 min, que recebe `FALHA`, e há 2 h, que fica sem resposta).
- *Sequência*: `GET /api/atendimento/integracao` com master, `ver`, `editar`, sem função, outra função, sem token e token ruim; `POST .../testar` nos
  mesmos casos de permissão; no síncrono os testes `responder`, 401, 503, JSON inválido, eco da credencial, resposta grande, redirecionamento e porta
  fechada; no gateway `ENVIADA_IA` com retorno, `NAO_ASSOCIADO`, login 401, envio 401 e sem retorno no prazo; cada teste espera 11 s do anterior e um
  segundo pedido imediato confere o 429. No gateway, webhooks ao número de comandos: corporativo, autorizado (com e sem o nono dígito), desconhecido,
  `fromMe`, desativado, imagem, texto de 4.001 caracteres, os retornos `responder`, `transferir` com mensagem, `nao_responder`, `NAO_ASSOCIADO`,
  `FALHA_IA` (no recibo e depois dele), status desconhecido, o mesmo `key.id` duas vezes e 31 mensagens seguidas do mesmo remetente (a 31ª responde
  `LIMITE`). No síncrono, um comando mostra o `indisponivel`.
- *Compara*: status e **texto cru** de cada resposta (só `duracao_ms`, horários e UUIDs normalizados); `atendimento_comando` (sem `id`, horários e `id_pedido`);
  `mensagem_enviada`; `painel_auditoria`; os pedidos da empresa falsa (ordenados, por causa da concorrência), os envios da Evolution (ordenados) e as linhas de log
  `Atendimento: comando`, `Comando ignorado`, `Gateway/Endpoint da empresa` (ids normalizados); que `atendimento_pedido` continua com as 27 linhas do seed;
  e a varredura da sentinela de cada configuração em respostas, log, banco (fora dos pedidos do seed, que trazem a credencial de propósito) e Evolution.
- `empresa_falsa.py` ganhou, só para a parte `b`: `forcar_v1` e `forcar_gw` (o roteiro do pedido sem marcador, que é o do Testar integração) e os casos 21
  (`transferir` com `mensagemCliente`) e 23 (`nao_responder`); os casos da parte `a` não mudaram.
