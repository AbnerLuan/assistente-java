# 29 — atendimento (subpacotes): acoplamentos desfeitos, SQL fora do controller, trabalhador e ferramentas cortados

## Objetivo
Os subpacotes do ATENDIMENTO (`assistente`, `envios`, `indicadores`, `painel`, `sugestoes`; `docs/auditoria/atendimento-*.md`)
guardam o envio em massa, o envio pelo painel, os indicadores, a assistente técnica e as sugestões. Hoje `envios` depende de
`painel` e `sugestoes` de `indicadores`, controllers têm `JdbcClient`, três cópias do mapper `ResultSet -> Map` e três `SELECT *`
viram JSON/mapa, o `TrabalhadorDoEnvioEmMassa` tem 628 linhas e 18 `jdbc.sql` com linhas em `Map<String, Object>`, e
`FerramentasDaAssistente` junta registro, esquema, permissão e o SQL das sete ferramentas. Esta spec desfaz os acoplamentos e
corta essas classes, **sem mudar nada observável**.

## Decisões
- **D1 (regra de ouro das specs 23+):** nenhuma mudança observável: HTTP, corpo, status, banco (mesmo SQL, mesmas colunas, mesmas
  transações), o que vai à Evolution e à Anthropic, tempos e ordem de efeitos. Suíte, contrato e golden verdes do começo ao fim;
  nada de golden regravado. Teste só muda `package`/`import`/nome de classe movida.
