# H — Atualizações: o que mudou no sistema, para a equipe acompanhar

Origem: pedido do dono, 29/11/2026 (`docs/pedidos/2026-11-28-ajustes/spec-h-atualizacoes.md`). Uma entrega, uma branch (`spec-h-atualizacoes`), um PR.

## Objetivo
A Ju não acompanha o que entra a cada PR. Passa a ter, no painel da equipe, o menu **Atualizações** com a lista do que mudou, em linguagem de quem usa o sistema, sempre igual ao que está
no ar e sem trabalho manual do dono.

## Decisões
- **D1 (dono, 29/11):** menu "Atualizações" no painel da equipe, atualizado a cada PR.
- **D2 (dono, 29/11):** a fonte é um arquivo no repositório, **`src/main/resources/novidades.md`** (vai na imagem, junto com o deploy: a tela mostra exatamente o que está no ar). Sem GitHub
  API, sem token. Nenhum teste Java lê arquivo fora de `src/` (a esteira barra): o teste do arquivo lê pelo classpath.
- **D3 (dono, 29/11):** quem escreve a entrada é o fluxo de entrega: o `/abner:entrega` ganha o passo "escrever a novidade" antes do PR (no plugin do dono, `skills/entrega/SKILL.md`).
- **D4:** linguagem da Ju: frase curta sobre o efeito, sem nome de classe, tabela ou spec. Mudança só interna entra como "Melhorias internas" (uma linha) ou não entra.
- **Selo "Novo" (decisão da sessão):** a marca de visto fica **no navegador, por membro** (`localStorage`, chave `assistente.atualizacoes.vistas.<tipo>:<id|login>`), sem migração e sem rota de
  escrita. Guarda as chaves (`data|título`) das entradas que existiam quando o membro abriu a tela. Troca de navegador ou limpeza do armazenamento faz tudo voltar a contar como novo; aceito
  (o selo é um lembrete, não um registro). Servidor fica para uma spec própria se a equipe crescer.
- **"Para":** `clientes`, `equipe` ou os dois (`clientes e equipe`); o filtro "Para clientes" e "Para a equipe" inclui as de "os dois". `pr` e "O que fazer" são opcionais.
- **CAH.4, forma:** o teste do arquivo (`NovidadesDoSistemaTest`, Java) garante formato, ordem e a entrada do topo completa. "PR sem entrada" exige comparar com a `origin/main`, e o job Python da
  CI faz checkout raso (sem a main) e roda só quando mudam arquivos fora de docs; comparar lá seria frágil e quebraria PRs legítimos de refatoração (D4: "ou não entra"). Então a comparação
  vira `scripts/conferir_novidade.py`, rodado pelo passo novo do `/abner:entrega` antes do PR (sai com 1 se mudou `src/main/**` ou `frontend/src/**` e o `novidades.md` não mudou; `--interna`
  dispensa), com a regra testada em `scripts/tests/test_novidade.py`. A CI não roda a comparação.
- **Publicação:** `ci_afeta_producao.py` passa a tratar `src/main/resources/novidades.md` como "vai na imagem": um PR que muda só o `novidades.md` (um `.md`) também publica e faz deploy.

## Escopo
1. Formato do arquivo (mais recente em cima; comentário de abertura permitido):
   ```markdown
   ## 2026-11-29 — Configuração por conversa
   - Para: clientes | equipe
   - Agora dá para desligar a IA numa conversa específica, direto na tela de Conversas.
   - O que fazer: avisar as clínicas que usam o WhatsApp para coisas pessoais.
   <!-- pr: 93 -->
   ```
2. Servidor: `GET /api/equipe/atualizacoes` (só a equipe) lê o arquivo empacotado (uma vez) e devolve as entradas separadas. Entrada com formato quebrado fica de fora e vai para o log; arquivo
   ausente ou ilegível dá lista vazia. A rota responde sempre 200 para a equipe.
3. Painel: menu **Atualizações** no grupo Deu Retorno (antes de "Cores do painel"), tela com a lista por data, filtro "Todas / Para clientes / Para a equipe", "O que fazer" destacado e
   etiqueta "Novo" nas entradas ainda não vistas.
4. Selo "Novo N" no menu com a quantidade de entradas que o membro ainda não viu; some ao abrir a tela.
5. `/abner:entrega` (plugin do dono): passo "escrever a novidade" entre a verificação e o PR.
6. Teste do arquivo: formato, ordem por data, 1 a 4 linhas por entrada e a do topo com data, título e ao menos uma linha.
7. Carga inicial: uma entrada por entrega já na `main` desde o começo do Deu Retorno (as do lote A e da K3 entram nos PRs delas, quando chegarem à `main`).

