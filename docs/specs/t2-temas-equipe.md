# T2 — Paleta do painel da equipe (marca Deu Retorno no casco da operação)

## Objetivo
O painel da equipe/operação do ATENDIMENTO (o casco `layout/shell.ts`, hoje verde Otimiza com o nome "Assistente") passa a
usar a marca Deu Retorno, e a paleta dele pode ser trocada entre as mesmas três paletas da spec T (`deu-retorno` padrão,
`deu-retorno-escuro`, `otimiza`). Pronto quando: (1) a escolha é gravada e vale para toda a equipe; (2) o casco da equipe
aplica o tema ao carregar; (3) o PESSOAL, o login e o cadastro seguem como estão.

Base: main com a spec T em produção (V30, `TemaService`, temas em `frontend/src/styles/temas/`).

## Decisões
- **D1** (dono, 2026-11-28) Só no perfil ATENDIMENTO o casco da operação/equipe (`layout/shell.ts`) recebe `data-tema` no
  `<html>`; o PESSOAL fica como hoje (otz verde, "Assistente"). Login, cadastro e as telas de entrada não mudam.
- **D2** A paleta do painel da equipe é uma só para a instalação (vale para toda a equipe), guardada na linha de
  `painel_do_cliente` do cliente da instalação (a coluna `tema` da V30; sem migração nova). Sem valor = `deu-retorno`.
- **D3** Rotas novas `GET /api/equipe/tema` -> `{"tema": "..."}` e `PUT /api/equipe/tema` com `{"tema": "..."}` (resposta
  `{"tema": "..."}`). Só a sessão da equipe sem acesso a cliente (função `EQUIPE` do catálogo): o usuário do painel e a
  sessão "ver como" recebem `403 "master"`, como nas outras rotas da equipe. Valor fora das três paletas, ausente ou de
  outro tipo: `422` com loc `["body","tema"]`; campo extra: `422`. No PESSOAL a rota não existe (`404`). A escrita passa
  pelo filtro de auditoria de sempre (toda escrita autenticada vira linha).
- **D4** No ATENDIMENTO, o topo do casco da equipe mostra "Deu Retorno" no lugar de "Assistente".
- **D5** Tela "Cores do painel" da equipe em `/equipe/cores` (só `master`), item no grupo Administração da barra (depois de
  "Novo cliente") e no menu "Conta" da tela estreita, com a prévia das três paletas e o botão Salvar (mesmo estilo
  `cores-do-painel.css` do seletor do cliente). Salvar aplica na hora.
- **D6** Os testes de contraste da spec T já cobrem as paletas. Acrescentam-se testes de que o casco da equipe aplica e
  limpa `data-tema` (ATENDIMENTO sim, PESSOAL não) e de que trocar de casco (equipe, "ver como" cliente, volta) não deixa o
  tema errado.
- **D7** (decisão da implementação) A leitura falha (rede ou 403): o casco fica em `deu-retorno`, como o do cliente.
  Como só a equipe (`tipo: master`) lê a rota, o casco só consulta o tema quando `/api/eu` diz `master`; o usuário comum
  da operação (sem rota) recebe `deu-retorno` sem consultar.

## Escopo
- Backend: `TemaDaEquipeController` (pacote `cliente`, usa `RepositorioDoPainel`), as duas rotas no catálogo (`SO_EQUIPE`),
  contrato `openapi-atendimento.json`.
- Frontend: `TemaService` ganha o modo da equipe; `layout/shell.ts` (marca, `data-tema`, item e menu); página
  `/equipe/cores` e rota; serviço da rota.

## Fora do escopo
- Tema por pessoa, cores livres, PESSOAL, migração de banco, mudar login/cadastro.

## Arquivos e interfaces
- `src/main/java/.../cliente/TemaDaEquipeController.java`, `RepositorioDoPainel.tema()` (leitura do tema), `CatalogoDePermissoes`.
- `docs/contrato/openapi-atendimento.json` (as duas rotas).
- `frontend/src/app/cliente/tema.service.ts`, `frontend/src/app/layout/shell.ts`, `frontend/src/app/equipe/cores-da-equipe.page.ts`,
  `frontend/src/app/app.routes.ts`.

## Critérios de aceite
- **CAT2.1** Dado instalação sem escolha, quando a equipe lê `GET /api/equipe/tema`, então `{"tema":"deu-retorno"}`.
- **CAT2.2** Dado a equipe, quando grava cada um dos três temas, então a resposta e a leitura seguinte trazem o tema e a
  escrita fica na auditoria.
- **CAT2.3** Dado `tema` inválido (fora da lista, ausente, nulo, número, maiúsculas, campo extra), quando grava, então `422`
  com loc `tema` (ou do campo extra) e nada muda.
- **CAT2.4** Dado usuário do painel ou sessão "ver como", quando lê ou grava, então `403 "master"` e nada muda; sem token, `401`.
- **CAT2.5** No PESSOAL as duas rotas dão `404`.
- **CAT2.6** O contrato `openapi-atendimento.json` descreve as duas rotas e os testes de contrato passam.
- **CAT2.7** Dado o ATENDIMENTO, o casco da equipe põe `data-tema` (`deu-retorno` na abertura, o tema gravado quando a leitura
  chega) e o topo mostra "Deu Retorno"; no PESSOAL não há `data-tema` e o topo diz "Assistente".
- **CAT2.8** Dado o casco da equipe, quando sai ou destrói, então o `data-tema` some; equipe, depois casco do cliente
  ("ver como"), depois volta à equipe: cada casco termina com o tema dele.
- **CAT2.9** O item "Cores do painel" aparece no grupo Administração depois de "Novo cliente" e no menu "Conta" da tela
  estreita, só para `master` no ATENDIMENTO.
- **CAT2.10** Na tela `/equipe/cores` as três paletas aparecem com prévia; escolher e salvar chama `PUT /api/equipe/tema` e
  aplica o tema na hora; erro mostra mensagem.

## Testes exigidos
- CAT2.1 a CAT2.5 -> integração `TemaDaEquipeTest` (base de cobrança/ativação, com a equipe).
- CAT2.6 -> `ContratoDasRotas*Test` e o teste de contrato do módulo.
- CAT2.7, CAT2.8 -> `spec-t2-tema-equipe.spec.ts` (casco real, API simulada).
- CAT2.9 -> `spec10-menus`, `spec18`, `spec30`, `spec38` atualizados e `spec-t2-tema-equipe.spec.ts`.
- CAT2.10 -> `cores-da-equipe.page.spec.ts`.

## Verificação ponta a ponta
- Backend: filtro `*Tema*Test` e `ContratoDasRotas*Test`. Front: `ng test` de `layout`, `cliente`, `equipe` e `ng build`.
- Depois do deploy: entrar como equipe no ATENDIMENTO, abrir "Cores do painel", trocar e recarregar.
