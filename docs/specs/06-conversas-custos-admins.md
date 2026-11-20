# 06 — Conversas, fatos, resumo, perfil, custos e admins

## Objetivo

Portar para Java as rotas de conversas do painel (`/api/conversas` e as sub-rotas de mensagens, fatos, perfil, resumo e
custos), o relatório `GET /api/custos` e os admins do WhatsApp (`/api/admins`). Com isso o painel do PESSOAL passa a
ter, servidos pelo Java, a lista e a página da conversa, a memória editável (fatos, perfil e resumo) e a página de
custos. O ATENDIMENTO ganha a visão técnica das conversas. Todas as rotas mexem só no banco: nenhuma fala com a
Evolution, com a Anthropic ou com a Central.

## Decisões

- **D1. Recorte** (recomendação, regra de autonomia, 2026-11-19). Entram:
  - conversas (`C:\Git\Assistente\rotas.py:1342-1634`): `validar_destino`, `conversa_saida`/`select_conversa` (já
    portados na spec 05), `conversa_completa`, as 17 rotas de `/api/conversas` e os modelos `ConversaIn`,
    `ConversaUpdate`, `DestinoIn`, `FatoIn`, `PerfilIn` e `ResumoIn`;
  - custos e admins (`rotas.py:1861-1895`): `GET /api/custos`, `GET`/`POST /api/admins` e `DELETE /api/admins/{jid}`;
  - de `custos.py`, só os relatórios (`custos.py:98-188`: `inicio_do_mes`, `dias_do_periodo`, `por_dia`,
    `resumo_geral` e `resumo_da_conversa`);
  - as funções do `db.py` que essas rotas chamam (`obter_conversa`, `conversa_por_jid`, `numero_principal`,
    `limpar_contexto`, `gravar_resumo`, `gasto_desde`, fatos e perfil, `db.py:275-283`, `:505-525` e `:590-648`);
  - a exibição das mensagens: `agentes.para_exibicao` e as funções de que ela depende (`agentes.py:844-1015`, sem as de
    escrita `escapar_digitado` e `conteudo_do_usuario`), mais `limites_da_migracao`/`foi_migrada` (`db.py:348-450`).

  Somam ~550 linhas de Python. O trecho `rotas.py:1635-1725` que o roteiro citava não é de conversas: são os modelos e
  as consultas de Números (specs 02 e 07) e fica fora.
- **D2. Nada sai para outra spec por efeito externo.** Conferido rota por rota: nenhuma envia no WhatsApp, chama LLM ou
  fala com a Central.
  - `POST /api/conversas` só grava; não manda boas-vindas.
  - `/limpar`, `PUT`/`DELETE /resumo` e os fatos só gravam. O resumo automático, a extração de fatos e o perfil
    escritos pelo LLM continuam na spec 10.
  - A tabela de preços de `custos.py` (`PRECOS`, `preco_do_modelo`, `contagens`, `custo_usd`, `registrar`,
    `custos.py:1-96`) só serve para gravar `uso` depois de uma chamada à Anthropic e vai para a spec 10, junto do laço do
    LLM. Esta spec só lê `uso`.
- **D3. Peças reaproveitadas, sem duplicar regra.**
  - `conversas/ConsultaDeConversas` (spec 05) serve a lista e ganha o detalhe (`conversa_completa`, com `custo_hoje` e
    `custo_mes`).
  - `validar_destino` é o `numeros/banco/DestinosDeNumero.validar` da spec 02, com as mesmas mensagens
    (`rotas.py:1350-1367`). O implementador pode movê-lo para um lugar comum aos dois pacotes, sem mudar o
    comportamento.
  - `normalizar_jid` (`rotas.py:1072-1078`) usa o `webhook/Jids.valido`, e o `Apelido` (`rotas.py:63`) usa o
    `Jids.limparNome` da spec 03.
  - `SO_MASTER_NO_ATENDIMENTO` (`POST /api/conversas` e `PUT /api/conversas/{id}/destino` só do dono no ATENDIMENTO,
    403 `master`) já está no `Permissoes` da spec 04.
  - Corpo pelo `CorpoDoPedido`/`Pydantic`, escritas pelo `AuditoriaDeEscritas`, tempo pelo `Clock`.
