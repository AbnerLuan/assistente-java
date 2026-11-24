# 26 — agentes e central: encaixe da Central sem `new`, registro declarativo, configuração tipada

## Objetivo
`central` (`docs/auditoria/central.md`) e a ponta de `agentes` que a usa têm achados tipo 3 de bom retorno: `FerramentasDaCentral`
cria sete colaboradores com `new`, guarda o turno num `ThreadLocal` que repassa por `Supplier`, registra 37 ferramentas num método
de ~97 linhas, o `ClienteDaCentral` depende de `servicos` só para dar nome a uma exceção, `@Value` solto e `CentralVazia` nunca é
injetada. Esta spec resolve o que cabe **sem mudar nada observável**.

## Decisões
- **D1 (regra de ouro das specs 23+):** nenhuma mudança observável: HTTP, banco, **corpo enviado à API da Central** (inclusive
  o corpo de um reenvio com a mesma `Idempotency-Key`, byte a byte: central #1 fica como está), **prompt e ferramentas enviados à
  Anthropic** (textos e ordem), **o que é enviado ao dono no WhatsApp**, textos devolvidos ao modelo, níveis, origens e textos
  de log. Suíte, `ContratoDasRotas*Test` e golden verdes do começo ao fim; teste só muda `package`/`import` de classe movida.
- **D2 (ADR-001, parcial):** classes novas no pacote raiz de `central`, package-private. A divisão em `api/application/infra` e
  a API pública do módulo são da spec de estrutura da `central`.
- **D3 (turno explícito, central #17, **fica de fora**):** os testes chamam `executar(conversa, entrada)` na mesma thread entre
  `iniciarTurno` e `encerrarTurno` e provam o aninhamento (`CentralIdempotenciaTest`, `BaseDaCentral*`). Trocar o `ThreadLocal`
  por turno explícito muda a assinatura de `ExecutorDeFerramenta` (usada também por lembretes e histórico) e esses testes, e a
  spec proíbe alterá-los. O `ThreadLocal` passa a morar num bean próprio (`TurnosDaCentral`), com a mesma semântica
  (`desfazer` vê `null` fora de turno; escritas e contas veem um turno novo e aleatório).
- **D4 (ADR-010):** `@ConfigurationProperties("assistente.central")` (record, `@DefaultValue` igual ao antigo) só para o que
  tem padrão: só `timeout` (10s). Não é obrigatória, então não há placeholder sem valor a recusar. As três chaves da rotina
  (`tarefas-de-fundo`, `intervalo-das-voltas`, `prazo-no-desligamento`) **ficam em `@Value` no `RotinaDaCentral`**:
  `PrazoDoDesligamentoTest` lê por reflexão o `@Value` do construtor para provar o padrão de 20 s, e o teste não se altera. **`CENTRAL_URL`, `CENTRAL_TOKEN` e `CENTRAL_NUMERO` ficam no
  `Segredos`** (variável de ambiente crua tem precedência sobre a propriedade, `strip` e a `Condition` da rotina leem do mesmo
  jeito): migrar mudaria a regra de precedência (central #20 fica de fora).
- **D5 (ADR-009, laços fora):** `RotinaDaCentral` e `DisparoDeLembretes` **não** vão para um componente comum nem para o
  `ThreadPoolTaskScheduler` (central #27, agentes #23): "espera antes da 1ª volta", uma volta por vez, `stop(Runnable)` numa
  thread própria (as duas peças esperam em paralelo), interrupção após o prazo e o WARNING com o `%s` do prazo são provados por
  `RotinaLaco*`, `Rotina*Desligamento*`, `DesligamentoEmParaleloPecasTest`. Nada muda ali.
- **D6 (exceção do httpx, central #9):** o nome da exceção (`ConnectError`, `RemoteProtocolError`...) vai ao `log_servidor`
  (`"falha de conexão (X)"`); trocar a tabela por `catch` por tipo perderia o nome do log. Por isso a tabela **não é reescrita**:
  `NomesDeExcecaoHttpx` sai de `servicos` para `base.http` (movida, sem mudar uma linha da regra) e `central`, `servicos` e
  `atendimento` a usam de lá. Some a dependência `central` → `servicos`; os textos ao modelo e ao log são os mesmos.
- **D7 (testes da Central em `test/agentes`, ADR-012, fora):** `BaseDaCentral*`/`BaseDaRotina*` estendem `BaseDoCerebro`
  (agentes): mover os 64 arquivos violaria "teste não estende base de outro módulo" e exige composição, não só `package`/`import`.
  Fica para o QA/spec de teste.
- **D8 (tipo 2 fora):** `PyValor`, `repr` ao modelo, `FromIsoFormat`, `json.loads`/`quote` do Python, mensagens de vínculo de
  argumentos (`argument after ** must be a mapping`), `TextoDaCarteira` etc. (central #4-#8, #10-#14) são do lote FI-6.

## Escopo
1. **Código morto:** apagar `agentes/CentralVazia` (nunca injetada: `FerramentasDaCentral` tem a mesma condição e o `@Primary`);
   tirar o `@Primary` e corrigir o javadoc de `CentralDoCerebro`/`FerramentasDaCentral` (sem "padrão vazio da spec 10").
2. **`NomesDeExcecaoHttpx` → `base.http`** (D6); `ClienteDaCentral` deixa de importar `servicos`.
3. **`CentralProperties`** (record, D4): `ConfigDaCentral` deixa de usar `@Value` (a rotina fica, D4).
4. **`TurnosDaCentral`** (bean, o `ThreadLocal` e o `Marcador` saem de `FerramentasDaCentral`): `atual()`, `atualOuNovo()`,
   `iniciar(mensagemId)`, `encerrar(marcador)`.
5. **Colaboradores como beans** (`@Configuration` `ColaboradoresDaCentral`, só no PESSOAL): `GravacaoNaCentral`,
   `DesfazerNaCentral`, `ConsultasDaCentral`, `PendenciasDaCentral`, `ContasDaCentral`, `EdicoesDaCentral`,
   `InvestimentosDaCentral`, com os mesmos construtores (os testes constroem `GravacaoNaCentral` à mão).
6. **Registro declarativo:** `PermissaoDaCentral` (dono, número principal, `conferir`, `conversaPermitida`) e `ExecutoresDaCentral`
   (o mapa nome → executor numa tabela de uma linha por ferramenta, no lugar do método de ~97 linhas), mantendo a mesma ordem de
   registro, a mesma ordem vincular → conferir → executar e o mesmo troca-token no sucesso e no erro. `FerramentasDaCentral`
   fica só com o encaixe (`ferramentas.json`, `conversaPermitida`, turno).
7. **`TurnoDaCentral`:** `escritas`, `desfazeres` e `desfazerIncerto` privados, com métodos nomeados (central #19);
   `base`, `deterministico`, `hoje` e `pendentes` seguem visíveis (`TurnoHojeTest` e `GravacaoComMetodoTest` leem; esta por reflexão).
8. **Fuso:** um `ZoneId` `America/Sao_Paulo` em `central` no lugar das cinco cópias (central #29), mesmo valor.
9. **`ClienteDaCentral.chamar`:** quebrado em passos privados (enviar, traduzir falha de rede, interpretar a resposta), mesma ordem
   de logs e de exceções (central #30). Assinatura e corpo enviado intocados.
10. **Comentários** dos arquivos tocados: o que citava linhas do Python passa a dizer a regra.
11. ArchUnit e avisos regravados: **nenhuma base cresce** (`@Nullable` onde já havia `null`); `.claude/rules/java.md` e
    `docs/reestruturacao/progresso.md` atualizados.

## Fora do escopo
- Turno explícito (D3); laço comum e `TaskScheduler` (D5); `CENTRAL_URL/TOKEN/NUMERO` em properties (D4); reescrever a tabela de
  exceções (D6); mover os testes da Central (D7); tipo 2 (D8).
- `PyValor`, records de resposta, `RestClient`, `record Pedido` no cliente (#5, #22, #23), `ResultadoDeEscrita` unificado (#25),
  validação de inteiro unificada (#24), "está configurada" em três lugares (#21: regras e momento diferentes), memória do desfazer
  (#28), mapeamento de linha copiado (#26), `ExpurgoDiario` ↔ `central` (#31, spec de `nucleo`).
- `agentes`: o restante da auditoria (#1-#25, #27-#38) fica para a spec de `agentes`; aqui só `CentralVazia` e o javadoc da
  fronteira com a Central.
- Banco (#32-#34), tela/painel, qualquer mensagem enviada ao modelo, à Central ou ao dono.

## Arquivos e interfaces
- Criar (`central`): `CentralProperties`, `TurnosDaCentral`, `ColaboradoresDaCentral`, `PermissaoDaCentral`, `ExecutoresDaCentral`,
  `FusoDaCentral`.
- Mover: `servicos/NomesDeExcecaoHttpx` → `base/http/NomesDeExcecaoHttpx` (e `NomesDeExcecaoHttpxTest`, só `package`/`import`).
- Alterar: `FerramentasDaCentral`, `ConfigDaCentral`, `ClienteDaCentral`, `TurnoDaCentral`, `GravacaoNaCentral`,
  `DesfazerNaCentral`, `ConsultasDaCentral`, `LembretesDaCentral`, `RevisoesDaCentral`, `PendenciasDaCentral`;
  `agentes/CentralDoCerebro`; imports em `servicos/{EncaminhamentoHttp,TestadorDeServico}`, `atendimento/HttpDaEmpresa`.
- Apagar: `agentes/CentralVazia`.
- Sem rota, tabela, migração nem propriedade nova (as chaves e os padrões são os de hoje).

## Critérios de aceite
- **CA26.1** Dado qualquer chamada das 37 ferramentas `central_*`, quando executada, então o pedido à Central (método, caminho,
  query, `Idempotency-Key`, corpo byte a byte), o texto ao modelo e o erro são os de antes; o reenvio com a mesma chave leva
  o mesmo corpo.
- **CA26.2** Dado o registro declarativo, quando o contexto sobe no PESSOAL, então `executores()` tem os mesmos 37 nomes, na
  mesma ordem, e `ferramentas()` os mesmos 37 `JsonNode` (`CentralOferta*Test`); no ATENDIMENTO não há bean da Central.
- **CA26.3** Dado `iniciarTurno`/`encerrarTurno` aninhados, falha no laço ou chamada fora de turno, quando executados, então o
  turno restaurado e a chave são os de antes (`CentralIdempotenciaTest`, `TurnoEGravacaoTest`); `central_desfazer` fora de turno
  segue sem turno.
- **CA26.4** Dado `assistente.central.timeout`, quando o contexto sobe, então o valor e o padrão (10 s) são os de antes e `CENTRAL_URL/TOKEN/NUMERO` continuam lidos como antes
  (`CentralSubidaTest`, `Rotina*Test`).
- **CA26.5** Dado timeout, conexão recusada, queda no meio e resposta ilegível, quando o `ClienteDaCentral` falha, então o texto ao
  modelo, `ErroIncerto` vs `ErroCentral` e o log (nível, texto, nome da exceção) são os de antes (`CentralFalhasTest`,
  `CentralForaDoArTest`, `CentralTokenNoLogTest`).
- **CA26.6** Dado `central` e `servicos`, quando o ArchUnit roda, então `central` não importa `servicos` e `NomesDeExcecaoHttpx`
  dá os mesmos nomes (`NomesDeExcecaoHttpxTest`, `TestarServicoTest`).
- **CA26.7** Dado o contrato (`ContratoDasRotas*Test`) e o golden, quando rodam, então passam sem alteração.
- **CA26.8** Dado o ArchUnit e os avisos, quando regravados, então nenhuma linha de base cresce e a de `central` diminui.
- **CA26.9** Dado `FerramentasDaCentral`, quando contada, então fica com bem menos que as 357 linhas de antes (meta: cerca de 100) e
  `registrarExecutores` deixa de existir.

## Testes exigidos
- CA26.1, CA26.2, CA26.3, CA26.5 → os testes existentes de `agentes`/`central` (`Central*`, `Pendencias*`, `Revis*`, `Rotina*`,
  `TurnoEGravacaoTest`, `GravacaoComMetodoTest`, `CentralPedidoHttpTest`) sem mudar asserção.
- CA26.4 → `CentralSubidaTest`, `ConfigDaCentralTest`, `Rotina*Test`; um `CentralPropertiesTest` dos padrões (QA).
- CA26.2 → um teste novo (QA) que compara a lista de nomes registrados com a de `ferramentas.json`, na ordem.
- CA26.6 → `arquitetura/*`, `NomesDeExcecaoHttpxTest`. CA26.7 → `ContratoDasRotas*Test`, `golden/*`.
  CA26.8 → `arquitetura/*` e `scripts/ci_avisos.py`. CA26.9 → `wc -l`.

## Verificação ponta a ponta
- `./mvnw.cmd -q -B test` nos pacotes `agentes`, `central`, `conversas`, `webhook`, `servicos`, `atendimento`, `contrato`,
  `golden`, `arquitetura`; depois `python scripts/suite.py backend` uma vez.
- Depois do deploy: o dono pede uma consulta (`central_resumo`) e um lançamento de teste no WhatsApp; conferir a resposta, o
  lançamento na Central e que o log da subida não traz ERROR novo.
