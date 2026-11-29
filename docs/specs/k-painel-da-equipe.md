# K — Painel da equipe: cadastros, cobrança e acabamento

Origem: dossiê do dono, 29/11/2026 (`docs/pedidos/2026-11-28-ajustes/dossie-painel-da-equipe.md`). Três entregas, uma branch e um PR cada:
**K1** (cadastros e ficha, `spec-k1-cadastros-e-ficha`), **K2** (cobrança e preços, R1 a R6) e **K3** (lista de clientes e acabamento). G1 e G2 são das specs B e Q1; G5 é
operação do dono. Esta spec detalha a K1 (implementada) e deixa a K2 e a K3 em objetivo e itens, para quem as implementar completar com decisões e CAs.

## Objetivo
Dar à Ju o que falta no painel da equipe para ativar e acompanhar uma clínica sem errar: chegar às respostas do cadastro depois de aprovar, saber qual é o próximo passo,
ler datas, WhatsApp, documento e custos como pessoa, ser avisada quando um cadastro chega e ver o "Ver como" com a saudação do cliente.

## Decisões

### K1 (dono, 29/11/2026, recomendação da sessão)
- **G3:** link "Respostas do cadastro" na ficha do cliente (quando há cadastro) e aba "Aprovados" em Cadastros (os aprovados dos últimos 7 dias, a mesma conta do "N aprovado(s)"); o
  "N aprovado(s) nos últimos 7 dias" vira link para ela. Rota nova `GET /api/equipe/cadastros/aprovados`.
- **G4:** depois de aprovar, a ficha do cadastro e a ficha do cliente mostram o "Próximo passo da equipe": "Aplicar o modelo de estética e colar os serviços", com botão que abre o
  "Ver como" do cliente já na tela Configurar a IA. A rota de aplicar o modelo (`POST /api/atendimento/numeros/{numero_id}/modelo`, VE D10) só vale dentro do cliente e não tem tela;
  então o botão leva à Configurar a IA e a aplicação segue pela API. O passo está feito quando algum número do cliente tem `nicho_aplicado_em` (critério que a API já grava); sem
  número, continua pendente. O servidor manda `proximo_passo: "aplicar_modelo"` ou `null`.
- **Aviso à equipe quando chega um cadastro enviado:** já existia (D20: e-mail para `assistente.conta.email-da-equipe`, pelo carteiro, nunca WhatsApp). A K1 só acrescenta o link da
  ficha (`/admin/equipe/cadastros/{id}`) e prova que o e-mail não leva dado da pessoa.
- **Contador do menu:** já existia (U3); passa a contar só quem enviou o formulário (quem ainda preenche não pede nada da equipe).
- **Custo de IA em reais:** a cotação já existe na tela Custos (`assistente.cotacao_usd_brl` no navegador, padrão R$ 5,50, sem consulta externa). A ficha usa a mesma e diz qual.
- **"Ver como":** a saudação do Início usa só o nome da clínica quando a sessão é de acesso da equipe (o `/api/eu` dela é "Administrador"; o nome do responsável não chega ao
  front sem mudar contrato, então fica para depois).
- Datas em São Paulo (`America/Sao_Paulo`), `29/11/2026 08:15`; texto sem deslocamento fica como veio. Sem migração.

### K2
- A completar por quem implementar (ver Escopo).

### K3 (decisões em `docs/pendencias.md`, "Spec K3")
- Só front, sem contrato. Cidade e WhatsApp do responsável **não entram** (a API da lista não os entrega; ficam para spec que acrescente os campos).
- "Dia X de 30", destaque do dia 26 em diante; custo em reais pela cotação da tela Custos; etiqueta de situação em 14 px; Atenção só quando há; busca e ordenação no navegador.
- Menu da equipe no topo, com "Cores do painel" junto; "Termos" e "Sair" com área de botão; Cores salva ao clicar; bolhas como no WhatsApp; vocabulário novo (só textos visíveis).

## Escopo

### K1
- Aba "Aprovados" em Cadastros e rota `GET /api/equipe/cadastros/aprovados`.
- Ficha do cadastro: datas legíveis, WhatsApp formatado e clicável (`wa.me`), documento com máscara, "Voltar para a fila" como botão-link, "Aprovado por X em data", próximo passo.
- Ficha do cliente (`GET /api/equipe/suporte/clientes/{id}`): `cadastro` (clínica, responsável com nome, e-mail e WhatsApp, quem aprovou) e `proximo_passo`; clínica no título e responsável
  embaixo com "Abrir conversa"; documento com máscara; nicho e origem traduzidos; e-mail sem quebra no meio; "Abrir cobrança" como botão; "Situação da conexão"; "Atualizado às";
  custo de IA em reais; link "Respostas do cadastro".
- `aprovado_por` (nome do membro) na ficha do cadastro e na lista de aprovados.
- Contador do menu só com formulário enviado; link da ficha no e-mail à equipe.
- "Ver como" com destino (`&ir=configurar` no fragmento, lista fechada) e saudação do cliente.

