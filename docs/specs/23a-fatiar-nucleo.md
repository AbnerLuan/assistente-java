# 23a — Fatiar o `nucleo` em módulos de base (só mover)

## Objetivo
O `nucleo` tem 70 classes num pacote só, mistura segurança, erros, JSON, tempo, configuração, concorrência, rede,
registro de logs e ferramentas do modelo, e importa quatro módulos de negócio (auditoria, `nucleo.md`). Esta spec
muda as classes de lugar conforme a ADR-001 (aceita): módulos de base `base.*` sem regra de negócio, e as classes que
servem a um módulo só voltam para ele. **Só mover:** nenhuma linha de lógica muda; a suíte, o contrato e o golden
ficam verdes do começo ao fim.

## Decisões
- **D1 (dono, 2026-11-23, ADR-001 aceita):** `br.com.confirmia.assistente.base.<fatia>` para o código comum (no lugar
  de `shared`), `compat/` para a borda observada, classe de um módulo só dentro do módulo.
- **D2 (sessão):** destinos, da proposta de fatiamento de `docs/auditoria/nucleo.md`:
  - `base.seguranca`: `SegurancaConfig`, `FirewallDoWebhook`, `WebConfig`, `SessaoInterceptor`, `Sessao`,
    `ServicoDeToken`, `Permissoes`, `CatalogoDePermissoes`, `ValidadorDoCatalogo`, `ExigePermissao`, `SemSessao`,
    `SoNoAtendimento`, `ComCorpoJson`, `CorpoDoPedido`, `RedirectDeBarra`;
  - `sessao`: `SenhaScrypt`, `BloqueioDeLogin`, `JsonDoJiter`; `auditoria`: `Auditoria`, `AuditoriaDeEscritas`;
  - `base.erro`: `ErroHttp`, `ErroDeValidacao`, `ErroDeCampo`, `Erros`, `TratadorDeErros`, `Pydantic`,
    `ErroInternoDoPython`;
  - `base.json`: `JsonLoads`, `JsonDoPython`, `JsonDoPythonLido`, `JsonEmHexaMinusculo`, `JsonDeFloatDoPython`,
    `DecodificadorJson`, `ReprDeFloat`;
  - `base.tempo`: `RelogioConfig`, `Monotonico`, `PrazoTotal`, `FromIsoFormat`, `IsoDoPython`;
  - `base.config`: `Perfil`, `SoNoPerfil`, `NoPerfilAtendimento`, `Segredos`, `AmbienteDoProcesso`,
    `AmbienteDoSistema`, `PrazosDoDesligamento`, `SemCallbackNoPessoal`;
  - `base.concorrencia`: `LocksDeConversa`, `TravasDeEnvio`, `ConversaOcupada`;
  - `base.rede`: `RedeSegura`, `ResolvedorDeNomes`, `ResolvedorDoSistema`, `FaixasDeIp`, `UrlDoPython`;
  - `base.texto`: `PythonTexto`; `base.banco` (BANCO): `PragmasDoSqlite`, `SemAcento`, `ConferenciaDoSchema`,
    `TextoParaBanco`;
  - `logs`: `GravadorDeLogs`, `RegistroDoServidor`, `MascaraDoRegistro`, `TokenNoLog`;
  - `agentes`: `ArgumentosDoPython`, `PythonInt`, `PythonStr`, `Strptime`;
  - `ExpurgoDiario` fica no `nucleo` nesta spec (a divisão por módulo é da 23b).
  O que sobrar no `nucleo` é listado no PR com o motivo.
- **D3 (sessão):** os testes acompanham a classe testada (mesmo pacote de destino); bases de teste compartilhadas
  (`TesteBase`, `RelogioDeTeste`, `ConfigDeTeste`) vão para `br.com.confirmia.assistente.base.teste` em `src/test`.
- **D4 (sessão):** quando mover expõe acesso de pacote (classe ou método sem `public` usado por vizinho que ficou),
  a visibilidade sobe para `public` só onde o compilador exige, no mesmo commit do mover, listado no PR. Nenhuma
  outra mudança.
- **D5 (sessão):** nomes com "Python" ficam nesta spec (renomear é outra spec, por fatia, com o `compat/`).
- **D6 (sessão):** a linha de base do ArchUnit e dos avisos (22b) é regravada; o número de violações não pode subir.

## Escopo
1. Mover as classes de `src/main` e os testes (D2, D3), atualizando `package` e `import` em todo o repo.
2. Ajustes de visibilidade exigidos pelo compilador (D4).
3. `@ComponentScan`/configurações que listem pacotes, se houver; `scripts/ci_shards.py`/`ci_tempos.json` se dependerem
   de nome de classe com pacote.
4. Regravar a linha de base da 22b (D6); `CLAUDE.md`/`.claude/rules/java.md` com o mapa novo; `progresso.md`.

## Fora do escopo
- Qualquer mudança de lógica, de nome de classe, de assinatura (salvo visibilidade, D4) ou de contrato.
- Quebrar os ciclos (23b), `compat/`, configuração tipada, JSON único, cliente HTTP, scheduler.

## Critérios de aceite
- **CA23a.1** Dado o repo, quando procurado, então cada classe da D2 está no pacote de destino e o `nucleo` só tem o
  que o PR lista como "fica".
- **CA23a.2** Dado a suíte completa, o contrato (`ContratoDasRotas*Test`) e o golden (22c), quando rodam, então passam
  sem nenhum teste alterado além de `package`/`import`.
- **CA23a.3** Dado o diff, quando conferido sem `package` e `import`, então só sobram as subidas de visibilidade
  listadas (prova colada no PR).
- **CA23a.4** Dado a linha de base do ArchUnit e dos avisos, quando regravada, então o total não subiu.

## Testes exigidos
- CA23a.1, CA23a.3 → conferência no PR (script).
- CA23a.2 → suíte completa e esteira.
- CA23a.4 → testes do ArchUnit e `scripts/ci_avisos.py`.

## Verificação ponta a ponta
- Esteira verde; o deploy publica o mesmo comportamento. Depois do deploy: `/abner:pos-deploy` (PESSOAL, painel, os
  dois domínios do atendimento, log sem ERROR novo).
