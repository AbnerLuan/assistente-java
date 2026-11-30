# O — Operação por cliente: as telas da equipe dentro da ficha de cada cliente

> Pedido do Abner em 2026-11-29. Para o Claude Code: gerar a spec com `/abner:spec` (sugestão:
>  `docs/specs/o-operacao-por-cliente.md`, entregas O1 a O7, uma branch e um PR cada). Partir da main depois do merge do
> `lote-c-29-11` (I2, I3, I4, G3). **Decisão do Abner (29/11, 18h): todas as entregas agora, na ordem O1 → O7.**

## Objetivo

O menu da equipe mistura a administração dos clientes (Clientes, Cadastros, Planos) com a operação dos números da
própria instalação (Visão geral, Números, Atendimento, Esperando a equipe, Sugestões da IA, Envio em massa, Conversas).
Essa operação só enxerga o "Cliente da instalação", e parece que serve para todos. Resultado esperado: tudo o que é
operação de um cliente vive na ficha dele, para qualquer cliente (inclusive a demonstração, que vira um cliente como
os outros); o menu geral fica só com o que é da empresa inteira.

## Decisões

- **D1 (Abner, 29/11): as funções de operação vão para a ficha do cliente**, nesta ordem: Sugestões da IA; Números;
  Conversas e Esperando a equipe; Indicadores; Envio em massa; Conversas (técnico).
- **D2 (Abner, 29/11): a demonstração é uma conta do Deu Retorno.** O "Cliente da instalação" é renomeado para
  "Deu Retorno (demonstração)" e operado pelas mesmas abas. Não se movem números entre clientes.
- **D3 (Abner, 29/11): "Meu WhatsApp" e "Números" viram uma página só** (ver O3): o cliente vê a parte dele, a equipe
  vê a página completa na ficha.
- **D4 (Abner, 29/11): o cliente ganha mais indicadores** no painel dele (ver O4).
- **D5 (Abner, 29/11): funções extras liberadas por cliente.** Envio em massa (e as próximas funções que não são do
  plano básico) podem ser usadas por qualquer cliente, mas só depois que a equipe liberar, num menu de administração
  "Acessos do cliente", com conceder/revogar e **tudo desligado por padrão**.
- **D6 (Abner, 29/11): logs na ficha do cliente**, filtrados por aquele cliente. Logs, Usuários e Auditoria gerais
  continuam em Administração.
- **D7 (recomendação): o isolamento continua no banco.** As telas já leem só o cliente da sessão (RLS). O que muda é a
  **permissão**: a barreira da spec P (D5: funções técnicas só na instalação) passa a ser "permitido quando é a equipe
  operando o cliente, ou quando a função foi liberada para aquele cliente". Toda abertura de operação de um cliente
  pela equipe usa a sessão de acesso da F4 (auditada); editar continua pedindo confirmação.
- **D8 (recomendação): um item só fica fora do menu geral quando a aba equivalente existir na ficha.** Nada some antes
  de ter substituto.

## Escopo

### O1 — Já (pequena, só nomes e menu)
1. Renomear o cliente da instalação para **Deu Retorno (demonstração)** (nome do cliente, não código).
2. No menu da equipe, agrupar Visão geral, Números, Atendimento, Esperando a equipe, Sugestões da IA, Envio em massa e
   Conversas sob o título **"Deu Retorno (demonstração)"**.
3. "Conversas (todas)" (K3) passa a "Conversas (técnico)": "todas" sugere conversas de todos os clientes.
4. Esconder **Envio em massa** do menu até a O5.

### O2 — Qualidade da IA (Sugestões) na ficha
1. Ficha do cliente › aba **Qualidade da IA**: a tela de Sugestões da IA de hoje, no contexto daquele cliente (o que a
   IA faria, o que a pessoa respondeu, avaliação Boa/Aceitável/Ruim e nota), com filtro por número e período.
2. Ligar e desligar o modo acompanhado (sugere e a clínica aprova) e o modo sombra daquele número, pela equipe.
3. Resumo no topo: avaliações da semana (boas, aceitáveis, ruins) para a reunião de sexta.

### O3 — WhatsApp e IA: uma página do número para os dois lados
Hoje: **Meu WhatsApp** (cliente) mostra o número, o estado, conectar/reconectar pelo QR e o termo; a **página do
número** (equipe) tem as abas Resumo, Conexão, Quem responde, Limites, Horário, Equipe, Contatos e Comandos.
1. Uma página do número só, montada pelas abas que o perfil pode ver:
   - **Cliente** (é o "Meu WhatsApp"): Conexão (estado, QR, reconectar, termo). Horário e "como a IA responde" continuam
     em Configurar a IA; contatos ignorados vêm da G3 (mesma tabela da aba Contatos).
   - **Equipe, na ficha › WhatsApp e IA**: todas as abas, inclusive desconectar, excluir, modo (com sombra), limites,
     comandos e contatos bloqueados/silenciados.
