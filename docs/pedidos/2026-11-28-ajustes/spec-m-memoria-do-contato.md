# M — Memória do contato no atendimento (fatos, sobre a pessoa, resumo)

> Pedido do Abner em 2026-11-29. Para o Claude Code: gerar a spec do repositório com `/abner:spec`
> (sugestão: `docs/specs/m-memoria-do-contato.md`, entregas M1 e M2). **Depende da I1** (contexto montado a partir do
> banco) **e da G3** (painel da conversa no Atendimento). Recomendação: ligar só depois das primeiras clínicas
> pagantes, atrás de chave desligada.

## Objetivo

No atendimento, a IA só vê a conversa recente. Quem volta semanas depois é tratado como desconhecido. O assistente
pessoal já tem memória por conversa (tabelas `fato` e `perfil`), mas o atendimento não usa. Resultado: cada contato
do cliente (o cliente do nosso cliente) ganha uma memória curta — fatos, sobre a pessoa e resumo — que a IA lê para
personalizar, e que a equipe do cliente vê, corrige e apaga no painel da conversa.

## Decisões

- **D1 (Abner, 29/11): memória por conversa no atendimento, no modelo do assistente pessoal** (fatos, sobre a pessoa,
  resumo).
- **D2 (recomendação): nada de dado sensível.** O nosso cliente é o controlador dos dados dos contatos dele; nós somos
  operador. A extração **não guarda** saúde (condições, alergias, gestação, medicamentos, resultados), documento,
  dado financeiro, religião, orientação, menor de idade. Em estética, "interesse em limpeza de pele" é interesse de
  compra e pode; "tem rosácea" é saúde e não pode. A regra fica no prompt da extração e num filtro depois dela.
- **D3 (recomendação): o que pode ser guardado** — como a pessoa prefere ser chamada, serviços de interesse, o que já
  fez com a empresa, preferência de dia e horário, como conheceu, objeções ditas (preço, distância), próximo passo
  combinado. Curto: até 15 fatos e um "sobre a pessoa" de até 600 caracteres.
- **D4 (recomendação): a extração roda depois, não durante.** Quando a conversa fica 30 minutos sem mensagem nova, um
  modelo barato lê o trecho novo e atualiza a memória. Não atrasa a resposta.
- **D5 (recomendação): a memória entra no contexto como conteúdo, não como instrução**, num bloco `<memoria_do_contato>`
  depois da base, com o aviso de que pode estar desatualizada e de que o nome do WhatsApp não confirma identidade.
- **D6 (recomendação): o cliente controla.** Pode ver, editar, apagar um fato, apagar tudo e desligar a memória do
  número. Apagar é apagar de verdade. Expurgo do cliente leva a memória junto.
- **D7 (recomendação): custo dentro do limite.** O custo da extração conta no consumo de IA do cliente e respeita o
  limite diário; no limite, a extração para antes da resposta.

## Escopo

### M1 — Memória e uso pela IA

1. Tabelas do atendimento com `tenant_id` e a política de isolamento: `memoria_fato` (`conversa_id`, `texto`,
   `origem` auto|manual, `criado_em`, `atualizado_em`) e `memoria_contato` (`conversa_id`, `sobre`, `resumo`,
   `atualizado_em`, `extraido_ate_mensagem_id`). Reaproveitar o desenho de `fato`/`perfil` sem misturar as tabelas do
   assistente pessoal.
2. Trabalhador de extração (D4) com o prompt de extração nas Configurações da IA (spec I, mais uma camada editável e
   versionada), filtro de sensíveis (D2) e limite de tamanho (D3).
3. Montagem do contexto: bloco `<memoria_do_contato>` (D5). Sem memória, o contexto fica byte a byte igual.
4. Chave por número conectado: memória ligada/desligada (padrão desligada até a decisão do Abner).

### M2 — Memória no painel

1. No painel da conversa (G3), seção **Memória**: Sobre a pessoa, Fatos (lista com editar e apagar, "Adicionar fato"),
   Resumo, "Atualizado em". Botão "Apagar memória deste contato" com confirmação.
2. Configurar a IA, etapa Como responde: "Lembrar dos contatos entre conversas: Sim / Não", com uma frase sobre o
   que é guardado e o que nunca é.
3. Ficha da equipe: só a chave e contagens (quantos contatos com memória); a equipe do Deu Retorno não lê a memória
   pelo painel da equipe, só pelo "Ver como", que já é registrado.

## Fora do escopo

- Memória compartilhada entre números ou entre clientes.
- Usar a memória em envio em massa ou retomadas (depois, se valer).
- Lembretes por contato.

## Critérios de aceite

- **CAM1.1** Depois de 30 min sem mensagem, a memória do contato é atualizada com fatos permitidos da conversa.
- **CAM1.2** Mensagens com informação de saúde, documento ou dado financeiro não geram fato (casos de teste fixos).
- **CAM1.3** Com memória, o pedido à IA leva o bloco `<memoria_do_contato>`; sem memória ou com a chave desligada, o
  contexto é idêntico ao de antes.
- **CAM1.4** No limite diário de custo, a extração não roda.
- **CAM1.5** Um cliente nunca lê memória de outro.
- **CAM2.1** Editar, apagar e adicionar fato pelo painel reflete no próximo pedido à IA.
- **CAM2.2** "Apagar memória deste contato" remove tudo do banco.
- **CAM2.3** Desligar a memória do número para a extração e tira o bloco do contexto.

## Testes exigidos

- CAM1.1, CAM1.4, CAM1.5, CAM2.2 → integração com PostgreSQL e a IA simulada.
- CAM1.2 → conjunto fixo de conversas com dados sensíveis contra o filtro (e o prompt, com a IA simulada devolvendo
  fatos proibidos para provar que o filtro barra).
- CAM1.3 → teste de ouro do contexto.
- CAM2.x → specs do Angular e integração das rotas.

## Verificação ponta a ponta

- Com o número de teste e a chave ligada: conversar dizendo nome preferido e interesse, esperar 30 min, ver a memória
  no painel, voltar a conversar e ver a IA usar o nome; apagar a memória e conferir que sumiu.

## Pendências fora do código (dono)

- Termos de uso e política de privacidade: dizer que o Deu Retorno guarda memória dos contatos por conta do cliente,
  o que guarda, o que nunca guarda e como apagar. Publicar antes de ligar a chave.
