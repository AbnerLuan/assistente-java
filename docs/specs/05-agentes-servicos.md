# 05 — Status, opções, docs, agentes e serviços

## Objetivo

Portar para Java as rotas de painel que dependem só do núcleo: `/api/status`, `/api/opcoes`, `/api/docs` (e
`/api/docs/integracao`), o CRUD de agentes e o CRUD de serviços com o teste de serviço e a guarda de rede interna. Com
isso o painel do PESSOAL passa a ter status, menu de agentes e serviços e guia servidos pelo Java. Faltam conversas,
custos e admins, que ficam para a spec 06.

## Decisões

- **D1. Recorte** (recomendação do orquestrador, dono aceitou em 2026-11-15). Entram:
  - `GET /api/status` (`C:\Git\Assistente\rotas.py:1033`) e `GET /api/opcoes` (`:1057`);
  - `GET /api/docs` (`:1924`) e `GET /api/docs/integracao` (`:1947`);
  - agentes (`:1088-1200`): listar, ver, criar, editar, excluir, duplicar e `GET /api/agentes/{id}/conversas`;
  - serviços (`:1206-1340`): listar, ver, criar, editar, excluir, `POST /api/servicos/testar` e
    `POST /api/servicos/{id}/testar`, com `roteamento.testar_servico` (`roteamento.py:183-229`) e `rede_segura.py`
    inteiro.

  Somam ~600 linhas de Python, metade da spec 04. Conversas (`rotas.py:1342-1725`), custos e admins ficam para a spec 06.
  A consulta de conversas (`select_conversa`/`consultar_conversas`, `rotas.py:1370-1396`) entra só como peça
  compartilhada, porque `/api/agentes/{id}/conversas` a usa e a spec 06 vai reaproveitá-la.
- **D2. Modelos no `/api/opcoes`** (recomendação, regra de autonomia). O Java porta `modelos_disponiveis`
  (`agentes.py:340-380`) por HTTP simples:
  - chama `GET {ANTHROPIC_URL}/v1/models` com timeout de 10 s e a chave da variável `ANTHROPIC_API_KEY`, lida crua pelo
    `nucleo/Segredos`;
  - guarda a lista em cache por 1 h, medido pelo `Clock`;
  - em falha ou lista vazia, devolve `MODELOS_RESERVA` sem gravar no cache.

  A URL base é configurável (`assistente.anthropic.url`) e aponta para o loopback no `application-test.yml`, coberta
  pelo `SemRedeTest`. Os testes usam uma Anthropic falsa no loopback, como a Evolution falsa da spec 02. A chave nunca
  vai para log nem resposta (garantia 5).
- **D3. `outro_painel` no `/api/status`.** O Java porta só a conferência booleana `validar_outro_painel`/`outro_painel_ligado`
  (`rotas.py:416-490`):
  - `PAINEL_MASTER_SECRET` e `PAINEL_OUTRO_URL` presentes;
  - segredo com pelo menos 32 bytes e diferente do `JWT_SECRET`;
  - URL válida.

  O passe (spec 09) continua fora. `PAINEL_MASTER_SECRET` é lido cru pelo `nucleo/Segredos`, como os outros segredos.
- **D4. Estado da Evolution no `/api/status`.**
  - PESSOAL: reaproveita o `ClienteEvolution.estado()` da spec 02 com o número principal. A instância do outro perfil,
    a falta de principal ou qualquer falha dão `indisponivel`. O timeout é de 5 s.
  - ATENDIMENTO: `estado` vem `null` e a Evolution não é chamada.
