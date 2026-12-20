# ADR-017 — Canal oficial da Meta (WhatsApp Cloud API) como segundo canal do número

- **Status:** Aceita (spec META, `docs/specs/meta-whatsapp-oficial.md`, lote 1 — fundação, 2026-12-20).
- **Decide:** como o canal oficial convive com a Evolution, onde moram as credenciais e como o isolamento e a ausência de rede nos testes ficam garantidos.

## Contexto

Todo número fala hoje pelo WhatsApp não oficial (Evolution), com risco de banimento. Queremos que cada número do perfil ATENDIMENTO possa falar pela Cloud API da Meta, sem mudar
o agente, a agenda nem o painel. A Cloud API não tem grupos, só envia texto livre na janela de 24 h (fora dela, só template aprovado) e entrega o webhook assinado por app.

## Decisão

1. **Canal por número, atrás de `CanalDoNumero`.** `numero.canal` (`evolution` padrão | `meta`) e `numero.meta_phone_number_id` (único global, resolve o webhook como a `instancia`).
   Só o perfil ATENDIMENTO pode ser `meta`. Nada fora do pacote `canal/` sabe qual canal está em uso, exceto onde a capacidade difere (grupos, janela de 24 h).
2. **Credenciais por cliente, cifradas.** `numero_meta` (1:1 com `numero`, com `tenant_id` e RLS ligada e forçada): `phone_number_id`, `waba_id`, `token_cifrado`, `token_expira_em`,
   `display_phone`, `verificado_em`. A cifra é a `CifraDaMeta`: AES-256-GCM, IV novo de 12 bytes a cada gravação, Base64 de IV ‖ cifrado ‖ tag (o formato da `CifraDoGateway`),
   com a chave `META_CHAVE_CIFRA` (32 bytes em Base64, só no `.env`). O token nunca sai em resposta, log, prompt ou erro: a API devolve só `token_configurado` e os 4 últimos
   caracteres. `META_CHAVE_CIFRA` entra no `MascaraDoRegistro`; `META_APP_SECRET` e `META_WEBHOOK_VERIFY_TOKEN` já caem nos sufixos `_SECRET` e `_TOKEN`.
3. **Resolução do cliente no webhook** pela função `SECURITY DEFINER` `cliente_do_phone_number_id(text)` (V58), com o mesmo dono (`${usuario_resolvedor}`, `BYPASSRLS`) e a mesma
   forma da `cliente_da_instancia` (V6): devolve só o `tenant_id`; o papel só lê a coluna `meta_phone_number_id` de `numero`.
4. **Configuração** em `MetaProperties` (`assistente.meta.*`: `ativo` = `META_ATIVO`, padrão `false`; `graph-url` = `META_GRAPH_URL`, padrão `https://graph.facebook.com`; `graph-versao` =
   `META_GRAPH_VERSAO`, padrão `v27.0`). Os segredos de app (`META_APP_ID`, `META_APP_SECRET`, `META_WEBHOOK_VERIFY_TOKEN`, `META_CHAVE_CIFRA`) vêm crus pelo `Segredos`.
5. **Nenhum teste fala com a Meta.** Trava absoluta, como a da Evolution em `Canais`: no profile `test`, `assistente.meta.graph-url` fora do loopback derruba a subida (a mensagem não
   cita segredo). `SemRedeTest` e `application-test.yml`/`application.properties` de teste cobrem a URL nova; a Graph API dos testes é uma `GraphApiFalsa` no loopback.
6. **Migração só aditiva (V58):** a imagem anterior não conhece as colunas nem as tabelas e segue funcionando; toda tabela nova tem `tenant_id` e a política `isolamento_por_cliente`
   (ADR-014). Tabelas: `numero_meta`, `meta_template_estado`, `meta_status_mensagem`, `meta_custo_diario`; coluna `conversa.ultima_entrada_em` para a janela de 24 h.

## Consequências

- Os lotes seguintes (webhook, canal de saída, janela e templates, painel) constroem sobre estas tabelas e esta configuração sem nova migração prevista.
- Grupos ficam indisponíveis em número `meta` (decisão D9 da spec); o substituto é uma spec seguinte.
- Com `META_ATIVO=false` nada novo roda: sem rotas da Meta, sem chamada à Graph API.
