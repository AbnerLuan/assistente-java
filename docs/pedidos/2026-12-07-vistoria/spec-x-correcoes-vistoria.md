# Spec X — Correções da vistoria de 06 e 07/12/2026 (conversa, ativação, números, página de venda)

Escrita em 07/12/2026 a partir da vistoria de 06/12 (painel da equipe, painel do cliente pelo "Ver como", cadastro e página de venda) e da análise da tela de conversa feita em 07/12. Revisada no mesmo dia com as respostas do Abner (decisões 5 a 7).
Cópia para consulta no projeto do claude.ai: `claude/spec-x-correcoes-vistoria-2026-12-07.md`. Relatório da vistoria: `claude/vistoria-app-e-site-2026-12-06.md`.

## Como ler esta spec

- Cada item diz **o que se vê hoje**, **como deve ficar** e **como conferir**. As telas foram vistas pelo navegador, não pelo código: ache a causa antes de corrigir e diga qual era no PR. A única causa já medida é a do X1.
- Vistoria em 1920×889, tema claro e escuro no painel do cliente, tema Verde no da equipe. Toda correção de layout vale para os três temas e para 390 px.
- Um PR por lote, na ordem do fim do documento. Cada PR escreve a sua entrada em Atualizações.
- "Levantar e responder" quer dizer: sem código, entregar a resposta e esperar o Abner.

## Decisões do Abner (07/12) que esta spec segue

1. A conta "Juliana Rodrigues / Plena Saúde" é teste. Não há item de segmento de saúde; entra só a limpeza (X20).
2. Sem CNPJ e sem Asaas, o texto de cartão e cobrança da página de venda **fica como está** e **não se anuncia** até o Asaas entrar (lista em "Antes de anunciar").
3. Estão ligados para cliente novo: retomada em 1, 3 e 7 dias, modo acompanhado e relatório do mês. **Google Agenda não está**: sai da página de venda (X17).
4. Ativação: **a equipe configura e o cliente acompanha**. O painel deixa de pedir cinco passos ao cliente (X5).
5. Plano anual: vale o que a página de venda diz (12x de R$ 237 no cartão, ou R$ 2.673 à vista). Quem muda são os Termos, na versão 3, e a tela Planos e preços (X16).
6. O backup diário com restauração já existe. O texto da Política de privacidade sobre cópias de segurança **não muda**.
7. "Gente de verdade" na página de venda é a equipe que atende, não cliente. Depoimento e caso de cliente ficam para quando houver um real; não entra seção de depoimento agora.

## Fora desta spec

- Tela Ajuda do cliente (textos de exemplo e vídeos): continua com o Abner, como na spec U.
- Cobrança no Asaas, cartão no cadastro, nota fiscal automática, Termos versão 3: dependem do CNPJ.
- Integração com Google Agenda.
- Backup e texto de cópias de segurança da Política de privacidade (decisão 6).
- Depoimentos e casos de cliente na página de venda (decisão 7).

---

## Lote 1 — Rolagem da conversa e subida segura

### X1. Conversa aberta: duas rolagens brigando
**Hoje** (`/admin/cliente/conversas/:id`, medido na conversa 41, 1920×889):
- `main.cliente-conteudo` tem 760 px visíveis e **9.016 px de altura de rolagem**; `.conversa-chat__rolagem` tem 590 px visíveis e 9.830 de rolagem. Era para só a lista de mensagens rolar.
- Quando a lista chega ao fim (ou ao topo), a roda do mouse passa para o `main`, que sobe a tela inteira: o cabeçalho da conversa some, o campo "Responder por aqui" para no meio e sobra uma área vazia embaixo. Aparecem duas barras de rolagem lado a lado.
- **Causa medida:** dentro das mensagens há 32 `span.otz-sr-only` (`position: absolute`). `.conversa-chat__rolagem` é `position: static`, então o bloco de referência deles é o `main` (`position: relative`). Eles não são recortados pela lista e somam na altura de rolagem do `main`. Com `position: relative` aplicado na lista pelo console, o `main` volta a 760 e o problema some.
- `.otz-sr-only` está incompleta: tem 1 px e `overflow: hidden`, mas `clip: auto`.

