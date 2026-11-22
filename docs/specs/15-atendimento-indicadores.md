# 15 — ATENDIMENTO: indicadores (com `.csv`), sugestões e custos do número

## Objetivo

Portar para Java a visão do gestor do ATENDIMENTO: os indicadores do período (`modulos/atendimento/indicadores.py`), a
lista "sem resposta agora", o CSV para o Excel, as sugestões do modo sombra (lista, resumo e avaliação) e o gasto da IA
por número. Com isso o painel do ATENDIMENTO passa a ter, servidos pelo Java, a Visão geral, a página de Sugestões e o
bloco de custos da configuração, com o mesmo texto de resposta do Python byte a byte. Nenhuma rota fala com a Evolution,
com a empresa ou com a Anthropic: todas só leem o banco, e a avaliação só grava duas colunas de `atendimento_pedido`.

Os caminhos citados sem pasta estão em `C:\Git\Assistente\modulos\atendimento\`. `rotas.py` sem pasta é o
`modulos/atendimento/rotas.py`, e `rotas.py` do núcleo é `C:\Git\Assistente\rotas.py`.

## Decisões

- **D1. Recorte** (recomendação, regra de autonomia, 2026-11-20). Entram:
  - `indicadores.py` inteiro (`:1-754`): período, `Calculo`, saúde, sombra, `contar_transferencias`, sem resposta agora
    e CSV;
  - de `rotas.py`:
    - `GET /numeros/{numero_id}/custos` (`:571-586`);
    - o bloco do modo sombra (`:638-810`): `Acao`, `Avaliacao`, `LIMITE_NOTA`, `SELECT_SUGESTAO`,
      `_texto_do_cliente`, `_sugestao_saida`, `GET /sugestoes`, `_desde`, `GET /sugestoes/resumo`, `_transferencias`,
      `Nota`, `AvaliacaoIn` e `POST /sugestoes/{pedido_id}/avaliacao`;
    - os indicadores (`:813-857`): `DataPeriodo`, `_periodo` e as três rotas.

  Somam **~759 linhas de Python** sem docstring nem comentário (575 de `indicadores.py`, 12 de custos, 141 de sombra e
  31 das rotas). O roteiro previa ~650 sem contar o bloco de custos nem as docstrings longas do cálculo.
- **D2. O que foi movido** (conferido função por função):
  - **Para a 15, vindo da 14:** as três rotas de sugestões e a avaliação. O fora do escopo da 12b punha "as sugestões,
    os pedidos, a avaliação" na 14, mas o roteiro põe "indicadores e sugestões" na 15, e os testes que a 12b separou
    para cá (`test_spec05_endpoint_sombra.py`, 8; `test_qa_spec05_sombra.py`, 8) são justamente os das sugestões.
  - **`GET /numeros/{numero_id}/custos` fica na 15**, a pedido, e a 14 não o porta. Ela é um relatório de `uso` do mesmo
    tipo dos da spec 06 (`total()`, real no `repr`), embora esteja no catálogo como `atendimento_config` ver
    (`permissoes.py:140-144`). A 12b contava os 4 testes de custos de `test_spec12_nuvem.py` entre os 19 da 14; eles
    passam para cá. **Conferir com a 14 antes da fase vermelha**: se ela já tiver portado a rota, a 15 a tira e os
    CA15.19 viram só regressão.
  - **Ficam na 14:** `GET /numeros/resumo` (o `sugestoes_sem_avaliacao`, `rotas.py:531-559`), `/aguardando`, `/modos`
    e `/comandos`. `test_spec38_resumo.py` não tem nada da 15: as citações de "sugestões" e `atendimento_indicadores`
    ali são do resumo dos números.
  - **Para a 16:** o envelope do envio em massa de `test_ca25_12_v2...` (`test_qa_spec25_envio.py`); aqui só a parte
    que confere `indicadores._previa`.
  - **Nada sai por efeito externo:** nenhuma rota do recorte envia no WhatsApp, chama LLM, empresa ou Central.
- **D3. Peças reaproveitadas, sem duplicar regra:**
  - da 12a: `HorarioComercial.verificador` (`horario.py:109-138`, com o WARNING de horário ou fuso inválido),
    `Modos.real` (`modos.py:9-13`), `Transferencias.AUTOMATICAS` e `EVENTO_REALERTA` (`transferencia.py:31-41`, `:257`)
    e `EscolhaDoProvedor` (`provedor.PROVEDOR`);
  - da 12b: `tipo_e_texto` (`pedido.py:47-56`, com o `NAO_TRANSCRITO` da 12a) e a marca `ENVIANDO`
    (`agendador.py:52`);
  - da 06: `ExibicaoDeMensagem` (`para_exibicao` e `MARCADORES`), `JsonDoPythonLido` e `ReprDeFloat`;
  - da 03: `Jids.telefoneDoJid` (`canal.telefone_do_jid`);
  - da 14 (ou da 02, o que existir): o `_numero`/`achar` com 404 `Número não encontrado` (`rotas.py:344-345`, `rotas.py`
    do núcleo `:1066-1068`);
  - de `nucleo/`: `Pydantic`, `Permissoes`, `AuditoriaDeEscritas`, `SoNoAtendimento` ou `@NoPerfilAtendimento` (o que
    a 14 usar) e `Clock`.
- **D4. Fuso e datas pelo `Clock`.** "Hora local do processo" é a zona do `Clock` injetado (`Clock.getZone()`): em
  produção é a do `Clock.systemDefaultZone()`, e nos testes é a do `RelogioDeTeste` (America/Sao_Paulo).
  - `db.agora()` é a hora local do `Clock` em segundos, sem fuso (`RepositorioDeNumeros.agora`). `hoje()` é a data dela
    (`indicadores.py:69-70`), e o "hoje" dos custos também (`rotas.py:578`).
  - `naive.astimezone()` (`indicadores.py:392`) é `ZonedDateTime.ofLocal(ldt, zonaDoClock, null)`. No buraco do horário
    de verão, o JDK adianta pela duração do buraco; na sobreposição, fica com o deslocamento anterior. Os dois dão o
    mesmo instante que o `fold=0` do Python. Depois, o `verificador` converte para o fuso do número.
  - `aware.astimezone().replace(tzinfo=None)` do `_desde` (`rotas.py:745`) converte para a zona do `Clock` e tira o
    fuso. O `_momento` (`indicadores.py:99-107`) só **tira** o fuso, sem converter, como o Python.
  - `mapa_hora` usa `weekday()` (segunda = 0) e `hour` da hora gravada, sem conversão.
- **D5. Leitor ISO do Python** (`nucleo/IsoDoPython`), um porte fiel do `date.fromisoformat` e do
  `datetime.fromisoformat` do Python 3.13. Os casos abaixo foram conferidos no `.venv` do repo Python:
  - **data**: aceita `AAAA-MM-DD`, `AAAAMMDD`, `AAAA-Www-D`, `AAAAWwwD` e `AAAA-Www`; recusa `2026-285`, `2026-10`,
    `+2026-10-12`, espaço na ponta, ano 0, `2026-02-30`, `2026-W00-1`, `2026-W01-8`, dígitos não ASCII (`٢٠٢٦-١٠-١٢`) e
    `2026-10-12T00:00`;
  - **data e hora**: a data em qualquer forma acima, seguida de qualquer caractere separador (`T`, espaço, `x`...) e da
    hora `HH`, `HH:MM`, `HHMM`, `HH:MM:SS` ou com fração por `.` ou `,` (mais de 6 dígitos são cortados em 6);
  - fuso `Z`, `±HH`, `±HHMM`, `±HH:MM` e `±HH:MM:SS[.ffffff]`;
  - `24:00:00` é recusado (no 3.13).

  O leitor serve a `_data` do período, ao `_desde` das sugestões e ao `_momento`. O `date.fromisoformat` do
  `AuditoriaController` (spec 04) passa a usá-lo, sem mudar o comportamento. O `logs/Instantes` fica como está.
  `strip()` é o do Python (`PythonTexto.strip`), não o `String.strip` do Java.
- **D6. Aritmética igual à do Python** (garantia 1), com a mesma ordem de operações em `double`:
  - `percentil` (`indicadores.py:113-121`): `posicao = (n - 1) * p`, `baixo = (int) posicao`, `alto = min(baixo + 1, n
    - 1)`, `o[baixo] + (o[alto] - o[baixo]) * (posicao - baixo)`;
  - `median`: o do meio, ou `(a + b) / 2`;
  - `round(x, n)` vira `new BigDecimal(x).setScale(n, HALF_EVEN).doubleValue()`, que é o arredondamento correto do
    valor binário exato, como o CPython: `round(0.25, 1) = 0.2` e `round(0.35, 1) = 0.3`;
  - `round(x)` sem casas é inteiro meio-par (`Math.rint`): `2500.5` dá `2500` e `2501.5` dá `2502`. Vale para
    `duracao_ms` e para o `duracao_media_ms` do resumo (`rotas.py:776`);
  - `taxa` e `taxa_boa` com `round(..., 4)`;
  - os inteiros do SQLite (`count`, `duracao_ms` gravado como INTEGER) continuam inteiros na resposta, e o `total()`
    continua real (`0.0`).

  Uma peça só (`nucleo/ArredondamentoDoPython` ou dentro de `ReprDeFloat`) faz isso, com teste unitário.
- **D7. Texto cru da resposta** (garantia 1).
  - As chaves saem na ordem do Python, por records ou `LinkedHashMap` montados na ordem do dicionário.
  - O `por_codigo` e o `por_motivo` de `descartadas` saem na ordem do `Counter.most_common()`: contagem decrescente
    e, no empate, a ordem da primeira aparição nos pedidos (`ORDER BY p.id`).
  - Reais pelo `ReprDeFloat`: `40.0`, `0.25`, `1e+16`.
  - Os caracteres de controle sem escape curto saem em hexa minúsculo (`\u001f`), como o `json.dumps`. O Jackson 3
    escreve maiúsculo por padrão, e a 15 desliga o `JsonWriteFeature.WRITE_HEX_UPPER_CASE` no mapper das respostas. A
    suíte confirma que nenhuma rota das specs anteriores muda: só caracteres de controle `\u000b`-`\u001f` mudam de
    caixa.
  - `mensagens` (`mensagens_json`) é lido pelo `JsonDoPythonLido` e reescrito com os mesmos valores. Um `NaN`/`Infinity`
    lá dentro dá 500, porque o `JSONResponse` do Starlette usa `allow_nan=False`.
- **D8. CSV byte a byte** (`indicadores.py:700-753`, `rotas.py:846-857`).
  - **Corpo**: `EF BB BF`, a linha de colunas e uma linha por dia e por número, com `;` entre as células e `\r\n` no fim
    de **cada** linha, inclusive a última. Tudo em UTF-8.
  - **Células** (`celula_csv`):
    - `null` dá vazio;
    - real dá `BigDecimal` exato com uma casa, meio-par, e `.` trocado por `,`, nunca em notação científica
      (`1209600,0`, `10000000000000000,0`);
    - inteiro sai como inteiro;
    - texto que começa por `=`, `+`, `-`, `@`, `\t` ou `\r` ganha `'` na frente. **Depois**, se tiver `;`, `"`, `\n`
      ou `\r`, vai entre aspas, com `"` dobrado.
  - **Linhas**: para cada dia do período, todos os números de `_numeros` (`ORDER BY n.id`, inclusive inativos e sem
    config) filtrados por `numero_id`, com a `Celula` vazia quando não há dado. Nenhum telefone nem jid; o número vai
    pelo apelido.
  - **Cabeçalhos**:
    - `Content-Disposition: attachment; filename="indicadores-AAAA-MM-DD-a-AAAA-MM-DD.csv"`, exato;
    - `Content-Type`: o Python manda `text/csv; charset=utf-8`. O Java manda o mesmo texto se o Tomcat deixar. Se o
      Tomcat reescrever para `text/csv;charset=utf-8`, a divergência é aceita e registrada, e a paridade compara o tipo
      e o charset normalizados (sem espaço, sem caixa).
