# W — UX do painel do cliente

> Rascunho do dono (28/11/2026), copiado para `docs/specs/` na entrega W1 e conferido com o código (ajustes da W1 abaixo, em Decisões). Achados, medidas e textos completos: `docs/pedidos/2026-11-28-ajustes/dossie-uiux-painel-cliente.md` (leia antes; as seções citadas aqui são dele).
> Conferido na `origin/main` em `c265b91f` (PR #79). Vistoria feita em produção com um cliente recém-aprovado, sem WhatsApp conectado, em 1920×945.

## Objetivo
O painel do cliente (`/cliente`) tem botões e campos sem medida, telas iniciais que não dizem o que fazer e textos que quebram a confiança ("Em breve", Ajuda fora do ar, frases que se contradizem). Resultado esperado: a dona da clínica entra, entende o próximo passo em 5 segundos e não vê nada com cara de quebrado.

Três entregas, nesta ordem, **um PR cada**: **W1** defeitos e regras de tela; **W2** primeira experiência; **W3** casco e telas de conta.

## Decisões
- Todos os itens do dossiê foram aprovados pelo dono em 28/11, com os ajustes abaixo.
- **D4 fica como defeito** (dono achou que era o comportamento esperado): o botão do WhatsApp é esperado, mas o conteúdo da Ajuda não carrega. `URL_DA_AJUDA = '/ajuda/cliente.json'` (`cliente/ajuda.service.ts`) é absoluto e o app é servido sob `/admin`; em produção a chamada dá 404 e a tela mostra "A ajuda não está disponível agora".
- **D5 (dono): a paleta "Otimiza" fica**, apresentada como mais uma paleta, não como "o visual de antes". Recomendação de texto: rótulo **"Verde"**, descrição **"Outra opção de cores, em tons de verde"**. O `id` `otimiza` não muda (está gravado).
- **D6 (dono): o termo de risco é aceito na abertura da conta** (passo "Termos" do formulário de ativação). Esta spec só faz Minha conta **mostrar** o que foi aceito. Simplificar o cadastro e levar o aceite para dentro dele é a "Spec 3" de `docs/pedidos/2026-11-28-ajustes/prompt-claude-code.md`; não é desta entrega.
- Vocabulário: "clientes" em todo o painel (nunca "pacientes"). Lista de trocas na seção 7 do dossiê.
- Escolher a paleta aplica e salva na hora; não há botão "Salvar cores".
- Nenhum texto do painel do cliente abaixo de 14 px.
- **Origem do aceite (W1):** o aceite da ativação grava origem `painel` (nunca `cadastro`), então o texto é "aceito no painel" (vale também para aceites feitos depois); `cadastro` diz "aceito no cadastro". Com a senha provisória a Minha conta não pede nem mostra os documentos (a API responde 403).
- **Ajustes da W1 ao conferir o código** (sem mudar as decisões do dono; detalhes em `docs/pendencias.md`): "quem aceitou" (D6) é a origem do aceite, porque a API não guarda o nome; "link para ler" abre o texto em Minha conta; D12 por `TitleStrategy`, com a marca quando o perfil é ATENDIMENTO; "Minha assinatura" só com a cobrança devolvida pela API; a T2 não tocou em título nem em `cliente.css`, então não houve conflito. Sem mudança de contrato.

## Escopo

### W1 — Defeitos e regras de tela (só front)
1. **Botões** (`cliente/cliente.css` e o que for compartilhado): altura 40 px no desktop e 48 px na tela estreita; largura do texto, mínimo 120 px, máximo 320 px; largura cheia só na tela estreita; ficam abaixo dos campos, à esquerda, fora da grade dos campos. Um botão principal (coral) por tela; os demais, contorno ou link.
2. **Largura**: conteúdo com no máximo 960 px em Minha conta, Equipe, Meu WhatsApp, Configurar a IA, Plano e Ajuda; 1.200 px em Início e Conversas. Campo de texto com no máximo 420 px. Formulários em uma coluna.
3. **Texto**: dicas, referências dos números e subtítulos de página em 14 px ou mais; subtítulo de página em 16 px. Milhar com ponto ("3.000").
4. **Formulários**: erro escrito sob o campo ao sair dele; rádio e caixa de seleção com 20 px e a linha inteira clicável.
5. **D1** Minha conta › Cores: sem "Salvar cores" (hoje 512×342 px); clicar na paleta salva e mostra "Cores salvas".
6. **D2** Minha conta › Logo e nome: botão "Salvar logo e nome" no tamanho padrão (hoje 512×90 px).
7. **D3** Minha conta: remover o "Sair" do fim da página (hoje 1.633 px de largura; já existe no menu) e o cartão "Precisa de ajuda?".
8. **D4** Ajuda: carregar `ajuda/cliente.json` pelo caminho relativo ao `base href`. Se a carga falhar, mostrar só o cartão de contato, sem a frase de erro.
9. **D5** Paleta `otimiza` com o rótulo e a descrição da decisão.
10. **D6** Minha conta › Termo: no lugar de "O termo aparece aqui assim que…", listar os documentos aceitos (título, versão, data, quem aceitou) com link para ler. Usar o que `conta/termos.page.ts` e `AceitesController` já entregam.
11. **D7** Tirar "Em breve": cartões "Clientes retomados" e "Próximos passos marcados" do Início só aparecem com a função ligada; cartão "Minha assinatura" do Plano só aparece com a cobrança ligada.
12. **D8** Plano › barra de uso: trilho escuro, preenchimento coral; em 0, trilho vazio.
13. **D9** Equipe › convite: erro "Confira o e-mail" sob o campo; "Convidar pessoa" sempre ativo e, com erro, leva o foco ao campo.
14. **D10** Trocar a senha: erro de tamanho ao sair do campo; botão de mostrar a senha nos três campos.
15. **D12** Título da aba: "<Tela> · Deu Retorno" no ATENDIMENTO (se a spec T2 ou o item 1.2 do prompt já fizeram, só conferir).
16. **D13** Rodapé "Deu Retorno" no fim da área de conteúdo, não solto no meio.
17. Vocabulário da seção 7 do dossiê nas telas tocadas.

### W2 — Primeira experiência (só front, salvo se faltar dado)
1. **Início enquanto faltar passo** (`cliente/inicio.page.ts`): saudação "Olá, {nome}. Faltam N passos para a IA começar a atender."; o cartão de passos é o **primeiro** bloco, com progresso "X de 4"; cada passo com título, linha de apoio e botão; só o próximo passo tem botão principal. Textos na tabela da seção 4.1 do dossiê. O 4º passo ("Fazer uma conversa de teste") ganha destino: instrução de como testar.
2. "Dispensar" vira o link "Esconder estes passos", no pé do cartão, e só aparece depois de o WhatsApp estar conectado.
3. Os cartões de números e o seletor "7 dias / 30 dias" não aparecem antes da primeira conversa; no lugar, "Seus números aparecem aqui depois da primeira conversa."
4. **Início com dados**: destaque do fora do horário; sem horário cadastrado, cartão com botão "Definir horário" (hoje é uma frase em negrito sem ação). "Período anterior" vira comparação ("4 a mais que no período anterior").
5. **Conversas** (`cliente/conversas.page.ts`): filtros escondidos com a lista vazia; "Sem resposta automática" → "IA pausada"; estado vazio sem WhatsApp oferece "Conectar WhatsApp"; com WhatsApp, "Tudo certo. Assim que um cliente escrever, a conversa aparece aqui."; contador em cada filtro.
6. **Esperando você**: subtítulo fixo e ícone de "tudo em dia" no estado vazio.
7. **Meu WhatsApp antes de conectar** (`cliente/whatsapp.page.ts`): três passos numerados, frase tranquilizadora e botão "Mostrar o código" (textos na seção 4.5). O campo "Nome deste número" sai da tela; o valor padrão continua sendo enviado.
8. **Configurar a IA sem número**: botão "Conectar WhatsApp" e a frase da seção 4.4.

### W3 — Casco e telas de conta
1. **Topo** (`cliente/shell-do-cliente.ts`): à direita, a situação do WhatsApp (o casco já lê o estado para a faixa "desconectado") e o nome da pessoa com menu (Minha conta, Sair).
2. **Menu lateral em blocos**: Dia a dia (Início, Conversas, Esperando você com contador) · Ajustes (Configurar a IA, Meu WhatsApp, Equipe) · Conta (Plano e pagamento, Minha conta, Ajuda) · no pé, separado, Fale com a gente (com ícone de "abre fora") e Sair. Continua valendo o `menu` que o servidor manda: bloco sem item não aparece.
3. **Minha conta** em seções: "Seus dados" (nome, "E-mail de acesso", "Trocar senha" abrindo os campos em uma coluna) → "A clínica no painel" (logo com envio próprio, miniatura e remover; nome; cores) → "Documentos" (item 10 da W1). Quem não pode mudar logo e cores não vê a segunda seção.
4. **Equipe**: linha da pessoa com nome e etiquetas juntos; botão "Convidar pessoa" abre o formulário em uma coluna; "Recepção" e "Gestão" como dois cartões clicáveis; subtítulo novo (seção 4.6). *Na W3 o texto do e-mail seguiu o que o sistema faz (a senha provisória aparece para o responsável; nenhum e-mail é enviado): ver `docs/pendencias.md`, "Spec W3".*
5. **Plano**: primeiro cartão com o dia do teste ("Teste grátis: dia X de 30"); data e valor da primeira cobrança **só se a API já os entregar**. *Conferido na W3: entrega.* `GET /api/conta/cobranca` devolve `teste_ate` a todos e, só ao responsável, `proximo_vencimento` (no teste, o fim do período grátis) e `valor_centavos`; a recepção vê o dia e o fim do teste, sem a frase da cobrança. Cartão "Cancelar ou mudar a forma de pagamento" vira "Precisa mudar algo no plano?" com link.
6. **Tela estreita**: a troca do menu lateral para a barra inferior acontece hoje em `63.999rem` (`MEDIA_ESTREITA`) e foi vista entrando em ~840 px. Avaliar baixar para ~720 px sem quebrar o desenho de 360 px da spec P. *Decidido na W3: baixou para `44.999rem` (720 px).*
7. **Conversa aberta** (`cliente/conversa.page.ts`): "Eu respondo" principal; "Devolver à IA" contorno; "Pausar a IA nesta conversa", bloquear e "Apagar os dados do contato" num menu "Mais opções"; "O que aconteceu" recolhido por padrão.

## Fora do escopo
- Cadastro, verificação de e-mail, Google e o aceite dentro do cadastro (Spec 3 do prompt de 28/11).
- Liberar a edição de Configurar a IA antes de existir número: a configuração é do número; se exigir tabela nova, é spec própria. Nesta, só o texto e o botão (W2.8).
- Busca em Conversas, vídeos e conteúdo novo da Ajuda (o conteúdo é da Ju).
- Painel da equipe e casco da operação (spec T2).
- Mudança de contrato da API. Se algum item precisar, pare e me avise.

## Arquivos e interfaces
- `frontend/src/app/cliente/`: `cliente.css`, `shell-do-cliente.{ts,css}`, `inicio.page.ts`, `conversas.page.ts`, `esperando.page.ts`, `whatsapp.page.ts`, `configurar.page.ts`, `equipe.page.ts`, `plano.page.ts`, `ajuda.page.ts`, `ajuda.service.ts`, `conta.page.ts`, `conversa.page.ts`, `tema.service.ts`, `cores-do-painel.css`, `rotulos-do-cliente.ts`.
- Sem migração e sem rota nova.
- **Conflito conhecido:** a branch `spec-t2-temas-equipe` (commits de 28/11, 20h59 a 21h11) mexe em `cliente/tema.service.ts` e em `layout/shell.ts`. Comece a W1 depois do merge da T2, ou a partir dela.

## Critérios de aceite
- **CAW1.1** Dado o painel do cliente em 1920×945, quando se mede qualquer `button` ou `a.otz-botao` dentro do conteúdo, então a altura é ≤ 48 px e a largura é ≤ 320 px.
- **CAW1.2** Dado o mesmo painel, quando se mede qualquer campo de texto, então a largura é ≤ 420 px; e o conteúdo das telas de formulário tem ≤ 960 px.
- **CAW1.3** Dado qualquer tela do painel do cliente, quando se lê o tamanho computado dos textos visíveis, então nenhum é menor que 14 px.
- **CAW1.4** Dado Minha conta, quando o responsável clica numa paleta, então ela é aplicada e gravada sem outro clique, aparece "Cores salvas" e não existe o botão "Salvar cores".
- **CAW1.5** Dado Minha conta, então não há botão "Sair" nem o cartão "Precisa de ajuda?" na página.
- **CAW1.6** Dado o app servido sob `/admin`, quando se abre a Ajuda, então o conteúdo de `ajuda/cliente.json` aparece; e dado que a carga falha, então aparece só o cartão de contato.
- **CAW1.7** Dado o seletor de cores, então a paleta `otimiza` aparece como "Verde" com a descrição da decisão, e os textos "Otimiza" e "visual de antes" não aparecem para o cliente.
- **CAW1.8** Dado um cliente cujo responsável aceitou o termo de risco na ativação, quando abre Minha conta, então vê o documento, a versão, a data e quem aceitou, com link para ler.
- **CAW1.9** Dado retomada, próximo passo ou cobrança desligados, quando se abrem Início e Plano, então o texto "Em breve" não aparece em nenhum lugar do painel do cliente.
- **CAW1.10** Dado 0 respostas usadas, então a barra de uso aparece vazia; e "3.000" aparece com ponto.
- **CAW1.11** Dado um e-mail inválido no convite, quando o campo perde o foco, então aparece "Confira o e-mail"; "Convidar pessoa" abre o formulário; e ao clicar em "Enviar convite" com o campo inválido o foco vai para o campo e nada é enviado.
- **CAW1.12** Dado uma senha nova com menos de 10 caracteres, quando o campo perde o foco, então aparece o erro de tamanho; e cada campo de senha tem o botão de mostrar.
- **CAW1.13** Dado o painel do cliente, então a palavra "pacientes" não aparece em nenhum texto.
- **CAW2.1** Dado um cliente com passos pendentes, quando abre o Início, então o cartão de passos é o primeiro bloco depois da saudação, mostra "X de 4", e só o próximo passo tem botão principal.
- **CAW2.2** Dado o WhatsApp ainda não conectado, então não existe "Dispensar" nem "Esconder estes passos"; dado conectado, então o link aparece no pé do cartão.
- **CAW2.3** Dado um cliente sem nenhuma conversa, então o Início não mostra os cartões de números nem o seletor de período.
- **CAW2.4** Dado um cliente sem horário cadastrado e com conversas, então o destaque mostra o botão "Definir horário", que leva ao horário em Configurar a IA.
- **CAW2.5** Dado Conversas vazia e sem WhatsApp conectado, então os filtros não aparecem e há o botão "Conectar WhatsApp"; dado conversas, então o filtro se chama "IA pausada".
- **CAW2.6** Dado Meu WhatsApp sem número, então a tela mostra os três passos, a frase tranquilizadora e o botão "Mostrar o código", e não mostra o campo "Nome deste número".
- **CAW3.1** Dado o painel em tela larga, então o topo mostra a situação do WhatsApp e o nome da pessoa; o menu dela tem "Minha conta" e "Sair".
- **CAW3.2** Dado o responsável, então o menu lateral mostra os três blocos nesta ordem e, no pé, "Fale com a gente" e "Sair"; dado a recepção, então os blocos sem item não aparecem.
- **CAW3.3** Dado Minha conta, então as seções aparecem na ordem "Seus dados", "A clínica no painel", "Documentos"; a recepção não vê a segunda.
- **CAW3.4** Dado Plano num cliente em teste, então o primeiro cartão mostra o dia do teste.
- **CAW3.5** Dado uma conversa aberta, então só "Eu respondo" é botão principal e "Apagar os dados do contato" está dentro de "Mais opções".

## Testes exigidos
- CAW1.1 a CAW1.3 → teste do painel que monta cada página do cliente e mede tamanhos; se o ambiente de teste não calcula layout, um teste que impede `otz-botao` como filho direto de `otz-grade` mais a conferência por captura na verificação.
- CAW1.4, CAW1.7 → `tema.service.spec.ts` e o spec de `conta.page`.
- CAW1.6 → spec de `ajuda.service` com `base href` `/admin/` e caso de falha.
- CAW1.8 → spec de `conta.page` com aceites e sem aceites.
- CAW1.9, CAW1.13 → varredura dos templates de `cliente/` por "Em breve" e "pacientes".
- CAW1.10 a CAW1.12, CAW2.x, CAW3.x → specs das páginas, um caso por critério; recepção e responsável nos que dependem de função.
- Os specs existentes de `cliente/` e `layout/` continuam verdes; atualize os que conferem os textos trocados.

## Verificação ponta a ponta
- `python scripts/suite.py painel` e `npx ng build`.
- Capturas de antes e depois, em 1920×945 e em 360×740, de: Início (com e sem passos), Meu WhatsApp, Minha conta, Equipe, Plano, Ajuda. Anexe ao PR.
- Depois do deploy, com o "Cliente Teste" de produção: Ajuda carrega; Minha conta sem botões gigantes; Início abre nos passos. No celular da Ju: o cartão de passos aparece sem rolar e o que há atrás do "Mais".

---

# W4 e W5 — Passo do termo e acabamento do casco

> Rascunho do dono (29/11/2026), acrescentado à spec W. Um PR cada. Origem: itens 3 a 8 da rodada 2 da vistoria, em `docs/pedidos/2026-11-28-ajustes/dossie-uiux-rodada-2.md` (lá são N3, N4, N5, N9, N7 e N8). Conferido na `origin/main` em `143db713` (PR #89), com um cliente recém-aprovado, sem WhatsApp conectado, em 1920×889, tema claro.

## Objetivo (W4 e W5)
O primeiro passo do cliente (aceitar o termo e conectar o WhatsApp) está confuso: o mesmo documento tem três nomes, um termo já aceito é pedido de novo sem explicação e o botão de conectar fica apagado sem dizer por quê. E o casco tem três defeitos de acabamento: o topo some ao rolar, botões encostam no texto e o conteúdo se alinha em três eixos diferentes. Resultado esperado: o cliente entende o passo do termo sem ajuda e as telas ficam alinhadas e com respiro.

## Decisões (W4 e W5)
- **Nome do termo (recomendação do dono, adotada; o dono pode trocar):** no painel, **"Termo de conexão do WhatsApp"** em todo lugar. Hoje são três: "termo de uso do WhatsApp" (`cliente/inicio.page.ts`), "Termo de risco da conexão do WhatsApp" (`titulo` no `termos/manifesto.json`, que alimenta Meu WhatsApp e Documentos) e "Termo de ciência de risco" (título dentro do texto). O título dentro do texto jurídico **não muda** nesta entrega.
- **Versão nova só pede aceite de novo quando o manifesto manda.** Hoje os seis documentos estão na versão 2 com `exige_novo_aceite: false`, mas o portão do número e o passo "termo" do Início usam `aceites.aceitouAVigente(TERMO_DE_RISCO)` (`cliente/PainelDoCliente.java`), que ignora essa chave. Regra: o passo e o portão valem como cumpridos se o cliente aceitou a versão vigente **ou** aceitou uma versão anterior e a vigente tem `exige_novo_aceite: false`. É a mesma regra que `conta/ContaDoCliente.java` já aplica aos outros documentos.
- **Quando o manifesto exigir novo aceite,** a tela diz que o termo mudou. Não há campo de "o que mudou" no manifesto; nesta entrega a frase é fixa.
- **Alinhamento: tudo à esquerda, num eixo só.** A coluna de conteúdo continua à esquerda (960 ou 1.200 px). Os estados vazios e o rodapé passam a seguir a coluna.
- **Respiro antes da ação:** 16 px entre o último texto de um cartão e o botão ou link de ação, como regra do CSS do painel do cliente.

## Escopo

### W4 — O passo do termo (front e servidor)
1. **Um nome só.** Trocar o `titulo` de `termo-de-risco-da-conexao` no manifesto e o texto do passo no Início ("Aceitar o termo de conexão do WhatsApp"). Varrer `frontend/src/app/cliente/`, `conta/`, `equipe/` e os e-mails por "termo de risco" e "termo de uso do WhatsApp". Conferir se o `sha256` do manifesto é só do texto do documento; se o título entrar na conta, parar e avisar o dono.
2. **Portão e passo pela regra da decisão.** Um ponto único que responde "o termo de conexão está em dia para este cliente?", usado pelo passo "termo" de `PainelDoCliente.primeirosPassos()`, pelo `PortaoDoNumeroNovo` e pelo que `whatsapp.page.ts` consulta para montar `termoPendente`.
3. **Termo atualizado com novo aceite exigido:** acima do texto, o aviso "Atualizamos este termo. Leia e aceite de novo para continuar." Só aparece para quem já aceitou uma versão anterior.
4. **Texto de apoio do passo no Início por papel:** para o responsável, "Leia e aceite, leva um minuto."; para quem não é, "Peça ao responsável da conta para aceitar."
5. **Botão apagado sem motivo** (`cliente/whatsapp.page.ts`): com termo pendente, o cartão "Conectar o WhatsApp da clínica" **não mostra** os três passos nem "Mostrar o código"; mostra só a linha "Depois de aceitar o termo, você conecta o WhatsApp aqui, em 2 minutos." Sem termo pendente, o cartão aparece como hoje, com o botão ativo.
6. **Depois do aceite:** o cartão de conectar aparece e recebe o foco.

### W5 — Acabamento do casco (só CSS e marcação)
1. **Topo fixo.** O topo (`.cliente-topo`) fica fixo no alto; o menu lateral logo abaixo dele, ocupando o resto da altura, sem faixa sem fundo. Na tela estreita, a barra inferior e o topo não cobrem conteúdo.
2. **Respiro antes da ação.** Regra no CSS do painel do cliente (medido 0 px em Meu WhatsApp, Ajuda e Plano).
3. **Estados vazios à esquerda** em Conversas, Esperando você e Configurar a IA, sob o título da página, com o mesmo recuo dos cartões.
4. **Rodapé no eixo da coluna**: "Deu Retorno" à esquerda, com a largura máxima da coluna.

## Fora do escopo (W4 e W5)
- O conteúdo dos documentos (lacunas, data de vigência, markdown cru: N1 e N2; tela dos termos é da U1).
- Caixa de seleção ou rolagem obrigatória antes do "Li e aceito" (N6).
- Itens N10 a N23 do dossiê.
- A conversa aberta (branch `spec-u5-conversa-compacta`, outra frente).
- Mudança no contrato da API (muda só o valor do passo "termo"; se precisar mudar formato, parar e avisar o dono).

## Arquivos e interfaces (W4 e W5)
- **W4:** `src/main/resources/termos/manifesto.json`; `cliente/PainelDoCliente.java`; `PortaoDoNumeroNovo` e o serviço de aceites que ele usa; `frontend/src/app/cliente/inicio.page.ts`, `whatsapp.page.ts`, `conta.page.ts`. Sem migração.
- **W5:** `frontend/src/app/cliente/shell-do-cliente.{ts,css}`, `cliente.css` e os estados vazios de `conversas.page.ts`, `esperando.page.ts`, `configurar.page.ts`. Sem servidor.

## Critérios de aceite (W4 e W5)
- **CAW4.1** Dado o painel do cliente, quando se leem o passo do Início, o título em Meu WhatsApp e a lista de Documentos, então o termo tem o mesmo nome nos três, e os textos "termo de uso do WhatsApp" e "Termo de risco da conexão" não aparecem.
- **CAW4.2** Dado um cliente que aceitou a versão 1 do termo e a vigente é a 2 com `exige_novo_aceite: false`, quando abre o Início, então o passo do termo está feito; e em Meu WhatsApp não há termo a aceitar e "Mostrar o código" está ativo.
- **CAW4.3** Dado o mesmo cliente e a vigente com `exige_novo_aceite: true`, então o passo está pendente e Meu WhatsApp mostra o termo com o aviso "Atualizamos este termo. Leia e aceite de novo para continuar."
- **CAW4.4** Dado um cliente que nunca aceitou o termo, então o passo está pendente, o termo aparece **sem** o aviso de atualização, e o servidor recusa a criação da conexão.
- **CAW4.5** Dado termo pendente, quando se abre Meu WhatsApp, então não existe botão desabilitado na tela e aparece a linha "Depois de aceitar o termo, você conecta o WhatsApp aqui, em 2 minutos."
- **CAW4.6** Dado o responsável com termo pendente, quando clica em "Li e aceito" e o aceite é gravado, então o cartão de conectar aparece com "Mostrar o código" ativo e o foco vai para ele.
- **CAW4.7** Dado o responsável, o apoio do passo é "Leia e aceite, leva um minuto."; dado um usuário da recepção, é "Peça ao responsável da conta para aceitar."
- **CAW5.1** Dado uma página mais alta que a janela (Minha conta), quando se rola até o fim, então o topo continua visível no alto, o menu lateral continua visível inteiro e não há faixa sem fundo abaixo dele.
- **CAW5.2** Dado qualquer cartão do painel do cliente com texto seguido de botão ou link de ação, então a distância entre os dois é de pelo menos 16 px (conferir Meu WhatsApp, Ajuda e Plano).
- **CAW5.3** Dado Conversas, Esperando você e Configurar a IA no estado vazio, então a borda esquerda do bloco coincide com a do título da página.
- **CAW5.4** Dado qualquer tela, então a borda esquerda do rodapé "Deu Retorno" coincide com a da coluna de conteúdo.
- **CAW5.5** Dado o painel em 360 px de largura, então o topo e a barra inferior não cobrem o último elemento da página nem o campo em foco.

## Testes exigidos (W4 e W5)
- CAW4.2 a CAW4.4 → teste de integração do servidor com as três situações (nunca aceitou; aceitou a anterior sem novo aceite exigido; aceitou a anterior com novo aceite exigido), para o passo do painel **e** para o portão do número. Caso de quebra: um portão que libera quem nunca aceitou.
- CAW4.1 → varredura dos templates de `cliente/` pelos nomes antigos, e spec de `inicio.page`, `whatsapp.page` e `conta.page`.
- CAW4.5 a CAW4.7 → spec de `whatsapp.page` e de `inicio.page`, com responsável e recepção.
- CAW5.x → specs do casco e das três páginas conferindo classes e estrutura; a prova de medida vai nas capturas.
- Golden: se o valor do passo "termo" mudar para o cenário sintético, regravar com o motivo no PR.

## Verificação ponta a ponta (W4 e W5)
- `python scripts/suite.py painel`; para a W4, também a suíte do backend (na CI).
- Capturas de antes e depois em 1920×889 e 360×740: Início, Meu WhatsApp (com e sem termo pendente), Conversas vazia, Minha conta rolada até o fim, Plano, Ajuda.
- Depois do deploy, com o "Cliente Teste" de produção (aceitou a versão 1 em 28/11): o Início mostra o passo do termo feito ("1 de 4"), Meu WhatsApp abre direto no cartão de conectar com "Mostrar o código" ativo, e Minha conta rolada mantém o topo e o menu.
