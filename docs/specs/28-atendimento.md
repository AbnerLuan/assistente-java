# 28 — atendimento (pacote raiz): `Agendador` cortado, pedido ao provedor tipado

## Objetivo
O pacote raiz do ATENDIMENTO (`docs/auditoria/atendimento.md`, 55 classes) é o motor onde vivem as garantias 3, 5, 6, 7, 8 e 9. O
`Agendador` tem 1.175 linhas, 22 dependências e 33 `jdbc.sql` misturando laço, recuperação na subida, preparação do pedido,
conferências, envio e transferência automática; o pedido ao provedor atravessa o módulo como `Map<String, Object>` e o resultado
da preparação como `Object`. Esta spec corta o `Agendador` em classes de uma responsabilidade e tipa o pedido, **sem mudar nada
observável**. Os subpacotes (`assistente`, `envios`, `indicadores`, `painel`, `sugestoes`) são da spec 29.

## Decisões
- **D1 (regra de ouro das specs 23+):** nenhuma mudança observável: HTTP, corpo, status, banco (mesmo SQL, mesmas colunas, mesmas
  sentinelas `enviando`/`enviando:`), o que vai à Evolution, à Anthropic e ao endpoint/gateway da empresa (corpo **byte a byte**:
  atendimento #29 é tipo 1 até o dono responder a dúvida 1 da auditoria), tempos e ordem de efeitos do agendador. Suíte, contrato
  e golden verdes do começo ao fim; teste só muda `package`/`import` de classe movida (e ordem de chaves por `assertJsonIgual`).
- **D2 (corte do `Agendador`, ADR-009: nada de `@Scheduled`, nada de mudar concorrência):** é **extração de método para classe**. O
  corpo dos métodos não muda: mesma thread, mesmos locks (`locks.comLock` e `travas.comTrava` tomados nos mesmos pontos, nunca
  durante a chamada ao provedor nem ao "digitando"), mesma ordem de chamadas, cada `estado.emTransacao` no mesmo lugar (o
  `JdbcClient` participa da transação da thread, então o SQL pode morar em outro bean) e os mesmos logs.
- **D3 (o `Agendador` fica):** o nome `Agendador` é lido por `PrazosDoAtendimentoTest` (`getSimpleName` dos `SmartLifecycle`),
  `AchadosDaSubidaDoRevisorTest` (`getPhase`) e pelos subpacotes (`ENVIANDO`, `MARCA_AUTOMATICA`); os testes chamam `ciclo`,
  `processar`, `recuperarInterrompidos`, `bater`, `baterSePreciso`, `avisarRecuperadas`, `encerrar`, `ocupadas`. Por isso a
  `LacoDoAgendador` da auditoria **não nasce**: o próprio `Agendador` é o laço (ciclo de vida, threads por conversa, `encerrar`) e
  mantém a API pública e as constantes. `processar` vai para `ProcessamentoDaConversa` (senão o laço e o processamento formam um
  ciclo de beans).
- **D4 (logger):** as classes extraídas usam `LoggerFactory.getLogger(Agendador.class)`: o nome do logger sai nas linhas de log e
  quem as lê (operador, `grep`) não pode ver mudança. Trocar o nome do logger é da ADR-013.
- **D5 (SQL do agendador num repositório):** todo `jdbc.sql` do agendador vai para `RepositorioDePedidos` (infra do agendador:
  `atendimento_pedido`, as colunas de agendamento de `atendimento_conversa`, `meta` do batimento e as leituras/gravações de
  `mensagem` do envio), um método por consulta, **o texto do SQL idêntico**. As classes novas não têm `JdbcClient`. O `Long[]` que
  embrulhava o "nulo" de `ultima_msg_cliente_id` vira o record `UltimaDoPedido(Long id)`, devolvido em `Optional`.
- **D6 (união tipada, audit #2):** `sealed interface Preparacao permits Preparado, Automatica` no lugar do `Object`; "nada a pedir"
  continua sendo `null`.
- **D7 (pedido tipado, audit #12):** `PedidoAoProvedor` (record, com `Atendente`, `Cliente`, `Contexto`, `Mensagem`) é o que
  `MontagemDoPedido` devolve e o que o `Agendador` carrega até o provedor (`preparado.pedido().modo()` no lugar de
  `requisicao().get("modo")`). `paraMapa()` produz o mapa do contrato **com as mesmas chaves, a mesma ordem, os mesmos tipos
  (`Integer`, `Boolean`, `String`) e sem as chaves opcionais ausentes** (`nome`, `telefone`, `nome_whatsapp`); é chamado num lugar
  só, na borda `ProvedorDoAtendimento.chamar(PedidoAoProvedor, ...)`, que repassa o mapa aos clientes. **Os clientes
  (`ClienteDoEndpoint`, `ClienteDoGateway`, `EnvelopeDoGateway`, `IaNaNuvem`) e `ProvedorDoAtendimento.chamar(Map, ...)` continuam
  aceitando `Map`**: eles são a borda e os testes (oráculo 13a, `EnvelopeDoGatewayTest`, `EndpointSincronoTest`, `BaseDaEmpresa`,
  `Passo1ECicloTest`) alimentam-nos com pedidos incompletos ou arbitrários, que o record não representa e que a spec não deixa
  alterar. `Montado.pedido()` continua devolvendo o `Map` (`PortesDiversosTest`); o tipado é `Montado.tipado()`.
- **D8 (número do bot):** `canal(numeroId)` monta o `CanalDoNumero` antes do ramo `silenciosa` de `entregar` e antes da
  conferência de `transferirAutomatica` (antes, depois delas). Montar é `new CanalEvolution(...)`, sem rede nem efeito; a leitura
  do número (`achar`) continua uma por pergunta, na mesma posição.
- **D9 (por que ficam de fora):** ver "Fora do escopo".

## Escopo
1. **Cortar o `Agendador`** (`atendimento/`, só movendo; commit separado de qualquer mudança de lógica):
   - `RepositorioDePedidos` (D5).
   - `RecuperacaoNaSubida`: `recuperarInterrompidos`, `recuperarNaoEnviados`, `recuperarTransferencias`,
     `descartarAgendadosAntigos`, `interromper`, batimento (`bater`, `baterSePreciso`, `vivoEm`), `avisarRecuperadas`.
   - `PreparacaoDoPedido`: `preparar`, `prepararReal`, `prepararSombra`, `abrirPedido`, `semTelefone`, `Preparado`.
   - `ConferenciaDoEnvio`: `motivoDoDescarte`, `motivoDoEstado`, `jaDescartada`, `respostasNaHora` (a leitura
     `ultimaEDoCliente` é do `RepositorioDePedidos`).
   - `NumerosDoAgendador`: o único ponto em que o agendador lê o número do bot (`parado`, `canal`; no lugar de `numeroParado` e
     `canalDo`). Existe para o ArchUnit: com `RepositorioDeNumeros` e `Numero` espalhados pelas classes novas, a linha de base
     (violações de "só a raiz do outro módulo") cresceria de 311 para 317; concentrada num lugar, encolhe.
   - `EntregaDaResposta`: `entregar`, `enviarUma`, `enviarRespostas`, `enviarTransferencia`, `transferirSilenciosa`,
     `mensagemETransferencia`, `canalDo`.
   - `TransferenciaAutomatica`: `transferirAutomatica`, `aplicarAutomatica`, `depoisDaFalha`, `desmarcarAutomatica`.
   - `ProcessamentoDaConversa`: `processar` (o orquestrador de uma conversa) com `gravar` do resultado.
   - `Agendador`: ciclo de vida, `ciclo`, laços (`rodar`, `rodarRealertas`, `dormir`), `encerrar`, e métodos de uma linha que
     delegam (API pública e constantes inalteradas).
2. **`PedidoAoProvedor` e `Preparacao`** (D6, D7), com `MontagemDoPedido` montando o record na mesma ordem dos `put` de hoje.
3. **Só se não mudar comportamento (avaliado no fim; o que não couber fica nos "Fora"):** `chamar`/`chamarComando` do
   `ClienteDoGateway` sobre um único esqueleto; `ATENDIMENTO_LLM_CONCORRENCIA` lida num lugar só; `EmpresaNaoConfigurada` fora
   da produção.
4. Comentários dos arquivos tocados dizem a regra de negócio, sem citar `arquivo.py:linha`.
5. ArchUnit e avisos (Error Prone/NullAway) regravados: **nenhuma linha de base cresce**. `.claude/rules/java.md` e
   `docs/reestruturacao/progresso.md` atualizados.

## Fora do escopo
- Tipo 1 (#28-#32: JSON gravado no formato do `json.dumps`, corpo à empresa, `PythonTexto`, regex do Python, particularidades do
  httpx) e tipo 2 observável (#24 códigos de erro de rede, #25 logs, #26 filtro/valve do 404 do Starlette, #7 ordem de chaves
  das respostas do painel): ficam, à espera das dúvidas 1 a 3 da auditoria.
- BANCO (#33 a #37): `emTransacao` exposta, repositórios por tabela em `infra/`, SQLite, tempo em texto, sentinelas em colunas de
  outro significado. O SQL só muda de classe, nunca de texto.
- Os Maps de entrada dos clientes (D7); `IaNaNuvem.parametros` (JSON de terceiro); `Resultado` com 14 campos (#14);
  `CodigoDeErroHttp` comum (#15); `Canais.doNumero` (#16) e `Telefones` (#17), que tocam subpacotes ou classes da spec 29.
- Enums de estado/modo/ação (#11): valores gravados e lidos pelo painel; entram na spec de estrutura junto de `EstadoDaConversa`.
- `ComandosDoColaborador` (#8, #9) e `EstadoDaConversa` (#10): o corte pede a spec própria (reserva `resposta = 'enviando'`,
  `ON CONFLICT`, cada função uma transação) e mexe em classes que os subpacotes usam.
- Retenção e realertas em `TaskScheduler` (#18), `TarefaCancelada` (#19), `AtendimentoProperties` (#21), ganchos de teste (#22),
  `RuntimeException[]` do `ModuloAtendimento` (#20), ciclo `numeros` ↔ `atendimento` e dependências de `agentes`/`webhook` (#42 a
  #45): cada um muda tempo, cancelamento, formato de configuração ou limite de módulo; spec própria.
- Mover ou renomear testes e oráculos (#40, #41).

## Arquivos e interfaces
- Criar em `atendimento/`: `RepositorioDePedidos`, `RecuperacaoNaSubida`, `PreparacaoDoPedido`, `ConferenciaDoEnvio`,
  `EntregaDaResposta`, `TransferenciaAutomatica`, `ProcessamentoDaConversa`, `NumerosDoAgendador`, `Preparacao`, `Preparado`,
  `PedidoAoProvedor`.
- Alterar: `Agendador`, `Automatica` (implementa `Preparacao`), `MontagemDoPedido`, `ProvedorDoAtendimento`. `@Nullable`
  (JSpecify) nas classes novas onde há `null` de verdade.
- Sem rota, tabela, migração, propriedade nem dependência nova. Beans novos no mesmo perfil (`@NoPerfilAtendimento`): no PESSOAL
  continuam inexistentes (`SeparacaoDaNuvemNoPessoalTest`).

## Critérios de aceite
- **CA28.1** Dado o agendador (preparação, chamada ao provedor, envio, transferência automática, recuperação na subida,
  desligamento), quando roda, então a ordem dos efeitos, os locks, as marcas gravadas (`enviando`, `enviando:`,
  `interrompido`, `interrompido_no_envio`), os logs e os tempos são os de antes: a suíte do ATENDIMENTO (`Real06`, `Envio06`,
  `Sombra05`, `Passo1ECiclo`, `RecuperacaoNaSubida`, `Transferencia*`, `Concorrencia*`, `LimiteEmParalelo`, `Desligamento`,
  `CancelamentoNoEnvio`, `IdempotenciaESoDecidir`, `GatewayPeloAgendador`, `SincronoPeloAgendador`) passa sem alteração.
- **CA28.2** Dado o bean `Agendador`, quando o contexto sobe, então continua `SmartLifecycle` na fase `MAX_VALUE - 2100`, existe só
  no perfil ATENDIMENTO e expõe a mesma API pública e as mesmas constantes.
- **CA28.3** Dadas as classes do corte, quando lidas, então nenhuma tem `JdbcClient` nem `jdbc.sql` além de `RepositorioDePedidos`,
  e nenhuma passa de 400 linhas.
- **CA28.4** Dado o pedido ao endpoint da empresa (v1) e ao gateway (v2, em claro e cifrado), quando montado a partir do banco,
  então o corpo é **idêntico byte a byte** ao da spec 27 (`b5309ea`), nos casos com e sem nome, apelido, telefone do número,
  telefone brasileiro com e sem o nono dígito, mensagens de áudio/mídia/texto, janela de 24 h e `so_fora_do_horario`.
- **CA28.5** Dado `PedidoAoProvedor.paraMapa()`, quando comparado com o mapa que `MontagemDoPedido` montava, então chaves, ordem,
  tipos e ausências são iguais; a IA na nuvem (`IaNaNuvem`) recebe o mesmo mapa.
- **CA28.6** Dado o contrato (`ContratoDasRotas*Test`) e o golden, quando rodam, então passam sem alteração.
- **CA28.7** Dado o ArchUnit e os avisos, quando regravados, então nenhuma linha de base cresce.

## Testes exigidos
- CA28.1 → os testes do atendimento listados, sem mudar asserção; mais, para a garantia 9, `Envio06Test`/`CancelamentoNoEnvioTest`
  (envio sob o lock e o cancelamento no POST) e, para a 7, `RecuperacaoNaSubidaTest`/`IdempotenciaESoDecidirTest`.
- CA28.2 → `AchadosDaSubidaDoRevisorTest`, `PrazosDoAtendimentoTest`, `SeparacaoDaNuvemNoPessoalTest`.
- CA28.3 → teste novo (QA): `Agendador` e as classes do corte não importam `JdbcClient` (ArchUnit) e têm até 400 linhas.
- CA28.4 → comparação antes/depois pelo implementador (script descartável que grava o corpo de cada pedido com o código de
  `b5309ea` e com o novo; `diff` vazio) e, para ficar, teste novo (QA) com o corpo esperado em arquivo; `EndpointSincronoTest`,
  `EnvelopeDoGatewayTest`, `GatewayPeloAgendadorTest`, `CifraDoGatewayTest` (oráculos 12b/13a).
- CA28.5 → teste novo (QA): `PedidoAoProvedorTest` (ordem das chaves, tipos, ausência de `nome`/`telefone`/`nome_whatsapp`).
- CA28.6 → `ContratoDasRotas*Test`, `golden/*`. CA28.7 → `arquitetura/*` e `scripts/ci_avisos.py`.

## Verificação ponta a ponta
- `./mvnw.cmd -q -B test -Dtest='br.com.confirmia.assistente.atendimento.**.*Test'`, depois `contrato`, `golden`, `arquitetura`
  e `python scripts/suite.py backend` uma vez.
- Depois do deploy (só quando o PESSOAL e o ATENDIMENTO forem trocados, não nesta spec): uma conversa em modo sombra gera o pedido
  e o resultado no painel; uma em modo real responde, grava `mensagem_enviada` e a mensagem da IA; o log da subida mostra a
  recuperação como antes e não traz ERROR novo.
