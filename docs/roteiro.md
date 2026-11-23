# Roteiro da migração (encerrado)

**Migração encerrada em 2026-11-23.** O PESSOAL roda no Java desde 2026-11-22 (troca com `trocar.sh ida`) e o
ATENDIMENTO desde 2026-11-23 (`atendimento.sh ligar` e `abrir`, specs 19a e 19b). O backend Python virou histórico.
As próximas specs seguem o plano da reestruturação pós-migração em `docs/reestruturacao/README.md` (andamento em
`docs/reestruturacao/progresso.md`). O resto deste arquivo é o registro de como a migração foi feita.

Ordem decidida em 2026-11-19 (o dono autorizou rodar todas em sequência, sem pedir permissão; decisões em
`docs/pendencias.md`). Python em linhas não vazias, sem comentário. Complexidade pelo fator medido nas fatias 02 a 05.

| # | Spec | Python | Complexidade | Situação |
|---|---|---|---|---|
| 01-05 | logs, números (7 rotas), webhook, login/usuários, status/opções/docs/agentes/serviços | — | — | mergeadas |
| 06 | Conversas, fatos, resumo, perfil, custos e admins (`rotas.py:1342-1725`, `custos.py`) | ~550 | média | mergeada 2026-11-20 |
| 07 | Números restantes: `conectar-novo`, `/qr`, `/reconectar`, `connection.update` da spec 35 | ~350 | média-alta | mergeada 2026-11-20 |
| 08 | Envio no WhatsApp (canal, trava de envio, `CanalDaMensagem`, tratador do PESSOAL sem LLM, comandos, lembretes), garantias 7 e 9 | ~540 | alta | mergeada 2026-11-20 |
| 10 | Cérebro do PESSOAL: laço do LLM, ferramentas, memória automática, custos, `postar_no_servico`, transcrição | ~745 | muito alta | mergeada 2026-11-20 |
| 09 | Passe entre painéis (`/api/auth/passe`, `/trocar`) | ~165 | média | mergeada 2026-11-20 |
| 11a | Central: cliente, token, turno, idempotência e as 16 ferramentas de finanças e saúde | ~980 | muito alta | mergeada 2026-11-20 |
| 11b | Central: pendências e revisão do mês, com as rotinas de envio | ~660 | muito alta | mergeada 2026-11-20 |
| 12a | ATENDIMENTO: núcleo sem provedor (webhook, estado, bloqueios, modos, horário, comandos, aviso à equipe, retenção) | ~1.060 | alta | mergeada 2026-11-20 |
| 12b | ATENDIMENTO: pedido, provedor, IA na nuvem e agendador (veio da 16) | ~1.035 | alta | mergeada 2026-11-21 |
| 11c | Central: gastos fixos, edições e investimentos (specs 46-48 do Python = 14-16 da Central), 37 ferramentas | ~900 | alta | mergeada 2026-11-21 |
| 13a | ATENDIMENTO: transporte da empresa (endpoint, gateway, `/gateway/retorno`) | ~850 | alta | em andamento |
| 13b | ATENDIMENTO: integração no painel e comandos do colaborador | ~580 | alta | spec escrita |
| 14 | ATENDIMENTO: rotas do painel, `envio.py` e o envio pela conversa | ~717 | média | spec escrita |
| 15 | ATENDIMENTO: indicadores (com `.csv`), sugestões e custos do número | ~759 | média | spec escrita |
| 16 | ATENDIMENTO: envio em massa (o agendador foi para a 12b) | ~591 | muito alta | spec escrita |
| 17 | ATENDIMENTO: assistente técnica (perguntar, fios) | ~623 | alta | spec escrita |
| 18a | Esteira de CI no GitHub (cópia da do Python, parte de testes) | infra | baixa | mergeada 2026-11-21 (PR #1) |
| 18b | Código do corte do PESSOAL (`GET /`, painel, schema, `log_servidor`, expurgo, IP real, desligamento, pendências "antes de subir") | ~520 | alta | mergeada 2026-11-22 (PR #3) |
| 18c | Imagem, migrador, deploy na VPS, troca e rollback do PESSOAL, homologação local | infra | alta | 18c mergeada (PR #2, fixes #4 e #7), 18d mergeada (PR #6), 18e no PR #8; **troca do PESSOAL feita em 2026-11-22** |

**Mudança de ordem (dono, 2026-11-21):** o PESSOAL troca primeiro (18a, 18b, 18c), porque o ATENDIMENTO da empresa
ainda não tem uso real. Na VPS, só o serviço `assistente` passa a ser o Java; o `atendimento` segue no Python até as
specs 13a a 17, que voltam depois da troca (com o corte do ATENDIMENTO no fim).

A 09 vem depois da 10 por ordem de valor (o cérebro destrava o produto); a numeração segue a do inventário.

Specs "escritas" foram redigidas por agentes durante a maratona de 2026-11-19/20 e ainda não estão no repo: entram em `docs/specs/` quando a vez delas chegar (uma spec por vez, cada uma na sua branch).

**Troca do PESSOAL (2026-11-22, autorizada pelo dono na hora):** `trocar.sh ida` com `ESTADO=trocado`, containers do Java healthy, WhatsApp `open` sem QR novo, `monitorar.sh` 0, sites dos outros projetos 200 e o teste do dono pelo celular e pelo painel ok (DD8). O ATENDIMENTO fica fora (bloco 503) até as specs 13a a 17. A partir daqui, cada merge na `main` faz deploy no PESSOAL, com rollback da imagem (CA18.27).
