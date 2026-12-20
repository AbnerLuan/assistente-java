# META — WhatsApp oficial (Cloud API da Meta) como segundo canal do número

> Pedido do dono (20/12/2026): integrar a API oficial do WhatsApp (WhatsApp Business Cloud API da Meta) no Deu Retorno.
> A conta Business da Meta já existe (memória "Asaas e Meta prontos", 15/12). Esta spec é **só documento**: nada no
> código até ser aprovada. Lote 0 feito em 20/12 (itens conferidos no texto; sobra só o preço oficial de marketing em BRL). Pontos da API marcados *(a conferir na documentação da Meta)* precisam ser confirmados no
> Lote 0 antes de virarem código.

## Objetivo
Hoje todo número fala pelo WhatsApp não oficial (Evolution), com risco de banimento e sem garantia para vender ao
cliente. Queremos que cada número do perfil ATENDIMENTO possa falar pela API oficial da Meta, escolhida por número, sem
mudar o que o agente, a agenda e o painel fazem: o canal troca por trás de `CanalDoNumero`, o webhook da Meta entra na
mesma caixa do webhook de hoje, e o envio fora da janela de 24 h passa a ser por template aprovado.

## Decisões
- **D1 — Canal por número, atrás de `CanalDoNumero`.** `numero` ganha `canal text NOT NULL DEFAULT 'evolution'`
  (`'evolution' | 'meta'`). `Canais.doNumero` devolve `CanalEvolution` ou `CanalMeta` conforme a coluna. Nada fora do
  pacote `canal/` sabe qual canal está em uso, exceto onde a capacidade difere (D9 grupos, D6 janela). Recomendação
  aceita pela sessão.
- **D2 — Só o perfil ATENDIMENTO.** PESSOAL continua na Evolution (usa grupos e o número pessoal do dono). `canal =
  'meta'` em número do perfil PESSOAL é recusado (CHECK na aplicação, 422 `canal_indisponivel`).
- **D3 — Webhook da Meta único por app**, `GET/POST /webhook/meta`. GET responde o `hub.challenge` em texto puro só
  se `hub.mode=subscribe` e `hub.verify_token` = `META_WEBHOOK_VERIFY_TOKEN` (senão 403). POST confere
  `X-Hub-Signature-256` = `sha256=` HMAC-SHA256 do **corpo cru** com `META_APP_SECRET`, comparação em tempo constante.
  Assinatura inválida: descarta, loga só o motivo, e responde **200** (garantia 3, por analogia: o provedor nunca vê
  falha; não damos pista a quem forja). Assinatura válida: grava o corpo na caixa do webhook (`CaixaDoWebhook`, a
  mesma do "pelo menos uma vez" da V9) e responde 200 antes de processar. Resolução do cliente: pelo
  `entry[].changes[].value.metadata.phone_number_id` → `numero.meta_phone_number_id` (função `SECURITY DEFINER` igual à
  `cliente_da_instancia` da V6).
- **D4 — Idempotência pelo `wa_msg_id` (garantia 6).** O `messages[].id` da Meta (`wamid.…`) é o `wa_msg_id`; entra nas
  mesmas tabelas com PK `(numero_id, wa_msg_id)`. Envio: o `messages[0].id` da resposta do `POST /{phone_number_id}/messages`
  é gravado em `mensagem_enviada` antes de soltar o lock (garantia 8). Status (`statuses[]`) também são idempotentes
  por `(wa_msg_id, status)`.
- **D5 — Envio:** texto (`type: text`), resposta citando (`context.message_id`, equivale à `Citacao`), mídia por link ou
  por upload (`POST /{phone_number_id}/media` → id), e "digitando" pelo indicador de digitação da Cloud API
  (conferido em 20/12: `POST /{phone_number_id}/messages` com `status: read`, `message_id` e `typing_indicator: {type: text}`;
  marca a última mensagem recebida como lida e some na resposta ou em 25 s). `digitando` exige o `wa_msg_id` da última
  recebida; sem ele, no-op com log de debug; sem repetição longa. `verificarWhatsapp` não existe na Cloud API: o canal Meta devolve o telefone normalizado
  como jid para todos (a Meta só diz que não tem WhatsApp no status `failed`, código 131026, "undeliverable": ambíguo, pode ser também termos não aceitos ou app velho; tratar como "não entregável (provavelmente sem WhatsApp)"; fora da janela de 24 h a Meta devolve 131047), e quem usa
  o resultado (ativação, importação de contatos) aceita isso.
