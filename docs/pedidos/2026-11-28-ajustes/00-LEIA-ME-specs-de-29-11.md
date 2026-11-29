# Specs de 29/11 — ordem e prompt para o Claude Code

Todas nesta pasta (`docs/pedidos/2026-11-28-ajustes/`). Estado lido: `origin/main` em `d5e46fe1` (PR #91).
Já em andamento no Claude Code (não repetir): Q1–Q4, Z, W4/W5, B, E, K1/K2.

## Ordem

| # | Arquivo | O que é | Pode começar | Depende de |
|---|---|---|---|---|
| 1 | `spec-h-atualizacoes.md` | Menu Atualizações na equipe + passo no `/abner:entrega` | Já | — |
| 2 | `spec-n-negocio-no-lugar-de-clinica.md` | "Negócio" no lugar de "clínica" em todos os textos | Após merge de Q1–Q4, Z, W | Q, Z, W |
| 3 | `spec-g-ajustes-do-atendimento.md` | G1 próximo passo ao conectar; G2 Configurar a IA por etapas + fuso; G3 IA por conversa e números ignorados | Após N | Q (WhatsApp, Início) |
| 4 | `spec-i-ia-em-camadas.md` | I1 camadas no banco; I2 Configurações › IA no admin; I3 agente do cliente + IA (avançado); I4 cadastro sem passo 3 | I1–I3 já; I4 depois | I4: Q2 e G2 |
| 5 | `spec-d-dados-cadastrais.md` | Dados do negócio, responsável e cobrança, com histórico | Após N e Q | Q (Minha conta) |
| 6 | `spec-m-memoria-do-contato.md` | Memória do contato (fatos, sobre, resumo) no atendimento | Por último, chave desligada; só depois de o Abner validar as decisões D2–D7 | I1, G3 |

Em espera: `standby.md` (mais de um WhatsApp por cliente).

Antes da primeira clínica pagante, o mínimo: **G1, I3 e I4** (sem elas a IA não usa o que a clínica informa).

## Regras para todas

- Uma spec do repositório por arquivo, gerada com `/abner:spec` a partir do pedido; uma entrega = uma branch = um PR.
- As "Decisões" marcadas "(Abner, 29/11)" estão fechadas; as "(recomendação)" o Abner aceitou em 29/11 (exceto na M, que aguarda validação) — só reabrir
  se o código mostrar que não cabe, e dizer no PR.
- Número de migração: o próximo livre na hora da branch (V31 e V32 já estão reservadas em branches abertas).
- Nenhum texto novo com "clínica" (spec N). Toda entrega acrescenta a entrada em Atualizações (spec H) assim que a H
  estiver na main.
- Pendências que não são código (política de privacidade, termos, nota de teste no emissor nacional) estão no fim de
  cada spec: listar no PR, não implementar.

## Prompt para colar no Claude Code

```
Leia docs/pedidos/2026-11-28-ajustes/00-LEIA-ME-specs-de-29-11.md e siga a ordem da tabela.
Para cada linha liberada (coluna "Pode começar"), gere a spec do repositório com /abner:spec a partir do arquivo
indicado e implemente com /abner:entrega, uma entrega por branch e PR. Respeite as dependências: não comece uma
entrega cujo pré-requisito ainda não está na main; nesse caso passe para a próxima liberada.
Comece pela H (Atualizações) e pela I1. Antes de cada PR, rode a suíte completa.
Se uma decisão "(recomendação)" não couber no código, pare naquela entrega e me explique o motivo.
```
