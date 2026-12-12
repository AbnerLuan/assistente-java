# Vistoria Lote 6 (X20) — Conta marcada como teste: fora dos dias de teste e dos totais, funcionando em tudo

Origem: pedido `docs/pedidos/2026-12-07-vistoria/spec-x-correcoes-vistoria.md`, Lote 6, item X20 (o que sobrou: "conta marcada como teste não conta dias de teste nem
entra nos totais"). A limpeza dos dados (apagar contas e números de teste, desativar o número do Eduardo, conferir o convite da Ju) já foi feita em produção pelo dono;
esta spec é só código.
Branch `spec-x-lote6-conta-de-teste`. **Migração V54** (colunas e uma tabela de histórico com RLS ligada e forçada; V52 é do PR #134 e V53 do #135, ainda não mergeados).
**Contrato:** rota nova da equipe, campos novos na lista e na ficha da equipe e no GET da cobrança da equipe (`docs/contrato/openapi-atendimento.json` atualizado junto).

## Objetivo
A equipe marca uma conta como "de teste" na ficha do cliente. A marca tira a conta das contagens e do relógio do período de teste e da cobrança (o teste não corre
nem vence, e nada é avisado, bloqueado ou cobrado por causa dele), **mas nunca desliga função**: a conta continua com WhatsApp, IA, agenda, painel, envios e relatórios,
exatamente como antes. O cliente nunca vê a marca.

## Decisões do dono (12/12) e o que se mediu
- **DX20.1 [dono] — Quem é marcado.** O cliente 2 ("Cliente Teste", conta de demonstração) e o cliente 4 ("Juliana Rodrigues / Plena Saúde"). A conta da Juliana é o único
  teste real e continua FUNCIONANDO em tudo; a marca só a tira das contagens e do relógio de teste/cobrança. **Os ids de produção não entram em código nem em migração:**
  o dono marca os dois pela ficha (a rota abaixo) depois do deploy.
- **DX20.2 [recomendação] — Onde guardar.** Coluna `equipe.ativacao.conta_de_teste boolean NOT NULL DEFAULT false` (V54): a ativação existe para todo cliente criado ou
  aprovado pela equipe (inclui os dois). O histórico (auditoria da marca: quem, quando, motivo, marcou ou desmarcou) vai para a tabela nova `equipe.historico_da_conta_de_teste`
  (camada da equipe, RLS ligada e **forçada**, política `camada_da_equipe`, como `equipe.evento_da_assinatura`; a aplicação só lê e insere). A auditoria fica na camada da equipe
  e **não** na auditoria do cliente (essa o cliente consegue ler), para a marca nunca vazar.
- **DX20.3 [recomendação] — Como a equipe marca e desmarca.** `PUT /api/equipe/clientes/{id}/conta-de-teste` com `{"conta_de_teste": true|false, "motivo": "texto de 3 a 500"}`,
  só para quem tem a permissão de equipe (a mesma das outras rotas da equipe; usuário do painel e sessão de acesso recebem `403 "master"`). Motivo obrigatório. Idempotente:
  repetir o estado atual responde 200 e não grava histórico novo. Cliente sem ativação (o da instalação) ou inexistente: 404. Responde com `{conta_de_teste, marca}`.
  Na ficha: botão "Marcar como conta de teste" / "Tirar a marca de conta de teste", com o campo do motivo e uma frase do que muda.
- **DX20.4 [recomendação] — Selo.** "Conta de teste" na lista de clientes e na ficha (ao lado do nome e do estado), só para a equipe. Nenhuma rota de cliente
  (`/api/cliente/*`, `/api/conta/*`) devolve o campo nem a frase; o "Ver como" mostra a tela do cliente, sem selo.
- **DX20.5 [recomendação] — O período de teste não corre nem vence.** Para a conta marcada:
  - o estado calculado da assinatura fica em `teste` (salvo cancelada ou suspensa **pela equipe**, que a marca não desfaz): nunca passa a `atrasada`, `suspensa` nem `cancelada`
    por fim de teste ou atraso; a régua não suspende o cliente nem avisa; ao marcar, o estado é recalculado na hora (uma conta que a régua já suspendeu volta a `ativo`);
  - o e-mail de fim do teste ao responsável (`AvisoDoFimDoTeste`) e o aviso de fim do teste à equipe (`ReguaDaCobranca.avisarFimDoTeste`) não saem;
  - a lista e a ficha da equipe não mostram "dia N do teste" (o `inicio_do_teste` e o `dia_do_teste` vão nulos; sem destaque dos dias finais; na ordenação "fim do teste mais perto" ela vai
    por último);
  - o cliente (GET `/api/conta/cobranca`) recebe `teste_ate` nulo, `dias_de_atraso` 0 e `suspensao_em` nulo: o painel não mostra o cartão "Seu teste" nem aviso de atraso.
- **DX20.6 [recomendação] — O que sai dos totais** (a conta continua listada, com o selo, onde há lista): ver "Onde se contam dias de teste e totais".
- **DX20.7 [recomendação] — O que a marca NÃO muda.** Situação do cliente, números, IA, agenda, envios, painel do cliente, relatórios do atendimento (`MarcosDoRelatorio` segue
  usando o início do teste da conta: o relatório de 7 dias e o do mês continuam saindo), selos de atenção (número desconectado, falhas, custo da IA), fotografia da lista e o
  "esperando agora" da ficha. `InicioDoTeste` continua devolvendo a conta marcada (é dado, não regra).

## Onde se contam dias de teste e totais (levantamento no código)
Dias, avisos, bloqueios e e-mails de teste:
1. `base/equipe/InicioDoTeste` — início e fim do teste de cada cliente (aprovação ou assinatura). **Segue como está** (alimenta os relatórios, que devem continuar).
2. `base/avisos/AvisoDoFimDoTeste` — e-mail ao responsável 3 dias antes do fim: **pula a conta marcada**.
3. `base/equipe/cobranca/ReguaDaCobranca.avisarFimDoTeste` + `AvisosDaCobranca.fimDoTeste` — e-mail à equipe: **pula a conta marcada**.
4. `base/equipe/cobranca/EstadoDaAssinatura.calcular` (via `Cobranca.recalcular`, `Cobranca.previa`, `ReguaDaCobranca`) — vira atrasada, suspensa (a situação do cliente vira
   `suspenso`) e cancelada pelo fim do período grátis: **a marca mantém `teste`** (`Entrada.contaDeTeste`).
5. `base/equipe/cobranca/FatosDaCobranca` / `equipe.fatos_da_cobranca` (V29, substituída na V54 para trazer `conta_de_teste`) — fonte única da marca para a cobrança, também no contexto do próprio cliente.
6. `base/equipe/cobranca/CobrancaDoCliente` (GET `/api/conta/cobranca`, o cartão "Seu teste" do Plano): **sem `teste_ate`, atraso nem suspensão** para a conta marcada.
7. `base/equipe/suporte/ResumosDosClientes` / `suporte/ListaDeClientes` / `suporte/DiaDoTeste` (lista e ficha: `inicio_do_teste`, `dia_do_teste`, destaque dos dias 26 a 30 no front).
8. `base/equipe/suporte/FichasDosClientes` (assinatura na ficha: `teste_ate`) e `Cobranca.ler` (GET `/api/equipe/clientes/{id}/cobranca`): ganham `conta_de_teste` para a tela dizer "o teste não vence".

Totais:
9. `suporte/EsperandoDeTodosOsClientes` (GET `/api/equipe/esperando`: o contador do menu "Esperando a equipe" e a fila de todos os clientes): é trabalho a fazer, não estatística; **a conta marcada CONTINUA nela** (decisão do dono, 12/12).
10. `suporte/BasesEmBlocoUnico.contas` (GET `/api/equipe/suporte/bases-em-bloco-unico`: o aviso e o número de contas da lista): **fora**.
11. `base/equipe/provisionamento/RepositorioDeAtivacao.aprovadosDesde` / `aprovadasDesde` e `equipe.aprovados_desde` (V22; `aprovados_na_semana` da fila de cadastros e o limite de 5 por semana): **fora**.
12. Fila de cadastros pendentes (`GET /api/equipe/cadastros`, contador do menu): cliente pendente ainda não tem aceite nem ativação concluída; **sem mudança** (a marca só vale para quem já tem ativação e a fila só tem pendentes que aguardam decisão real).
13. Custos: não existe total de custo entre clientes hoje (o custo de IA é por cliente, na ficha e na lista, com selo a 80% e 100%). **Sem mudança**; o selo de custo da conta marcada continua (é função).
14. Relatórios da equipe: não há relatório agregado entre clientes; os relatórios do atendimento são do próprio cliente e **continuam** (DX20.7).

## Escopo
- V54, serviço `ContasDeTeste` (marca, desmarca, ids, histórico), rota `PUT /api/equipe/clientes/{id}/conta-de-teste`.
- Campo `conta_de_teste` (e `conta_de_teste_marca` na ficha) em `GET /api/equipe/suporte/clientes`, `GET /api/equipe/suporte/clientes/{id}` e na assinatura de `GET /api/equipe/clientes/{id}/cobranca`.
- Itens 2 a 11 acima; front: selo, botão e diálogo da ficha, lista sem dia do teste; nota na tela de cobrança da equipe.
- Contrato; entrada em Atualizações "Para: equipe" sem termos internos.

## Fora do escopo
- Marcar os clientes 2 e 4 em produção (o dono faz pela ficha, depois do deploy). Apagar contas ou números (já feito).
- Qualquer mudança no que a conta marcada faz (função). Total agregado novo. Regras de cobrança no Asaas (a conta marcada pode seguir ligada ou não; a marca não cria nem cancela assinatura).
- Tela Ajuda; textos de cartão, cobrança e plano anual; Termos v3.

## Arquivos e interfaces
- `src/main/resources/db/migration/V54__conta_de_teste.sql`; `Dockerfile` (rótulo 54); `deploy/vps/atualizar-java.sh` (`54) echo 53`); `deploy/tests/test_flyway_no_rollback.py` (reservadas 52 e 53).
- Backend: `base/equipe/suporte/ContasDeTeste.java` (novo), `suporte/ContaDeTesteMarcada.java` (corpo), `suporte/SuporteController.java` (rota), `suporte/FichaDoCliente.java`,
  `suporte/ListaDeClientes.java`, `suporte/EsperandoDeTodosOsClientes.java`, `suporte/BasesEmBlocoUnico.java`, `base/equipe/cobranca/{EstadoDaAssinatura,FatosDaCobranca,Cobranca,
  CobrancaDoCliente,ReguaDaCobranca,RepositorioDaCobranca}.java`, `base/avisos/AvisoDoFimDoTeste.java`, `base/equipe/provisionamento/RepositorioDeAtivacao.java`.
- Front: `core/api.ts`, `equipe/equipe.service.ts`, `equipe/clientes.page.ts`, `equipe/ficha-cliente.page.ts` (+ componente do selo e do diálogo), `equipe/cobranca-do-cliente.page.ts`.
- Contrato: `docs/contrato/openapi-atendimento.json`; `src/main/resources/novidades.md`.

## Critérios de aceite
- **CAX20.1** A equipe com permissão marca e desmarca pela rota: motivo obrigatório (422 sem ele), idempotente, 404 sem ativação, `403 "master"` para quem não é da equipe; cada
  mudança grava uma linha de histórico (quem, quando, motivo, marcou ou desmarcou); repetir não grava.
- **CAX20.2** A lista e a ficha da equipe trazem `conta_de_teste`; a ficha traz também a marca (motivo, quando, quem). O selo "Conta de teste" aparece nas duas telas e some ao desmarcar.
- **CAX20.3** Nenhuma resposta de cliente (`/api/cliente/painel`, `/api/conta/cobranca`, `/api/conta/*`) contém a marca nem a frase "conta de teste".
- **CAX20.4** O período de teste não corre: a lista e a ficha não têm dia do teste da conta marcada (`inicio_do_teste` e `dia_do_teste` nulos) e a ordenação a põe por último; desmarcada, volta
  a contar do mesmo início.
- **CAX20.5** O teste não vence: com o teste vencido (inclusive com atraso de dias), a conta marcada fica em `teste`, o cliente segue `ativo`, a previa da régua não a lista, e
  `GET /api/conta/cobranca` vem sem `teste_ate`, sem atraso e sem suspensão. Cancelada ou suspensa pela equipe continua cancelada ou suspensa.
- **CAX20.6** Marcar uma conta que a régua já tinha suspendido por atraso a devolve a `teste` e o cliente a `ativo`, na hora, sem esperar a volta da régua.
- **CAX20.7** Sem avisos: o e-mail de fim do teste ao responsável e o aviso à equipe não saem para a conta marcada; para a não marcada, continuam saindo (teste de regressão).
- **CAX20.8** Fora dos totais estatísticos: a conta marcada não entra no `total` e nas `contas` de `bases-em-bloco-unico`, nem em `aprovados_na_semana`; a não marcada segue contando.
- **CAX20.9** Nada desliga: a conta marcada segue com situação `ativo`, os relatórios do atendimento continuam saindo no início do teste dela (`MarcosDoRelatorio`), e os selos de atenção
  (número desconectado, falhas, custo) continuam na lista e na ficha; a conversa esperando a equipe da conta marcada aparece em `/api/equipe/esperando` (fila e contador).
- **CAX20.10** A V54 tem RLS ligada e forçada na tabela de histórico, a coluna nova tem o padrão falso, e a imagem anterior sobe sobre o banco na V54 (migração só aditiva; o elo `54) echo 53`).
- **CAX20.11** `ContratoDasRotas*Test` e os testes de contrato verdes com o OpenAPI atualizado.
- **CAX20.12** Front: o botão e o diálogo da ficha (motivo obrigatório, confirmação), o selo na lista e na ficha, a lista sem "Dia N" para a conta marcada, a nota na tela de cobrança da equipe.

## Testes exigidos
- Java: `ContasDeTesteTest` (marca, histórico, idempotência), rota (permissão, 422, 404), `EstadoDaAssinaturaTest` (marca mantém teste; cancelada e suspensa pela equipe vencem),
  `CobrancaDoClienteTest` (sem `teste_ate`), régua (previa e volta não suspendem; marcar desfaz a suspensão), `AvisoDoFimDoTesteTest` (pula a marcada), `ListaDeClientes`/ficha
  (campos e dia do teste), `EsperandoDeTodosOsClientes`, `BasesEmBlocoUnico`, `aprovados_na_semana`, `MarcosDoRelatorio` (continua), varredura das respostas de cliente, `MigracaoDaV54Test`
  (e a volta, que funciona com ou sem a V52 e a V53 no classpath), testes de contrato.
- Vitest: selo na lista e na ficha, botão e diálogo, lista sem dia do teste, nota na cobrança.
- Python: `deploy/tests/test_flyway_no_rollback.py` (tabela de compatibilidade).

## Verificação ponta a ponta
1. Testes dos módulos tocados, `ng test`, `ng build`, `spotless:apply`; avisos novos: 0.
2. Depois do deploy, o dono marca o cliente 2 e o cliente 4 pela ficha (com motivo): os dois saem do contador de esperando e do "Dia N", seguem `ativo` e funcionando; o histórico mostra quem marcou.
   **A marca em produção não vai na migração.**
3. Aviso de merge: esta branch precisa receber a `main` com a V52 e a V53 antes do merge (rótulo do Flyway, elo da cadeia, valores `"51"` dos testes de migração e `MIGRACOES_RESERVADAS`); ver `docs/pendencias.md`.
