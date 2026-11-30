# I — IA em camadas: configurações no admin, agente do cliente e cadastro mais curto

Pedido do dono de 29/11 (`docs/pedidos/2026-11-28-ajustes/spec-i-ia-em-camadas.md`). Quatro entregas, uma branch e um PR cada, nesta ordem: **I1** (`spec-i1-ia-em-camadas`, esta entrega), I2, I3 e I4. A I4 só começa depois da Q2 e da G2 (etapas de Configurar a IA) estarem na main. Só a I1 está implementada nesta branch; as demais ficam descritas para que a I1 deixe o que elas consomem.

**I3 (`spec-i3-agente-do-cliente`):** implementada sobre a I1; decisões, a migração V36 (funções de leitura e ligação dos números existentes) e o que ficou para a I4 estão em `docs/pendencias.md`, seção "Spec I3".

## Objetivo
O que a IA recebe vem de quatro lugares que ninguém vê junto: regras fixas numa constante (`IaNaNuvem.REGRAS`), regras do segmento em arquivos (`nichos/estetica/*`), e as instruções e a base de cada número (`atendimento_config`). As respostas do passo 3 do cadastro (serviços e preços, perguntas frequentes) não chegam à IA. Resultado esperado: todas as camadas visíveis e editáveis numa tela de Configurações no admin, com versão; o agente de cada cliente nasce do modelo do segmento; o cadastro perde o passo 3 e o cliente conta sobre o negócio dentro do painel, direto no que a IA usa.

## Decisões
- **D1 (dono, 29/11):** camadas: regras fixas (todos) → modelo do segmento (todos daquele segmento) → agente do cliente (só ele).
- **D2 (dono, 29/11):** tudo acessível em Configurações no admin, inclusive as regras fixas.
- **D3 (dono, 29/11):** o passo 3 do cadastro sai; "serviços e preços" e "perguntas frequentes" passam para dentro do painel. "Como conheceu o Deu Retorno" vai para o passo 2.
- **D4 (dono, 29/11):** a IA passa a considerar o que o cliente informou.
- **D5 (recomendação aceita):** regras fixas e modelos de segmento são versionados (cada publicação é uma versão nova; nada se apaga), com rascunho → prévia → publicar, motivo obrigatório e "voltar para a versão N". Só administrador publica; os demais veem.
- **D6 (recomendação aceita):** regras (fixas e do segmento) valem na hora para todos ao publicar. Instruções e base do modelo são copiadas para o cliente; versão nova do modelo aparece na ficha como "Modelo v3 disponível (cliente na v2)" com o que mudou e "Aplicar".
- **D7 (recomendação aceita):** a IA não atende cliente sem "Serviços e preços" preenchida; o Início mostra "Contar à IA sobre o seu negócio" como o próximo passo.
- **D8 (recomendação aceita):** a base do cliente fica em seções guiadas (Serviços e preços, Perguntas frequentes, Endereço e como chegar, Formas de pagamento, Outras informações) que viram o bloco `<base_de_conhecimento>`; as instruções continuam texto livre.
- **D9 (recomendação aceita):** um agente por número conectado (`atendimento_config.agente_id`); vários agentes por cliente ficam em espera (`standby.md`).
- **Decisões de implementação da I1** (detalhes em `docs/pendencias.md`, seção "Spec I1"): migração **V34** (a V33 é da spec D); leitura do que vale por funções SECURITY DEFINER do resolvedor (a sessão do cliente não abre a camada da equipe); versões usadas em três colunas novas de `uso`; `IaNaNuvem.REGRAS` e os arquivos `nichos/` ficam só como semente e referência de teste.

## Escopo

### I1 — Camadas no banco e a prévia do contexto (esta entrega)
1. Tabelas do schema `equipe`, sem `tenant_id`, política `camada_da_equipe`, só inclusão nas versões: `ia_regras_fixas_versao`, `ia_modelo_segmento_versao` e `ia_rascunho` (um rascunho por camada).
2. Carga inicial na própria migração: regras fixas v1 = texto de `IaNaNuvem.REGRAS`; segmento `estetica` v1 = arquivos de `nichos/estetica/`. Depois da carga a IA lê do banco.
3. Montagem do contexto (`MontagemDoContexto`, usada por `IaNaNuvem.chamar`): mesma ordem e mesmo cache de hoje, lendo a versão publicada; com a carga inicial o `system` é idêntico byte a byte ao de antes.
4. Cada resposta registra as versões usadas (`uso.ia_regras_versao`, `ia_segmento`, `ia_segmento_versao`).
5. Rota da equipe `GET /api/atendimento/numeros/{numero_id}/contexto`: os blocos como a IA recebe, mais as versões.
6. `PublicacaoDasCamadas`: publicar uma versão nova (a base das rotas da I2), com motivo obrigatório; sem rota nesta entrega.