- **D9. Ordem das validações igual à do FastAPI.**
  1. No PESSOAL, as rotas não existem: 404 `{"detail": "Not Found"}`, com ou sem token (`main.py:226`).
  2. Corpo antes do token, teto de 1 MiB, UTF-8 inválido dá 400 e JSON inválido dá 422 (herdado das specs 02-06).
  3. Token 401 e permissão 403.
  4. O 422 do pydantic, com caminho, query e corpo numa lista só:
     - `Id` fora de 1..2^63-1 dá `int_parsing`/`greater_than_equal`/`less_than_equal`;
     - `limite` de 1 a 200;
     - `desde`/`ate` acima de 40 caracteres dá `string_too_long` `String should have at most 40 characters`;
     - `acao`/`avaliacao` fora do `Literal` dá `literal_error`, com `Input should be 'responder', 'nao_responder' or
       'transferir'` e `Input should be 'boa', 'aceitavel' or 'ruim'`;
     - os bools (`so_saude`, `sem_avaliacao`, `com_erro`) seguem o parser lax;
     - corpo com campo a mais dá `extra_forbidden`.
  5. O handler:
     - nos indicadores, o período (422 com texto) vem antes do 404 do número;
     - nas sugestões, o `_desde` (422 com texto) vem depois dos filtros que o pydantic já validou;
     - na avaliação, o `UPDATE` vem antes do 404.

  O `Pydantic` ganha o texto de consulta com `max_length` e o `Literal` de consulta, se ainda não tiver.
- **D10. 500 onde o Python dá 500** (garantia 1).
  - O FastAPI responde `500` `Internal Server Error` em `text/plain; charset=utf-8` quando uma exceção escapa. Nos
    casos abaixo, o Java devolve o mesmo, por conferência explícita antes do cálculo e não por exceção solta:
    - **datas fora de `date`**:
      - padrão com `ate` antes de `0001-01-07`;
      - período anterior que começaria antes de `0001-01-01`;
      - `ate + 30 dias` depois de `9999-12-31`, nos indicadores e no CSV;
      - `ate = 9999-12-31` no `so_saude`;
      - `desde` com fuso que sai do intervalo ao converter;
    - **`dados_json` de uma transferência de origem `sistema`** que não é JSON, que não é objeto, ou cujo `motivo`
      é lista ou objeto (não hashável) (`indicadores.py:260`), nos indicadores, no CSV e no resumo das sugestões;
    - **`mensagens_json`** ilegível ou com `NaN` numa sugestão.
  - O `motivo` que é texto fora de `AUTOMATICAS`, número ou `null` vira `sistema`, sem erro.
  - Surrogate solto vindo do banco não acontece: o SQLite gravado pelo Python não guarda surrogate solto. Fica fora do
    escopo.
- **D11. Consultas literais.**
  - O SQL de `indicadores.py:179-250`, `:544-566`, `:599-613`, `:639-685` e `rotas.py:580-584`, `:644-648`, `:663-669`,
    `:732`, `:760-774` e `:803-806` é portado igual, com os mesmos `JOIN`, `coalesce`, `count(*) FILTER`, `total()`,
    `avg()` e comparações de **texto** das datas.
    - Uma data gravada com espaço (`2026-10-12 09:00:00`) fica fora do `>= '2026-10-12T00:00:00'`, como no Python.
  - As SQLite dos dois lados (3.50.4 no Python, 3.54.1 no `sqlite-jdbc`) usam a mesma soma compensada do
    `sum`/`total`, então os reais batem.
  - O cálculo em memória segue a ordem do Python, porque ela muda o resultado:
    - `next(...)` pega o primeiro **por id**, não o mais cedo;
    - `dela[-1]` é o último pedido por id;
    - o `encerrada` olha os eventos seguintes, em qualquer hora;
    - a ordenação final do sem resposta é pelo **texto** cru de `desde` (por ponto de código), e depois por
      `conversa_id`;
    - `min(candidatos, key=_momento)` fica com o primeiro no empate.
  - Sem transação de leitura, como o Python.
- **D12. Isolamento** (garantia 3).
  - **Indicadores**: toda leitura junta `conversa c` e filtra por `c.numero_id` quando há filtro.
    `_anterior_ao_periodo` e as consultas do sem resposta são por `conversa_id`.
  - **Sugestões**: `mensagens_cliente` lê só a `conversa_id` do pedido, entre `novas_a_partir_de_id` (ou
    `ultima_msg_cliente_id`, se for nulo ou 0) e `ultima_msg_cliente_id`.
  - **Custos**: somam `uso` só das conversas com `c.numero_id` igual. O uso sem conversa (apagada) fica fora.
  - **Nada filtra só por `jid`.** A avaliação acha o pedido pelo `p.id` com `modo = 'sombra' AND concluido_em IS NOT
    NULL`, como o Python.
- **D13. Permissões** (catálogo já portado na spec 04, `CatalogoDePermissoes`):
  - `atendimento_indicadores` ver para as três rotas de indicadores (`permissoes.py:100-104`);
  - `atendimento_sombra` ver para `GET /sugestoes` e `/sugestoes/resumo`, e editar para a avaliação
    (`:134-139`);
  - `atendimento_config` ver para `GET /numeros/{numero_id}/custos` (`:140-144`).

  O 403 é `{"detail": "<função>"}`, e o dono passa em tudo. As leituras não gravam auditoria. A avaliação grava pelo
  `AuditoriaDeEscritas`, com o status real (inclusive 404 e 422) e alvo `{"pedido_id": n}`.
