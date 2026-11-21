# Roteiro da migração (specs restantes)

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
| 13a | ATENDIMENTO: transporte da empresa (endpoint, gateway, `/gateway/retorno`) | ~850 | alta | parada na branch (volta depois da troca do PESSOAL) |
| 13b | ATENDIMENTO: integração no painel e comandos do colaborador | ~580 | alta | spec escrita |
| 14 | ATENDIMENTO: rotas do painel, `envio.py` e o envio pela conversa | ~717 | média | spec escrita |
| 15 | ATENDIMENTO: indicadores (com `.csv`), sugestões e custos do número | ~759 | média | spec escrita |
| 16 | ATENDIMENTO: envio em massa (o agendador foi para a 12b) | ~591 | muito alta | spec escrita |
| 17 | ATENDIMENTO: assistente técnica (perguntar, fios) | ~623 | alta | spec escrita |
| 18a | Esteira de CI no GitHub (cópia da do Python, parte de testes) | infra | baixa | em andamento |
| 18b | Código do corte do PESSOAL (`GET /`, painel, schema, `log_servidor`, expurgo, IP real, desligamento, pendências "antes de subir") | ~520 | alta | spec em redação |
| 18c | Imagem, migrador, deploy na VPS, troca e rollback do PESSOAL, homologação local | infra | alta | spec em redação |

**Mudança de ordem (dono, 2026-11-21):** o PESSOAL troca primeiro (18a, 18b, 18c), porque o ATENDIMENTO da empresa
ainda não tem uso real. Na VPS, só o serviço `assistente` passa a ser o Java; o `atendimento` segue no Python até as
specs 13a a 17, que voltam depois da troca (com o corte do ATENDIMENTO no fim).

A 09 vem depois da 10 por ordem de valor (o cérebro destrava o produto); a numeração segue a do inventário.

Specs "escritas" foram redigidas por agentes durante a maratona de 2026-11-19/20 e ainda não estão no repo: entram em `docs/specs/` quando a vez delas chegar (uma spec por vez, cada uma na sua branch).