**Deve ficar:**
- `.conversa-chat__rolagem` com `position: relative` e `overscroll-behavior: contain`.
- Na rota da conversa, o `main` não rola (`overflow: hidden`), com `min-height: 0` na cadeia flex até a lista. Em 390 px, a mesma regra: só as mensagens rolam, cabeçalho e campo de resposta ficam fixos, e o teclado virtual não empurra o campo para fora.
- `.otz-sr-only` com a definição completa (`clip-path: inset(50%)`, `clip: rect(0 0 0 0)`, `white-space: nowrap`, `margin: -1px`, `border: 0`, `padding: 0`).
- "Ver mensagens anteriores" mantém a posição de leitura ao carregar (não pula para o topo nem para o fim).

**Conferir:**
- Teste de ponta a ponta numa conversa com 40 mensagens ou mais: `main.scrollHeight === main.clientHeight`; rolar a lista até o fim e continuar girando a roda não move cabeçalho nem campo de resposta.
- Em 1920×889, 1366×768 e 390×844, nos três temas.

### X2. Varredura: nenhuma página rola além do conteúdo
**Hoje:** a spec U23 já registrava "Visão geral rola além do fim". A causa provável é a mesma do X1 (`otz-sr-only` dentro de área com rolagem sem `position: relative`). No painel do cliente, o menu lateral também rola 13 px sem necessidade em 889 px de altura (773 contra 760).
**Deve ficar:** toda área com `overflow: auto` que contém `otz-sr-only` é `position: relative`, ou a regra entra no componente base de área rolável. O menu lateral cabe sem rolar em 889 px.
**Conferir:** teste automatizado que abre cada rota dos dois painéis com dados de exemplo e falha se algum elemento rolável tiver altura de rolagem maior que a soma real dos filhos visíveis. Listar no PR as rotas que estavam erradas.

### X3. Tabela sem RLS não chega à produção
**Hoje:** em 06/12 o app reiniciou às 11h54 e falhou 30 vezes ao subir, até 12h03, com "O isolamento por cliente está desligado no banco: tabela(s) sem RLS ligada e forçada". A trava funcionou; o defeito é a migração ter chegado à produção.
**Deve ficar:**
- O pipeline roda as migrações num banco vazio e executa a mesma verificação da subida. Falhou, o PR não entra.
- O deploy sobe a versão nova ao lado da antiga e só troca depois de `/api/status` responder; se não responder, mantém a antiga e avisa.
- O serviço não reinicia em laço sem limite: depois de N falhas, para e avisa.
- **Levantar e responder:** os reinícios derrubam as conexões do WhatsApp? Em 06/12 houve reconexões às 15h20 e 15h27 e o painel mostrou "Conectado desde 06/12 15:27".

**Conferir:** PR de teste com uma tabela sem RLS é barrado no pipeline; deploy com versão que não sobe deixa o app no ar.

### X4. Página de manutenção e monitor
**Hoje:** durante a queda, os botões da página de venda davam em erro do navegador; ninguém foi avisado.
**Deve ficar:** o proxy serve uma página estática na marca ("Voltamos em instantes", com o WhatsApp de suporte) quando o app não responde; um monitor externo consulta `/api/status` a cada minuto e avisa o Abner no WhatsApp ao cair e ao voltar.
**Conferir:** parar o serviço em horário combinado: a página aparece em `/admin/cadastro` e o aviso chega em até 2 minutos.

---

## Lote 2 — Primeiro acesso do cliente (a equipe configura, o cliente acompanha)

### X5. Início durante a ativação
**Hoje:** "Faltam 5 passos para a IA começar a atender", com passos para o cliente. "Contar agora", "Revisar" e "Resolver" levam a Configurar a IA, que só mostra "Falta conectar o WhatsApp". Os passos 2 e 3 dizem quase o mesmo e o 4 não tem descrição.
**Deve ficar:** enquanto a ativação não terminou, o Início mostra "Estamos configurando o seu atendimento", com o andamento em etapas que são **da equipe**, cada uma com estado (feito, em andamento, falta):
1. Cadastro aprovado.
2. Serviços, preços e horários conferidos pela equipe.
3. Conversa de ativação (data marcada ou "vamos te chamar no WhatsApp para marcar").
4. WhatsApp conectado (é o único momento em que o cliente age: lê o código na conversa de ativação).
5. Primeira semana em modo acompanhado: a IA sugere e você aprova.
6. IA respondendo.

