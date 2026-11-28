# R — Relatórios: o relatório do teste (dias 3, 10 e 20) e o relatório mensal

> **Rascunho (2026-11-25), escrito pela sessão para o dono revisar.** As decisões marcadas "(decisão da sessão, confirmar com o dono)"
> estão reunidas em "Perguntas ao dono", no fim. Nada aqui foi implementado.

## Objetivo

Dar à clínica em teste, nos dias 3, 10 e 20, um relatório de uma tela, com o logo dela, mostrando o que o Deu Retorno fez: conversas atendidas,
atendidas fora do horário, tempo da primeira resposta, retomadas que voltaram e próximos passos marcados, e, no dia 20, a conta em reais. É a
prova de valor que a Ju leva para a conversa do anual. Depois do teste, todo mês, o relatório mensal com os mesmos números do mês fechado
("Todo mês, o resultado em uma tela", página). O número emitido fica guardado e não muda depois.

Pronto quando:
1. No dia 3 do teste o relatório do dia 3 está emitido sozinho e a clínica (e a Ju, pelo "ver como") o abre no painel e o imprime ou salva em PDF.
2. Os números do relatório batem com os do Início (P) e de `GET /api/atendimento/indicadores` para o mesmo período.
3. O do dia 20 traz a conta em reais com o valor médio que a clínica informou.
4. Nada do relatório tem nome, telefone, procedimento nem trecho de conversa; nenhum sai por WhatsApp nem por e-mail do sistema.
5. No dia 1 de cada mês, o relatório mensal do mês anterior está emitido sozinho para cada clínica que já passou do teste.

Base: spec 15 (`CalculoDosIndicadores`, `PeriodoDosIndicadores`), P (Início, identidade com logo, perfis "Gestão"/"Recepção", `ver_como`),
V (`retomada_envio`, `proximo_passo`, `GET /api/cliente/retomadas`), F3 (`PercursoDosClientes`), F4 (acesso da equipe), A/C (início do teste).
**Migrações reservadas: V33 a V35.**

## Fontes do cofre

- `Checklist de lançamento.md`, Fase 4 (depois de 29/11, prazos contados da ativação do 1º teste): "A — **Relatório do teste** (dias 3, 10 e 20):
  pronto até o dia 3 do primeiro teste; o do dia 20 é o que vende o anual". O relatório mensal **não está** no enxuto.
- `00-Direcao/decisoes.md` (24/11): "autocadastro, cobrança integrada no Asaas, relatórios, F4 e Google Agenda descem para depois, com prazos
  contados da ativação do 1º teste".
