# Auditoria pós-migração (spec 21)

Só leitura: **nenhum arquivo de `src/` muda nesta spec.** A saída são documentos.

## O que procurar

**A. Herança do Python** (classificar em tipo 1, 2 ou 3; definição em `README.md`)
- Classes e métodos com `Python`, `Py`, `Pydantic`, `Jiter`, `Strptime`, `FromIsoFormat`, `Repr` no nome.
- Comentários "como no Python", referências a arquivos `.py`, a FastAPI, Starlette, httpx, uvicorn, sqlite3.
- Filtros e conversões que existem só para reproduzir um comportamento de biblioteca do Python.
- Formatação de número, data e JSON feita à mão.

**B. Desenho**
- `Map<String, Object>` e `JsonNode` onde um `record` resolveria.
- Métodos e estado estáticos; classes utilitárias que deveriam ser componentes.
- Arquivos acima de ~400 linhas e métodos acima de ~60: o que cada um mistura.
- Travas manuais, threads e agendamento: o que o Spring já resolve e o que precisa ficar.
- Configuração: `@Value` e leitura direta de ambiente, por módulo.
- Tratamento de erro: exceções genéricas, `catch` que engole, mensagens.
- Dependências entre módulos: quem importa quem, ciclos, acesso a classe interna de outro módulo.
- Código morto, duplicado ou que só os testes de paridade usavam.

**C. Banco** (etiqueta **BANCO**: não se mexe agora, entra na fundação multi-cliente)
- SQL espalhado, o que depende de SQLite, tipos guardados como texto, ausência de transação.

**D. Testes e esteira**
- Testes que conferem imitação do Python (oráculos) e o que eles protegem de verdade.
- Tempo da suíte, testes instáveis, o que ainda roda em Python na esteira e por quê.

**E. Dependências do repo Python**
- Tudo o que ainda lê, copia ou confere algo do `assistente-py` (painel, schema, scripts, SHA pinado).

## Formato de saída

Um arquivo por módulo em `docs/auditoria/<modulo>.md`:

```markdown
# <módulo>

Resumo em 3 linhas: o que o módulo faz, tamanho, estado geral.

| # | Achado | Arquivo:linha | Tipo | Evidência | Risco de mexer | Esforço | Proposta |
|---|---|---|---|---|---|---|---|
| 1 | ... | ... | 1 / 2 / 3 / BANCO / TESTE / DEP | o que prova | baixo / médio / alto | P / M / G | o que fazer |

## Dependências
Módulos que este usa e módulos que usam este (com as classes).

## Dúvidas para o dono
```

E `docs/auditoria/00-resumo.md`: totais por tipo e por módulo, os 20 achados de maior retorno, o grafo de
dependências entre módulos, a ordem recomendada das specs 23+ e as ADRs propostas (uma por decisão de padrão,
em `docs/adr/NNN-titulo.md`, com contexto, opções, recomendação e consequência).

## Regras da auditoria

- Toda linha da tabela aponta arquivo e linha. Sem evidência, não entra.
- Tipo 1 exige dizer **quem observa** (qual tela do painel, qual dado gravado). Sem isso, é dúvida para o dono.
- Não propor biblioteca nova sem ADR.
- Não corrigir nada no caminho, nem "aproveitando".

## Pedido pronto (colar no Claude Code, na `main` atualizada)

```
/abner:spec Auditoria pós-migração, só leitura, conforme docs/reestruturacao/auditoria.md e
docs/reestruturacao/README.md. Um subagente por módulo de br.com.confirmia.assistente (nucleo, webhook, canal,
numeros, atendimento e seus subpacotes, agentes, central, conversas, sessao, painel, custos, logs, servicos,
auditoria, admins) mais um para testes e esteira e um para dependências do repo Python. Cada um grava
docs/auditoria/<modulo>.md no formato do documento. Ao final, consolidar em docs/auditoria/00-resumo.md e
propor as ADRs em docs/adr/. Nenhum arquivo de src/ pode mudar.
```

## Pedido da spec 20 (vem antes)

```
/abner:spec Base pós-migração, sem mudar código de produção, conforme docs/reestruturacao/README.md (seção
"Spec 20"). Aplicar os rascunhos de docs/reestruturacao/proposta/ em CLAUDE.md, .claude/rules/java.md e
.claude/papeis/, conferindo no código cada item marcado CONFERIR. Encerrar a migração em docs/roteiro.md.
Exportar o OpenAPI do Java para docs/contrato/ com um teste que falha se o contrato mudar sem o arquivo.
Tirar a paridade com o Python da esteira. Inventariar o que ainda depende do repo Python e rever
.claude/guarda.json.
```
