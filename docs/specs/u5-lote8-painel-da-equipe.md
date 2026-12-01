# U5 (lote 8) — Painel da equipe: primeiro desenho, menu, Pessoas, Clientes, ficha e telas soltas

Origem: rodada 5 de ajustes (`docs/pedidos/2026-11-30-rodada-5/spec-u-ajustes-uiux-rodada-5.md`, Lote 8, itens U22 a U27) e levantamento da U24 (`levantamento-u14-u24.md`). Uma entrega, uma branch (`spec-u5-lote8-equipe`), um PR. Vale para os três temas, em 1366x768 e em 390 px.

## Objetivo
O painel da equipe (ATENDIMENTO) abre já com marca, tema e menu certos, sem rolagem sobrando; o menu perde o que é técnico para um grupo recolhido; a equipe do Deu Retorno passa a ser gerida por uma tela (hoje só pela linha de comando); e as telas Clientes, ficha, Planos, Auditoria e as demais ficam coerentes entre si.

## Decisões
- **U24, caminho (a) (dono, 30/11):** tela "Pessoas" em vez de fundir as tabelas. A fusão (b) mexe em sessões, auditoria e no PESSOAL, que não pode mudar.
- **U22 (causa):** o Shell só sabia o perfil pelo `/api/status` (assíncrono); sem ele a marca caía em "Assistente", o menu em `MENU_COMUM` e a barra mostrava "Consultando status…"; o tema só vinha depois de ler `/api/equipe/tema`. Correção: o servidor escreve `data-perfil="ATENDIMENTO"` no `<html>` (só no ATENDIMENTO, junto do título que já reescreve) e o front parte dele.
- **U22, tema (decisão da sessão, diverge do desenho inicial):** o `index.html` é público e a paleta da equipe mora numa linha com RLS do cliente da instalação, que só existe com sessão. Por isso o servidor **não** escreve `data-tema`. O app guarda a última paleta da equipe no `localStorage` (`assistente.tema-da-equipe`, só o nome da paleta) e um script de 3 linhas no `<head>` (escrito pelo servidor só no ATENDIMENTO) a repõe antes do app subir, **somente se há token guardado** (o login e o cadastro nunca ganham o atributo). Na primeira visita num navegador ainda abre no padrão; o que vale é sempre a resposta do servidor.
- **U22, barra neutra:** só quando o perfil vem do atributo, sem `/api/status` e sem `/api/eu` (marca vazia, menu vazio). O PESSOAL não tem atributo e não muda (menu comum enquanto o status não chega, como no CA10.5).
- **U23 (causa):** `.shell__conteudo` rola (`overflow: auto`) mas não tem `position`; os `.otz-sr-only` (absolutos) de Indicadores, mapa de calor e série diária escapam para o bloco inicial e alongam o documento. Correção: `position: relative` no conteúdo (e em `.cliente-conteudo`).
- **U24, contador de "Esperando a equipe":** `GET /api/equipe/esperando` lê todos os clientes; o contador consulta de 60 em 60 s, só com a equipe no ATENDIMENTO, sem rota nova (nenhum `so_total`).
- **U24, grupo "Sistema":** recolhido por padrão, abre sozinho se a rota ativa está dentro; `aria-expanded`. Contém Documentação, Logs, Auditoria e "Conversas (técnico)"; "Usuários" sai do menu da equipe (vive em Pessoas). No celular o menu "Conta" e o PESSOAL não mudam.
- **U24, Pessoas:** `/equipe/pessoas`, só o dono. Seção "Equipe do Deu Retorno" (`equipe.membro`: lista com ativos e inativos, criar, desativar, reativar, redefinir senha) e seção "Usuários da conta da instalação" (a tela de `/usuarios` reaproveitada). A senha provisória é gerada pelo servidor e aparece só na resposta que a cria ou redefine (como em `/api/usuarios`; 16 caracteres, nunca igual ao login), nunca em log, auditoria ou banco (só o hash); o membro a troca no primeiro acesso (`trocar_senha`). O login segue a regra da linha de comando (3 a 60, `[a-z0-9._@-]`, em minúsculas; `LoginDeMembro` agora é a regra única) e é único entre membros e usuários (gatilhos da V10 → 409). O dono nunca é desativado nem tem a senha redefinida por aqui (422). Desativar e redefinir derrubam as sessões (`versao_sessao`). Escritas passam pela auditoria de sempre.
- **U24, "Deu Retorno (demonstração)":** some para o administrador (para o usuário comum do tenant 1 continua).
- **U27, auditoria:** o nome do cliente vem do alvo da linha; o "o que mudou" só entra se já estiver gravado (ver pendências).
- **Emendas:** à **spec O** (O1: nome do item da fila geral e grupo da demonstração; O4: "Esperando a equipe (todos os clientes)" passa a "Esperando a equipe"; O6/D8: nada some além do que já sumia); à **K3** (a ordem do menu: o grupo Sistema fecha a barra); à **T2** (o tema inicial da equipe vem do último guardado, não só do padrão; D5 "abre em deu-retorno" vale só na primeira visita); à **U** (U3/D12: "Usuários" deixa o menu da equipe no ATENDIMENTO e a administração do menu vira "Sistema").