- **D5. Arquivos do `/api/docs`.** O Java lê os três `.md` de um diretório configurável (`assistente.docs.dir`,
  variável `DOCS_DIR`, padrão `docs` relativo ao diretório de trabalho, como o Python, que lê da raiz do projeto). Os
  arquivos são `guia.md`, `guia-atendimento.md` e `contrato-gateway-empresa.md`. Os conteúdos não são copiados para este
  repo: continuam nascendo no repo Python. A forma de levar os arquivos para o deploy fica registrada como pendência,
  para quando o Java subir.
  - O BOM é tirado, como o `utf-8-sig`.
  - Os erros 404, 422 e 409 levam os textos exatos de `rotas.py:1909-1921`.
  - No PESSOAL, `/api/docs/integracao` dá 404 `Not Found` antes da sessão.
  - Os testes usam `.md` sintéticos num diretório temporário.
- **D6. Teste de serviço** (`roteamento.testar_servico`):
  - o ping vai com o corpo do Python, com `timestamp` do `Clock`;
  - POST sem seguir redirecionamento, com prazo total de 10 s (não por leitura);
  - o corpo da resposta vem truncado em 4000 caracteres;
  - `tempo_ms` é medido por relógio monotônico.

  Em exceção, `erro` é o **nome do tipo da exceção do httpx** que o Python devolveria. O Java mapeia as próprias
  exceções para esses nomes numa tabela única: `ConnectError`, `ConnectTimeout`, `ReadTimeout`, `WriteTimeout`,
  `RemoteProtocolError`, `TimeoutError` (o `wait_for` dos 10 s), `UnsupportedProtocol`, `InvalidURL`, entre outros. A
  lista final sai dos casos dos testes do Python, e o que não tiver par explícito cai num nome genérico registrado nas
  pendências. Os cabeçalhos nunca vão para o log (só o nome do tipo, como o Python).
- **D7. Rede segura** (`rede_segura.py`): porte integral.
  - A resolução de DNS tem timeout de 5 s.
  - Qualquer IP interno é recusado: loopback, privado, link-local, CGNAT, NAT64, 6to4, site-local, IPv4 mapeado e o
    que mais o Python recusa.
  - As três mensagens de recusa são exatas.
  - O resolvedor de nomes é uma interface injetável: os testes resolvem por tabela, nunca pela rede.
  - `permite_rede_interna=1` libera, e só o dono pode ligá-lo.
  - Para o teste ir a um servidor falso no loopback, o serviço tem `permite_rede_interna=1`.
- **D8. Ferramentas por perfil.** `/api/opcoes` e a validação do `AgenteIn` usam uma lista estática na ordem do Python
  (`agentes.py:301-315`):
  - PESSOAL: `web_search`, `lembretes`, `historico`, `central`;
  - ATENDIMENTO: `web_search`, `historico`.

  `tipos_destino` sai de `roteamento.py:241-252`. O registro real de ferramentas (execução) não entra.
- **D9. Mensagens com `repr` do Python.** Os 422 `Ferramentas desconhecidas: [...]` e os 409
  `Ainda é destino de: [...]` levam a lista no formato do `repr` de lista de `str` do Python (aspas simples e escapes do
  `repr`). Uma função do núcleo produz esse formato, testada com aspas, barra invertida e não ASCII.
- **D10. Herdado das specs anteriores**, valendo para as rotas novas:
  - corpo antes do token, teto de 1 MiB, UTF-8 inválido dá 400 e o 422 no formato do pydantic;
  - `{id}` fora de 1..2^63-1 dá 422;
  - auditoria das escritas pelo `AuditoriaDeEscritas`;
  - tempo pelo `Clock`;
  - permissões pelo catálogo: no ATENDIMENTO, agentes e serviços só para o dono (403 `agentes`/`servicos` para
    usuário).

## Escopo

- **`GET /api/status`** (livre). Devolve `evolution.estado`, `conversas.{total, autorizadas, pendentes}`,
  `ultima_mensagem_em`, `numeros.{conectados, ativos}`, `perfil` e `outro_painel`. Segue as consultas de `db.py:136`,
  `:140` e `:315`, com D3 e D4.
