# admins

`/api/admins`: lista, inclui e remove quem pode usar comandos em grupos do WhatsApp (tabela `admin`, global, sem número).
1 arquivo, 97 linhas. Nenhum módulo importa `admins`.
Estado: pequeno. SQL do SQLite direto no controller, corpo validado à moda pydantic e saída em `Map`.

Caminhos relativos a `src/main/java/br/com/confirmia/assistente/`. Painel = `frontend/` do commit `2615734` do repo Python.

| # | Achado | Arquivo:linha | Tipo | Evidência | Risco de mexer | Esforço | Proposta |
|---|---|---|---|---|---|---|---|
| 1 | SQL direto no controller: `SELECT *`, `INSERT OR IGNORE` (só SQLite), data como texto com formatador próprio | admins/AdminsController.java:34, :47, :75-78, :85 | BANCO | `INSERT OR IGNORE` não existe no PostgreSQL | baixo | P | Fundação: repositório na `infra/`, `ON CONFLICT DO NOTHING`, `timestamptz` |
| 2 | A tabela `admin` é global (uma pessoa, sem número), "por desenho do schema" | admins/AdminsController.java:30 | BANCO | Javadoc da classe | médio | M | Fundação multi-cliente: decidir o escopo (por cliente, por número) junto com o `tenant_id` |
| 3 | Corpo `{jid}` validado à mão com `Pydantic.objeto/faltando/texto` | admins/AdminsController.java:54-69 | 1 | O 422 aparece na tela de Admins como "jid: msg" (`shared/erro.ts:13-17`) | baixo | P | Record + tradutor único do 422 em `compat/` (mesmo achado de `conversas` #2) |
| 4 | Saída como `LinkedHashMap` | admins/AdminsController.java:91-96 | 3 | Forma fixa `{jid, criado_em}` | baixo | P | Record `Admin(jid, criadoEm)` |
| 5 | Normalização de jid vem de `webhook.Jids` | admins/AdminsController.java:26, :71, :85 | DEP | `Jids` também é usado por `conversas` (`ConversasController`, `ModelosDeConversa`, `ExibicaoDeMensagem`) | baixo | P | `Jids` vai para a base do WhatsApp (`shared/whatsapp` ou o pacote `historico`), fora de `webhook` |

## Dependências

**Usa:** `nucleo` (`ComCorpoJson`, `ErroHttp`, `Erros`, `ExigePermissao`, `Pydantic`); `webhook` (`Jids`).

**Usado por:** nenhum módulo pelo código. A tabela `admin` também é lida por `agentes/RespostaDoAgente` (quem pode usar comandos em grupo): acoplamento pelo banco, não pelo código.

## Dúvidas para o dono

1. `POST /api/admins` devolve 201 mesmo quando o jid já existia (`INSERT OR IGNORE`, `AdminsController.java:75-79`), herdado do Python. Pode passar a ser 200 nesse caso, como em `POST /api/conversas`? É mudança de contrato.