- **D2 (o envio sob lock é do atendimento, não da tela; audit envios #8, painel #9):** `EnvioNaConversa` (raiz do `atendimento`)
  recebe de `EnvioPeloPainel`: `validarTexto`, `validarChave`, `enviarNaConversa`, `Recusa`, `STATUS` e a conferência da conversa e
  do número; `EsperaDoLockDoEnvio` e `EsperaDoLockReal` vão junto. `EnvioPeloPainel` fica com a reserva da chave (a regra da
  tela: `enviarPeloPainel`, `ResultadoPainel`) e delega. Mesmo corpo, mesma ordem (lock -> reserva -> trava -> canal ->
  registro), mesmo logger de erro. `painel` e `envios` usam a raiz; `envios` não importa mais `painel`.
- **D3 (sugestoes -> indicadores, audit sugestoes #7):** `ContagemDeTransferencias` (regra de transferências) vai para a raiz, ao
  lado de `Transferencias`; `indicadores` e `sugestoes` a usam de lá. Só movida.
- **D4 (um mapper, sem `SELECT *` virando JSON; audit painel #3):** o mapper genérico `ResultSet -> LinkedHashMap` (3 cópias) vira
  um só, `LinhaDoBanco`, na raiz. Os três `SELECT *` que viram resposta (`atendimento_config` na config do número, `p.*` na
  sugestão) passam a listar as colunas, **as mesmas e na mesma ordem da tabela no schema 17**: coluna nova no banco deixa de ir
  sozinha para a API. Os `record`s de saída da ADR-006 ficam de fora (ver "Fora do escopo"): o ganho (coluna nova não vaza)
  já vem da lista, e o `record` mudaria tipo/`null` dos campos que o painel lê.
- **D5 (SQL fora do controller, audit painel #5):** o SQL de `ConversasDoAtendimentoController`, `ConfigDoNumeroController`
  e `SugestoesController` vai para a classe de consulta do mesmo subpacote (`ConsultaDoPainel`, `ResumoDosNumeros`,
  `SaidaDaSugestao`/`ConsultasDeSugestao`), texto do SQL idêntico. Os controllers perdem o `JdbcClient` (a linha de base da
  regra 5 do ArchUnit encolhe).
- **D6 (trabalhador do envio em massa, audit envios #1, #3):** `RepositorioDoEnvioEmMassa` recebe todo o `jdbc.sql` do
  `TrabalhadorDoEnvioEmMassa` (texto idêntico); `record LoteDoEnvio` e `record ItemDoEnvio` (RowMapper) no lugar do `Map<String,
  Object>` e do helper `l(Object)`. É extração de método para classe: mesmas transações (`emTransacao` fica no trabalhador, o
  `JdbcClient` participa da transação da thread), mesma ordem, mesmos logs. A máquina do lote e do item fica no trabalhador
  (separá-la pediria expor a transação; fora).
- **D7 (ferramentas da assistente, audit assistente #8):** `FerramentasDaAssistente` fica como registro (nomes, esquema, permissão
  D11, `executar`, ganchos de teste, mesma API pública e constantes); cada uma das sete ferramentas vira uma classe do mesmo
  pacote (`FerramentaDaAssistente` interface com `nome`, `descricao`, `propriedades`, `obrigatorios`, `executar(args)`), com o
  SQL e a saída que tinha. O esquema continua `LinkedHashMap` na mesma ordem (é o que vai à Anthropic).
- **D8 (indicadores, audit indicadores #8):** só a leitura sai: `LeiturasDosIndicadores` (conversas, mensagens, eventos e o papel
  anterior ao período; SQL idêntico, o `numero_id` vira argumento) e os records `Msg`, `Evento`, `ConversaLinha` vão junto. O
  `Calculo` as chama na mesma ordem de antes. O cálculo puro sobre records e a `SaidaDosIndicadores` ficam de fora.

## Escopo
1. D2 e D3 (movimentos, em commits separados de qualquer mudança de lógica).
2. D4 e D5 (mapper único, colunas explícitas, SQL dos controllers nas consultas).
3. D6 (repositório e records do envio em massa).
4. D7 (ferramentas).
5. D8 se couber.
6. `@Nullable` (JSpecify) onde houver `null` de verdade nas classes novas. ArchUnit e avisos regravados: **nenhuma linha de base
   cresce**. `docs/reestruturacao/progresso.md` atualizado.

## Fora do escopo
- `record`s de saída da API no lugar dos mapas de resposta (ADR-006; audit painel #3, assistente #10, envios #3 na parte da saída
  `LoteSaida`): trocam tipo/`null` e a ordem de campos na borda; o golden compara sem ordem, mas a spec 29 não decide campo a
  campo; fica para a spec de "fim das imitações" com a lista aprovada pelo dono. O que sai aqui é o `SELECT *` e a cópia do mapper.
- Tipar as entradas/saídas da assistente (`Fonte`, `Fio`, `Situacao`...; assistente #10): mexe em 113 `Map` e no formato que a tela
  "Pergunte à IA" lê.
- `EnvioEmMassa` (regra e consultas da tela de lotes) em repositório e `LoteSaida`: usa `Map` na saída da API (acima); o SQL fica
  onde está.
- Máquina do lote/item em classe própria (`MaquinaDoLote`, `EnvioDeUmItem`; envios #1): pede a transação exposta; spec própria.
- Acesso a banco por tabela (`infra/`), SQLite, tempo em texto: BANCO, fundação multi-cliente.
- `SaidaDosIndicadores` e o cálculo puro sobre records (indicadores #8, o resto): o `Calculo` guarda estado mutável em células e a
  ordem das operações é contrato (D11 da spec 15); só a leitura saiu (D8).
- `SELECT *` de `config_numero` na assistente (`FerramentaConfigNumero`, assistente #9): a linha vai ao modelo e tirar coluna muda o que
  ele vê; e os `SELECT *` internos do lote e do item no `RepositorioDoEnvioEmMassa` (não viram resposta).
- `Canais.doNumero` (#16) e `Telefones` (#17) da raiz, e as dependências de `numeros.banco` que só mudam de classe (a regra 2 do
  ArchUnit segue com 243 linhas: as de `EnvioPeloPainel` foram para `EnvioNaConversa`).
- Mover ou renomear testes e oráculos além de `package`/`import`.

## Arquivos e interfaces
- Criar na raiz de `atendimento/`: `EnvioNaConversa`, `EsperaDoLockDoEnvio`, `EsperaDoLockReal` (movidos de `painel/`),
  `ContagemDeTransferencias` (movida de `indicadores/`), `LinhaDoBanco`.
- Criar em `envios/`: `RepositorioDoEnvioEmMassa`, `LoteDoEnvio`, `ItemDoEnvio`. Em `assistente/`: `FerramentaDaAssistente` e
  as sete ferramentas (`FerramentaBuscarLogs`, `FerramentaEstadoNumeros`, `FerramentaSituacaoIntegracao`, `FerramentaPedidosRecentes`,
  `FerramentaConfigNumero`, `FerramentaMensagensConversa`, `FerramentaLerDocumento`).
- Alterar: `EnvioPeloPainel`, `EnvioEmMassa`, `TrabalhadorDoEnvioEmMassa`, `ConversasDoAtendimentoController`,
  `ConfigDoNumeroController`, `GravacaoDaConfig`, `ConsultaDoPainel`, `ResumoDosNumeros`, `SugestoesController`,
  `SaidaDaSugestao`, `CalculoDosIndicadores`, `FerramentasDaAssistente`, `CalculoDosIndicadores`.
- Criar em `indicadores/`: `LeiturasDosIndicadores`.
- Sem rota, tabela, migração, propriedade nem dependência nova; beans no mesmo perfil (`@NoPerfilAtendimento`).

## Critérios de aceite
- **CA29.1** Dado o pacote `atendimento.envios`, quando lido, então nenhuma classe dele importa `atendimento.painel`; e
  `atendimento.sugestoes` não importa `atendimento.indicadores`.
- **CA29.2** Dado o envio pelo painel e o envio em massa, quando rodam, então a ordem (lock -> reserva -> trava -> canal ->
  `mensagem_enviada` -> registro -> solta o lock), as recusas (`Recusa` e `STATUS`), a idempotência pela chave e a validação do texto
  e da chave são as de antes (a suíte `painel/Envio*` e `envios/*` passa sem mudar asserção).
- **CA29.3** Dadas a config do número e a sugestão, quando respondem, então têm os mesmos campos e valores de antes (golden e
  testes de contrato sem alteração), e nenhum `SELECT *` alimenta uma resposta (`atendimento_config`, `p.*`).
- **CA29.4** Dados os controllers do atendimento, quando lidos, então nenhum tem `JdbcClient`; o mapper `ResultSet -> Map` existe numa
  só classe.
- **CA29.5** Dado o `TrabalhadorDoEnvioEmMassa`, quando lido, então não tem `jdbc.sql`/`JdbcClient` (só o `RepositorioDoEnvioEmMassa`
  tem), não usa `Map<String, Object>` para lote nem item e tem menos de 600 linhas (de 628 para ~570: a máquina do lote e do item, o laço e o ciclo de vida ficam nele, ver "Fora do escopo"); a suíte `envios/*` (limite diário, janela, recusa,
  incerto, recuperação, desligamento) passa sem alteração.
- **CA29.6** Dadas as ferramentas da assistente, quando o modelo lista e chama as sete, então os esquemas (ordem de chaves
  incluída), as permissões (D11), as saídas e os textos de erro são os de antes (`LacoDaAssistenteTest` e família sem alteração).
- **CA29.7** Dado o contrato (`ContratoDasRotas*Test`) e o golden, quando rodam, então passam sem alteração.
- **CA29.8** Dado o ArchUnit e os avisos, quando regravados, então nenhuma linha de base cresce.

## Testes exigidos
- CA29.1, CA29.4, CA29.5 → teste novo `Spec29SubpacotesTest` (arquitetura): ArchUnit/leitura de fonte.
- CA29.2 → `EnvioPelaConversaTest`, `EnvioPeloPainelUnidadeTest` (só `import`/nome da classe movida), a suíte do envio em massa,
  `Envio06Test`/`CancelamentoNoEnvioTest` (garantias 8 e 9 do agendador não são tocadas).
- CA29.3 → `golden/*` do painel (config do número, sugestões), testes de config e sugestões do subpacote.
- CA29.6 → testes do subpacote `assistente`. CA29.7 → `contrato/*`, `golden/*`. CA29.8 → `arquitetura/*` e `scripts/ci_avisos.py`.

## Verificação ponta a ponta
- `./mvnw.cmd -q -B test -Dtest="br.com.confirmia.assistente.atendimento.**.*Test,br.com.confirmia.assistente.arquitetura.**.*Test,br.com.confirmia.assistente.contrato.**.*Test,br.com.confirmia.assistente.golden.**.*Test" -Dsurefire.failIfNoSpecifiedTests=false`;
  a suíte completa roda na esteira.
- Depois do deploy (só quando o ATENDIMENTO for trocado): enviar um texto pelo painel (chave nova e repetida), criar e pausar
  um lote de envio em massa, abrir a config de um número e perguntar à assistente técnica; sem ERROR novo no log.