- **D6 — Janela de 24 h.** A janela abre/renova com cada mensagem **recebida** do contato (guardada em
  `conversa.ultima_entrada_em`, que já pode ser derivada do histórico; coluna nova para consulta barata). Dentro dela:
  texto livre. Fora dela: **só template aprovado**. `CanalMeta.enviarTexto` fora da janela **não chama a Meta** e lança
  `ForaDaJanela` (exceção conhecida); quem envia proativamente (lembretes da agenda, confirmação, retorno, avisos do
  dia) passa a chamar `enviarTemplate(jid, template, parametros, conversaId)`. Na Evolution, `enviarTemplate` envia o
  texto renderizado do template (o mesmo texto que hoje), para o chamador ter um caminho só.
- **D7 — Templates:** catálogo nosso, em código (`TemplatesDoWhatsapp`: nome, idioma `pt_BR`, categoria, corpo com
  `{{1}}`…, mapa de parâmetros), um por tipo de envio proativo (lembrete de consulta, confirmação, retorno/falta, aviso
  de horário liberado da lista de espera). Os templates são criados **na WABA de cada cliente** pelo painel da equipe
  (botão "Enviar templates para aprovação" → `POST /{waba_id}/message_templates`) e o estado (`PENDING/APPROVED/
  REJECTED`) é lido de volta e guardado em `meta_template_estado`. Template não aprovado ⇒ envio proativo daquele tipo
  fica suspenso para aquele número, com aviso no painel (nunca cai para texto livre).
- **D8 — Mídia recebida:** o webhook traz o `media id`; `baixarMidia` faz `GET /{media-id}` (URL temporária) e depois
  `GET` da URL com o mesmo token (conferido: a URL expira em 5 min; baixar logo ao receber o webhook e, se expirou, pedir de novo pelo id). Para o canal Meta, a assinatura passa a
  receber um `JsonNode` com `{ "meta_media_id": ... }` montado pelo adaptador da entrada, sem mudar o tipo da interface.
- **D9 — Grupos não existem na Cloud API.** As funções que dependem de grupo — **agenda pelo grupo** (`AgendaPeloGrupo`,
  `EntradaDoGrupo`, `FerramentasDoGrupo`, `AvisoAoGrupoDaAgenda`, `GrupoDaAgendaController`, `LacoDoResumo`,
  `RecuperacaoDosComandosDoGrupo`) e os comandos do colaborador no grupo (`ComandosDoColaborador`) — ficam
  **indisponíveis** em número `meta`: o painel esconde a configuração de grupo e mostra o porquê; o backend recusa
  configurar grupo (422 `canal_sem_grupo`). **DECISÃO DO DONO (D9b):** o que substitui o grupo da equipe no número
  oficial? Recomendação: comandos do colaborador por **conversa individual** com o número (o colaborador cadastrado
  manda "agenda hoje" no privado) numa spec seguinte; nesta, só indisponibilidade explícita.
- **D10 — Credenciais por cliente cifradas.** Tabela `numero_meta` (1:1 com `numero`, com `tenant_id` e RLS):
  `phone_number_id`, `waba_id`, `token_cifrado` (token de usuário do sistema), `token_expira_em` (nulo = permanente),
  `display_phone`, `verificado_em`. Cifra AES-256-GCM no mesmo formato de `CifraDoGateway` (IV novo, Base64 de IV‖cifrado‖tag),
  com chave `META_CHAVE_CIFRA` no `.env` (32 bytes, Base64). O token **nunca** sai em resposta, log, prompt ou erro
  (garantia 4); a API devolve só `token_configurado: true` e os 4 últimos caracteres. Logs da Graph API mascaram
  `Authorization` e o `access_token` de query.