Sem botões que levem a telas bloqueadas. Um botão só: "Falar com a gente". A equipe marca as etapas pela ficha do cliente (o cartão "Próximo passo da equipe" passa a refletir a mesma lista).
**Conferir:** conta nova aprovada, sem WhatsApp: o Início não tem nenhum link para tela bloqueada; ao marcar uma etapa na ficha, o Início do cliente muda.

### X6. Telas do cliente antes de conectar
**Hoje:** Configurar a IA, Conversas e Indicadores mostram "Conectar WhatsApp" como ação do cliente; Indicadores mostra um painel inteiro de zeros.
**Deve ficar:** antes da conexão, essas telas mostram um estado vazio único ("Aparece aqui depois que o seu WhatsApp for conectado na conversa de ativação"). Configurar a IA mostra, só para leitura, o que a equipe já preencheu. Meu WhatsApp mantém o passo a passo do código, com a frase "A gente faz isso junto com você na conversa de ativação".
**Conferir:** conta sem WhatsApp, as quatro telas.

### X7. Plano e pagamento diz em que pé está o teste
**Hoje:** só "0 de 3.000 respostas" e "Faltam dados para a sua nota fiscal". Não mostra plano, preço, dia do teste nem cobrança.
**Deve ficar:** bloco "Seu teste": "Dia 8 de 30 · termina em dd/mm", nome do plano e valor mensal vigente. Enquanto não houver assinatura criada: "A cobrança ainda não foi ativada. A gente fala com você antes do fim do teste." Nada de data de cobrança inventada. O aviso da nota fiscal ganha o caminho para completar os dados (X8).
**Conferir:** conta em teste sem assinatura e conta com assinatura (sandbox).

### X8. Minha conta: o cliente completa os próprios dados
**Hoje:** "Faltam: papel, telefone de contato" e "Faltam: CEP, rua, número, bairro, UF", com a frase "A equipe edita estes dados pela ficha do cliente" repetida duas vezes por quadro. O cliente não tem como preencher.
**Deve ficar:** botão "Completar" nos quadros Responsável e Dados de cobrança, com o cliente editando os próprios dados (histórico de versões como já existe). Tirar "ficha do cliente" do texto do cliente. CPF e CNPJ validados pelo dígito verificador, no cadastro e aqui (hoje passou 999.999.999-99); CEP preenche rua, bairro, cidade e UF.
**Conferir:** logado como cliente (não pelo "Ver como"), completar os dados; o selo "Dados incompletos" some da lista da equipe.

### X9. Cadastro e documentos
- A tela de cadastro diz "A gente libera o acesso e você conecta o WhatsApp". Passa a "A gente configura e conecta o WhatsApp junto com você".
- Quem já está logado e abre `/admin/cadastro` vai para o próprio painel.
- Minha conta mostra os documentos como "Versão 1 · 28/11"; a nota da V1 fala em versão 2. **Levantar e responder:** qual versão cada conta aceitou e qual está vigente.

---

## Lote 3 — Estado da IA e números do cliente

### X10. "IA pausada" em todo lugar
**Hoje:** Início e Meu WhatsApp dizem "Não: modo Desligado"; Configurar a IA diz "IA pausada neste número". A U4 e a U15 pediam uma frase só.
**Deve ficar:** a função única da U4 em todas as telas; "Desligado" não aparece mais para o cliente. Incluir o modo acompanhado como estado próprio: "A IA sugere e você aprova".
**Conferir:** busca no front por "Desligado" e "modo " sem ocorrência em tela do cliente; teste da função com o estado acompanhado.

### X11. Modo acompanhado e retomada visíveis para o cliente
**Hoje:** as duas funções estão ligadas, mas o painel do cliente não mostra nenhuma: "Como a IA responde" tem quatro opções e nenhuma é o modo acompanhado; não há nada sobre retomada em Configurar a IA.
**Deve ficar:**
- Em "Como responde", uma linha de estado quando a conta está em modo acompanhado ("Primeira semana: a IA sugere e você aprova. Termina em dd/mm ou quando você pedir"), e onde o cliente vê e aprova as sugestões.
- Aba ou quadro "Retomada": ligada ou não, os intervalos (1, 3 e 7 dias) e quantas foram enviadas no período. Se a edição é só da equipe, dizer "Para mudar, fale com a gente".
- **Levantar e responder antes do código:** onde o cliente aprova sugestões hoje.