## Fora do escopo
- Mostrar atualizações ao cliente final (pode virar "Novidades" no painel do cliente, usando o "Para: clientes").
- Notificação por e-mail ou WhatsApp; marca de visto no servidor; migração.
- Comparar com a `main` dentro da CI (ver decisão do CAH.4).
- O item no menu "Conta" da tela estreita (o grupo Deu Retorno da barra é o caminho).

## Arquivos e interfaces
- Servidor: `equipe/NovidadesDoSistema.java` (leitor + carga do classpath), `equipe/AtualizacoesController.java`, `CatalogoDePermissoes` (`GET /api/equipe/atualizacoes` na lista só da equipe),
  `src/main/resources/novidades.md`.
- Contrato: `docs/contrato/openapi-atendimento.json` (rota nova; só ATENDIMENTO), `src/test/resources/isolamento/rotas-entre-clientes.json` (classe `equipe`), mapa do golden
  (`GoldenAtendimentoTest`, rota nova sem comparação com o Python).
- `GET /api/equipe/atualizacoes` → `{"atualizacoes": [{data: "AAAA-MM-DD", titulo, para: ["clientes"|"equipe"], linhas: [..], o_que_fazer: string|null, pr: number|null}]}`.
- Painel: `equipe/atualizacoes.page.ts`, `equipe/atualizacoes.service.ts` (lista, marca de visto, selo), `equipe/equipe.service.ts`, `core/api.ts`, `app.routes.ts` (`equipe/atualizacoes`, master),
  `layout/shell.ts` (item e selo), `docs/reestruturacao/inventario-rotas.md`.
- Esteira: `scripts/ci_afeta_producao.py`, `scripts/conferir_novidade.py`, `scripts/tests/test_novidade.py`.

## Critérios de aceite
- **CAH.1** Dado um PR com entrada nova no `novidades.md`, quando ele é publicado, então a entrada aparece em Atualizações sem ação manual (o arquivo vai na imagem e a rota o lê); a entrada traz
  data, título, para quem, linhas, "O que fazer" e PR já separados.
- **CAH.2** O selo "Novo" mostra quantas entradas o membro ainda não viu (por membro, no navegador) e some ao abrir a tela.
- **CAH.3** Uma entrada com formato quebrado não derruba a rota nem a tela; as outras aparecem.
- **CAH.4** O teste do arquivo falha se o formato estiver quebrado ou se a entrada do topo não tiver data, título e ao menos uma linha; a conferência do PR (`conferir_novidade.py`, no passo do
  `/abner:entrega`) falha num PR que mudou o produto sem entrada.
- **CAH.5** Só membros da equipe (sessão da equipe sem acesso a cliente) acessam a rota; usuário do painel e sessão de acesso recebem 403, sem token 401.
- **CAH.6** Número visível: cada atualização mostra "#N" antes do título (`id="att-N"`, linkável por `/equipe/atualizacoes#att-N`). N é a posição contando da mais antiga (a última do arquivo é #1),
  entre as entradas válidas (a descartada não ocupa número); é estável porque as novas entram sempre em cima. Calculado no servidor (campo `numero`).

## Testes exigidos
- CAH.1, CAH.3 → `NovidadesDoSistemaTest` (unidade do leitor: campos, opcionais, entradas quebradas, texto vazio) e `AtualizacoesDaEquipeTest` (rota: forma e ordem).
- CAH.2 → `spec-h-atualizacoes.spec.ts` (tela: lista, filtro, "O que fazer", etiqueta, marca por membro, vazio e erro) e `spec-h-selo-atualizacoes.spec.ts` (selo no menu). Sem rota de escrita: não
  há integração de marca de visto.
- CAH.4 → `NovidadesDoSistemaTest.cah4_*` (o arquivo da imagem) e `scripts/tests/test_novidade.py`.
- CAH.6 → `NovidadesDoSistemaTest.cah6_*`, `AtualizacoesDaEquipeTest` (campo `numero`) e `spec-h-atualizacoes.spec.ts` ("#N" e `id`).
- CAH.5 → `AtualizacoesDaEquipeTest.cah5_*`; `ContratoDasRotas*Test`, `RotasEntreClientes*Test`, `CatalogoDePermissoes*Test` e o golden cobrem a rota nova.
- Specs de menu atualizadas (10, 18, 30, 33, 38, U3): item novo e a consulta do selo.

## Verificação ponta a ponta
- `npx ng test --watch=false --include='src/app/equipe/**/*.spec.ts' --include='src/app/layout/**/*.spec.ts'`, `npx ng build`, `python -I -m unittest discover -s scripts/tests` e os testes Java
  focados (`NovidadesDoSistemaTest`, `AtualizacoesDaEquipeTest`, contrato, golden, isolamento, catálogo).
- Depois do deploy: abrir Atualizações como equipe e ver a entrada deste PR no topo, com o selo "Novo" antes de abrir.