2. A aba Conexão é o mesmo componente nos dois lados (fim da duplicação entre `whatsapp.page.ts` e `aba-conexao.ts`).
4. **Uma lista só de "IA não responde".** A G3 criou `contato_ignorado` (V35) para o cliente; a aba Contatos da equipe
   usa a antiga `bloqueio_contato` (V1, `BloqueiosController`). Hoje são duas listas com o mesmo sentido. Antes de
   codar: comparar o que cada uma faz no atendimento (só não responder? também deixa de gravar, de contar, de retomar?).
   Resultado esperado: uma fonte só, a que o cliente usa, aparecendo igual na aba Contatos da equipe e na etapa
   Números ignorados; os registros da outra migrados para ela; a exclusão por titular continua só da equipe. Se as duas
   tiverem efeitos diferentes de propósito, manter as duas com nomes que digam a diferença e explicar no PR.
3. Ações destrutivas (desconectar, excluir) só para a equipe, com confirmação e auditoria.

### O4 — Conversas, Esperando e Indicadores
1. Ficha › **Conversas**: a tela de Atendimento no contexto do cliente, com o filtro "Esperando a equipe".
2. Menu geral › **Esperando a equipe (todos os clientes)**: uma fila só, somando todos os clientes, com o nome do
   cliente em cada linha (o que a Ju precisa ver de manhã). Só contagens e nomes de contato, abrindo a conversa na ficha.
3. Ficha › **Indicadores**: a Visão geral de hoje no contexto do cliente (inclui "Saúde do sistema", que fica só na equipe).
4. **Indicadores que passam também para o cliente** (no Início ou em Relatórios, na linguagem do dono). Hoje o
   Início tem conversas atendidas, atendidos fora do horário, tempo da primeira resposta, próximos passos, retomados e
   esperando agora, com comparação ao período anterior. Entram:
   - **Quando seus clientes chamam**: mapa por dia da semana e hora (decide horário de equipe e de anúncio);
   - **Conversas por dia** no período;
   - **Quanto a IA resolveu sozinha**: % de conversas respondidas pela IA sem passar para a equipe;
   - **Por que a IA passou para a equipe**: transferências por motivo, em linguagem do dono;
   - **Quanto a equipe demora depois que a IA passa**: espera depois da transferência (mediana);
   - **Por atendente** (só para o responsável da conta): conversas e tempo de resposta de cada pessoa da equipe;
   - período escolhido (hoje, 7, 30 dias, personalizado) e baixar CSV.
   Ficam **só na equipe**: saúde do sistema, p90 técnico, sem resposta por falha, custo de IA em dólar.

### O5 — Acessos do cliente (funções liberadas)
1. Administração › **Acessos do cliente**: por cliente, lista das funções extras com chave liga/desliga, motivo
   obrigatório, quem e quando; **todas desligadas por padrão**. Primeira função: **Envio em massa**. Lista pensada para
   crescer (integração, mais números, provedor de IA, etc.).
2. Com a função ligada, o item aparece no painel daquele cliente e as rotas passam a aceitar o usuário dele; desligada,
   some do menu e as rotas recusam (403), mesmo com a URL digitada.
3. Envio em massa no painel do cliente com as travas de hoje (intervalo aleatório, janela de horário, aviso de
   bloqueio, caixa de autorização, limite diário por número) e o limite do cliente (F3b).
4. A equipe também vê e opera o envio em massa na ficha (aba própria), mesmo com a função desligada para o cliente.

### O6 — Conversas (técnico) e Logs na ficha
1. Ficha › **Técnico**: Conversas (técnico) do cliente e **Logs filtrados por aquele cliente** (por `tenant_id` e
   pelos números dele), com nível e período. Logs sem cliente (do sistema) só em Administração › Logs.
2. Administração › Logs e Auditoria ganham o filtro "por cliente".
3. Quando cada aba existir (D8), o item correspondente sai do grupo "Deu Retorno (demonstração)" do menu.

### O7 — Mais de um WhatsApp por cliente (Abner, 29/11, 18h22: entra na V1)
1. Em **Acessos do cliente** (O5), a função "Números de WhatsApp" com um limite (padrão 1). A equipe aumenta o limite
   por cliente, com motivo; o preço do número adicional é combinado à parte por enquanto (sem cobrança automática nesta
   entrega; deixar o campo de preço por número em Planos e preços para a cobrança usar depois).