**Conferir:** conta em modo acompanhado e com retomada ligada mostra os dois estados.

### X12. Passagens com a IA pausada
**Hoje:** Início com "Passadas para a equipe: 83 passagens em 19 conversas", IA pausada e "Esperando você: 0". Na Visão geral da equipe, "O colaborador assumiu escrevendo: 48" com 0 transferências recebidas.
**Deve ficar:** só conta como passagem o que a IA ou o sistema passou. Mensagem respondida pela equipe com a IA pausada, ou a equipe escrevendo por conta própria, não é passagem. Com a IA pausada no período inteiro, o cartão diz "A IA esteve pausada neste período".
**Conferir:** conta com IA pausada e 20 conversas respondidas pela equipe: passagens = 0.

### X13. Início e Indicadores do cliente
- O cartão com "11" solto ganha título ("Atendidas fora do horário").
- Indicadores: incluir "Voltaram depois da retomada" e "Avaliações marcadas", que são o que a página de venda mostra no relatório do mês. Se o relatório do mês é outra tela ou um envio, o Início leva até ele.
- Meu WhatsApp: "Abrir todas as abas deste número" vira "Ver detalhes do número".
- Agenda: dia sem expediente aparece como "Fechado"; a grade segue o horário configurado (hoje mostra 07–19h com horário 06–17h).
- Configurar a IA: "Salvar" desabilitado sem alteração e no "Ver como" em só leitura.

---

## Lote 4 — Números e telas da equipe

Regra do lote (a mesma do lote 4 da spec U): uma consulta por indicador, definição escrita em "Como os números são contados". No PR, a causa de cada diferença.

### X14. Visão geral
- Cartão "Conversas atendidas: 18"; barras por dia somam 40. Ou o gráfico conta outra coisa (então muda o título) ou a soma tem de bater.
- "Primeira resposta (mediana)" dos mesmos 7 dias: 5 min e "+34%" às 11h52; 3 min e "igual" às 15h30, com as mesmas 18 conversas. Explicar ou corrigir.
- "Sem resposta agora": 13 no cartão (ao vivo) e 6 na tabela (período). O cabeçalho da coluna diz "no período".
- Topo "1 de 1 números conectados" com dois números cadastrados: passa a "1 conectado · 1 desativado", ou o desativado sai do filtro e da tabela.
- "Igual a os 7 dias anteriores" vira "Igual aos 7 dias anteriores".
- Espera acima de 48 h em dias ("12 dias"), não "311 h 51 min".
- Cor da variação segue bom ou ruim (resposta mais lenta em alerta; menos conversas em neutro).
- Gráfico: "Pela equipe" sem cor de erro; um rótulo por dia no eixo.
- Trocar "Quem responde agora: Não: modo acompanhado…" pela frase da U4; renomear "Falhas do sistema da empresa" e "Tempo do sistema da empresa" para o que medem.

### X15. Vocabulário que ficou para trás da #54
"Colaborador" na Visão geral (quatro lugares); "Ouvido: Ativo/Inativo" e `atend-…` em Números; limite diário em US$ e "Limites: 0 a —" em Ajustes padrão; "1 cliente(s), 1 número(s)", "0 aprovado(s)" (plural certo). Aplicar a tabela da U15.

### X16. Clientes, ficha e outras
- Conta de demonstração não recebe "Dados incompletos" nem "Sem assinatura".
- Lista e ficha mostram o mesmo nome (hoje "Cliente Teste" na lista e "Teste123" na ficha): nome do negócio como título, responsável embaixo.
- "Ver como" na demonstração: hoje abre a Visão geral da equipe em outra aba, sem faixa, e derruba o "Ver como" aberto em outro cliente. Ou abre o painel do cliente da demonstração com a faixa, ou o botão vira "Abrir demonstração" e não mexe em outros acessos.
- "Custo de IA (0%)": dizer do quê ("0% do limite").
- Filtro Situação com iniciais maiúsculas.
- Planos e preços: o exemplo "R$ 97,00" não pode parecer valor salvo; "Desligar o plano" separado e com confirmação.
- Planos e preços, plano anual (decisão 5): registrar as duas formas, "à vista R$ 2.673,00" e "12x de R$ 237,00 no cartão (R$ 2.844,00)". Hoje só existe o valor à vista. Só o cadastro do preço; a cobrança parcelada entra com o Asaas.
- Atualizações "Para clientes": texto sem "Ver como", "ficha do cliente" e nomes técnicos. Revisar as já publicadas.
- Logs: mensagem inteira ao abrir a linha e paginação além das 200 primeiras.
- Modelos em Ajustes padrão: só os que a equipe usa.

