# Vistoria Lote 2 (X5 a X9) — Primeiro acesso do cliente: a equipe configura, o cliente acompanha

Origem: pedido `docs/pedidos/2026-12-07-vistoria/spec-x-correcoes-vistoria.md`, Lote 2 (decisão 4 do dono: a equipe configura e o cliente acompanha).
Branch `spec-x-lote2-ativacao`. **Migração V51** (tabela nova com RLS ligada e forçada). **Contrato:** campos novos em `GET /api/cliente/painel`, na ficha da
equipe e em `GET /api/conta/cobranca`, e uma rota nova da equipe (`docs/contrato/openapi-atendimento.json` atualizado junto).

## Objetivo
Enquanto a ativação não termina, o cliente vê o andamento feito pela equipe, nunca um botão que leva a tela bloqueada; o Plano diz em que pé está o
teste sem inventar cobrança; Minha conta e o cadastro falam a língua do cliente.

## O que se mediu (causas)
- **X5:** o Início mostra os "primeiros passos" do cliente (`GET /api/cliente/painel`, `primeiros_passos`; `PainelDoCliente.primeirosPassos`: termo,
  conectar, base, instrucoes, ia, teste). Eles mandam o cliente para Configurar a IA, que sem número só diz "Falta conectar o WhatsApp". Não existe no
  banco nenhuma etapa da ativação feita pela equipe (conversa de ativação, serviços conferidos). O cartão "Próximo passo da equipe" da ficha
  (`ProximoPassoDaEquipe`) só conhece `aplicar_modelo` e `preencher_servicos`.
- **X6:** cada tela usa um sinal diferente para "sem WhatsApp" (Configurar e IA avançada: lista de números vazia; Conversas: nenhum número `conectado`;
  Indicadores: nenhum sinal, por isso a grade de zeros).
- **X7:** o cartão do teste existe, mas mostra "A primeira cobrança é em {proximo_vencimento}", data calculada mesmo sem assinatura no Asaas
  (`CobrancaDoCliente.ler`); o cliente não sabe se a cobrança está ligada (`ligada_no_asaas` só existe na visão da equipe). Plano e valor só aparecem
  para o responsável, e o "Ver como" não é o responsável: por isso a vistoria só viu "0 de 3.000 respostas".
- **X8:** o responsável **já** completa os próprios dados (Completar/Editar, histórico de versões, CEP pelo ViaCEP, CPF e CNPJ com dígito verificador desde
  28/11 20h58, spec U2). A frase "A equipe edita estes dados pela ficha do cliente" aparece duas vezes por quadro **só no "Ver como"**, que é por onde a
  vistoria olhou. O CPF 999.999.999-99 é da conta de teste "Cliente Teste" (formulário enviado em 28/11 20h32, antes da validação; copiado para os
  dados cadastrais pela migração de 29/11 sem revalidar).
- **X9:** o texto vem de `PASSOS_DO_CADASTRO` (`shared/entrada/passos-do-cadastro.ts`); a rota `/cadastro` não tem guarda. Levantamento dos documentos
  respondido ao dono em 07/12: vigente é a versão 2 dos seis; "Cliente Teste" aceitou a 1 (28/11), as outras contas a 2; a 2 não exige novo aceite.

## Decisões
- **DXL2.1 [recomendação, 2026-12-07] — Seis etapas, três automáticas.** As etapas do pedido, com estado `feito`, `andamento` ou `falta`:
  1. Cadastro aprovado: automática (`ativacao.aprovado_em` e cliente `ativo`).
  2. Serviços, preços e horários conferidos pela equipe: **manual** (a equipe marca).
  3. Conversa de ativação: **manual**, com data e hora opcionais. Com data: "Marcada para dd/mm às hh:mm"; sem: "Vamos te chamar no WhatsApp para marcar".
  4. WhatsApp conectado: automática (algum número do cliente com `status = conectado`). Única etapa em que o cliente age: "Você lê o código na conversa de
     ativação".
  5. Primeira semana em modo acompanhado ("a IA sugere e você aprova"): automática pelo modo do número principal (`sombra` = andamento; um modo em que a
     IA responde = feito).
  6. IA respondendo: automática (algum número em modo em que a IA responde).
  A ativação termina quando a etapa 6 está feita; aí o Início volta ao normal. Os "primeiros passos" antigos deixam de aparecer para o cliente (a rota
  segue respondendo, sem uso pelo Início, para não quebrar contrato).
