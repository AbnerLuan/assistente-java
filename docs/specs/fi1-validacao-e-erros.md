# FI-1 — Fim das imitações: validação de entrada e erros de borda

## Objetivo
A validação de entrada imita o pydantic do Python (coerção frouxa, campos `type`/`input`/`ctx` no 422, posição do
erro de JSON no formato do Python, corpo validado antes do token) e uma cópia do jiter só para o passe. Ninguém observa
essas imitações: o painel lê só `loc` e `msg` do 422 (`frontend/src/app/shared/erro.ts`) e manda sempre o tipo JSON
nativo. Este lote tira as imitações, com a lista de mudanças de comportamento abaixo, e deixa a validação simples para
as specs 24-29 migrarem para Bean Validation sem copiar o pydantic.

## Decisões
- **D1 (dono, 2026-11-23):** os lotes "fim das imitações" ficam fora das 23+, cada um com a lista de mudanças no PR; as
  listadas em `docs/auditoria/00-resumo.md` (FI-1) contam como aprovadas.
- **D2 (sessão, conferido em 2026-11-24):** o painel não depende da coerção frouxa: todo campo int/bool coagido hoje
  recebe do painel o tipo nativo (conferência por arquivo:linha no PR). A Central não chama estas rotas.
- **D3 (sessão):** o formato do 422 continua `{"detail": [{"loc": [...], "msg": "..."}]}` (ADR-004): saem só `type`,
  `input`, `ctx` e `url`; `loc` e `msg` ficam iguais, inclusive os textos em inglês (mudar texto é do FI-4).
- **D4 (sessão):** a infraestrutura de validação continua a de hoje (`base.erro.Pydantic` e os `ModelosDe*`), só sem a
  coerção e sem os campos; a troca por Bean Validation é das specs de módulo (ADR-005). Renomear `Pydantic` fica para
  quando ela sair.

## Mudanças de comportamento (a lista aprovada)
1. **Coerção frouxa sai** (`nucleo #12`, `logs #2`): campo `int` só aceita número inteiro JSON (`5`; não `"5"`, `5.0`,
   `true`); campo `bool` só aceita `true`/`false` (não `"true"`, `"yes"`, `1`). O que hoje é coagido passa a dar 422
   com a mesma `loc` e uma `msg` de tipo (ex.: `Input should be a valid integer`).
2. **Corpo do 422 sem `type`, `input`, `ctx`, `url`** (`atendimento-painel #1`).
3. **JSON malformado:** o `loc` do erro de JSON inválido deixa de levar a posição no formato do Python (`nucleo #2`)
   e passa a `["body"]` com `msg` `JSON decode error`.
4. **Ordem token → permissão → corpo** (`nucleo #5`): pedido sem token ou com token inválido dá 401 antes de qualquer
   validação de corpo (hoje JSON malformado sem token dá 422).
5. **Passe sem o jiter** (`nucleo #3`, `sessao #2, #3`): `POST /api/auth/passe/trocar` lê o corpo com o Jackson; erro de
   corpo segue a regra 3. Os 137 casos do jiter saem; ficam os casos de comportamento do passe.
6. **405 sem `Content-Length` explícito** (`nucleo #8`): o 405 sai pelo caminho normal do Spring/Tomcat, com o mesmo
   status e corpo.

## Escopo
- `base.erro` (Pydantic, ErroDeCampo, TratadorDeErros), `base.json` (o que só existia para o erro do Python),
  `sessao` (JsonDoJiter sai), o interceptor de sessão (ordem da D4), e os `ModelosDe*` que chamam a coerção.
- Contrato: o schema do erro de validação em `docs/contrato/openapi-{pessoal,atendimento}.json` sem `type` (e o que
  mais a mudança tirar); o `ContratoDasRotas*Test` e os testes de contrato verdes.
- Golden (22c): os goldens de 422 regravados, com o diff de cada um no PR (só `type`/`input`/`ctx`/`url` somem e, onde a
  regra 1 ou 3 se aplica, a `msg`/`loc` mudam).
- Testes: os que conferem a imitação (coerção, `type`, posição do jiter) mudam junto, cada um citado no PR como "muda
  pela regra N"; os de comportamento (status, `loc`, `msg` de campo faltando, limites) não mudam.
- `CLAUDE.md`/`.claude/rules/java.md` (o 422 tem só `loc` e `msg`), `docs/pendencias.md`, `progresso.md`.

## Fora do escopo
- Bean Validation (specs de módulo); textos em português (FI-4); 500 por dado ruim (FI-2); rotas que imitam o FastAPI
  (FI-3); entradas da Evolution (FI-5).

## Critérios de aceite
- **CAFI1.1** Dado uma rota com campo `int`, quando recebe `"5"`, `5.0` ou `true`, então 422 com a `loc` do campo; com
  `5`, então o mesmo de hoje.
- **CAFI1.2** Dado uma rota com campo `bool`, quando recebe `"true"`, `1` ou `"yes"`, então 422; com `true`, o de hoje.
- **CAFI1.3** Dado qualquer 422 de validação, quando lido, então cada item tem só `loc` e `msg`.
- **CAFI1.4** Dado JSON malformado, quando enviado com token válido, então 422 com `loc` `["body"]`; sem token, 401.
- **CAFI1.5** Dado `POST /api/auth/passe/trocar`, quando o corpo é válido, então o comportamento de hoje; inválido, 422
  pela regra 3.
- **CAFI1.6** Dado um método não permitido, quando chamado, então 405 com o corpo de hoje.
- **CAFI1.7** Dado o painel, quando os goldens das rotas de leitura rodam, então não mudaram (só os de 422).
- **CAFI1.8** Dado a suíte, o contrato, o ArchUnit e os avisos, quando rodam, então passam e a linha de base não cresce
  (deve cair: classes de imitação saem).

## Testes exigidos
- CAFI1.1-CAFI1.6 → integração (um teste por regra, em rotas representativas dos dois perfis).
- CAFI1.7 → golden. CAFI1.8 → suíte completa, ArchUnit e `ci_avisos.py`.

## Verificação ponta a ponta
- Esteira verde. Depois do deploy: no painel, salvar uma configuração de número e um agente (o painel manda tipos
  nativos) e conferir 200; um erro de validação forçado mostra a mensagem do campo como antes.
