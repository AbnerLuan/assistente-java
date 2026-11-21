# 11c — Central: gastos fixos, edições do dia a dia e investimentos (specs 46, 47 e 48 do Python)

## Objetivo

O Python pôs em produção as specs 46, 47 e 48, que consomem as specs 14, 15 e 16 da Central. Com elas, o grupo `central`
passa de 21 para 37 ferramentas. A 11c porta para o Java as 16 ferramentas novas e as mudanças que elas trouxeram ao
núcleo da 11a e da 11b:
- método na assinatura do `_gravar`;
- `Turno.hoje` congelado no turno;
- corte dos Dados por item inteiro;
- erros novos e textos novos.

Com isso o dono consulta, ajusta, cria e encerra contas fixas pelo WhatsApp no Java. Também edita e exclui lançamentos,
edita pendências, marca compras, lança e corrige movimentações de investimento e grava saldo manual e snapshot. Os
textos que voltam ao modelo e os pedidos à Central são os do Python, byte a byte.

O Python continua sendo a verdade. A referência é o `central.py` do commit `2615734` da `main` do repo Python (merge
do PR #91), com SHA-256 `9613464a977655a5…`, e os testes do mesmo commit. Na dúvida, vale o teste do Python, como
diz a introdução do `docs/java-portar-specs-46-48.md` do repo Python.

Nenhum teste nem script fala com a Central real nem manda WhatsApp de verdade. Nenhum dado real entra em fixture, e o
Java não cria nem altera tabela.

## Decisões

- **D1. Uma spec só, sem divisão** (recomendação, regra de autonomia, 2026-11-21).
  - O que entra do `central.py@2615734`:
    - `:1137-1691`: as três seções novas, com **~460 linhas de lógica** (sem linha vazia nem comentário);
    - `:2540-2940`: os 16 schemas, **~400 linhas** de dado literal (D16);
    - **~50 linhas** de mudança no núcleo, de `:44-47`, `:121-123`, `:242-248`, `:404-431`, `:596-627`, `:725-768`,
      `:1115` e dos fragmentos `:2118-2121`.
  - A lógica fica abaixo do teto de ~900 da D1 da 11a, que somou 980 linhas, 290 delas de schema.
  - Dividir por spec do Python (46 | 47 | 48) não serve. A 47 muda o `_gravar`, o `Turno` e o corte, que a 46 já usa
    (`Turno.hoje` no `central_conta_ajustar`), e a 48 depende da 47. Uma fatia só com a 46 portaria um comportamento
    que o Python já não tem.
- **D2. Fonte e versão do Python.**
  - **O repo Python mudou de lugar.** Em 2026-11-21, às 01:50, ele foi de `C:\Git\Assistente` para
    `C:\Git\pessoal\assistente-py`, e o `meta-pessoal` foi para `C:\Git\pessoal\meta-pessoal`.
  - **O working tree do Python está velho.** Ele está na branch `spec-45-webhook-corpo-e-ssl-evolution` (`61dffcc`),
    sem as specs 46 a 48. A `origin/main` está em `2615734`.
  - Por isso, os scripts do Java que leem o Python **deixam de ter o caminho fixo** `C:\Git\Assistente`:
    `exportar_ferramentas_central.py`, `subir_python*.py`, `gerar_fixtures_central.py` e `paridade_central.py`.
  - Eles passam a ler a raiz por `--raiz-python`, ou pela variável `ASSISTENTE_PY_RAIZ`, e recusam rodar sem uma das
    duas.
  - A raiz é uma **extração** do commit `2615734`, fora dos dois repos (`git -C <repo python> archive 2615734 | tar -x
    -C C:\Temp\par11c\python`). Ela não é o working tree. Assim, o repo Python não é tocado: nada de checkout nem de
    worktree.
  - O interpretador é o `.venv\Scripts\python.exe` do repo Python, chamado com `-I`.
  - Antes de qualquer coisa, todo script confere duas coisas e recusa se não baterem:
    - o SHA-256 do `central.py` da raiz é `9613464a977655a5458c83e9489d08397e9dcdc5c69cf8b8aab9db6676286924`;
    - o SHA-256 do `docs/contrato/integracao-openapi.json` da raiz é o da D3.
  - A `CLAUDE.md` do Java e o `scripts/paridade/README.md` passam a citar o caminho novo e a extração.
- **D3. OpenAPI byte a byte** (D17 da 11a).
  - O arquivo vigente é o do commit `1b75827` da Central, que traz os contratos das specs 14, 15 e 16.
  - SHA-256: `456adc58e8b44abc561e4691f1e0460deaec5b2a14a9a9f635a39c01dd9e975f`, com `info.version` igual a `1`.
  - **Fonte para copiar:** `git -C C:\Git\pessoal\assistente-py show 2615734:docs/contrato/integracao-openapi.json`
    (blob `50c64c9db0f46d1a5e960410b4a6f5c381ada73a`). Foi conferido em 2026-11-21 que
    `git -C C:\Git\pessoal\meta-pessoal show 1b75827:docs/contrato/integracao-openapi.json` tem o mesmo SHA.
  - O destino é `docs/contrato/integracao-openapi.json` no Java, cujo SHA hoje é `1eedd95a…`, a cópia da 11a.
  - A cópia é por bytes (`git show ... > arquivo`, sem editor nem conversão de fim de linha). O teste confere o SHA.
- **D4. `_gravar` com método** (`central.py:404-431`, D4 da 47 e D7 da 48).
  - `GravacaoNaCentral.gravar(metodo, caminho, rotulo, corpo)` aceita POST, PUT, PATCH e DELETE.
  - A assinatura da retentativa passa a ser `metodo + " " + caminho + json.dumps(corpo, sort_keys=True,
    ensure_ascii=False, default=str)`. Com corpo nulo, a assinatura termina em `null`.
  - Um PATCH e um DELETE no mesmo id não dividem chave.
  - **As escritas da 11a e da 11b também mudam de assinatura** (`POST /lancamentos...`, `POST /pendencias/7/concluir`
    + `null`). O comportamento observável delas não muda, porque a chave, os pedidos e os textos são os mesmos e a
    assinatura é interna. Os testes de retentativa da 11a e da 11b continuam verdes.
  - **O pedido HTTP**, pelo `ClienteDaCentral`:
    - PUT e PATCH com corpo saem como o POST: `Content-Type: application/json` e corpo compacto, com `null` explícito
      onde o corpo tem `null` (D8);
    - DELETE sai sem corpo, sem `Content-Type` e sem `Content-Length`, como o DELETE do desfazer por chave;
    - nada de retry, como sempre.
- **D5. `Turno.hoje`** (`central.py:121-123`, volta 1 da 47).
  - O `TurnoDaCentral` ganha `LocalDate hoje`, calculado **uma vez**, na criação, como
    `LocalDate.now(relogio.withZone(ZoneId.of("America/Sao_Paulo")))`. O relógio é o `Clock` injetado, sem
    `Instant.now()` direto.
  - O "agora" vem em UTC do `Clock` e é convertido para o fuso, como o `relogio.agora_no_fuso`. Assim, o resultado não
    depende do fuso da JVM nem da máquina.
  - Fora de turno, cada chamada cria um turno novo, que calcula o seu próprio `hoje` (`_turno_atual`, `:151-153`).
  - Quem usa o `hoje`:
    - `aPartirDe` padrão de `central_conta_ajustar`, que é da 46 mas passa a usar o `hoje`, e de `central_conta_criar`,
      no formato `yyyy-MM`;
    - `dataCompra` padrão de `central_compra_comprar`;
    - `data` padrão de movimentação, saldo e snapshot;
    - o limite de `_data_nao_futura` e a data `dd/MM/yyyy` da mensagem dela.
  - **Não mudam:** o `_lembrar_em`, que segue com o "agora" vivo (`relogio.agora_utc`), e o `central_revisao`, que
    segue com o `relogio.hoje()` (data local).
- **D6. Erros novos** (`TextoDoErro`, `central.py:44-47` e `:229-251`).
  - `ativo_desconhecido` entra em `ERROS_COM_SUGESTOES`.
  - Dois ramos novos, **depois** do `dados_invalidos` com `campo` e **antes** do `regra_negocio` com `codigo`, nesta
    ordem:
    - `conta_existente`: `<mensagem> Para mudar o valor de uma conta que já existe, use central_conta_ajustar.`;
    - `lancamento_gerado`: `<mensagem> Lançamento que veio do holerite ou de uma compra não se edita nem se exclui pelo
      WhatsApp; o de compra se corrige desfazendo a compra.`.
  - Valem para **todas** as ferramentas, inclusive as da 11a e da 11b.
- **D7. Resultado das escritas novas** (`_resultado_de_escrita`, `central.py:1313-1330`). Usado pelas 13 escritas
  novas. As da 11a seguem no `_escrever` ("Lançado na Central"), e as pendências seguem no `_resultado_da_pendencia`.
  - A descrição é a do `Gravado`. Quando vem vazia:
    - no 409 `chave_reutilizada`, vale `a operação original desta mensagem`;
    - senão, o texto vazio da ferramenta: `conta fixa atualizada` (ajustar e encerrar), `lançamento corrigido`,
      `lançamento excluído`, `pendência editada`, `conta fixa criada`, `item comprado`, `movimentação registrada`,
      `movimentação corrigida`, `movimentação excluída`, `saldo registrado` ou `snapshot gravado`.
  - **"Nada mudou" vem primeiro.** A descrição sem o prefixo `^[\W_]+`, com `\W` Unicode
    (`Pattern.UNICODE_CHARACTER_CLASS`) e passada pelo `lower` do Python, começa com `nada mudou`. Nesse caso, a
    descrição volta como veio, sem "Feito" e sem chave, inclusive em replay e no 409.
  - Depois vêm três casos:
    - 409 `chave_reutilizada`: `Já estava feito na Central (esta mensagem já tinha sido processada): <d>. Chave: <c>.
      Não repita.`;
    - replay: `Já estava feito na Central (repetição desta mesma mensagem): <d>. Chave: <c>. Não repita.`;
    - gravado: `Feito na Central: <d>. Chave (para central_desfazer): <c>`.
- **D8. Validadores comuns novos** (`central.py:1137-1311` e `:1466-1555`). Ficam num `central/ValidadoresDaCentral`,
  com as mensagens exatas do Python, inclusive o `repr` (`PyValor.repr`). **Não se unificam** com os antigos
  (`_id_pendencia`, `_titulo`, `_tipo`), porque há testes que conferem os textos (§6 do doc de porte do Python).
  - **Textos:**
    - `_conta` (`:1141`): de uma linha, sem `Cc`, sem surrogate solto e com até 100 unidades UTF-16 (`String.length()`);
    - `_texto_livre(nome, valor, limite, variasLinhas)` (`:1262`): `splitlines` do Python, `Cc` permitido só como
      `\n\r\t` em `obs` e `observacao`, surrogate solto (`Character.getType == SURROGATE`) e limite em UTF-16.
  - **Números e escolhas:**
    - `_escopo` (`:1154`): `MES` ou `DAQUI_EM_DIANTE`, sem diferenciar maiúsculas;
    - `_valor_da_conta(valor, quem)` (`:1164`) com `_MILHAR_BR`;
    - `_booleano` (`:1279`): só `true` ou `false` JSON;
    - `_sinal` (`:1497`) e `_grandeza` (`:1509`), com as casas de `CASAS_DA_GRANDEZA`;
    - `_subtipo` (`:1537`), validado contra `SUBTIPOS_PROVENTO`.
  - **Ids e campos:**
    - `_id_do_item(valor, oQue, consulta)` (`:1251`): reaproveita o `ValoresDaCentral.inteiro`, numa variante `long` de
      1 a 2^63-1, porque a atual devolve `int`;
    - `_campos_aceitos` (`:1285`) e `_limpar(valor, permitidos, campos)` (`:1291`). Uma string só também vale, os
      brancos são ignorados, nome repetido vira um só, nome fora do enum é recusado e campo em `limpar` com valor
      informado é recusado.
  - **Ativo e datas:**
    - `_ativo` (`:1488`): `[A-Za-z0-9]{1,12}` ASCII vira maiúsculas, e o resto vai como veio, com `strip`;
    - `_data_nao_futura` e `_data_ou_hoje` (`:1524-1534`), contra o `Turno.hoje`.
  - `_informado` (`:1183`) não é nulo e não é texto só de espaço. Com isso, `0` e `false` contam como informados.
  - O `upper` e o `lower` são os do Python (`PythonTexto`), para não depender do `Locale`.
- **D9. Ordem do corpo e da validação.**
  - O corpo das ferramentas novas sai na **ordem fixa do código Python**, e não na ordem dos argumentos do modelo, como
    era no `_escrever` da 11a. A paridade compara bytes, então a ordem é contrato:
    - `central_conta_ajustar`: `conta, valor?, diaVencimento?, aPartirDe, escopo`;
    - `central_conta_encerrar`: `conta, aPartirDe`;
    - `central_lancamento_editar`: `valor, data, competencia, categoria, conta, descricao, obs, formaPagamento`, e
      depois os `null` do `limpar`, na ordem em que vieram;
    - `central_pendencia_editar`: `titulo, observacao, prazo, prioridade, lembrarEm`, e depois os `null`;
    - `central_conta_criar`: `nome, valor, categoria, diaVencimento?, aPartirDe, recorrente, ateMes?`, com `ateMes`
      **depois** de `recorrente`;
    - `central_compra_comprar`: `valorPago, dataCompra, loja?, obs?, geraLancamento?`;
    - `central_movimentacao_lancar`: `tipo, ativo, data, quantidade?, precoUnitario?, taxas?, valor?, subtipo?, obs?`,
      com `taxas` **antes** de `valor` (`_grandezas_e_textos`, `:1544`);
    - `central_movimentacao_editar`: `ativo?, data?`, as mesmas grandezas e textos, e depois os `null`;
    - `central_saldo_manual`: `ativo, valor, data`;
    - `central_snapshot`: `data, atualizarCotacoes`.
  - A query de `central_movimentacoes` sai na ordem `ativo, desde, ate, tipo, limite`.
  - **A ordem das validações** também é a do Python. Com dois campos inválidos, vale o primeiro erro que o Python dá:
    - sempre `_conferir` → campos aceitos → id → `limpar` → regras cruzadas → campo a campo;
    - em `central_movimentacao_editar`, o `tipo` vem **antes** dos campos aceitos e do id;
    - em `central_conta_ajustar`, o "Nada a ajustar" vem antes do `aPartirDe` e do `escopo`.
- **D10. Corte dos Dados por item inteiro** (`_texto_e_dados` e `_cortar_listas`, `central.py:725-768`). Muda o
  CA16.6 da 11a.
  - **Quando corta:** só se o JSON compacto do resto passar de 6.000 **pontos de código** (`len` do Python, e não
    UTF-16).
  - **Quais listas:** as chaves cujo valor é uma lista não vazia só de objetos. Elas são esvaziadas, e a folga é 6.000
    menos o tamanho do JSON com elas vazias.
  - **Como corta:** cada lista, na ordem das chaves, fica com o prefixo de itens que cabem inteiros. Cada item custa o
    tamanho do seu JSON, mais 1 de vírgula a partir do segundo. A folga é dividida em sequência entre as listas.
  - **Com item omitido:** os dados saem regerados, com a nota ` (N itens não mostrados: refine a busca)`.
  - **Corte por caractere:** se, ainda assim (sem lista, ou com escalares grandes), passar de 6.000, vale o corte da 11a
    com `… (cortado)`. A nota, se houver, vai depois.
  - Vale para toda consulta que passa pelo `_consultar_nova`:
    - as sete da RN-97 da 11a;
    - `central_contas`, `central_movimentacoes`, `central_simular_aporte` e `central_independencia`.

    Não vale para o `central_resumo` nem para o `central_pendencias`, que montam o texto deles.
- **D11. Mudanças em ferramentas que já existem.**
  - **Da 11a:**
    - `central_resumo` (`:596`): o cabeçalho das tarefas passa a `Tarefas atrasadas e de hoje (o id serve para
      central_pendencia_concluir, central_pendencia_reabrir e central_pendencia_editar):`;
    - `central_catalogo` (`:620-627`): com `ativos` (só objetos com `codigo` não vazio), acrescenta a linha `Ativos da
      carteira (código, nome, classe, precificação): <codigo> (<nome>), <classe ou ?>, <precificacao ou ?>; ...`. O
      `(<nome>)` só aparece com nome. Um catálogo só com `ativos` não é mais "vazio";
    - as sete consultas da RN-97: o corte do D10;
    - todas as escritas: a assinatura com método (D4) e os textos de erro do D6;
    - as descrições, que saem do recurso (D16): `central_desfazer` cita as operações novas, `central_catalogo` cita os
      ativos, `central_lancamentos` cita o `id` e o `gerado`, e `central_compras` cita o `id`.
  - **Da 11b:**
    - `central_pendencias` (`:1115`): `Itens (o id serve para concluir, reabrir ou editar: central_pendencia_editar):`;
    - as pendências: a assinatura com método (D4);
    - o `central_revisao` e as rotinas não mudam.
  - **Testes do Java que mudam**, porque o Python mudou e o teste dele também mudou:
    - `CentralConsultasTest` (CA16.6);
    - `CentralResumoCarteiraTest`, na linha das tarefas;
    - `PendenciasCentralTest`, no texto dos itens e nas contagens 21 → 37;
    - `CentralOfertaTest` (16 → 37);
    - `src/test/resources/central/casos-python.json`, regerado do Python `2615734`.

    O `CentralTokenTest` com `[token]… (cortado)` continua valendo, porque um escalar grande sem lista ainda é cortado
    por caractere.
- **D12. As 16 ferramentas e as assinaturas** (D12 da 11a, `ArgumentosDoPython`).
  - **Consultas, só com argumentos nomeados:**
    - `central_contas(*, competencia=None)`;
    - `central_movimentacoes(*, ativo=None, desde=None, ate=None, tipo=None, limite=None)`;
    - `central_simular_aporte(*, valor=None)`;
    - `central_independencia()`.
  - **Escritas, só com `**campos`:**
    - `central_conta_ajustar`, `central_conta_encerrar` e `central_conta_criar`;
    - `central_movimentacao_lancar`, `central_saldo_manual` e `central_snapshot`.
  - **Com id:**
    - `(id=None, **campos)`: `central_lancamento_editar`, `central_pendencia_editar`, `central_compra_comprar` e
      `central_movimentacao_editar`;
    - `(id=None)`, que dá `got an unexpected keyword argument` com campo a mais: `central_lancamento_excluir` e
      `central_movimentacao_excluir`.
  - Na `central_movimentacao_editar`, `tipo` nulo é ignorado. Qualquer outro valor é recusado com a orientação de `:1609-1612`.
  - **Regras por ferramenta** (`central.py:1192-1691`, e o resumo no §2 a §4 do doc de porte):
    - `central_conta_ajustar`: pede `valor` ou `diaVencimento` (1 a 31). Não aceita `diaVencimento` com `MES`. Sempre
      manda `aPartirDe` e `escopo`;
    - `central_conta_encerrar`: `aPartirDe` é obrigatório;
    - `central_lancamento_editar`: recusa `categoria` e `conta` juntas;
    - `central_pendencia_editar`: valida o `lembrarEm` pelo `_lembrar_em` da 11b e a `observacao` pelo `_texto_livre`
      e pelo `_observacao`;
    - `central_conta_criar`: `recorrente` nulo vira `true`, e `ateMes` antes de `aPartirDe` é recusado;
    - `central_compra_comprar`: `loja` até 80 e `obs` até 1000. `geraLancamento` só vai quando não é nulo;
    - `central_movimentacao_lancar`:
      - COMPRA e VENDA pedem 2 das 3 grandezas;
      - PROVENTO, APLICACAO e RESGATE pedem só o `valor`;
      - `subtipo` só em PROVENTO;
    - `central_movimentacoes`: `limite` de 1 a 50, e `desde` depois de `ate` é recusado;
    - `central_saldo_manual`: zero em qualquer grafia vira `"0"`, e negativo é recusado;
    - `central_snapshot`: `atualizarCotacoes` só aceita booleano, e o padrão é `true`.
- **D13. Garantia 6** (D10 da 11a). As 16 ficam no grupo `central`:
  - só são oferecidas e executadas na conversa individual do dono, no número principal;
  - o `_conferir` roda antes de qualquer validação, sem rede;
  - o dono por outro número do bot é recusado;
  - no ATENDIMENTO, nenhuma existe.
- **D14. Garantia 7** (D6 e D7 da 11a). Sem mudança no turno nem no contador. Leituras não consomem número, e uma recusa
  local também não. A retentativa idêntica no turno reusa a chave, inclusive depois da meia-noite (D5).
- **D15. Garantia 5.**
  - Toda saída passa pelo `SemToken`, no sucesso e no erro.
  - O log leva só o rótulo (`/lancamentos/{id}`, `/movimentacoes/{id}`, `/compras/{id}/comprar`, `/pendencias/{id}`).
    Nunca leva o id, a query nem os valores (`test_log_leva_o_rotulo_sem_id_nem_valores`).
- **D16. Recurso das ferramentas** (D11 da 11a e D12 da 11b).
  - O `exportar_ferramentas_central.py escrever --todas` regrava `src/main/resources/central/ferramentas.json` com as
    37, na ordem de `FERRAMENTAS_CENTRAL` do Python `2615734`, e o `conferir` compara as 37.
  - Ordem:
    1. `central_lancar`
    2. `central_peso`
    3. `central_refeicao`
    4. `central_treino`
    5. `central_estudo`
    6. `central_desfazer`
    7. `central_resumo`
    8. `central_catalogo`
    9. `central_carteira`
    10. `central_fluxo_mes`
    11. `central_lancamentos`
    12. `central_metas`
    13. `central_saude`
    14. `central_estudos`
    15. `central_proventos`
    16. `central_compras`
    17. `central_revisao`
    18. `central_pendencia_criar`
    19. `central_pendencias`
    20. `central_pendencia_concluir`
    21. `central_pendencia_reabrir`
    22. `central_contas`
    23. `central_conta_ajustar`
    24. `central_conta_encerrar`
    25. `central_lancamento_editar`
    26. `central_lancamento_excluir`
    27. `central_pendencia_editar`
    28. `central_conta_criar`
    29. `central_compra_comprar`
    30. `central_movimentacao_lancar`
    31. `central_movimentacoes`
    32. `central_movimentacao_editar`
    33. `central_movimentacao_excluir`
    34. `central_saldo_manual`
    35. `central_snapshot`
    36. `central_simular_aporte`
    37. `central_independencia`
  - Os schemas dos valores (`valor`, `valorPago`, `quantidade`, `precoUnitario` e `taxas`) são só `"string"`. O executor
    ainda aceita número.
  - O `gerar_fixtures_central.py` ganha a raiz do D2. O `relogio` dele vira um stub com um "agora" fixo **com fuso**
    (`datetime(2026, 10, 12, 15, 0, tzinfo=UTC)`), porque o `Turno()` passa a chamar `relogio.agora_no_fuso`. Ele
    regrava `casos-python.json` com os casos novos.
- **D17. Lições de teste do Python** (§5 do doc de porte, spec 49).
  - **Nenhuma espera girando em laço.** Esperar por tarefas ou threads é bloquear de verdade (`CountDownLatch.await`,
    `Future.get` ou `join`, sempre com timeout), nunca `while (...) {}` nem `Thread.onSpinWait`. Nos testes de
    concorrência, as threads são reais, com `CountDownLatch` e `ExecutorService` encerrado no `finally`.
  - **Relógio com fuso.** O `RelogioDeTeste` é montado com `Instant` ou `OffsetDateTime` com offset explícito (ex.:
    `2026-11-01T02:59:59Z`, que são 23:59:59 de 31/10 em Brasília), nunca com `LocalDateTime` sem fuso. As classes que
    dependem do relógio passam com a JVM em `UTC` e em `America/Sao_Paulo` (CA11c.20).
  - **Fora do escopo:** a pendência do teste intermitente `test_limite_novo_ainda_estourado_avisa_de_novo_uma_vez`
    (§24 do Python) não é da Central.
- **D18. Paridade** (`scripts/paridade/paridade_central.py --parte c`).
  - **Faixa 19150-19199.**
    - Central falsa 19151, Anthropic falsa 19152, Evolution falsa 19153, transcritor 19154 (só para a recusa de
      endereço);
    - Python 19160 e Java 19170;
    - banco e jar em `C:\Temp\par11c\`.
  - **Por que essa faixa:**
    - a D13 da 11b reservou 19100-19199, mas o script só usa a base 19100 e os endereços 19101-19104, 19110 e 19120.
      Escolhe-se 19150-19199, livre dentro da faixa, e a reserva da parte b passa a 19100-19149;
    - no script, a `FAIXA` passa de `base + 99` para `base + 49` nas partes b e c. A parte a fica em 19000-19099, e o
      ATENDIMENTO segue em 19200-19299;
    - a `central_falsa.py` já aceita 19000-19199 e não muda o `assert`.
  - **Os dois lados.** O Python sobe da extração do D2 com o `.venv` do repo Python, e o Java sobe do jar.
  - **Ambiente:**
    - `CENTRAL_NUMERO` vazio, e o dono vem do `MEU_NUMERO=5500000000001`. Assim, as rotinas não sobem
      (`lembretes_configurados` é falso) e não poluem os pedidos;
    - token `tok-sintetico-paridade-central-0001`;
    - fuso America/Sao_Paulo.
  - **Hora:** o "hoje" é o relógio real dos dois processos, que a paridade não controla. Por isso:
    - os casos usam datas fixas (passado `2020-01-15`, futuro `2099-01-15`, lembrete `2099-01-15T08:00`);
    - os casos de padrão comparam a data que cada lado preencheu, igual nos dois;
    - a parte c recusa rodar entre 23:50 e 00:10 de São Paulo, para os dois lados verem o mesmo dia.
  - **Regressão:** as partes a e b voltam a rodar contra o Python `2615734`. O `tools` passa a ser comparado inteiro, com
    as 37, e sai o filtro "sem as 5 da 11b". A parte b continua com a janela das 08:00 às 21:59.
- **D19. Herdado.**
  - Nenhuma tabela nova nem migração: as ferramentas só falam HTTP e leem `numero` e a conversa (garantia 2).
  - O webhook sempre devolve 200, e a falha vira `tool_result` com `is_error` (garantia 4).
  - O envio da resposta sai sob o lock (garantia 9).
  - O `Clock` é a única fonte de hora.
  - Sem `X-Dry-Run`: o Python não usa (D2 da 46, D6 da 47 e D8 da 48).
- **D20. O que o Python decidiu e não aplicou continua não aplicado** (§6 do doc de porte).
  - A unificação dos validadores fica de fora.
  - O `_separar` do `central_lancar` continua aceitando `12.34.56` como `123456`. O Java da 11a já reproduz isso e
    continua igual.

## Escopo

- **`central/`, código novo:**
  - `ValidadoresDaCentral`, com os validadores do D8;
  - `ResultadoDeEscrita` (D7);
  - `ContasDaCentral`, com as três ferramentas da 46;
  - `EdicoesDaCentral`, com as cinco da 47;
  - `InvestimentosDaCentral`, com as oito da 48.
- **`central/`, código alterado:**
  - `TurnoDaCentral` (`hoje`, D5) e `GravacaoNaCentral` (método, D4);
  - `ClienteDaCentral`: PUT, PATCH e DELETE com os cabeçalhos do D4, e `null` explícito no corpo;
  - `TextoDoErro` (D6);
  - `ConsultasDaCentral` (corte, resumo e catálogo, D10 e D11) e `PendenciasDaCentral` (texto dos itens, D11);
  - `FerramentasDaCentral`, com os 16 executores novos e a passagem do `Clock` ao turno.
- **Recursos:** `src/main/resources/central/ferramentas.json` com as 37 (D16) e `docs/contrato/integracao-openapi.json`
  com o SHA `456adc58…` (D3).
- **Testes:**
  - os portes da seção "Testes exigidos" (D21);
  - a `CentralFalsa` responde a PUT, PATCH e DELETE em caminhos com id;
  - o validador do contrato portado do `test_contrato_central.py` passa a cobrir PUT, PATCH, DELETE sem corpo e `null`;
  - os testes do D11 são ajustados, e o `casos-python.json` é regerado.
- **Scripts:**
  - `paridade_central.py --parte c`, com a faixa do D18 e a `FAIXA` de 50;
  - `central_falsa.py`, com as rotas e os erros novos (sugestões de ativo, `Nada mudou`, `tipo_incompativel`, RN-52,
    RN-59 e outros);
  - `anthropic_falsa.py`, com os casos `central-c-*`;
  - `exportar_ferramentas_central.py`, `gerar_fixtures_central.py` e `subir_python*.py` com a raiz do D2;
  - `scripts/paridade/README.md`.
- **Documentos:**
  - `docs/pendencias.md`, com as decisões desta spec;
  - `docs/poc-medicao.md`, com a seção "Fatia 11c";
  - `CLAUDE.md`, com o caminho do repo Python do D2.

## Fora do escopo

- Qualquer mudança no repo Python ou no da Central: nem checkout, nem worktree, nem commit (D2).
- Mudança de contrato e aviso a outra sessão (`/abner:contrato`, `SendMessage`).
- `X-Dry-Run`, cadastro de ativo, importação da B3, tela no painel e eval novo.
- A unificação dos validadores e a mudança no `_separar` (D20).
- Mudança no `central_revisao`, nas rotinas de lembretes e revisões, no `central_carteira` e no `central_lancar`, além
  do D4 e do D6.
- Tabela, migração e rota HTTP nova.
- O teste intermitente do §24 do Python.

## Arquivos e interfaces

- **Validadores** (`central/ValidadoresDaCentral`, todos `static`, lançando `ErroCentral`):
  - `String conta(JsonNode)`, `String escopo(JsonNode)` e `String valorDaConta(JsonNode, String quem)`;
  - `long idDoItem(JsonNode, String oQue, String consulta)`;
  - `String textoLivre(String nome, JsonNode, int limite, boolean variasLinhas)`;
  - `boolean booleano(String nome, JsonNode)`;
  - `void camposAceitos(Map<String,JsonNode>, Set<String>)` e `List<String> limpar(JsonNode, List<String> permitidos,
    Map<String,JsonNode> campos)`;
  - `String ativo(JsonNode)`, `String sinal(JsonNode)` (`zero`, `negativo` ou `null`) e `String grandeza(String nome,
    JsonNode, boolean reais)`;
  - `String dataNaoFutura(JsonNode, LocalDate hoje)`, `String dataOuHoje(JsonNode, LocalDate hoje)` e `String
    subtipo(JsonNode)`;
  - `boolean informado(JsonNode)`.
- **Resultado:** `ResultadoDeEscrita.de(Gravado, String vazio)`.
- **Gravação e turno:**
  - `GravacaoNaCentral.gravar(String metodo, String caminho, String rotulo, Map<String,Object> corpo)`. A sobrecarga
    antiga, sem método, chama com `"POST"`;
  - `TurnoDaCentral.novo(String mensagemId, Clock relogio)`, com `final LocalDate hoje`.
- **Constantes**, iguais às do Python:
  - `ESCOPOS_CONTA`, `LIMITE_CONTA` (100), `LIMITE_DESCRICAO` (200), `LIMITE_LOJA` (80), `LIMITE_CATEGORIA_CONTA` (80),
    `LIMITE_NOME_CONTA` (100), `LIMITE_TEXTO_CURTO` (100) e `LIMITE_OBSERVACAO` (1000);
  - `LIMPAR_LANC`, `LIMPAR_PEND` e `LIMPAR_MOV`;
  - `TIPOS_MOVIMENTACAO`, `TIPOS_DA_CONSULTA` (com `APORTE`, `RETIRADA` e `EVENTO`) e `SUBTIPOS_PROVENTO`;
  - `LIMITE_ATIVO` (120), `LIMITE_SUBTIPO` (40), `LIMITE_MOVIMENTACOES` (50) e `CASAS_DA_GRANDEZA`
    (8, 6, 2 e 2).
- **Rotas da Central usadas pela primeira vez**, todas no OpenAPI:

  | Método | Rota |
  |---|---|
  | GET | `/contas-orcamento` |
  | POST | `/contas-orcamento`, `/contas-orcamento/ajustar` e `/contas-orcamento/encerrar` |
  | PATCH | `/lancamentos/{id}`, `/pendencias/{id}` e `/movimentacoes/{id}` |
  | DELETE | `/lancamentos/{id}` e `/movimentacoes/{id}` |
  | POST | `/compras/{id}/comprar`, `/movimentacoes` e `/snapshots` |
  | GET | `/movimentacoes`, `/carteira/simular-aporte` e `/independencia` |
  | PUT | `/saldos-manuais` |

- **Banco:** só leitura (`numero` e a conversa). Nenhuma migração e nenhum número reservado.
- **Testes:** `ca11c_N_...`, com `// port: <arquivo>::<teste>` nos portados. As classes ficam em `agentes/`, junto das
  da 11a e da 11b: `CentralContasTest`, `CentralContasQaTest`, `CentralEdicoesTest`, `CentralEdicoesQaTest`,
  `CentralInvestimentosTest`, `CentralInvestimentosQaTest` e `CentralContrato11cTest`.

## Critérios de aceite

- **CA11c.1 Travas** (D2, D18, D19).
  - Na suíte inteira e na paridade, nenhum pedido sai do loopback. Todo pedido à Central aparece no registro da
    `CentralFalsa` ou da `central_falsa.py`, e nenhum caso chama a Evolution real.
  - `paridade_central.py --parte c` termina com erro, antes de subir qualquer lado, em cada um destes casos:
    - `CENTRAL_URL`, `ANTHROPIC_BASE_URL`, `EVOLUTION_URL` ou `TRANSCRITOR_URL` fora de 19151-19154;
    - falta `--raiz-python` ou o SHA do `central.py` ou do OpenAPI da raiz não bate (D2);
    - a hora está entre 23:50 e 00:10 de São Paulo.

    Ele também não lê `.env`.
  - Nenhuma tabela nova: o schema do banco de teste é igual ao `schema-python.sql` antes e depois da suíte.
  - Nenhum dado real: o token é sintético e os números são `55000000000xx`.
- **CA11c.2 Contrato** (D3).
  - `docs/contrato/integracao-openapi.json` tem o SHA-256 `456adc58e8b44abc561e4691f1e0460deaec5b2a14a9a9f635a39c01dd9e975f`
    e `info.version` igual a `1`.
  - O validador portado aceita cada pedido que as 37 ferramentas montam. Confere método, caminho, query, campos do corpo
    (com `null` só onde o schema aceita), `Idempotency-Key` em POST, PUT, PATCH e DELETE, e DELETE sem corpo.
  - O validador aponta um PATCH, um PUT e um DELETE fora do contrato.
  - O OpenAPI tem `id` e `gerado` em `LancamentoConsulta`, `id` em `ItemCompraConsulta` e `ativos` no catálogo
    (`test_ca47_9_*` e `test_ca48_11_*`).
- **CA11c.3 Oferta e ordem** (D13, D16).
  - Na conversa do dono no número principal, com o agente com `central`, são oferecidas as 37, na ordem do D16. O
    `tools` recebido pela Anthropic falsa é igual ao recurso, byte a byte.
  - Cada propriedade de cada `input_schema` é aceita pela assinatura do executor.
  - O `exportar_ferramentas_central.py conferir` passa.
  - No ATENDIMENTO, nenhuma das 16 existe. Sem o grupo `central`, nenhuma é oferecida.
- **CA11c.4 Só na conversa do dono** (D13). Para cada uma das 16, chamadas direto com argumentos inválidos, a recusa é a
  do `_conferir` (`central.py:208-214`), sem nenhum pedido:
  - de outro contato, de grupo, do dono por outro número do bot e de LID sem alt;
  - com `CENTRAL_NUMERO` inválido;
  - sem URL ou sem token.

  Pelo laço, o `tool_use` delas fora do dono volta `Erro: a ferramenta <nome> não está habilitada neste agente.`.
- **CA11c.5 `_gravar` com método** (D4).
  - `central_lancamento_excluir(id=12)` manda `DELETE /api/v1/integracao/lancamentos/12` com `Idempotency-Key:
    <id>:1`, sem corpo, sem `Content-Type` e sem `Content-Length`.
  - `central_saldo_manual` manda PUT, e os editar mandam PATCH, com `Content-Type: application/json`.
  - No mesmo turno, PATCH e DELETE no mesmo id, depois de timeout, usam chaves diferentes. PUT, PATCH e DELETE não
    dividem chave, e o mesmo corpo em métodos diferentes tem assinaturas distintas.
  - A retentativa de DELETE depois de timeout reusa a chave.
  - As escritas da 11a e da 11b continuam com as mesmas chaves e os mesmos pedidos de antes (regressão verde).
- **CA11c.6 `Turno.hoje`** (D5), com o `RelogioDeTeste` em instantes com fuso.
  - Em `2026-12-01T02:00Z`, que são 23:00 de 30/11 em Brasília, o `aPartirDe` padrão é `2026-11` e a `data` padrão é
    `2026-11-30`, no ajustar, no criar, na compra, na movimentação, no saldo e no snapshot.
  - Um turno começado em `2026-11-01T02:59:59Z` e retentado em `2026-11-01T03:00:01Z`, depois de timeout, mantém a data
    `2026-10-31` e a mesma chave (`test_v1_hoje_congelado_*` e `test_ca48_9_retentativa_depois_da_meia_noite_*`).
  - Data de amanhã em Brasília é recusada como futura, em todas as escritas que têm `data`, com a mensagem de
    `:1528`.
  - O `_lembrar_em` continua com o "agora" vivo.
- **CA11c.7 Erros da Central** (D6).
  - 422 `ativo_desconhecido` devolve `Sugestões da Central: ...`, ou `nenhuma`, e a ordem de perguntar.
  - `conta_existente` e `lancamento_gerado` trazem a orientação do D6, também numa escrita da 11a.
  - `tipo_incompativel`, `tipo_invalido`, `importada_b3`, `valor_invalido`, `ajuste_vazio`, `competencia_invalida` e
    `lista_sem_categoria` devolvem a `mensagem`. Os `regra_negocio` RN-45, 48, 52, 59 e 117 a 119 devolvem a `mensagem
    (código: RN-n)`.
  - 401, 404 de id inexistente, 429, 4xx sem corpo e 409 de outro erro seguem o D5 e o D7 da 11a.
- **CA11c.8 Resultado das escritas** (D7).
  - Gravado, replay (`Idempotent-Replay`, sem diferenciar maiúsculas), 409 `chave_reutilizada` com original bom, sem
    `descricao` ou malformado, e 200 sem `descricao` dão os textos exatos do D7.
  - "Nada mudou: ...", `nada mudou`, `  — Nada mudou` e "Nada mudou" em replay voltam como vieram.
  - "Valor: nada mudou" no meio do texto **não** esconde a chave.
- **CA11c.9 Validadores** (D8), com as mensagens exatas, sem nenhum pedido:
  - **Id:**
    - `0`, `-1`, `True`, `1.5`, `"1/../2"`, `"abc"`, 2^63 e `None` são recusados;
    - `" 12 "`, `12.0` e 2^63-1 passam, e o caminho só tem dígitos.
  - **Textos:**
    - surrogate solto e `Cc` são recusados em cada texto livre;
    - quebra de linha só passa em `obs` e `observacao`;
    - os limites contam UTF-16: o limite exato passa, um a mais é recusado, e um emoji conta como dois;
    - texto de outro tipo (número, lista) é recusado.
  - **`limpar`:** malformado, fora do enum, de outra ferramenta e em conflito com valor são recusados. Uma string só, os
    repetidos e os brancos são aceitos, e o valor em branco do mesmo campo não conta como conflito.
  - **Valores:**
    - `_valor_da_conta`: `2.300` vira `2300`, `1.234.567` vira `1234567`, `0.300` vira `0.3`, `280,50` vira `280.5` e
      `R$ 1.234,56` vira `1234.56`. `12.34.56` e `1,234` são ambíguos, e zero e negativo dão `deve ser maior que zero`,
      sem citar DESPESA/RECEITA;
    - `_grandeza`: `1.000` é ambíguo em quantidade, preço e taxas. As casas são 8, 6, 2 e 2. `-2.300` diz
      `negativo`, e não ambíguo. Taxas zero dão `sem taxa: omita o campo (ou use limpar na edição)`.
  - **Ativo e subtipo:**
    - `bbas3` vira `BBAS3`, e `banco do brasil`, `PETR-4` e textos acima de 12 caracteres vão como vieram;
    - o subtipo fora da lista é recusado, com a lista na mensagem.
- **CA11c.10 Gastos fixos** (spec 46: `test_spec46_*` e `test_qa_spec46.py`).
  - `central_contas` faz `GET /contas-orcamento`, com `competencia` validada, e devolve `<texto>\n\nDados: ...`.
  - `central_conta_ajustar({"conta":"luz","valor":"280","escopo":"mes"})` manda
    `{"conta":"luz","valor":"280","aPartirDe":"<mês do turno>","escopo":"MES"}`.
  - A validação local do CA46.3 recusa sem rede: sem conta, sem valor nem dia, dia fora de 1 a 31, dia `0` com valor,
    escopo inválido, `aPartirDe` malformado, campo desconhecido e dia com `MES`.
  - O encerrar sem `aPartirDe` é recusado com o texto de `:1231-1234`.
  - Pedidos equivalentes (omitido ou explícito, `"2.300"` ou `"2300"`) reusam a chave depois de timeout. Ajustar e
    encerrar na mesma conta não dividem chave.
- **CA11c.11 Edições** (spec 47: `test_spec47_*` e `test_qa_spec47.py`).
  - O editar lançamento manda o PATCH só com os informados e com os `null` do `limpar`.
  - O excluir manda o DELETE.
  - O editar pendência manda o PATCH com o título (1 a 200), a prioridade normalizada, o prazo, a observação de várias
    linhas e o `lembrarEm` com fuso como veio, sem fuso em São Paulo e no passado recusado.
  - O criar conta manda os obrigatórios e os padrões. O `ateMes` igual passa, o anterior é recusado, e `recorrente:
    false` vai no corpo.
  - O comprar manda `valorPago` e `dataCompra` padrão. `geraLancamento: false` vai no corpo.
  - "Nada a alterar" aparece em cada editar sem campo, e `limpar` só de brancos conta como nada.
- **CA11c.12 Movimentação** (spec 48: CA48.1).
  - Qualquer par das 3 grandezas serve, as três vão juntas, e uma só é recusada com o texto de `:1566-1570`, que manda
    perguntar e não estimar.
  - Uma grandeza zerada não conta como informada.
  - PROVENTO, APLICACAO e RESGATE sem valor são recusados, e com quantidade ou preço também.
  - O subtipo fora de PROVENTO é recusado, e em minúsculas sobe em maiúsculas.
  - O tipo em minúsculas é normalizado.
  - A data de hoje e as do passado passam, e as do futuro são recusadas.
  - O corpo sai em JSON UTF-8 válido, com ativo Unicode.
- **CA11c.13 Consulta, edição e exclusão de movimentação** (CA48.2 a CA48.4).
  - **Consulta:**
    - os filtros vão na ordem do D9;
    - `limite` 1 e 50 passam, e 0, 51 e `"x"` são recusados;
    - `desde` depois de `ate` é recusado;
    - a data futura é aceita, porque só filtra;
    - os tipos da tela (`APORTE`, `RETIRADA`, `EVENTO`) são aceitos;
    - o ativo Unicode chega codificado pelo `quote_plus`;
    - `editavel: false` e `motivo` chegam nos dados.
  - **Edição:**
    - o `tipo` igual ao atual é recusado antes do id;
    - sem a `data`, nenhuma data padrão é preenchida;
    - a edição valida os mesmos campos do lançar e não zera o que não foi pedido.
  - **Exclusão:** sem corpo, e com argumento a mais dá `unexpected keyword argument` sem pedido.
- **CA11c.14 Saldo, snapshot, simulação e independência** (CA48.5 a CA48.7).
  - **Saldo:**
    - `"0"`, `"0,00"`, `"R$ 0"`, `0` e `0.0` vão como `"0"`;
    - `"-0"` e os negativos são recusados com `zero vale: resgate total`;
    - saldo zero com ativo vazio recusa o ativo primeiro.
  - **Snapshot:** `atualizarCotacoes` `"true"` ou `1` é recusado, nulo vira `true` e `false` é respeitado.
  - **Simulação:** `GET /carteira/simular-aporte?valor=3000` para `"3.000"`, e sem valor dá o texto de `:1683`.
  - **Independência:** `GET /independencia` sem query. Nenhuma das duas consome chave.
- **CA11c.15 Corte por item inteiro** (D10).
  - Com 5.000 itens, os dados têm JSON ≤ 6.000 pontos de código, são um prefixo dos itens e terminam com ` (<n>
    itens não mostrados: refine a busca)`. Nenhum id sai partido.
  - Uma lista curta não leva nota.
  - Duas listas dividem a folga em ordem, e uma lista com escalares grandes mantém os ids inteiros.
  - Uma resposta sem itens, vazia ou com lista na raiz não estoura.
  - O CA16.6 da 11a passa a esperar a nota, e não mais `… (cortado)`, nas consultas com listas.
- **CA11c.16 Ferramentas existentes** (D11).
  - O cabeçalho das tarefas do `central_resumo` e o texto dos itens do `central_pendencias` são os novos.
  - O `central_catalogo` lista os ativos no formato do D11 e ignora os ativos malformados.
  - As descrições do recurso batem com o Python, e `casos-python.json` regerado passa.
- **CA11c.17 Idempotência** (D14, garantia 7).
  - Escritas diferentes no turno numeram `:1`, `:2` e `:3`, em ordem, e a recusa local não gasta número.
  - 429 e 5xx mantêm a chave, e 422 libera.
  - Dois turnos concorrentes, com threads reais, não misturam chaves.
  - Uma mensagem sem id dá chave aleatória a cada chamada, e um id estranho vira o hash ASCII.
  - A reentrega do webhook repete as chaves.
- **CA11c.18 Falhas** (D4 da 11a).
  - Timeout, queda, 5xx com ou sem JSON e 200 com corpo que não é objeto, nas 13 escritas, dão o aviso de "pode ter sido
    gravado; não repita sem conferir".
  - Nas 4 leituras, nunca dizem gravado, e 404 dá `Essa consulta ainda não está disponível na Central.`.
  - Conexão recusada diz que nada foi enviado. 3xx não é seguido.
  - Pelo laço, cada uma das 16 com cada falha de `FALHAS` e com argumento de tipo errado vira `tool_result` com
    `is_error`.
  - O webhook responde `200 {"ok": true}`.
- **CA11c.19 Token e log** (D15, garantia 5).
  - O token ecoado (inteiro, em pedaço de 8 ou mais, ou escapado), no sucesso, na leitura, na recusa de conversa, no
    valor ou no id recusado e nos erros de rede e de status, nunca volta ao modelo.
  - Com o log em `DEBUG` (inclusive `org.apache.hc`), o token não aparece no log.
  - O log leva `/lancamentos/{id}` e `/movimentacoes/{id}`, sem id nem valores.
- **CA11c.20 Lições de teste** (D17).
  - Nenhum teste da 11c tem espera em laço: um `grep` por `while` com `sleep` ou `onSpinWait` em `src/test` da 11c não
    acha nada.
  - Os testes com relógio usam instantes com offset.
  - As classes de `CentralContas*`, `CentralEdicoes*` e `CentralInvestimentos*` passam com `-Duser.timezone=UTC` e com
    `-Duser.timezone=America/Sao_Paulo`.
- **CA11c.21 Paridade** (D18).
  - `paridade_central.py --parte c` termina com `TOTAL DIFERENÇAS: 0`.
  - As partes a e b, rodadas de novo contra o Python `2615734` com o `tools` inteiro, também terminam com `TOTAL
    DIFERENÇAS: 0`.

## Testes exigidos

- **D21. Portados de `tests/agente/` do Python `2615734`**, contados por função `test_`, sem expandir o `parametrize`.
  Nenhum lê o guia.

  | Arquivo do Python | Funções | Portadas | Classe Java |
  |---|---|---|---|
  | `test_spec46_gastos_fixos.py` | 31 | 31 | `CentralContasTest` |
  | `test_qa_spec46.py` | 43 | 43 | `CentralContasQaTest` |
  | `test_spec47_edicoes_central.py` | 57 | 57 | `CentralEdicoesTest` |
  | `test_qa_spec47.py` | 61 | 61 | `CentralEdicoesQaTest` |
  | `test_spec48_investimentos_central.py` | 81 | 81 | `CentralInvestimentosTest` |
  | `test_qa_spec48.py` | 97 | 97 | `CentralInvestimentosQaTest` |
  | `test_contrato_central.py` (só as novas: 3 `ca46_8`, 4 `ca47_9`, `test_validador_aponta_patch_e_delete_fora_do_contrato`, 4 `ca48_11` e `test_validador_aponta_put_fora_do_contrato`) | 13 | 13 | `CentralContrato11cTest` |
  | **Total novo** | **383** | **383** | |

- **Testes já portados que mudam**, por terem mudado no Python:
  - `test_qa_central.py`: `test_com_central_habilitada_as_37_ferramentas_e_executores` e os parametrizados por `NOMES`
    e `ARGS`, com os 16 argumentos de exemplo do Python. No Java, eles iteram os executores do bean, como na D21 da 11a;
  - `test_spec16_consultas_central.py::test_ca16_6_lista_enorme_e_cortada_com_marca`, com o corte novo;
  - o validador de `test_contrato_central.py`;
  - os testes Java do D11.
- **Como portar:**
  - os `asyncio.gather` viram threads reais com `CountDownLatch` (D17);
  - o `caplog` vira o capturador de log da 11a;
  - o `relogio.definir(datetime(..., tzinfo=UTC))` vira o `RelogioDeTeste.definir(Instant)`;
  - o mock HTTP é a `CentralFalsa` no loopback, em porta efêmera.
- **O oráculo é o Python.**
  - Os textos, as mensagens, os corpos e as queries esperados saem do Python `2615734`, por dois caminhos:
    - os literais dos próprios testes portados;
    - o `casos-python.json`, que o `gerar_fixtures_central.py` regera da extração do D2 (com `relogio` de stub com
      fuso). Ele roda cada validador e cada executor novo, com a Central de mentira em memória, sobre uma tabela de
      entradas: tipos Python, bordas de UTF-16, milhar, sinal, ids e `limpar`.
  - O teste Java compara com o JSON gerado. Ninguém escreve à mão o que o Python devolveria.
- **Unitários** de `ValidadoresDaCentral`, `ResultadoDeEscrita` e do corte do D10, contra o `casos-python.json`.
- **Integração** (`TesteDeIntegracao`, profile `test`): pelo executor do bean e pelo laço, com a `AnthropicFalsa` da
  spec 10 e a `CentralFalsa`.
- **Dado sintético:**
  - dono `5500000000001`, outro contato `5500000000077`, grupo `120363000000000077@g.us` e token
    `tok-sintetico-central-0001`;
  - ids 3, 7, 12 e 31, ativos `BBAS3` e `CDB Inter`, categoria `Moradia` e valores inventados.

## Verificação ponta a ponta

- **Suíte:**
  - `python scripts/suite.py tudo` verde, sem regressão nas specs 01-12b;
  - `./mvnw.cmd -q -B test -Dtest='br.com.confirmia.assistente.agentes.Central*Test' -Duser.timezone=UTC` e de novo com
    `-Duser.timezone=America/Sao_Paulo` (CA11c.20).
- **Preparação**, fora dos repos:
  - `git -C C:\Git\pessoal\assistente-py archive 2615734 | tar -x -C C:\Temp\par11c\python`;
  - `ASSISTENTE_PY_RAIZ=C:\Temp\par11c\python`;
  - o OpenAPI copiado por `git show` (D3), com o SHA conferido;
  - o `exportar_ferramentas_central.py escrever --todas` e, depois, o `conferir`.
- **`scripts/paridade/paridade_central.py --parte c --raiz-python C:\Temp\par11c\python`:**
  - **Portas:** Central falsa 19151, Anthropic falsa 19152, Evolution falsa 19153, transcritor 19154, Python 19160 e
    Java 19170. Banco `C:\Temp\par11c\par.db`, cópia do mesmo seed por lado, recusando `memoria.db*`.
  - **Ambiente:**
    - `CENTRAL_URL=http://127.0.0.1:19151`, `ANTHROPIC_BASE_URL=http://127.0.0.1:19152`,
      `EVOLUTION_URL=http://127.0.0.1:19153` e `TRANSCRITOR_URL=http://127.0.0.1:19154`;
    - `CENTRAL_NUMERO` vazio e `MEU_NUMERO=5500000000001`;
    - `CENTRAL_TOKEN=tok-sintetico-paridade-central-0001`.

    Recusa rodar fora disso e entre 23:50 e 00:10 de São Paulo.
  - **Antes de subir:**
    - o SHA do OpenAPI é igual nos dois repos e é `456adc58…`;
    - o SHA do `central.py` da raiz é `9613464a…`;
    - o `conferir` das 37 passa.
  - **Casos.** Cada caso é um `#caso:central-c-<nome>`, com `wa_msg_id` `PAR-c-<nome>`.
    - **Sucesso:** das 16 ferramentas, com os `ARGS` do `test_qa_central.py`.
    - **Padrões:** omitidos e explícitos equivalentes.
    - **Escritas:** duas na mesma resposta. PATCH e DELETE no mesmo id. PUT do saldo zero.
    - **`limpar`:** com lista, com string e em conflito.
    - **Recusas locais**, uma por regra de validação: id, texto UTF-16, surrogate, milhar, sinal, casas, 2 de 3,
      subtipo, tipo no editar, `desde` > `ate` e data `2099-01-15`.
    - **Erros da Central:** os 422 do CA11c.7, com `ativo_desconhecido` com e sem sugestões.
    - **"Nada mudou":** em 200 e em replay.
    - **Idempotência:** 409 `chave_reutilizada` com original bom, sem descrição e malformado. Replay.
    - **Retentativa:** depois de 429, e depois de timeout (a falsa dorme 11 s), com a mesma chave, inclusive o DELETE.
    - **Falhas:** 5xx, queda, 302 e 200 HTML, em escrita e em leitura.
    - **Corte:** lista de 5.000 movimentações e duas listas.
    - **Catálogo:** com ativos.
    - **Resumo:** com tarefas, para o cabeçalho novo.
    - **Pendências:** `central_pendencias`, para o texto novo dos itens.
    - **Token:** eco do token.
    - **Conversa:** de outro contato e de grupo pedindo as novas.
  - **Compara:**
    - os pedidos à Central: método, alvo cru, `Authorization`, `Idempotency-Key`, `Content-Type`, `Content-Length` e os
      bytes do corpo, cada um também pelo validador do contrato;
    - os `tool_result` (`content` e `is_error`);
    - o `tools`, inteiro;
    - os `sendText` da Evolution falsa;
    - as tabelas `mensagem`, `mensagem_enviada` e `uso`.

    Normaliza só o carimbo de hora do prompt. Imprime `TOTAL DIFERENÇAS: N`, que tem que ser 0.
- **Regressão:** `paridade_central.py --parte a` e `--parte b` (a b na janela das 08:00 às 21:59), com a mesma raiz e o
  `tools` inteiro, dão `TOTAL DIFERENÇAS: 0`.
- **`docs/poc-medicao.md`, seção "Fatia 11c: gastos fixos, edições e investimentos da Central"**, com:
  - a suíte e a paridade c, a e b (passos e diferenças);
  - o tamanho (linhas de produção sem comentário contra ~460 de lógica e ~400 de schema do Python);
  - os 383 portados e os ajustados, contra os novos;
  - os achados (QA, revisor e paridade);
  - a tabela de etapas com relógio e tokens;
  - o fator por linha, comparado com as fatias 11a e 11b.
- **Sem deploy:** o Java não sobe para a VPS. O teste real ("a luz desse mês vai ser 280", "comprei 10 BBAS3 a 27,50" e
  desfazer) continua sendo do dono, no WhatsApp, contra o Python em produção.