- **DXL2.2 [recomendação] — Onde guardar.** Tabela `ativacao_etapa` (V51) no schema do cliente, com `tenant_id`, `etapa` (`servicos_conferidos` |
  `conversa_de_ativacao`), `estado`, `marcada_para` (timestamptz, só da conversa), `atualizado_em`, `atualizado_por` (membro da equipe). RLS ligada e forçada
  com a política `isolamento_por_cliente`, como as tabelas recentes (V50). O cliente só lê; a equipe grava pela rota nova
  `PUT /api/equipe/clientes/{id}/ativacao/etapas/{etapa}`. Entra na cadeia `versao_compativel_com` como aditiva (`51) echo 50`) e no rótulo do Flyway.
- **DXL2.3 [recomendação] — Ficha da equipe.** O cartão "Próximo passo da equipe" passa a mostrar a mesma lista de seis, com os botões das duas manuais
  (marcar em andamento ou feito; data da conversa). A dica antiga (`aplicar_modelo` / `preencher_servicos`) vira o texto de ajuda da etapa 2.
- **DXL2.4 [pedido] — Início do cliente durante a ativação.** "Estamos configurando o seu atendimento", a lista com o estado de cada etapa e um botão só:
  "Falar com a gente" (o mesmo link de suporte do painel). Nenhum link para tela bloqueada.
- **DXL2.5 [recomendação] — Um sinal só para "antes de conectar".** "Nenhum número do cliente conectado" (o mesmo da etapa 4). Configurar a IA, Conversas e
  Indicadores mostram o mesmo estado vazio: "Aparece aqui depois que o seu WhatsApp for conectado na conversa de ativação". Configurar a IA mostra, só
  para leitura, o que a equipe já preencheu (serviços e instruções), sem Salvar. Meu WhatsApp mantém o passo a passo do código, com a frase "A gente faz
  isso junto com você na conversa de ativação" (só no painel do cliente; a aba é a mesma da equipe).
- **DXL2.6 [recomendação] — Plano.** `GET /api/conta/cobranca` ganha `cobranca_ativa` (a assinatura tem `asaas_assinatura_id`). Bloco "Seu teste": "Dia N de
  30 · termina em dd/mm", nome do plano e valor mensal vigente. Com `cobranca_ativa = false`: "A cobrança ainda não foi ativada. A gente fala com você
  antes do fim do teste.", sem data de cobrança. Plano e valor continuam só para o responsável; no "Ver como" a equipe vê o que o responsável vê (só
  leitura). O aviso da nota fiscal mantém o caminho "Completar em Minha conta".
- **DXL2.7 [recomendação] — Minha conta.** Nada de novo para o responsável (já completa). No "Ver como": uma frase por quadro, para a equipe: "Para editar
  pela equipe, use os dados cadastrais na ficha" (não aparece para o cliente). Para quem não é o responsável: "Só o responsável pela conta edita estes
  dados." Documento com dígito verificador inválido conta como faltando ("CPF ou CNPJ inválido"), na tela do cliente e no selo "Dados incompletos" da
  equipe, para o dado antigo não passar despercebido.
- **DXL2.8 [pedido] — Cadastro.** "A gente configura e conecta o WhatsApp junto com você." no lugar de "A gente libera o acesso e você conecta o WhatsApp.";
  quem tem sessão e abre `/cadastro` vai para o próprio painel (o mesmo destino do login com sessão).
- **DXL2.9 [recomendação] — Documentos.** Sem mudança de código no aceite: a "Cliente Teste" (versão 1) entra na limpeza do X20.

## Escopo
- V51 + serviço e rota das etapas; campo `ativacao` em `GET /api/cliente/painel` (lista das seis com estado e, na 3, `marcada_para`) e na ficha da equipe.
- Início do cliente (DXL2.4), cartão da ficha (DXL2.3), estado vazio único (DXL2.5), Plano (DXL2.6), Minha conta (DXL2.7), cadastro (DXL2.8).
- Contrato `openapi-atendimento.json`; fixtures do e2e (`frontend/e2e/dados/`) para os estados novos.
- Entrada em Atualizações "Para: clientes e equipe" sem termos internos.

## Fora do escopo
- Tela Ajuda; textos de cartão, cobrança e plano anual; Termos v3; Asaas; X10 a X13 (estado da IA, modo acompanhado em "Como responde", retomada).

