# Vistoria Lote 4 (X14 a X16) — Números e telas da equipe

Origem: pedido `docs/pedidos/2026-12-07-vistoria/spec-x-correcoes-vistoria.md`, Lote 4 (regra do lote: uma consulta por indicador e a definição escrita em
"Como os números são contados"; no PR, a causa de cada diferença). Decisões do dono de 08/12: "siga suas recomendações".
Branch `spec-x-lote4-numeros`. **Migração V53** (só duas colunas anuláveis em `equipe.plano`, tabela que já existe; V52 é do Lote 3, que entra antes).
**Contrato:** `GET /api/status` ganha `numeros.desativados`; `GET /api/equipe/planos` e `PATCH /api/equipe/planos/{codigo}` ganham `anual_no_cartao`
(`docs/contrato/openapi-atendimento.json` atualizado junto).

## Objetivo
A Visão geral da equipe passa a dizer o que cada número mede (e por que dois números parecidos podem diferir), com vocabulário da equipe, formato certo de
tempo e de comparação, cor que segue "bom ou ruim" e gráfico legível; o vocabulário que ficou para trás da #54 sai; Clientes, ficha, Planos e preços,
Atualizações, Logs e Ajustes padrão ganham os acertos do X16.

## O que se mediu (causas)
Lidas no código (sem acesso ao banco de produção, que esta entrega não toca).
- **X14, "Conversas atendidas 18" x barras que somam 40.** O cartão é `volume.conversas_atendidas` (`CalculoDosIndicadores.totais`): o conjunto das conversas
  com ao menos uma mensagem do cliente no período, cada conversa **uma vez**. As barras são `por_dia[].conversas` (`porDia`): o conjunto de cada dia, então uma
  conversa em que o cliente escreveu em 3 dias entra nos 3. A soma dos dias passa do cartão sempre que uma conversa atravessa dias (40 contra 18 quer dizer
  que, em média, cada conversa teve mensagem em mais de 2 dias do período). Não é erro de conta: o gráfico conta outra coisa e o título não dizia.
- **X14, "Primeira resposta (mediana)" 5 min / +34% às 11h52 e 3 min / igual às 15h30.** Mesma função para o período e para o anterior
  (`CalculoDosIndicadores.Calculo`, `Estatistica.tempos`), sem cache. A mediana é sobre **rodadas respondidas até agora** (uma conversa tem várias rodadas;
  rodada sem resposta fica de fora até ser respondida), e o período "7 dias" inclui **hoje**. O número muda ao longo do dia por três motivos: (1) rodadas novas
  de hoje, quase todas respondidas em segundos pela IA, entram na amostra e puxam a mediana para baixo; (2) uma resposta tardia a uma rodada antiga, da equipe,
  passa a contar (com o tempo longo) e puxa para cima, no período e no anterior (a resposta vale até 30 dias depois do fim do período); (3) na virada do dia a
  janela de 7 dias e a anterior andam um dia. O "+34%" contra "igual" é a mesma comparação com o anterior mexendo junto. Não há segunda conta nem cache
  divergente; o que faltava era a amostra à vista. A tela passa a mostrar "de N respostas" no cartão e a definição entra em "Como os números são contados".
- **X14, "Sem resposta agora" 13 no cartão e 6 na tabela.** São dois indicadores com nomes parecidos. O cartão é `SemRespostaAgora.listar`: **conversas**, agora,
  de qualquer data, em que a última mensagem é do cliente há mais de 15 min **ou** a conversa foi passada para a equipe e ninguém escreveu. A coluna "Sem
  resposta" da tabela "Por colaborador" é `por_numero[].sem_resposta` (`celula.semResposta`): **rodadas** do período que continuam sem resposta, por número,
  sem a espera de 15 min, sem as transferências e sem o que aconteceu antes do período. O cabeçalho dizia só "Sem resposta".
- **X14, "1 de 1 números conectados" com dois cadastrados.** O topo vem de `GET /api/status` (`RepositorioDoStatus.numeros`), que conta `FROM numero WHERE ativo`:
  o desativado fica fora dos dois lados ("1 de 1") e nada avisa que ele existe. O bloco "Saúde do sistema" usa a mesma regra (lista só os ativos).