- **D11 — Segredos de app no `.env`:** `META_APP_ID`, `META_APP_SECRET`, `META_WEBHOOK_VERIFY_TOKEN`, `META_CHAVE_CIFRA`,
  `META_GRAPH_URL` (padrão `https://graph.facebook.com`), `META_GRAPH_VERSAO` (padrão `v27.0`, vigente desde 04/11/2026), `META_ATIVO` (padrão `false`). No profile `test`, `META_GRAPH_URL` só pode ser loopback (trava igual à da
  Evolution em `Canais`, e `SemRedeTest` passa a conferir).
- **D12 — DECISÃO DO DONO: onboarding.** Recomendação: **cadastro manual agora** (a equipe cola `phone_number_id`,
  `waba_id` e o token de sistema no painel da equipe, depois de criar o número na WABA do cliente ou na WABA do
  Deu Retorno), e **Embedded Signup como fase futura** (exige app verificado, Tech Provider/parceiro e revisão da Meta;
  ganha quando houver muitos clientes). Alternativa: uma WABA só do Deu Retorno com todos os números (mais simples de
  operar, mas os números ficam "nossos" e a cobrança da Meta vem toda para nós).
- **D13 — DECISÃO DO DONO: quem paga a Meta.** A Meta cobra por mensagem de template entregue (marketing, utilidade,
  autenticação) e, **desde 01/10/2026, também a de serviço e a de utilidade dentro da janela** (mesma tarifa de
  utilidade do país; grátis só a janela de anúncio click-to-WhatsApp). Brasil: utilidade/autenticação/serviço US$ 0,0068
  por mensagem (oficial, 01/07/2026); marketing ~R$ 0,32 (terceiros, **conferir na tabela BRL oficial**; tabela nova em
  01/01/2027). Exige forma de pagamento na WABA; faturamento em BRL disponível. Valores ficam parametrizáveis.
  Recomendação: **o cliente paga direto à Meta** (cartão do cliente na WABA dele) no início, e nós registramos a
  contagem por categoria (`meta_custo_diario`: número, dia, categoria, quantidade, vinda do `pricing` dos status) para
  mostrar no painel. Repassar no plano fica para quando houver volume.
- **D14 — Migração de um número da Evolution para a Meta.** O telefone sai do WhatsApp comum (o cliente apaga a conta
  do app ou o número é novo), é registrado na WABA (código SMS/voz, PIN de 2 etapas), a equipe cadastra as credenciais
  (D12), o sistema confere com `GET /{phone_number_id}` e envia os templates (D7). A virada (`canal` evolution→meta) é
  uma ação da equipe que: desconecta a instância da Evolution (sem apagar), troca a coluna, mantém `numero.id`,
  conversas e histórico (o `jid` continua `55…@s.whatsapp.net`; o adaptador da Meta converte `wa_id` ↔ jid). Volta é
  possível pela mesma ação. **DECISÃO DO DONO (D14b):** qual cliente/número é o piloto? Recomendação: um número de
  teste nosso (o número de teste da própria Meta, depois um chip nosso) antes de qualquer cliente.
- **D15 — Nenhum teste fala com a Meta.** `GraphApiFalsa` no loopback (como o `AsaasFalso`), com as rotas usadas e
  modo de falha. Nenhum teste envia WhatsApp real; a homologação real (Lote 6) só com o número de teste da Meta e
  destinatários de teste cadastrados nela, executada pelo dono.

## Escopo
1. Migração **V58** (`V58__canal_meta.sql`, número a reservar no merge): `numero.canal` (CHECK `evolution|meta`),
   `numero.meta_phone_number_id text UNIQUE`; tabelas `numero_meta`, `meta_template_estado`, `meta_status_mensagem`,
   `meta_custo_diario`, todas com `tenant_id` + RLS (ADR 014); `conversa.ultima_entrada_em timestamptz`; função
   `cliente_do_phone_number_id(text)` `SECURITY DEFINER`.