## Arquivos e interfaces
- `src/main/resources/db/migration/V51__ativacao_etapa.sql`; `Dockerfile` (rótulo 51); `deploy/vps/atualizar-java.sh` (`51) echo 50`).
- Backend: `cliente/PainelDoCliente.java`, serviço novo das etapas (pacote da ativação), `atendimento/ProximoPassoDaEquipe.java` / `suporte/FichaDoCliente.java`,
  controller da equipe, `base/equipe/cobranca/CobrancaDoCliente.java`, `base/equipe/cadastral/RegrasDosDados.java`.
- Front: `cliente/inicio.page.ts`, `equipe/proximo-passo-da-equipe.ts`, `cliente/configurar.page.ts`, `cliente/ia-avancada.page.ts`, `cliente/conversas.page.ts`,
  `cliente/indicadores/indicadores-do-cliente.page.ts`, `numeros/numero/aba-conexao.ts`, `cliente/plano.page.ts`, `cliente/dados-*.ts`,
  `shared/entrada/passos-do-cadastro.ts`, `app.routes.ts` (guarda do cadastro), `core/api.ts`.

## Critérios de aceite
- **CAXL2.1** Conta aprovada sem WhatsApp: o Início mostra "Estamos configurando o seu atendimento", as seis etapas com estado (1 feita, 4 a 6 falta) e só o
  botão "Falar com a gente"; nenhum link do Início leva a Configurar a IA, Conversas, Indicadores ou Meu WhatsApp.
- **CAXL2.2** A equipe marca a etapa 2 como feita e a 3 com data pela ficha: o Início do cliente passa a mostrá-las (feita; "Marcada para dd/mm às hh:mm").
- **CAXL2.3** Número conectado em modo acompanhado: etapas 4 feita e 5 em andamento; modo em que a IA responde: 5 e 6 feitas e o Início volta ao normal.
- **CAXL2.4** A tabela `ativacao_etapa` tem RLS ligada e forçada; um cliente não lê as etapas de outro; o cliente não grava (só a rota da equipe, com a
  permissão de editar clientes).
- **CAXL2.5** Sem número conectado: Configurar a IA, Conversas e Indicadores mostram o estado vazio único (sem "Conectar WhatsApp" e sem grade de zeros);
  Configurar mostra o que a equipe preencheu sem Salvar; Meu WhatsApp mantém o passo a passo e a frase da conversa de ativação.
- **CAXL2.6** Plano em teste sem assinatura no Asaas: "Dia N de 30 · termina em dd/mm", plano, valor e "A cobrança ainda não foi ativada…", sem data de
  cobrança. Com assinatura no Asaas (simulada): a data da primeira cobrança aparece.
- **CAXL2.7** Minha conta logado como responsável (sem "Ver como"): completar Responsável e Dados de cobrança salva, gera versão e o selo "Dados
  incompletos" some da lista da equipe. Nenhuma tela do cliente fora do "Ver como" contém "ficha do cliente". Documento com dígito inválido aparece como
  "CPF ou CNPJ inválido" e mantém o selo.
- **CAXL2.8** O cadastro diz "A gente configura e conecta o WhatsApp junto com você."; com sessão, `/cadastro` leva ao próprio painel.
- **CAXL2.9** `ContratoDasRotas*Test` e os testes de contrato verdes com o OpenAPI atualizado; subida local com a V51 passa na conferência do isolamento.

## Testes exigidos
- Java: serviço das etapas (automáticas e manuais), RLS da V51 (dois clientes), rota da equipe (permissão), `CobrancaDoCliente` (`cobranca_ativa`),
  `RegrasDosDados` (documento inválido), testes de contrato.
- Vitest: Início em ativação, cartão da ficha, estado vazio único, Plano, Minha conta (os três públicos), cadastro (texto e guarda).
- e2e (Playwright): CAXL2.1 a CAXL2.3 e CAXL2.5 a CAXL2.7 com a API simulada; capturas claro, escuro e Verde, 1920×889 e 390×844.

## Verificação ponta a ponta
1. Testes dos módulos tocados, `ng test`, `ng build`, e2e; `pronto` verde. Subida local com PostgreSQL de teste e a V51 (conferência do isolamento).
2. Depois do deploy: o Início de uma conta de teste sem WhatsApp mostra as etapas; marcar uma etapa na ficha muda o Início.
