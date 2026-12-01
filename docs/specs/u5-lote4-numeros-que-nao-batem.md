# U5 (Lote 4) — Números que não batem: um indicador, uma consulta

Pedido: `docs/pedidos/2026-11-30-rodada-5/spec-u-ajustes-uiux-rodada-5.md`, itens U9 a U13. Branch `spec-u5-lote4-numeros`. Parte de `spec-u5-lote2-estado` (regra única "a IA responde?", `ia_por_numero`, `conexao`), que ainda não está na `main`.

## Objetivo
A mesma conta mostrava 3 numa tela e 1 em outra, "23 clientes" para 7 conversas e "7 a mais" ao lado de "sem período anterior". Regra do lote (pedido): cada indicador tem **uma** consulta no servidor, com a definição em comentário e em "Como os números são contados"; toda tela que mostra o indicador usa essa consulta; e este documento diz a causa de cada diferença.

## Causa de cada diferença (confirmada no código)
- **U9, "Esperando a equipe" 3 x 1.** Eram duas contas com o mesmo nome. A lista de Clientes, a ficha e a fotografia (`FotografiaDosClientes` → `LeituraDoResumo`) usavam `SemRespostaAgora.total` (a última mensagem é do contato há mais de 15 min, **ou** a equipe demora): 3. O menu, o Início, "Esperando você", a fila geral e a lista de conversas contavam `estado = 'humano' AND aguardando_humano_desde IS NOT NULL`: 1. Além disso só a fila geral tirava contatos ignorados e bloqueados; as outras seis cópias da condição não. A aba Indicadores da ficha mostra "Sem resposta agora" (o outro indicador, já com o nome certo, mas sem dizer a diferença).
- **U9, demonstração com 10 "sem resposta" e fora da fila.** Não é erro de dado: a fila geral só conta conversas **passadas para a equipe**, e "sem resposta agora" é só a última mensagem do contato. A demonstração tem muitas conversas paradas na última mensagem do contato e nenhuma passagem. A tela da fila passa a dizer isso.
- **U10a, "23 clientes" com 7 conversas.** `fora_do_horario.respondidas` conta **rodadas** respondidas fora do horário (uma pessoa que escreve três vezes à noite são três rodadas) e a frase dizia "clientes". A lista de números com horário do destaque (`NumerosDaPromessa.numerosComHorario`) era uma regex própria, diferente da regra do resto do sistema (`ResumoDosNumeros.semHorario`).
- **U10b, "7 a mais" e "sem período anterior".** O cartão de conversas comparava com zero (`7 - 0`), o de tempo olhava a mediana nula: dois critérios para a mesma pergunta, e o servidor não dizia se existia período anterior.
- **U11, 1 min 16 s x 10 a 11 min.** Medidas diferentes com nomes parecidos: a primeira resposta (IA ou equipe, da primeira mensagem da rodada) e a espera pela equipe depois da passagem (da passagem até a primeira mensagem da pessoa). Só os nomes confundiam.
- **U12a, "11 passadas" com 7 conversas.** O cartão conta passagens (eventos), e uma conversa pode passar mais de uma vez. 11 passagens estavam em 5 conversas.
- **U12b, "Resolvidas pela IA sozinha 0%" e "Pela IA: 2".** São duas contas: a taxa exige resposta da IA, nenhuma mensagem da equipe **e nenhuma passagem** no período; a coluna do dia contava as conversas do dia em que a IA respondeu, passadas ou não.
- **U12c, "Sem identificação".** É o nome fixo do grupo das mensagens enviadas pelo celular (sem autor do painel).
- **U13a, cartão "Próximo passo" numa conta preenchida.** `Aprovacao.faltaAplicarOModelo` só olhava `nicho_aplicado_em IS NULL`. A conta tinha instruções e base escritas à mão, sem passar pela ação "aplicar o modelo", e o cartão ficava para sempre.
- **U13b, telefone do responsável.** O topo da ficha lia `cadastro.responsavel.whatsapp` (resposta do formulário de ativação) e Dados cadastrais lia `equipe.dados_cadastrais.responsavel_telefone`, que nunca é preenchido na ativação.