- **`GET /api/opcoes`** (livre). Devolve `modelos` (D2), `ferramentas` (D8) e `tipos_destino`.
- **`/api/docs` e `/api/docs/integracao`**, conforme D5. A permissão de `/integracao` é `atendimento_integracao` ver.
- **Agentes**: CRUD, duplicar e conversas.
  - `AgenteIn`:
    - `nome` com strip, de 1 a 100 caracteres;
    - `system_prompt` com strip, mínimo 1 caractere;
    - `modelo` sem validação, padrão `claude-sonnet-5`;
    - `ferramentas` validadas, com duplicadas removidas;
    - `ativo` com padrão `true`.
  - Formato de saída: sem `ferramentas_json`, com `ferramentas` (as desconhecidas filtradas) e `ativo` bool.
  - 404 `Agente não encontrado` e 409 `Já existe um agente com esse nome`.
  - Desativar ou excluir um agente que ainda é destino de alguma conversa dá 409.
  - Duplicar gera `nome (cópia)`, depois `nome (cópia 2)` e assim por diante, cortando a base para caber em 100.
  - `/conversas` exige permissão `conversas` ver e devolve o formato de `GET /api/conversas` do Python, pela peça
    compartilhada da D1.
- **Serviços**: CRUD e os dois testes.
  - `ServicoIn`: `nome` de 1 a 100 caracteres, `webhook_url` em `^https?://` e `headers` por `validar_headers`
    (`rotas.py:1206-1228`, cada regra com sua mensagem).
  - `ativo`.
  - `permite_rede_interna` só é aplicado na sessão do dono. Se uma sessão que não é do dono troca a URL, o campo volta
    a 0.
  - Os valores dos cabeçalhos saem como `"••••••"` para quem tem `servicos` abaixo de `editar`.
  - 404 `Serviço não encontrado`; 409 de nome e 409 de destino como nos agentes.
  - `ServicoTesteIn`: `nome` com no máximo 120 caracteres, padrão `(sem nome)`.
  - A resposta do teste é `{ok, status, tempo_ms, corpo, erro}`, conforme D6 e D7.
- **`scripts/paridade/paridade_painel.py`** (portas 18400-18499), com SQLite sintético nos dois perfis. Cobre status,
  opções (modelos pela Anthropic falsa e pela reserva), docs (`.md` sintéticos), CRUD de agentes e serviços e os testes
  de serviço contra um servidor falso no loopback com `permite_rede_interna=1`.
- **`docs/poc-medicao.md`**: seção da fatia 05.

## Fora do escopo

- Conversas (lista, mensagens, autorizar, destino, apagar), custos, admins: spec 06.
- O passe para o outro painel (spec 09); só o booleano `outro_painel` entra (D3).
- O encaminhamento real de mensagem a um serviço (`postar_no_servico`, `roteamento.py:120-160`) e qualquer chamada de
  LLM ou execução de ferramenta.
- Mudança de schema, mudança no repo Python, cópia dos `.md` do guia para este repo, tela do painel.
- Rotas do ATENDIMENTO que não estão nos grupos acima.

## Arquivos e interfaces

- **`nucleo/`**:
  - `Segredos` ganha `ANTHROPIC_API_KEY` e `PAINEL_MASTER_SECRET` (crus) e `PAINEL_OUTRO_URL`;
  - formatador `repr` de lista do Python (D9);
  - `ResolvedorDeNomes` (interface) e `RedeSegura` (D7).
- **Novos pacotes**: `painel/` (status, opções, docs), `agentes/` e `servicos/`. Nomes finais a critério do
  implementador.
- **`ClienteAnthropicModelos`**: HTTP para `/v1/models`, com o cache da D2.
- **Cliente HTTP do teste de serviço**: Apache HttpClient 5 com prazo total, sem redirecionamento e sem retry.
- **`application.properties`**: `assistente.anthropic.url` e `assistente.docs.dir`.
- **`application-test.yml`**: as duas no loopback ou num temporário; `SemRedeTest` atualizado.
- **Tabelas**: `agente`, `servico` (inclusive `permite_rede_interna`, da migração 0016), `conversa`, `numero` e as
  tabelas de destino lidas pela consulta de conversas. Sem schema novo; nenhum número de migração reservado.