### K2 (cobrança e preços; R1 a R6 do dossiê)
- R1 preço em reais com máscara e confirmação; R2 motivo dentro de cada ação; R3 confirmação ao desligar o plano com o nome e as assinaturas; R4 Cobrança do cliente com nome no título,
  rótulos e plano em lista; R5 Registrar aceite escolhendo o cliente pelo nome; R6 largura máxima igual à do painel do cliente.

### K3 (lista de clientes e acabamento)
- "Clientes (lista)": etiqueta de situação, "Dia X de 30" (destaque nos últimos cinco dias), custo em reais, coluna Atenção só quando há, busca e ordenação, "Ficha" e "Ver como" separados,
  cidade e WhatsApp do responsável; seção 5 do dossiê (menu, cores, conversa, vocabulário, texto de 11 px).

## Fora do escopo
- K1: tela para aplicar o modelo do nicho dentro da Configurar a IA (hoje só pela API); nome do responsável na saudação do "Ver como"; aviso por WhatsApp (proibido); migração;
  mudar a regra "no máximo 5 por semana"; buscar cotação do dólar na rede; K2, K3, G1, G2 e G5.

## Arquivos e interfaces

### K1
- Servidor: `base/equipe/provisionamento/Aprovacao.java` (`aprovados()`, `doCliente()`, `faltaAplicarOModelo()`, `PASSO_APLICAR_MODELO`, link no aviso), `RepositorioDeAtivacao.java`
  (`aprovadasDesde`, `aprovadoPor` no registro), `LinksDaConta.ficha`, `base/email/ModelosDeEmail.cadastroEnviado` (link), `equipe/CadastrosDaEquipeController.java` (rota e campos),
  `suporte/FichaDoCliente.java` (`cadastro`, `proximo_passo`), `CatalogoDePermissoes` (a rota nova é da equipe).
- Contrato: `docs/contrato/openapi-atendimento.json` (rota nova e descrições), `src/test/resources/isolamento/rotas-entre-clientes.json`, mapa do golden.
- Painel: `shared/formatos-da-equipe.ts` (novo), `equipe/proximo-passo-da-equipe.ts` (novo), `ficha-do-cadastro.page.ts`, `ficha-cliente.page.ts`, `fila-de-cadastros.page.ts`,
  `cadastros-aguardando.service.ts`, `ver-como.service.ts`, `equipe.service.ts`, `acesso/acesso.page.ts`, `cliente/inicio.page.ts` (origem do nome), `custos/custos.page.ts` (usa a
  mesma cotação), `core/api.ts`.
- `GET /api/equipe/cadastros/aprovados` → `{aprovados_na_semana, cadastros: [resumo + aprovado_em + aprovado_por]}`; ficha do cadastro ganha `aprovado_por` e `proximo_passo`; ficha do
  cliente ganha `cadastro` e `proximo_passo`.

## Critérios de aceite

### K1
- **CAK1.1** Dado cadastros aprovados dentro e fora dos 7 dias, um recusado e um pendente, quando a equipe abre a aba "Aprovados" (ou clica em "N aprovado(s) nos últimos 7 dias"),
  então vê só os aprovados dos últimos 7 dias, do mais recente ao mais antigo, com quem aprovou e quando, e links "Respostas do cadastro" e "Ficha do cliente"; a contagem é a da fila.
- **CAK1.2** Dado um cadastro aprovado, quando a equipe abre a ficha do cadastro, então ela diz "Aprovado por X em DD/MM/AAAA HH:MM"; pendente e recusado não têm aprovador.
- **CAK1.3** Dado um cliente aprovado sem o modelo do nicho aplicado, quando a equipe abre a ficha do cadastro ou a do cliente, então vê o "Próximo passo da equipe" com o botão que abre
  o "Ver como" na Configurar a IA; com o modelo aplicado (ou sem aprovação) o aviso não aparece. O destino do "Ver como" é de uma lista fechada.
- **CAK1.4** Dada a ficha do cadastro, então as datas aparecem como `29/11/2026 08:15` no fuso de São Paulo, o WhatsApp formatado e clicável (`wa.me`), o documento com máscara e
  "Voltar para a fila" é um botão-link.
- **CAK1.5** Dada a ficha do cliente, então o título é o nome da clínica, o responsável aparece embaixo (nome e WhatsApp com "Abrir conversa"), documento com máscara, nicho "Estética",
  origem "Cadastro pelo site"/"Criado pela equipe", "Abrir cobrança" como botão, "Situação da conexão", "Atualizado às" e o custo de IA em reais pela cotação da tela Custos; sem
  cadastro (cliente da instalação) cai no nome do cliente, sem responsável.
- **CAK1.6** Dado um cadastro que envia o formulário, quando o servidor avisa a equipe, então o e-mail vai ao endereço da equipe com o nome da clínica e o link da ficha, sem e-mail,
  WhatsApp nem documento da pessoa (carteiro falso; nunca WhatsApp).
