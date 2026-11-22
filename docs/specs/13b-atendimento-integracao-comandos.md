# 13b — ATENDIMENTO: integração técnica no painel e comandos do colaborador pelo gateway

## Objetivo

Portar para Java o que o painel e o colaborador fazem por cima do transporte da empresa da 13a:

- a **integração técnica** (spec 17 e 28 do Python): `GET /api/atendimento/integracao`, a situação da integração sem
  nenhum segredo, e `POST /api/atendimento/integracao/testar`, o "Testar integração", nos dois transportes e na nuvem;
- os **comandos do colaborador** (spec 27 do Python): a mensagem ao número com papel `comandos` vira
  `RECEBER_COMANDO_COLABORADOR` no gateway, e o texto do retorno volta ao colaborador.

Ao fim da 13b, a aba Integração do painel Angular, sem mudança, funciona contra o Java. O número de comandos deixa de
cair no padrão da 12a ("tratada na spec 13"). Nenhum teste fala com uma empresa real, com a Anthropic, com a Evolution
real ou com o WhatsApp.

## Decisões

- **D1. Fronteira com a 13a.** A divisão e o motivo estão na D1 da 13a. A 13b depende da 13a (`ClienteDoEndpoint`,
  `ClienteDoGateway`, `TokenDoGateway`, `EsperasDoGateway`, `MascaraDeSegredos`), da 12a (`ProcessadorDoModulo`,
  `_entrada_do_modulo`, `_ids_do_numero`, `ComandoDoColaborador`, `ConfigDoAtendimento`) e da 12b
  (`RecuperacaoDosComandos`, `ProvedorDoAtendimento.concorrencia`, o agendador).
- **D2. Recorte**, conferido função por função (~580 linhas de Python, sem docstring):
  - `C:\Git\Assistente\modulos\atendimento\rotas.py:910-1031` (94): `LIMITE_ERROS_INTEGRACAO`, `LIMITE_TEXTO_ERRO`,
    `INTERVALO_TESTES_S`, `teste_integracao`, `_erro_para_o_painel`, `_integracao_gateway`, `integracao`,
    `testar_integracao` e `_testar_gateway`;
  - `pedido.py:132-152` (17): `CONVERSA_DE_TESTE`, `TEXTO_DE_TESTE` e `de_teste`;
  - `endpoint.py`: `url_publica` (`:156-165`) e `explicar` (`:398-422`);
  - `gateway.py`: `COLABORADOR_DE_TESTE`/`REMETENTE_DE_TESTE`, `envelope_de_teste` (`:468-487`), os comandos
    (`_enviada_em`, `montar_envelope_comando` e `chamar_comando`, `:906-973`) e o teste do painel (`explicar` e
    `testar`, `:976-1067`);
  - `tarefas.py` (~245), menos `numero_de_comandos`/`jid_e_do_numero_de_comandos` (12a) e `normalizar_autorizados`/
    `autorizados_json` (validação do `PUT` da config, 14);
  - `roteamento.py:612-643` (25): `_comando_do_colaborador`.
- **D3. Encaixes da 12a e da 12b.**
  - O `ComandoDoColaborador` da 12a ganha a implementação real, `ComandosDoColaborador`, que substitui o padrão. Ela
    começa em `_comando_do_colaborador` (`roteamento.py:612-643`) e segue em `tarefas.comando_do_colaborador`. É
    chamada pela 12a sob o lock `(numero_id, jid)`, como no Python (`roteamento.py:660-665`).
  - O `RecuperacaoDosComandos` da 12b ganha o `recuperar` real (`tarefas.py:350-374`), chamado pelo agendador na
    subida.
  - O `encerrar` (`tarefas.py:377-383`) entra no `SmartLifecycle` do desligamento, depois do agendador, como em
    `main.py:178-182`.
