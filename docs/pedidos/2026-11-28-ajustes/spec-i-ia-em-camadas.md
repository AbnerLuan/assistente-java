# I — IA em camadas: configurações no admin, agente do cliente e cadastro mais curto

> Pedido do Abner em 2026-11-29. Para o Claude Code: gerar a spec do repositório com `/abner:spec`
> (sugestão: `docs/specs/i-ia-em-camadas.md`, entregas I1 a I4, uma branch e um PR cada, nesta ordem).
> Estado lido da `origin/main` em `d5e46fe1`. Partir da main depois do merge das Q1 a Q4 e da Z (a Q2 mexe no
> formulário de ativação). Pode correr em paralelo com a G, mas a I4 depende da G2 (etapas de Configurar a IA).

## Objetivo

Hoje o que a IA recebe vem de quatro lugares que ninguém vê junto: regras fixas numa constante do código
(`IaNaNuvem.REGRAS`), regras do segmento em arquivos (`src/main/resources/nichos/estetica/*`), e as instruções e a
base de cada número (`atendimento_config.ia_instrucoes` / `ia_base`). Vários ajustes só mudam por SQL. E as respostas
do passo 3 do cadastro (serviços e preços, perguntas frequentes) **não chegam à IA**: ficam só no formulário.
Resultado esperado: todas as camadas visíveis e editáveis numa tela de Configurações no admin, com versão; o agente de
cada cliente nasce do modelo do segmento; o cadastro perde o passo 3 e o cliente conta sobre o negócio já dentro do
painel, direto no que a IA usa.

## Decisões

- **D1 (Abner, 29/11): camadas.** Regras fixas (todos) → modelo do segmento (todos daquele segmento) → agente do
  cliente (só ele).
- **D2 (Abner, 29/11): tudo acessível em Configurações no admin, inclusive as regras fixas.**
- **D3 (Abner, 29/11): o passo 3 do cadastro sai.** "Serviços e preços" e "perguntas frequentes" passam para dentro
  do painel, depois do login. "Como conheceu o Deu Retorno" vai para o passo 2.
- **D4 (Abner, 29/11): a IA passa a considerar o que o cliente informou.**
- **D5 (recomendação): o que vale para todos muda com rede de segurança.** Regras fixas e modelos de segmento são
  versionados (cada publicação é uma versão nova; nada se apaga), com rascunho → prévia → publicar, motivo
  obrigatório e "voltar para a versão N". Só membros com papel de administrador publicam; os demais veem.
- **D6 (recomendação): instruções e base não mudam sozinhas no cliente.** As regras (fixas e do segmento) valem na
  hora para todos ao publicar. Instruções e base do modelo são copiadas para o cliente; versão nova do modelo aparece
  na ficha como "Modelo v3 disponível (cliente na v2)" com o que mudou e "Aplicar".
- **D7 (recomendação): a IA não atende clientes sem o mínimo.** Enquanto a base do cliente não tiver serviços
  preenchidos, a IA não responde (fica como hoje antes de configurar) e o Início mostra o passo "Contar à IA sobre o
  seu negócio" como o próximo. Evita a IA respondendo sem saber o que a empresa vende.
- **D8 (recomendação): a base do cliente fica em seções guiadas**, que viram o bloco `<base_de_conhecimento>`:
  Serviços e preços (obrigatória para D7), Perguntas frequentes, Endereço e como chegar, Formas de pagamento,
  Outras informações. As "Instruções para a IA" continuam texto livre.
- **D9 (recomendação): um agente por número conectado** (a ligação `atendimento_config.agente_id` já existe). Vários
  agentes por cliente ficam em espera com "mais de um número" (`standby.md`).

## Escopo

### I1 — Camadas no banco e a prévia do contexto

1. Tabelas novas no schema da equipe (sem `tenant_id`, política `camada_da_equipe`), com versão e só inclusão:
   - `ia_regras_fixas_versao` (`versao`, `texto`, `publicado_em`, `publicado_por`, `motivo`).
   - `ia_modelo_segmento_versao` (`segmento`, `versao`, `nome`, `regras`, `instrucoes`, `base_secoes` jsonb,
     `retomadas` jsonb, `mensagem_transferencia`, `ajustes` jsonb com os padrões de modelo e tempos, `publicado_em`,
     `publicado_por`, `motivo`).
   - Rascunho: uma linha de rascunho por camada (pode ser tabela à parte), editável até publicar.
