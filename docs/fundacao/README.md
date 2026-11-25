# Fundação multi-cliente

Criado em 2026-11-24. Vem depois da reestruturação (specs 20 a 29). É o item 2 da fase 3 do checklist de lançamento e
destrava conta, cobrança e o painel do cliente do Deu Retorno. Uma spec por vez, no fluxo normal (`/abner:spec` →
`/abner:entrega` → PR com `pronto` verde).

Leitura obrigatória antes de cada spec: este arquivo, `docs/auditoria/00-resumo.md` (os 67 achados **BANCO** e a seção 7),
as ADRs em `docs/adr/` e o desenho do produto no cofre do Obsidian:
`C:\Users\Abner\Documents\obsidian-deuretorno\DeuRetorno\40-Produto\deu-retorno-ferramenta.md` (§3 e §4) e
`40-Produto\plataforma-whatsapp.md` (§3, modelo 4). O cofre é só leitura.

## Decisões do dono (2026-11-24)

1. **O PESSOAL não entra no banco multi-cliente.** Continua instalação separada, com banco próprio. ~~Sem `tenant_id`~~:
   **revisto pelo dono em 2026-11-25 (D1 da F2): o PESSOAL também tem `tenant_id` e RLS**, com um cliente só (o 1), porque
   a ideia é oferecê-lo aos clientes no futuro. O código e o schema são os mesmos; a diferença é configuração. (Ideia
   futura, fora deste plano: oferecer um assistente do tipo PESSOAL ao dono da empresa cliente, para perguntar e receber
   respostas sobre o atendimento dele.)
2. **Uma instância do backend por instalação.** Sem travas distribuídas agora. Escalar sozinho (ex.: Kubernetes) é
   possibilidade futura: **código novo não cria estado em memória que impeça duas instâncias** sem registrar o motivo
   (a lista do que hoje supõe instância única está no resumo da auditoria, achado transversal 19). Registrar na ADR-009.
3. **O dono vira usuário do banco**, com papel de equipe. A `ADMIN_PASSWORD` do `.env` serve só para criar esse usuário
   na primeira subida e depois sai.
4. **O histórico importado do Python v1 sai**: `historico_migrado`, `meta.migracao_v1`, `HistoricoMigrado` e o
   `foi_migrada`. Nada disso vai para o PostgreSQL.
5. **Webhook "pelo menos uma vez"**: o evento é marcado como tratado só depois de tratado; reentrega cai na idempotência
   pelo `wa_msg_id` (garantia 6). Perder mensagem de cliente pagante é pior que tratar duas vezes.
6. **Prazo: 2 semanas para F1 a F4.** Se estourar, os primeiros testes de clientes entram numa instalação separada por
   cliente, ativada à mão, enquanto a fundação termina.

Decisões que já valiam: não há dado de cliente em produção, então o banco pode ser redesenhado (2026-11-23); Postgres no
mesmo servidor da Evolution, com banco e usuário próprios; Flyway; Testcontainers nos testes.

## As specs

| Spec | O que faz | Pronto quando |
|---|---|---|
| **F1 — PostgreSQL e Flyway** | Troca o SQLite pelo PostgreSQL nas duas instalações (PESSOAL e ATENDIMENTO), com o Java dono do schema por Flyway (`V{n}__descricao.sql`). Corrige os achados BANCO de tipo: datas com fuso (`timestamptz`), JSON em `jsonb`, booleanos e inteiros com tipo certo, chaves estrangeiras. `@Transactional` nos casos de uso no lugar de gravações avulsas e travas onde couber. Repositórios na camada `infra/`. Testes com Testcontainers. Migra os dados do PESSOAL (ensaio, conferência por contagem e amostra, volta para o SQLite se falhar). Sai tudo o que existia por causa do SQLite (`PragmasDoSqlite`, `TextoParaBanco`, `ConferenciaDoSchema`, `schema-python.sql`, migrador herdado) e o histórico do v1 | Suíte e teste de contrato verdes; PESSOAL em produção no Postgres com os dados conferidos; volta testada |
| **F2 — cliente (`tenant`) e RLS** | Tabelas `parceiro` e `cliente`. `tenant_id` em toda tabela de negócio do ATENDIMENTO, com chaves compostas `(tenant_id, id)`. RLS com `SET LOCAL app.tenant_id` por transação; usuário da aplicação sem `BYPASSRLS` e sem ser dono das tabelas; migrações com outro usuário. Cliente resolvido só de fonte confiável: painel pelo login, webhook pela instância da Evolution, API do gateway pela chave. Testes que falham se existir tabela de negócio sem `tenant_id` ou sem política, e testes de leitura e escrita cruzadas entre dois clientes | Um teste com dois clientes prova que nenhum vê nem altera o do outro, por nenhuma rota, webhook ou tarefa |
| **F3 — tarefas de fundo e limites por cliente** | Agendador, retomadas, expurgo, envio em massa, realertas e indicadores percorrem os clientes e definem o `tenant_id` antes de cada unidade de trabalho. Limites por cliente: mensagens por hora, custo de IA por mês (aviso a 80%), envio em massa. Webhook passa a "pelo menos uma vez" (decisão 5) | Teste por tarefa com dois clientes; falha de um cliente não para os outros |
| **F4 — equipe e acesso entre clientes** | Papel "equipe Deu Retorno" fora do RLS do cliente; o dono vira usuário (decisão 3). Acesso da equipe a um cliente define o `tenant_id` dele e grava na auditoria desse cliente (base do "ver como o cliente"). Tabelas de conta, assinatura e pagamento previstas fora do RLS (só o modelo; as telas são dos blocos seguintes) | Teste prova que a equipe vê os dois clientes, que cada acesso fica na auditoria do cliente e que o cliente nunca vê a camada da equipe |

Regras para as quatro:
- Contrato da API estável: o painel atual continua funcionando. Mudança de contrato só com aviso ao dono e o painel junto.
- Mover e renomear em commits separados de mudar lógica.
- Deploy acontece no merge: antes de mergear, dizer o que observar em produção e como voltar.
- Linha de base do ArchUnit e dos avisos não cresce.
- Manter `docs/fundacao/progresso.md` (mesmo formato do da reestruturação).

## Depois da F4 (fora deste plano)

Na ordem do checklist: conta e cadastro (Google, e-mail, aceite, aprovação, provisionamento), cobrança no Asaas, painel do
cliente, atendimento que vende (retomada configurável, modelo de estética, Google Agenda), suporte, relatórios.

## Riscos

- **Vazamento entre clientes.** Mitigação: RLS no banco (não só filtro no código) e os testes que travam a regra na F2.
- **Migração do PESSOAL perder dado.** Mitigação: ensaio com cópia, conferência e volta testada na F1.
- **Duas reescritas.** Mitigação: repositórios reescritos uma vez só, na F1, já no lugar certo.
- **Prazo.** Mitigação: plano B da decisão 6.