2. Pacote `canal/meta/`: `CanalMeta implements CanalDoNumero`, `ClienteGraphApi` (HTTP com prazos, token por número,
   mascaramento), `CifraDaMeta`, `JanelaDe24h`, `TemplatesDoWhatsapp`.
3. `CanalDoNumero` ganha `enviarTemplate(...)` (D6) e `capacidades()` (`grupos`, `verificarWhatsapp`, `janela24h`).
4. Webhook `GET/POST /webhook/meta` (D3) e adaptador `EntradaDaMeta` que converte `messages[]` no mesmo evento interno
   que a Evolution produz (texto, mídia, resposta/contexto, reação) e `statuses[]` em `meta_status_mensagem` +
   `meta_custo_diario`.
5. Chamadores proativos (agenda: lembrete, confirmação, avisos do dia; retorno; lista de espera) passam a usar
   `enviarTemplate`.
6. Painel da equipe: no número, seletor de canal, formulário de credenciais (D10/D12), "Conferir com a Meta",
   "Enviar templates", estado dos templates, ação "Virar para a Meta"/"Voltar para a Evolution" (D14). Painel do
   cliente: grupo indisponível (D9) e aviso de template pendente (D7).
7. Contrato `docs/contrato/openapi-atendimento.json` atualizado com as rotas novas; ADR 017 "Canal oficial da Meta".
8. `.env.exemplo` com as variáveis de D11 (sem valores).

## Fora do escopo
- Embedded Signup e Tech Provider (fase futura, D12).
- Substituto do grupo da equipe (D9b, spec seguinte).
- Repasse do custo da Meta no plano/Asaas (D13).
- Perfil PESSOAL na Meta.
- Botões interativos, listas, catálogo, Flows e chamadas de voz da Cloud API.
- Migrar números de clientes reais (só o piloto do D14b, pelo dono).

## Arquivos e interfaces
- `src/main/resources/db/migration/V58__canal_meta.sql` (número reservado).
- `canal/CanalDoNumero.java` (+ `enviarTemplate`, `capacidades`), `canal/Canais.java` (escolha por `numero.canal`,
  trava do loopback para `META_GRAPH_URL`), `canal/NumeroDoCanal.java` (+ `canal`, `metaPhoneNumberId`).
- Novos: `canal/meta/{CanalMeta, ClienteGraphApi, CifraDaMeta, JanelaDe24h, TemplatesDoWhatsapp, ForaDaJanela,
  MetaProperties}.java`; `webhook/meta/{WebhookDaMetaController, AssinaturaDaMeta, EntradaDaMeta, StatusDaMeta}.java`;
  `numeros/meta/{CredenciaisDaMetaController, VirarCanal}.java`.
- Rotas: `GET /webhook/meta`, `POST /webhook/meta` (públicas, fora do JWT); `PUT /api/equipe/numeros/{id}/meta`
  (credenciais; resposta sem token), `POST /api/equipe/numeros/{id}/meta/conferir`, `POST /api/equipe/numeros/{id}/meta/templates`,
  `GET /api/equipe/numeros/{id}/meta/templates`, `POST /api/equipe/numeros/{id}/canal` (`{"canal":"meta|evolution"}`).
- Graph API usada (versão em `META_GRAPH_VERSAO`): `POST /{phone_number_id}/messages`, `POST /{phone_number_id}/media`,
  `GET /{media_id}`, `GET <url da mídia>`, `GET /{phone_number_id}`, `POST/GET /{waba_id}/message_templates`,
  `POST /{waba_id}/subscribed_apps`.
- Teste: `src/test/java/.../canal/meta/GraphApiFalsa.java`, `application-test.yml` (`meta.graph-url` loopback).