- **D4. Exibição das mensagens** (`GET /api/conversas/{id}/mensagens`): porte integral de `para_exibicao`, numa classe
  própria (`conversas/ExibicaoDeMensagem`), porque as specs 12 e 14 vão usá-la de novo.
  - Tira o carimbo, o cabeçalho de grupo (vira `autor`) e o marcador (vira `tipo`: `texto`, `imagem`, `audio`,
    `midia`), desfaz o escape do digitado e o recuo de grupo.
  - Os blocos JSON do histórico antigo (`_texto_dos_blocos`) só valem se o conteúdo for byte a byte igual ao
    `json.dumps` do Python, com e sem `ensure_ascii`. O Java reproduz os dois formatos (`", "` e `": "` como
    separadores; `\uXXXX` com par de surrogates no `ensure_ascii`).
  - As categorias Unicode (`Cc`, `Cf`, `Mn`, `Me`, `Zs`, `Zl`, `Zp`, `Ps`) e a NFKD vêm do JDK. Um caractere atribuído
    depois do Unicode 15.1 do Python 3.13 pode cair em categoria diferente: divergência aceita e registrada.
  - `foi_migrada` lê `meta` (`migracao_v1` e `migracao_v1_ultimo_id`) e a tabela opcional `historico_migrado`, como o
    Python. A hora no futuro ou ilegível dá "nada migrado".
- **D5. `MEU_NUMERO`** (recomendação). O Java lê `MEU_NUMERO` (`assistente.meu-numero`) para achar a conversa padrão de
  `foi_migrada`. No ATENDIMENTO é opcional e nunca casa, como `MEU_JID = None`. No PESSOAL, se faltar, o Java sobe e
  nenhuma mensagem conta como migrada, com aviso no log. O Python não subiria. É um desvio consciente: a falta só muda a
  exibição de histórico importado, e os scripts de paridade já passam a variável.
- **D6. `limite_diario_usd`** (`LimiteUsd`, `rotas.py:65`): `StrictFloat | None`, `ge=0`, sem NaN nem infinito. O
  `Pydantic` ganha um leitor de número real estrito:
  - inteiro e real JSON passam;
  - texto, bool, lista e objeto dão `float_type` `Input should be a valid number`;
  - negativo dá `greater_than_equal` `Input should be greater than or equal to 0`;
  - `NaN`, `Infinity`, `-Infinity`, `1e400` e `-1e400` dão `finite_number` `Input should be a finite number`;
  - `-0.0` passa, como no Python.

  O `DecodificadorJson` já aceita `NaN`/`Infinity` como o `json.loads`.
- **D7. Números reais na resposta no formato do Python** (garantia 1). Custos e limites saem como o `repr` de `float`:
  `2.0`, `0.0005`, `1e-05`, `1e+300`, `0.30000000000000004`. O Jackson escreveria `5.0E-4` e `1.0E300`. O valor é o
  mesmo, mas o texto não. Um serializador único no `nucleo/` (`ReprDeFloat`) aplica a regra a todo `Double` das
  respostas: dígitos mais curtos que voltam ao mesmo valor, notação científica abaixo de `1e-4` ou a partir de `1e16`,
  e expoente com sinal e pelo menos dois dígitos. As rotas das specs 01-05 não devolvem real, então nada muda nelas, e a
  suíte confirma.
- **D8. Datas.** `relogio.hoje()` é `LocalDate.now(clock)` e `db.agora()` é a hora local em segundos, sem fuso, a mesma
  das specs anteriores. O "dia" dos custos são os 10 primeiros caracteres de `criado_em`, e as comparações são de texto,
  como no SQL do Python. As consultas de `custos.py:106-188` são portadas literalmente, com os mesmos `total()`,
  `GROUP BY` e `ORDER BY`.
- **D9. Ordem das validações igual à do Python.**
  1. Primeiro o 422 do corpo e dos parâmetros: o FastAPI valida antes do handler e junta caminho, query e corpo numa só
     lista.
  2. Depois o 404 `Conversa não encontrado`. A mensagem é essa mesma, no masculino, porque vem de `achar`,
     `rotas.py:1068`.
  3. Por último as regras do handler (409 e 422 com `detail` em texto).

  Exemplos:
  - `PUT /api/conversas/{id}/destino` com destino inativo numa conversa inexistente dá 404;
  - `POST /api/conversas` confere jid, depois número, depois destino.
- **D10. Corrida no `POST /api/conversas`.** O 201 (nova) ou 200 (já existia) e o upsert acontecem num passo só,
  serializado no Java como o duplicar da spec 05. Assim, dois POST simultâneos do mesmo jid dão um 201 e um 200, como no
  Python, que roda numa thread só.
- **D11. `{jid}` no caminho de `DELETE /api/admins/{jid}`.** jid ASCII inválido dá o 422 de `normalizar_jid`, como no
  Python. Caminho com caractere fora do ASCII, `;`, `%00` ou `%2F` é barrado com 400 pelo firewall estrito do Spring,
  onde o Python daria 422 ou 404. O painel só manda jid de dígitos. A divergência é aceita (o firewall não é afrouxado
  para esta rota) e fica registrada.
