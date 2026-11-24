# ADR-008 — Cliente HTTP

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** como o código chama serviços externos (Evolution, Anthropic, Central, gateway e endpoint da empresa,
  serviço do cliente, transcritor, healthchecks).

## Contexto

`numeros.evolution.ClienteHttp` é uma fábrica estática do Apache HttpClient 5 usada por 7 módulos
([numeros #13](../auditoria/numeros.md)), com o reuso de conexão desligado só para imitar o `httpx.AsyncClient` aberto a
cada chamada ([numeros #9](../auditoria/numeros.md)). Clientes são criados no campo, fora do Spring, cada um com seu
`@PreDestroy` ([numeros #14](../auditoria/numeros.md), [servicos #6](../auditoria/servicos.md),
[atendimento-assistente #14](../auditoria/atendimento-assistente.md), [painel #8](../auditoria/painel.md)). Os prazos
são fixos no código ([canal #5](../auditoria/canal.md)), o que obriga testes de 15 a 30 s em relógio real
([testes-e-esteira #22](../auditoria/testes-e-esteira.md)).

A trava "nenhum teste fala com serviço real" existe duas vezes: `Canais.loopback` e `agentes.TravaDeRede`
([canal #6](../auditoria/canal.md)). Falhas de rede são classificadas pelo **nome da exceção do httpx**
(`NomesDeExcecaoHttpx`) em `central` e `atendimento`, que dependem de `servicos` só por isso
([central #9](../auditoria/central.md), [atendimento #24, #46](../auditoria/atendimento.md),
[servicos #1, #2](../auditoria/servicos.md)); só o `erro` do teste de serviço mostra o nome na tela
([servicos #1](../auditoria/servicos.md)). O webhook faz o próprio POST à Evolution fora do cliente
([numeros #15](../auditoria/numeros.md)).

## Opções

1. **`RestClient` do Spring sobre o `httpclient5` que já está no `pom.xml:57`, com uma fábrica única em `base.http`.**
   - Prós: sem biblioteca nova; timeout de conexão, leitura e total obrigatórios na fábrica; trava de rede num lugar;
     exceções do Spring/JDK por tipo; testes trocam a URL por propriedade.
   - Contras: os clientes que leem corpo limitado, abortam pedido de outra thread (envio em massa) ou fazem DNS próprio
     (`ResolvedorDeNomes`, rede segura) precisam do HttpClient por baixo, configurado na fábrica.
2. **Manter o Apache HttpClient cru, só mover a fábrica para `base.http`.**
   - Prós: menor mudança.
   - Contras: cada cliente continua montando pedido, lendo corpo e tratando erro à mão.
3. **`java.net.http.HttpClient` do JDK.**
   - Prós: sem dependência.
   - Contras: troca a pilha de rede inteira (outra semântica de timeout e de aborto) num projeto que já tem o
     httpclient5 testado.

## Recomendação

**Opção 1.** Fábrica única em `base.http` com timeout obrigatório (sem padrão infinito), a trava de rede única
(loopback em teste) e os prazos em `@ConfigurationProperties` por cliente (ADR-010). Falhas por **tipo Java**
(`ConnectException`, `ConnectTimeoutException`, `SocketTimeoutException`...) mapeadas para um `enum` de falha de rede em
`base.http`; `NomesDeExcecaoHttpx` fica em `compat/` só onde a tela mostra o nome (o `erro` do teste de serviço). O
reuso de conexão é decisão de desempenho: ligar só depois de medir, numa spec que diga isso (muda o comportamento de
rede, não o contrato).

## Consequências

- **Spec 23:** `base.http` com a fábrica e a trava única; `ClienteHttp` sai de `numeros`; testes de prazo passam a
  encurtar o prazo por propriedade.
- **Specs 24-29:** cada cliente (Evolution, canal, transcritor, Anthropic em `ia/`, Central, empresa, serviço) migra
  para a fábrica; `central` e `atendimento` deixam de importar `servicos`; o webhook usa o `ClienteEvolution`.
- Os códigos gravados (`atendimento_pedido.erro`: `conexao`, `timeout`, `http_4xx`) e os textos ao usuário não mudam.