2. Carga inicial: versão 1 das regras fixas = o texto atual de `IaNaNuvem.REGRAS`; versão 1 do segmento estética =
   os arquivos de `nichos/estetica/` (as versões de hoje). Depois da carga, a leitura passa a vir do banco; os
   arquivos e a constante ficam só como semente (ou são removidos), sem duas fontes.
3. Montagem do contexto (`IaNaNuvem.montarSystem`): mesma ordem e mesmo cache de hoje (regras fixas → regras do
   segmento → instruções → base), lendo a versão publicada. Com os dados da carga inicial, o texto enviado à IA é
   **idêntico byte a byte** ao de hoje (teste de ouro).
4. Cada resposta da IA registra as versões usadas (regras fixas N, segmento M), para investigar uma resposta ruim.
5. Rota da equipe "prévia do contexto" de um número: devolve os blocos exatamente como a IA recebe.

### I2 — Configurações da IA no admin

1. Menu da equipe: **Configurações › IA**, com três abas: **Regras fixas**, **Modelos de segmento**, **Ajustes
   padrão**.
2. Regras fixas: texto com contador de caracteres, "Salvar rascunho", "Ver prévia" (um contexto de exemplo montado),
   "Publicar" (pede motivo, avisa "Vale para todos os clientes imediatamente"), histórico de versões com diferença
   entre versões e "Voltar para esta versão" (que publica uma versão nova igual à escolhida).
3. Modelos de segmento: lista (Estética, e "Novo segmento"); cada modelo com nome, regras, instruções, seções de base
   de exemplo, retomadas, mensagem de transferência e ajustes; mesmo fluxo rascunho → publicar → histórico.
   Publicar mostra quantos clientes usam o segmento.
4. Ajustes padrão: modelo de IA, limite diário de custo, tempo para juntar mensagens, espera depois que um humano
   responde, tempo para a IA voltar, respostas por hora, turnos por conversa. Cada um com explicação curta e o valor
   padrão. Valem para quem não tem ajuste próprio.
5. Aviso de texto pendente: publicar modelo com trecho entre colchetes (`[...]`) pede confirmação.

### I3 — Agente do cliente e IA (avançado) na ficha

1. Na aprovação do cadastro, o agente do número nasce do modelo do segmento publicado: copia instruções, seções de
   base de exemplo, retomadas e mensagem de transferência, e grava a versão do modelo usada.
2. Ficha do cliente na equipe, bloco **IA (avançado)**: prévia do contexto completo; instruções e base editáveis pela
   equipe (mesma validação do cliente); ajustes próprios do cliente (vazio = padrão, mostrado ao lado); "Modelo vN
   disponível" com diferença e "Aplicar" (D6; aplicar não apaga o que o cliente escreveu nas seções que ele já
   preencheu, só as que estão iguais ao exemplo); histórico de alterações com quem e quando.
3. Clientes já existentes: a migração liga cada número ao segmento e à versão 1, sem mudar o texto que eles têm hoje.

### I4 — Cadastro sem o passo 3 e a base no painel

1. Formulário de ativação: o passo "Serviços" sai. "Como conheceu o Deu Retorno" passa para o fim do passo 2
   (opcional, como hoje). `servicos_e_precos` e `perguntas_frequentes` deixam de ser exigidos e não aparecem mais;
   a versão do formulário sobe (as respostas antigas continuam legíveis na ficha).
2. Cadastros já enviados com essas respostas: na aprovação (e numa migração para os já aprovados), o texto vai para
   as seções "Serviços e preços" e "Perguntas frequentes" da base do cliente, se elas estiverem vazias ou iguais ao
   exemplo do modelo. Nunca sobrescreve o que o cliente já escreveu.
3. O horário informado no cadastro (texto) vai para "Outras informações" da base enquanto o cliente não preencher a
   grade de horários.
4. Configurar a IA, etapa **O que a IA sabe** (D8): as seções guiadas, cada uma com um exemplo curto do segmento
   como dica (placeholder, não texto pré-preenchido), contador e "Salvar" da etapa (G2).
5. D7: sem "Serviços e preços" preenchida, a IA não responde; o Início mostra "Contar à IA sobre o seu negócio"
   como próximo passo, e o próximo passo depois de conectar o WhatsApp (G1) leva direto a essa etapa.