2. **Meu WhatsApp** (página do número da O3) vira lista quando o cliente tem mais de um: cada número com estado,
   apelido ("Recepção", "Dra. Ana") e "Conectar outro número" enquanto não atingir o limite; atingido, o botão some com
   a frase "Fale com a gente para liberar mais números".
3. **Seletor de número** onde hoje se assume um só: Configurar a IA (cada número tem a sua configuração; botão "Copiar
   a configuração de outro número"), Conversas (filtro por número, padrão "Todos"), Início e Relatórios (padrão
   "Todos", com a opção de ver um número), números ignorados (por número).
4. Termo de conexão: aceito uma vez por cliente vale para os números novos (conferir com o `exige_novo_aceite` do
   manifesto dos termos); cada número novo passa pelo QR normalmente.
5. A equipe vê e opera todos os números do cliente na ficha (O3), como hoje na página do número.
6. Critérios: **CAO7.1** com limite 1, "Conectar outro número" não aparece e a rota de criar número recusa (403);
   **CAO7.2** com limite 2, o cliente conecta o segundo número e configura a IA de cada um separadamente;
   **CAO7.3** Conversas, Início e Relatórios somam todos os números em "Todos" e mostram só um quando filtrado;
   **CAO7.4** cliente nunca vê nem opera número de outro cliente (teste de isolamento).

## Fora do escopo

- Cobrança automática do número adicional (preço fica cadastrado; cobrar depois); provedor de IA por cliente (V2).
- Responder conversa pelo painel da equipe (continua pelo celular da clínica).
- Mudar o isolamento do banco.

## Arquivos e interfaces

- Front: `frontend/src/app/equipe/` (ficha com abas; Acessos do cliente; fila geral), `atendimento/indicadores/`,
  `atendimento/` (sugestões, conversas, envios), `numeros/numero/*` e `cliente/whatsapp.page.ts` (O3), `cliente/inicio.page.ts`
  e `cliente/relatorios/` (O4), `layout/` (menu).
- Back: a barreira da spec P (onde as funções técnicas são negadas para cliente que não é a instalação) passa a
  consultar "equipe em sessão de acesso" e "função liberada para o cliente"; tabela nova de funções liberadas (próxima
  migração livre; sem `tenant_id`, schema `equipe`, só inclusão, como as outras de histórico); fila geral "Esperando a
  equipe" na camada da equipe (só contagens e ids); filtro de log por cliente.

## Critérios de aceite

- **CAO1.1** O menu da equipe mostra o grupo "Deu Retorno (demonstração)"; "Conversas (todas)" não aparece; Envio em
  massa não está no menu.
- **CAO2.1** Na ficha de uma clínica, Qualidade da IA mostra só as sugestões daquela clínica; nenhuma linha de outro
  cliente aparece (teste com dois clientes).
- **CAO2.2** A equipe liga o modo acompanhado de um número da clínica pela ficha, com registro na auditoria do cliente.
- **CAO3.1** O cliente conecta pelo QR na página do número e vê só a aba Conexão; a equipe, na ficha, vê todas as abas.
- **CAO3.2** Usuário do cliente não consegue desconectar, excluir, mudar limites, comandos ou modo sombra, nem pela
  rota (403).
- **CAO4.1** A fila geral "Esperando a equipe" lista conversas de vários clientes com o nome de cada um e abre a
  conversa na ficha certa.
- **CAO4.2** O cliente vê no painel o mapa por dia e hora, conversas por dia, % resolvida pela IA, motivos de
  transferência e espera depois da transferência, só dos números dele; "por atendente" só para o responsável.
- **CAO5.1** Cliente novo nasce com todas as funções extras desligadas.
- **CAO5.2** Ligar Envio em massa para um cliente faz o item aparecer no painel dele e as rotas aceitarem; desligar faz
  sumir e as rotas recusarem; as duas ações exigem motivo e ficam registradas.
- **CAO6.1** Logs na ficha só trazem linhas daquele cliente (teste com linhas de dois clientes).
- **CAO.T** Para cada aba nova: um usuário de um cliente nunca recebe dados de outro, e um usuário de cliente nunca
  alcança função técnica não liberada (teste de isolamento e de permissão por rota).

## Testes exigidos

- CAO.T, CAO2.1, CAO3.2, CAO4.1, CAO5.x, CAO6.1 → integração com PostgreSQL (dois clientes, papéis diferentes,
  sessão de acesso da equipe), mais o inventário de rotas entre clientes (`isolamento/rotas-entre-clientes.json`).
- O resto → specs do Angular por aba.

## Verificação ponta a ponta

- Depois de cada entrega: abrir a ficha da demonstração e de um cliente de teste, conferir que cada aba mostra só o
  cliente certo; ligar e desligar Envio em massa para o cliente de teste e conferir o menu dele.
