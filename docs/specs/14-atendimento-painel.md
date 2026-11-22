# 14 — ATENDIMENTO: rotas do painel (conversas, envio pela conversa, imagem, configuração do número, grupos, resumo, modos, comandos, aguardando, bloqueios e exclusão por titular)

## Objetivo

Portar para Java as rotas de `/api/atendimento` que o painel Angular usa no dia a dia do atendimento:

- a lista e a página da conversa, com a paginação do histórico;
- a mudança de estado pelo painel ("Devolver à IA", "Assumir", "Silenciar");
- o envio de texto pela conversa (spec 25 do Python) e a imagem recebida;
- a configuração por número, os grupos do WhatsApp, os custos do número, o resumo dos números, os modos e o número de
  comandos;
- a fila de quem aguarda atendente;
- os bloqueios e a exclusão por titular (LGPD).

Ao fim da 14, essas telas do painel, sem mudança, funcionam contra o Java. As regras de estado, horário, transferência,
retenção e comandos já vêm portadas da 12a, 12b e 13. Esta entrega só as expõe pelas rotas, com o mesmo contrato do
Python. Nenhum teste fala com a Evolution real, com o WhatsApp, com a Anthropic real ou com o endpoint de uma empresa.

## Decisões

- **D1. Recorte numa spec só** (recomendação, regra de autonomia, 2026-11-20). O recorte soma **~717 linhas** de
  Python, contando linhas não vazias, sem comentário e sem docstring (o mesmo script da 12 e da 13). Fica abaixo do
  teto de ~900, então não há 14a/14b.
  - `C:\Git\Assistente\modulos\atendimento\rotas.py`, 503 linhas:
    - `:1-110`: constantes, `so_no_atendimento`, `_escapar_like`, `_exibicao`, `_trecho`, `SELECT_CONVERSA`, `_saida`
      e `_conversa`;
    - `:111-245`: `GET /conversas`, `GET /conversas/{id}`, `GET /conversas/{id}/mensagens` e
      `POST /conversas/{id}/estado`;
    - `:247-293`: `POST /conversas/{id}/mensagens`;
    - `:295-339`: `GET /conversas/{id}/mensagens/{mensagem_id}/imagem`;
    - `:341-503`: `GET` e `PUT /numeros/{id}/config`, com `ConfigIn`, `_config_saida`, `_conferir_papel` e
      `_modelos_aceitos`;
    - `:505-596`: `/comandos`, `/modos`, `/numeros/resumo`, `/numeros/{id}/custos` e `/numeros/{id}/grupos`;
    - `:598-636`: `GET /aguardando`;
    - `:860-911`: bloqueios e `DELETE /contatos/{numero_id}/{jid}`.
  - `envio.py` inteiro, 168 linhas (D2).
  - `evolution_admin.py:230-272`, 33 linhas: `TIMEOUT_GRUPOS`, `_JID_GRUPO`, `LIMITE_NOME_GRUPO`, `_grupos_de` e
    `listar_grupos`, movidos para cá pela D2 da spec 07.
  - `tarefas.py:120-133` e `:386-387`, 13 linhas: `normalizar_autorizados` e `autorizados_json`, movidos para cá pela
    spec 13 (D2 da 13b).
  - Já estão no Java e são só reaproveitados (D4): `numero_do_perfil` e `falha_da_evolution` (`rotas.py:1710-1716` e
    `:1787-1788`, specs 02 e 07), `achar`, `normalizar_jid` e `LimiteUsd` (06), `para_exibicao` (06), e as funções de
    estado, modos, horário, transferência, retenção e comandos (12a, 12b e 13).
- **D2. `POST /conversas/{id}/mensagens` e `envio.py` entram na 14, saindo da 16.**
  - A D2 da 12a deixou "envio em massa e envio pelo painel (`envio_massa.py`, `envio.py`, `rotas_envio.py`)" com a 16.
  - A rota de envio pela conversa está em `rotas.py`, ao lado das outras rotas da conversa, e o painel a usa na página
    da conversa. A função do catálogo também é própria (`atendimento_envio`, `permissoes.py`).
  - `envio.enviar_na_conversa` é a peça que o envio em massa reaproveita (`envio_massa.py:540`). Portá-la aqui deixa
    a 16 só com `envio_massa.py` e `rotas_envio.py` (`/api/atendimento/envios*`), que consomem a peça pronta.
  - O pedido desta spec cita essa rota como efeito no WhatsApp. Ela usa o canal da 08 (`Canais.doNumero`,
    `TravasDeEnvio`, `LocksDeConversa` com espera), sempre com a `EvolutionFalsa` nos testes.
- **D3. Fica fora**, conferido rota por rota no OpenAPI e no Python:
  - **15:** `GET /sugestoes`, `GET /sugestoes/resumo`, `POST /sugestoes/{pedido_id}/avaliacao`, `_desde`,
    `_transferencias` (`rotas.py:638-811`, 141 linhas) e os indicadores (`:813-858`). A 12b reservava "as sugestões, os
    pedidos e a avaliação" para a 14. A avaliação é da tela de sugestões e vai com elas. Os `pedidos` do detalhe da
    conversa ficam na 14, porque fazem parte do `GET /conversas/{id}`. A contagem `sugestoes_sem_avaliacao` do
    `/numeros/resumo` também fica, porque é só um `count`.
  - **13b:** `GET /integracao` e `POST /integracao/testar` (`:913-1037`).
  - **16:** `/api/atendimento/envios*` (`rotas_envio.py`) e `envio_massa.py`.
  - **17:** `GET /api/atendimento/assistente` e o resto de `rotas_assistente.py`. A rota está em outro arquivo, é da
    função `atendimento_assistente` e devolve a situação da assistente técnica, que é da 17.
- **D4. Peças reaproveitadas, sem duplicar regra.**
  - **Conversas (06):** `ExibicaoDeMensagem` (`para_exibicao` com `migrada=False`), `MARCADORES`, `Jids.normalizar`,
    `Jids.valido` e o `achar` com `"<o que> não encontrado"`.
  - **Atendimento (12a, 12b e 13):**
    - `ConfigDoAtendimento`: `config`, `atualizarConfig`, `numeroDeComandosId`, `comandosAutorizados` e
      `temConversaAguardando`;
    - `EstadoDaConversa.mudarEstado`, com `EstadoRecusado` e `LookupError`, e `registrarAtendente` com `origem` e
      `dentro`;
    - `BloqueiosDeContato`: `listar`, `bloquear` e `desbloquear`;
    - `Modos.motivoDaResposta` e `MOTIVOS_QUE_RESPONDEM`;
    - `HorarioComercial`: `validarHorario`, `validarFuso`, `dentroAgora`, `DIAS` e `HorarioInvalido`;
    - `Transferencias`: `motivoDaConversa`, `ultimaDoCliente` e `MARCA_AUTOMATICA`;
    - `Retencao.apagarTitular`;
    - `ComandosDoAtendente.normalizarTelefone`;
    - `EscolhaDoProvedor`: `configurado`, `nuvemAtiva` e `PROVEDOR`;
    - `EmpresaDoAtendimento.gatewayAtivo()` (13a).
  - **Canal e locks (08):** `Canais.doNumero`, `CanalDoNumero.enviarTexto` e `baixarMidia`, `Envio` (`ok`,
    `incerto`, `waMsgId`), `TravasDeEnvio.comTrava`, `LocksDeConversa.comLock(numeroId, jid, espera, ...)` com
    `ConversaOcupada`, e `Entrada`.
  - **Núcleo:**
    - `numeroDoPerfil` e `falhaDaEvolution` saem do `NumerosController` para um lugar comum, sem mudar o
      comportamento (por exemplo `numeros/NumerosDoPerfil`);
    - `ClienteAnthropicModelos` e `MODELOS_RESERVA` (05);
    - `SemAcento` (10), `PythonTexto` (08), `JsonDoPython`/`JsonDoPythonLido`/`ReprDeFloat` (06), `Pydantic`,
      `CorpoDoPedido`, `TextoParaBanco`, `AuditoriaDeEscritas`, `@SoNoAtendimento` (05) e `@NoPerfilAtendimento`
      (12a).
- **D5. Efeitos externos e trava absoluta.** Três rotas falam com a Evolution, e nenhuma chama LLM:
  - `POST /conversas/{id}/mensagens`: `sendText` pelo canal da 08, com `mensagem_enviada` gravada pelo canal;
  - `GET .../imagem`: `getBase64FromMediaMessage` pelo `baixarMidia` da 08;
  - `GET /numeros/{id}/grupos`, e o `PUT /config` com grupo novo: `GET /group/fetchAllGroups/{instancia}?
    getParticipants=false`, com timeout de 30 s, por um método novo `ClienteEvolution.listarGrupos`.

  O `ia_modelo`, com o provedor `nuvem`, confere a lista de modelos pelo `ClienteAnthropicModelos` da 05
  (`GET /v1/models`, cache de 1 h, reserva em falha). Com `empresa`, só a lista de reserva, sem pedido nenhum
  (`rotas.py:439-444`).

  **Trava:**
  - nos testes, só a `EvolutionFalsa` e a `AnthropicFalsa` no loopback;
  - a `AnthropicFalsa` recusa e conta qualquer `POST /v1/messages`, e todo teste da 14 termina com **zero**;
  - o `SemRedeTest` continua cobrindo toda URL externa;
  - nenhum WhatsApp real e nenhuma Evolution real, nem na paridade (D15).
