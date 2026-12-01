# AG8 — Agenda: equipe do Deu Retorno e indicadores

Origem: pedido do dono de 01/12/2026, `docs/pedidos/2026-12-01-agenda/spec-ag-agenda.md` (seção "AG8 — Equipe do Deu Retorno e indicadores" e o
risco 2, custo por marcação). Última das oito entregas; lê o que AG1 a AG7 gravam (`agenda_evento`, `agenda_compromisso`, `agenda_ocupacao`,
`agenda_envio`, `agenda_espera`, `agenda_comando`, `atendimento_pedido.agenda_json`). Branch `spec-ag8-agenda-indicadores-e-equipe`. **Sem migração**
(se a implementação precisar de índice para os indicadores, reserva a próxima livre e registra aqui).

## Objetivo
Mostrar ao cliente o que a agenda rende ("a IA marcou N horários fora do expediente") e à equipe do Deu Retorno a situação e o custo da agenda de cada
cliente, sem abrir exceção no isolamento: a equipe só vê a agenda de um cliente pelo acesso explícito e auditado.

## Decisões

Valem D1 a D15, os Princípios e AG1 a AG7. **[código]** = o código manda; **[recomendação]** = escolha desta spec.

- **DG8.1 [código] — A função já existe.** A função extra `agenda` em Acessos do cliente (liga/desliga com motivo e histórico em
  `equipe.funcao_do_cliente`) entrou na AG1 (DA3). A AG8 não cria função; acrescenta à ficha a situação e garante o efeito de desligar (DG8.2).
- **DG8.2 [recomendação] — Desligar com a agenda em uso (CAG8.1).** Desligar a função fecha o `PortaoDaAgenda` no pedido seguinte: a IA volta ao
  pré-agendamento (o pedido é o golden de hoje, CAG4.1); os laços (efeitos, confirmação, lista de espera, resumo, expiração) conferem o portão **por
  cliente a cada volta** e não enviam nada (reservas já feitas e não enviadas viram `pulada` com motivo `agenda_desligada`); comandos no grupo deixam
  de ser reconhecidos (o grupo volta a ser ignorado); o menu e as rotas da agenda respondem 404 (AG2). Nada é apagado: compromissos, espera e
  histórico ficam e voltam ao religar; pendentes ficam congelados e expiram na primeira volta depois de religar. Retenção e exclusão do titular seguem
  rodando (DA7).
- **DG8.3 [recomendação] — Definições dos indicadores** (período `[de, ate)` em datas do fuso da agenda; por agenda e somados no cliente):
  - **Marcados** por origem (`ia`, `painel`, `grupo`): eventos `criado` com `em` no período (pendentes da IA contam quando viram `aprovado`, pela data
    do `aprovado`; os que expiraram não contam).
  - **Marcados pela IA fora do horário de atendimento:** dos marcados pela IA, os que têm o `em` do evento fora do `horario_json` do número da conversa
    (`HorarioComercial`, no fuso do número; feriados do próprio horário), em número e percentual dos marcados pela IA, com a divisão **feriado**, **fim
    de semana** e **noite** (primeira que se aplica, nessa ordem; "noite" = qualquer outro momento fora do horário). Número sem horário configurado:
    nada conta como fora (não se inventa horário).
  - **Remarcados** e **cancelados**: eventos `remarcado` e `cancelado` no período, por origem; `expirado` à parte.
  - **Taxa de confirmação:** compromissos com `confirmacao_pedida` cujo `inicio` cai no período e que receberam `confirmado` antes do `inicio`, sobre
    os que receberam `confirmacao_pedida`.
  - **Faltas e taxa:** compromissos com `inicio` no período em `faltou`, sobre `atendido + faltou`; "sem registro" (passados, nem um nem outro) à parte.
  - **Recuperados pela lista de espera:** a consulta da AG6 (DG6.10).
  - **Ocupação por profissional:** minutos das ocupações (`agenda_ocupacao` de compromissos não cancelados, encaixe incluído, cortadas ao período)
    sobre minutos de expediente do recurso no período (expediente próprio ou o da agenda, menos feriados e bloqueios), em %; só profissionais.
  - Todos derivados de `agenda_evento`/`agenda_compromisso`/`agenda_ocupacao` no momento da consulta, sem tabela de agregados (CAG8.2).