## Decisões
- **D1 (U9).** Uma consulta, `atendimento/EsperandoAEquipe` (`condicao(a, c)` para SQL cru e `contar(jdbc, numeroId)`), com a regra de `EsperandoDeTodosOsClientes`: conversa passada para a equipe (pela IA ou pelo sistema) e sem resposta da equipe desde então (`estado = 'humano'` com `aguardando_humano_desde`), **sem** contato da lista "a IA não responde" e **sem** bloqueado. Leem dela: fila do cliente (`FilaController`), lista de conversas com `estado=aguardando`, resumo dos números (`ResumoDosNumeros`), ferramenta `estado_numeros` da Assistente, Início (`NumerosDaPromessa`), fila geral (`EsperandoDeTodosOsClientes`) e a fotografia (`LeituraDoResumo`). Não mudam: os realertas e `ConfigDoAtendimento.temConversaAguardando` (operacionais: avisam e protegem o envio, não são indicador).
- **D2 (U9).** "Sem resposta agora" continua sendo `SemRespostaAgora` e ganha coluna própria na fotografia: `equipe.resumo_do_cliente.sem_resposta_agora` (migração **V42**, coluna anulável; a imagem anterior ignora). `esperando_agora` passa a guardar só "esperando a equipe". A linha antiga fica com `sem_resposta_agora` nulo até a próxima volta (5 min). A ajuda dos dois diz a diferença (`indicadores.semResposta`, "Como os números são contados" e o guia).
- **D3 (U10a).** O destaque conta **conversas**: `Celula.foraConversas` guarda as conversas com ao menos uma rodada respondida fora do horário. Sai em `fora_do_horario.conversas` só para o Início (a Visão geral da equipe segue com `rodadas` e `respondidas`, o golden dela não muda). É subconjunto das conversas atendidas do mesmo período e do mesmo filtro de número (a célula só nasce com mensagem do contato no período), então nunca passa de "Conversas atendidas". A lista de números com horário passa a ser `!ResumoDosNumeros.semHorario(...)`.
- **D4 (U10b).** `anterior.existe` (booleano, novo em `Periodos`): o período anterior existe se teve ao menos uma conversa atendida. Os dois cartões leem o campo: sem ele, "Sem período anterior para comparar". Escolha: não há "primeiro dia do cliente" confiável no banco (migração, número reconectado), e comparar com um período sem nenhuma conversa nunca é informativo.
- **D5 (U11).** Só nomes e ajuda: "Primeira resposta (IA ou equipe)" no Início e "Espera pela equipe depois da passagem" em Indicadores. Nenhuma conta muda.
- **D6 (U12a).** `transferencias.conversas` (conversas distintas com passagem) em `GET /api/cliente/indicadores` e `passadas_em_conversas` em `GET /api/cliente/inicio`; telas dizem "11 passagens em 5 conversas".
- **D7 (U12b).** **Renomear a coluna** em vez de aplicar a regra "sem passagem" por dia: "Respondidas pela IA" e "Respondidas pela equipe", com uma frase embaixo da tabela que remete à taxa. Motivo: são perguntas diferentes (quem respondeu naquele dia x o resultado da conversa no período inteiro); a soma por dia de "resolvidas" não fecha com o total do período (a passagem pode cair num dia e a resposta noutro) e criaria um terceiro número para explicar.
- **D8 (U12c).** `Pelo celular (sem identificar a pessoa)` só na tela do cliente; o nome fixo do servidor e o golden da equipe não mudam.
- **D9 (U13a).** `atendimento/ProximoPassoDaEquipe` é a regra única da ficha do cliente e da ficha do cadastro: só existe para o cliente aprovado e ativo cujas instruções e base, em **todos** os números, estão vazias ou iguais ao modelo publicado do segmento (comparação com `ModelosPublicados`, texto aparado). Sem número, ou sem modelo aplicado: `aplicar_modelo` (como hoje). Com o modelo aplicado e sem "Serviços e preços" (`SecoesDaBase.temServicos`, que é a regra tolerante): `preencher_servicos`. Instrução ou base diferente do modelo: nenhum passo (quem escreveu cuidou do assunto; a falta de serviços aparece em "a IA responde?"). A leitura do banco fica em `Aprovacao.configsParaOProximoPasso` (base).
- **D10 (U13b).** Uma fonte só **para exibir**: `cadastro.responsavel.telefone` = `dados_cadastrais.responsavel_telefone`, e, se vazio, o do formulário de ativação, com `telefone_origem = "formulario"` e o texto "(do formulário de ativação)" no topo e em Dados cadastrais. **Não se copia para o banco**: o Asaas usa `responsavel_telefone` como `mobilePhone` (`DadosNoAsaas`), e copiar mudaria o telefone que a cobrança recebe. `responsavel.whatsapp` continua no contrato (é o link "Abrir conversa" quando não há telefone).