- **D6. Atomicidade igual à do asyncio** (D6 da 12a). O Python é de uma thread só, e cada trecho sem `await` é
  atômico. No Java, cada um vira uma transação `BEGIN IMMEDIATE` na conexão única:
  - **Envio:**
    - o `_da_chave` sem lock (`envio.py:186`) só lê. Quando vira `incerto` por reserva vencida, o `UPDATE` condicional
      `AND estado = 'enviando'` basta;
    - o `reservar`, sob o lock da conversa, é uma transação: relê a chave, conta o minuto e faz o `INSERT ... ON
      CONFLICT(chave) DO NOTHING`;
    - o `registrar` grava o histórico e conclui a reserva dentro da transação do `registrarAtendente(..., dentro)` da
      12a.
  - **Config:** a primeira conferência do papel roda antes da Evolution, sem transação. A segunda conferência e a
    gravação ficam na mesma transação (`rotas.py:493-501`). A violação do índice único da migração 0011 (dois números
    de comandos) vira 409.
  - **Exclusão por titular:** roda sob `LocksDeConversa.comLock(numeroId, jid)`, sem prazo (`locks.da_conversa` sem
    `espera`, `rotas.py:909`).
  - **Imagem:** um `Semaphore(3, true)` por processo, só em volta do download (`rotas.py:253`, `:323`).
- **D7. Ordem das validações igual à do FastAPI.**
  1. O 422 do caminho, da query e do corpo, numa lista só. No corpo, os erros saem na ordem dos campos do modelo, e o
     `extra_forbidden` por último. Isso foi conferido no Python: `modo`, `agrupamento_s`, `horario_json`, `fuso`,
     `carencia_s`, `grupo_interno_jid`, `papel`, `comandos_autorizados` e, por fim, `xyz`.
  2. As regras do handler, na ordem do código. A ordem de cada rota está no seu CA.

  O 404 de número (`Número não encontrado`) e o de conversa (`Conversa de atendimento não encontrada`) vêm depois do 422
  e antes das regras.
- **D8. Formato da resposta igual ao do Python** (garantia 1). A paridade compara o texto cru (pendência da 06).
  - **Ordem das chaves**, a do `dict` do Python:
    - a lista segue as colunas de `SELECT_CONVERSA` e depois `ultima_mensagem`;
    - o detalhe é `{**conversa, **aguardando, ...}`. `aguardando_humano_desde` fica na posição que já tinha, e
      `motivo_transferencia` entra depois de `ultima_mensagem`. Depois vêm `pedidos`, `mensagens`,
      `mensagens_anteriores` e `eventos`;
    - cada pedido segue as colunas do `SELECT`, sem `mensagens_json`, com `mensagens` no fim. Cada evento segue as
      colunas, sem `dados_json`, com `dados` no fim;
    - a config segue as colunas de `atendimento_config` (sem `comandos_autorizados_json`) e depois
      `comandos_autorizados`, `provedor`, `provedor_configurado`, `endpoint_configurado` e `gateway_ativo`;
    - `apagar_titular` tem duas ordens. Sem conversa: `conversas, mensagens, pedidos, eventos, uso_anonimizado,
      assistente_fios`. Com conversa: `conversas, assistente_fios, mensagens, pedidos, eventos, uso_anonimizado`
      (`retencao.py:181-195`, conferido no Python).
  - **JSON compacto** (`,` e `:`), UTF-8 sem escape do que não é ASCII, como o `JSONResponse` do Starlette.
  - **Números reais** pelo `ReprDeFloat`: `0.0`, `1.0` e `1.5e-07`.
  - **JSON gravado no banco:** `mensagens_json` e `dados_json` são lidos pelo `JsonDoPythonLido` e escritos de novo
    pelo escritor da 06. Um `NaN` gravado dá 500 nos dois, porque o Starlette usa `allow_nan=False`. O corpo do 500
    pode divergir (desvio aceito), e quem grava nunca grava valor não finito.
  - **Imagem:** os bytes crus, com `Content-Type` `image/jpeg|png|gif|webp` sem `charset`, `Cache-Control: no-store`,
    `X-Content-Type-Options: nosniff` e `Content-Disposition: inline` (`rotas.py:336-338`).
- **D9. `{jid}` no caminho** (D11 da 06, reaplicada).
  - Um jid ASCII inválido dá o 422 de `normalizar_jid` (`rotas.py:1077`), e um grupo dá o 422 de `_jid_de_pessoa`
    (`:873`).
  - O firewall estrito do Spring barra com 400 o caminho que tem caractere fora do ASCII (`%E2%80%AE...`), `%2F`,
    `%2e`, `..`, `;` ou `%00`. O Python daria 404, 405 ou 422.
  - Os testes portados que aceitam `{404, 405, 422}` passam a aceitar também 400, sempre conferindo que **nada foi
    apagado**. O caso `%E2%80%AE5542999990001` de `test_ca08_5_jid_malformado_422` espera 400 no Java.
  - Divergência aceita: o painel só manda jid de dígitos, e o firewall não é afrouxado.
- **D10. Isolamento** (garantia 3).
  - Toda consulta filtra por `conversa_id` ou `numero_id`. A imagem exige `m.id = ? AND m.conversa_id = ?` e a conversa
    do módulo (`rotas.py:310-315`).
  - Bloqueio, desbloqueio e exclusão usam `(numero_id, jid)`. Os contadores do resumo e os custos são por
    `c.numero_id`.
  - Nenhuma query filtra só por `jid`. Isso se confere por leitura no revisor.
- **D11. Permissões, perfis e auditoria.**
  - O catálogo do Java já tem as funções e as rotas (`CatalogoDePermissoes`, espelho de `permissoes.py`):
    - `atendimento_conversas`: ver = lista, detalhe, mensagens e imagem; editar = estado;
    - `atendimento_envio`: só editar, com o `POST .../mensagens`;
    - `atendimento_config`: ver = config, grupos, custos, comandos, modos e resumo; editar = `PUT /config`;
    - `atendimento_fila`: ver = aguardando;
    - `atendimento_bloqueios`: ver = lista; editar = `POST` e `DELETE`;
    - `atendimento_exclusao`: só editar.

    O 403 é `{"detail": "<função>"}`. Com `trocar_senha`, é `{"detail": "trocar_senha"}`.
  - **Perfis** (garantia 8):
    - os beans novos levam `@NoPerfilAtendimento`, e toda rota leva `@SoNoAtendimento`;
    - no PESSOAL, toda rota do recorte dá 404 `{"detail": "Not Found"}` antes do token e da permissão, mesmo para o
      master e com a função gravada no banco (`rotas.py:57-59`).
  - **Auditoria:**
    - toda escrita (`POST`, `PUT` e `DELETE`, `main.py:190`) grava uma linha em `painel_auditoria` com o status real,
      inclusive 4xx e 5xx, a rota-modelo e o `alvo` só com os parâmetros de caminho que são ids
      (`{"numero_id": 2}`, `{"conversa_id": 1}`), nunca o `jid` (`rotas.py:162-163`). O `alvo` sai no formato do
      `json.dumps` padrão (`", "` e `": "`);
    - leituras não gravam, nem a imagem.
- **D12. Tempo pelo `Clock`.**
  - A reserva vence quando passa de 300 s (`envio.py:138`). Em 300 s exatos, ainda não venceu.
  - O limite por minuto conta `criado_em >= agora - 60 s`, em texto ISO de segundos (`:160-167`).
  - Nos custos do número, o "hoje" é o dia de `db.agora()`, e `desde` é hoje - 29 dias (`rotas.py:578-579`).
  - O `dentro`/`fora` do resumo vem de `HorarioComercial.dentroAgora` (12a).
  - Nada aqui usa o `Monotonico`.
- **D13. `PUT /config` e o provedor.** O PUT recusa os modos que não são `desligado` sem provedor configurado
  (`rotas.py:459-462`), com a mensagem da nuvem ou a da empresa. `provedor_configurado` e `endpoint_configurado` (o
  sinônimo antigo) vêm do `EscolhaDoProvedor.configurado()`. `gateway_ativo` vem da `EmpresaDoAtendimento` (13a). O PUT
  nunca devolve a URL, a credencial da empresa nem a chave da Anthropic (garantia 5).
- **D14. Testes portados com troca de preparo** (D15 da 12a).
  - O estado de partida vem pelo webhook da 12a (`ProcessadorDoModulo`) com a `EvolutionFalsa`, ou é semeado no
    banco. Os testes mistos com agendador rodam o `Agendador.ciclo()` da 12b direto, com a `EmpresaDeTeste` no lugar
    da fixture `empresa`.
  - O `grupos_da_evolution` do Python, que troca `listar_grupos` por monkeypatch, vira a `EvolutionFalsa` com roteiro
    para `fetchAllGroups`. Assim o parser de `_grupos_de` também é exercitado.
  - Os testes que leem arquivos do Python (migrações, `Caddyfile`, `.env.example` ou o código-fonte por varredura)
    não se portam.
- **D15. Paridade** em `scripts/paridade/paridade_painel_atendimento.py`, portas 19400-19499. Os detalhes estão na
  Verificação.
- **D16. Herdados** (specs 02, 04, 05 e 06), valendo para as rotas novas:
  - corpo lido antes do token, teto de 1 MiB com 413, UTF-8 inválido com 400;
  - surrogate solto escapado no JSON dá o 422 `string_unicode` (`main.py:231-250`, `TextoParaBanco`);
  - o 422 sai só com `loc`, `msg` e `type`, **sem o `input`**. Isso faz o "sem eco" do CA25.12;
  - `Id` fora de 1..2^63-1 dá 422;
  - `limite_diario_usd` usa o leitor estrito da D6 da 06.