## Critérios de aceite
- **CAMETA.1** Dado `META_ATIVO=true` e o verify token certo, quando a Meta chama `GET /webhook/meta?hub.mode=subscribe&hub.verify_token=…&hub.challenge=123`, então responde 200 com corpo `123`; token errado ou modo errado ⇒ 403 sem eco.
- **CAMETA.2** Dado um POST com `X-Hub-Signature-256` válido, então responde 200 e o corpo cai na caixa do webhook; com assinatura ausente/errada ou corpo alterado, responde 200, **não** grava nada e loga só o motivo (sem corpo, sem segredo).
- **CAMETA.3** Dado o mesmo `wamid` entregue duas vezes, então o agente responde uma vez só e há uma linha de entrada (garantia 6).
- **CAMETA.4** Dado um `phone_number_id` que não está em nenhum número, então 200 e descarte com log; dado o de um cliente, a mensagem só aparece nas consultas daquele `tenant_id` (RLS).
- **CAMETA.5** Dado número `canal='meta'` e contato com mensagem recebida há < 24 h, quando o agente responde, então `POST /{phone_number_id}/messages` com `type:text` é feito, o `wamid` devolvido é gravado em `mensagem_enviada` antes de soltar o lock (garantia 8).
- **CAMETA.6** Dado contato sem entrada há ≥ 24 h, quando algo chama `enviarTexto`, então nenhuma chamada à Graph API é feita e lança `ForaDaJanela`; quando o lembrete da agenda dispara, então sai `type:template` com o nome e os parâmetros do catálogo.
- **CAMETA.7** Dado template do tipo "lembrete" não aprovado no número, quando o lembrete dispara, então nada é enviado, o painel mostra "template pendente" e nunca há fallback para texto livre.
- **CAMETA.8** Dado número `canal='evolution'`, então o comportamento é idêntico ao de hoje (suíte e testes de contrato da Evolution verdes sem alteração); `enviarTemplate` envia o texto renderizado.
- **CAMETA.9** Dada mensagem de imagem/áudio recebida pela Meta, quando o fluxo pede a mídia, então `GET /{media_id}` e o download da URL são feitos com o token do número e os bytes chegam ao transcritor/visão como hoje.
- **CAMETA.10** Dados status `sent/delivered/read/failed` de um `wamid` enviado, então `meta_status_mensagem` registra cada um uma vez; `failed` registra o código de erro; o `pricing.category` alimenta `meta_custo_diario`.
- **CAMETA.11** Dadas credenciais salvas, então o banco guarda só o token cifrado (AES-GCM, IV distinto por gravação), nenhuma resposta da API, log ou mensagem de erro contém o token (teste varre logs capturados e respostas), e a leitura devolve só `token_configurado` e os 4 últimos.
- **CAMETA.12** Dado número em perfil PESSOAL, quando a equipe tenta `canal=meta`, então 422 `canal_indisponivel`.
- **CAMETA.13** Dado número `meta`, quando se tenta configurar o grupo da agenda, então 422 `canal_sem_grupo`, e o painel mostra a função indisponível com o motivo.
- **CAMETA.14** Dado número `evolution` com conversas, quando a equipe vira para `meta` (credenciais conferidas), então `numero.id`, conversas e histórico se mantêm, a instância da Evolution é desconectada (não apagada) e a próxima mensagem recebida pela Meta cai na mesma conversa (mesmo jid); a volta para `evolution` também preserva tudo.
- **CAMETA.15** Dado o profile `test`, quando `META_GRAPH_URL` não é loopback, então a subida falha; `SemRedeTest` cobre a nova URL.
- **CAMETA.16** "Conferir com a Meta" chama `GET /{phone_number_id}` e grava `display_phone` e `verificado_em`; token inválido (401/190 da Graph) ⇒ 422 `credencial_meta_invalida` sem ecoar a resposta da Meta.
- **CAMETA.17** `ContratoDasRotasAtendimentoTest` verde com as rotas novas em `openapi-atendimento.json`; o perfil PESSOAL não registra as rotas da Meta.