- **D14. Segredos e logs** (garantia 5). Nenhuma rota lê segredo. As colunas `erro`, `motivo` e `mensagem_cliente`
  vêm gravadas pela 12b e pela 13, que já tiram o segredo; a 15 só as devolve. Nenhum conteúdo de mensagem vai para log.
  O WARNING do horário inválido é o da 12a, sem conteúdo.
- **D15. Testes portados com troca de preparo** (D15 da 12a).
  - O `atend` do Python, com relógio na sexta 16/10/2026 14:30, vira a `BaseDoAtendimento` com `RelogioDeTeste` em
    America/Sao_Paulo.
  - `fuso_local()` vira `Etc/GMT+3`.
  - Os ajudantes `conv`, `msg`, `ped`, `evento` e `config` semeiam direto no banco.
  - Os fixtures que rodam o agendador (`_pedido_concluido`, `_um_pedido`, `ligar_sombra`) usam a `EmpresaDeTeste` e o
    agendador da 12b.
  - Nos testes misturados, só a verificação das rotas do recorte é portada.
- **D16. Paridade** em `scripts/paridade/paridade_indicadores.py`, nas portas 19500-19599, comparando **o texto cru**
  de todo corpo (pendência da spec 06) e o CSV byte a byte (Verificação ponta a ponta).

## Escopo

- **Período** (`indicadores.py:60-96`, `rotas.py:815-822`).
  - `desde`/`ate` são opcionais, com até 40 caracteres. Vazio ou só espaços vale como ausente.
  - Sem `ate`: hoje, ou `max(hoje, desde)` se houver `desde`. Sem `desde`: `ate - 6` dias.
  - `desde > ate` e mais de 90 dias dão 422.
  - O anterior tem o mesmo tamanho e termina na véspera de `desde`.
  - Os limites do SQL vão de `desde T00:00:00` (inclusive) ao dia seguinte a `ate` `T00:00:00` (exclusive). As
    respostas e o fim das transferências contam até `ate + 30` dias (`HORIZONTE_RESPOSTA_DIAS`).
- **`GET /api/atendimento/indicadores`** (`indicadores.py:569-589`). Devolve as chaves nesta ordem:
  - `periodo {desde, ate, dias}`, `numero_id` e `numeros` (todos os números, mesmo com filtro, `{numero_id, apelido}`);
  - `volume {conversas_atendidas, contatos_novos, mensagens_recebidas}` e `ia {ligada, conversas, resolvidas, taxa}`;
  - `tempos`, com:
    - `rodadas`, `respondidas_ia`, `respondidas_colaborador` e `sem_resposta`;
    - `primeira_resposta`, `primeira_resposta_ia`, `primeira_resposta_colaborador` e `espera_transferencia`, cada um
      `{mediana_s, p90_s, amostras}`;
  - `transferencias {total, por_motivo [{motivo, rotulo, total}], sem_resposta, com_realerta}`;
  - `fora_do_horario {rodadas, respondidas}`;
  - `por_numero`, `por_dia` e `mapa_hora` (7×24);
  - `saude`, com:
    - `numeros {conectados, ativos, lista [{numero_id, apelido, status, status_em, modo, papel}]}`;
    - `pedidos`;
    - `falhas {total, por_codigo}`;
    - `duracao_ms {mediana, p90, amostras}`;
    - `descartadas {total, por_motivo}`;
  - `sombra {avaliadas, boa, taxa_boa}`;
  - `anterior {desde, ate, volume, ia, tempos, transferencias, fora_do_horario}`;
  - `sem_resposta_min: 15`.

  `so_saude=true` devolve só `{saude, sombra}`, com o mesmo período validado (`:592-596`). O cálculo é o de
  `Calculo` (`:271-512`) e as definições são as da docstring (`:9-18`).
- **`GET /api/atendimento/indicadores/sem-resposta`** (`:630-697`).
  - Parâmetros: `numero_id` e `limite` (1 a 200, padrão 50).
  - Devolve `{total, sem_resposta_min, conversas[:limite]}`, e cada item traz `{conversa_id, numero_id, numero_apelido,
    nome, estado, desde, ultima_em, ultima_mensagem}`.
  - A prévia (`_previa`, `:619-627`) junta os espaços pelo `split()` do Python, põe o marcador da mídia na frente e
    corta em 100 pontos de código (99, `rstrip`, e `…`).
- **`GET /api/atendimento/indicadores.csv`** (D8): as 15 colunas de `COLUNAS_CSV` (`:702-707`).
- **`GET /api/atendimento/sugestoes`** (`rotas.py:697-733`).
  - Filtros: `numero_id`, `acao`, `avaliacao`, `sem_avaliacao`, `com_erro`, `desde` e `antes_de`; `limite` de 1 a 200,
    padrão 50.
  - Traz só os pedidos `sombra` concluídos, em `p.id DESC`.
  - Cada item tem o formato de `_sugestao_saida` (`:657-694`, 21 chaves na ordem do Python).
    - `telefone` é `telefone_do_jid(jid)` ou, se não houver, o jid.
    - `mensagens` é `[]` sem `mensagens_json`.
    - `mensagens_cliente` usa `_texto_do_cliente`, ou `[]` se a retenção apagou as mensagens.
- **`GET /api/atendimento/sugestoes/resumo`** (`:749-787`).
  - Devolve `{total, responder, nao_responder, transferir, falhas, avaliadas, boa, aceitavel, ruim, duracao_media_ms,
    transferencias {empresa, limite_hora, erro_ia, muitos_turnos}}`.
  - As transferências vêm de `contar_transferencias` (`indicadores.py:599-613`), desde o `desde`, sobre todos os
    eventos.
- **`POST /api/atendimento/sugestoes/{pedido_id}/avaliacao`** (`:790-810`).
  - Corpo: `AvaliacaoIn {avaliacao: Literal, nota: str | None}`, com `extra="forbid"`. A nota passa pelo strip do
    pydantic (o `Pydantic.strip`: `U+0085` sai e `U+001C` fica) e tem no máximo 1000 pontos de código.
  - Grava `avaliacao` e `nota or None`, e devolve a sugestão.
- **`GET /api/atendimento/numeros/{numero_id}/custos`** (`:571-586`). Devolve `{provedor, hoje, ultimos_30_dias,
  desde}`: `total()` de hoje e dos últimos 30 dias, hoje incluído, com `desde` = hoje - 29 dias.
- **`scripts/paridade/paridade_indicadores.py`** (D16).
- **`docs/poc-medicao.md`**: seção "Fatia 15: indicadores, CSV e sugestões (AAAA-MM-DD)", no formato da fatia 06, com:
  - a suíte (execuções, falhas e tempo);
  - a paridade (passos e `TOTAL DIFERENÇAS`, com o CSV byte a byte);
  - o tamanho (linhas de produção contra ~759 do Python e o fator);
  - os achados de QA, revisor e implementador, mais o que o `Content-Type` do Tomcat fez (D8);
  - a lista final dos 9 testes misturados;
  - a tabela de relógio e tokens por etapa (spec, vermelho, verde e paridade, revisor e correções, total) e a
    calibração por linha de Python.

  O fator esperado é perto de 1× no cálculo e no CSV, por causa da aritmética byte a byte (D6, D8), e perto de 0,6× nas
  sugestões.
- **`docs/pendencias.md`**: as decisões abaixo, mais as que a entrega achar.

## Fora do escopo

- As rotas da 14: `/numeros/resumo` (inclusive `sugestoes_sem_avaliacao`), `/aguardando`, `/modos`, `/comandos`, a
  config e os grupos. O resto do painel do ATENDIMENTO.
- Gravar pedido, sugestão, `uso` ou evento: isso é da 12b e da 13. Aqui só se lê, fora a avaliação.
- O envio em massa (spec 16), mesmo o envelope que usa a prévia. A assistente técnica (17).
- Gravar ou validar horário e fuso (12a e 14). Aqui só a leitura pelo `verificador`.
- Mudança de schema, mudança no repo Python, tela do painel e afrouxar o firewall do Spring.
- Surrogate solto vindo do banco (D10) e o `Instantes` dos logs (D5).

## Arquivos e interfaces