- **D17. Logs** com o texto do Python e `getSimpleName()` no lugar de `type(e).__name__`:
  - `Imagem indisponível (instância <i>, mensagem <id>): <Exceção>` (WARNING, `rotas.py:326-327`);
  - `Atendimento: falha ao registrar o envio pelo painel na conversa <id>` (ERROR com a pilha, `envio.py:130-131`);
  - os de `_chamar`/`_exigir_sucesso`/`_json` da Evolution (spec 02) e `A Evolution devolveu um formato inesperado em
    GET /group/fetchAllGroups/<i>` (`evolution_admin.py:259`);
  - o do outro perfil, com a ação `listar os grupos` (spec 07).

  Nunca vão para o log o texto enviado, o token, a chave da Evolution, o `base64` nem os bytes da imagem.

## Escopo

- **Conversas** (`ConversasDoAtendimentoController`):
  - `GET /api/atendimento/conversas`, com os filtros:
    - `numero_id`;
    - `estado` (`ia|humano|silenciada|aguardando`, onde `aguardando` é humano com espera);
    - `busca`, de até 100 caracteres, com strip, `sem_acento` no apelido e `LIKE` cru no jid, com `\ % _` escapados;
    - `limite`, de 1 a 200, com padrão 50;
    - `antes_de`, na ordem `(coalesce(ultima_mensagem_em, criada_em), id) DESC`.
  - `GET /conversas/{id}?limite=` (1..500, padrão 100): conversa, aguardando, os 50 últimos pedidos reais, as
    mensagens em ordem cronológica, `mensagens_anteriores` e os 100 últimos eventos.
  - `GET /conversas/{id}/mensagens?antes_de=&limite=` (1..200, padrão 100): as mensagens em ordem cronológica e o
    `proximo`.
  - `POST /conversas/{id}/estado`, com `EstadoIn {estado}`.
- **Envio pela conversa** (`EnvioPeloPainel`, porte de `envio.py`):
  - `validarTexto`, `validarChave`, `enviarNaConversa` (pública, para a 16), `enviarPeloPainel`, `Recusa`,
    `ResultadoPainel` e `STATUS`;
  - a rota `POST /conversas/{id}/mensagens` com `MensagemIn {chave ≤ 128, texto ≤ 40000}`.
- **Imagem** (`ImagemDaMensagem`): `_tipo_da_imagem`, o semáforo e a rota.
- **Configuração do número** (`ConfigDoNumeroController` e `GravacaoDaConfig`):
  - `GET` e `PUT /numeros/{id}/config`, com `ConfigIn` (`extra="forbid"`), `_config_saida`, `_conferir_papel` e
    `_modelos_aceitos`;
  - `AutorizadosDeComandos`: `normalizar_autorizados` e `autorizados_json`.
- **Visão dos números:** `GET /comandos`, `GET /modos`, `GET /numeros/resumo`, `GET /numeros/{id}/custos` e
  `GET /numeros/{id}/grupos`, com `ClienteEvolution.listarGrupos` e `_grupos_de`.
- **Fila:** `GET /aguardando?numero_id=`.
- **Bloqueios e titular:** `GET`, `POST` e `DELETE /numeros/{id}/bloqueios[/{jid}]` com `BloqueioIn`, `_jid_de_pessoa`
  e `DELETE /contatos/{numero_id}/{jid}`.
- **Testes:**
  - a `EvolutionFalsa` (Java) ganha roteiro para `fetchAllGroups` e mais formatos no `getBase64FromMediaMessage`;
  - `scripts/paridade/evolution_falsa.py` ganha o mesmo;
  - os testes portados (lista em Testes exigidos).
- **Paridade e medição:** `scripts/paridade/paridade_painel_atendimento.py` e a seção da fatia 14 no
  `docs/poc-medicao.md`.

## Fora do escopo

- Sugestões, avaliação e indicadores (15); integração técnica (13b); envio em massa (16); assistente técnica, inclusive
  `GET /api/atendimento/assistente` (17). Os motivos estão na D3.
- Qualquer regra de estado, horário, transferência, retenção, pedido ou comando nova ou diferente da 12a, 12b ou 13:
  aqui só se chamam essas regras.
- Envio de mídia pelo painel (o Python não tem), mudança de schema, do painel Angular ou do contrato.
- Afrouxar o firewall do Spring (D9).
- O expurgo de `atendimento_envio_painel` vencido, que já está na `Retencao` da 12a (só os testes do CA25.13 que o
  conferem são portados aqui, D14).

## Arquivos e interfaces

- **`atendimento/painel/`** (pacote novo; todo bean leva `@NoPerfilAtendimento`, e toda rota leva `@SoNoAtendimento`):
  - `ConversasDoAtendimentoController`: lista, detalhe, mensagens, estado, envio e imagem;
  - `ConfigDoNumeroController`: config, comandos, modos, resumo, custos e grupos;
  - `FilaController`: aguardando;
  - `BloqueiosController`: bloqueios e contatos;
  - `ConsultaDoPainel`: `SELECT_CONVERSA`, `_saida`, `_trecho`, `SELECT_MENSAGEM`, `_mensagem_saida` e o detalhe;
  - `ModelosDoPainel`: `EstadoIn`, `MensagemIn`, `ConfigIn` e `BloqueioIn`, lidos pelo `Pydantic`;
  - `EnvioPeloPainel`, `ImagemDaMensagem`, `GravacaoDaConfig`, `AutorizadosDeComandos` e `ResumoDosNumeros`.
- **Alterados:**
  - `numeros/evolution/ClienteEvolution`: `listarGrupos(instancia)` e `ErroEvolution`/`InstanciaInexistente` com os
    códigos da spec 02;
  - `numeros/NumerosController`: `numeroDoPerfil` e `falhaDaEvolution` saem para um lugar comum (D4), sem mudar nada;
  - a `EvolutionFalsa` de teste e `scripts/paridade/evolution_falsa.py`.
- **Rotas**, iguais a `docs/contrato/openapi-python-atendimento.json` (operationId `*_api_atendimento_*`):

  | Método e caminho | Sucesso | Corpo |
  |---|---|---|
  | `GET /conversas` | 200 | — |
  | `GET /conversas/{conversa_id}` | 200 | — |
  | `GET /conversas/{conversa_id}/mensagens` | 200 | — |
  | `POST /conversas/{conversa_id}/estado` | 200 | `EstadoIn` |
  | `POST /conversas/{conversa_id}/mensagens` | 201, 200 ou 202 | `MensagemIn` |
  | `GET /conversas/{conversa_id}/mensagens/{mensagem_id}/imagem` | 200 | — |
  | `GET /numeros/{numero_id}/config` | 200 | — |
  | `PUT /numeros/{numero_id}/config` | 200 | `ConfigIn` |
  | `GET /comandos` | 200 | — |
  | `GET /modos` | 200 | — |
  | `GET /numeros/resumo` | 200 | — |
  | `GET /numeros/{numero_id}/custos` | 200 | — |
  | `GET /numeros/{numero_id}/grupos` | 200 | — |
  | `GET /aguardando` | 200 | — |
  | `GET /numeros/{numero_id}/bloqueios` | 200 | — |
  | `POST /numeros/{numero_id}/bloqueios` | 201 | `BloqueioIn` |
  | `DELETE /numeros/{numero_id}/bloqueios/{jid}` | 200 | — |
  | `DELETE /contatos/{numero_id}/{jid}` | 200 | — |

  Os dois `DELETE` respondem **200** com corpo, não 204.
- **Configuração:** nenhuma chave nova. O `SemRedeTest` não muda, porque a Evolution e a Anthropic já estão no
  loopback.
- **Tabelas** (sem DDL, garantia 2):
  - `atendimento_conversa`, `atendimento_evento`, `atendimento_pedido` (só leitura) e `atendimento_config`;
  - `atendimento_envio_painel`, `bloqueio_contato`, `conversa`, `mensagem`, `mensagem_enviada` (pelo canal) e `numero`;
  - `uso`, `painel_auditoria` e as tabelas que a `Retencao.apagarTitular` toca.

  Nenhum número de migração é reservado.
- **Testes:** `atendimento/painel/*Test`, sobre a `BaseDoAtendimento` da 12a com `MockMvc` e sessão, e `ca14_N_...`
  no nome.

## Critérios de aceite

Os textos citados estão em `C:\Git\Assistente\modulos\atendimento\rotas.py` (sem prefixo) ou no arquivo indicado. Todo
`detail` em texto vai como `{"detail": "<texto>"}`.