- **Testes**: `ca05_N_...`.

## Critérios de aceite

- **CA05.1 Status.**
  - Os contadores e `ultima_mensagem_em` batem com o banco.
  - `numeros.conectados` e `numeros.ativos` também batem.
  - O `perfil` está correto.
  - No PESSOAL, `evolution.estado` reflete a Evolution falsa (`open`/`connecting`/`close`). Falha, timeout,
    principal ausente ou instância do outro perfil dão `indisponivel`.
  - No ATENDIMENTO o estado vem `null`, sem chamada à Evolution.
  - Qualquer sessão alcança a rota, inclusive usuário sem permissões.
- **CA05.2 `outro_painel`.** `true` só com as duas variáveis presentes, segredo com pelo menos 32 bytes, diferente do
  `JWT_SECRET` e URL válida; cada violação dá `false`. Nenhum valor aparece na resposta nem no log.
- **CA05.3 Opções.**
  - `ferramentas` e `tipos_destino` por perfil, na ordem do Python.
  - `modelos` vem da Anthropic falsa no formato `{id, nome}`.
  - A segunda chamada dentro de 1 h usa o cache (1 pedido só).
  - Depois de 1 h pelo `Clock`, busca de novo.
  - Falha, timeout de 10 s ou lista vazia devolvem `MODELOS_RESERVA` e não ficam em cache.
  - A chave vai no cabeçalho e não aparece em log.
- **CA05.4 Docs.**
  - Guia do perfil em `text/markdown; charset=utf-8`, com o BOM tirado.
  - Arquivo ausente dá 404, não UTF-8 dá 422 e diretório no lugar do arquivo dá 409, com os textos exatos.
  - `/api/docs/integracao`: no PESSOAL, 404 `Not Found` sem sessão e com sessão; no ATENDIMENTO, exige
    `atendimento_integracao` ver.
- **CA05.5 Agentes: CRUD.** Criar dá 201 e listar, ver, editar e excluir (204) respondem com o formato do Python. Valem
  as regras do `AgenteIn` (strip, limites, padrões, ferramenta desconhecida 422 com a mensagem do `repr`, duplicadas
  removidas), o 404 e o 409 de nome.
- **CA05.6 Agentes: destino.** Desativar ou excluir um agente que é destino de conversa dá 409 com a lista no `repr`;
  depois de mudar o destino, passa.
- **CA05.7 Agentes: duplicar.** `(cópia)`, `(cópia 2)`, ... e o corte da base em 100 caracteres, como o Python. A cópia
  mantém prompt, modelo e ferramentas.
- **CA05.8 Agentes: conversas.**
  - `GET /api/agentes/{id}/conversas` exige `conversas` ver: com só `agentes` ver, dá 403 `conversas`.
  - Devolve as conversas cujo destino é o agente, no formato e na ordem do Python.
  - Agente inexistente responde como o Python.
- **CA05.9 Serviços: CRUD.**
  - Formato do Python e regras do `ServicoIn`, inclusive cada mensagem de `validar_headers`: nome de cabeçalho
    inválido, cabeçalho controlado pelo cliente, duplicado sem diferenciar caixa, valor não ASCII ou com caractere de
    controle, e o strip.
  - 404 e os dois 409.
  - Os valores dos cabeçalhos saem mascarados para quem tem `servicos` ver.
- **CA05.10 Serviços: `permite_rede_interna`.**
  - Só o dono liga.
  - O usuário com `editar` que manda o campo não altera.
  - O usuário que troca a URL zera o campo.
  - Os bools saem como no Python.
- **CA05.11 Rede segura.**
  - Cada faixa interna é recusada com `Endereço da rede interna bloqueado. Peça ao administrador para liberar neste
    serviço`. As faixas são loopback v4/v6, privados, link-local, CGNAT, NAT64, 6to4, site-local, IPv4 mapeado e IP
    literal ou nome que resolve para elas.
  - Nome não resolvido dá `O endereço do serviço não foi encontrado`.
  - URL inválida dá `Endereço do serviço inválido`.
  - O timeout de DNS é de 5 s.
  - Um nome que resolve para um IP público e um privado é recusado.
  - Com `permite_rede_interna=1`, a URL é aceita.