- **`atendimento/indicadores/`** (todo bean com `@NoPerfilAtendimento`):
  - `IndicadoresController`, com `GET /api/atendimento/indicadores`, `/indicadores/sem-resposta` e `/indicadores.csv`.
    O `.csv` é um mapeamento explícito: o Spring Boot 4 não casa sufixo;
  - `PeriodoDosIndicadores`: `periodo`, `anterior`, `limites` e `PeriodoInvalido`, mais a conferência dos extremos
    (D10);
  - `CalculoDosIndicadores`, com `Celula`: as leituras de `:179-250` e as saídas `totais`, `porDia`, `porNumero` e
    `saude`;
  - `Estatistica`: `percentil`, `mediana`, `tempos` e `temposMs` (D6);
  - `SaudeESombra`: `_saude`, `_numeros` e `sombra`;
  - `ContagemDeTransferencias`: `grupoDaTransferencia`, `contarTransferencias`, `ROTULOS` e `ESPERAM_ATENDENTE`;
  - `SemRespostaAgora`, com `_previa`;
  - `CsvDosIndicadores`: `COLUNAS`, `celula` e `csv` em `byte[]`.
- **`atendimento/sugestoes/`**: `SugestoesController` (as três rotas), `SaidaDaSugestao`, `ModelosDeSugestao`
  (`AvaliacaoIn`) e `DesdeDaSugestao` (`_desde`).
- **`atendimento/CustosDoNumeroController`**: `GET /api/atendimento/numeros/{numero_id}/custos`.
- **`nucleo/`**:
  - `IsoDoPython` (D5);
  - o arredondamento do Python (D6);
  - o `Pydantic` ganha o texto de consulta com `max_length` e o `Literal` de consulta (D9);
  - o mapper das respostas passa a ter `WRITE_HEX_UPPER_CASE` desligado (D7);
  - o `AuditoriaController` passa a usar o `IsoDoPython.data`.
- **Constantes** (iguais às do Python, conferidas por teste): `SEM_RESPOSTA_MIN = 15`, `PERIODO_MAX_DIAS = 90`,
  `PERIODO_PADRAO_DIAS = 7`, `HORIZONTE_RESPOSTA_DIAS = 30`, `LIMITE_PREVIA = 100`, `LIMITE_NOTA = 1000` e
  `DIAS_DE_CUSTO = 30`.
- **Tabelas**:
  - lidas: `conversa`, `mensagem`, `numero`, `atendimento_conversa`, `atendimento_evento`, `atendimento_pedido`,
    `atendimento_config`, `bloqueio_contato` e `uso`;
  - escritas: `atendimento_pedido.avaliacao` e `.avaliacao_nota`, mais `painel_auditoria`.

  Sem DDL nem número de migração (garantia 2).
- **Nenhuma configuração nova** e nenhuma URL externa: o `SemRedeTest` não muda.
- **Testes**: `ca15_N_...`, com `// port: <arquivo>::<função>` nos portados.

## Critérios de aceite