### I2 — Configurações da IA no admin
Menu da equipe Configurações › IA com três abas (Regras fixas, Modelos de segmento, Ajustes padrão): texto com contador, salvar rascunho, ver prévia, publicar (motivo, aviso "Vale para todos os clientes imediatamente"), histórico com diferença e "Voltar para esta versão" (publica uma versão nova igual à escolhida); modelos de segmento com mesmo fluxo e quantos clientes usam; ajustes padrão (modelo de IA, limite diário, tempos, respostas por hora, turnos); confirmação ao publicar modelo com `[...]`. Só administrador publica (403 para os demais).

### I3 — Agente do cliente e IA (avançado) na ficha
Na aprovação o agente do número nasce do modelo publicado (copia instruções, seções de base, retomadas e mensagem, e grava a versão); bloco "IA (avançado)" na ficha (prévia, instruções e base editáveis pela equipe, ajustes próprios × padrão, "Modelo vN disponível" com diferença e "Aplicar" que só atualiza as seções que o cliente não mudou, histórico); a migração liga os números existentes ao segmento e à versão 1 sem mudar o texto que eles têm.

### I4 — Cadastro sem o passo 3 e a base no painel
Formulário de ativação sem o passo "Serviços" ("Como conheceu" no fim do passo 2, versão do formulário sobe); respostas antigas vão para as seções da base na aprovação e por migração, sem sobrescrever o que o cliente escreveu; o horário do cadastro vai para "Outras informações" enquanto não houver grade; etapa "O que a IA sabe" em Configurar a IA com as seções guiadas (placeholder do segmento, contador, "Salvar"); D7 (a IA não responde sem "Serviços e preços" e o Início aponta o passo); a aprovação da equipe mostra "Base da IA: preenchida / não preenchida".

## Fora do escopo
- Vários agentes por cliente e mais de um número (em espera); conversa de teste com a IA dentro do painel; mudar o modelo de IA por conversa; renomear `nichos`/`nicho` no código.
- Na I1: telas (I2 e I3), rotas de publicação, papel de administrador, aplicar o modelo do banco a um número (a I3 troca `AplicacaoDoModelo`, que ainda copia dos arquivos), seções guiadas de base (I4), ligar os números existentes a um segmento (I3: ligar mudaria o prompt de quem ainda não tem regras do segmento).
- Textos de "clínica" nos arquivos e na carga: a spec N os troca, publicando uma versão nova (não editando a V34).

## Arquivos e interfaces
- Migração `V34__ia_em_camadas.sql` (rótulo 34 no `Dockerfile`, elo `34) echo 33` em `deploy/vps/atualizar-java.sh`, `MIGRACOES_RESERVADAS={33}` em `deploy/tests/test_flyway_no_rollback.py`).
- `base/equipe/ia/{CamadasDaIa,PublicacaoDasCamadas}` (todo o SQL do schema `equipe`); `atendimento/camadas/{ContextoDaIa,MontagemDoContexto,PreviaDoContextoController}`; `atendimento/IaNaNuvem` (`montarSystem` com o texto das regras fixas, `chamar` pela montagem); `atendimento/nicho/RegrasDoNicho` (lê o segmento do banco; `doNumeroComVersao`); `custos/RegistroDeUso` (versões em `uso`).
- Rota: `GET /api/atendimento/numeros/{numero_id}/contexto` (função `atendimento_config`, ver; só equipe, 403 para o usuário do cliente) em `docs/contrato/openapi-atendimento.json`, no catálogo de permissões e em `rotas-entre-clientes.json` (`por_id`).
- Tabelas: `equipe.ia_regras_fixas_versao(versao, texto, publicado_em, publicado_por, motivo)`; `equipe.ia_modelo_segmento_versao(segmento, versao, nome, regras, instrucoes, base_secoes jsonb, retomadas jsonb, mensagem_transferencia, ajustes jsonb, publicado_em, publicado_por, motivo)`; `equipe.ia_rascunho(camada, conteudo jsonb, base_versao, atualizado_em, atualizado_por)`. Funções `equipe.ia_regras_fixas_publicada()` e `equipe.ia_segmento_publicado(segmento)`.