- **X14, demais itens.** `delta()` monta "Igual a os 7 dias anteriores" juntando "Igual a" com `periodoAnterior()` ("os 7 dias anteriores"); `tempoLegivel`
  só chega a "h min"; `tendenciaComCor` é fixo por cartão (os tempos ficam sem cor sempre, as taxas pintam alta de verde e baixa de vermelho, inclusive "menos
  conversas"); a série "Pela equipe" usa `--otz-color-chart-2`, que no tema Verde da equipe é `red-400` (a cor de erro do sistema), e o eixo do gráfico só
  tem o primeiro e o último dia; a coluna "Quem responde agora" mostra a frase do servidor ("Não: modo acompanhado…") sob um título que pergunta "quem"; os
  cartões "Falhas do sistema da empresa" e "Tempo do sistema da empresa" medem o pedido de resposta à IA (`saude.falhas`, `saude.duracao_ms`).
- **X15.** "Colaborador" está em `indicadores.page.ts` (coluna, título da seção, linha de motivos, texto vazio) e em `serie-diaria.ts` (legenda, tabela, texto da
  barra); "Ouvido" em `numeros/numeros.page.ts` (a lista de operação, que também mostra o `atend-…` da instância sob o nome); o limite diário em US$ e
  "Limites: 0 a —" vêm de `equipe/configuracoes-da-ia.page.ts` (rótulo do servidor e `c.minimo ?? '—'`); "cliente(s)", "número(s)", "aprovado(s)" estão em
  `configuracoes-da-ia.page.ts` e `fila-de-cadastros.page.ts`.
- **X16, "Ver como" da demonstração.** A conta de demonstração é o cliente da instalação (id 1). `PainelDoCliente.painel` devolve `modo = "operacao"` para ele
  (`modoCliente()` é falso quando `daInstalacao()`), então a aba aberta pelo acesso cai no painel da equipe, sem a faixa do "Ver como"; e cada acesso aberto
  fica guardado por aba, de modo que abrir esse acesso troca o que a equipe tinha aberto em outro cliente.
- **X16, nome diferente na lista e na ficha.** A lista mostra `cliente.nome`; o título da ficha mostra `cadastro.clinica` (a resposta do formulário) antes de
  `cliente.nome`. Os dois nascem iguais na aprovação e divergem quando o cadastro é editado depois (conta de teste: "Cliente Teste" x "Teste123").
- **X16, Logs.** A tela já pagina (`proximo` + "Carregar mais") e já abre a mensagem inteira num bloco; o que a vistoria não achou: só o texto da mensagem é
  clicável (hora, nível e origem não respondem), não há seta que diga que abre, e nada diz que há mais registros além dos 200 primeiros nem que acabaram.
- **X16, Ajustes padrão.** A lista de modelos é toda a da Models API (`ConfiguracoesDaIa.modelosAceitos`), inclusive modelos que a equipe nunca usou.
- **X16, anual.** `equipe.preco_do_plano` guarda uma versão por periodicidade (`mensal`, `anual`): só existe o valor à vista do anual.

## Decisões
Onde o pedido deu alternativa, decidi pela recomendação (registrado também em `docs/pendencias.md`).
- **DXL4.1 [recomendação] — As barras mudam de título, a soma não precisa bater.** "Conversas com mensagem por dia", com a nota "Uma conversa em que o cliente
  escreveu em mais de um dia aparece em cada dia; por isso a soma dos dias passa do total do período." A coluna da tabela vira "Conversas no dia". O cartão
  continua contando cada conversa uma vez. (A alternativa, contar cada conversa só no primeiro dia, esconderia a atividade dos dias seguintes.)
- **DXL4.2 [recomendação] — Mediana explicada, não recalculada.** O cálculo não muda. O cartão "Primeira resposta (mediana)" mostra "de N respostas" (as
  `amostras` que a API já manda) e, logo abaixo, um texto curto **visível** ("Só as respostas já dadas até agora: o número muda ao longo do dia."), que
  também vale no toque e a 390 px, onde `title` não aparece (o `title` do "de N respostas" fica como complemento). A Ajuda "Como os números são contados"
  não é tocada (restrição do dono). Sem `amostras` na resposta, "de — respostas", nunca "NaN".
- **DXL4.3 [recomendação] — Dois números, dois nomes.** A coluna da tabela vira "Sem resposta no período" (com `title` explicando "rodadas do período ainda sem
  resposta") e o cartão "Sem resposta agora" diz na própria tela "Conversas ao vivo, fora do período escolhido". O catálogo da Ajuda
  (`shared/ajuda/textos.ts`) não é tocado (restrição do dono: não mexer em Ajuda). Nenhuma das duas contas muda.
- **DXL4.4 [recomendação] — O topo diz o desativado.** `GET /api/status` ganha `numeros.desativados` (os cadastrados com `ativo = false`). O topo mostra
  "1 conectado · 1 desativado" (e, havendo ativo fora do ar, "1 conectado · 1 desconectado · 1 desativado"); sem desativado, "3 conectados" ou
  "1 conectado · 1 desconectado" (nunca "X de Y"); sem ativo, "Nenhum número ativo" mais o desativado. O número desativado continua no filtro e na tabela "Por número" (é histórico); a conta do topo e a da Saúde deixam de omiti-lo em silêncio.
- **DXL4.5** "Igual aos 7 dias anteriores" / "Igual ao dia anterior" (contração certa de "a" + "os"/"o").
- **DXL4.6** Tempo acima de 48 h em dias inteiros ("12 dias"), nunca "311 h 51 min". Vale para todo `tempoLegivel` (Visão geral, espera da lista).
- **DXL4.7 [recomendação] — Cor da variação.** Quem decide é o sentido do indicador: tempos (primeira resposta, espera): menor = bom (verde), maior = ruim
  (alerta); "Resolvidas pela IA": maior = bom, menor = ruim; "Conversas atendidas": neutro nos dois sentidos (volume não é bom nem ruim). A seta e o texto
  "Maior"/"Menor" continuam (a cor nunca vai sozinha).
- **DXL4.8 [recomendação] — Gráfico.** "Pela equipe" usa `--otz-color-feedback-info-border` e "Sem resposta" `--otz-color-feedback-error-border`, a
  única série que é problema. O eixo ganha um rótulo por dia: "dd/mm" até 10 dias e só quando cabe (a largura de cada dia, medida na tela, de pelo menos 46 px), senão só "dd"; "dd" de 11 a 14 e, acima de 14, o primeiro e o último como hoje.
  As cores seguem o significado em todos os temas, não a posição na paleta (`chart-2` é azul num tema e vermelha em outro): "Pela equipe" usa a cor de
  informação do tema (azul) e "Sem resposta" a cor de erro do tema.
- **DXL4.9 [recomendação] — "Quem responde agora" vira "A IA responde agora?"** (a pergunta da U4, que a frase do servidor responde). A frase não é
  reescrita aqui: é a de `RespostaDaIa`, que o Lote 3 (X10) já troca para "Não: a IA sugere, a equipe acompanha". "Falhas do sistema da empresa" vira
  "Pedidos à IA com falha" e "Tempo do sistema da empresa" vira "Tempo da IA para responder".
- **DXL4.10 — X15, vocabulário.** Visão geral: "Colaborador (número)" → "Número", "Por colaborador" → "Por número", "Pelo colaborador" → "Pela equipe",
  "passou para um colaborador" → "passou para a equipe", "sem resposta do colaborador" → "sem resposta da equipe"; o rótulo "o colaborador assumiu
  escrevendo" do servidor → "a equipe assumiu escrevendo". Números (operação): "Ouvido" → "Recebendo mensagens" com Sim/Não. **O `atend-…` sai da lista de
  Números** (o pedido o trata como resto da #54) e fica na aba Conexão do número, que já o mostra na operação da equipe (a U15 o mantinha na lista; vale o
  pedido, mais novo). Ajustes padrão: limite diário em R$ pela cotação da ficha (o campo converte de volta para dólar ao salvar; a API segue em dólar) e
  "Limites" legíveis ("Mínimo: R$ 0,00", "Entre 2 e 120", nunca "0 a —"). Plural certo com `plural()` em "cliente(s)", "número(s)", "aprovado(s)" e nos
  "(ns)"/"(s)" que a equipe lê em conversa e IA avançada.
- **DXL4.11 — X16, demonstração.** O id 1 não recebe "Dados incompletos" nem "Sem assinatura" (lista, cartão, ficha e cobrança); a ficha diz "Conta de
  demonstração: sem cobrança". O botão "Ver como" da lista e da ficha vira o link "Abrir demonstração" (para a Visão geral da própria equipe, na mesma aba),
  que não abre acesso e não mexe nos acessos abertos; a alternativa de abrir o painel do cliente da demonstração exigiria mudar o `modo` do painel da
  instalação (fora do escopo).
- **DXL4.12 [recomendação] — Título da ficha.** O título é o mesmo nome da lista (`cliente.nome`); quando a resposta do formulário é diferente, uma linha
  "Nome no formulário de cadastro: X" fica sob o título. O responsável continua embaixo.
- **DXL4.13** "Custo de IA (0%)" vira "Custo de IA (0% do limite)"; o filtro Situação mostra "Ativo", "Pendente", "Suspenso", "Encerrado".
- **DXL4.14 — Planos e preços.** O exemplo vira texto de ajuda ("Exemplo: 97,00"), nunca valor dentro do campo; "Desligar o plano" já está separado, no fim do
  cartão, com confirmação e motivo (U27): fica e ganha teste. O anual no cartão: duas colunas em `equipe.plano` (`anual_parcelas`, `anual_parcela_centavos`),
  gravadas pelo mesmo PATCH do preço do número adicional, com motivo e auditoria; a tela mostra "Anual: à vista R$ 2.673,00 · 12x de R$ 237,00 no cartão
  (R$ 2.844,00)". Só o cadastro: nada é cobrado (a parcela entra com o Asaas).
- **DXL4.15 — Atualizações.** As entradas "Para: clientes" (e "clientes e equipe") não podem ter "Ver como", "ficha do cliente", "sombra", "servidor" nem outros
  nomes técnicos; as publicadas são reescritas e um teste lê o arquivo e recusa os termos. A entrada deste lote segue a regra.
- **DXL4.16 — Logs.** A linha inteira abre e fecha (hora, nível, origem e mensagem), com seta; abaixo da lista, "Mostrando N registros" e "Carregar mais"
  enquanto houver mais, ou "Não há mais registros no período." no fim.
- **DXL4.17 [recomendação] — Modelos de Ajustes padrão.** A lista mostra os que a equipe usa: os de `MODELOS_RESERVA` que o atendimento aceita (Sonnet 5, Opus 5 e
  Haiku 4.5), mais o que está publicado como padrão, para nunca esconder o valor em vigor. A validação do que se publica não muda (aceita qualquer modelo
  válido da Models API).

## Escopo
- Backend: `numeros.desativados` em `GET /api/status`; V53 e `anual_no_cartao` em Planos; rótulo do servidor; lista de modelos de Ajustes padrão.
- Front: Visão geral (cartões, gráfico, tabelas, formato), topo (`shell.ts`), Números (operação), Ajustes padrão, fila de cadastros, Clientes e ficha,
  Planos e preços, Logs. Nenhum texto do catálogo da Ajuda muda.
- `docs/contrato/openapi-atendimento.json`; `src/main/resources/novidades.md`; entrada em `docs/pendencias.md`.

## Fora do escopo
- Tela Ajuda; textos de cartão, cobrança e plano anual da página de venda e dos Termos; cobrança parcelada e Asaas; Lote 3 (a frase do estado da IA, o
  modo acompanhado, a regra de "passagem"); o `modo` do painel da instalação; a conta nova do cálculo da mediana.

## Arquivos e interfaces
- `src/main/resources/db/migration/V53__plano_anual_no_cartao.sql`: `ALTER TABLE equipe.plano ADD COLUMN anual_parcelas smallint CHECK (anual_parcelas IS
  NULL OR anual_parcelas BETWEEN 2 AND 24), ADD COLUMN anual_parcela_centavos bigint CHECK (anual_parcela_centavos IS NULL OR anual_parcela_centavos > 0)` e um
  CHECK de que as duas vêm juntas. `Dockerfile` (rótulo 53) e `deploy/vps/atualizar-java.sh` (`53) echo 52`).
- Backend: `painel/infra/RepositorioDoStatus.java` e `painel/StatusController.java` (`desativados`); `base/equipe/cobranca/PrecosDosPlanos.java`,
  `equipe/ModelosDaCobranca.java` (+ o controller dos planos) para `anual_no_cartao`; `atendimento/ContagemDeTransferencias.java` (um rótulo);
  `atendimento/camadas/ConfiguracoesDaIa.java` (lista de modelos).
- Interfaces: `GET /api/status` → `numeros: {conectados, ativos, desativados}`. `GET /api/equipe/planos` → por plano `anual_no_cartao: {parcelas,
  parcela_centavos, total_centavos} | null`. `PATCH /api/equipe/planos/{codigo}` aceita `anual_no_cartao: {parcelas, parcela_centavos} | null` (nulo apaga),
  sempre com `motivo`.
- Front: `atendimento/indicadores/{indicadores.page,serie-diaria,formato}.ts` e `serie-diaria.css`, `layout/shell.ts`, `numeros/numeros.page.ts`,
  `equipe/{configuracoes-da-ia.page,fila-de-cadastros.page,clientes.page,ficha-cliente.page,planos.page,cobranca-do-cliente.page,dados-cadastrais-da-equipe}.ts`,
  `core/nome-do-cliente.ts`, `logs/logs.page.ts`, `core/api.ts`, `equipe/cobranca.service.ts`.

## Critérios de aceite
- **CAX14.1** O gráfico se chama "Conversas com mensagem por dia", traz a nota de que a soma dos dias passa do total e a tabela diz "Conversas no dia"; o
  cartão "Conversas atendidas" segue contando cada conversa uma vez (uma conversa com mensagens em 3 dias: cartão 1, barras 1+1+1).
- **CAX14.2** O cartão "Primeira resposta (mediana)" mostra "de N respostas" (N = `amostras`) e um texto curto visível (também no toque e a 390 px) dizendo que a
  mediana é das respostas já dadas até agora e muda ao longo do dia; sem `amostras`, "de — respostas". A Ajuda não é tocada.
- **CAX14.3** A coluna da tabela diz "Sem resposta no período" e o cartão "Sem resposta agora" diz na tela "Conversas ao vivo, fora do período escolhido".
- **CAX14.4** Com dois números cadastrados e um desativado, `GET /api/status` traz `ativos: 1, conectados: 1, desativados: 1` e o topo diz "1 conectado · 1
  desativado" (sem "1 de 1"); sem desativado, "N conectados" / "1 conectado · 1 desconectado"; sem ativo, "Nenhum número ativo".
- **CAX14.5** "Igual aos 7 dias anteriores", "Igual ao dia anterior"; nunca "Igual a os".
- **CAX14.6** 311 h 51 min aparece como "12 dias"; abaixo de 48 h continua "h min" (47 h 59 min).
- **CAX14.7** Primeira resposta mais lenta que o período anterior: seta com cor de alerta; mais rápida: cor de bom; "Conversas atendidas" menores: sem cor;
  "Resolvidas pela IA" menor: alerta, maior: bom.
- **CAX14.8** A série "Pela equipe" não usa a cor de erro e "Sem resposta" usa, em todos os temas (a cor segue o significado, não a posição na paleta); o eixo
  tem um rótulo por dia até 14 dias, sem sobreposição a 390 px ("dd" quando "dd/mm" não cabe e de 11 a 14 dias).
- **CAX14.9** A coluna é "A IA responde agora?"; os cartões da saúde são "Pedidos à IA com falha" e "Tempo da IA para responder".
- **CAX15.1** A Visão geral não contém "olaborador" em nenhum texto visível (legenda, tabela, títulos, linha de motivos, estado vazio, texto da barra) nem o
  servidor devolve "o colaborador assumiu escrevendo".
- **CAX15.2** A lista de Números diz "Recebendo mensagens" com Sim/Não e não mostra `atend-…`; a aba Conexão do número, na operação da equipe, mostra.
- **CAX15.3** Ajustes padrão mostra o limite diário em R$ (valor e "Padrão de fábrica"), grava em dólar e nunca escreve "US$"; "Limites" nunca tem "—" nem
  "0 a"; o "Padrão de fábrica" do modelo mostra o nome, não o id. Os campos numéricos são validados na tela antes de publicar (inválido, negativo, vazio, fora da
  faixa: mensagem no campo e nada vai à API); "1.100,00" vale como em Planos; o servidor recusa com 422 o limite acima do máximo (US$ 10.000).
- **CAX15.4** "1 cliente, 1 número", "2 clientes, 3 números", "0 aprovados", "1 aprovado" (e os do conversa e IA avançada) pela tabela da U15.
- **CAX16.1** A conta 1 não mostra "Dados incompletos" nem "Sem assinatura" na lista, no cartão e na ficha; outra conta com os mesmos dados mostra.
- **CAX16.2** Lista e ficha mostram o mesmo título; com a resposta do formulário diferente, a ficha traz a linha "Nome no formulário de cadastro".
- **CAX16.3** Na demonstração o botão é "Abrir demonstração", um link para a Visão geral da equipe que não chama a rota de acesso nem muda o acesso aberto
  em outro cliente; nos demais clientes o "Ver como" segue igual.
- **CAX16.4** "Custo de IA (0% do limite)" na lista, no cartão e na ficha.
- **CAX16.5** O filtro Situação tem "Todas, Ativo, Pendente, Suspenso, Encerrado" (o valor enviado ao servidor continua em minúsculas).
- **CAX16.6** Planos e preços: o exemplo ("Exemplo: 97,00") está num texto de ajuda embaixo do campo, também nos campos do anual e do preço novo, e o campo vem vazio e sem placeholder; "Desligar o plano" fica fora das ações de preço
  e só age depois da confirmação com motivo.
- **CAX16.7** O plano anual guarda as duas formas: com `anual_no_cartao` = 12 x R$ 237,00, a tela mostra "Anual: à vista R$ 2.673,00 · 12x de R$ 237,00 no
  cartão (R$ 2.844,00)"; o PATCH sem motivo dá 422, com nulo apaga, com parcelas fora de 2 a 24 ou parcela acima de R$ 100.000,00 dá 422 (o total nunca estoura); cada mudança do anual
  deixa uma linha na auditoria (`painel_auditoria`, rota `/api/equipe/planos/{codigo}#anual_no_cartao`) com o motivo, quem mudou e o valor de antes e de depois; a V53 só acrescenta colunas anuláveis.
- **CAX16.8** Nenhuma entrada "Para: clientes" do `novidades.md` contém "Ver como", "ficha do cliente", "sombra", "servidor" nem outro termo da lista do teste;
  a entrada deste lote existe.
- **CAX16.9** Logs: a linha abre ao clicar em qualquer célula; com `proximo`, "Carregar mais" traz a página seguinte e o rodapé diz "Mostrando N registros";
  sem `proximo`, "Não há mais registros no período."; a mensagem inteira aparece no detalhe.
- **CAX16.10** A lista de modelos de Ajustes padrão traz só Sonnet 5, Opus 5, Haiku 4.5 e o modelo em vigor; publicar um modelo válido fora da lista segue aceito.
- **CAX16.11** `ContratoDasRotas*Test` e os testes de contrato verdes com o OpenAPI atualizado; a subida com a V53 passa na conferência do isolamento.

## Testes exigidos
- Java: `StatusDoPainelAtendimentoTest` (desativados), `PrecosDosPlanosTest` (`anual_no_cartao`: gravar, apagar, validar, motivo), teste da V53 (colunas,
  CHECKs, tabela sem RLS nova), `ContagemDeTransferencias` (rótulo), `ConfiguracoesDaIaTest` (lista de modelos e publicação), `NovidadesDoSistemaTest`
  (termos proibidos nas entradas "Para: clientes"), testes de contrato.
- Vitest: `formato` (tempo em dias, "Igual aos", cor/sentido), Visão geral (rótulos, amostras, coluna, cores, sem "olaborador"), `serie-diaria` (título, nota,
  eixo, cores), `shell` (topo dos números), Números (Recebendo mensagens, sem instância), Ajustes padrão (R$, limites, modelos), fila (plural), Clientes e
  ficha (demonstração, nome, "do limite", situação), Planos (placeholder, anual, desligar), Logs (linha clicável, mais, fim).
- e2e (Playwright, API simulada): CAX14.1, CAX14.4, CAX14.7, CAX16.3 e CAX16.7 com capturas claro/escuro/Verde, 1920x889 e 390x844 (se o ambiente permitir).

## Verificação ponta a ponta
1. Testes dos módulos tocados, `ng test`, `ng build`, `spotless:apply`, o check de avisos (`novos: 0`); `pronto` verde. Subida local com PostgreSQL de teste e a V53.
2. No PR: a causa de cada diferença do X14 (seção "O que se mediu"), a matriz CA -> teste e as capturas.
3. Depois do deploy: a Visão geral de uma conta com conversas em vários dias mostra o gráfico com o novo título e o cartão por conversa; o topo de uma conta
   com um número desativado diz "N conectado · 1 desativado"; em Planos e preços o plano anual mostra as duas formas.