- **D12. Garantias que valem aqui.**
  - **Isolamento** (garantia 3):
    - toda leitura e escrita de mensagem, fato, perfil, resumo e custo da conversa filtra por `conversa_id`;
    - o cadastro acha a conversa por `(numero_id, jid)`, nunca só por `jid`;
    - apagar fato exige `conversa_id` e `id` juntos (fato de outra conversa dá 404).

    `admin` é global por desenho do schema: é uma pessoa, sem número, e só existe no PESSOAL.
  - **Mesmo schema** (garantia 2): nenhuma tabela nova. `DELETE /api/conversas/{id}` conta com os `ON DELETE CASCADE` e
    `SET NULL` do schema (`foreign_keys=ON`, spec 02), e `uso` fica, porque não tem FK.
  - **Segredos** (garantia 5): nenhuma rota lê segredo. Nada de corpo de pedido no log.
- **D13. Custos e admins no ATENDIMENTO.** As funções `custos` e `admins_whatsapp` são só do PESSOAL no catálogo
  (`permissoes.py:95-99`). No ATENDIMENTO, só o dono alcança essas rotas, e o usuário recebe 403 `custos` ou
  `admins_whatsapp`, pela regra que a spec 05 usou para agentes e serviços. As rotas existem nos dois perfis, porque
  estão nos dois OpenAPI.
- **D14. Herdado das specs anteriores**, valendo para as rotas novas:
  - corpo antes do token, teto de 1 MiB, UTF-8 inválido dá 400 e o 422 sai no formato do pydantic;
  - `{id}` e `{fato_id}` fora de 1..2^63-1 dão 422;
  - os parâmetros de query (`numero_id`, `autorizada`, `antes_de`, `limite`, `dias`) seguem o parser lax do pydantic:
    `"1.5"`, `"1e2"` e `""` dão `int_parsing`, e bool aceita `true/false/1/0/yes/no/on/off/t/f/y/n`;
  - texto com surrogate solto segue o `TextoParaBanco`/`Pydantic` das specs 04 e 05;
  - auditoria pelo `AuditoriaDeEscritas`;
  - permissões pelo catálogo.

## Escopo

- **Lista e detalhe.**
  - `GET /api/conversas` aceita os filtros `numero_id` (`Id`) e `autorizada` (bool), combinados com `AND`, e ordena por
    `ultima_mensagem_em` decrescente.
  - Cada item tem o formato de `conversa_saida`: `c.*` sem `resumo`, mais `numero_apelido` e `destino_nome`, com
    `autorizada` e `responder_sempre` em bool.
  - `GET /api/conversas/{id}` devolve o mesmo formato, mais `custo_hoje` e `custo_mes` (`rotas.py:1399-1407`).
- **Cadastro** (`POST /api/conversas`, `rotas.py:1426-1490`). Campos do `ConversaIn`:
  - `jid` obrigatório;
  - `numero_id` opcional (sem ele, vale o principal);
  - `apelido` passa por `limpar_nome` (o que fica vazio vira `null`);
  - `destino_tipo` obrigatório, mais `destino_id` e `destino_modulo`;
  - `autorizada` com padrão `true` e `responder_sempre` com padrão `false`.

  Regras:
  - cadastra e devolve 201 se a conversa não existia;
  - se já existia, atualiza e autoriza com 200. O upsert mantém `criada_em`, `tipo_jid` e o apelido antigo quando o
    novo é `null`;
  - `tipo_jid` vem de `@g.us`.
- **Edição** (`PUT /api/conversas/{id}`, `rotas.py:1484-1507`). O `ConversaUpdate` grava só os campos enviados
  (`model_fields_set`).
  - `null` em `autorizada` ou `responder_sempre` dá 422.
  - `"apelido": null` limpa o apelido.
  - `autorizada: true` sem destino dá 409.
  - Um limite novo e diferente do gravado zera `limite_avisado_em`; `2` e `2.0` contam como iguais.
  - Campos desconhecidos são ignorados.
- **Apagar** (`DELETE /api/conversas/{id}`): 204 e cascata do schema.
- **Destino** (`PUT /api/conversas/{id}/destino`): `DestinoIn {tipo, id, modulo}` e `validar_destino`.
- **Limpar** (`POST /api/conversas/{id}/limpar`): `limpar_contexto` (`db.py:508-516`).
  - `contexto_desde_id` passa a ser o maior id de mensagem da conversa.
  - `janela_desde_id` vai a 0, `resumo` e `resumo_atualizado_em` a `null`, e `resumo_versao` soma 1.
  - Devolve o detalhe; as mensagens ficam.