---

## Lote 5 — Página de venda e cadastro (repositório do site)

### X17. Só prometer o que roda
- "Avaliação marcada na sua agenda (Google Agenda)" passa a "Avaliação marcada na agenda do Deu Retorno, que a sua equipe vê no painel". Tirar "Google Agenda" da lista do plano e da resposta "Meu sistema já tem agenda".
- "Resposta em 1 minuto": manter a chamada e acrescentar, perto do plano, "meta de resposta; depende do WhatsApp e da conexão", igual aos Termos.
- "Até às 21h de sábado." no topo vira "Inclusive às 21h de sábado."
- Passo 4 de "Como funciona" já diz que a primeira semana é acompanhada: manter. Passo 3 passa a "A gente configura e conecta o WhatsApp junto com você" (igual ao cadastro, X9).
- Texto de cartão, cobrança e plano anual: **não mexer** (decisões 2 e 5).

### X18. Contato e identidade
- WhatsApp de suporte (o mesmo `wa.me` do painel) no rodapé e ao lado de cada "Cancela com uma mensagem".
- "Gente de verdade": nome, foto e uma linha de quem atende o cliente no WhatsApp (a equipe, não cliente). Proposta: a Ju, que faz suporte e ativação. **Pendente:** o Abner confirma quem aparece e manda a foto; até lá a seção fica como está.
- Sem seção de depoimento por enquanto (decisão 7). Nada de depoimento inventado nem "exemplo".
- Botão "Testar 30 dias grátis" fixo no topo ao rolar.
- Termos e Privacidade: preencher já e-mail e WhatsApp de contato onde hoje está "(a informar)". Razão social, CNPJ, sede e a retirada da faixa "RASCUNHO" ficam para o CNPJ. O trecho de cópias de segurança não muda (decisão 6).

### X19. Medição pronta, desligada
Instalar a medição escolhida (com aviso de cookies, como a Política já descreve) e os eventos "clicou em testar", "criou conta", "confirmou e-mail", com origem do acesso. Fica pronta para o dia em que anunciar.

---

## Lote 6 — Limpeza de produção

### X20. Contas e números de teste
- Apagar ou marcar como teste "abner santos", "Cliente Teste" e a conta de teste "Juliana Rodrigues / Plena Saúde"; conta marcada como teste não conta dias de teste nem entra nos totais.
- Tirar o número pessoal `abner-teste` do atendimento (pendência da V1) e as 346 sugestões não avaliadas dele.
- Número "Eduardo Schiliga" desativado: apagar ou arquivar.
- A Ju não entra desde 30/11 e está com troca de senha pendente: conferir se o convite ainda vale.

---

## Antes de anunciar (não é código desta spec)

Não rodar anúncio nem divulgar a página enquanto faltar qualquer um:
- [ ] CNPJ emitido.
- [ ] Conta no Asaas, cartão no cadastro e cobrança testada em sandbox e em produção (specs A e B), incluindo o anual em 12x no cartão.
- [ ] Termos versão 3 com CNPJ, sem "RASCUNHO", e com o plano anual igual à página: "12x no cartão ou à vista por Pix ou boleto" (hoje os Termos dizem só "à vista por Pix ou boleto").
- [ ] X3 e X4 no ar.
- [ ] X17 e X18 no ar.
- [ ] X19 ligada.

## Ordem e entrega

1. Lote 1: X1 e X2 num PR; X3 e X4 em outro.
2. Lote 2 (X5 a X9).
3. Lote 3 (X10 a X13), depois dos levantamentos do X11.
4. Lote 5 (X17 a X19), no repositório do site; pode andar em paralelo.
5. Lote 4 (X14 a X16).
6. Lote 6 (X20).

Em cada PR: a causa, capturas de antes e depois nos temas claro e escuro e em 390 px, e a entrada em Atualizações. Nenhum PR desta spec altera a tela Ajuda.