- **CA14.1 Lista de conversas** (`:89-146`).
  - Cada item traz, nesta ordem: `conversa_id`, `numero_id`, `numero_apelido`, `jid`, `nome`, `estado`,
    `ultimo_cliente_em`, `ultimo_humano_em`, `aguardando_humano_desde`, `ultima_mensagem_em`, `bloqueado` (bool) e
    `ultima_mensagem`.
  - Só entram as conversas com linha em `atendimento_conversa`: uma conversa de agente não aparece.
  - A ordem é `coalesce(ultima_mensagem_em, criada_em) DESC, id DESC`. Com empate de horário, seguir `antes_de` não
    repete nem pula (`test_api_paginacao_com_empate_de_horario`). Um `antes_de` inexistente dá `[]`.
  - `estado=aguardando` traz só `humano` com `aguardando_humano_desde`, e combina com `numero_id` e `antes_de` sem vazar
    entre números (CA39.1).
  - `busca=ze` acha `Zé`. `%`, `_` e `\` são literais. `busca` de 101 caracteres dá 422 `string_too_long`, e só espaços
    é como sem filtro.
  - Erros de query:
    - `estado=talvez` dá 422 com **dois** erros, `loc` `["query","estado","literal['ia','humano','silenciada']"]` e
      `["query","estado","literal['aguardando']"]`, os dois `literal_error` (conferido no Python);
    - `limite=0` e `limite=201` dão 422;
    - `numero_id=abc` dá `int_parsing`, e `antes_de=0` dá 422.
- **CA14.2 Trecho da última mensagem** (`:79-86`).
  - O texto passa por `para_exibicao`, junta os espaços (o `split()` Unicode do Python) e, só na mensagem do cliente,
    ganha o marcador na frente: `[imagem] foto`.
  - Acima de 120 pontos de código, fica com 119, `rstrip` e `…`.
  - Um texto digitado como `[imagem] x` continua texto (CA04).
- **CA14.3 Detalhe** (`:168-212`).
  - O formato segue a D8. `motivo_transferencia` com a marca `enviando:` sai `null` (`:190-191`).
  - `pedidos`: só `modo='real'`, os 50 mais novos, cada um com `mensagens` lido do JSON gravado (`[]` se nulo).
  - `mensagens`: as últimas `limite`, em ordem cronológica. `mensagens_anteriores` é `false` com 100 e `true` com 101
    (CA31.4).
  - `eventos`: os 100 últimos, em ordem cronológica, com `dados` lido de `dados_json`, ou `{}` se nulo.
  - Cada mensagem traz `id`, `papel`, `tipo`, `texto`, `autor_nome`, `criado_em`, `imagem`, `origem_envio` e
    `pedido_id` (`:157-165`):
    - `imagem` só com tipo `imagem` e `wa_msg_id` não vazio;
    - `origem_envio` é `"painel"` só se houver reserva em `atendimento_envio_painel` com a **mesma** conversa
      (CA25.12);
    - `pedido_id` é nulo nas mensagens de gente e nas antigas.
  - Erros:
    - conversa inexistente, ou sem linha no atendimento, dá 404 `Conversa de atendimento não encontrada` (`:107`);
    - `limite=501` dá 422 `less_than_equal`;
    - `{id}` `0`, `abc` ou `99999999999999999999` dá 422.
- **CA14.4 Página de mensagens** (`:215-228`).
  - Só mensagens da conversa, em ordem cronológica, com padrão 100.
  - `proximo` é o id da mais antiga da página quando ela veio cheia, senão `null`. Seguir `proximo` percorre tudo sem
    repetir.
  - O 404 e os 422 são os de CA14.3, e o `limite` vai até 200.
- **CA14.5 Mudar estado** (`:231-244`).
  - `{"estado": "ia"|"humano"|"silenciada"}` chama `mudarEstado(id, estado, "painel")` e devolve o item da lista
    (CA14.1). Nada é enviado ao cliente (`test_painel_devolver_a_ia_nao_envia_nada_ao_cliente`).
  - O mesmo estado de novo dá 200, sem evento novo.
  - `ia` limpa a espera e tira a conversa da fila. `humano`, nos modos reais, zera o `responder_em` (12a).
  - Erros:
    - outro valor dá 422 `literal_error` `Input should be 'ia', 'humano' or 'silenciada'`;
    - conversa sem linha no atendimento dá 404 `Conversa de atendimento não encontrada` (`:241`);
    - contato bloqueado pedindo `ia` ou `humano` dá 422 `contato bloqueado neste número: desbloqueie antes de mudar o
      estado` (`estado.py:345`, via `:243`). `silenciada` passa.
- **CA14.6 Envio pela conversa: validação e ordem** (`:256-292`, `envio.py:69-89`). A ordem é esta:
  1. pydantic: `chave` acima de 128 ou `texto` acima de 40.000 pontos de código dão 422 `string_too_long`, sem eco
     do valor (CA25.12). Campo ausente dá `missing`, e um tipo que não é texto dá `string_type`;
  2. `validar_texto`, sempre antes da chave:
     - vazio ou só espaços dá 422 `escreva a mensagem` (`envio.py:71`);
     - acima de 10.000 pontos de código, depois do strip, dá `a mensagem passa de 10000 caracteres` (`:73`). O emoji
       conta por ponto de código: `EMOJI*10000` passa e `*10001` não; `FAMILIA*2001` (10.005) não passa;
     - surrogate dá `texto com caractere inválido (surrogate)` (`:77`);
     - controle (`Cc`) que não é `\n` nem `\t` dá `texto com caractere de controle` (`:79`);
  3. `validar_chave`: o que não for UUID v4 canônico dá 422 `chave inválida: use um UUID v4` (`:89`). Maiúscula é
     aceita e devolvida em minúscula, sem duplicar o envio (CA25.4);
  4. 404 `Conversa de atendimento não encontrada` (`:277`) se a conversa não existe, não tem linha no atendimento ou
     o número sumiu;
  5. a chave que já tem desfecho, antes de qualquer conferência (`envio.py:186-188`):
     - `enviado` dá **200**, `estado` `enviado`, com a mensagem;
     - `incerto` dá **202**, com `mensagem` `null`;
     - a mesma chave com outro texto (pelo SHA-256 depois do strip) ou outra conversa dá 409 `chave_reutilizada`;
     - `enviando` há até 300 s dá 409 `em_andamento`. Há mais de 300 s, vira `incerto` com 202, sem enviar;
  6. conferência sem lock (`envio.py:96-106`):
     - conversa que não é individual, não autorizada ou de outro destino dá 409 `conversa_nao_autorizada`;
     - número inativo ou `desconectado` dá 409 `numero_indisponivel`;
  7. lock da conversa com espera de 20 s. Sem a vaga, dá 409 `conversa_ocupada`, sem reserva e sem envio (CA25.6);
  8. sob o lock: confere de novo, relê a chave (devolve o desfecho de quem esperou antes) e conta o minuto. O 21º envio
     do número em 60 s dá 429 `limite`. Depois reserva `enviando` com `usuario_id` e `login` da sessão, sem o texto;
  9. trava de envio do destino e `sendText`.

  O `detail` da recusa é só o código (`:282-283`).
- **CA14.7 Envio: desfecho, garantias 7 e 9** (`envio.py:174-229`).
  - **Envio certo:** dá 201 `{"chave", "estado": "enviado", "mensagem": {...}}`, com uma mensagem papel `atendente`
    gravada pelo `registrarAtendente(..., "painel_mensagem", dentro=concluir)`. A reserva fica `enviado` com
    `wa_msg_id` e `mensagem_id`. O `sendText` sai pela instância **da conversa** (CA25.3).
  - **`mensagem_enviada`** é gravada antes de soltar o lock. O eco da Evolution que chega durante o `sendText` espera o
    lock e é ignorado, sem virar mensagem nem evento (CA25.5).
  - **Falha certa da Evolution:** dá 502 `nao_enviada` e apaga a reserva. A mesma chave envia depois.
  - **Falha incerta** (timeout, 5xx ou conexão que cai sem resposta, como no `canal.py:197-215`): dá 202 `incerto`. Um 2xx sem `key.id` é 201 `enviado` (decisão da fase verde, `docs/pendencias.md`). A reserva fica, e a nova tentativa não envia
    (CA25.7).
  - **Falha ao gravar o histórico depois do envio:** a reserva fica `enviado` sem mensagem, com o ERROR da D17, e nada
    é reenviado.
  - **Estado da conversa** (CA25.8, regras da 12a): `ia` vira `humano` com origem `painel_mensagem` e sai da fila;
    `silenciada` fica; `humano` fica sem evento novo. Contato bloqueado pode receber.
  - **Concorrência:**
    - a mesma chave em 10 threads dá **um** `sendText`, um 201 e o resto 200 ou 409 `em_andamento`;
    - chaves diferentes em paralelo enviam cada uma;
    - a exceção do canal não deixa lock nem trava presos.
  - **Segredo:** o texto não aparece em `atendimento_envio_painel`, que só tem `texto_sha256`, nem em log ou corpo de
    erro. O token e a chave da Evolution também não (CA25.10).
- **CA14.8 Imagem da mensagem** (`:295-338`).
  - A mensagem com marcador de imagem e `wa_msg_id`, da conversa do caminho, baixa pela instância do número com a
    `key` `{"id": wa_msg_id, "remoteJid": jid, "fromMe": papel != "user"}`. Devolve os bytes com o tipo detectado pelos
    bytes mágicos e os cabeçalhos da D8.
  - A imagem que o atendente mandou pelo celular também abre.
  - 404 `Imagem não encontrada` (`:317`, `:320`), sem pedido à Evolution:
    - mensagem de outra conversa ou outro número;
    - sem marcador de imagem (áudio, mídia, texto com `[imagem]` digitado);
    - sem `wa_msg_id`;
    - conversa fora do módulo;
    - mensagem apagada pela retenção.
  - A Evolution fora, lenta, com resposta inválida ou com instância de outro perfil dá 502 `imagem_indisponivel`
    (`:328`, `:330`), com o WARNING da D17, sem vazar nada.
  - Acima de 5 MiB dá 422 `imagem_grande_demais` (`:332`); 5 MiB exatos passam. Formato desconhecido dá 415
    `formato_nao_suportado` (`:335`), e o vazio dá 502.
  - Com 6 pedidos simultâneos, no máximo 3 downloads ficam em curso (CA25.11). Nada é gravado no banco.
- **CA14.9 Config: leitura** (`:406-415`, `:447-450`).
  - `GET` devolve as colunas de `atendimento_config` na ordem da tabela, sem `comandos_autorizados_json`, e depois
    `comandos_autorizados` (lista), `provedor`, `provedor_configurado`, `endpoint_configurado` (igual ao anterior) e
    `gateway_ativo`. `limite_diario_usd` sai no `repr` (`1.0`).
  - O número sem linha ganha a linha na primeira leitura (12a, CA12.2).
  - Erros: número inexistente dá 404 `Número não encontrado` (`rotas.py:1068` via `:345`), sem criar linha.
    `numero_id` `0`, `-1`, `abc`, `1.5` ou `99999999999999999999999` dá 422.
- **CA14.10 Config: validação do corpo** (`ConfigIn`, `:370-403`), com os textos do pydantic conferidos no Python:
  - campo desconhecido: `extra_forbidden` `Extra inputs are not permitted`;
  - `modo` fora da lista: `literal_error` `Input should be 'desligado', 'sombra', 'ia_primeiro', 'humano_primeiro' or
    'so_fora_do_horario'`;
  - `papel` fora da lista: `Input should be 'atendimento' or 'comandos'`;
  - inteiros estritos: `"8"`, `1.0` e `true` dão `int_type` `Input should be a valid integer`. As faixas são
    `agrupamento_s` 2..120, `carencia_s` 0..1800, `retorno_ia_min` 1..1440, `max_respostas_hora` 1..500,
    `max_turnos_ia` 2..50 e `alerta_sem_resposta_min` 1..240, com `greater_than_equal` e `less_than_equal` nas bordas;
  - `horario_json` que não é objeto: `dict_type` `Input should be a valid dictionary`;
  - `fuso` acima de 64, depois do strip: `string_too_long`;
  - `mensagem_transferencia`: strip, de 1 a 500;
  - `grupo_interno_jid` fora de `^[0-9]+(-[0-9]+)?@g\.us$`, depois do strip, ou acima de 100: `string_pattern_mismatch`
    ou `string_too_long`, **sem chamar a Evolution**;
  - `ia_instrucoes` até 4.000 e `ia_base` até 30.000 pontos de código: 30.000 emojis passam, e 30.001 não;
  - surrogate nesses dois campos dá `value_error` `Value error, texto com caractere inválido (surrogate)` (`:352-358`).
    No JSON escapado, dá `string_unicode`, também em `mensagem_transferencia` (D16);
  - `ia_modelo` com strip e de 1 a 100: `"  "` dá `string_too_short`;
  - `comandos_autorizados` com mais de 200 itens: `too_long` `List should have at most 200 items after validation, not
    201`. Item acima de 40 dá `string_too_long`;
  - `limite_diario_usd` com o leitor estrito da 06 (`NaN`, `Infinity` e negativo dão 422);
  - corpo que não é objeto dá 422.

  Em todo 422, `atendimento_config` não muda.
- **CA14.11 Config: regras do handler** (`:453-502`), nesta ordem, depois do 404 do número:
  1. `modo` diferente de `desligado` sem provedor: com a nuvem sem chave, 422 `IA na nuvem não configurada no servidor`
     (`:461`); senão, 422 `endpoint da empresa não configurado` (`:462`). Os outros campos do mesmo corpo não gravam
     (`test_qa_v1_sem_endpoint_*`). `desligado` sempre passa;
  2. `ia_instrucoes` e `ia_base` vazios depois do strip viram `null`;
  3. `ia_modelo` fora da lista dá 422 `modelo de IA desconhecido: escolha um da lista` (`:467`). A lista vem dos
     modelos da Anthropic com a nuvem (`AnthropicFalsa`, e a reserva se ela falha). Com a empresa, vem da reserva, sem
     pedido. `null` volta ao padrão;
  4. `horario_json` e `fuso` pelo `HorarioComercial`, com 422 no texto do `HorarioInvalido` (`horario.py:36-85`, via
     `:474`), por exemplo `fuso desconhecido: Marte/X`. O horário é gravado normalizado, com `json.dumps(...,
     ensure_ascii=False)` e separadores `", "` e `": "`;
  5. `comandos_autorizados` por `normalizar_autorizados` (`tarefas.py:120-133`):
     - telefone inválido dá 422 `o telefone autorizado <n> é inválido`, com n a partir de 1 (`:127`);
     - mais de 100 distintos dá 422 `no máximo 100 telefones autorizados` (`:131`);
     - os repetidos saem, a ordem fica, e o resultado vai gravado como `json.dumps(lista)`;
  6. `_conferir_papel` (`:418-436`):
     - número de comandos com `modo` diferente de `desligado` dá 422 `o número de comandos fica sempre no modo
       desligado` (`:428`);
     - outro número já de comandos dá 409 `já existe um número de comandos: volte aquele para atendimento antes`
       (`:432`);
     - virar de comandos fora de `desligado` dá 409 `para virar número de comandos, o número precisa estar no modo
       desligado` (`:434`);
     - virar de comandos com cliente aguardando dá 409 `há cliente aguardando atendente neste número: atenda antes de
       mudar o papel` (`:436`);
  7. `grupo_interno_jid` novo e diferente do gravado: pede os grupos à Evolution.
     - Número de outro perfil dá 409 `A conexão deste número é do outro perfil: esta instalação não a opera`
       (`rotas.py:1715`).
     - Evolution com falha dá 502 `{"ok": false, "erro": "<código>"}` (`rotas.py:1787-1788`).
     - Grupo fora da lista dá 422 `grupo interno não está entre os grupos do WhatsApp deste número` (`:492`).
     - O mesmo grupo de antes não consulta a Evolution, e `null` tira o grupo;
  8. a segunda conferência do papel e a gravação na mesma transação (D6). Dois PUTs simultâneos levando números
     diferentes a `comandos` dão um 200 e um 409 com o texto de `:501`. No banco fica um número de comandos só.

  Devolve a config como em CA14.9. Só os campos enviados mudam (`model_fields_set`), e o limite novo vale só para as
  conversas que nascerem depois (CA04.4).
- **CA14.12 Comandos e modos** (`:505-518`).
  - `GET /comandos` devolve `{"numero_id": <id do número de comandos ou null>, "gateway_ativo": <bool>}`.
  - `GET /modos` devolve `[{numero_id, modo, papel}]` em ordem de id, com os inativos. O número sem linha vem
    `desligado`/`atendimento`, **sem criar linha**.
  - Não há escrita nessas rotas: `POST`, `PUT` e `DELETE` dão 405.
- **CA14.13 Resumo dos números** (`:521-563`, CA38).
  - Uma linha por número, em ordem de id, com `numero_id`, `modo`, `papel`, `horario` (`sem_horario|dentro|fora`),
    `grupo_configurado`, `aguardando`, `sugestoes_sem_avaliacao`, `ia_responde` e `motivo`.
  - `motivo` vem de `Modos.motivoDaResposta`, na prioridade inativo, comandos, desligado, sombra, sem provedor,
    `ia_primeiro`/`humano_primeiro` (que ignoram o horário) e por fim o horário. `ia_responde` é `motivo` em
    `MOTIVOS_QUE_RESPONDEM`.
  - `sem_horario` vale quando:
    - nenhum dia tem faixa (só feriados, ou listas vazias);
    - o JSON gravado está corrompido;
    - o JSON não é objeto.

    A verdade de cada dia é a do Python: `[]`, `""`, `0`, `{}` e `null` são falsos. Fuso inválido gravado dá `fora`,
    com o WARNING da 12a, sem derrubar.
  - O dentro e o fora seguem o `Clock` no fuso do número: o início é inclusivo e o fim exclusivo, a virada de dia e o
    feriado contam no dia local, e o mesmo instante com dois fusos dá dois resultados.
  - `aguardando` e `sugestoes_sem_avaliacao` contam só o número da linha. As sugestões contam só `sombra` concluída sem
    avaliação. O mesmo jid em dois números são duas conversas.
  - A resposta nunca traz o jid do grupo, e não há pedido à Evolution.
- **CA14.14 Custos do número** (`:571-586`).
  - Devolve `{"provedor", "hoje", "ultimos_30_dias", "desde"}`.
  - Soma o `uso` das conversas **deste** número, desde hoje - 29 dias, com hoje incluído pelo dia de `db.agora()`. A
    conversa apagada sai da soma.
  - Os reais saem no `repr`: banco vazio dá `0.0`. Número inexistente dá 404 `Número não encontrado`.
- **CA14.15 Grupos do número** (`:589-595`, `evolution_admin.py:230-272`).
  - Devolve `[{jid, nome}]`, ordenado por `(nome.casefold(), jid)`:
    - a lista vem crua, ou dentro de `groups`, `data` ou `response`;
    - o item sem jid de grupo, ou que não é objeto, é ignorado;
    - o jid vem de `id`, ou de `remoteJid`, com strip;
    - o nome vem de `subject`, ou de `name`, com os espaços juntos e cortado em 100 pontos de código; sem nome, vale o
      jid;
    - o jid repetido fica com o último.
  - Erros:
    - número inexistente dá 404;
    - outro perfil dá 409, com o texto de CA14.11.7 e o log da D17;
    - 404 com `instance` no corpo dá 502 `instancia_inexistente_na_evolution`;
    - `LICENSE_REQUIRED` dá 502 `evolution_licenca`;
    - outro status, corpo que não é JSON, formato inesperado ou falha de rede dão 502 `evolution_indisponivel`.
  - O pedido leva `apikey`, `getParticipants=false` e timeout de 30 s.
- **CA14.16 Aguardando** (`:604-635`, CA41.1).
  - Só `humano` com espera, a espera mais longa primeiro (`aguardando_humano_desde, conversa_id`).
  - Cada item: `conversa_id`, `numero_id`, `numero_apelido`, `nome`, `telefone`, `motivo`, `desde`, `alertas_enviados`,
    `alerta_sem_resposta_min` e `ultima_mensagem`:
    - `telefone` vem de `telefone_do_jid`, ou é o jid;
    - `motivo` vem de `Transferencias.motivoDaConversa`, com a automática traduzida e o da empresa cru;
    - `alerta_sem_resposta_min` é o do número do item, ou 10 sem config;
    - `ultima_mensagem` vem de `ultimaDoCliente`, cortada em 100 com `…`.
  - O filtro `numero_id` não traz conversa de outro número nem vaza o limite. Um número inexistente dá `[]`, e
    `numero_id=0` dá 422.
- **CA14.17 Bloqueios** (`:862-896`).
  - **`GET`** lista `bloqueio_contato` do número por `criado_em DESC, jid`, com as colunas da tabela.
  - **`POST`** `{jid, motivo?}`:
    - normaliza o jid (dígitos viram `@s.whatsapp.net`). O motivo leva strip, até 200, e vazio vira `null`;
    - dá 201 com a linha;
    - de novo, atualiza o motivo e mantém `criado_em`;
    - a conversa do atendimento do contato **neste** número vai para `silenciada`, com evento `bloqueado`/`bloqueio`.
      A conversa de outro destino ou de outro número não muda;
    - o bloqueio antes de existir conversa vale para a conversa que o atendente abrir depois.
  - **`DELETE /{jid}`** dá 200 `{"ok": true}` e leva `silenciada` para `humano`, nunca para `ia`.
  - Erros:
    - número inexistente dá 404 `Número não encontrado`, sem gravar nada (nem config);
    - grupo, `@lid`, `status@broadcast` ou `<n>-<t>@g.us` dão 422 `Bloqueio é de um contato (<número>@s.whatsapp.net),
      não de um grupo` (`:873`);
    - `abc`, `%20` e outro jid inválido dão 422 `jid deve ser só dígitos, <número>@s.whatsapp.net ou <id>@g.us`
      (`rotas.py:1077`);
    - `DELETE` sem bloqueio dá 404 `Contato não está bloqueado neste número` (`:895`);
    - o caminho com `..%2F`, `%2e%2e` ou `..` não muda nada no banco (D9).
  - Um bloqueio no meio de uma rajada de mensagens deixa a conversa `silenciada` (12a).
- **CA14.18 Exclusão por titular** (`:902-910`, CA08.5).
  - `DELETE /contatos/{numero_id}/{jid}` normaliza o jid, segura o lock `(numero_id, jid)` e chama
    `Retencao.apagarTitular`. Devolve 200 com as contagens na ordem da D8.
  - Só aquele número e aquele jid saem: o mesmo cliente em outro número fica.
  - O `uso` vira `(apagado)`, o bloqueio fica e `mensagem_enviada` perde a conversa.
  - A segunda chamada, ou um jid sem conversa, dá zeros.
  - Espera o lock da conversa: uma mensagem do webhook em curso termina antes. O lock de outro número não segura.
  - Duas exclusões simultâneas contam uma vez. O cliente que volta a escrever depois abre conversa nova.
  - Erros:
    - grupo dá 422 `A exclusão de dados é de um contato (<número>@s.whatsapp.net), não de um grupo`, e a conversa
      do grupo fica;
    - jid inválido dá o 422 de `normalizar_jid`;
    - número inexistente dá 404 `Número não encontrado`;
    - o caminho do ataque segue a D9.
  - `GET` e `POST` no mesmo caminho dão 405 e não apagam.
- **CA14.19 Isolamento por número e por conversa** (garantia 3, D10). Num banco com o mesmo cliente em `atend-a` e
  `atend-b`, e duas conversas no mesmo número:
  - nenhuma rota de A devolve mensagem, evento, pedido, imagem, reserva, custo ou contagem de B. A prova é pelo texto
    do corpo;
  - `bloquear`, `desbloquear`, `apagar` e o `PUT /config` em `atend-a` não mudam nenhuma linha de `atend-b` (a
    comparação é das tabelas inteiras);
  - o envio pela conversa de `atend-b` sai pela instância `atend-b`;
  - a reserva de `atendimento_envio_painel` que aponta para mensagem de outra conversa não marca `origem_envio`.
- **CA14.20 Permissões** (D11).
  - Sem token, ou com token ruim, `alg=none` ou expirado: 401 em todas as rotas.
  - **Usuário sem a função:** 403 `{"detail": "<função>"}`, sem efeito (nenhum `sendText`, nenhuma linha mudada):
    - `atendimento_conversas`;
    - `atendimento_envio`: o envio exige editar dessa função, e `ver` nela não existe na grade;
    - `atendimento_config`;
    - `atendimento_fila`;
    - `atendimento_bloqueios`;
    - `atendimento_exclusao`.
  - **Usuário com a função:**
    - com `ver` em `atendimento_config`, o `PUT` dá 403 `atendimento_config`;
    - com `ver` em `atendimento_conversas`, a imagem abre e o estado dá 403;
    - quem só tem `atendimento_indicadores` não alcança `/modos`.
  - O usuário com `trocar_senha` recebe 403 `trocar_senha` em toda rota do recorte.
  - No PESSOAL, toda rota do recorte dá 404 `{"detail": "Not Found"}` sem token, com o master e com a função gravada
    no banco.
  - O `validar` do catálogo continua aceitando a subida, e nenhuma rota do recorte fica sem par.
- **CA14.21 Auditoria** (D11).
  - Cada escrita grava uma linha `{usuario_id, login, metodo, rota-modelo, alvo, status}`:
    - `POST .../estado` dá `alvo` `{"conversa_id": n}`, inclusive no 422 e no 404;
    - `POST .../mensagens` grava 201, 200, 202, 409, 429 e 502 com o status real;
    - `PUT /config` grava 200, 422, 409 e 502;
    - `POST /bloqueios` e `DELETE /bloqueios/{jid}` dão `alvo` `{"numero_id": n}`, **sem o jid**;
    - `DELETE /contatos/...` também;
    - o 422 do pydantic, antes da permissão, ganha linha pelo token (`quem_pelo_token`, spec 04).
  - O 401 e o 404 do PESSOAL não gravam. As leituras, inclusive a imagem, não gravam.
- **CA14.22 Formato cru** (D8). Com o `Clock` fixo, os corpos do Java são **byte a byte** os do Python (o texto vem da
  sonda feita no Python):
  - o detalhe da conversa, a config, o `apagar_titular` nas duas ordens e um pedido com
    `mensagens_json = '[{"texto": "olá", "n": 1.5e-07}]'` saem iguais;
  - `"nome":"Zé Ñandu"` sai em UTF-8 sem escape;
  - `limite_diario_usd` sai como `1.0`, e os custos como `0.0`;
  - a imagem sai com os quatro cabeçalhos da D8.
- **CA14.23 Herdados** (D16): 413 acima de 1 MiB, 400 para UTF-8 inválido antes do token, `string_unicode` para
  surrogate escapado e nenhum `input` no 422. Valem nas 6 rotas com corpo.
- **CA14.24 Trava** (D5).
  - Todo teste da 14 termina com **zero** `POST /v1/messages` à `AnthropicFalsa`.
  - Todo `sendText`, `getBase64FromMediaMessage` e `fetchAllGroups` vai só à `EvolutionFalsa`.
  - Com `ATENDIMENTO_LLM_AUTH_VALOR=SEGREDO-SENTINELA-14` e a `ANTHROPIC_API_KEY` sintética no ambiente, nenhuma das
    duas aparece em log, tabela, corpo de resposta ou pedido à falsa, a não ser o `x-api-key` do `GET /v1/models`.
- **CA14.25 Paridade** `TOTAL DIFERENÇAS: 0` nas duas configurações (Verificação).

## Testes exigidos

- **Unitários:**
  - `EnvioPeloPainel.validarTexto` (tipos errados, espaços, 10.000 e 10.001, emoji, família, `\n` e `\t`, cada `Cc` e
    surrogate) e `validarChave` (v1, v4, sem hífen, chaves com `{}`, `urn:uuid:`, maiúscula);
  - `ImagemDaMensagem.tipoDaImagem` (os quatro formatos e as bordas de `RIFF....WEBP`);
  - `AutorizadosDeComandos` (posição, repetidos, 100 e 101, nono dígito);
  - `ConsultaDoPainel.trecho` (120 e 121 pontos de código, marcador só no cliente, espaços Unicode);
  - o parser de `_grupos_de`/`listarGrupos` (todos os formatos de CA14.15);
  - `ResumoDosNumeros.semHorario` (verdade do Python em cada valor).
- **Integração** (`TesteDeIntegracao`, `BaseDoAtendimento` da 12a, `MockMvc` com sessão, profile `test`):
  - `EvolutionFalsa` com roteiro (`sendText` ok, falha, lento e sem `key.id`; `getBase64` por formato, vazio, 5 MiB + 1
    e 500; `fetchAllGroups` por formato e erro);
  - `AnthropicFalsa` só com `GET /v1/models` e a sentinela;
  - `RelogioDeTeste` para a reserva vencida (300 s e 301 s), o limite do minuto e os custos;
  - threads reais para a mesma chave em paralelo, o lock ocupado (`conversa_ocupada` com espera curta injetada), os 3
    downloads, os dois PUTs de comandos e as exclusões simultâneas;
  - comparação de tabelas inteiras para CA14.19;
  - texto cru dos corpos para CA14.22.
- **CA14.20** percorrendo o catálogo, como `test_ca13_2`: toda rota do recorte com e sem cada nível.
- **Portados de `C:\Git\Assistente\tests\`**, por função `test_`, sem expandir o `parametrize`, com `// port:` no Java.
  A separação fina é conferida na fase vermelha, e as mudanças vão para as pendências.
  - `test_spec04_atendimento.py`: **29** de 129, os de rota que a 12a reservou (`test_api_*`, `test_bloqueio_*`,
    `test_put_config_*`, `test_numero_id_invalido_422`, `test_path_traversal_no_desbloqueio`,
    `test_desbloqueio_jid_malformado_na_url_422`, `test_antes_de_zero_422` e afins);
  - `atendimento/test_qa_spec25_envio.py`: **81** de 86 (2 de exibição já na 06; 3 da migração 0012 não se portam);
  - `atendimento/test_spec38_resumo.py`: **44** de 44;
  - `atendimento/test_spec39_lista_aguardando.py`: **10** de 10;
  - `atendimento/test_spec31_historico.py`: **6** de 6;
  - `atendimento/test_spec32_modos.py`: **8** de 12 (`test_ca32_6_*`; os 4 `test_ca32_7_*` da saúde dos indicadores
    são da 15);
  - `atendimento/test_spec41_servidor.py`: **6** de 24 (`test_ca41_1_*`; 7 do `pedido_id` na 12b e 10 de `desde` nas
    sugestões, da 15; o 8º `test_ca41_10_*` é conferido na fase vermelha);
  - `atendimento/test_spec08_retencao_titular.py`: **19** de 48, os que chamam a rota `DELETE /contatos`. A 12a
    reservou 12; a diferença de 7 é conferida na fase vermelha, sem portar o mesmo caso duas vezes;
  - `atendimento/test_spec07_transferencia_alertas.py`: **13** de 60 (aguardando, grupos e o `PUT` do grupo);
  - `atendimento/test_qa_spec07_alertas.py`: **6** de 34;
  - `atendimento/test_qa_spec07_volta1.py`: **3** de 13 (10 na 12b);
  - `atendimento/test_spec06_ia_respondendo.py`: **7** de 110 (`test_put_config_*`, `test_post_estado_ia_limpa_aguardando`,
    `test_detalhe_traz_os_pedidos_reais`, `test_painel_devolver_a_ia_nao_envia_nada_ao_cliente` e afins; 20 na 12a e 83
    na 12b);
  - `atendimento/test_qa_spec06_envio.py`: **5** de 39;
  - `atendimento/test_qa_spec06_volta1.py`: **1** de 26;
  - `atendimento/test_qa_spec06_volta2.py`: **1** de 18;
  - `atendimento/test_qa_revisao_final.py`: **1** de 21;
  - `atendimento/test_revisao_final_05_07.py`: **2** de 26;
  - `atendimento/test_qa_spec05_horario.py`: **4** de 13 (a validação pelo `PUT`);
  - `atendimento/test_spec05_endpoint_sombra.py`: **6** de 74;
  - `atendimento/test_qa_spec05_sombra.py`: **2** de 28;
  - `atendimento/test_qa_spec05_volta1.py`: **4** de 15 (`test_qa_v1_sem_endpoint_*`). A 13a contou 5, e
    `4 + 8 + 4 = 16` passa de 15: a pendência da 13 é fechada na fase vermelha;
  - `atendimento/test_spec12_nuvem.py`: **19** de 79 (campos `ia_*`, custos do número e permissão);
  - `atendimento/test_nono_digito_empresa.py`: **1** de 23;
  - `atendimento/test_spec27_comandos.py`: **4** de 38;
  - `atendimento/test_qa_spec27_ataques.py`: **10** de 54;
  - `atendimento/test_spec43_passagem.py`: **1** de 7 (`test_ca43_3_modelo_da_rota_usa_a_mesma_constante`);
  - `painel/test_spec13_usuarios.py`: **2** (`test_ver_em_atendimento_config_tentando_o_put_direto` e
    `test_ca13_9_alvo_so_com_ids_numericos`);
  - `painel/test_spec13_permissoes.py`: **4** (`test_ca13_2`, `test_ca13_3`, `test_ca13_4` e `test_ca13_6`, só nas rotas
    do recorte).

  Somam **~299 portados**. Não entram aqui: `test_spec14_indicadores.py` (15), `test_spec26_envio_massa.py` (16),
  `test_spec42_*` (17), `test_spec17_integracao.py` e `test_spec28*` (13).