- **D4. Um teste por vez, por instalação** (`rotas.py:917-920`, `:994-1000`, `:1024-1028`).
  - `ControleDoTesteDaEmpresa` guarda `emAndamento` e `ultimoInicio` (pelo `Monotonico`) num monitor. A conferência e
    a marcação são atômicas, como o trecho sem `await` do Python: de dez pedidos simultâneos de usuários
    diferentes, só um passa.
  - O intervalo de 10 s conta desde o início do anterior, mesmo que ele tenha falhado.
  - O 403 de permissão e os 409 vêm antes e não consomem o intervalo.
- **D5. Ordem das chaves do JSON como o `dict` do Python.** As respostas são montadas com `{**comum, ...}`, e no
  gateway a chave `versao_contrato`, que já estava em `comum` com `1`, fica na **mesma posição** com o valor `2`
  (`rotas.py:936-952`). As linhas de `erros` saem na ordem das colunas do `SELECT`, com o `erro` trocado no lugar. A
  paridade compara o texto cru (pendência da spec 06).
- **D6. Corte e máscara do erro para o painel** (`rotas.py:923-925`): primeiro `gateway.sem_segredo`, depois
  `endpoint.sem_segredo`, e só então o corte em 300 **pontos de código**. O corte nunca deixa um pedaço da credencial
  no fim. O texto do `explicar` é montado pelo servidor e não passa pela máscara (`rotas.py:1006`).
- **D7. Teste de integração sem efeito.**
  - O pedido de teste não é gravado em `atendimento_pedido`, não mexe em conversa nem em agendamento e não chega ao
    WhatsApp.
  - No gateway, o login é próprio: não usa nem troca o token em cache (`gateway.py:1005-1028`). O Bearer novo entra
    nos tokens recentes da 13a, para a máscara.
  - A espera do teste usa os identificadores de teste. Um retorno com os dados do teste não resolve pedido real, e o
    contrário também não (`test_ca28_25_dados_do_teste_do_painel_nao_resolvem_pedido_real`).
- **D8. Comandos: atomicidade e concorrência.**
  - O que no Python roda sem `await` sob o lock da conversa vira uma transação `BEGIN IMMEDIATE` na conexão única
    (D6 da 12a). Isso vale para o `INSERT ... ON CONFLICT DO NOTHING`, a contagem da última hora, a gravação do
    desfecho e do `id_pedido`, e a reserva da resposta.
  - A espera pelo gateway roda numa **thread virtual própria**, sem lock, com um `Semaphore(20)`
    (`MAX_EM_ESPERA`, `tarefas.py:46`, `:62-69`). Essa thread só pega o lock da conversa para responder.
  - As tarefas e os comandos deste processo ficam num registro em memória com monitor (`_tarefas` e
    `_deste_processo`). A recuperação da subida não mexe nos comandos deste processo.
  - O cancelamento é a interrupção da thread. O comando fica em aberto, e a próxima subida o conclui como
    `interrompido`.
- **D9. Garantias 7 e 9 nos comandos.**
  - Idempotência pelo `UNIQUE (numero_id, wa_msg_id)` de `atendimento_comando`, com `ON CONFLICT DO NOTHING`. Só quem
    inseriu segue. Um `idPedido` por comando, gravado antes do POST e nunca reenviado.
  - No máximo uma resposta por comando, reservada antes do envio (`resposta = 'enviando'`, `tarefas.py:160-164`).
  - O envio usa o canal do número de comandos (`Canais.doNumero`, spec 08), a `TravasDeEnvio` do destino e o lock
    `(numero_id, jid)`, com `mensagem_enviada` gravada pelo canal antes de soltar.
- **D10. Separação dos perfis (garantia 8).** Os beans novos levam `@NoPerfilAtendimento`. As duas rotas levam
  `@SoNoAtendimento` (spec 05): no PESSOAL dão 404 `Not Found` antes do token e da permissão, mesmo para o master e
  mesmo com a função gravada no banco.