## Testes exigidos
- CAMETA.1, .2 → `WebhookDaMetaControllerTest` (MockMvc): challenge certo/errado; HMAC válido, ausente, de outro segredo, corpo alterado em 1 byte; comparação em tempo constante (`MessageDigest.isEqual`).
- CAMETA.3, .4 → integração (`TesteDeIntegracao`, PG de teste): entrega duplicada; dois clientes com RLS.
- CAMETA.5, .6, .7, .9, .16 → `CanalMetaTest` contra `GraphApiFalsa` (loopback): corpo exato do pedido, cabeçalho `Authorization` presente; janela com `Clock` fixo (23h59 x 24h00); falha 5xx/timeout = envio em dúvida como na Evolution.
- CAMETA.8 → suíte atual inalterada + teste de `enviarTemplate` no `CanalEvolution` (Evolution falsa).
- CAMETA.10 → `StatusDaMetaTest` com fixtures sintéticas de webhook (nenhum dado real).
- CAMETA.11 → `CifraDaMetaTest` (ida e volta, IV distinto, chave errada falha) + teste de vazamento varrendo log capturado e respostas.
- CAMETA.12, .13, .14, .17 → testes de controller e de contrato; .14 com Evolution falsa + GraphApiFalsa.
- CAMETA.15 → teste de subida com URL fora do loopback + `SemRedeTest`.
- Nenhum teste envia WhatsApp real nem fala com `graph.facebook.com`.

## Verificação ponta a ponta
- `python scripts/suite.py tudo` verde; `./mvnw.cmd -q -B test -Dtest=br.com.confirmia.assistente.canal.**.*Test -Dsurefire.failIfNoSpecifiedTests=false`.
- Smoke local: subir com `META_ATIVO=true` e `GraphApiFalsa`; `curl` no GET do challenge; POST assinado com um script de teste (HMAC com segredo de teste) → conversa aparece no painel; resposta do agente chega na `GraphApiFalsa`; screenshot do painel da equipe (credenciais mascaradas, templates, canal) e do cliente (grupo indisponível).
- Depois do deploy (com `META_ATIVO=false`): `/saude` ok, `GET /webhook/meta` com token errado = 403. Ligar `META_ATIVO`, configurar o webhook no app da Meta (URL `https://app.deuretorno.com.br/webhook/meta`) e conferir o challenge.
- Homologação real (Lote 6) **só pelo dono**: número de teste da Meta, destinatário de teste dele, uma mensagem de ida e volta e um template aprovado.

## Lotes de implementação
- **Lote 0 — Conferência (sem código):** confirmar na documentação da Meta os itens *(a conferir)*: versão da Graph, indicador de digitação, validade da URL de mídia, código de "sem WhatsApp", preços do Brasil por categoria; registrar em `docs/pendencias.md`. Dono responde D9b, D12, D13, D14b.
- **Lote 1 — Fundação:** V58, `MetaProperties`, `CifraDaMeta`, `numero_meta`, trava do loopback, `SemRedeTest`, ADR 017. (CAMETA.11, .15)
- **Lote 2 — Webhook de entrada:** GET/POST, assinatura, caixa, resolução por `phone_number_id`, `EntradaDaMeta`, status e custo. (CAMETA.1–.4, .10)
- **Lote 3 — Canal de saída:** `CanalMeta` (texto, citação, mídia, digitando), `Canais.doNumero` por coluna, `baixarMidia`. (CAMETA.5, .8, .9)
- **Lote 4 — Janela e templates:** `JanelaDe24h`, `enviarTemplate`, catálogo, chamadores proativos, envio/leitura de templates na WABA. (CAMETA.6, .7)
- **Lote 5 — Painel e operação:** credenciais, conferir, templates, virar canal, grupos indisponíveis, contrato. (CAMETA.12–.14, .16, .17)
- **Lote 6 — Homologação real (dono):** número de teste da Meta → piloto D14b.

Lotes 1 e 2 podem andar em paralelo ao 3 depois da V58; 4 depende de 3; 5 depende de 1–4.