Os textos e status citados estão em `C:\Git\Assistente\modulos\atendimento\`, salvo indicação.

- **CA15.1 Período e validação** (`indicadores.py:60-85`, `rotas.py:815-835`).
  - **Período padrão.** Com relógio em 16/10/2026 14:30, sem parâmetros, dá `periodo = {"desde": "2026-10-10", "ate":
    "2026-10-16", "dias": 7}` e anterior de `2026-10-03` a `2026-10-09`.
    - Só `desde=2026-10-20` (futuro) dá 20 a 20.
    - Só `ate=2026-10-16` dá 10 a 16.
    - `desde=" 2026-10-12 "` vale `2026-10-12`. `desde=""` e `desde="   "` valem como ausentes.
    - `20261012` e `2026-W42-1` valem `2026-10-12`.
  - **422** com `{"detail": "<texto>"}`, nos indicadores, no CSV e com `so_saude=true`:
    - `desde deve ser uma data AAAA-MM-DD` (`:66`), para `2026-13-01`, `2026-02-30`, `16/10/2026`,
      `2026-10-16T00:00:00`, `2026-10-16; DROP TABLE mensagem`, `\x00` e `٢٠٢٦-١٠-١٦`. Se o firewall estrito barrar o
      `%00` da query com 400, a divergência é registrada como a D11 da spec 06, sem afrouxar o firewall;
    - `ate deve ser uma data AAAA-MM-DD`, para `amanhã`. Com os dois inválidos, a mensagem é a do `desde`;
    - `desde deve ser igual ou anterior a ate` (`:82`), para 17 a 16;
    - `o período tem no máximo 90 dias` (`:84`), para `2026-07-18` a `2026-10-16` (91). Com `2026-07-19`, 90 dias
      passam.
  - **422 do pydantic** (D9):
    - 41 caracteres em `desde` dão `{"detail": [{"loc": ["query", "desde"], "msg": "String should have at most 40
      characters", "type": "string_too_long"}]}`;
    - `numero_id` `0`, `abc` e `1.5` dão 422 `greater_than_equal` ou `int_parsing`;
    - `so_saude=talvez` dá `bool_parsing`.
  - **404**: período válido com `numero_id=999999` dá `{"detail": "Número não encontrado"}` (`rotas.py:344-345`,
    `rotas.py` do núcleo `:1068`), nas três rotas. Com o período inválido, dá o 422 do período.
  - **500** `Internal Server Error` (D10) para `ate=0001-01-03` sem `desde`, `desde=0001-01-01&ate=0001-01-01` (o
    anterior estoura) e `desde=9999-12-31&ate=9999-12-31`. Com `so_saude=true`, `desde=9999-12-01&ate=9999-12-30` dá
    200 e `ate=9999-12-31` dá 500.
- **CA15.2 Período anterior** (`:88-91`). `16→16` dá `15→15`; `2026-03-01→31` dá `2026-01-29→2026-02-28`;
  `2026-07-19→2026-10-16` dá `2026-04-20→2026-07-18`. O anterior traz `volume`, `ia`, `tempos`, `transferencias` e
  `fora_do_horario`. Sem pedido real no anterior, dá `ia = {"ligada": false, "conversas": 0, "resolvidas": 0, "taxa":
  null}`.
- **CA15.3 Cenário calculado à mão** (o `montar_cenario` de `test_spec14_indicadores.py`, período 12 a 14/10, número
  A).
  - `volume = {4, 3, 7}`; `rodadas/ia/colab/sem = (5, 3, 1, 1)`.
  - Tempos:
    - `primeira_resposta = {40.0, 102.0, 4}`;
    - `primeira_resposta_ia = {20.0, 52.0, 3}`;
    - `primeira_resposta_colaborador = {120.0, 120.0, 1}`;
    - `espera_transferencia = {300.0, 300.0, 1}`.
  - IA e transferências:
    - `ia = {true, 4, 1, 0.25}`;
    - `transferencias.total = 1`, com `ia` = 1;
    - `fora_do_horario = {1, 0}`.
  - Por dia e mapa:
    - `por_dia` com os três dias da CA14.1 do Python;
    - `mapa_hora[0][9] = 2`, `[0][10] = 1`, `[1][11] = 2`, `[2][15] = 1`, `[2][16] = 1`, soma 7.
  - Por número:
    - `por_numero` do A como no Python;
    - o B com `conversas = 0` e tempos `{null, null, 0}`.
  - **Texto cru**: o corpo inteiro é igual ao do Python byte a byte, inclusive a ordem das chaves e `40.0` (não `40`
    nem `4.0E1`).
- **CA15.4 Mediana, p90 e arredondamento** (D6).
  - `tempos` de `[]`, `[7]`, `[10,20]`, `[1,2,3]`, `[4,1,3,2]` e `[0,0,0]` dá `(null,null)`, `(7.0,7.0)`,
    `(15.0,19.0)`, `(2.0,2.8)`, `(2.5,3.7)` e `(0.0,0.0)`.
  - `duracao_ms` de `[500,1000,2000,3000,5000]` dá `{2000, 4200, 5}`, inteiros.
  - `round` meio-par: `round(0.25, 1)` dá `0.2`; uma média de `2500.5` dá `2500`, e `2501.5` dá `2502`.
  - `taxa` de 1/3 dá `0.3333`.
- **CA15.5 Rodadas.**
  - **Contam:**
    - a rodada conta no dia em que começou, com a resposta do dia seguinte (1200 s);
    - no dia seguinte sozinho, a rodada que vinha de antes não conta, mas a mensagem do cliente conta;
    - a resposta depois de 30 dias do fim deixa a rodada sem resposta, e a de 24 dias vale.
  - **Saem das contas:**
    - a rodada sem resposta cujo último pedido real terminou em `nao_responder` sai de todas as contas;
    - o `nao_responder` de uma rodada antiga não tira a nova;
    - vale o **último** pedido real da rodada.
  - **Meia-noite:** `00:00:00` do primeiro dia e `23:59:59` do último estão dentro, `00:00:00` do dia seguinte está fora,
    e a resposta às `00:00:00` do dia seguinte vale (`{3.0, 4.6, 2}`, `mapa_hora[0][0]` e `[2][23]`).
- **CA15.6 IA ligada e resolvidas** (`:297-350`).
  - O número sem pedido real no período e com modo atual sem IA fica fora do denominador.
  - O modo atual real (`ia_primeiro`, `humano_primeiro`, `so_fora_do_horario`) conta hoje só se hoje está no período.
  - A conversa com mensagem do atendente ou passagem para `humano` não é resolvida.
  - A mudança de modo no meio do período segue o Python (`test_mudanca_de_modo_no_meio_do_periodo`).
- **CA15.7 Transferências** (`:256-264`, `:410-435`, `:466-476`).
  - `por_motivo` vem na ordem: `ia`, `limite_hora`, `erro_ia`, `muitos_turnos`, `sem_telefone`, `limite_custo`,
    `nao_associado`, `falha_cadastro`, `atendente`, `painel` e, depois, os extras em ordem alfabética (`sistema`).
  - Os rótulos são os de `ROTULOS_TRANSFERENCIA` (`:43-48`, `transferencia.py:31-41`).
  - A passagem para `silenciada` não conta.
  - A volta à IA antes da resposta do colaborador conta como transferência sem resposta, sem amostra de espera.
  - Realerta entre a transferência e a resposta conta `com_realerta`.
  - `atendente_mensagem` não é espera, e `transferencias_recebidas` exclui `atendente` e `painel`.
  - `motivo` fora de `AUTOMATICAS`, numérico ou `null` dá `sistema`. `dados_json` `"{quebrado"`, `"[]"` e
    `{"motivo": []}` dão 500 (D10).
- **CA15.8 Fora do horário** (`:392`, D4).
  - Com o número em `Asia/Tokyo` (seg-sex 09-18 de lá), 10:00 de Tóquio é dentro e 03:00 de Tóquio é fora, gravados na
    hora local do `Clock` (America/Sao_Paulo), e dá `fora_do_horario = {1, 1}`.
  - O mesmo caso com o `Clock` em `UTC` dá o mesmo resultado, porque a hora gravada muda junto.
  - `horario_json = {}` dá tudo fora.
  - `"{quebrado"` e o fuso `Marte/Olympus` não derrubam: dão fora e o WARNING da 12a.
- **CA15.9 Saúde e sombra** (`:515-566`).
  - `numeros.lista` tem só os ativos, com `modo`/`papel` do `coalesce`. O número sem linha de config é
    `desligado`/`atendimento`, e nada é escrito.
  - `conectados` conta `status = 'conectado'`.
  - `falhas.por_codigo` e `descartadas.por_motivo` vêm na ordem do `most_common` (D7). `enviando` não é descarte.
  - `sombra` conta só `sombra` concluído, pela hora do pedido, com `taxa_boa` `round(…, 4)` ou `null`.
  - `so_saude=true` dá exatamente `{saude, sombra}`, iguais aos do completo.
- **CA15.10 Datas malformadas no banco.** `criado_em`/`iniciado_em`/`aguardando_humano_desde` com `null`, `""`,
  `lixo`, `2026-10-12Tquebrado`, `2026-10-12 25:00:00` e `2026-10-1` são ignorados, sem 500, nas três rotas de
  indicadores. A hora com fuso (`2026-10-12T09:00:00+03:00`) conta como 09:00 local, sem converter (D4).
- **CA15.11 Viradas no fuso do `Clock`** (D4).
  - **Virada do dia.** Com o `Clock` em `2026-11-01T02:30:00Z` (31/10 23:30 em São Paulo), o padrão é 25 a 31/10, os
    custos têm `desde = "2026-10-02"`, e uma mensagem de `2026-10-31T23:30:00` conta no dia 31 e em `mapa_hora[5][23]`
    (sábado).
  - **Virada do mês e do ano.**
    - O período de `2026-12-29` a `2027-01-04` tem 7 dias e anterior de `2026-12-22` a `2026-12-28`.
    - O de `2028-02-28` a `2028-03-01` tem 3 dias (ano bissexto).
    - A rodada de `2026-10-31T23:50` respondida em `2026-11-01T00:10` conta em 31/10.
  - **Hoje do modo atual.** O "hoje" de `_dias_com_ia` é a data do `Clock`, não a do UTC: com o `Clock` em
    `2026-11-01T02:30Z`, o período só de 01/11 não conta a IA ligada hoje.
  - **`desde` das sugestões.** `2026-10-15T12:00:00Z` vira `2026-10-15T09:00:00` (São Paulo) e
    `2026-10-15T09:00:00-03:00` vira `2026-10-15T09:00:00`, que é inclusivo na borda.
  - **Horário de verão antigo.** Uma data de 2018 no buraco (`2018-11-04T00:30:00`) e na sobreposição
    (`2019-02-16T23:30:00`) dá o mesmo `fora_do_horario` que o Python.
- **CA15.12 Sem resposta agora** (`:630-697`), com o relógio às 14:30.
  - Entram, nesta ordem: `colaborador_sumiu`, `transferida`, `lista` e `vencido`, com `total = 4` e `sem_resposta_min =
    15`. Ficam fora `silenciada`, `bloqueada`, `pedido` em aberto, `responder_em` futuro, `recente` (10 min) e
    `respondida`.
  - `desde` é a primeira da rodada em aberto ou a transferência, a mais antiga das duas (o cliente que escreve depois da
    transferência não zera a espera).
  - O `nao_responder` do último pedido real que cobre a última mensagem do cliente tira a conversa; o de uma mensagem
    anterior não tira.
  - A prévia da mídia sai `[imagem] olha isso`. A de texto enorme tem até 100 pontos de código e termina em `…`, com
    `\x00` e RTL preservados.
  - O padrão de 50 aceita até 200: 60 conversas dão `total = 60` e 50 itens. `limite` `0`, `201`, `-1` e `abc` dão 422.
  - Nenhum `@s.whatsapp.net` nem telefone no corpo.
  - O banco vazio dá `{"total": 0, "sem_resposta_min": 15, "conversas": []}` em texto cru.
- **CA15.13 CSV** (D8).
  - **Formato:**
    - `Content-Disposition` contém `attachment; filename="indicadores-2026-10-12-a-2026-10-14.csv"`;
    - o corpo começa por `EF BB BF`, e as linhas são separadas por `\r\n`, com a última terminada;
    - a primeira linha são as 15 colunas, e há `3 × número de números` linhas de dados, todas com 15 células.
  - **Valores:**
    - a linha do dia 12 do A tem `1;1;3;2;2;0;0;0;0` e `40,0`;
    - 14 dias de espera dão `1209600,0`, sem `e+`;
    - `celula(102.5)` dá `102,5`, `celula(null)` dá vazio e `celula(7)` dá `7`.
  - **Escape:**
    - `=HYPERLINK("http://x")` dá `"'=HYPERLINK(""http://x"")"`;
    - `+5511` dá `'+5511`, `-1+1` dá `'-1+1` e `@SUM(A1)` dá `'@SUM(A1)`;
    - `Vendas; Sul` dá `"Vendas; Sul"` e `Diz "oi"` dá `"Diz ""oi"""`;
    - `\tTab` dá `'\tTab`, sem aspas.
  - **Conteúdo:** nenhum telefone nem jid; emoji e RTL no apelido saem em UTF-8; o filtro por número só traz as linhas
    dele.
- **CA15.14 Período vazio.** Num banco só com os números, sem conversa:
  - os indicadores dão zeros, os quatro tempos `{null, null, 0}`, `taxa` `null`, `duracao_ms {null, null, 0}`,
    `taxa_boa` `null`, `mapa_hora` zerado e `por_dia` com cada dia zerado;
  - o CSV traz o cabeçalho e uma linha por dia e número, com `0` nas contagens e vazio nos tempos (`…;0;;;;\r\n`);
  - as sugestões dão `[]`, também com `numero_id=999999` (sem 404 aqui);
  - o resumo dá `{"total": 0, ..., "duracao_media_ms": null, "transferencias": {"empresa": 0, "limite_hora": 0,
    "erro_ia": 0, "muitos_turnos": 0}}`;
  - os custos dão `{"provedor": "empresa", "hoje": 0.0, "ultimos_30_dias": 0.0, "desde": "..."}`.

  Todos são comparados em texto cru com o Python.
- **CA15.15 Sugestões: lista** (`rotas.py:657-733`).
  - Traz `p.id DESC` e só `sombra` concluído (o pedido em aberto não aparece).
  - Os 21 campos vêm na ordem de `_sugestao_saida`.
  - `mensagens_cliente` vale `["quero comprar"]`, ou `["[imagem] a foto", "e isso"]` com mídia, e `[]` depois de apagar
    as mensagens.
  - `telefone` são os dígitos, ou o jid quando não é telefone. `provedor` vale `nuvem`/`empresa`.
  - Filtros: `numero_id`, `acao`, `com_erro`, `avaliacao`, `sem_avaliacao`, `limite` e `antes_de`, sozinhos e
    combinados.
  - Paginação: `limite=1` seguido de `antes_de` com o id do último percorre tudo sem repetir.
  - `desde`, testado em `2026-10-10`, `2026-10-26` (vazio), a borda inclusiva `2026-10-15T09:00:00` (e
    `09:00:01`), com fuso e com espaços:
    - vazio ou só espaços equivale a sem filtro;
    - `2026-10-01' OR '1'='1` dá 422.
- **CA15.16 Sugestões: parâmetros inválidos.**
  - Dão 422 no formato do pydantic: `limite` `0`/`201`/`abc`, `antes_de` `-1`/`abc`/`x`, `acao=RESPONDER`,
    `avaliacao=otima`, `numero_id` `0`/`abc` e 41 caracteres em `desde`.
  - `desde` `ontem`, `2026-13-01`, `2026-02-30` e `16/10/2026`, nas sugestões e no resumo, dão `{"detail": "desde deve
    ser uma data AAAA-MM-DD ou data e hora ISO"}` (`rotas.py:743`), também combinado com `antes_de` válido.
- **CA15.17 Resumo das sugestões** (`rotas.py:749-787`).
  - Com 4 pedidos (um de cada ação, um com erro) e 2 avaliados (boa, ruim), dá `{"total": 4, "responder": 1,
    "nao_responder": 1, "transferir": 1, "falhas": 1, "avaliadas": 2, "boa": 1, "aceitavel": 0, "ruim": 1,
    "duracao_media_ms": 2500, "transferencias": {...}}`.
  - `numero_id` do B dá `total = 1`, `desde` futuro dá `total = 0` com `duracao_media_ms` `null`, e `desde` hoje dá 4.
  - Com uma transferência de cada grupo, `transferencias` dá `{"empresa": 1, "limite_hora": 1, "erro_ia": 1,
    "muitos_turnos": 1}`, sem `sem_telefone` nem as do colaborador.
  - A marca `ENVIANDO` da 12b não aparece como transferência (`test_qa_v1_marca_nao_aparece...`).
- **CA15.18 Avaliação** (`rotas.py:790-810`).
  - **Gravar e trocar:**
    - `{"avaliacao": "aceitavel", "nota": "  faltou perguntar o CEP 📮  "}` dá 200, com a nota aparada;
    - trocar para `ruim` com `nota: " "` grava `avaliacao_nota = null`.
  - **Limites da nota:**
    - 1000 `x`, 1000 `😀` e 200 `👩‍👩‍👧` passam;
    - `1000 😀 + \x85` passa, aparado;
    - 1001 `x`, 201 famílias e `1000 😀 + \x1c` dão 422 `string_too_long`.
  - **422 do corpo:** `otima`, `BOA`, `{}`, `{"avaliacao": null}`, `{"avaliacao": "boa", "extra": 1}` e `nao json`.
  - **404** `{"detail": "Sugestão não encontrada"}` (`:809`) para o id inexistente, o pedido em aberto e o pedido
    `real`. Ids `0`, `-1`, `abc` e `1.5` dão 422.
  - **Auditoria:** cada POST com token grava uma linha em `painel_auditoria`, com `POST`, o modelo da rota, o alvo
    `{"pedido_id": n}` e o status real. As leituras não gravam.
- **CA15.19 Custos do número** (`rotas.py:571-586`).
  - Soma só as conversas do número: `hoje = 0.30…` (0,10 à 00:00:01 + 0,20) e `ultimos_30_dias = 3.30…`, com o uso de
    29 dias atrás à 00:00:00 dentro e o de 30 dias atrás às 23:59:59 fora.
  - O uso de outro número e o uso sem conversa ficam fora. `desde` é hoje - 29 dias.
  - O número sem uso dá `0.0` real no texto cru.
  - Erros: `999999` dá 404 `Número não encontrado`, `abc` dá 422 e `0` dá 422.
  - `provedor` vale `empresa` ou `nuvem`, conforme `ATENDIMENTO_PROVEDOR`. No `empresa` com chave da Anthropic, nada
    chama a nuvem.
- **CA15.20 Isolamento** (D12, garantia 3). Num banco com os números A e B, o mesmo jid nos dois e mensagens, eventos,
  pedidos e uso cruzados:
  - os indicadores com `numero_id=A` não contam nada do B, nem em volume, tempos, transferências, saúde, sombra,
    `por_dia` ou `mapa_hora`. `por_numero` e `saude.numeros.lista` têm só o A, e `numeros` tem os dois;
  - o sem resposta e o CSV com filtro só trazem o A ("no B" e `Maria - Suporte` não aparecem);
  - `mensagens_cliente` de uma sugestão não pega mensagem de outra conversa, mesmo com ids no intervalo;
  - o resumo e a lista com `numero_id` isolam;
  - os custos do A não somam o B.
- **CA15.21 Permissões e perfil** (D13).
  - **Indicadores:** o usuário com `atendimento_conversas`, `atendimento_sombra` e `atendimento_fila` editar recebe 403
    `{"detail": "atendimento_indicadores"}` nas três rotas e no `so_saude`. O usuário só com `atendimento_indicadores`
    ver recebe 200 nelas e 403 em `/api/atendimento/conversas` e `/api/atendimento/modos`, mas vê `modo`/`papel` na
    saúde.
  - **Sugestões:** sem `atendimento_sombra` dá 403 `atendimento_sombra`; `atendimento_sombra` ver lê e recebe 403 na
    avaliação; editar avalia.
  - **Custos:** sem `atendimento_config` dá 403 `{"detail": "atendimento_config"}`; com ver, 200.
  - **Token e dono:** sem token ou com token de outro segredo, dá 401 nas 7 rotas. O dono passa em todas.
  - **No PESSOAL**, as 7 rotas dão 404 `{"detail": "Not Found"}`, com token do dono.
  - **Catálogo:** `atendimento_indicadores` é só ATENDIMENTO, só `ver`, com as três rotas, e o `validar` do catálogo
    aceita a subida.
- **CA15.22 Contrato.**
  - Parâmetros, corpo e status das 7 rotas iguais a `docs/contrato/openapi-python-atendimento.json` (os `maxLength` de
    40, os `enum`, `limite` de 1 a 200 e o `AvaliacaoIn` com `additionalProperties: false`).
  - Nenhuma delas no `openapi-python-pessoal.json`.
  - Os caracteres de controle no texto das respostas saem em hexa minúsculo (D7), e as rotas das specs 01-06 seguem
    iguais na suíte.
- **CA15.23 Volume e concorrência.**
  - **Volume:** 90 dias, 5 números, 500 conversas e 50 mil mensagens dão `mensagens_recebidas = 30000` e
    `transferencias.total = 500`. Os indicadores e o CSV respondem em menos de 2 s cada no teste de integração.
  - **Concorrência:** 20 leituras simultâneas (sem resposta, CSV e indicadores alternados) dão todas 200, e os
    indicadores dão o mesmo corpo.

## Testes exigidos

- **Integração por MockMvc** (`BaseDoAtendimento`, profile `test`, SQLite temporário, `RelogioDeTeste` em
  America/Sao_Paulo na sexta 16/10/2026 14:30) para CA15.1 a CA15.23. O estado é semeado no banco pelos ajudantes da
  D15. As sugestões que dependem do agendador usam a `EmpresaDeTeste` da 12b. Todo teste termina com zero pedidos às
  falsas da Anthropic e da empresa, fora os dos fixtures da 12b.
- **Unitários**:
  - `IsoDoPython`, com todos os casos da D5;
  - `Estatistica` e o arredondamento: a tabela da CA15.4, `round` meio-par e `round(x, 1)` de `0.05`, `0.15`, `0.25`,
    `0.35`, `2.675` e `1e16`;
  - `CsvDosIndicadores.celula`: real, inteiro, `null`, cada início de fórmula, `;`, `"`, `\n` e `\r`;
  - `PeriodoDosIndicadores`: padrão, futuro, 90/91 dias, viradas de mês, ano e bissexto, e os extremos da D10;
  - `ContagemDeTransferencias.grupoDaTransferencia`: cada origem, `motivo` fora, numérico, `null` e os três 500;
  - o `_previa`: espaço do Python (`\x1c`, `\x85`, NBSP), corte em 99 com `rstrip` e `…`, surrogate de par
    (emoji) e marcador;
  - o `ordenar` do sem resposta por ponto de código;
  - as constantes (`test_spec11_constantes.py::test_ca14_11...`).
- **Portados de `C:\Git\Assistente\tests\`**, por função `test_`, sem expandir o `parametrize`, com `// port:`. O número
  entre parênteses é de testes misturados, em que só a verificação da rota é portada:
  - `atendimento/test_spec14_indicadores.py`: **47** de 47;
  - `atendimento/test_spec41_servidor.py`: **10** de 24 (CA41.3, `desde` das sugestões; os 7 de `mensagem.pedido_id`
    estão na 12b, e os do `/aguardando` na 14);
  - `atendimento/test_qa_spec05_sombra.py`: **8** de 28;
  - `atendimento/test_spec05_endpoint_sombra.py`: **8** de 74 (2): lista, filtros e paginação, mensagens apagadas,
    avaliação, resumo, 404 no PESSOAL; misturados `..._mensagens_do_cliente_com_midia` e `test_ca05_10_segredo...`;
  - `atendimento/test_spec12_nuvem.py`: **8** de 79 (3): o selo do provedor e os 4 de custos; misturados `test_ca12_3`,
    `test_ca12_5` e `test_ca12_9` (só as respostas das rotas do recorte);
  - `atendimento/test_spec32_modos.py`: **4** de 12 (as quatro `test_ca32_7_*` da saúde);
  - `atendimento/test_qa_spec05_volta1.py`: **1** de 15 (a nota com `\x85` e `\x1c`);
  - `atendimento/test_spec07_transferencia_alertas.py`: **1** de 60 (1), as transferências do resumo;
  - `atendimento/test_qa_spec07_volta1.py`: **1** de 13 (1), a marca `ENVIANDO` fora do resumo;
  - `atendimento/test_qa_spec05_endpoint.py`: **1** de 21 (1), nenhum segredo no texto da lista e do resumo;
  - `atendimento/test_qa_spec25_envio.py`: **1** de 86 (1), só as asserções de `indicadores._previa`;
  - `painel/test_spec11_constantes.py`: **1** de 16, as constantes do Java iguais às do Python (o arquivo `.ts` do
    painel não é lido).

  Somam **91 portados**: **82 diretos e 9 misturados**. A separação fina é conferida na fase vermelha, e cada teste que
  mudar de spec vai para as pendências.
- **Novos**, sem par no Python: CA15.1 (extremos 500, ISO da semana), CA15.7 (`dados_json` 500), CA15.8 (`Clock` em
  UTC), CA15.11 (todas as viradas), CA15.14 (texto cru vazio), CA15.18 (auditoria) e CA15.22 (hexa minúsculo).
- **Dado sintético**:
  - jids `55429999900NN@s.whatsapp.net` e `554290000000NN@s.whatsapp.net`;
  - números `atend-a` (`João - Vendas`) e `atend-b` (`Maria - Suporte`);
  - telefones `5542999990000` e afins;
  - custos inventados;
  - nenhum dado real.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01-14 depois do hexa minúsculo (D7) e do `IsoDoPython`
  no `AuditoriaController` (D5).
- **`scripts/paridade/paridade_indicadores.py <db> comparar [--so-python] [--jar ...] [--detalhes]`**, com o Python do
  `.venv` do repo Python, deve terminar com `TOTAL DIFERENÇAS: 0`.
  - **Portas** 19500-19599:
    - Evolution falsa 19501, só para a subida;
    - empresa falsa sentinela 19502 (`ATENDIMENTO_LLM_URL`), que deve terminar com zero pedidos;
    - Anthropic falsa sentinela 19503 (`ANTHROPIC_BASE_URL`), que deve terminar com zero pedidos;
    - Python 19510 e Java 19520.
  - **O script recusa rodar:**
    - fora dessas portas, ou com alguma delas já ocupada;
    - com `memoria.db*` ou banco dentro dos repos;
    - se o fuso do sistema operacional não for o de America/Sao_Paulo nas datas do seed: o Python no Windows usa o
      fuso do SO, e o Java recebe `-Duser.timezone=America/Sao_Paulo`;
    - entre 23:50 e 00:10, porque o relógio não é compartilhado.
  - **Ambiente:**
    - `PERFIL=ATENDIMENTO` e segredos sintéticos;
    - `RETENCAO_MENSAGENS_DIAS=3650` e `RETENCAO_PEDIDOS_DIAS=3650`, para a retenção da subida não apagar o seed;
    - nenhum número com `grupo_interno_jid`, para não haver realerta;
    - nenhuma conversa com `responder_em` vencido em número com modo que responde (o caso "vencido" fica num número em
      `desligado`), para o agendador não ter o que fazer.
  - **Duas rodadas:**
    - `ATENDIMENTO_PROVEDOR` vazio (`empresa`), com tudo;
    - `nuvem` com `ANTHROPIC_API_KEY=sk-sintetica`, só para os custos e o selo `provedor` das sugestões.

    Um lado por vez, cada um com uma cópia do mesmo seed.
  - **Seed pelo SQLite** (datas relativas a hoje e, nos casos fixos, a datas fixas do passado dentro de 150 dias):
    - **números:** A (`ia_primeiro`, conectado), B (`sombra`, desconectado) e C (`desligado`, inativo), com apelidos com
      `=`, `;`, `"`, emoji e RTL;
    - **cenário:** o da CA15.3 deslocado para dias passados;
    - **bordas:** meia-noite, rodada que atravessa o dia, horizonte de 30 dias, `nao_responder`;
    - **transferências:** todos os grupos, realerta e volta à IA, com `dados_json` válidos (os casos 500 só nos testes);
    - **número em Tóquio** (`Asia/Tokyo`);
    - **datas malformadas;**
    - **sem resposta agora:** os 10 casos da CA15.12, com margens de pelo menos 5 min das bordas de 15 min;
    - **sugestões:** pedidos `sombra` com cada ação, erro, `mensagens_json`, mídia e `novas_a_partir_de_id`, mais
      pedidos em aberto e `real`;
    - **`uso`** hoje, 29 e 30 dias atrás, de outro número e sem conversa;
    - **um usuário** com cada combinação de permissão da CA15.21.
  - **Sequência:**
    - os indicadores com `desde`/`ate` fixos (com e sem `numero_id`, `so_saude`, o período de 90 dias e um período
      vazio) e o padrão;
    - cada 422/404/500 da CA15.1;
    - o sem resposta com `limite` 1, 50 e 200 e os inválidos;
    - o CSV em cada período acima e com cada apelido;
    - as sugestões com cada filtro, a paginação completa, os `desde` da CA15.15 e os inválidos;
    - o resumo com e sem filtro;
    - cada avaliação da CA15.18, inclusive as recusadas;
    - os custos de A, B, C, `999999` e `abc`;
    - 401 sem token, 403 por função e 404 de um `GET` no PESSOAL (uma subida curta).
  - **Comparação:**
    - em **todo** passo: status, o **texto cru** do corpo (sem normalizar a ordem das chaves) e os headers
      `Content-Type` (D8) e `Content-Disposition`;
    - no CSV, o corpo **byte a byte**, BOM e `\r\n` incluídos;
    - no fim, as tabelas `atendimento_pedido` (só `avaliacao`/`avaliacao_nota` podem ter mudado, e igual nos dois),
      `painel_auditoria` (com `criado_em` normalizado), `mensagem`, `atendimento_evento`, `atendimento_conversa` e
      `uso`, iguais ao seed e entre os lados.

    Só `criado_em` da auditoria é normalizado.
- **`docs/poc-medicao.md`** com a seção da fatia 15 (Escopo) e o fator observado.

## Interface esperada pelos testes (fase vermelha)

Testes em `src/test/java/br/com/confirmia/assistente/atendimento/indicadores/`, `.../atendimento/sugestoes/` e `.../nucleo/`. As rotas são
testadas por MockMvc pela `BaseDosIndicadores` (sobre a `BaseDoPainelDoAtendimento` da 14, com o `RelogioDeTeste` na sexta 16/10/2026 14:30
em America/Sao_Paulo); os testes de rota só dependem do contrato HTTP. Os de unidade dependem do que segue.

**Estáticos, sem Spring:**

- `nucleo.IsoDoPython`:
  - `data(String) -> LocalDate` e `dataHora(String) -> IsoDoPython.DataHora(LocalDateTime local, ZoneOffset deslocamento)`
    (`deslocamento` é `null` sem fuso; só a data vale meia-noite);
  - `IllegalArgumentException` para o que o Python recusa (D5; os casos dos testes foram conferidos no `.venv`).
- `nucleo.ArredondamentoDoPython`: `round(double, int) -> double` (valor binário exato, `HALF_EVEN`) e `inteiro(double) -> long` (meio-par).
- `nucleo.ErroInternoDoPython extends RuntimeException`: o que vira o 500 `Internal Server Error` em `text/plain` (D10).
- `atendimento.indicadores.Estatistica`:
  - `percentil(List<Double>, double) -> Double` (`null` sem amostras; não muta a entrada);
  - `tempos(List<Double>) -> Estatistica.Tempos(Double medianaS, Double p90S, int amostras)`, com `round(x, 1)`;
  - `temposMs(List<Long>) -> Estatistica.TemposMs(Long mediana, Long p90, int amostras)`, com `round(x)` meio-par.
- `atendimento.indicadores.CsvDosIndicadores`: `COLUNAS: List<String>` (as 15) e `celula(Object) -> String` (`null`, `Double`,
  `Integer`/`Long` e `String`, como o `celula_csv`).
- `atendimento.indicadores.PeriodoDosIndicadores`:
  - `periodo(String desde, String ate, LocalDate hoje) -> Periodo(LocalDate desde, LocalDate ate)`, com `dias()`;
  - `anterior(Periodo)`, `limites(Periodo) -> Limites(String inicio, String fim)` e `conferirExtremos(Periodo, boolean soSaude)`;
  - `PeriodoInvalido extends RuntimeException` (a mensagem é o texto do 422);
  - `ErroInternoDoPython` para os extremos da D10, inclusive o `ate - 6 dias` do padrão e o `anterior`;
  - constantes `PERIODO_MAX_DIAS = 90`, `PERIODO_PADRAO_DIAS = 7` e `HORIZONTE_RESPOSTA_DIAS = 30`.
- `atendimento.indicadores.ContagemDeTransferencias`:
  - `grupoDaTransferencia(String origem, String dadosJson) -> String`, com `ErroInternoDoPython` nos casos 500 da D10;
  - `ROTULOS: Map<String,String>` (na ordem do painel) e `ESPERAM_ATENDENTE: List<String>` (`ia`, `sistema`).
- `atendimento.indicadores.SemRespostaAgora`:
  - `previa(String papel, String conteudo) -> String` (`null` se vazia);
  - `ordenar(List<SemRespostaAgora.Chave>) -> List<Chave>`, com `Chave(String desde, long conversaId)`, ordem por ponto de código;
  - constantes `SEM_RESPOSTA_MIN = 15` e `LIMITE_PREVIA = 100`.

**Beans** (só no ATENDIMENTO; o PESSOAL confere por `Class.forName` que não existem):
`atendimento.indicadores.IndicadoresController`, `atendimento.sugestoes.SugestoesController` e `atendimento.CustosDoNumeroController`.
O mapper das respostas escreve `\u001f` em minúsculo (D7).

**Mudanças em código de teste compartilhado** (já feitas neste commit):

- `nucleo/RelogioDeTeste`: `definirZona(ZoneId)` e `restaurarZona()`. A `BaseDosIndicadores` restaura a zona ao fim de cada teste. Serve à
  CA15.8 (Clock em UTC) e à CA15.11.
- `src/test/resources/indicadores/`: fixtures gerados no **oráculo Python** (commit `2615734`, `.venv` do repo Python, sem rede) com os
  mesmos dados semeados pelos testes. Têm `.gitattributes` `-text`, para o `\r\n` e o BOM não mudarem.
  - `csv-cenario.csv` e `csv-cenario-a.csv`: o CSV do `montar_cenario`, byte a byte (BOM, `;`, `\r\n`, `40,0`).
  - `ind-cenario-a.json`, `ind-so-saude-a.json` e `ind-vazio-a.json`: o corpo cru dos indicadores, com `@A@` e `@NUMEROS@` no lugar do id e da
    lista de números.
  - `sug-lista*.json`, `sug-resumo-*.json`, `avaliacao-*.json`, `custos-*.json` e `sr-vazio.json`: o corpo cru das sugestões, do resumo, da
    avaliação, dos custos e do sem resposta, com `@P1@..@P4@`, `@C1@..@C3@`, `@A@` e `@B@` no lugar dos ids.

**Matriz CA → testes** (classe::grupo de testes `ca15_N_*`):

| CA | Onde |
|---|---|
| 15.1 | `PeriodoEValidacaoTest`, `PeriodoDosIndicadoresTest`, `IsoDoPythonTest` |
| 15.2 | `PeriodoEValidacaoTest`, `PeriodoDosIndicadoresTest`, `CenarioDosIndicadoresTest` |
| 15.3 | `CenarioDosIndicadoresTest` (texto cru contra `ind-cenario-a.json`) |
| 15.4 | `EstatisticaTest`, `ArredondamentoDoPythonTest`, `CenarioDosIndicadoresTest::ca15_4_taxa...` |
| 15.5 a 15.9 | `CenarioDosIndicadoresTest` |
| 15.10 | `PeriodoEValidacaoTest` |
| 15.11 | `PeriodoEValidacaoTest`, `CenarioDosIndicadoresTest`, `SugestoesTest`, `CustosDoNumeroTest` |
| 15.12 | `SemRespostaAgoraTest`, `TransferenciasEPreviaUnidadeTest` |
| 15.13 | `CsvDosIndicadoresTest` (byte a byte), `CsvDosIndicadoresUnidadeTest` |
| 15.14 | `CenarioDosIndicadoresTest`, `CsvDosIndicadoresTest`, `SugestoesTest`, `CustosDoNumeroTest`, `SemRespostaAgoraTest` |
| 15.15 a 15.17 | `SugestoesTest`, `CustosDoNumeroNaNuvemTest` (selo) |
| 15.18 | `AvaliacaoDaSugestaoTest` |
| 15.19 | `CustosDoNumeroTest`, `CustosDoNumeroNaNuvemTest` |
| 15.20 | `IsolamentoDosIndicadoresTest`, `SugestoesTest` |
| 15.21 | `PermissoesDosIndicadoresTest`, `PessoalSemRotasDosIndicadoresTest` |
| 15.22 | `ContratoDosIndicadoresTest`, `HexaMinusculoNoTextoCruTest` |
| 15.23 | `VolumeEConcorrenciaDosIndicadoresTest` |

### Dúvidas da spec (decididas pela recomendação nos testes)

1. **Custos na 14 e na 15.** A spec 14 (D2 e a tabela de rotas) já porta `GET /numeros/{numero_id}/custos` e os testes da 14 (`VisaoDosNumerosTest`,
   `PermissoesDoPainelDoAtendimentoTest`, `PessoalSemRotasDoAtendimentoTest`) já o cobrem. Decisão: a rota fica na 14 (menor mudança) e a CA15.19
   vira **regressão** na 15 (`CustosDoNumeroTest` e `CustosDoNumeroNaNuvemTest`, com o texto cru do oráculo). `CustosDoNumeroController` fica
   só se a 14 não o criar; os testes não dependem do nome da classe, a não ser pelo conferido no PESSOAL
   (`atendimento.CustosDoNumeroController`; se a 14 usar outro nome, ajustar `PessoalSemRotasDosIndicadoresTest`).
2. **Sugestões pelo agendador da 12b.** A spec manda as sugestões que dependem do agendador usarem a `EmpresaDeTeste`. Os testes semeiam os
   pedidos `sombra` direto no banco com o mesmo SQL do oráculo (mesmos dados que geraram os fixtures); o agendador e a empresa já são cobertos
   na 12b e na 13. Sem prejuízo do `// port:` dos testes de lista, filtro, avaliação e resumo.
3. **Os 91 portados, função a função.** Os testes do Python estão agrupados por CA (como na 14), com `// port:` nos que vêm de uma função
   nomeada. A separação fina 82 diretos e 9 misturados fica para a conferência da fase verde; as funções de `test_spec41_servidor.py` que
   não são de `desde` (aguardando, `mensagem.pedido_id`) ficam na 14 e na 12b.
4. **Content-Type do CSV.** O teste compara `Content-Type` sem espaço e em minúsculas (`text/csv;charset=utf-8`), a divergência aceita da D8.
5. **`%00` na query.** O teste aceita 400 (firewall estrito) ou 422 com o texto do `desde`, como a D11 da spec 06.
6. **Horário de verão (CA15.11).** Sem a sonda do Python para o instante, os dois casos de 2018/2019 afirmam o resultado do `fold=0`
   (buraco: 01:30 em Sao_Paulo, dentro de `dom 01:00-02:00`; sobreposição: 22:30 em `Etc/GMT+3`, dentro de `sab 22:00-23:00`), calculado
   à mão pelas regras da D4; a paridade (D16) fecha.
7. **`AuditoriaController` com o `IsoDoPython`.** Sem teste novo: o comportamento não muda e o `AuditoriaLeitorTest` (spec 04) continua a prova.
8. **Datas e hora com micros.** `IsoDoPythonTest` não confere a fração do deslocamento (`+03:00:30.5`), só que é aceita e que a data e hora
   saem iguais (`ZoneOffset` não guarda microssegundos).