- **Mensagens** (`GET /api/conversas/{id}/mensagens`, `rotas.py:1545-1566`).
  - `antes_de` é um `Id` opcional; `limite` vai de 1 a 200, com padrão 50.
  - A ordem é por `id` decrescente.
  - `proximo` é o id da última mensagem quando a página veio cheia, senão `null`.
  - Cada mensagem traz as colunas de `mensagem` mais `tipo`, `autor` e `texto` (D4).
- **Fatos.**
  - `GET` lista em ordem de `id`.
  - `POST` recebe `FatoIn {texto}` (strip, mínimo 1, sem máximo), grava `origem='manual'` e o `jid` da conversa, e dá
    201 com a linha.
  - `DELETE .../fatos/{fato_id}` dá 204, ou 404 `Fato não encontrado nesta conversa`.
- **Perfil.**
  - `GET` devolve a linha de `perfil`. Se não houver, devolve `{"jid", "conteudo_md": "", "atualizado_em": null}`, sem
    `conversa_id` (`rotas.py:1592-1595`).
  - `PUT` recebe `PerfilIn {conteudo_md}` (texto livre, aceita vazio), faz upsert e devolve a linha.
- **Resumo.**
  - `GET` devolve `{jid, resumo, atualizado_em}`, com `""` se não houver resumo.
  - `PUT` recebe `ResumoIn` (strip, de 1 a 8000 caracteres por ponto de código), grava com `resumo_atualizado_em` e
    `resumo_versao + 1` e devolve o formato do `GET`.
  - `DELETE` grava `null` e soma a versão, com 204, mesmo sem resumo antes.
- **Custos da conversa** (`GET /api/conversas/{id}/custos`): `{hoje, mes, total, limite_diario_usd, por_dia}`, com
  `por_dia` dos últimos 30 dias, hoje incluído, e os dias zerados presentes.
- **`GET /api/custos?dias=`** (1 a 366, padrão 30). Devolve `{hoje, ultimos_7_dias, mes_atual, periodo{de, ate, total},
  por_dia, por_conversa, por_agente, por_modelo}`, nas consultas de `custos.py:120-172`.
  - Uma conversa apagada aparece com `conversa_id` e `apelido` `null` e `apagada: true`.
  - Um agente apagado aparece com `nome` `null`.
- **Admins.**
  - `GET /api/admins` lista por `criado_em`.
  - `POST /api/admins` recebe `AdminIn {jid}`, passa por `normalizar_jid`, recusa grupo com 422 e faz
    `INSERT OR IGNORE`. Dá 201 sempre, mesmo se o admin já existia, com a linha.
  - `DELETE /api/admins/{jid}` normaliza o jid e dá 204, ou 404 `Admin não encontrado`.
- **`scripts/paridade/paridade_conversas.py`** (portas 18500-18599), com SQLite sintético nos dois perfis (Verificação
  ponta a ponta).
- **`docs/poc-medicao.md`**: seção da fatia 06, com suíte, paridade, tamanho, achados e a tabela de tempo e tokens, no
  formato da fatia 05.

## Fora do escopo

- Tabela de preços, `custo_usd` e a gravação de `uso` (spec 10, D2); qualquer chamada de LLM, resumo automático,
  extração de fatos ou perfil gerado.
- Envio no WhatsApp, inclusive aviso de limite estourado (`marcar_aviso_de_limite`, specs 08 e 10); o comando `LIMPAR`
  pelo WhatsApp (spec 10).
- Rotas `/api/atendimento/conversas*` e o resto do painel do ATENDIMENTO (spec 14).
- `escapar_digitado` e `conteudo_do_usuario`, que gravam mensagem (spec 10/12). Aqui só a leitura.
- Números (`rotas.py:1635-1725` em diante), o passe (spec 09) e a Central (spec 11).
- Mudança de schema, mudança no repo Python, tela do painel, afrouxar o firewall do Spring (D11).

## Arquivos e interfaces

- **`conversas/`**:
  - `ConversasController`, com as 17 rotas;
  - `ModelosDeConversa`, com `ConversaIn`, `ConversaUpdate`, `DestinoIn`, `FatoIn`, `PerfilIn` e `ResumoIn` lidos pelo
    `Pydantic`;
  - `RepositorioDeConversas`, com as funções do `db.py` da D1;
  - `ExibicaoDeMensagem`, com `para_exibicao`, `desescapar_digitado` e `_texto_dos_blocos` (D4);
  - `HistoricoMigrado`, com `limites_da_migracao` e `foi_migrada`;
  - `ConsultaDeConversas` ganha o detalhe.
- **`custos/`**: `CustosController` (`GET /api/custos`) e `RelatorioDeCustos`, com os relatórios de `custos.py`, usado
  também pelo `/api/conversas/{id}/custos`.