## Escopo
Back: `EsperandoAEquipe`, `ProximoPassoDaEquipe`, `NumerosDaPromessa`, `CalculoDosIndicadores`, `IndicadoresDoCliente`, `LeituraDoResumo`, `FilaController`, `ResumoDosNumeros`, `ConversasDoAtendimentoController`, `FerramentaEstadoNumeros`, `EsperandoDeTodosOsClientes`, `ResumoDoCliente`, `ResumosDosClientes`, `ListaDeClientes`, `FichaDoCliente`, `FichasDosClientes`, `Aprovacao`, `CadastrosDaEquipeController`; migração V42 (+ rótulo da imagem, elo `42) echo 41` e testes de cadeia).
Front: Início, Indicadores do cliente, lista de Clientes, ficha, fila geral, cartão do próximo passo, Dados cadastrais, ajuda (`textos.ts`) e `docs/guias/guia-atendimento.md`.

## Fora do escopo
- Mudar a conta de "sem resposta agora", de "primeira resposta" ou da taxa de resolvidas. Persistir "primeiro dia do cliente". Copiar o telefone para os dados cadastrais. Realertas e a trava do envio. Lotes 1, 2, 3 e 5 em diante.

## Arquivos e interfaces
- Contrato (só adições e uma mudança de significado, sem rota nova; os esquemas de resposta são abertos): `GET /api/equipe/suporte/clientes` e `/{id}`: `esperando_agora` passa a ser "esperando a equipe" e entra `sem_resposta_agora`; `GET /api/equipe/suporte/clientes/{id}`: `proximo_passo` ganha o valor `preencher_servicos` e `cadastro.responsavel` ganha `telefone` e `telefone_origem`; `GET /api/equipe/cadastros/{id}`: `proximo_passo` idem; `GET /api/cliente/inicio`: `passadas_em_conversas`, `anterior.existe` e `fora_do_horario` em conversas; `GET /api/cliente/indicadores`: `transferencias.conversas`. Goldens regravados: `get-api-cliente-inicio.json` e `get-api-cliente-indicadores.json` (campos novos, pedidos por esta spec).
- Migração `V42__sem_resposta_agora_na_fotografia.sql`; `Dockerfile` (`br.com.confirmia.flyway="42"`); `deploy/vps/atualizar-java.sh` (`42) echo 41`); testes de deploy (`FAKE_FLYWAY_APLICADA` 43).