- **DG8.4 [código] — Onde aparecem no painel do cliente.** `cliente/indicadores` (O4) ganha a seção **Agenda** quando a função está ligada, pela rota
  `GET /api/cliente/indicadores/agenda?periodo=&de=&ate=` (mesmos períodos da O4: hoje, 7, 30, personalizado; mesma função de painel
  `atendimento_indicadores` ver), e o CSV da O4 ganha as linhas da agenda. O destaque no topo da seção: "A IA marcou N horários fora do horário de
  atendimento (P% das marcações da IA)". O Início (AG3) mostra só o número dos últimos 7 dias com link para a seção.
- **DG8.5 [código] — Relatório mensal (spec R).** `atendimento/relatorios/CalculoDoRelatorio` e `ConteudoDoRelatorio` ganham o bloco "Agenda" (marcados
  por origem, fora do horário, faltas e taxa, recuperados) quando a função estava ligada em algum momento do mês (histórico de `equipe.funcao_do_cliente`).
  Sem a função, o relatório é idêntico ao de hoje (golden).
- **DG8.6 [código] — Ficha do cliente na equipe.** Aba **Agenda** na ficha (`equipe/operacao-na-ficha/`), no padrão das outras abas: abre o acesso de
  leitura da visita (spec U5 lote 3, `AcessoNaFicha`, auditado na auditoria do cliente) e lê as rotas do cliente: situação (ligada/desligada, agenda
  ativa, `modo_ia`, serviços ativos e marcáveis pela IA, recursos por tipo, números apontados, grupo configurado, confirmação/lembrete/lista de espera,
  avisos ao dono) por `GET /api/cliente/agenda/situacao` (rota nova do cliente, função `agenda` ver), os indicadores da DG8.3 e o atalho **"Abrir a agenda como o
  cliente"** para o "Ver como" em `cliente/agenda` (editar exige a confirmação com motivo que o "ver como" já pede). Nenhuma rota da equipe lê tabela da
  agenda pela camada da equipe (CAG8.3).
- **DG8.7 [recomendação] — Técnico (só equipe).** Na aba Técnico da ficha (O6): o filtro de origem dos logs ganha "agenda" (os laços e ferramentas da
  agenda logam com o cliente ligado na thread, `ContextoDoCliente.propagar`; conferir que nenhum log da agenda sai sem cliente) e o quadro **Uso da IA na
  agenda**: pedidos com ferramentas da agenda, voltas por pedido (média e p90, de `agenda_json.voltas`), pedidos que terminaram `fora_do_contrato` com
  ferramenta, **custo por marcação** (soma de `agenda_json.custo_usd` dos pedidos com efeito `marcar` não simulado ÷ marcações da IA), custo dos comandos do
  grupo (`agenda_comando.custo_usd`, por comando) e envios ativos do período por tipo e estado (`agenda_envio`). Rota `GET /api/cliente/agenda/uso-da-ia` só na
  sessão de acesso da equipe (custo em dólar não aparece ao cliente, como na O4); para o cliente, 403.
- **DG8.8 [recomendação] — Desempenho.** Os indicadores de 30 dias de uma agenda com 3.000 compromissos respondem em menos de 1 s no banco de teste;
  se não, a entrega acrescenta índice (migração reservada na hora) em `agenda_evento (tenant_id, tipo, em)`.

## Escopo
1. `IndicadoresDaAgenda` (DG8.3) e as rotas `GET /api/cliente/indicadores/agenda` (+ CSV), `GET /api/cliente/agenda/situacao`, `GET /api/cliente/agenda/uso-da-ia`.
2. Seção Agenda nos Indicadores do cliente e número no Início (DG8.4); bloco no relatório mensal (DG8.5).
3. Aba Agenda na ficha da equipe e o atalho do "ver como" (DG8.6); quadro técnico e filtro de logs (DG8.7).
4. Efeito completo de desligar (DG8.2), conferido ponta a ponta.
5. `docs/contrato/openapi-atendimento.json` (rotas novas), golden das rotas, `rotas-entre-clientes.json`.

## Fora do escopo
- Novos indicadores além da DG8.3; exportação além do CSV da O4; comparação entre clientes; painel geral de agenda de todos os clientes.
- Preço da agenda (plano ou adicional) e cobrança: decisão do dono (Perguntas).
- Mudar o mecanismo de acesso da equipe (F4/U5).