- **`admins/`**: `AdminsController`.
- **`nucleo/`**:
  - `Pydantic` ganha o leitor de real estrito (D6) e, se faltar, o bool de query lax (D14);
  - `ReprDeFloat` e o registro dele no Jackson (D7);
  - `normalizar_jid` num lugar comum (por exemplo `nucleo/Jid` ou `webhook/Jids.normalizar`), usado por conversas e
    admins.
- **`application.properties`**: `assistente.meu-numero=${MEU_NUMERO:}`. **`application-test.yml`**: número sintético
  (`5500000000001`).
- **Tabelas lidas ou escritas**: `conversa`, `numero`, `agente`, `servico`, `mensagem`, `fato`, `perfil`, `uso`,
  `admin`, `meta` e `historico_migrado` (opcional). Sem schema novo; nenhum número de migração reservado.
- **Testes**: `ca06_N_...`. Nomes finais das classes a critério do implementador.

## Critérios de aceite

- **CA06.1 Lista.**
  - `GET /api/conversas` devolve as conversas no formato de `conversa_saida`: sem `resumo`, com `numero_apelido`,
    `destino_nome` (nome do agente ou serviço no PESSOAL, `destino_modulo` no ATENDIMENTO) e bools.
  - A ordem é `ultima_mensagem_em DESC`, com nulos no fim, como o SQLite.
  - Os filtros `numero_id` e `autorizada`, sozinhos e juntos, batem com o Python.
  - `numero_id=0`, `autorizada=talvez` e `numero_id=1.5` dão 422 no formato do pydantic.
- **CA06.2 Detalhe.**
  - `GET /api/conversas/{id}` tem o formato da lista mais `custo_hoje` e `custo_mes`, que somam só o `uso` da própria
    conversa (o de outra conversa com o mesmo jid não entra).
  - Conversa inexistente dá 404 `{"detail": "Conversa não encontrado"}` (`rotas.py:1068`).
  - `{id}` igual a 0 ou maior que 2^63-1 dá 422.
- **CA06.3 Cadastro.**
  - `POST /api/conversas` com jid novo dá 201. Com jid só de dígitos, grava `<dígitos>@s.whatsapp.net`; com `@g.us`,
    grava `tipo_jid = 'grupo'`.
  - O mesmo `(numero_id, jid)` de novo dá 200, atualiza destino, `autorizada` e `responder_sempre` e mantém
    `criada_em`, `tipo_jid` e o apelido antigo quando o novo é `null`.
  - Uma conversa pendente cadastrada pelo painel vira autorizada.
  - O apelido passa por `limpar_nome`: quebra de linha, controle e `[]():` viram espaço, NFKC, corte em 60, e o que só
    tinha lixo vira `null`.
- **CA06.4 Cadastro: erros**, na ordem do Python (D9):
  - jid inválido dá 422 `jid deve ser só dígitos, <número>@s.whatsapp.net ou <id>@g.us` (`rotas.py:1077`);
  - sem `numero_id` e sem número principal, dá 409 `Não há número principal: defina a conexão principal no .env do
    servidor e reinicie o bot` (`:1444`);
  - `numero_id` inexistente dá 422 `Número {n} não existe` (`:1448`);
  - os erros de destino têm as sete mensagens de `rotas.py:1350-1367`:
    - tipo desconhecido, com a lista do perfil no `repr`;
    - MODULO com id;
    - módulo desconhecido, com `None` se faltar;
    - módulo em tipo com tabela;
    - id faltando;
    - `{tipo} {id} não existe` (422);
    - `{tipo} {id} está inativo: ...` (409).
  - Em qualquer erro, nada é gravado. Uma conversa pendente que recebe destino inativo continua pendente.
  - No ATENDIMENTO, o usuário com `conversas` editar recebe 403 `{"detail": "master"}` e a contagem de conversas não
    muda; o dono passa. No PESSOAL, o mesmo usuário passa.
- **CA06.5 Edição.**
  - `PUT /api/conversas/{id}` altera só os campos enviados (`{}` não muda nada) e devolve o detalhe.
  - `"apelido": null` limpa o apelido.
  - `null` em `autorizada` ou `responder_sempre` dá 422 `bool_type`.
  - `autorizada: true` em conversa sem destino dá 409 `Defina o destino (PUT /api/conversas/{id}/destino) antes de
    autorizar`, com `{id}` literal (`rotas.py:1498`).
  - `limite_diario_usd` segue D6: aceita `0`, `0.0`, `0.5`, `2`, `1e-9` e `1e300`; `null` volta a ilimitado; sem o
    campo, o limite não muda; `-1`, `-0.0001`, `"1.5"`, `"abc"`, `true`, `false`, `[]`, `{}`, `[1]`, `NaN`,
    `Infinity`, `-Infinity`, `1e400` e `-1e400` dão 422 com o `type` do pydantic, e o limite gravado fica.
  - Trocar o limite por outro valor zera `limite_avisado_em`; mandar o mesmo valor (`2` contra `2.0`) não zera.
  - Os corpos `nao é json`, `[1]`, `null` e `1` dão 422.