## Critérios de aceite
- **CAU5.9.1** A fotografia guarda `esperando_agora` (1) e `sem_resposta_agora` (3) do caso do dono, sem somar o que é de outro cliente.
- **CAU5.9.2** Lista de Clientes e ficha dizem a mesma contagem de "Esperando a equipe" e mostram "Sem resposta agora" à parte.
- **CAU5.9.3** No painel do cliente, Início, fila, lista de conversas (`estado=aguardando`) e resumo dos números dizem 1; "sem resposta agora" diz 3 (a Visão geral).
- **CAU5.9.4** A fila geral soma a mesma definição de cada cliente, sem ignorados nem bloqueados; a tela diz que só conta passagens e como é a demonstração.
- **CAU5.10.1** 23 rodadas em 7 conversas: o destaque diz 7, nunca mais que "Conversas atendidas"; a Visão geral da equipe segue em 23 rodadas.
- **CAU5.10.2** O destaque segue o mesmo filtro de número dos cartões; número sem horário não entra e, sozinho, mostra "defina o horário".
- **CAU5.10.3** Sem conversa no período anterior, `anterior.existe` é falso e os dois cartões dizem "Sem período anterior para comparar".
- **CAU5.11.1** O Início chama o cartão de "Primeira resposta (IA ou equipe)".
- **CAU5.11.2** Indicadores chama o cartão de "Espera pela equipe depois da passagem".
- **CAU5.12.1** "11 passagens em 5 conversas" no Início e em Indicadores.
- **CAU5.12.2** A taxa "Resolvidas pela IA sozinha" e a coluna do dia são contas diferentes, com o nome do que contam ("Respondidas pela IA/equipe") e a frase que as separa.
- **CAU5.12.3** "Sem identificação" aparece como "Pelo celular (sem identificar a pessoa)" na tela do cliente.
- **CAU5.13.1** O cartão só aparece com instruções e base vazias ou iguais ao modelo; conta já escrita não tem passo.
- **CAU5.13.2** Vazio e sem modelo aplicado: `aplicar_modelo`; modelo aplicado e sem "Serviços e preços": `preencher_servicos`; com serviços: sem cartão. O texto do cartão acompanha o passo.
- **CAU5.13.3** O telefone do responsável sai de uma fonte só (dados cadastrais, com o do formulário como reserva dito como tal), no topo e em Dados cadastrais; nada é copiado para o banco.
- **CAU5.M.1** A V42 só acrescenta a coluna anulável; ida (sobre a V41), volta (a imagem anterior sobe sobre a V42) e cadeia verdes.

## Testes exigidos
- CAU5.9.1, 9.2, 9.3, 9.4 → `suporte/EsperandoAEquipeEmTodasAsTelasTest` (caso 3 x 1 com conversa esperando, duas só sem resposta, uma ignorada e uma bloqueada; cliente A ao lado para o isolamento); `FotografiaDosClientesTest` e `CatalogoDoSuporteTest` (coluna nova); specs Angular da lista, da ficha e da fila geral.
- CAU5.10.x, 5.12.1, 5.12.2 → `cliente/NumerosQueBatemDoClienteTest` (23 rodadas em 7 conversas, 11 passagens em 5, sem período anterior, filtro de número, taxa x coluna); `CenarioDosIndicadoresTest` (a Visão geral não mudou); specs do Início e de Indicadores.
- CAU5.12.3, 5.11.x → specs Angular (`spec-inicio`, `spec-o4-indicadores-do-cliente`).
- CAU5.13.x → `equipe/CadastrosEFichaK1Test` (cada passo, instruções iguais ao modelo, telefone) e spec Angular da ficha.
- CAU5.M.1 → `MigracaoDaV42Test`, `VoltaDaV42ParaV41Test`, cadeia (`Migracao*`, `VoltaDa*`, `FusoEBancoDaAplicacaoTest`) e os testes de deploy (`deploy/tests`).
- Contrato: `GoldenAtendimentoTest` e `ContratoDoPainelQaTest` com os goldens regravados e o motivo acima.

## Verificação ponta a ponta
`./mvnw.cmd -q -B test -Dtest=...` nos pacotes afetados; `npx ng test --watch=false --include=...` nos specs do lote; `python scripts/conferir_novidade.py`; capturas antes/depois (claro e escuro, 1366x768 e 390x844) de Início, Indicadores do cliente, Clientes e ficha com o mock local.