- **Novos:**
  - CA14.7 com 10 threads e a mesma chave;
  - CA14.11.8 com dois PUTs simultâneos;
  - CA14.19 comparando tabelas inteiras;
  - CA14.22 em texto cru;
  - a sentinela de CA14.24;
  - CA14.20 no contexto PESSOAL.
- **Dado sintético:**
  - telefones `55429...` e `5542911110000`/`5542922220000`;
  - grupos `1203630000000000NN@g.us`;
  - chaves UUID v4 fixas (`11111111-1111-4111-8111-111111111111`);
  - imagens de 40 bytes com os bytes mágicos;
  - nenhum dado real.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01-13b.
- **`scripts/paridade/paridade_painel_atendimento.py`**, com o Python do `.venv` do repo Python:
  - **Portas** 19400-19499: Evolution falsa 19401, Anthropic falsa 19402, Python 19410 e Java 19420.
    - **Um lado por vez**, sobre cópias do mesmo seed, como a 12 e a 13, porque o envio grava e a falsa registra os
      pedidos.
    - O seed fica num banco novo fora dos repos.
  - **Recusa rodar**, antes de subir qualquer lado:
    - se `EVOLUTION_URL` não for `http://127.0.0.1:19401`;
    - se `ANTHROPIC_BASE_URL` não for `http://127.0.0.1:19402`;
    - se `ATENDIMENTO_LLM_URL`, `ATENDIMENTO_LLM_AUTH_VALOR` ou `ATENDIMENTO_LLM_MODO` estiverem no ambiente;
    - se houver `.env` no diretório;
    - se o banco for `memoria.db*`.
  - **Ambiente:**
    - `PERFIL=ATENDIMENTO`, `TZ=America/Sao_Paulo` e segredos sintéticos;
    - `assistente.atendimento.tarefas-de-fundo=true` no Java, como o Python;
    - duas configurações: **empresa**, sem URL, e **nuvem**, com `ATENDIMENTO_PROVEDOR=nuvem` e
      `ANTHROPIC_API_KEY=sk-sintetica`, que só serve para o `GET /v1/models`.
  - **Seed** (para nada do agendador, da retomada nem dos realertas rodar durante a corrida):
    - `meta.atendimento_vivo_em` com a hora da subida;
    - nenhum `responder_em` e nenhum pedido em aberto;
    - as conversas aguardando com `alertas_enviados=2`;
    - o grupo interno só em número sem conversa aguardando.
  - **Seed, dados:**
    - quatro números `atend-*`:
      - um ativo e conectado;
      - um inativo;
      - um `desconectado`;
      - um com instância do outro perfil, para o 409;
    - um número com o horário de 00:00 a 23:59 em todos os dias (o script não roda entre 23:58 e 00:01), um só com
      feriados e um com o feriado de hoje;
    - as conversas de cada estado, uma de destino `AGENTE`, o mesmo cliente nos dois números, mensagens com carimbo,
      marcadores, escape e 130 caracteres;
    - eventos com `dados_json`, pedidos reais e sombra (com e sem avaliação), `uso` de hoje, de 29 e de 30 dias atrás;
    - bloqueios;
    - um master, um usuário só `ver` em `atendimento_config` e `atendimento_conversas`, um sem `atendimento_envio` e um
      com `trocar_senha`, gravados como na paridade da 06.
  - **Sequência**, nas duas configurações:
    - a lista com cada filtro e a paginação completa;
    - o detalhe com `limite` 1 e 500;
    - as mensagens com `proximo` até o fim;
    - o estado nos três valores, e o bloqueado;
    - o envio:
      - 201;
      - a mesma chave dá 200;
      - outra chave com o mesmo texto;
      - `chave_reutilizada`;
      - a falsa em 500 dá 202 (incerto);
      - a falsa sem `key.id` dá 201 (enviado, sem `wa_msg_id`);
      - `numero_indisponivel`, `conversa_nao_autorizada` e cada 422 de CA14.6;
      - o 21º no minuto, num número próprio;
    - a imagem nos quatro formatos, 415, 422 de 5 MiB + 1, 502 vazio e 502 de falha, e o 404 de cada caso;
    - a config: `GET`, cada 422 de CA14.10, cada regra de CA14.11 (com o grupo da lista, fora da lista e a falsa em
      500), o papel `comandos`, `/comandos`, `/modos` e `/numeros/resumo`;
    - os custos e os grupos em cada formato e erro;
    - aguardando com e sem `numero_id`;
    - os bloqueios, os desbloqueios e os 422 de jid;
    - a exclusão por titular com conversa, sem conversa e de grupo;
    - 401 sem token, os 403 de cada usuário e o 404 de número e de conversa.
  - **Compara:**
    - status, `Content-Type` e os cabeçalhos da imagem;
    - o **texto cru** de cada corpo, e os bytes da imagem;
    - os pedidos recebidos pela Evolution falsa (caminho, instância, `apikey` presente, corpo JSON), em ordem;
    - no fim, as tabelas `atendimento_config`, `atendimento_conversa`, `atendimento_evento`, `bloqueio_contato`,
      `conversa`, `mensagem`, `mensagem_enviada`, `atendimento_envio_painel`, `uso` e `painel_auditoria`.

    Só os horários gerados (`AAAA-MM-DDTHH:MM:SS` no texto) são normalizados, e o `wa_msg_id` da falsa é determinístico
    pela ordem dos pedidos.
  - **Termina com erro** se a Anthropic falsa receber qualquer `POST /v1/messages`, ou se algum pedido sair para fora
    do loopback.
  - Deve dar `TOTAL DIFERENÇAS: 0` nas duas configurações.
  - Ficam só nos testes, com o `RelogioDeTeste` e threads: a reserva vencida, o lock ocupado, a concorrência e os 3
    downloads.