6. A tela de aprovação da equipe deixa de mostrar o bloco de serviços como critério e mostra "Base da IA: preenchida /
   não preenchida".

## Fora do escopo

- Vários agentes por cliente e mais de um número (em espera).
- Conversa de teste com a IA dentro do painel (avaliar depois).
- Mudar o modelo de IA por conversa.
- Renomear `nichos`/`nicho` no código.

## Arquivos e interfaces

- Migração nova (número livre na hora da branch) para as tabelas, a carga inicial e a ligação dos números existentes.
- `atendimento/IaNaNuvem.java` (montagem lendo do banco; registro das versões), `atendimento/nicho/*`
  (`ModelosDeNicho`, `AplicacaoDoModelo`, `RegrasDoNicho` passam a ler do banco), `ConfigDoAtendimento` (ajustes
  próprios × padrão), `GravacaoDaConfig` (seções da base), `base/equipe/provisionamento/FormularioDeAtivacao.java` e
  `Aprovacao.java` (passo 3, cópia das respostas, agente na aprovação).
- Front: `conta/ativacao.page.ts` (passo 3 fora, "como conheceu" no passo 2), `cliente/configurar.page.ts` (seções),
  `cliente/inicio.page.ts` (passo e D7), telas novas em `equipe/` (Configurações › IA; bloco na ficha).

## Critérios de aceite

- **CAI1.1** Com a carga inicial, o `system` enviado à IA é idêntico ao de antes da mudança (teste de ouro).
- **CAI1.2** Publicar uma versão nova das regras fixas muda o contexto de todos os números na resposta seguinte;
  a anterior continua no histórico.
- **CAI1.3** Cada pedido à IA registra as versões de regras fixas e do segmento usadas.
- **CAI2.1** Só administrador publica; membro sem o papel vê e não publica (403).
- **CAI2.2** Publicar exige motivo; "Voltar para a versão 2" cria a versão N+1 com o texto da 2.
- **CAI2.3** Publicar modelo com `[` `]` pede confirmação.
- **CAI3.1** Aprovar um cadastro cria o agente do número a partir do modelo publicado e grava a versão.
- **CAI3.2** Modelo publicado em versão nova: a ficha mostra a diferença; "Aplicar" atualiza só as seções que o
  cliente não mudou.
- **CAI3.3** A prévia do contexto na ficha é igual ao que a IA recebe.
- **CAI4.1** O cadastro tem dois passos mais os termos; "Como conheceu" está no passo 2 e é opcional.
- **CAI4.2** Respostas antigas de serviços e perguntas aparecem na base do cliente aprovado sem apagar nada escrito.
- **CAI4.3** Sem "Serviços e preços", a IA não responde e o Início aponta para "Contar à IA sobre o seu negócio";
  preenchendo, a IA passa a responder.
- **CAI4.4** As seções salvas aparecem no bloco `<base_de_conhecimento>` na ordem definida.

## Testes exigidos

- CAI1.1 → teste de ouro do `system` (antes × depois da carga).
- CAI1.2, CAI1.3, CAI3.1, CAI3.2, CAI4.2 → integração com PostgreSQL (versões, cópia, migração de respostas).
- CAI2.x → integração das rotas da equipe (papel, motivo, volta de versão) e specs do Angular.
- CAI4.1, CAI4.3, CAI4.4 → spec da ativação, do Início e de Configurar a IA; integração do "não responde sem base".

## Verificação ponta a ponta

- Suíte completa. Depois do deploy: abrir Configurações › IA e conferir que as regras fixas e o modelo de estética são
  os de hoje; publicar uma versão de teste com uma frase marcada, ver a frase na prévia de um cliente e voltar à
  versão anterior; fazer um cadastro novo (dois passos), entrar no painel, preencher Serviços e preços e ver a IA
  responder com eles.

## Riscos

- **Regra fixa errada derruba todos os clientes de uma vez.** Por isso rascunho, prévia, motivo, papel de
  administrador e volta de versão (D5).
- **Cache de prompt:** mudar regras fixas invalida o cache de todos; o custo do primeiro pedido de cada número sobe uma
  vez. Aceitável; não publicar várias vezes seguidas sem necessidade.
- **Conflito com a Q2**, que está mexendo no mesmo formulário: só começar a I4 depois do merge dela.