- `40-Produto/deu-retorno-ferramenta.md` §4.4 ("números da promessa: atendidos fora do horário, tempo da 1ª resposta, próximos passos marcados,
  clientes retomados"; "logo e nome da empresa no topo do painel e no relatório"), §4.6 ("Relatório do teste (dias 3, 10 e 20) e relatório
  mensal, com o logo do cliente") e §5 ("o relatório do dia 20 sai pronto", critério de vendável).
- `20-Vendas/playbook/playbook-comercial.md` §7.5: "Dia 3: 'Já foram N conversas atendidas, M fora do horário. Algo para ajustar?'"; "Dia 10:
  enviar 2 conversas reais em que a IA marcou avaliação"; "Dia 20: relatório + conta em reais + oferta do anual". §1: "relatório mensal" no
  Essencial; "oferecer [o anual] só no dia 20 do teste, junto com o relatório". A conta: "X conversas por mês fora do horário × Y% que marcariam
  × ticket de R$ Z"; "Uma avaliação a mais paga o mês".
- `10-Marketing/marca/kit/web/referencia-lp-estetica-v3.html`: "Todo mês, o resultado em uma tela"; exemplo "Primeira resposta 1 min mediana do
  mês / Atendidas fora do horário 86 / Avaliações marcadas 23 / Voltaram depois de sumir 11"; "A conta é sua, não uma promessa nossa".
- `30-Clientes/cases/LEIA-ME.md`: antes/depois com "Fonte dos números: relatório do dia X"; "Nunca: nome de paciente, print com número de
  telefone, conversa sobre saúde".
- Não há no cofre envio por e-mail, PDF gerado, resumo semanal para a clínica nem "receita recuperada"/"clientes recuperados" como termo.

## Como é hoje

- `GET /api/atendimento/indicadores` (spec 15) calcula volume, IA, tempos, transferências, fora do horário, por número, por dia e saúde, para um
  período de até 90 dias; o `.csv` exporta por dia e número. É tela de equipe (a P a esconde do cliente).
- A P cria `GET /api/cliente/inicio?dias=7|30` sobre o mesmo cálculo e deixa "Relatório do teste (dias 3, 10 e 20) e relatório mensal com logo"
  para este bloco. A V cria as métricas de retomada ("responderam" = o contato escreveu até 7 dias depois de uma retomada) e `proximo_passo`
  (`pre_agendado|marcado|cancelado`), e também deixa os relatórios para cá.
- Não existe "valor médio do procedimento" em nenhuma tabela nem spec.

## Decisões

- **D1 (confirmada pelo dono em 2026-11-26: o mensal entra junto agora): o relatório do teste e o relatório mensal nesta spec.** O mensal é a
  fatia R4, sobre o mesmo desenho: tipo `mensal` guardado como fotografia (D3), os mesmos números (D4) e emitido sozinho pela mesma tarefa (D6).
  Período: o mês civil anterior, no fuso da instalação, a partir do dia seguinte ao fim do teste quando ele cai dentro do mês (fim do teste =
  `teste_ate` da assinatura A1; sem assinatura, o dia 30 contado do início do teste da D5); mês sem nenhum dia depois do teste não tem mensal.
  Emitido no dia 1 do mês seguinte, na hora da D5 (07:00). Sem conta em reais (D7: só no dia 20), sem envio pelo sistema (D11), só para "Gestão"
  e o responsável (D9). Justificativa: a página e o plano Essencial prometem o relatório mensal, e o desenho do teste já serve a ele com um tipo
  novo e uma regra de período. Não é a opção recomendada (a sessão sugeria deixar para uma spec curta antes do 1º mês pago).
- **D2 (decisão da sessão, confirmada pelo dono em 2026-11-26): o relatório é uma tela do painel, imprimível.** Rota `/cliente/relatorios/{id}` com CSS de impressão (A4 retrato,
  logo e nome da clínica no topo, "Deu Retorno" discreto no rodapé, como a P §4.4). "Salvar PDF" é o imprimir do navegador. Sem gerar PDF no
  servidor. Justificativa: "em uma tela" é o que o cofre diz; PDF no servidor é biblioteca nova e superfície nova sem ganho para 5 clínicas.
- **D3 (decisão da sessão): o relatório emitido é uma fotografia guardada.** `relatorio_emitido` guarda o período, o tipo e o JSON dos números
  no momento da emissão, mais a `versao_do_calculo`. Abrir de novo mostra o mesmo número. Justificativa: a spec 15 conta respostas até 30 dias
  depois do período, então o número "ao vivo" de um período passado muda; o relatório que a Ju mostrou no dia 20 não pode mudar depois. Uma
  prévia ao vivo existe para a clínica e a equipe (R1).
- **D4 (decisão da sessão): os números**, todos de código que já existe, sobre o período do relatório:
  - `atendidas` (`volume.conversas_atendidas`), `fora_do_horario` (`fora_do_horario.rodadas`), `fora_do_horario_respondidas`,
    `primeira_resposta_mediana_s` (`tempos.primeira_resposta.mediana_s`), `passadas_para_a_equipe` (`transferencias.total`), `contatos_novos`;
  - `retomadas {enviadas, responderam}` da V (o "voltaram depois de sumir"), `null` se a V não estiver mergeada ou ligada;
  - `proximos_passos {pre_agendados, marcados}` da V (as "avaliações marcadas"), `null` idem;
  - `mapa_hora` (7×24, só contagens: o gráfico "Quando as mensagens chegam" da página).
  Nada por procedimento, por contato ou por conversa. Justificativa: são os números da promessa (§4.4) e da página; o mesmo cálculo do Início
  (CAP.4) garante que os dois batem.
- **D5 (decisão da sessão, confirmada pelo dono em 2026-11-26): os três marcos.** Período de cada um, a partir do início do teste (a D4 da spec S: assinatura A1, senão
  `equipe.conta.aprovado_em`): dia 3 = dias 1 a 3; dia 10 = dias 1 a 10; dia 20 = dias 1 a 20 (o acumulado do teste, sempre desde o dia 1).
  Emitido na manhã seguinte ao último dia (07:00 no fuso da instalação), para o dia estar fechado. Textos de abertura fixos por marco, curtos, na
  língua do dono (o do dia 3 é a frase do playbook com os números).
- **D6 (decisão da sessão): quem emite.** A tarefa `MarcosDoRelatorio` (a cada 1 h) lê na camada da equipe a lista `(cliente_id,
  inicio_do_teste)` dos clientes `ativo`, sai da camada e, para cada marco vencido e não emitido, emite no contexto do cliente com
  `ContextoDoCliente.executar` (a mesma forma do percurso da F3a: é tarefa do sistema, não acesso de membro, e não vai à auditoria). Emissão
  idempotente pelo índice único `(tenant_id, tipo)` para os marcos. Sem início do teste, nada é emitido sozinho; a clínica (perfil "Gestão") ou a
  equipe em "ver como" `editar` pode emitir um relatório de período livre (tipo `periodo`).
- **D7 (confirmada pelo dono em 2026-11-26): a conta em reais.** Só no relatório do dia 20 e na prévia. Fórmula do playbook, com os números
  da clínica: `proximos_passos.marcados + pre_agendados` do teste × `valor_medio` informado pela clínica = "R$ N em avaliações marcadas pela IA";
  mais a linha "fora do horário: M conversas que antes esperavam até o dia seguinte". Sem `valor_medio`, o bloco mostra "Informe o valor médio de
  uma avaliação para ver a conta" e nada inventado. O texto diz "estimativa com o valor que você informou" ("A conta é sua", página).
  Justificativa: a página promete a conta "sua", não a nossa; sem a V (próximos passos) não há como contar avaliações, e o bloco some.
- **D8 (decisão da sessão, confirmada pelo dono em 2026-11-26): o valor médio é da clínica.** Tabela `relatorio_config` (do cliente, com RLS): `valor_medio_centavos` (1 a
  10.000.000), `atualizado_em`, `atualizado_por`. Edita quem tem o perfil "Gestão" (ou a equipe em `editar`, auditado). O relatório emitido
  guarda o valor usado na hora.
- **D9 (decisão da sessão, confirmada pelo dono em 2026-11-26): quem vê.** O relatório (lista, prévia e emitidos) é do perfil "Gestão" e do responsável (P). "Recepção" não vê
  (tem dados de faturamento estimado). A equipe vê pelo "ver como" (F4), sem rota própria que entre no cliente. Na lista da S, nada muda nesta spec.
- **D10 (decisão da sessão, confirmada pelo dono em 2026-11-26): o dia 10 não leva conversas.** O playbook manda "enviar 2 conversas reais em que a IA marcou avaliação": isso é
  conteúdo de conversa, com dado de saúde. O relatório do dia 10 leva só os números; a Ju escolhe as duas conversas pelo "ver como" (auditado) e
  as mostra com o aceite da clínica, fora do sistema. Justificativa: o relatório é impresso e encaminhado; conteúdo de conversa não pode viajar nele.
- **D11 (decisão da sessão, confirmada pelo dono em 2026-11-26): nenhum envio pelo sistema.** O sistema não manda o relatório por WhatsApp nem por e-mail; a Ju manda o PDF ou o link
  do painel pelo WhatsApp dela. Justificativa: a regra de nenhum WhatsApp do sistema para a clínica (C D20, A D16) e o mínimo para o lançamento.
  Um e-mail "seu relatório do dia 20 está pronto" ao responsável fica como pergunta.
- **D12 (decisão da sessão): dado de saúde.** O JSON emitido passa por uma lista fechada de chaves (`ConteudoDoRelatorio`, record) e só aceita
  números, datas e o texto fixo do marco; nenhuma consulta do relatório lê o texto de mensagem. Resposta com `Cache-Control: no-store`
  (a regra da P D17). O log da emissão leva cliente, tipo e id, nunca os números. `relatorio_emitido` não entra no expurgo das mensagens: só tem
  contagens, fica enquanto o cliente existir e cai com ele (é a prova do que foi mostrado).
- **D13 (decisão da sessão): só no ATENDIMENTO** (`@SoNoAtendimento`, `openapi-atendimento.json`; o PESSOAL não muda).

## Escopo

Fatias mergeáveis sozinhas, desligadas por chave (em `false`, nenhum bean sobe, a tarefa não roda e as rotas dão 404). Migrações só acrescentam.
Ordem: R1, R2, R3, R4.

### R1 — Relatório por período, prévia e tela imprimível (V33, chave `assistente.relatorios.ativo`)

- V33: `relatorio_emitido` (tabela de negócio, `tenant_id` + RLS `isolamento_por_cliente`): `tenant_id`, `id bigint identity`, PK `(tenant_id, id)`,
  `tipo text CHECK (tipo IN ('teste_d3','teste_d10','teste_d20','mensal','periodo'))`, `desde date`, `ate date`, `conteudo jsonb NOT NULL`,
  `versao_do_calculo int NOT NULL`, `emitido_em timestamptz NOT NULL`, `emitido_por text NOT NULL` (`sistema`, `usuario:<id>` ou
  `equipe:<login>`); índices únicos parciais `(tenant_id, tipo) WHERE tipo IN ('teste_d3','teste_d10','teste_d20')` e
  `(tenant_id, desde) WHERE tipo = 'mensal'` (R4). Só `SELECT, INSERT` para a aplicação.
- `CalculoDoRelatorio`: monta o `ConteudoDoRelatorio` (D4) a partir de `CalculoDosIndicadores.indicadores(periodo, null)` e, se presentes, dos
  leitores da V; o período passa por `PeriodoDosIndicadores` (mesmas regras e 422 da spec 15).
- Rotas (perfil "Gestão" ou responsável; sessão de acesso da equipe lê em `ver` e emite em `editar`):
  - `GET /api/cliente/relatorios` → `[{id, tipo, desde, ate, emitido_em}]`, do mais novo para o mais velho;
  - `GET /api/cliente/relatorios/previa?desde&ate` → o conteúdo ao vivo, sem gravar;
  - `POST /api/cliente/relatorios` `{desde, ate}` → `201` com o emitido (tipo `periodo`);
  - `GET /api/cliente/relatorios/{id}` → o emitido com `{identidade {nome_exibicao, tem_logo}}` (o logo vem da rota da P3).
- Tela: item "Relatórios" no menu da "Gestão" (P); lista, prévia com seletor de período e a página imprimível (D2).

### R2 — Marcos do teste, emitidos sozinhos (sem migração; chave `assistente.relatorios.marcos.ativo`)

- `MarcosDoRelatorio` (`SmartLifecycle`, 1 h, D6), com os períodos e a hora da D5, texto fixo de cada marco e emissão idempotente.
- A falha de um cliente segue a regra do percurso (log com a tarefa e o id, sem mensagem; os outros seguem; tenta na volta seguinte).
- Na lista de relatórios, os marcos aparecem com o título "Dia 3 do teste", "Dia 10 do teste", "Dia 20 do teste".

### R3 — Conta em reais (V34, chave `assistente.relatorios.conta-em-reais.ativo`)

- V34: `relatorio_config` (do cliente, RLS): `tenant_id PK`, `valor_medio_centavos bigint CHECK (...)`, `atualizado_em`, `atualizado_por`.
- `GET|PUT /api/cliente/relatorios/config` `{valor_medio_centavos}` (Gestão; equipe em `editar`).
- O `CalculoDoRelatorio` acrescenta `conta_em_reais {avaliacoes, valor_medio_centavos, total_centavos, fora_do_horario}` no `teste_d20` e na
  prévia (D7); sem valor ou sem a V, `conta_em_reais = null` com o motivo `sem_valor_medio|sem_proximo_passo`.
- V35 fica reservada sem uso (folga para um ajuste de índice na implementação).

### R4 — Relatório mensal (sem migração: o tipo `mensal` e o índice já estão na V33; chave `assistente.relatorios.mensal.ativo`)

- `PeriodoDoMes` (função pura): mês fechado + fim do teste → período do mensal ou nenhum (D1).
- `MarcosDoRelatorio` passa a emitir também o mensal: na primeira volta a partir das 07:00 do dia 1, para cada cliente `ativo` com início do
  teste, o mês anterior se tiver período; idempotente pelo índice `(tenant_id, desde)`; atrasado (servidor parado), emite na primeira volta
  com o período do mês, não o de hoje. A falha de um cliente segue a regra da R2.
- O `CalculoDoRelatorio` monta o mensal com os números da D4 e nunca com `conta_em_reais` (D7).
- Na lista de relatórios, o título é "Relatório de <mês> de <ano>" (ex.: "Relatório de dezembro de 2026").

## Fora do escopo

- Qualquer resumo semanal para a clínica; conta em reais no relatório mensal (D7).
- Envio do relatório por WhatsApp ou e-mail (D11); PDF gerado no servidor (D2).
- Conversas de exemplo no relatório (D10); quebra por procedimento, por atendente ou por contato.
- "Receita recuperada" real (o sistema não sabe o que a clínica faturou); ROI com mensalidade (a oferta do anual é conversa da Ju).
- Relatórios internos da equipe (funil, custo por cliente): a S cobre o custo; o funil fica fora do sistema.
- Assistente pessoal para o dono da clínica exportar relatórios (ideia futura do cofre).

## Arquivos e interfaces

- `src/main/resources/db/migration/V33__relatorio_emitido.sql`, `V34__relatorio_config.sql` (números reservados; renumera em ordem crescente se
  outra spec mergear antes, `outOfOrder=false`).
- `atendimento/relatorios/` (`@NoPerfilAtendimento`, `@ConditionalOnProperty`): `RelatoriosController`, `CalculoDoRelatorio`,
  `ConteudoDoRelatorio` (records fechados: `Numeros`, `Retomadas`, `ProximosPassos`, `ContaEmReais`), `MarcosDoRelatorio`, `PeriodoDoMarco`
  (dia do teste → período), `PeriodoDoMes` (mês fechado → período do mensal, R4), `infra/RepositorioDeRelatorios`, `infra/RepositorioDaConfigDoRelatorio`.
- Leitura do início do teste na camada: método em `base/equipe/` (o mesmo que a S usa para `inicio_do_teste`; quem chegar primeiro cria).
- `docs/contrato/openapi-atendimento.json` com as rotas; `rotas-entre-clientes.json`; `FuncoesDoCliente` (P) ganha `cliente_relatorio` no perfil
  "Gestão".
- Front: `frontend/src/app/cliente/relatorios/` (lista, prévia, página imprimível com `@media print`).
- `application.yml`: `assistente.relatorios.ativo=false`, `.marcos.ativo=false`, `.marcos.hora=07:00`, `.conta-em-reais.ativo=false`, `.mensal.ativo=false` (ADR-010).
- `docs/adr/014-isolamento-por-cliente.md`: `MarcosDoRelatorio` na lista de tarefas que leem na camada e trabalham por cliente.

## Critérios de aceite

R1
- **CAR.1** Com `assistente.relatorios.ativo=false`, as rotas `/api/cliente/relatorios/**` dão 404 e o item de menu não aparece.
- **CAR.2** Dado o cenário calculado à mão da spec 15 (CA15.3, período 12 a 14/10), a prévia devolve `atendidas`, `fora_do_horario`,
  `primeira_resposta_mediana_s` e `passadas_para_a_equipe` iguais aos de `GET /api/atendimento/indicadores` e ao Início (P) no mesmo período.
- **CAR.3** Período inválido (desde > ate, 91 dias) dá o 422 da spec 15, com `{"detail": ...}`.
- **CAR.4** `POST /api/cliente/relatorios` grava um `periodo`; depois de novas mensagens que mudam o cálculo ao vivo, `GET .../{id}` devolve os
  números da emissão, e a prévia os novos.
- **CAR.5** O conteúdo emitido só tem as chaves do `ConteudoDoRelatorio`: com sentinelas semeadas (nome de contato, telefone, texto de mensagem
  com "botox", procedimento do `proximo_passo`), nenhuma aparece no JSON, no log nem no `log_servidor`.
- **CAR.6** Sem a V (tabelas ausentes ou chaves dela desligadas), `retomadas` e `proximos_passos` vêm `null` e a tela esconde os blocos.
- **CAR.7** Permissão: "Gestão" e o responsável leem e emitem; "Recepção" recebe 403; sessão de acesso `ver` lê e recebe
  `403 {"detail":"somente_leitura"}` ao emitir; `editar` emite e a auditoria do cliente tem a linha com `login 'equipe:<login>'`.
- **CAR.8** Toda resposta das rotas de relatório tem `Cache-Control: no-store`.

R2
- **CAR.9** Dado início do teste em 2026-11-29 e relógio em 2026-12-02 06:59, a volta não emite; às 07:00 emite `teste_d3` de 29/11 a 01/12, com
  `emitido_por = 'sistema'`; a volta seguinte não duplica (índice único), nem duas instâncias ao mesmo tempo.
- **CAR.10** O `teste_d10` cobre 29/11 a 08/12 e o `teste_d20` 29/11 a 18/12; o servidor parado no dia 3 e de volta no dia 12 emite o d3 e o d10
  na primeira volta (o d3 com o período dele, não o de hoje).
- **CAR.11** Cliente `suspenso` ou sem início do teste não recebe marco; a falha de um cliente não impede o outro, e o log não leva os números.
- **CAR.12** Nenhuma volta chama a Evolution nem o carteiro de e-mail (contadores dos falsos em zero).

R3
- **CAR.13** `PUT .../config` com 0, negativo, texto ou acima do teto dá 422; "Recepção" 403; válido grava e a prévia passa a ter `conta_em_reais`.
- **CAR.14** Com 4 marcados, 3 pré-agendados e valor R$ 350,00, o `teste_d20` traz `avaliacoes=7`, `total_centavos=245000`; trocar o valor
  depois não muda o emitido.
- **CAR.15** Sem valor médio, a chave `conta_em_reais` some e vem `conta_em_reais_motivo = "sem_valor_medio"` e a tela mostra o convite para informar; `teste_d3` e
  `teste_d10` nunca trazem o bloco.

Todas
- **CAR.16** Entre clientes: A não lista, não lê (404 no id de B) nem emite em B; o `teste_d3` de A não aparece em B; a tarefa emite cada um no
  seu `tenant_id`. `CatalogoDoIsolamentoTest` aceita `relatorio_emitido` e `relatorio_config` com `tenant_id` e a política padrão.
- **CAR.17** Suíte verde; `ContratoDasRotas*Test` com as rotas só no `openapi-atendimento.json`; ArchUnit e avisos sem crescer; no PESSOAL nada sobe.
- **CAR.18** A página imprimível cabe em uma folha A4 com o cenário cheio (teste de componente com o CSS de impressão) e mostra o logo só se
  `tem_logo`.
- **CAR.19** Volta: a imagem anterior sobe sobre um banco na V34.

R4
- **CAR.20** Com `assistente.relatorios.mensal.ativo=false`, nenhuma volta emite `mensal`. Ligada, com início do teste em 2026-10-15 e relógio em
  2027-01-01 06:59, a volta não emite; às 07:00 emite `mensal` de 01/12/2026 a 31/12/2026 com `emitido_por = 'sistema'`; a volta seguinte não
  duplica (índice único), nem duas instâncias ao mesmo tempo.
- **CAR.21** Recorte do teste: início em 2026-11-10 (`teste_ate` 2026-12-09) → o mensal de dezembro cobre 10/12 a 31/12; início em 2026-12-05 →
  nenhum mensal de dezembro; o servidor parado em 01/01 e de volta em 03/01 emite o de dezembro na primeira volta, com o período de dezembro.
- **CAR.22** O mensal traz os números da D4 iguais aos da prévia e de `GET /api/atendimento/indicadores` no mesmo período; nunca traz
  `conta_em_reais`, mesmo com valor médio informado; com as sentinelas do CAR.5, nenhuma aparece no JSON nem no log.
- **CAR.23** Cliente `suspenso`, sem início do teste ou o da instalação não recebe mensal; "Recepção" não vê o mensal (403, D9); a lista mostra
  "Relatório de dezembro de 2026"; entre clientes, o mensal de A não aparece em B; nenhuma volta chama a Evolution nem o carteiro de e-mail (D11).

## Testes exigidos

Sem rede real: `PostgresDeTeste`, `Clock` fixo, Evolution e carteiro falsos só para provar zero chamadas; nenhum WhatsApp.

- CAR.1, CAR.17 → `atendimento/relatorios/RelatoriosDesligadosTest` (chave em `false`; contexto do PESSOAL).
- CAR.2, CAR.3, CAR.6 → `atendimento/relatorios/CalculoDoRelatorioTest` (reusa o cenário de `CalculoDosIndicadoresTest` e compara com a rota da
  spec 15 e o Início da P).
- CAR.4, CAR.7, CAR.8, CAR.13 → `atendimento/relatorios/RelatoriosControllerTest` (`TesteDeIntegracao`, perfis Gestão/Recepção, sessões de acesso).
- CAR.5 → `atendimento/relatorios/RelatorioSemDadoPessoalTest` (sentinelas no banco, captura do log e do `log_servidor`).
- CAR.9 a CAR.12 → `atendimento/relatorios/MarcosDoRelatorioTest` (volta chamada direto, relógio avançado, duas threads emitindo o mesmo marco).
- CAR.14, CAR.15 → `atendimento/relatorios/ContaEmReaisTest`.
- CAR.16 → `isolamento/RelatoriosEntreClientesTest`.
- CAR.18 → `relatorio-impressao.spec.ts` (front).
- CAR.19 → `VoltaDosRelatoriosTest`.
- CAR.20 a CAR.23 → `atendimento/relatorios/RelatorioMensalTest` (volta chamada direto, relógio avançado, duas threads) e
  `PeriodoDoMesTest` (unitário, CAR.21); a parte entre clientes do CAR.23 também em `isolamento/RelatoriosEntreClientesTest`.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde; build do front.
- Homologação local com **nenhum WhatsApp real** (Evolution falsa): cliente semeado com 20 dias de conversas sintéticas (sem dado real), início
  do teste no passado, ligar as quatro chaves, avançar o relógio da homologação ou esperar a volta, abrir "Relatórios" como Gestão no celular e no
  computador, imprimir o do dia 20 em PDF (screenshot da tela e do PDF), conferir que os números batem com o Início; avançar o relógio para o
  dia 1 do mês seguinte ao fim do teste e conferir o mensal emitido, sem o bloco da conta em reais.

### Produção: o que muda, o que observar, como voltar

- Merge com as chaves desligadas: só tabelas vazias.
- Ligar R1 e R3 primeiro (a Ju testa a prévia com a 1ª clínica), depois R2 até o dia 3 do primeiro teste (o prazo do checklist) e R4 antes
  do dia 1 do mês seguinte ao fim do primeiro teste. Observar no log
  as emissões (cliente, tipo, id) e nenhum `ERROR` do percurso.
- Voltar: desligar as chaves; os emitidos ficam; a imagem anterior sobe sobre a V34 (CAR.19).

## Perguntas ao dono

Cada uma com as opções; a recomendada vem primeiro e marcada.

1. ~~Relatório mensal (D1)~~ **confirmada pelo dono em 2026-11-26: (b) junto agora** (fatia R4, CAR.20 a CAR.23). Não é a recomendada.
2. ~~Formato (D2)~~ **confirmada pelo dono em 2026-11-26: (a) tela do painel imprimível, PDF pelo navegador.**
3. ~~Entrega (D11)~~ **confirmada pelo dono em 2026-11-26: (a) a Ju manda pelo WhatsApp dela, o sistema não envia.**
4. ~~Conta em reais (D7, D8)~~ **confirmada pelo dono em 2026-11-26: (a) avaliações marcadas × valor médio informado
   pela clínica, só no dia 20.**
5. ~~Períodos dos marcos (D5)~~ **confirmada pelo dono em 2026-11-26: (a) acumulado desde o dia 1 (1–3, 1–10, 1–20).**
6. ~~Quem vê o relatório (D9)~~ **confirmada pelo dono em 2026-11-26: (a) só Gestão e o responsável.**
7. ~~Dia 10 (D10)~~ **confirmada pelo dono em 2026-11-26: (a) só números; a Ju escolhe as 2 conversas pelo "ver
   como".**