- **CA06.6 Apagar.**
  - `DELETE /api/conversas/{id}` dá 204 e apaga a conversa com mensagens, fatos, perfil e lembretes (cascata).
  - `mensagem_enviada.conversa_id` vira `null`, e as linhas de `uso` ficam.
  - No ATENDIMENTO, as tabelas `atendimento_*` ligadas seguem a cascata do schema.
  - Conversa inexistente dá 404.
- **CA06.7 Destino.**
  - `PUT /api/conversas/{id}/destino` troca `destino_tipo`, `destino_id` e `destino_modulo` e devolve o detalhe.
  - Os erros são os de CA06.4, e um destino inativo deixa o antigo como estava.
  - Conversa inexistente dá 404 antes da validação do destino.
  - Um serviço com o mesmo id de um agente inativo não se confunde com ele.
  - No ATENDIMENTO, o usuário recebe 403 `master`.
- **CA06.8 Limpar.** `POST /api/conversas/{id}/limpar` deixa as colunas como `db.py:508-516` (contexto no maior id da
  conversa, janela 0, resumo e data `null`, versão + 1), não apaga mensagem e devolve o detalhe. Numa conversa sem
  mensagens, o contexto fica em 0.
- **CA06.9 Mensagens: paginação.**
  - `GET /api/conversas/{id}/mensagens` traz só as mensagens da conversa, em `id DESC`, com `limite` padrão 50.
  - `proximo` é o id da última quando a página veio cheia, senão `null`.
  - Seguir `proximo` como `antes_de` percorre tudo sem repetir.
  - `limite` 0 ou 201 dá 422; `antes_de` 0 dá 422.
  - Cada item tem as colunas de `mensagem` mais `tipo`, `autor` e `texto`.