- **CA05.12 Testar serviço.** Os dois testes (com e sem salvar) seguem estas regras:
  - mandam o ping do Python com os cabeçalhos do serviço;
  - aceitam serviço inativo;
  - devolvem `{ok, status, tempo_ms, corpo, erro}`;
  - um 3xx não é seguido e volta como `ok: false` com o status;
  - o corpo vem truncado em 4000 caracteres;
  - o servidor que trava passa do prazo total de 10 s e dá o nome de exceção do Python (D6);
  - conexão recusada dá `ConnectError`;
  - a recusa da rede segura vem em `erro` sem nenhum pedido sair;
  - o `nome` do teste sem salvar vai até 120 caracteres;
  - o teste não grava nada em `servico`.
- **CA05.13 Permissões e auditoria.**
  - Cada rota nova segue o catálogo: livre, `ver` ou `editar` e só do dono no ATENDIMENTO, com o 403 `agentes` ou
    `servicos`.
  - As escritas (inclusive os dois `testar`) gravam a auditoria como o Python, com o status real e o alvo.
  - As leituras não gravam.
- **CA05.14 Herdados** (D10). Os itens abaixo valem para as rotas novas com corpo:
  - 413 acima de 1 MiB;
  - 400 para UTF-8 inválido antes do token;
  - 422 no formato do pydantic;
  - `{id}` fora da faixa dá 422.
- **CA05.15 Contrato.** Parâmetros, corpos e status das rotas novas iguais a `docs/contrato/openapi-python-*.json`. O
  `validar` do catálogo continua aceitando a subida.

## Testes exigidos

- **Integração por MockMvc** (`TesteBase`/`BaseDeSessao`), com SQLite temporário e `Clock` fixo, para CA05.1 a CA05.14:
  - Evolution falsa e Anthropic falsa no loopback (servidor HTTP no próprio processo);
  - servidor falso para o teste de serviço (3xx, corpo grande, silêncio, conexão recusada).
- **Unitários**:
  - `RedeSegura` com resolvedor por tabela (todas as faixas; nunca DNS real);
  - `validar_headers`;
  - `repr` do Python;
  - nome da cópia;
  - tabela de nomes de exceção.
- **CA05.15** lendo o OpenAPI.
- **Portados de `C:\Git\Assistente\tests\painel\`**, os que cabem no recorte (a medição conta):
  - `test_spec41_rede_segura.py` (46);
  - `test_spec40_servico_testar.py` (24);
  - `test_api_docs.py` (34) e `test_spec11_docs.py` (23);
  - `test_spec33_status.py` (3);
  - os de agentes, serviços, opções e status de `test_api.py`, `test_painel_api.py` e `test_volta6.py`;
  - `outro_painel` de `test_spec09_passe.py`;
  - `tests/atendimento/test_spec17_integracao.py` (só o `/api/docs/integracao`).
- **Dado sintético**: agentes `Agente Teste`, URLs `https://servico.exemplo.test/...`, IPs de documentação
  (`203.0.113.x`, `2001:db8::`), `.md` sintéticos, chaves de teste.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde.
- `scripts/paridade/paridade_painel.py` nos dois perfis, com Python e Java no mesmo SQLite sintético, deve dar
  `TOTAL DIFERENÇAS: 0`.
  - Normaliza só `tempo_ms`, horários e ids gerados.
  - Os `.md` sintéticos ficam num diretório de docs temporário.
  - A Anthropic falsa e o servidor falso de serviço ficam no loopback.
  - Nenhuma chamada à Evolution real nem à Anthropic real.
- `docs/poc-medicao.md` com a seção da fatia 05 e o fator observado contra o ~0,6×.