- **D11. Testes portados com troca de preparo**, como a D17 da 13a: `EmpresaFalsa` e `GatewayFalso` no loopback, a
  config do número semeada pelo `ConfigDoAtendimento` (o papel `comandos` e os autorizados, que no Python vêm do
  `PUT` da 14) e o `Transcritor` falso da spec 10 para o áudio. Teste cuja asserção é o `PUT` da config fica com a 14,
  e os que leem arquivos do front ou dos guias não se portam.

## Escopo

- `atendimento/IntegracaoController`:
  - `GET /api/atendimento/integracao` nos três ramos: nuvem, gateway (`_integracao_gateway`) e síncrono;
  - `POST /api/atendimento/integracao/testar`: os 409, o 429, o teste síncrono e o do gateway.
- `atendimento/ControleDoTesteDaEmpresa` (D4) e `atendimento/ErroParaOPainel` (D6).
- `atendimento/PedidoDeTeste`: `de_teste` (v1) e `envelope_de_teste` (v2).
- `atendimento/ExplicacaoDoErro`: `endpoint.explicar` e `gateway.explicar`.
- `ClienteDoEndpoint.urlPublica` e `ClienteDoGateway.testar` e `chamarComando` (13a, estendidos).
- `atendimento/EnvelopeDoComando`: `montar_envelope_comando` e `_enviada_em`.
- `atendimento/ComandosDoColaborador`:
  - `_comando_do_colaborador` e `origem_do_remetente`;
  - `comando_do_colaborador`, `_seguir`, `_fixa` e `_na_ultima_hora`;
  - `processar`, `_decidir` e `_gravar`;
  - `_responder`, `_responder_sob_lock` e `_falhar_sob_lock`;
  - `recuperar` e `encerrar`.
- Testes portados, a parte `b` da paridade e a seção da fatia 13b no `docs/poc-medicao.md`.

## Fora do escopo

- **14:** o `PUT` da config com `papel` e `comandos_autorizados` (`normalizar_autorizados`, o índice único da 0011 e
  as regras do papel), `GET /api/atendimento/comandos` e o `gateway_ativo` da config.
- **17:** a assistente técnica, que também mascara com `sem_segredo`.
- **05:** `/api/docs/integracao`, já portado. Os testes dele em `test_spec17_integracao.py` são conferidos, não
  refeitos.
- Mudança do painel Angular, do contrato com a empresa e do schema.

## Arquivos e interfaces

- **`atendimento/`** (todos com `@NoPerfilAtendimento`):
  - `IntegracaoController`, `ControleDoTesteDaEmpresa`, `ErroParaOPainel`, `PedidoDeTeste` e `ExplicacaoDoErro`;
  - `EnvelopeDoComando` e `ComandosDoColaborador`, que implementa `ComandoDoColaborador` (12a) e
    `RecuperacaoDosComandos` (12b), mais o registro das tarefas.
- **`atendimento/ClienteDoEndpoint`** e **`ClienteDoGateway`** (13a) ganham `urlPublica`, `testar` e `chamarComando`.
- **Rotas**, iguais ao OpenAPI (`openapi-python-atendimento.json`): `GET /api/atendimento/integracao`
  (`integracao_api_atendimento_integracao_get`) e `POST /api/atendimento/integracao/testar`
  (`testar_integracao_api_atendimento_integracao_testar_post`), sem corpo e com `authorization` no cabeçalho.
- **Catálogo** (spec 04): função `atendimento_integracao`, com `ver` = `GET /api/docs/integracao` e `GET
  /api/atendimento/integracao`, e `editar` = `POST /api/atendimento/integracao/testar` (`permissoes.py:166-171`). O
  `POST` entra na auditoria das escritas.
- **Tabelas** (sem DDL): `atendimento_pedido` (só leitura), `atendimento_comando`, `atendimento_config`, `numero`,
  `mensagem_enviada` (pelo canal).