- **`docs/poc-medicao.md`**, seção "Fatia 14: rotas do painel do atendimento (2026-11-..)", no formato da fatia 06:
  - uma frase do recorte (18 rotas de `/api/atendimento`, o envio pela conversa e a imagem, ~717 linhas de Python);
  - a suíte (execuções, falhas e tempo) e a paridade (passos por configuração, `TOTAL DIFERENÇAS`, tabelas iguais e o
    texto cru);
  - o tamanho: linhas de produção sem comentário contra ~717 do Python, e o fator;
  - os achados do QA, do implementador e do revisor, e o que seguiu o Python;
  - a lista dos testes Python portados por arquivo, com os mistos e os que mudaram de spec;
  - a tabela de etapas (spec, vermelho, verde e paridade, revisor e correções, total) com relógio e tokens;
  - o custo por linha de Python, com e sem a spec.
  - Fator esperado: perto de 0,6× no CRUD de bloqueios, modos e comandos, e perto de 1× a 1,5× no envio (lock, trava,
    reserva e concorrência) e no formato cru.

## Interface esperada pelos testes (fase vermelha)

Testes em `src/test/java/br/com/confirmia/assistente/atendimento/painel/` (pacote de produção `br.com.confirmia.assistente.atendimento.painel`,
salvo onde dito). HTTP por `MockMvc` pela `BaseDoPainelDoAtendimento` (sobre a `BaseDoAtendimento` da 12a: números `atend-a`/`atend-b`,
`EmpresaDeTeste`, `EvolutionFalsa`, sentinela da Anthropic). Os testes de rota só dependem do contrato HTTP; os de unidade e os de
configuração dependem do que segue.