## Arquivos e interfaces
- `agenda` (raiz): `IndicadoresDaAgenda` (interface: `Indicadores calcular(agendaId | todas, LocalDate de, LocalDate ate, ForaDoHorario regra)`, onde
  `ForaDoHorario` é uma interface funcional `(numeroId, Instant) -> Categoria?` que o `atendimento` implementa com `HorarioComercial`, mantendo
  `agenda` sem depender de `atendimento`); `application/IndicadoresDaAgendaPadrao`; `domain/OcupacaoDoRecurso` (minutos de expediente e ocupados).
- `atendimento/agenda/`: `IndicadoresDaAgendaController`, `SituacaoDaAgendaController`, `UsoDaIaNaAgenda`, `ForaDoHorarioDoNumero`.
- Alterados: `atendimento/indicadores/CsvDosIndicadores`, `atendimento/relatorios/CalculoDoRelatorio`, `ConteudoDoRelatorio`, `InicioController`
  (número da agenda); front `cliente/indicadores/`, `cliente/inicio`, `equipe/operacao-na-ficha/` (aba Agenda), `equipe/tecnico/`.

## Critérios de aceite
- **CAG8.1** Com a agenda em uso (compromissos futuros, confirmações reservadas, entradas na espera, grupo com comandos), desligar a função: o próximo
  pedido à IA é o golden sem ferramentas; nenhuma mensagem ativa, aviso ou resumo sai depois (reservas viram `pulada`); um comando no grupo é ignorado;
  as rotas da agenda respondem 404; nenhuma linha da agenda é apagada; religar traz tudo de volta e os pendentes vencidos expiram na primeira volta.
- **CAG8.2** Num cenário fixo (semente com eventos de todas as origens e situações, feriado, fim de semana e noite, ocupação com pausa e encaixe), cada
  indicador da DG8.3 é igual ao valor calculado à mão a partir de `agenda_evento` e das tabelas do cenário, inclusive o percentual fora do horário e a
  ocupação por profissional.
- **CAG8.3** A equipe só vê a agenda e os indicadores de um cliente por um acesso explícito da ficha ou do "ver como", e cada abertura e
  encerramento fica na auditoria do cliente (garantia de acesso auditado da F4); sem acesso, as rotas respondem 401/403; nenhuma rota da equipe lê
  tabela `agenda_*` pela camada da equipe.
- **CAG8.4** Indicadores do cliente: a seção Agenda só aparece com a função ligada; o CSV traz as linhas; o relatório mensal sem a função é idêntico ao
  golden e, com ela, traz o bloco.
- **CAG8.5** Uso da IA na agenda: voltas por pedido, custo por marcação e custo dos comandos batem com `agenda_json` e `agenda_comando` do cenário;
  para a sessão do cliente a rota responde 403.
- **CAG8.6** Os logs da agenda aparecem só na ficha do cliente deles (filtro "agenda"), nunca com texto de contato.
- **CAG8.7** Desempenho da DG8.8.

## Testes exigidos
Integração com PostgreSQL de teste e cenário sintético (nenhum dado real), `RelogioDeTeste`.
- CAG8.1 → `atendimento/agenda/DesligarAAgendaTest` (pela rota `PUT /api/equipe/clientes/{id}/acessos/agenda`).
- CAG8.2 → `agenda/IndicadoresDaAgendaTest` (cenário fixo, valores esperados escritos à mão) e `agenda/domain/OcupacaoDoRecursoTest` (unidade).
- CAG8.3 → `isolamento/AgendaNaFichaTest` (barreira da camada da equipe, auditoria) e `rotas-entre-clientes.json`.
- CAG8.4 → `atendimento/indicadores/IndicadoresDoClienteTest` (seção), golden do CSV e do relatório.
- CAG8.5 → `atendimento/agenda/UsoDaIaNaAgendaTest`. CAG8.6 → `logs/LogsDaAgendaNaFichaTest`. CAG8.7 → `agenda/IndicadoresDesempenhoTest`.
- Specs do Angular: seção de indicadores, número do Início, aba da ficha e quadro técnico.

## Verificação ponta a ponta
- `python scripts/suite.py backend` e `npm test`.
- Demonstração: depois das verificações da AG4 a AG7, conferir que os indicadores do período batem com o que foi feito (marcações à noite contadas como
  fora do horário, faltas, recuperados); abrir a ficha na equipe e ver a auditoria do acesso; desligar a função e ver o pré-agendamento voltar e os
  envios pararem; religar.

## Perguntas para o dono
- Preço: a agenda entra no plano de R$ 297 ou é adicional? O custo por marcação medido aqui (DG8.7) é o dado para decidir; a função por cliente permite as duas coisas.