- **Testes:** `EmpresaFalsa`, `GatewayFalso` e o par TLS da 13a, a `EvolutionFalsa`, o `Transcritor` falso da 10 e a
  `BaseDoAtendimento`.

## Critérios de aceite

Textos citados de `C:\Git\Assistente\modulos\atendimento\`. A numeração continua a da 13a.

- **CA13.25 Permissões** (`permissoes.py:166-171`).
  - Sem token, ou com token ruim: 401 nas duas rotas.
  - Sem a função, ou sem nenhuma função: 403.
  - Com `ver`: lê a situação, e o `testar` dá 403.
  - Com `editar` e o master: lê e testa.
  - O `testar` grava a auditoria com o status real, e o `GET` não grava.
- **CA13.26 Situação na nuvem** (`rotas.py:955-966`). Com `ATENDIMENTO_PROVEDOR=nuvem`, o `GET` devolve `provedor`,
  `configurado`, `timeout_s` 300, `concorrencia`, `versao_contrato` 1, `url` null, `cabecalho_auth` null,
  `auth_definida` null e `erros` `[]`. O `POST` dá 409 `Esta instalação não usa o endpoint da empresa` (`:989`) sem
  nenhum pedido, e o usuário só de `ver` recebe 403 antes do 409.
- **CA13.27 Situação no síncrono** (`rotas.py:970-981`).
  - `url` é o `url_publica` (`endpoint.py:156-165`): sem usuário e senha, sem query, sem fragmento, terminando em
    `/v1/responder`, e é a mesma URL chamada. É `null` sem endpoint.
  - `cabecalho_auth` é o nome do cabeçalho, e `auth_definida` é só o booleano.
  - `erros` traz até 20 pedidos `provedor='empresa'` com erro, o mais novo primeiro, com `em` = `coalesce(concluido_em,
    iniciado_em)`, `pedido_id`, `modo`, `http_status`, `duracao_ms` e `erro`.
  - Nenhuma linha traz conversa, jid, telefone, nome ou texto. Unicode estranho no `erro` não derruba a rota.
  - O `erro` passa pela D6: a credencial inteira e em pedaços sai mascarada, 2.000 caracteres viram 300, e a
    credencial perto do corte não deixa pedaço.
  - A senha da URL, mesmo com caractere reservado sem codificar, nunca aparece. A URL com `@` no caminho não chega ao
    painel.
- **CA13.28 Situação no gateway** (`rotas.py:928-952`).
  - Além de `comum`, a resposta traz:
    - `modo_integracao` `gateway`, e `versao_contrato` 2 na posição da D5;
    - `url` `{base}/integracao` e `auth_url` `{base}/auth`;
    - `cabecalho_auth` e `auth_definida` null;
    - `client_id_definido`, `client_secret_definido` e `chave_definida` como booleanos;
    - `url_retorno` `{URL_PUBLICA}/gateway/retorno`, fixa e sem token, ou null sem a URL pública;
    - `token_valido_ate`, só o horário, ou null sem token em cache;
    - `retornos_descartados`, a fila da 13a;
    - `erros` só de `transporte='gateway'`, com `gateway_status`.
  - Nenhum segredo aparece: client id, secret, chave, token de retorno nem Bearer.
- **CA13.29 Testar no síncrono** (`rotas.py:984-1017`).
  - Sem endpoint: 409 `O endpoint da empresa ainda não está configurado no servidor` (`:993`), sem chamar e sem
    consumir o intervalo.
  - Com a `EmpresaFalsa`, o pedido é o `de_teste` (`pedido.py:136-152`): v1, `sombra`, conversa `teste-painel`,
    `pedido_id` novo a cada teste, o `TEXTO_DE_TESTE` e nenhum dado do banco. Vai com o `Idempotency-Key` e o
    cabeçalho de autenticação, que não vai quando `AUTH_VALOR` está vazio.
  - O prazo é de 30 s (`PRAZO_TESTE_S`, `endpoint.py:120`), e as chamadas reais continuam com 300 s.
  - A resposta é `{ok, http_status, duracao_ms, acao, mensagens, motivo, erro}`. `mensagens` e `motivo` passam pelo
    `sem_segredo`, e o corpo da empresa não volta inteiro.
  - Nada é gravado em `atendimento_pedido`, nenhuma conversa ou agendamento muda e nada vai ao WhatsApp.
- **CA13.30 Erros explicados** (`endpoint.py:398-422`). Cada código dá o texto do Python:
  - `conexao`: `:405-406`, inclusive a porta fechada, que tenta de novo com o mesmo `pedido_id`;
  - `timeout`: `o endpoint não respondeu em 30 segundos`, com um timeout de verdade pelo prazo do teste;
  - 401 e 403: `:411-412`, com o **nome** do cabeçalho e nunca o valor; outro 4xx: `:413`;
  - `http_5xx`: `:415`; `http_inesperado`: `:417`; `resposta_grande`: `a resposta passou de 256 KB`;
  - os três de contrato devolvem o `detalhe` da 12b;
  - outro código: `falha inesperada ao chamar o endpoint`.
  - Sem erro, `explicar` devolve `None` e `ok` é `true`.
  - O texto não é picotado quando a credencial tem trecho comum com ele.
- **CA13.31 Testar no gateway** (`gateway.py:1005-1067`).
  - Login próprio, envelope de teste cifrado (`:468-487`) com `teste-painel`, `5500000000001`, `5500000000000` e
    `sombra`, e `/integracao` sem renovar no 401.
  - Com `ENVIADA_IA` e retorno no prazo: `retorno.situacao` `recebido`, `status` do retorno quando é de conclusão ou
    falha e `acao` quando é uma das 3.
  - Sem retorno no prazo: `nao_chegou`, sem erro, e `ok` segue as duas etapas.
  - Com `NAO_ASSOCIADO`: `nao_aplicavel`.
  - Login recusado: `autenticacao.erro` `:984-985`, e envio não tentado. O 401 no envio dá `envio.erro` `:994`, sem
    novo login.
  - Cada código segue `explicar` (`:979-1002`), com o prazo de 30 s no `timeout`. O prazo estourado no login ou no
    envio dá `o gateway não respondeu em 30 segundos` (`:1051`).
  - `mensagem_id` passa pelo `sem_segredo` com o Bearer do teste.
  - O token em cache não muda, e nada é gravado em `atendimento_pedido`.
  - O INFO segue `:1060-1062`.
- **CA13.32 Um teste por vez** (D4). Os itens abaixo dão 429 `Aguarde o teste anterior terminar` (`rotas.py:998`,
  `:1026`), nos dois transportes:
  - dois testes ao mesmo tempo: um passa;
  - dez ao mesmo tempo, de usuários diferentes: só um passa;
  - o segundo em menos de 10 s, mesmo depois de um primeiro com falha: 429.

  Depois de 10 s, libera. O intervalo vale para a instalação, não por usuário.
- **CA13.33 Remetente do comando** (`tarefas.py:101-117`, `roteamento.py:612-643`). Na mensagem ao número de comandos:
  - `fromMe`, em qualquer forma, nunca vira comando, e o áudio `fromMe` nem é baixado;
  - sem `key.id`, grava o WARNING `roteamento.py:622`;
  - o envio de outro número do bot, gravado ou em curso com o mesmo texto, grava o INFO `roteamento.py:625-626`. Em curso com
    outro texto, não bloqueia;
  - o corporativo é um número com papel `atendimento`, ativo e com telefone, com e sem o nono dígito, e também pelo
    LID com `remoteJidAlt`. O autorizado é a lista do número de comandos;
  - o desconhecido, o parecido, o corporativo desativado ou sem telefone, o próprio número de comandos e o
    autorizado de um número de atendimento gravam o INFO `Comando ignorado na instância <i>: remetente_desconhecido`
    (`roteamento.py:630`). Não deixam linha no banco nem log com telefone, nome ou texto;
  - o número que deixou de ser de comandos vira corporativo;
  - os autorizados com JSON corrompido no banco não quebram;
  - o número de comandos sem telefone pergunta à Evolution falsa, e a falha dela grava o WARNING `roteamento.py:637-638`.
- **CA13.34 Respostas fixas** (`tarefas.py:200-210`, `:258-276`). Cada caso responde ao colaborador com o texto de
  `:36-42`, grava o `desfecho` e não chama o gateway:
  - sem o gateway ligado: `indisponivel`;
  - imagem ou outra mídia: `so_texto_audio`;
  - áudio sem transcrição: `audio_vazio`;
  - texto com mais de 4.000 caracteres: `longa`.
  - O áudio transcrito vai como texto, com `tipo` `audio`.
  - Texto vazio ou só espaço e payload malformado não viram comando.
- **CA13.35 Limite por hora** (`tarefas.py:189-197`, `:258-268`).
  - 30 comandos passam. O 31º responde `LIMITE` uma vez, e os seguintes na mesma hora ficam `limite_ignorado` com
    resposta `nenhuma`.
  - A janela desliza, e as respostas fixas também contam.
  - 33 em paralelo do mesmo remetente dão o mesmo resultado.
- **CA13.36 Envelope e chamada do comando** (`gateway.py:909-973`).
  - O envelope é `versao` 2, `RECEBER_COMANDO_COLABORADOR`, `idPedido`, `numeroRemetente`, `numeroComandos`, `nome`,
    `mensagem`, `tipo`, `enviadaEm` e `fuso`, nessa ordem. Os telefones passam pelo `telefone_para_empresa`.
  - Sem telefone do número de comandos, não há `numeroComandos`, e dá `sem_numero_comandos` sem rede. Sem nome, não
    há `nome`. O remetente `None` não explode.
  - `enviadaEm` vem do `messageTimestamp` com o offset do processo, ou é agora se ele faltar ou for inválido.
  - Unicode vai intacto.
  - O comando usa o mesmo token, POST, recibo, espera e prazo de 300 s do pedido de cliente. `NAO_ASSOCIADO` e
    `FALHA_CADASTRO` voltam só como `gateway_status`.
  - O INFO segue `:970-972`, sem telefone, nome ou texto.
- **CA13.37 Desfechos** (`tarefas.py:290-310`). Cada desfecho grava `erro`, `http_status`, `gateway_mensagem_id`,
  `gateway_status`, `aceito_em` e `retorno_em`:
  - `responder` envia as mensagens em sequência;
  - `transferir` envia só a `mensagemCliente` válida;
  - `nao_responder` não envia nada;
  - os recibos silenciosos respondem `NAO_LIBERADO`;
  - erro, timeout, `sem_retorno` e gateway fora do ar respondem `FALHA`;
  - o callback depois do prazo não gera uma segunda resposta, e o no limite do prazo responde uma vez.
- **CA13.38 Idempotência (garantia 7).**
  - O mesmo `key.id` em 5 webhooks paralelos, com 5 callbacks paralelos, dá um comando, um pedido ao gateway e uma
    resposta. O mesmo `key.id` em outro número é outro comando.
  - O `ON CONFLICT` segura mesmo sem a dedupe do webhook, e o repetido grava o INFO `tarefas.py:230`.
  - A resposta reservada nunca sai duas vezes: o INFO `:162` sai no segundo caminho.
  - O comando cancelado no envio não repete na subida.
- **CA13.39 Isolamento (garantia 3).**
  - O retorno de comando com destino divergente, outra chave ou outro token não vale.
  - Os retornos trocados entre comando e pedido de cliente são recusados nos dois sentidos.
  - O chat com o número de comandos não aparece nas listas nem gera custo.
  - A troca do número de comandos com um comando em espera responde pelo número e jid gravados no comando.
- **CA13.40 Espera, lock e concorrência** (D8).
  - A espera pelo gateway não segura o lock da conversa.
  - No máximo 20 esperas ao mesmo tempo, inclusive com 25 remetentes em paralelo.
  - O envio da resposta é sob o lock `(numero_id, jid)`, e a Evolution falsa vê `mensagem_enviada` gravada antes de o
    lock soltar.
  - Com o número de comandos excluído durante a espera, nada é enviado, com o WARNING `:168`.
  - A exceção ao abrir o comando responde `FALHA` uma vez (`:237-240`).
  - O erro ao montar o envelope, com texto na exceção, não leva o texto ao log.
- **CA13.41 Subida e desligamento** (`tarefas.py:350-383`).
  - Na subida, os comandos abertos da execução anterior viram `interrompido` e nunca são reenviados. Os criados há
    menos de 60 min recebem `FALHA`, e o de 60 min exatos também (`>=`). Os mais velhos ficam com resposta `nenhuma`.
  - O WARNING `:372-373` sai com a contagem. Os comandos deste processo não são tocados.
  - Com o canal falhando, a recuperação conclui sem exceção.
  - O agendador que recupera sobrevive à falha.
  - O desligamento cancela as esperas, e a subida seguinte as conclui.
- **CA13.42 Segredos e texto (garantia 5).**
  - Com a sentinela nos segredos da 13a, nenhuma rota da 13b, nenhum log, nenhuma tabela e nenhuma mensagem ao
    colaborador traz o valor.
  - O texto do comando não aparece no log em erro nem em exceção.
  - Os textos das rotas, dos erros e do `detail` não citam o fornecedor (`test_ca17_8_*`).
- **CA13.43 Separação dos perfis (garantia 8, D10).**
  - No PESSOAL, as duas rotas dão 404 com e sem token, até para o master, e a função gravada no banco não vale.
  - No PESSOAL, `ComandosDoColaborador` não existe.
  - No ATENDIMENTO, o número de comandos nunca passa pelo agendador nem pelo sombra.
- **CA13.44 Paridade da parte `b`** com `TOTAL DIFERENÇAS: 0` (Verificação).

## Testes exigidos

- **Unitários:**
  - `ErroParaOPainel` (máscara e corte em pontos de código) e `ExplicacaoDoErro` (cada código, inteiro e sem
    credencial);
  - `PedidoDeTeste` e `EnvelopeDoComando`;
  - `ComandosDoColaborador._decidir` e `_fixa`.
- **Integração** (`TesteDeIntegracao`/`BaseDoAtendimento`, `MockMvc` com sessão):
  - as rotas nos três ramos, com `atendimento_pedido` semeado (25 erros, `provedor` e `transporte` misturados,
    credencial e 2.000 caracteres no `erro`);
  - `EmpresaFalsa` e `GatewayFalso` com roteiro;
  - `MonotonicoDeTeste` para o intervalo, e threads reais para CA13.32, CA13.35, CA13.38 e CA13.40;
  - webhook do número de comandos pela 12a, com a `EvolutionFalsa` e o `Transcritor` falso.
- **Portados de `C:\Git\Assistente\tests\atendimento\`**, por função `test_`, sem expandir o `parametrize`, com
  `// port:`:
  - `test_spec17_integracao.py`: **64** de 88 (13 na 13a; 8 de `/api/docs/integracao` conferidos contra a 05; 3 que
    leem o front e os guias não se portam);
  - `test_spec28_gateway.py`: **13** (situação, testar e textos);
  - `test_qa_spec28_ataques.py`: **2**;
  - `test_spec28b_bearer.py`: **3** (a URL de retorno na situação);
  - `test_spec27_comandos.py`: **28** de 38 (4 na 12a; 4 do `PUT` e do papel na 14; 2 da migração 0011 não se portam);
  - `test_qa_spec27_ataques.py`: **43** de 54 (10 do `PUT`, do papel e dos autorizados na 14; 1 na 06);
  - `test_nono_digito_empresa.py`: **6** (envelope do comando e formas dos autorizados);
  - `test_qa_spec06_comandos.py`: **3** de 19 (o papel `comandos`; 16 na 12a).

  Somam **~162 portados**. A separação fina é conferida na fase vermelha, e cada teste que mudar de spec vai para as
  pendências.