**Estáticos, sem Spring** (usados por `EnvioPeloPainelUnidadeTest` e `UnidadesDoPainelTest`):

- `EnvioPeloPainel.validarTexto(Object) -> String` e `validarChave(Object) -> String`: lançam `IllegalArgumentException` com o texto
  do 422 (`escreva a mensagem`, `a mensagem passa de 10000 caracteres`, `texto com caractere inválido (surrogate)`,
  `texto com caractere de controle`, `chave inválida: use um UUID v4`). Qualquer tipo que não é `String` (null, número, lista...) é
  tratado como o Python: texto vira "vazio", chave vira inválida. O `strip` é o do Python (`PythonTexto.strip`, inclui `\u001c-\u001f`).
- `EnvioPeloPainel.STATUS: Map<String,Integer>` (7 entradas, as do `envio.py`) e `EnvioPeloPainel.Recusa extends RuntimeException`
  com construtor `Recusa(String codigo)` e `codigo()`.
- `ImagemDaMensagem.tipoDaImagem(byte[]) -> String` (`image/jpeg|png|gif|webp` ou `null`).
- `AutorizadosDeComandos.normalizar(List<?>) -> List<String>` (`IllegalArgumentException` com `o telefone autorizado <n> é inválido` ou
  `no máximo 100 telefones autorizados`; elemento nulo ou que não é `String` é inválido) e
  `AutorizadosDeComandos.json(List<String>) -> String` (formato `json.dumps`: `["a", "b"]`).
