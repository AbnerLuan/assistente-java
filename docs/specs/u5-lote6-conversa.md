# U5 (Lote 6) — Conversa do cliente em formato de chat e lista com busca e "não lida" por pessoa

Pedido: `docs/pedidos/2026-11-30-rodada-5/spec-u-ajustes-uiux-rodada-5.md`, itens U16 e U17. Branch `spec-u5-lote6-conversa` (parte de `spec-u5-lote2-estado`, PR #108 ainda aberto: o selo de estado do Lote 2 e o `ia_por_numero` já existem aqui).

## Objetivo
Hoje (`/cliente/conversas/:id`) o cartão "Configurar esta conversa" ocupa a primeira tela, a conversa abre na mensagem mais antiga, "Responder por aqui" fica no fim da página e cada bolha repete "Cliente" ou "Equipe". A lista (`/cliente/conversas`) não tem busca, não mostra o que ainda não foi lido e usa cartões altos. Resultado esperado: a conversa abre como um chat (cabeçalho fixo, mensagens com rolagem própria abrindo na última, campo de resposta fixo embaixo) e a lista ganha busca, marca de "não lida" por pessoa, apelido do número com o filtro "Todos" e uma linha por conversa.

## Decisões
- D1 (dono, 2026-11-30). A marca de "não lida" é **por pessoa** (usuário do cliente), não por conversa: se a Ana abriu, o Bruno ainda vê a marca.
- D2. **Marcar como lida na própria leitura do detalhe** (`GET /api/atendimento/conversas/{id}`), sem rota nova. Motivos: abrir a conversa já é o único gesto que a pessoa faz; o detalhe é relido a cada 10 s com a conversa aberta, então uma mensagem que chega com a tela aberta também fica lida (com uma rota POST o front teria de decidir quando chamar, e a auditoria de escritas gravaria uma linha por abertura). O detalhe da conversa já é a "leitura que deixa rastro" (auditoria do acesso da equipe, spec P); a marca é só um dado da própria pessoa, nunca do contato. A falha ao marcar é registrada e não derruba a leitura. Nenhuma rota nova: o contrato não ganha caminho, só campo.
- D3. **Quem marca:** só o usuário do cliente (`Sessao.usuarioId` preenchido e sem `equipe`). A equipe (inclusive "ver como" e o dono do painel da própria instalação) não tem `usuario_id` no cliente: nunca grava marca e vê `nao_lida: false`. A leitura da equipe jamais marca como lida para o cliente.
- D4. **Definição:** `nao_lida` = existe mensagem do contato (`papel = 'user'`) com `id` maior que `lida_ate_mensagem_id` da pessoa naquela conversa (sem linha = 0). Marcar grava `lida_ate_mensagem_id = max(id)` da conversa, sem nunca recuar (`greatest`). Não é o "sem resposta" do U9 (aquele olha se alguém respondeu; este olha se a pessoa viu).
- D5. **Tabela `conversa_leitura`** (V43): `(tenant_id, conversa_id, usuario_id, lida_ate_mensagem_id, lida_em)`, chave `(tenant_id, conversa_id, usuario_id)`, chaves estrangeiras compostas com `ON DELETE CASCADE` (a conversa e o usuário levam a marca junto, o expurgo do cliente também), índice `(tenant_id, usuario_id)` para o apagar do usuário, RLS ligada e forçada com a política `isolamento_por_cliente`. Só tabela nova: compatível com a imagem anterior (V41/V42), elo `43 -> 42` no `atualizar-java.sh`.
- D6. **Primeira subida:** quem já existe vê como "não lida" toda conversa com mensagem do contato (não há linha de leitura). Aceito: não há dado de cliente em produção e a marca some ao abrir. Sem preenchimento retroativo na migração (a RLS força um `tenant_id` por vez e não há ganho). Registrado em `docs/pendencias.md`.
- D7. **Busca com pontuação no servidor** (vale também para a equipe): se o que foi digitado só tem dígitos e pontuação de telefone (`+ ( ) - . espaço`) e ao menos um dígito, o `jid` também é comparado com os dígitos (`(85) 8466` acha `5585...8466`). Texto com letras segue como hoje (apelido sem acento e `jid` literal). Nada de `LIKE` cru: o termo é escapado.
- D8. **Número da linha:** com o filtro de número em "Todos" a linha mostra o apelido do número (`numero_apelido`, que a API já devolve); com um número escolhido, não repete.
- D9. **Layout de chat sem componente novo de cabeçalho:** a página usa `host: { class: 'conversa-chat' }` e o CSS do casco, `:has(.conversa-chat)`, tira a rolagem do `.cliente-conteudo` e a reserva da Iza no computador (no celular fica a reserva da barra de baixo) e esconde o rodapé "Deu Retorno". A faixa do "ver como" e o topo ficam fora do conteúdo: a altura que sobra é do chat (flex), então ela não estoura. O padrão de rolagem (abre no fim, guarda a posição ao carregar anteriores, só acompanha quem está no fim) é o da conversa da equipe, copiado: o componente da equipe tem coisas demais (abas, pedidos) para extrair sem mexer nela.
- D10. **Rótulo de autor:** `BolhaMensagem` ganha `agruparAutor` (opcional, padrão falso). Ligado, a etiqueta e o nome do autor só aparecem em `inicioDeSequencia` (quando muda quem fala ou o dia); a hora aparece sempre; a IA mostra "IA" sempre. Equipe, Modo sombra e Memória não ligam: comportamento igual. Na conversa do cliente, `Mensagem.autor` recebe o `autor_nome` para duas pessoas da equipe seguidas serem sequências diferentes.
- D11. "O que aconteceu" mora dentro de "Opções da conversa" (recolhido, junto do cartão de configuração): abre com os dois últimos eventos e o botão "Ver tudo (N)".
- D13. **Contato como a pessoa lê:** o nome da conversa e da lista do cliente usa `contatoDoWhatsapp` ("(85) 98466-2609"), o formatador único do Lote 2, em vez de `nomeDoChat`; `shared/telefone.ts` segue na tela da equipe.
- D14. **Cabeçalho do chat:** voltar, nome, selo e as ações numa faixa só no computador; no celular, em duas ("Mais opções" vira só o ícone e "Opções da conversa" mostra "Opções", com o nome completo para o leitor de tela). "Opções da conversa" também guarda "O que aconteceu" (D11).
- D12. **Migração V43 e a V42:** a V42 é do Lote 4 (ainda não mergeada); a V43 não depende do conteúdo dela, só da numeração (o Flyway aceita o salto). O elo `43 -> 42` e a contagem de migrações nos testes de cadeia pressupõem a V42 presente: **o merge é na ordem Lote 4 -> Lote 6**, e quem mergear em segundo resolve os testes de cadeia (maior migração, contagens) e o label do `Dockerfile`. Registrado no PR e nas pendências.

## Escopo
- Back: `V43__conversa_leitura.sql`; `LeituraDaConversa` (em `painel.infra`, usada por `ConsultaDoPainel`: marcar e consultar); `ConversasDoAtendimentoController` (campo `nao_lida` na lista e no detalhe, marca no detalhe, busca com dígitos); contrato (`docs/contrato/openapi-atendimento.json`: descrição de `nao_lida` e da busca) e golden; `Dockerfile` (label 43); `atualizar-java.sh` (elo 43 -> 42).
- Front: `conversa.page.ts/css`, `conversas.page.ts` e `conversas.page.css`, `shell-do-cliente.css`, `bolha-mensagem.ts` (+ `agruparAutor`), `core/api.ts` (`nao_lida`), `atendimento.service.ts` se a busca precisar.
- Entrega: `novidades.md`, `docs/pendencias.md`, capturas de antes e depois.

## Fora do escopo
- Rota de marcar como lida; "marcar como não lida" à mão; contador de não lidas no menu; notificação.
- Mudar a conversa da equipe (`atendimento-conversa.page`), o Modo sombra e a Memória (a bolha deles não muda).
- Preenchimento retroativo da leitura. Paginação nova da lista.
- Lotes 7 em diante (largura, acabamento).

## Arquivos e interfaces
- Novos: `src/main/resources/db/migration/V43__conversa_leitura.sql`, `src/main/java/br/com/confirmia/assistente/atendimento/painel/infra/LeituraDaConversa.java`.
- Alterados: ver Escopo. Resposta da lista e do detalhe ganham `nao_lida: boolean` (sempre presente; `false` para quem não é usuário do cliente).
- Tabela `conversa_leitura` (D5).

## Critérios de aceite
- **CAU5.16.1** Na conversa aberta o cabeçalho (nome ou número formatado, selo de estado, "Eu respondo", "Opções da conversa") fica fixo, as mensagens têm rolagem própria e abrem na última, e o campo de resposta fica fixo embaixo com o aviso "Ao responder, a IA para de responder esta conversa" quando o estado é `ia`.
- **CAU5.16.2** O cartão "Configurar esta conversa" vem recolhido e abre por "Opções da conversa" (que informa `aria-expanded`).
- **CAU5.16.3** Com 40 mensagens, em 1366x768 e em 390x844, a última mensagem e o campo de resposta cabem na tela sem rolar a página (capturas).
- **CAU5.16.4** Ao carregar mensagens anteriores a posição de leitura não pula; uma mensagem nova só rola a lista se a pessoa estava no fim.
- **CAU5.16.5** O rótulo do autor só aparece quando muda quem fala (ou o dia); a IA sempre aparece como "IA"; equipe, Modo sombra e Memória não mudam (`spec20-bolha`).
- **CAU5.16.6** Em "Mais opções", "Apagar os dados do contato" fica separado por uma linha e a confirmação mostra o nome do contato (os dígitos pedidos continuam).
- **CAU5.16.7** "O que aconteceu" abre mostrando os dois últimos eventos, com "Ver tudo" quando há mais.
- **CAU5.17.1** A lista tem busca por nome ou número; "(85) 8466" acha um contato cujo `jid` começa em `5585...8466`, também na lista da equipe; letra no termo não vira busca por dígitos; `%` e `_` não funcionam como curinga.
- **CAU5.17.2** Abrir a conversa (detalhe) marca como lida para aquele usuário; a lista passa a trazer `nao_lida: false` para ele e `true` para outro usuário do mesmo cliente que não abriu.
- **CAU5.17.3** Mensagem nova do contato depois da leitura volta a marcar `nao_lida: true`; mensagem da IA ou da equipe não marca.
- **CAU5.17.4** A leitura da equipe ("ver como" e conta da equipe) não grava marca nem aparece como lida para o cliente; para a equipe `nao_lida` é `false`.
- **CAU5.17.5** A marca de um cliente nunca aparece para outro cliente (RLS e consulta por conversa e usuário).
- **CAU5.17.6** Com o filtro de número em "Todos" cada linha mostra o apelido do número; com um número escolhido, não.
- **CAU5.17.7** A lista é uma linha por conversa (nome, trecho, hora, selo, marca de não lida), sem rolagem horizontal a 390 px; a marca é um ponto, o nome em negrito e o texto "Não lida" para o leitor de tela (nunca só a cor), nos três temas.
- **CAU5.17.8** A migração V43 cria a tabela vazia sobre a V41 sem mexer no que existe, com RLS forçada, chave única, cascata ao apagar conversa ou usuário e isolamento por cliente; a volta para a imagem anterior é o elo `43 -> 42`.

## Testes exigidos
- CAU5.17.1 → integração: busca com pontuação (`(85) 8466`, `+55 85`), letra no termo, curinga escapado, equipe e cliente.
- CAU5.17.2, 17.3, 17.4, 17.5 → integração: dois usuários do mesmo cliente, mensagem do contato depois da leitura, equipe em "ver como", outro cliente.
- CAU5.17.8 → `MigracaoDaV43Test` (ida sobre a V41, RLS, cascata, unicidade) e o teste de cadeia (volta).
- Contrato e golden: `ContratoDasRotasAtendimentoTest`, `GoldenAtendimentoTest` (`nao_lida` na lista e no detalhe).
- CAU5.16.x e 17.6/17.7 → specs Angular: layout de chat (rolagem própria, cabeçalho, opções recolhidas), agrupamento de autor, "O que aconteceu", confirmação com o nome, busca, linha densa, marca de não lida, apelido do número. Afetados: `spec-conversa-cliente`, `spec-g3`, `spec-w3`, `spec-q3-celular`, `spec20-bolha`.

## Verificação ponta a ponta
- `./mvnw.cmd -q -B test -Dtest=...` dos pacotes afetados; `npx ng build`; specs do front afetados.
- Capturas em `C:/Temp/wtr5l6-shots` (antes e depois; temas claro e escuro; 1366x768 e 390x844; conversa com 40 mensagens e a lista).
- Depois do deploy: abrir uma conversa com a conta do cliente e ver a marca sumir só dela; abrir pelo "ver como" e ver que ela segue marcada para o cliente.
