# U5, U14 — A IA num lugar só (fonte única das instruções e da base)

Origem: pedido do dono, rodada 5 (30/11/2026), levantamento em `docs/pedidos/2026-11-30-rodada-5/levantamento-u14-u24.md`; o dono aprovou a proposta completa. A parte urgente (título de seção tolerante, U14a) já está em produção (`docs/specs/u14a-servicos-tolerante.md`). Uma entrega, uma branch (`spec-u5-u14-ia-num-lugar-so`, criada sobre `spec-u5-lote7-cliente`), um PR.

## Objetivo
Instruções e base da IA tinham três lugares de escrita (Configurar a IA do cliente, Quem responde e IA avançada da equipe), com limites diferentes e a trava "sem Serviços e preços" calando a IA. Passam a ter um só: as seções do Configurar a IA. A equipe lê o texto montado e edita pelo mesmo Configurar (no "Ver como").

## Decisões
- **Fonte única (dono):** as seções do Configurar a IA. O texto segue em `atendimento_config.ia_instrucoes` e `ia_base`, com as seções `## Título`. Sem migração.
- **Servidor recusa só onde o Configurar a IA existe (sessão, correção da revisão):** `PUT /api/atendimento/numeros/{id}/config` devolve **422** quando o corpo traz `ia_instrucoes` ou `ia_base` (qualquer valor, inclusive `null`), sem gravar nenhum outro campo do corpo, **somente se `PainelDoCliente.modoCliente()`** (painel do cliente ligado e cliente fora da instalação, a mesma regra do interceptor). Na instalação (onde `/api/cliente/atendimento` dá 404) e com a chave desligada a rota é o único jeito de editar e grava como antes. O GET e o PUT da config devolvem `ia_editavel_aqui` (verdadeiro onde se edita pela rota); a tela segue o campo e, ausente, vale verdadeiro. Recusar em vez de ignorar: ignorar em silêncio faria uma chamada antiga parecer que gravou. O 422 de formato (tamanho, tipo) continua vindo antes. Os outros campos (modo, provedor, modelo, limites, horário...) seguem aceitos. Quem mais grava essas colunas não passa pela rota: `AplicacaoDoModelo` e `AgenteDoNumero` gravam direto pela config, a cópia de número (`copiar-de`) e o PUT do cliente usam `GravacaoDaConfig`; a Central e as ferramentas da IA técnica não as escrevem (conferido por busca no código).
- **Limite por seção no servidor:** `PUT /api/cliente/atendimento/{numero_id}` confere 5.000 caracteres (pontos de código) por seção da base, com a mesma leitura de seções da tela (`SecoesDaBase`), e 4.000 nas instruções (já conferido). A seção que passar dá 422 `{"detail": "A seção \"<título>\" passa de 5.000 caracteres (tem N). ..."}`. O total do campo segue 30.000 (conferido no formato, antes). Consequência aceita: cinco seções cheias somam pouco mais de 25.000, então na prática o total de 30.000 só é alcançado por texto sob títulos desconhecidos (que ficam na seção em que estão, limitada a 5.000).
- **Bloco único (regra em `SecoesDaBase.blocoUnico`):** a base tem texto, todo em "Outras informações" (as outras quatro seções vazias), ou "Outras informações" passa de 5.000. Base nula, vazia ou só espaço (apagada e salva) não conta. Números de comandos ficam de fora.
- **Aviso sem coluna nova (restrição "sem migração"):** o pedido falava de campo na ficha e no resumo. O resumo é a tabela `equipe.resumo_do_cliente` (mudar exige migração), então o aviso é **lido na hora**, cliente a cliente, pelo caminho explícito da equipe (`LeituraEmCadaCliente`, como a fila "Esperando"): a ficha ganha `bases_em_bloco_unico: [{numero_id, apelido}]` e a lista de clientes mostra a contagem pela rota nova `GET /api/equipe/suporte/bases-em-bloco-unico`. Só id, apelido e contagens saem, nunca o texto. Se a equipe preferir a coluna no resumo (leitura mais barata), é uma spec com migração.
- **"Visão geral da equipe":** a contagem fica na lista de Clientes da equipe (a tela de saúde de todos os clientes), não na Visão geral (Indicadores), que é do cliente de uma conta.
- **Botão "Editar em Configurar a IA":** no painel do cliente (inclusive "Ver como") leva a `/configurar`; no painel da equipe, com ficha aberta, abre o "Ver como" na tela Configurar (`VerComoService.abrir(id, 'configurar')`, que já tem a faixa de editar com motivo); sem ficha, leva à lista de Clientes.
- **Quem responde e IA (avançado)** mostram só leitura quando `ia_editavel_aqui` é falso e ficam editáveis como antes quando é verdadeiro ou ausente.
- **Medida do limite:** `secaoAcimaDoLimite` mede depois de reler as seções (uma linha igual a um título dentro de outra seção muda o texto de seção); é a mesma leitura da tela, então os dois lados dão o mesmo resultado. Risco registrado nas pendências.
- **Sem migração de dados:** a distribuição nas seções é manual, guiada pelo aviso.

## Escopo
1. Quem responde (equipe): instruções e base só leitura, montadas por seção, com o botão. Só onde `ia_editavel_aqui` é falso; nos outros casos a edição de antes fica.
2. IA (avançado): fica com modelo do segmento, versão, prévia, agente, contexto e ajustes; instruções e base só leitura com o mesmo botão; sem o Salvar onde `ia_editavel_aqui` é falso.
3. Servidor: 422 na rota da equipe; limite por seção no PUT do cliente.
4. Aviso de bloco único na ficha, contagem na lista de Clientes, rota nova, regra em `SecoesDaBase`.
5. Contrato (`openapi-atendimento.json`), Atualizações, pendências.

