# ADR-001 — Estrutura do módulo, módulos de base e `compat/`

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** como cada módulo se organiza por dentro, onde mora o código comum e onde fica a compatibilidade com o
  que o painel e o banco observam.

## Contexto

O `nucleo` é um pacote de 70 classes que mistura segurança, erros, JSON, tempo, configuração, travas, logs, expurgo
e SQLite, e importa quatro módulos de negócio (ciclos com `webhook`, `logs`, `central` e `numeros`)
([nucleo #49, #50, #51](../auditoria/nucleo.md)). Tipos comuns moram em módulos de negócio e criam ciclos:
`Jids`/`Entrada`/`ContextoDaMensagem` no `webhook` ([webhook #1](../auditoria/webhook.md),
[atendimento #44](../auditoria/atendimento.md)), `ClienteHttp` em `numeros.evolution`, usado por 7 módulos
([numeros #13](../auditoria/numeros.md)), `ClienteAnthropic` e `TravaDeRede` em `agentes`, usados por `atendimento`,
`painel`, `servicos`, `webhook` e `central` ([agentes #14](../auditoria/agentes.md)). Outros módulos leem subpacotes
internos (`numeros.banco`, `numeros.evolution`) e constantes internas (`Agendador.ENVIANDO`, `MARCA_AUTOMATICA`)
([numeros #26](../auditoria/numeros.md), [atendimento-indicadores #16](../auditoria/atendimento-indicadores.md),
[atendimento-painel #23](../auditoria/atendimento-painel.md)). Controllers carregam SQL e regra de negócio
([numeros #19](../auditoria/numeros.md), [atendimento-painel #5](../auditoria/atendimento-painel.md),
[servicos #11](../auditoria/servicos.md), [auditoria #1](../auditoria/auditoria.md)).

O código tipo 1 (borda observada) está espalhado: formato do 422, `repr` de listas na tela, arredondamento meio-par
dos indicadores, níveis de log, datas gravadas pelo Python, `foi_migrada` ([nucleo, proposta de fatiamento](../auditoria/nucleo.md)).

## Opções

1. **Camadas por módulo + base + `compat/` único** (o desenho do `README.md` da reestruturação).
   - Prós: um padrão só com a Central; dá regra verificável (ADR-002); a raiz do módulo vira a API pública e o
     resto fica interno; `compat/` sai de uma vez quando o painel mudar.
   - Contras: muda o pacote de quase toda classe; os testes no mesmo pacote que usam classes package-private
     precisam mudar junto ([testes-e-esteira, Dependências](../auditoria/testes-e-esteira.md)).
2. **Manter pacote plano por módulo, só quebrar ciclos.**
   - Prós: diff pequeno.
   - Contras: não resolve controller com SQL nem dá fronteira de API pública; o `nucleo` continua sendo um saco de
     gatos.
3. **`compat/` dentro de cada módulo** em vez de um único.
   - Prós: o código de compatibilidade fica perto de quem usa.
   - Contras: a saída "de uma vez quando o painel mudar" vira caça em 15 módulos; o formato do 422 é o mesmo em todos.

## Recomendação

Opção 1, como o `README.md`, com **`base`** no lugar de `shared`:

```
br.com.confirmia.assistente.<modulo>/
  (raiz)        API pública do módulo: interfaces, records e eventos que os outros podem usar
  api/          controllers, records de entrada e saída
  application/  casos de uso; orquestra; dono da transação
  domain/       records e regras puras; sem Spring, sem JDBC, sem HTTP
  infra/        repositórios JdbcClient, clientes HTTP, agendamento
```

- Módulos de base, **sem regra de negócio**: `base.json`, `base.http` (fábrica do cliente, trava de rede, rede
  segura), `base.tempo`, `base.erro`, `base.seguranca`, `base.config`, mais os que o fatiamento do `nucleo` pedir
  (`base.texto`, `base.concorrencia`, `base.whatsapp` para `Jids`/`Lids`/telefone e os tipos da mensagem recebida,
  `base.banco` até a fundação).
- Módulo **`ia/`** para o cliente da Anthropic (`ClienteAnthropic`, `Espera`, `OpcoesDoCliente`, `ErroDaAnthropic`,
  `ClienteAnthropicModelos`), usado pelos dois perfis.
- Um **`compat/`** único na raiz para todo o tipo 1, cada classe com o observador no Javadoc (qual tela, qual dado
  gravado, qual fio externo).
- Comunicação entre módulos: chamada à API pública da raiz ou evento do Spring (`ApplicationEventPublisher`), como o
  `NumeroCriado` que desfaz o ciclo `numeros`↔`atendimento` ([numeros #27](../auditoria/numeros.md)).
- Nomes em português, como hoje.

## Consequências

- **Spec 22:** as regras de ArchUnit (ADR-002) codificam este desenho: sem ciclo entre módulos, acesso só à raiz do
  outro módulo, `domain/` sem Spring/JDBC/HTTP, `base.*` sem depender de módulo de negócio. As violações de hoje
  entram como linha de base.
- **Spec 23:** fatia o `nucleo` em `base.*`, `compat/` e os donos (`sessao`, `auditoria`, `logs`, `agentes`), move
  `Jids`/`Lids`/`Entrada`/`ContextoDaMensagem` para `base.whatsapp`, `ClienteHttp` para `base.http` e cria `ia/`.
- **Specs 24-29:** cada módulo ganha `api/application/domain/infra`, com os testes movidos junto. Repositórios vão
  para `infra/` sem reescrever o SQL (isso é da fundação).
- `.claude/rules/java.md` passa a descrever este padrão na spec que aprovar a ADR.