## Escopo
- U22: `PainelEstatico` (atributo e script), `MarcaService` (perfil inicial), `Shell` (marca, menu e texto de carregamento), `TemaService` (paleta guardada).
- U23: `position: relative` em `shell.css` e `shell-do-cliente.css`.
- U24: menu (rótulo, contador, grupo Sistema, demonstração), rotas `GET /api/equipe/membros/todos`, `POST /api/equipe/membros`, `PUT /api/equipe/membros/{id}/ativo`, `POST /api/equipe/membros/{id}/senha`, tela Pessoas.
- U25: tela Clientes (botões, selos, filtros).
- U26 (exceto o item pendente): abas da ficha, um título por tela, aviso de só leitura, cartão Conta, Respostas do cadastro uma vez, Situação em etiqueta.
- U27: Planos e preços, Auditoria, Configurações da IA (datas), barrinha das abas, título de "Conversas (técnico)", cores do gráfico, prévia da régua.

## Fora do escopo
- U26, item "WhatsApp e IA" levar direto à página do número: depende do Lote 3 (PR #107), que mexe no acesso da ficha. Fica pendente.
- Fusão real das tabelas (U24 b), "o que mudou" na auditoria se exigir migração, qualquer mudança no PESSOAL, na tela Ajuda e no contrato do PESSOAL.

## Arquivos e interfaces
- Back: `painel/PainelEstatico.java`, `atendimento/camadas/PessoasDaEquipeController.java` (novo), `base/equipe/RepositorioDaEquipe.java` (`listar`, `mudarAtivo`, `redefinirSenhaProvisoria`), `base/equipe/PessoasDaEquipe.java` (porta para fora de `base.equipe`: a regra de arquitetura só deixa `base.equipe`, `base.cliente`, `base.seguranca` e `sessao` usarem o repositório), `base/equipe/LoginDeMembro.java` (novo), `EquipeCli`, `CatalogoDePermissoes`, `docs/contrato/openapi-atendimento.json`, `isolamento/rotas-entre-clientes.json`. Sem migração.
- Front: `layout/shell.ts|css`, `core/marca.service.ts`, `cliente/tema.service.ts`, `cliente/shell-do-cliente.css`, `equipe/pessoas.page.ts` (novo) e demais telas citadas nos CAs.

## Critérios de aceite
- **CAU5.22.1** No ATENDIMENTO o `index.html` sai com `<html ... data-perfil="ATENDIMENTO">` e o script do tema (que só age com token guardado); nunca com `data-tema` fixo.
- **CAU5.22.2** No PESSOAL o `index.html` sai igual ao arquivo (só o que já era: nada).
- **CAU5.22.3** Com o atributo e sem `/api/status`, a marca é "Deu Retorno" e nunca "Assistente"; sem `/api/eu` a barra não tem marca nem itens; não há "Consultando status…" no ATENDIMENTO.
- **CAU5.22.4** A paleta da equipe é guardada ao ler e ao salvar em Cores do painel, e o app parte dela (não do claro); quem não é da equipe não a usa e a apaga.
- **CAU5.22.5** O PESSOAL: marca, menu e texto de carregamento iguais aos de antes.
- **CAU5.23.1** O conteúdo do shell tem `position: relative`; a rolagem de Indicadores termina no último cartão.
- **CAU5.24.1** O item da fila geral é "Esperando a equipe" (uma linha) com contador; Cadastros mantém o dele.
- **CAU5.24.2** O dono cria um membro (201, senha provisória só na resposta, login normalizado, hash gravado).
- **CAU5.24.3** Login inválido, nome vazio (422) e login repetido, de membro ou de usuário (409) são recusados.
- **CAU5.24.4** O dono desativa e reativa um membro (sessão dele cai); o dono não se desativa (422); id inexistente 404.
- **CAU5.24.5** Redefinir gera outra senha provisória, derruba as sessões e exige a troca; nunca para o dono nem para inativo (422).
- **CAU5.24.6** Só o dono (403 `administrador` ao membro, 403 `master` ao cliente); sem token, 401.
- **CAU5.24.7** O grupo "Sistema" abre recolhido, abre sozinho se a rota ativa está nele, tem `aria-expanded`, e leva Documentação, Logs, Auditoria e "Conversas (técnico)"; "Usuários" não está no menu da equipe.
- **CAU5.24.8** "Deu Retorno (demonstração)" não aparece para o administrador.
- **CAU5.24.9** A tela Pessoas lista, cria (mostrando a senha provisória uma vez), desativa, reativa e redefine; a seção de usuários da conta é a de `/usuarios`.
- **CAU5.25.1** "Novo cliente" é o botão principal nos três temas; "Registrar aceite" tem contorno coral; "Ficha" e "Ver como" lado a lado sem aumentar a linha; os selos ficam numa linha com "Sem assinatura" em alerta; "Situação" fica junto de Buscar e Ordenar.
- **CAU5.26.1** A aba aberta da ficha fica marcada (`aria-current="page"`).
- **CAU5.26.2** Um título por tela (sem "Visão geral" sob Indicadores nem o segundo "Envio em massa").
- **CAU5.26.3** Um formato só de aviso de só leitura (faixa com "Passar a editar").
- **CAU5.26.4** O cartão "Conta" tem a largura dos outros e não quebra rótulos; "Respostas do cadastro" uma vez só; "Situação" em etiqueta.
- **CAU5.27.1** Planos: histórico em tabela, "Preço novo" atrás de botão, "Desligar o plano" no fim com confirmação, identificador pequeno fora do título.
- **CAU5.27.2** Auditoria: frase em português com o nome do cliente; a rota em "Detalhes técnicos".
- **CAU5.27.3** Configurações da IA: datas em horário de Brasília ("29/11/2026 14:58").
- **CAU5.27.4** As abas não ganham barra de rolagem vertical sobrando.
- **CAU5.27.5** "Conversas (técnico)": título igual ao do menu, só no ATENDIMENTO.
- **CAU5.27.6** Cores do gráfico: "Pela IA" não usa a cor de erro e "Sem resposta" não usa o verde de sucesso, nos três temas, mantendo o contraste.
- **CAU5.27.7** Prévia dos avisos de cobrança: a explicação embaixo do título.

## Testes exigidos
- CAU5.22.1/2 → `TituloDoIndiceNoAtendimentoTest`, `TituloDoIndiceNoPessoalTest`. CAU5.22.3 a 5 → `spec-u5-lote8-casca.spec.ts` (e os da casca, marca e tema já existentes). CAU5.23.1 → `spec-u5-lote8-css.spec.ts`.
- CAU5.24.2 a 6 → `PessoasDaEquipeTest`; contrato → `ContratoDasRotasAtendimentoTest`, isolamento e golden (lista de rotas). CAU5.24.1, 7 a 9 → specs do menu (`spec-o1-nomes-e-menu`, `specu3-menu-da-equipe`, `spec38-menu`) e `pessoas.page.spec.ts`.
- CAU5.25 a 27 → specs de cada tela.

## Verificação ponta a ponta
- Testes dos pacotes `painel`, `atendimento.camadas`, `contrato`, `isolamento`, `golden` e `ng test` das áreas tocadas; capturas antes e depois (claro e escuro, 1366x768 e 390x844) e uma sequência de quadros com rede lenta provando que "Assistente" e o menu antigo não aparecem.