## Fora do escopo
- Migrar ou redistribuir automaticamente bases existentes. Coluna nova no resumo (migração). Mudar o formato gravado. U24.

## Arquivos e interfaces
- Servidor: `base/texto/SecoesDaBase` (`LIMITE_DA_SECAO`, `secaoAcimaDoLimite`, `blocoUnico`); `atendimento/painel/AtendimentoDoClienteController` (limite), `ConfigDoNumeroController` (recusa); `suporte/BasesEmBlocoUnico` (novo), `FichaDoCliente` (+`bases_em_bloco_unico`), `SuporteController` (+rota), `CatalogoDePermissoes` (a rota é só da equipe).
- Contrato: nova rota `GET /api/equipe/suporte/bases-em-bloco-unico`; descrições do PUT `/config` (422 da recusa), do PUT do cliente (422 por seção), da ficha (`bases_em_bloco_unico`); `ia_instrucoes` e `ia_base` do `ConfigIn` ganham descrição "recusado". O golden exclui a rota nova (leitura da equipe, coberta por `BasesEmBlocoUnicoTest`), como as outras do suporte.
- Painel: `cliente/textos-da-ia-so-leitura.ts` (novo), `numeros/numero/aba-quem-responde.ts`, `cliente/ia-avancada.page.ts` e `.service.ts`, `equipe/ficha-cliente.page.ts`, `equipe/clientes.page.ts`, `equipe/equipe.service.ts`, `core/api.ts`.

## Critérios de aceite
- **CAU5.14.1** Dado o texto gravado com seções, quando a equipe abre Quem responde ou IA (avançado), então vê instruções e base montadas por seção, só leitura, com "Editar em Configurar a IA".
- **CAU5.14.2** Dado um PUT em `/api/atendimento/numeros/{id}/config` com `ia_instrucoes` ou `ia_base` e o painel do cliente ligado num cliente fora da instalação, então 422 com a mensagem "editadas em Configurar a IA" e nada do corpo é gravado; os outros campos continuam aceitos; a tela da equipe não os envia quando `ia_editavel_aqui` é falso. Na instalação ou com a chave desligada o PUT grava como antes e `ia_editavel_aqui` é verdadeiro.
- **CAU5.14.3** IA (avançado), quando `ia_editavel_aqui` é falso, não tem campo de edição de instruções e base nem Salvar; segue com modelo, versão, Aplicar, prévia, ajustes e histórico.
- **CAU5.14.4** Dado `informacoes` com uma seção acima de 5.000 caracteres (ou instruções acima de 4.000), quando o cliente salva, então 422 com o nome da seção (instruções: 422 do formato), sem gravar nada; exatamente 5.000 passa; base apagada ou ausente do corpo não é conferida.
- **CAU5.14.5** Dado um número com a base em bloco único, quando a equipe abre a ficha, então vê "Base em bloco único: distribuir nas seções" com o número; a lista de Clientes mostra a contagem de contas afetadas; o texto da base nunca sai; cada cliente só enxerga os seus números.
- **CAU5.14.6** Sem migração, e `AplicacaoDoModelo` continua gravando a base e as instruções.

## Testes exigidos
- CAU5.14.1: `spec-u14-textos-so-leitura.spec.ts` (por seção e o destino do botão: `/cliente/configurar` no painel do cliente e no ver como, `VerComoService.abrir(id, 'configurar')` na equipe com ficha, `/equipe/clientes` sem ficha), `spec12-nuvem.spec.ts`, `spec-i3-ia-avancada.spec.ts`. CAU5.14.2: `AtendimentoDoClienteControllerTest.cau5_14_2` (com painel: 422, nada gravado, GET falso), `ConfigDoNumeroTest.cau5_14_2` (instalação: grava, GET verdadeiro), `spec12-nuvem.spec.ts` (os dois modos). CAU5.14.3: `spec-i3-ia-avancada.spec.ts` (só leitura com a flag falsa). CAU5.14.4: `SecoesDaBaseTest`, `AtendimentoDoClienteControllerTest`. CAU5.14.5: `SecoesDaBaseTest`, `BasesEmBlocoUnicoTest` (isolamento, comandos, 403), `spec-u14-bloco-unico.spec.ts`. CAU5.14.6: `AtaquesAoModeloTest`, `AplicacaoDoModeloTest`, contrato e golden.
- Testes que mudaram e por quê: `ConfigDoNumeroTest` (a chave `ia_editavel_aqui` entra na lista de chaves do GET); `AtendimentoDoClienteControllerTest.cap11_limites_exatos` (a base de 30.000 numa seção só agora é recusada: usa 5.000); as specs de `ClientesPage` descartam o pedido novo da contagem. `AtaquesAoModeloTest`, `spec20`, `spec11-*` e `spec-o7-revisao` seguem como eram (a instalação e o modo editável continuam valendo).

## Verificação ponta a ponta
- Testes dos pacotes afetados mais contrato, golden e arquitetura; `ng test` completo. Depois do deploy: em Quem responde e IA (avançado) não há caixa de texto; numa conta com a base solta, a ficha avisa e a lista de Clientes conta; um texto de 5.001 caracteres numa seção mostra o erro no Configurar a IA.