- `ConsultaDoPainel.trecho(String conteudoGravado, String papel) -> String` (`null` para `null`; 120 pontos de código, marcador só se
  `papel = "user"`).
- `ResumoDosNumeros.semHorario(String horarioJson) -> boolean` (verdade do Python; JSON corrompido, não objeto, `null` ou vazio = true).
- `ClienteEvolution.gruposDe(JsonNode) -> List<JsonNode>` (o `_grupos_de` do Python: lista crua, ou a lista em `groups`, `data` ou
  `response`; `null` se não houver) e `ClienteEvolution.listarGrupos(String instancia)` (`GET /group/fetchAllGroups/{instancia}?
  getParticipants=false`, 30 s, `apikey`). Falhas pelos `ErroEvolution` já existentes.

**Beans:**

- `EsperaDoLockDoEnvio` (interface, `Duration espera()`; implementação real devolve 20 s). Os testes registram a `EsperaDoLockDeTeste`
  como `@Primary` e abaixam a espera para provar `conversa_ocupada`. O `EnvioPeloPainel` (bean) deve ler a espera dela a cada envio.
- Nomes de beans conferidos no PESSOAL (`PessoalSemRotasDoAtendimentoTest`, devem NÃO existir): `ConversasDoAtendimentoController`,
  `ConfigDoNumeroController`, `FilaController`, `BloqueiosController`, `EnvioPeloPainel`, `ImagemDaMensagem`, `GravacaoDaConfig`,
  `ResumoDosNumeros`, `ConsultaDoPainel` (classes no pacote acima; o teste faz `Class.forName`).
- Reaproveitados como estão (D4): `ConfigDoAtendimento`, `EstadoDaConversa`, `BloqueiosDeContato`, `Retencao`, `Transferencias`,
  `Modos`, `HorarioComercial`, `EscolhaDoProvedor`, `LocksDeConversa`, `TravasDeEnvio`, `Canais`.

**Mudanças em código de teste compartilhado** (já feitas neste commit):

- `numeros/EvolutionFalsa`: rota `grupos` (`GET /group/fetchAllGroups/{instancia}`), `corpoDosGrupos(String json)` (padrão `[]`), e
  `rota(...)` agora `public static` (a conferência de trava usa). Os modos de `falhar("grupos", modo)` são os genéricos já existentes
  (`500`, `404` com "instance", `licenca`, `nao_json`, `vazio`, `derrubar`, `403`).

**Comportamentos que os testes fixam e que a spec deixa implícitos** (conferir na implementação; ver "Dúvidas"):

- login do dono na auditoria e na reserva do envio é `master`; `alvo` com `", "` e `": "`.
- `falhar("sendtext", "timeout"|"500"|"recusada")` = incerto (202; o modo `recusada` da falsa fecha o socket sem resposta); `"sem_key_id"` = 201 enviado; `400|404|302` e a porta fechada (`ConnectError`) = falha certa (502 `nao_enviada`).
- A falha ao gravar o histórico é provocada no teste por um `TRIGGER ... BEFORE INSERT ON mensagem WHEN NEW.papel='atendente'` que
  aborta; o ERROR esperado é `Atendimento: falha ao registrar o envio pelo painel na conversa <id>`.
- Imagem: `getBase64FromMediaMessage` é pedido em `/chat/getBase64FromMediaMessage/atend-a` com `message.key.{id,remoteJid,fromMe}`.

### Dúvidas da spec (decididas pela recomendação nos testes)

1. `value_error` de surrogate em `ia_instrucoes`/`ia_base` (`:352-358`) só é alcançável com o objeto Java direto; por HTTP o surrogate
   sempre vem escapado e dá `string_unicode`. Os testes cobrem só o `string_unicode`. A mensagem `Value error, texto com caractere
   inválido (surrogate)` fica sem teste de rota.
2. CA14.23 diz "6 rotas com corpo"; só há 4 com corpo no recorte (`estado`, `mensagens`, `PUT config`, `POST bloqueios`). Testadas as 4.
3. CA14.11.1 com nuvem sem chave: os testes simulam "provedor não configurado" por `EmpresaDeTeste.configurado=false` também na
   nuvem; se `EscolhaDoProvedor` na nuvem ler a chave da propriedade, a classe `ConfigNaNuvemTest.ca14_11_modo_real_na_nuvem...`
   precisa trocar o gatilho (a 13b/12b decide).
4. Os ~299 testes portados do Python estão representados por casos agrupados por CA (cobertura de comportamento, com `// port:` nos
   que vêm de um teste Python nomeado), não função a função. A separação fina da D13 (pendências 19 vs 12, 8 vs 7, 4+8+4) não foi
   conferida nesta fase.
5. CA14.22 "byte a byte do Python": sem a sonda do Python nesta fase, o texto cru foi montado pelas regras da D8 (detalhe vazio, config,
   `apagar_titular` nas duas ordens, pedido com `1.5e-07`). A paridade (CA14.25) é o que fecha o byte a byte; o script
   `scripts/paridade/paridade_painel_atendimento.py` NÃO foi escrito nesta fase.