## Critérios de aceite
- **CAI1.1** Com a carga inicial, o `system` enviado à IA é idêntico ao de antes da mudança (teste de ouro).
- **CAI1.2** Publicar uma versão nova das regras fixas muda o contexto de todos os números na resposta seguinte; a anterior continua no histórico.
- **CAI1.3** Cada pedido à IA registra as versões de regras fixas e do segmento usadas.
- **CAI1.4** A prévia do contexto de um número (equipe) é o que a IA recebe, com as versões; o usuário do cliente não alcança (403).
- **CAI1.5** As tabelas das camadas só abrem na camada da equipe, as versões só aceitam inclusão, e a imagem anterior sobe sobre o banco na V34.
- **CAI2.1** Só administrador publica; membro sem o papel vê e não publica (403).
- **CAI2.2** Publicar exige motivo; "Voltar para a versão 2" cria a versão N+1 com o texto da 2.
- **CAI2.3** Publicar modelo com `[` `]` pede confirmação.
- **CAI2.4** Cada camada tem um ícone "i" de ajuda (botão com `aria-label`, abre ao focar ou tocar, fecha com Esc) em Configurações da IA e na ficha › IA (avançado), explicando o que vale na hora e o que só chega pelo Aplicar; os ajustes padrão dizem que ainda não são aplicados aos números. O diálogo de publicar o modelo diz o mesmo. Catálogo de ajuda (`ia.camada.*`).
- **CAI2.5** (V38) O dono liga ou desliga, com motivo, a permissão "pode publicar a IA" de um membro (tela Membros da equipe; desligada por padrão). Com ela ligada o membro faz o que o dono faz nas rotas de Configurações › IA, o histórico mostra quem publicou e a mudança fica registrada (quem, quando, por quê); desligada, volta a 403 `administrador`; o membro não liga a própria; usuário de cliente recebe 403 `master`.
- **CAI3.1** Aprovar um cadastro cria o agente do número a partir do modelo publicado e grava a versão.
- **CAI3.2** Modelo publicado em versão nova: a ficha mostra a diferença; "Aplicar" atualiza só as seções que o cliente não mudou.
- **CAI3.3** A prévia do contexto na ficha é igual ao que a IA recebe.
- **CAI4.1** O cadastro tem dois passos mais os termos; "Como conheceu" está no passo 2 e é opcional.
- **CAI4.2** Respostas antigas de serviços e perguntas aparecem na base do cliente aprovado sem apagar nada escrito.
- **CAI4.3** Sem "Serviços e preços", a IA não responde e o Início aponta para "Contar à IA sobre o seu negócio"; preenchendo, a IA passa a responder.
- **CAI4.4** As seções salvas aparecem no bloco `<base_de_conhecimento>` na ordem definida.

## Testes exigidos
- CAI1.1 → `IaEmCamadasTest` (system byte a byte contra o texto de antes, sem e com segmento) e `MigracaoDaV34Test` (carga = arquivos e constante); os testes do oráculo Python (`NuvemTest`, `IaNaNuvemComNichoTest`) seguem verdes.
- CAI1.2, CAI1.3 → `IaEmCamadasTest` (integração com PostgreSQL: publicar, resposta seguinte, histórico, linha em `uso`, recusa sem motivo).
- CAI1.4 → `IaEmCamadasTest` (prévia = pedido; 401/403/404/422).
- CAI1.5 → `MigracaoDaV34Test` (RLS, inclusão, funções), `VoltaDaV34ParaV33Test`, `CamadaDaEquipeNoBancoTest`, `CatalogoDoIsolamentoTest`, `CamadaDaEquipeNoFonteTest`, contrato, golden e isolamento das rotas.
- CAI2.x → integração das rotas da equipe (papel, motivo, volta de versão) e specs do Angular; CAI3.1, CAI3.2, CAI4.2 → integração com PostgreSQL; CAI4.1, CAI4.3, CAI4.4 → specs da ativação, do Início e de Configurar a IA e integração do "não responde sem base".

## Verificação ponta a ponta
- Testes focados da entrega, `spotless:apply`, job "avisos" (Error Prone/NullAway) sem aviso novo; a suíte completa roda na CI (e `python scripts/suite.py` antes do PR).
- Depois do deploy da I1: a IA responde igual (mesmo `system`); `GET /api/atendimento/numeros/{id}/contexto` com a equipe mostra as regras de hoje; `uso` ganha as versões.
- Depois da I2 (Configurações › IA): conferir as regras fixas e o modelo de estética, publicar uma versão de teste com uma frase marcada, ver na prévia e voltar à anterior. Depois da I4: cadastro em dois passos e a IA respondendo com os serviços preenchidos.

## Riscos
- Regra fixa errada derruba todos os clientes de uma vez: por isso rascunho, prévia, motivo, papel e volta de versão (I2).
- Mudar regras fixas invalida o cache de prompt de todos: o primeiro pedido de cada número custa mais uma vez; não publicar várias vezes seguidas.
- A V34 só fecha a cadeia de volta (`34) echo 33`) quando a V33 da spec D entrar; a D1 precisa entrar antes de a V34 ir para produção ou o elo muda.
