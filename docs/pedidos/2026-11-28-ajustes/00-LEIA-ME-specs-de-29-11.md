# Specs de 29/11 — o que implementar agora (versão final, 18h25)

Pasta: `docs/pedidos/2026-11-28-ajustes/`. Estado lido no GitHub às 18h02.

## Já feito (não repetir)

| Na `main` (PRs #96, #97, #99) | No `lote-c-29-11`, esperando merge |
|---|---|
| Lote A (Q1–Q4, Z, K1, K2, B, E), K3, H (Atualizações), N (negócio), D1–D3 (dados cadastrais), G1 (depois de conectar), G2 (Configurar a IA por etapas), I1 (camadas no banco). Migrações até a V34 | I2 (Configurações › IA), I3 (agente do cliente), I4 (cadastro sem o passo 3), G3 (IA por conversa e números ignorados). Migrações V35 e V36 |

## Implementar agora, nesta ordem

| # | O quê | Arquivo | Depende de |
|---|---|---|---|
| 0 | **Merge do `lote-c-29-11`** na `main` | — | — |
| 1 | **L — E-mails com a marca**: um modelo só para todos os e-mails; paleta, logo PNG, rodapé; "conta ativada" com o próximo passo; nada de "responda" no `nao-responda@` | `spec-l-emails-com-a-marca.md` | main |
| 2 | **O1 — Nomes e menu**: instalação vira "Deu Retorno (demonstração)"; itens de operação agrupados; "Conversas (técnico)"; envio em massa fora do menu | `spec-o-operacao-por-cliente.md` | main |
| 3 | **O2 — Qualidade da IA** (Sugestões) na ficha do cliente, com modo acompanhado/sombra por número | idem | O1 |
| 4 | **O3 — Página do número única** (Meu WhatsApp = aba Conexão; equipe vê todas as abas na ficha) e **uma lista só de "IA não responde"** (`contato_ignorado` × `bloqueio_contato`) | idem | O1, lote C |
| 5 | **O4 — Conversas e indicadores**: conversas na ficha, fila geral "Esperando a equipe" de todos os clientes, novos indicadores no painel do cliente | idem | O1 |
| 6 | **O5 — Acessos do cliente**: funções extras liberadas por cliente (envio em massa primeiro), desligadas por padrão | idem | O1 |
| 7 | **O6 — Técnico e logs por cliente** na ficha; filtro por cliente em Logs e Auditoria; itens saem do menu geral quando a aba existir | idem | O2–O5 |
| 8 | **O7 — Mais de um WhatsApp por cliente**: limite em Acessos do cliente (padrão 1), lista em Meu WhatsApp, seletor de número em Configurar a IA, Conversas, Início, Relatórios e números ignorados | idem | O3, O5 |
| 9 | **M — Memória do contato** (fatos, sobre a pessoa, resumo), copiando o desenho da memória do assistente pessoal, com filtro de dado sensível e chave desligada; **M3**: memória nas retomadas e só o nome preferido no envio em massa | `spec-m-memoria-do-contato.md` | lote C; em paralelo com O2–O7 (o `{nome}` do envio em massa depois da O5) |

L e O1 podem correr em paralelo. Migrações novas a partir da V37, na ordem de merge.

**Não implementar agora (V2):** tudo o que está em `standby.md` e na nota "V2 — ideias" do cofre.

## Regras

- `/abner:spec` a partir do arquivo indicado; uma entrega = uma branch = um PR; suíte completa antes do PR.
- As "Decisões" do pedido estão fechadas pelo Abner; as "(recomendação)" foram aceitas. Só reabrir se o código mostrar
  que não cabe, e dizer no PR.
- Cada PR acrescenta a entrada em `novidades.md` (Atualizações, spec H).
- Pendências que não são código (política de privacidade, termos, nota de teste no emissor) vão listadas no PR.

## Prompt para colar no Claude Code

```
Leia docs/pedidos/2026-11-28-ajustes/00-LEIA-ME-specs-de-29-11.md (versão final, 18h25) e siga a tabela
"Implementar agora".
1. Se o lote-c-29-11 ainda não estiver na main, termine o que faltar nele e mergeie primeiro.
2. Depois, uma entrega por branch e PR, gerando cada spec com /abner:spec e implementando com /abner:entrega:
   L (spec-l-emails-com-a-marca.md) e O1 em paralelo; depois O2, O3, O4, O5, O6 e O7
   (spec-o-operacao-por-cliente.md); e M com M3 (spec-m-memoria-do-contato.md) em paralelo com as O, a partir do
   lote C, reaproveitando a memória do assistente pessoal como a tabela "De onde copiar" indica.
3. No O3, antes de codar, compare contato_ignorado (V35) com bloqueio_contato (V1) no atendimento e me diga a
   diferença; o objetivo é uma lista só de "IA não responde".
4. M: filtro de dado sensível obrigatório e chave desligada por padrão.
5. Não implemente nada do standby.md.
6. Suíte completa antes de cada PR; entrada em novidades.md em cada um; migrações a partir da V37.
```