- **CA06.10 Mensagens: exibição** (D4), com os casos dos testes de `tests/mensagens/` do Python:
  - o carimbo `[segunda-feira, 02/10/2026 10:00] ` sai;
  - em grupo, `(…1234) Nome: ` vira `autor`, e um cabeçalho digitado em conversa individual continua texto;
  - os marcadores `[imagem]`, `[áudio]` e `[mídia]` viram `tipo`, só seguidos de fim, espaço ou quebra;
  - o escape `\` antes de sinal de abrir sai, nas linhas que o Python tira, e `\oi` continua `\oi`;
  - o recuo de dois espaços do grupo sai de cada linha;
  - `papel = 'atendente'` segue a regra própria.
- **CA06.11 Mensagens: histórico migrado** (D4 e D5).
  - Na conversa de `MEU_NUMERO` no número principal, uma mensagem até o último id migrado e até a hora da migração com
    blocos JSON gravados pelo `json.dumps` vira o texto dos blocos (`tipo` `imagem` se houver bloco de imagem).
  - O mesmo conteúdo com outro espaçamento, aninhado, ou numa resposta gravada depois da migração, continua texto cru.
  - `meta` com hora ilegível, com fuso ou no futuro dá "nada migrado".
  - Sem `historico_migrado`, a contagem é 0.
  - No ATENDIMENTO, nada é migrado.
- **CA06.12 Fatos.**
  - `GET` lista em ordem de id, só os da conversa.
  - `POST` com `{"texto": "  x  "}` dá 201 e grava `x`, com `origem = 'manual'`, o `jid` da conversa e o `criado_em`
    do `Clock`.
  - `texto` vazio ou só espaços dá 422 `string_too_short`; ausente dá `missing`.
  - `DELETE` dá 204. Fato inexistente, ou de outra conversa, dá 404 `Fato não encontrado nesta conversa`
    (`rotas.py:1584`), e o fato da outra conversa continua lá.
- **CA06.13 Perfil e resumo.**
  - `GET /perfil` sem linha devolve `{"jid": ..., "conteudo_md": "", "atualizado_em": null}`. Com linha, devolve
    `{conversa_id, jid, conteudo_md, atualizado_em}`.
  - `PUT /perfil` aceita `""`, faz upsert e devolve a linha.
  - `GET /resumo` devolve `{jid, resumo, atualizado_em}`, com `""` e `null` se não houver resumo.
  - `PUT /resumo` faz strip; vazio dá 422; 8001 pontos de código dão 422 `string_too_long` (`String should have at most
    8000 characters`), e 8000 emojis passam. Grava data e versão + 1.
  - `DELETE /resumo` dá 204, deixa resumo e data `null` e soma 1 na versão, mesmo sem resumo antes.
  - `GET /api/conversas` continua sem o texto do resumo.
- **CA06.14 Custos.**
  - `GET /api/conversas/{id}/custos` devolve `hoje`, `mes`, `total` e `limite_diario_usd`, e um `por_dia` de 30 dias em
    ordem, terminando hoje, só da conversa.
  - `GET /api/custos`:
    - banco vazio dá zeros, 30 dias zerados e listas vazias;
    - `dias` 1, 7 e 366 dão períodos completos, sem repetição e terminando hoje;
    - `dias` `0`, `-1`, `367`, `abc`, `1.5`, `""` e `1e2` dão 422;
    - as bordas de hoje, 6 e 7 dias atrás e o mês passado caem nos totais certos;
    - `por_conversa`, `por_agente` e `por_modelo` vêm com a ordem e os campos do Python;
    - uma conversa apagada vem com `apagada: true` e `conversa_id` `null`;
    - nenhuma soma dá `NaN`.
  - Com `Clock` fixo, os números saem com o texto do `repr` do Python (D7): `0.0005`, `1e-05`, `2.0`.
- **CA06.15 Admins.**
  - `GET /api/admins` lista por `criado_em` com `{jid, criado_em}`.
  - `POST` com `"5511..."` grava `5511...@s.whatsapp.net` e dá 201. Repetir dá 201, com a mesma linha e sem duplicar.
  - Grupo dá 422 `Admin é uma pessoa, não um grupo` (`rotas.py:1886`), e jid inválido dá o 422 de `normalizar_jid`.
  - `DELETE /api/admins/{jid}` com dígitos ou jid completo dá 204; inexistente dá 404 `Admin não encontrado`
    (`:1894`); ASCII inválido dá 422 (D11).
- **CA06.16 Isolamento por conversa** (garantia 3). Num banco com duas conversas A e B no mesmo número (e A' com o
  mesmo jid de A em outro número):
  - nenhuma rota de A devolve mensagem, fato, perfil, resumo ou custo de B ou de A' (prova pelo texto do corpo, como
    `test_ca29_6`);
  - `DELETE` de fato de B pela rota de A dá 404;
  - o cadastro de A no número 2 cria outra conversa, sem tocar na do número 1.
- **CA06.17 Permissões e auditoria.**
  - Cada rota segue o catálogo:
    - leituras de conversas pedem `conversas` ver, e escritas pedem `conversas` editar;
    - `custos` é ver;
    - `admins_whatsapp` é ver ou editar;
    - no ATENDIMENTO, `custos` e `admins_whatsapp` são só do dono (403 com o nome da função para usuário, D13).
  - Sem token, dá 401.
  - As escritas gravam a auditoria como o Python, com o status real (inclusive 4xx) e o alvo; as leituras não gravam.
- **CA06.18 Herdados** (D14). Os itens abaixo valem para as rotas novas com corpo:
  - 413 acima de 1 MiB;
  - 400 para UTF-8 inválido antes do token;
  - 422 no formato do pydantic, com caminho e corpo juntos na mesma lista.
- **CA06.19 Contrato.**
  - Parâmetros, corpos e status das rotas novas iguais a `docs/contrato/openapi-python-*.json` nos dois perfis.
  - O `validar` do catálogo continua aceitando a subida.
  - Nenhuma rota de conversas, custos ou admins fica sem par no catálogo.

## Testes exigidos

- **Integração por MockMvc** (`TesteDeIntegracao`/`BaseDeSessao`), com SQLite temporário e `Clock` fixo, para CA06.1 a
  CA06.18 nos dois perfis. O estado é semeado direto no banco: conversas, mensagens, `uso`, `meta` e
  `historico_migrado` sintéticos. Nenhum servidor falso é necessário, e nenhuma URL nova entra no `SemRedeTest`.
- **Unitários**:
  - `ExibicaoDeMensagem`: carimbo, cabeçalho, marcadores, escape, recuo, blocos JSON nos dois `json.dumps`, surrogate e
    aninhamento;
  - `HistoricoMigrado`;
  - `ReprDeFloat`: `0.0`, `-0.0`, `2.0`, `0.1+0.2`, `0.0005`, `1e-05`, `1e16`, `1234567890123456.0`, `1e300` e
    `5e-324`;
  - leitor de real estrito;
  - `normalizar_jid`;
  - `RelatorioDeCustos.dias_do_periodo`, inclusive na virada do mês e do ano.
- **CA06.19** lendo o OpenAPI.
- **Portados de `C:\Git\Assistente\tests\`** (contagem por função `test_`, sem expandir o `parametrize`; a medição
  conta). Por arquivo, os que só usam rota ou peça do recorte, e entre parênteses os que misturam webhook, LLM ou envio:
  - `painel/`:
    - `test_api.py` 19 (7);
    - `test_painel_api.py` 12 (1);
    - `test_volta6.py` 10;
    - `test_spec29_conversas_atendimento.py` 4;
    - `test_spec13_usuarios.py` 2;
    - `test_spec09_passe.py`, `test_spec13_permissoes.py`, `test_spec15_textos.py` e `test_spec30_logs.py`, 1 cada
      (só a parte das rotas novas).
  - `webhook/`: `test_volta1.py` 24 (1), `test_volta2.py` 4 (2) e `test_spec02_canal.py` 1 (1).
  - `agente/`:
    - `test_qa_custos.py` 20 (1): PUT do limite, detalhe, `/api/custos` e custos da conversa. Os 7 de preço e os do
      laço ficam para a spec 10;
    - `test_qa_historico.py` 8 (3);
    - `test_qa_volta1.py` 4 (3).
  - `mensagens/`:
    - `test_volta8_qa.py` 5 (2), `test_volta8_qa2.py` 2 (1), `test_volta8_qa3.py` 3 (1), `test_volta8_qa4.py` 7 (4) e
      `test_volta8_qa5.py` 1 (2);
    - `test_mensagens_exibicao.py` 1.
  - `banco/`: `test_spec01_migracoes.py` 11 (só os de rota e `foi_migrada`, não os de migração) e
    `test_conftest_ajudantes.py` 1.
  - `autoria/`: `test_volta3.py` 1 (1), `test_volta7.py` 1, `test_volta5.py` (1) e `test_volta7_qa.py` (1).
  - `atendimento/`: `test_qa_spec25_envio.py` 2, `test_qa_spec27_ataques.py` 1 e `test_spec26_envio_massa.py` (1).
  - `test_spec04_atendimento.py` 7 (12).

  Somam **155 portados diretos**. Nos **45 misturados**, porta-se só a verificação da rota, com o estado que o webhook
  ou o LLM criaria semeado no banco. A parte de envio ou LLM fica com a spec dona (08, 10 ou 12), e a lista final de
  cada um vai para a seção da fatia em `docs/poc-medicao.md`.
- **Dado sintético**:
  - jids `55119000000NN@s.whatsapp.net` e grupos `1203630000000000NN@g.us`;
  - `MEU_NUMERO=5500000000001`;
  - agentes `Agente Teste` e serviços `https://servico.exemplo.test/...`;
  - custos inventados;
  - nenhum dado real em fixture.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas rotas das specs 01-05 depois do `ReprDeFloat` (D7).
