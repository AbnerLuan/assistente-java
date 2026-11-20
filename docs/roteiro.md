# Roteiro da migração (specs restantes)

Ordem decidida em 2026-11-19 (o dono autorizou rodar todas em sequência, sem pedir permissão; decisões em
`docs/pendencias.md`). Python em linhas não vazias, sem comentário. Complexidade pelo fator medido nas fatias 02 a 05.

| # | Spec | Python | Complexidade | Situação |
|---|---|---|---|---|
| 01-05 | logs, números (7 rotas), webhook, login/usuários, status/opções/docs/agentes/serviços | — | — | mergeadas |
| 06 | Conversas, fatos, resumo, perfil, custos e admins (`rotas.py:1342-1725`, `custos.py`) | ~550 | média | mergeada 2026-11-20 |
| 07 | Números restantes: `conectar-novo`, `/qr`, `/reconectar`, `connection.update` da spec 35 | ~350 | média-alta | mergeada 2026-11-20 |
| 08 | Envio no WhatsApp (`canal.py`, `whatsapp.py`, `locks.py`), garantias 7 e 9 | ~450 | alta | |
| 10 | Cérebro do PESSOAL: laço do LLM, ferramentas, memória automática, `postar_no_servico` | ~900 | muito alta | |
| 09 | Passe entre painéis (`/api/auth/passe`, `/trocar`) | ~150 | média | |
| 11 | Central (`central.py`), possivelmente em duas specs | ~1.600 | muito alta | |
| 12 | ATENDIMENTO: núcleo da conversa (estado, modos, comandos, horário, transferência, pedido, provedor, retenção, nuvem) | ~1.300 | alta | |
| 13 | ATENDIMENTO: gateway da empresa, endpoint, `/gateway/retorno`, integração | ~1.300 | alta | |
| 14 | ATENDIMENTO: rotas do painel (conversas, contatos, bloqueios, config, grupos, aguardando, imagem) | ~800 | média | |
| 15 | ATENDIMENTO: indicadores (com `.csv`) e sugestões | ~650 | média | |
| 16 | ATENDIMENTO: envio em massa e agendador, possivelmente em duas specs | ~1.600 | muito alta | |
| 17 | ATENDIMENTO: assistente técnica (perguntar, fios) | ~650 | alta | |
| 18 | Corte para produção (front em `GET /`, guias no deploy, pendências "antes de subir", VPS) | infra | decisão do dono | |

A 09 vem depois da 10 por ordem de valor (o cérebro destrava o produto); a numeração segue a do inventário.