- **CAK1.7** Só a equipe na instalação dela acessa a lista de aprovados: usuário do painel e sessão de acesso recebem `403 master`, sem sessão `401`; a rota está em
  `rotas-entre-clientes.json` e no `openapi-atendimento.json`.
- **CAK1.8** O contador do item "Cadastros" conta só os pendentes com formulário enviado.
- **CAK1.9** Na sessão de acesso da equipe, a saudação do Início é a do cliente (nome da clínica), nunca "Administrador".

### K2
- A definir por quem implementar (CAK2.n).

### K3
- **CAK3.1** Dada a lista de clientes, então a situação (ativo, pendente, suspenso) é uma etiqueta colorida, com o texto, ao lado do nome, em 14 px no mínimo (sem texto de 11 px).
- **CAK3.2** Dado o dia do teste, então a lista diz "Dia X de 30"; do dia 26 em diante o texto vai em destaque; dia 0 ou sem dado é traço.
- **CAK3.3** Dado o custo de IA, então a lista o mostra em reais pela cotação da tela Custos (padrão R$ 5,50), com o percentual do limite; nunca em dólar.
- **CAK3.4** Dado que nenhum cliente da lista pede atenção, então a coluna "Atenção" não existe; quando algum pede, ela vem logo depois do nome.
- **CAK3.5** Dada a lista carregada, então a busca pelo nome (sem acento nem caixa) e a ordenação (servidor, nome, fim do teste, custo) funcionam no navegador, sem novo pedido.
- **CAK3.6** Dada a tabela, então "Ficha" e "Ver como" têm espaço entre eles e a primeira coluna não tem o fundo do cabeçalho.
- **CAK3.7** Dado o painel da equipe, então o menu abre com o bloco "Deu Retorno" (Clientes, Cadastros, Planos e preços, Prévia dos avisos de cobrança, Cores do painel); "Termos" e "Sair" sob o nome têm área de botão; e a conversa do Atendimento mostra o cliente à esquerda e a equipe (e a IA) à direita.
- **CAK3.8** Dado "Cores do painel" da equipe, então escolher uma paleta já salva (PUT) e mostra "Cores salvas", sem botão "Salvar cores"; erro do servidor volta à paleta gravada.
- **CAK3.9** Os textos visíveis dizem "Esperando a equipe", "Conversas (todas)", "avisos de cobrança" e "atualização" onde diziam "Aguardando colaborador", "Conversas (técnico)", "régua" e "fotografia"; rotas e contrato intactos.
- **CAK3.10** Cidade e WhatsApp do responsável na lista: não entregues nesta spec (a API não os tem); registrado nas pendências.

## Testes exigidos

### K1
- CAK1.1, CAK1.2, CAK1.3 (servidor), CAK1.6, CAK1.7 → `CadastrosEFichaK1Test` (integração, PostgreSQL de teste, carteiro falso): lista de aprovados (dentro e fora de 7 dias, recusado e
  pendente fora), `aprovado_por`, `proximo_passo` antes e depois do modelo aplicado, e-mail com link e sem dado sensível, 403/401.
- CAK1.5 (servidor) → `CadastrosEFichaK1Test.cak1_5`: `cadastro` e `proximo_passo` na ficha do cliente; cliente da instalação com `null`.
- Contrato: `ContratoDasRotas*Test`, `RotasEntreClientes*Test` e o golden (`GoldenAtendimentoTest`, mapa de rotas sem comparação) com a rota nova.
- K3: CAK3.1 a 3.6 e 3.9 → `equipe/spec-k3-lista-e-acabamento.spec.ts`; CAK3.7 → o mesmo spec (CSS e ordem do menu) e `layout/spec10, 18, 30, 38` e `specu3-menu-da-equipe`; CAK3.8 → `equipe/cores-da-equipe.page.spec.ts`. Suíte inteira: `npx ng test --watch=false`.
- CAK1.1, 1.3, 1.4, 1.5, 1.8, 1.9 (painel) → `equipe/spec-k1-cadastros-e-ficha.spec.ts`: formatos (fuso, WhatsApp, documento, rótulos, cotação), ficha do cadastro, fila com a aba
  Aprovados, contador, ficha do cliente, destino do "Ver como" (inclusive valor fora da lista) e saudação em acesso. Ajustes nos specs antigos que esperavam US$, o link longo da cobrança
  e o contador de fila sem o estado do formulário.

## Verificação ponta a ponta
- `./mvnw.cmd -q -B test -Dtest='CadastrosEFichaK1Test,FilaDeAprovacaoTest,AprovacaoComPlanoTest,FichaDoClienteTest,ContratoDasRotas*Test,*Golden*,RotasEntreClientes*Test' -Dsurefire.failIfNoSpecifiedTests=false`
- `npx ng test --watch=false --include='src/app/equipe/**/*.spec.ts' --include='src/app/layout/**/*.spec.ts' --include='src/app/cliente/**/*.spec.ts'` e `npx ng build`.
- Depois do deploy: aprovar um cadastro de teste, conferir "Aprovados", a ficha com o próximo passo, o e-mail "cadastro enviado" com o link e o contador do menu.
