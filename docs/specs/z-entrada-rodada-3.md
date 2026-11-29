# Z — Entrada, rodada 3 de UI/UX (login, link vencido, termos públicos, acessibilidade)

## Objetivo
Aplicar o dossiê do dono de 29/11 (`docs/pedidos/2026-11-28-ajustes/dossie-uiux-rodada-3.md`, itens E1–E14, N1 e acessibilidade) às telas públicas e ao casco do cliente, sem mudar o contrato da API.

## Decisões
- Decididas pela recomendação do dossiê; as não óbvias (E7, E9, N1, E14) estão em `docs/pendencias.md`, seção "Spec Z".
- E7: o texto da tela se alinha ao fluxo real (a caixa de aceite está na tela do link do e-mail); o documento jurídico não muda.
- E9: o título do index é trocado pelo servidor no ATENDIMENTO (um `index.html` serve os dois perfis).
- N1: "Ler o documento" abre a tela pública de leitura na versão aceita.

## Escopo
- Login: E1 (rótulo "E-mail", aceitando login que não é e-mail), E2 (erros e foco), E3 (olho), E13 ("Criar conta" uma vez).
- Link vencido: E4 (contraste), E5 (dois caminhos, reenvio genérico). Esqueci a senha: E6.
- Cadastro: E7 (texto), E11 (14 px), E12 (passo 3 e "clínica"). Moldura: E8 (venda só no cadastro).
- E9 (título), E10 (termos: aba, Voltar, índice), E14 (página pública não encontrada), N1, acessibilidade do casco do cliente.

## Fora do escopo
- A "Spec 3" (cadastro sem travar no e-mail); mudar os Termos; CNPJ e data dos documentos; mudar os arquivos `.md` ou o sha256 dos documentos; mudar o formato de qualquer rota da API.

## Arquivos e interfaces
- Frontend: `login/login.page.ts`, `conta/{verificar,cadastro,senha-da-conta,links-de-conta}`, `shared/entrada/{moldura-de-entrada,passos-do-cadastro}` (+css), `styles/dr/dr.css`, `termos/termo-publico.page.ts`, `core/{auth.guard,titulo-da-pagina}.ts`, `app.routes.ts`, `cliente/{conta.page,shell-do-cliente}.ts`, `styles/pular-para-o-conteudo.css`.
- Backend: `painel/PainelEstatico` (título do index por perfil) e `conta/TermosController` (versão anterior só para quem a aceitou). Nenhuma rota nem DTO novo; muda o comportamento (404) e a descrição de `GET /api/conta/termos/{documento}/{versao}` em `openapi-atendimento.json`.

## Critérios de aceite
- **CAZ.1** Dado o login da marca, então o campo é "E-mail", o subtítulo "Entre com seu e-mail e senha…", o divisor "ou com seu e-mail", e `dono` ainda entra com `{usuario, senha}`.
- **CAZ.2** Ao enviar vazio, aparecem "Digite seu e-mail." e "Digite sua senha.", sem requisição, com o foco no primeiro vazio.
- **CAZ.3** O olho mostra/esconde a senha, com `aria-label` e `aria-pressed`.
- **CAZ.4** O botão-link tem texto petróleo sobre coral, contraste ≥ 4,5 (medido: 4,85).
- **CAZ.5** No link vencido: "Já confirmei: Entrar" e "Enviar outro link" (e-mail → `/api/conta/verificar/reenviar`, resposta genérica; erros de campo e 429).
- **CAZ.6** Esqueci a senha diz o que vai acontecer.
- **CAZ.7** O cadastro diz que a caixa "Li e aceito" vem depois do e-mail; a caixa existe na tela do link e grava a versão vigente que a API lista.
- **CAZ.8** O bloco de venda só aparece no cadastro; as demais telas têm cabeçalho curto com o logo.
- **CAZ.9** O servidor entrega o index com `<title>Deu Retorno</title>` no ATENDIMENTO e inalterado no PESSOAL.
- **CAZ.10** Termos públicos: aba com o nome do documento, link "Voltar", índice das seções (≥ 3) que leva à seção.
- **CAZ.11** Nada da entrada abaixo de 14 px.
- **CAZ.12** Passo 3 "A gente libera o acesso e você conecta o WhatsApp."; "clínica" em vez de "negócio".
- **CAZ.13** "Criar conta" só no topo; o "Esqueci a senha" fica abaixo do botão.
- **CAZ.14** Sem sessão, endereço inexistente mostra "Página não encontrada" (sem ir ao login); rotas privadas e a raiz seguem para o login.
- **CAZ.15** Casco do cliente: "Pular para o conteúdo" leva o foco ao `main`; o item ativo do menu (lateral e barra) tem `aria-current="page"`.
- **CAZ.17** (N1, servidor) `GET /api/conta/termos/{documento}/{versao}` serve a versão vigente a qualquer um; uma versão anterior só à sessão de usuário de cliente cujo próprio aceite registrado é daquela versão; anônimo, outro cliente, a equipe, a sessão de "ver como" e token inválido ou vencido recebem o mesmo 404 de versão inexistente (mesmo status, corpo e tipo). Isto **revoga a CAU1.2 da spec U** ("a versão 1 segue servida"), por decisão do dono (dossiê da rodada 3: a v1 não pode ser servida a ninguém além do cliente de teste).
- **CAZ.16** (N1, tela) "Ler o documento" é um link para `/termos/{doc}/{versão aceita}`, sem a caixa de markdown.

## Testes exigidos
- `conta/spec-z-entrada.spec.ts` (CAZ.1–13), `core/spec10-guard.spec.ts` (CAZ.14), `layout/specu3-nao-encontrada.spec.ts` (curingas), `cliente/spec-z-acessibilidade.spec.ts` (CAZ.15), `cliente/spec-w1-defeitos.spec.ts` (CAZ.16), `painel/TituloDoIndiceNo{Atendimento,Pessoal}Test` (CAZ.9), `conta/AceitesTest` e `suporte/TermoAnteriorNoVerComoTest` (CAZ.17).

## Verificação ponta a ponta
- `npx ng test` focado e `npx ng build` em `frontend/`; `./mvnw.cmd -q -B test -Dtest=...painel.*` focado.
- Capturas 1024×768 e 375×812 antes/depois (cadastro, login, login vazio, esqueci, link vencido, termos, página não encontrada).