- **Novos:**
  - CA13.28 com a ordem das chaves no texto cru (D5);
  - CA13.32 com dez threads;
  - CA13.40 conferindo `mensagem_enviada` antes do lock soltar;
  - CA13.43 no contexto PESSOAL.
- **Dado sintético**, como na 13a. Os números de comandos e os corporativos usam `5500000000NNN`, e os textos de
  comando são inventados ("adiciona na lista: teste NN").

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01-13a.
- **`scripts/paridade/paridade_gateway.py --parte b`:**
  - **Portas**, **recusas** e **empresa falsa** iguais às da parte `a`: Evolution falsa 19301, empresa falsa v1 19302,
    gateway falso 19303, Python 19310 e Java 19320. Na configuração nuvem, `ANTHROPIC_BASE_URL` aponta para
    `127.0.0.1:19309`, sem nada ouvindo, e `ANTHROPIC_API_KEY` é sintética. Nenhum webhook de cliente é mandado
    nessa configuração.
  - **Um lado por vez**, sobre cópias do mesmo seed, em três configurações: nuvem, síncrono (credencial na URL e
    `AUTH_VALOR` sentinela) e gateway.
  - **Seed:**
    - 25 pedidos com erro (`provedor` e `transporte` misturados, credencial, 2.000 caracteres e unicode);
    - um número de comandos com telefone, dois corporativos (um desativado) e dois autorizados (um sem o nono
      dígito);
    - um comando aberto criado há 10 min e um há 2 h, para a recuperação.
  - **Sequência:**
    - `GET /api/atendimento/integracao` com master, usuário de `ver` e sem token;
    - `POST /testar` nos casos de CA13.29 a CA13.31: `responder`, 401, 503, porta fechada e eco da credencial no
      síncrono; `ENVIADA_IA` com retorno, `NAO_ASSOCIADO`, login 401 e envio 401 no gateway. Cada teste espera 11 s
      do anterior, e um segundo pedido imediato confere o 429;
    - no gateway, webhooks ao número de comandos: corporativo, autorizado, desconhecido, `fromMe`, imagem, texto de
      4.001 caracteres e 31 seguidos do mesmo remetente;
    - o retorno de cada comando (`responder`, `transferir` com mensagem, `NAO_ASSOCIADO` e `FALHA_IA`);
    - a espera até a empresa falsa ficar 10 s sem pedido.
  - **Compara:**
    - status e **texto cru** de cada resposta (D5), normalizando `duracao_ms`, `token_valido_ate`, `em` dos
      descartes e os ids gerados;
    - os pedidos recebidos pela empresa falsa, com o envelope decifrado;
    - `atendimento_comando` (sem `id` e horários) e `mensagem_enviada`;
    - os envios da Evolution falsa e a auditoria do `testar`;
    - as linhas de log `Atendimento: comando`/`Gateway da empresa`;
    - a varredura da sentinela.
- **`docs/poc-medicao.md`**, seção "Fatia 13b: integração técnica e comandos do colaborador":
  - suíte, paridade e linhas de produção contra ~580 do Python;
  - os achados do QA e do revisor;
  - a tabela de relógio e tokens por etapa.
  - Fator esperado: perto de 1× nas rotas e ~1,5× nos comandos, pela concorrência com threads reais.
