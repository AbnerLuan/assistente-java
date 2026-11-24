# 25 — numeros: casos de uso fora do controller, records de saída, configuração tipada

## Objetivo
`numeros` (cadastro e conexão dos números, `docs/auditoria/numeros.md`) tem achados tipo 3 de bom retorno: `NumerosController`
com 330 linhas e regra de negócio (cadastro, status, desconexão, exclusão), respostas em `Map<String, Object>`, o mapa de status
da Evolution copiado três vezes, regex de telefone/LID copiadas de `Jids`, `@Value` repetido e código morto. Esta spec resolve os
que cabem **sem mudar nada observável**.

## Decisões
- **D1 (regra de ouro das specs 23+):** nenhuma mudança observável: resposta HTTP (corpo com as mesmas chaves e os mesmos valores,
  inclusive `null` onde hoje há `null`), status, o que é gravado no banco, o que é enviado à Evolution, ordem dos efeitos e níveis
  e origens de log. Suíte, `ContratoDasRotas*Test` e golden verdes do começo ao fim.
- **D2 (ADR-001, parcial):** os casos de uso nascem no pacote raiz do módulo, package-private, e o controller só traduz HTTP.
  A divisão em `api/application/infra` e a API pública do módulo (auditoria #26) são da spec de estrutura do `numeros`.
- **D3 (ADR-006):** records de saída com os mesmos nomes de campo (snake_case por `@JsonProperty`); a ordem das chaves não é
  contrato (confirmado na auditoria #12). Asserção de ordem de chaves só troca por `assertJsonIgual` se um teste a travar.
- **D4 (ADR-010):** `@ConfigurationProperties` (record) com as mesmas chaves e os mesmos padrões
  (`assistente.evolution-url`, `evolution-key`, `bot-url-interna-url`, `hc-numeros-url`, `numeros.tarefas-de-fundo`).
  A normalização (`strip` onde já havia, retirada de `/` finais) continua igual, só que num lugar.
  O binder aceita `${EVOLUTION_URL}` sem valor como texto literal (o `@Value` derrubava a subida): o record recusa um valor de
  `evolution-url`/`evolution-key` que ainda traga `${`, e a subida sem a variável segue falhando (sem o valor na mensagem).
- **D5 (ADR-009, `EstadoDasConexoes` fica):** os 14 mapas e os 40 `synchronized` (#21, #22) **não entram**: hoje todos os mapas
  são protegidos por **um** monitor da instância do estado, e trocar por um record por instância em `ConcurrentHashMap` muda a
  semântica de concorrência (atomicidade entre mapas, ordem entre instâncias) e o `connection.update` (monitor por instância,
  memória + banco). Entra só o que é neutro: a trava de criação deixa de ser campo público (#20), com o **mesmo** monitor.
- **D6 (fora por mudar comportamento):** `definirWebhook` no `ClienteEvolution` (#15, o webhook passaria a lançar `Licenca`),
  logs nas exceções engolidas (#25, log novo), `ErroDeRegra`/`resposta502` por `@RestControllerAdvice` (#2, tipo 1), dados
  tipados de `statusReason` (#7, tipo 2).
- **D7:** `reiniciarTudo` fica (três bases de teste o chamam); idem os getters de teste do `EstadoDasConexoes` e
  `TarefasDeFundo.ativas/verificacaoAgendada`. Só sai o que não tem uso em `src/main` nem em `src/test`.

## Escopo
1. **`StatusDaConexao`** (enum em `conexao`): tradução do `state` da Evolution (`open`/`connecting`/`close`) para o status
   gravado, um só lugar no lugar das três cópias (`NumerosController`, `MaquinaDeConexao`, `VerificacaoDosNumeros`).
2. **Telefone/LID do `ownerJid`:** o controller usa `Jids.telefoneDoJid` e `Jids.lidDoJid` no lugar das duas regex copiadas.
3. **Código morto:** `EstadoDasConexoes.apagarQr` e `RepositorioDeNumeros.contarConversas` (zero uso em main e em test).
4. **`NumerosProperties`** (record, `@ConfigurationProperties("assistente")`): `ClienteEvolution`, `WebhookDosNumeros`,
   `VerificacaoDosNumeros` e `TarefasDeFundo` deixam de usar `@Value`; o `replaceAll("/+$", "")` mora em um lugar.
5. **Records de saída** no lugar de `Map`/`LinkedHashMap`: `NumeroSaida` (com `DestinoPadrao`), `NumeroCadastrado`
   (o número + `webhook_sincronizado`), `QrCodigo` (`base64`, `expira_em`), `QrSaida` (`status`, `qr`), `StatusSaida`
   (`status`, `telefone`, `status_em`), `ConexaoNova` (`numero`, `qr`), `Falha502` (`ok`, `erro`) e `Confirmacao` (`ok`).
   `SaidaDoNumero` sai; as rotas deixam de devolver `Object`.
6. **Casos de uso** extraídos do controller, na mesma ordem de efeitos: `CadastroDeNumero` (`cadastrar`, `conectarNovo`, `atualizar`:
   checagens de perfil e destino, seção de criação, gancho, webhook), `StatusDoNumero` (consulta à Evolution, telefone/LID,
   gravação, remoção do pareamento), `DesconexaoDoNumero` (Evolution, memória, banco) e `SaidaDosNumeros` (monta o `NumeroSaida` e a lista) e `ExclusaoDoNumero` (principal,
   conversas, Evolution, memória, banco, log). O controller fica com validação do corpo/id, permissão e a tradução de resposta.
7. **Trava de criação:** `EstadoDasConexoes.naCriacao(Runnable)` e `naCriacaoCom(Supplier)` (mesmo monitor) no lugar do campo público `criacao`, usada
   por `CadastroDeNumero` e `CriacaoDeNumero`.
8. **Comentários** nos arquivos tocados: o que citava `rotas.py:...`/`numeros.py:...` passa a dizer a regra.
9. ArchUnit e avisos (Error Prone/NullAway) regravados: **nenhuma linha de base cresce** e a de `numeros` diminui.
   `.claude/rules/java.md` e `docs/reestruturacao/progresso.md` atualizados.

## Fora do escopo
- `EstadoDasConexoes` em record por instância (#21, #22), `monitoresDoStatus`, `@Scheduled` (#23, ADR-009), `verificarNumeros`/
  `conectarNovo` em passos (#24, concorrência e compensação), `ClienteHttp`/`ObjectMapper` injetados (#13, #14).
- Tipo 1: validação estilo pydantic (#1), 502/`detail` (#2), datas sem fuso (#3), ordenação "do Python" (#4), `repr` dos destinos (#5).
- Tipo 2 que muda algo observável (#6-#11), `definirWebhook` no cliente (#15), logs novos (#25), API pública, ciclos e eventos (#26, #27).
- BANCO (#29-#35): SQL, datas em texto, `@Transactional`.
- Testes: só `package`/`import` e, se um `Map` virar record, ordem de chaves por `assertJsonIgual` (QA).

## Arquivos e interfaces
- Criar (pacote `numeros`): `NumerosProperties` (público), `NumeroSaida`, `NumeroCadastrado`, `QrCodigo`, `QrSaida`, `StatusSaida`,
  `ConexaoNova`, `Falha502`, `Confirmacao`, `CadastroDeNumero`, `StatusDoNumero`, `DesconexaoDoNumero`, `ExclusaoDoNumero`, `SaidaDosNumeros`;
  `numeros/conexao/StatusDaConexao`.
- Alterar: `NumerosController`, `NumerosDoPerfil`, `conexao/{MaquinaDeConexao,VerificacaoDosNumeros,CriacaoDeNumero,TarefasDeFundo,
  EstadoDasConexoes}`, `evolution/{ClienteEvolution,WebhookDosNumeros}`, `banco/RepositorioDeNumeros`;
  `atendimento/painel/ConfigDoNumeroController` (só o tipo do 502).
- Apagar: `banco/SaidaDoNumero`.
- Sem rota, tabela, migração nem propriedade nova (as chaves e os padrões são os de hoje).

## Critérios de aceite
- **CA25.1** Dado qualquer rota de `/api/numeros` (listar, cadastrar, conectar-novo, atualizar, qr, reconectar, status,
  desconectar, excluir, sincronizar-webhook), quando chamada, então status, corpo (chaves e valores, com `null` onde havia) e
  erros (`detail`, 502 `{"ok": false, "erro": ...}`) são os de antes.
- **CA25.2** Dado `open`/`connecting`/`close` ou outro `state`, quando traduzido (`/qr`, `/status`, verificação periódica,
  `connection.update`), então o resultado é o de antes (`conectado`/`conectando`/`desconectado`; outro: sem gravação ou
  `desconhecido`, como cada ponto já tratava).
- **CA25.3** Dado o `ownerJid` em forma de telefone, de LID ou outra, quando o `/status` completa o telefone, então
  `telefone`/`bot_lid` gravados são os mesmos de antes.
- **CA25.4** Dado `assistente.evolution-url`, `-key`, `bot-url-interna-url`, `hc-numeros-url` e `numeros.tarefas-de-fundo`,
  quando o contexto sobe, então os valores (barra final retirada; padrão `""` e `true`) são os de antes, e `EVOLUTION_URL`/`EVOLUTION_KEY` sem valor continuam derrubando a subida.
- **CA25.5** Dado o cadastro, o conectar-novo, o status, a desconexão e a exclusão, quando executados pelos casos de uso, então a
  ordem dos efeitos (Evolution, memória, banco, gancho, log) e os 409 são os de antes; `NumerosController` não depende de
  `RepositorioDeNumeros`, `ClienteEvolution`, `EstadoDasConexoes`, `DestinosDeNumero` nem `GanchoNumeroCriado` (o `/qr` e o
  `/reconectar` seguem pela `MaquinaDeConexao`, e o `atualizar` e a lista saem por `CadastroDeNumero` e `SaidaDosNumeros`).
- **CA25.6** Dado dois pedidos simultâneos de cadastro/conectar-novo da mesma instância, quando executados, então um vence e o
  outro recebe o mesmo 409 de antes (mesmo monitor).
- **CA25.7** Dado o contrato (`ContratoDasRotas*Test`) e o golden, quando rodam, então passam sem alteração.
- **CA25.8** Dado o ArchUnit e os avisos, quando regravados, então nenhuma linha de base cresce e a de `numeros` diminui.
- **CA25.9** Dado `NumerosController`, quando contado, então fica com bem menos que as 330 linhas de antes (meta: cerca de 200).

## Testes exigidos
- CA25.1, CA25.3, CA25.5, CA25.6 → os testes existentes de `numeros` (`StatusDoNumeroTest`, `CadastroDeNumeroTest`,
  `AtualizarNumeroTest`, `QrDoNumeroTest`, `ConectarNovo*Test`, `Desconectar*`, `Excluir*`, `AuditoriaDeEscritasTest`) sem mudar asserção.
- CA25.2 → `ConnectionUpdateTest`, `QrDoNumeroTest`, `VerificacaoEHealthchecksTest`; um `StatusDaConexaoTest` novo (QA).
- CA25.4 → `SubidaDaAplicacaoTest`, `TarefasDeFundo*Test`, `VerificacaoEHealthchecksTest`; um `NumerosPropertiesTest` dos padrões, da
  normalização da URL e da recusa de `${...}` não resolvido (QA).
- CA25.7 → `ContratoDasRotas*Test`, `golden/*`. CA25.8 → `arquitetura/*` e `scripts/ci_avisos.py`. CA25.9 → `wc -l`.

## Verificação ponta a ponta
- `./mvnw.cmd -q -B test` nos pacotes `numeros`, `webhook`, `canal`, `atendimento`, `contrato`, `golden`, `arquitetura`; depois
  `python scripts/suite.py backend` uma vez.
- Depois do deploy: painel de Números lista, cria (conectar-novo com QR), mostra o status, reconecta, desconecta e exclui um
  número de teste; o log da subida não traz ERROR novo.