- `scripts/paridade/paridade_conversas.py`, nos dois perfis, com Python e Java no mesmo SQLite sintético, deve dar
  `TOTAL DIFERENÇAS: 0`.
  - Portas reservadas 18500-18599: Python 18510, Java 18520 e Evolution falsa 18550, só para a subida dos dois lados.
    Nenhuma rota do recorte chama a Evolution.
  - O ambiente é o dos scripts anteriores: `MEU_NUMERO=5500000000001`, segredos sintéticos, fuso America/Sao_Paulo,
    banco novo fora dos repos (o script recusa `memoria.db*`).
  - Semeia, pelo SQLite:
    - número principal e secundário;
    - agentes e serviços ativos e inativos;
    - conversas pendentes, autorizadas e de grupo;
    - mensagens com carimbo, cabeçalho, marcadores e escape;
    - `meta` e `historico_migrado` com blocos JSON;
    - `uso` em hoje, 6 e 7 dias atrás, mês passado e conversa apagada;
    - fatos, perfil, resumo e admins.
  - Sequência: lista com filtros; detalhe; cadastro (novo, existente, cada erro de CA06.4); edição (cada caso de
    CA06.5, inclusive `NaN` cru); destino; limpar; mensagens com paginação completa; fatos; perfil; resumo; custos com
    `dias` 1, 7, 30 e 366 e os inválidos; admins; apagar conversa (com o `/api/custos` antes e depois); 401 sem token e
    403 do usuário no ATENDIMENTO.
  - Compara status, corpo JSON e, nas respostas de custos e limite, também o texto cru do corpo (D7). No fim, compara as
    tabelas `conversa`, `fato`, `perfil`, `admin`, `mensagem` e `painel_auditoria`.
  - Normaliza só horários gerados (`criado_em`, `atualizado_em`, `resumo_atualizado_em`). O `Clock` não é
    compartilhado entre os processos, então os dias de custo usam a data do dia dos dois lados.
- `docs/poc-medicao.md` com a seção da fatia 06 e o fator observado: esperado perto de 0,6× para o CRUD e perto de 1×
  para a exibição e o `repr` de float.
