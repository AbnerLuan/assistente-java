# Spec LD: leads do site (formulário na LP, botão do WhatsApp e tela de leads da equipe)

> 2026-12-16. Escrita para o Claude Code rodar no `assistente-java` (Parte A) e no `assistente-lp` (Parte B, a página de venda em Astro, `C:\Git\pessoal\assistente-lp`). Base: `origin/main` do app em 16/12 (PR #148) e do site em 16/12 (PR #7). Origem: sugestão da Ju (formulário no estilo do iClinic), enxugada e aceita pelo Abner em 16/12.
>
> Trabalhe numa branch nova a partir da `main` atualizada (`git fetch` antes), uma por parte. Migração: use o próximo número livre **no momento do merge** (hoje a última é a V56). A Parte B só é publicada depois que a Parte A estiver na `main` do app, mas pode ser desenvolvida em paralelo contra o mock.

## Objetivo

Quem chega na página e ainda não quer se cadastrar sozinho tem dois caminhos para falar com a gente:

1. **Formulário curto** (nome, WhatsApp, tipo de negócio e, se quiser, quantas mensagens recebe por dia). O lead é **gravado no sistema antes** de abrir o WhatsApp: se a pessoa desistir na hora de mandar a mensagem, a Ju ainda tem o número para chamar.
2. **Botão direto do WhatsApp**, sem preencher nada, com uma mensagem pronta que diz de onde a pessoa veio.

A equipe vê e trabalha esses leads numa tela do painel (lista, filtros, status, anotação e "Abrir conversa").

## Decisões

| # | Decisão | Por quê |
|---|---|---|
| D1 | Campos: **nome**, **WhatsApp com DDD**, **tipo de negócio** (Estética/clínica, Marcenaria/planejados, Imobiliária, Outro) e **mensagens por dia** opcional (até 20, 20 a 50, mais de 50). Sem e-mail, ocupação, número de profissionais nem especialidade. | Dono de negócio pequeno desiste a cada campo a mais; a venda é pelo WhatsApp. |
| D2 | Os leads da Deu Retorno ficam na **camada da equipe** (`equipe.lead`, schema `equipe`, política `camada_da_equipe`), como `equipe.cadastro`. **Não** ganham `tenant_id`. | Lead não é dado de cliente nem de contato de cliente; é dado nosso, de controlador. Segue o padrão já usado no pré-cadastro (V17). |
| D3 | A página chama **o próprio domínio** (`POST https://deuretorno.com.br/api/site/lead`) e o Caddy do site repassa só essa rota para `atendimento:8000`. Sem CORS. | A CSP do site já tem `connect-src 'self'`; não abre o app para outro domínio. O Caddy é o mesmo container (o site é importado de `/opt/caddy-sites`). |
| D4 | Anti-spam sem captcha: **isca** (campo escondido, mesmo padrão de `ModelosDaConta.iscaPreenchida`), **limites de taxa no banco** reaproveitando `LimitesDeTaxa`/`equipe.tentativa` (IP e número só em HMAC), corpo de no máximo 4 KB, e **resposta sempre igual** (`202 {"ok": true}`), inclusive para isca e número repetido. | Captcha custa conversão e exige terceiro na política; o padrão do cadastro já resolve. |
| D5 | **A pessoa nunca fica presa no formulário.** Gravou, deu erro, deu 429 ou passou de 3 s: a página abre o WhatsApp do mesmo jeito, com os dados na mensagem. | O WhatsApp é o objetivo; a gravação é seguro. Se o app estiver em manutenção, o lead ainda chega pela mensagem. |
| D6 | O WhatsApp abre **na mesma aba** (`location.assign`), nunca com `window.open` depois do `await`. | O navegador bloqueia janela aberta depois de uma espera (bloqueio de pop-up), principalmente no celular. |
| D7 | Base legal: procedimentos preliminares a contrato, a pedido do titular (LGPD art. 7º, V). **Sem caixa de "aceito"**: só o texto informativo com link para a Política. | A Política v4 já prevê "Visitante do site ... se você preencher um formulário, nome, e-mail, telefone e nome da empresa" (§2.1). Uma caixa a mais derruba conversão sem ganho jurídico. |
| D8 | **Retenção**: lead que não virou cliente é apagado **12 meses** depois da última atualização. Isso entra na Política (versão 5, linha nova na tabela do §6), `exige_novo_aceite: false`. | Hoje a tabela de prazos não tem linha para contato do formulário. |
| D9 | Número repetido em 24 h **não cria linha nova**: atualiza o lead existente (dados novos, `envios + 1`, volta para o topo da lista). Depois de 24 h, se o lead anterior estiver `perdido` ou `virou_cliente`, cria um novo; se estiver `novo` ou `em_contato`, atualiza o mesmo. | Evita lista duplicada quando a pessoa clica duas vezes ou volta no dia seguinte. |
| D10 | A IA **não manda a primeira mensagem** para o número digitado. A "prova do produto" (resposta da própria IA em menos de 1 minuto) vem na **Fase 2**, pelo caminho de entrada: o lead manda a mensagem e a IA responde. Ver seção "Fase 2". | Mandar a primeira mensagem para um número que qualquer um pode digitar, pela Evolution, arrisca o bloqueio do número e mensagem para terceiro que não pediu. Também esbarra na regra 2 do cofre (nenhuma automação de WhatsApp para prospecção). |

## Parâmetros

Valores propostos. Use-os e liste no PR; se o Abner trocar, é só editar a configuração antes do merge.

| # | Parâmetro | Proposto | Observação |
|---|---|---|---|
| P1 | Número de destino do formulário e do botão | `5542999332773` (o `whatsappSuporte` de hoje) num campo novo `site.empresa.whatsappVendas` | Na Fase 2 passa a ser o número atendido pela IA. **Abner/Ju confirmam qual número a Ju usa para vender.** |
| P2 | Lugar na página | Bloco novo **"Prefere conversar antes de testar?"** logo depois da seção Plano, mais o link "Falar no WhatsApp" no Fechamento. O botão principal (coral) continua sendo o cadastro de 30 dias; formulário e botão do WhatsApp são secundários. | Regra da marca: um botão coral por tela. **Abner confirma** se o cadastro continua sendo a ação principal. |
| P3 | Mensagem do formulário | `Oi! Sou {nome}, tenho {tipo de negócio}. Deixei meu contato no site da Deu Retorno e quero saber mais.` (+ ` Recebo {faixa} mensagens por dia.` se preenchido) | O texto "Deixei meu contato no site" identifica a origem. |
| P4 | Mensagem do botão direto | `Oi! Vim pelo site da Deu Retorno e quero saber mais.` | Diferente da P3, para a Ju saber que não há ficha. |
| P5 | Limites | 5 por hora por IP; 3 por dia por número; 200 por dia no total (no estouro, um e-mail por dia à equipe, como o `limite-cadastros`) | Acima disso, `202` igual e nada é gravado (D4). |
| P6 | Aviso de lead novo | E-mail à equipe a cada lead novo (`EnvioDeEmail.avisarAEquipe`), com nome, tipo de negócio, faixa e o link da tela. **Sem** o número no e-mail (fica só no painel). | Velocidade importa: a Ju precisa ver em minutos. Aviso por WhatsApp para a Ju fica para a Fase 2. |
| P7 | Texto da LGPD | `Usamos seus dados só para falar com você sobre a Deu Retorno. Veja a Política de privacidade.` (link para `/privacidade/`) | Logo abaixo do botão de enviar, letra pequena. |
| P8 | Prazo de retenção (D8) | 12 meses | Muda a Política (v5). |

## Escopo

### Parte A: `assistente-java`

**LD1. Tabela `equipe.lead`** (migração nova, só acrescenta; compatível com a imagem anterior)

| Coluna | Tipo | Regra |
|---|---|---|
| `id` | bigint identity | |
| `nome` | text | 2 a 60 caracteres depois do `strip`; sem `http`, `www.` ou `<` |
| `whatsapp` | text | só dígitos, com 55 e DDD: `55` + DDD válido + 8 ou 9 dígitos |
| `nicho` | text | `estetica`, `marcenaria`, `imobiliaria`, `outro` |
| `volume` | text null | `ate_20`, `20_50`, `mais_50` |
| `pagina` | text | caminho da página de origem (`/estetica/`), até 100 |
| `campanha` | jsonb | só as chaves `utm_source`, `utm_medium`, `utm_campaign`, `utm_content`, `utm_term`, `fonte` (cada valor até 100); `fbclid`/`gclid` **não** são guardados, só viram `fonte` (`meta`/`google`) |
| `status` | text | `novo`, `em_contato`, `virou_cliente`, `perdido` |
| `motivo_perda` | text null | `sem_resposta`, `sem_interesse`, `preco`, `fora_do_perfil`, `pediu_para_nao_contatar`, `outro`; obrigatório quando `perdido` |
| `nota` | text null | até 500 |
| `envios` | int | começa em 1 (D9) |
| `politica_versao` | text | versão da Política mostrada (vem da LP) |
| `criado_em`, `atualizado_em` | timestamptz | pelo `Clock` |
| `primeiro_contato_em` | timestamptz null | primeira vez que saiu de `novo` |
| `atualizado_por` | bigint null | usuário da equipe |

Índices em `(status, atualizado_em)` e `(whatsapp)`. RLS: `ENABLE` + `FORCE` + política `camada_da_equipe`, igual a `equipe.cadastro`. **Nenhum IP é guardado no lead** (o IP só existe em HMAC em `equipe.tentativa`, que já expira em 24 h).

**LD2. Rota pública `POST /api/site/lead`** (`@SoNoAtendimento`, `@SemSessao`, `@ComCorpoJson`; **não** depende de `assistente.conta.cadastro-aberto`; chave própria `assistente.site.leads-ligado`, padrão `true`, desligada = `404`)
- Corpo: `{"nome", "whatsapp", "nicho", "volume"?, "pagina", "campanha"?, "politica_versao", "site"}` (`site` é a isca: preenchida, responde `202` e não grava).
- Normaliza o WhatsApp: tira tudo que não é dígito, aceita com ou sem `55`, confere o DDD numa lista fixa dos DDDs brasileiros, aceita 8 ou 9 dígitos depois do DDD.
- Ordem: isca, validação (`422` no formato de hoje, `loc`/`msg`), limites (P5), gravação ou atualização (D9) numa transação, aviso por e-mail em segundo plano (P6). Resposta `202 {"ok": true}` em todos os caminhos menos `422` e `404`.
- Nenhum nome, número ou IP em log; o log diz só `lead gravado id=N` ou `lead atualizado id=N`.
- `docs/contrato/openapi-atendimento.json` atualizado; rota em `CatalogoDePermissoes` como pública.

**LD3. Rotas da equipe** (`@ExigePermissao(funcao = EQUIPE)`, na lista `SO_EQUIPE`, `master` recebe `403` como nas outras)
- `GET /api/equipe/leads?status=&nicho=&dias=&busca=&pagina=` : lista paginada (50), mais nova primeiro por `atualizado_em`; `busca` procura no nome e no número (só dígitos). Cada lead vem com `link_conversa` (o mesmo link da rota `abrir-conversa`). Devolve também `novos` (contagem de `status = novo`) para o menu.
- `PATCH /api/equipe/leads/{id}` : muda `status`, `motivo_perda`, `nota`. `perdido` sem motivo = `422`. Primeira saída de `novo` grava `primeiro_contato_em`.
- `POST /api/equipe/leads/{id}/abrir-conversa` : devolve o link `https://wa.me/<numero>?text=<mensagem sugerida>` e, se o status for `novo`, muda para `em_contato` (com `primeiro_contato_em`). Mensagem sugerida: `Oi, {nome}! Aqui é a Ju, da Deu Retorno. Vi que você deixou seu contato no site. Posso te contar em 2 minutos como funciona?` (o nome da pessoa da equipe vem do usuário logado). **Quem envia é a pessoa da equipe, no WhatsApp dela**: a rota só monta o link.
- `POST /api/equipe/leads` : cadastra um lead à mão (mesmos campos e validação), para quem chamou pelo botão direto. `pagina = "manual"`.
- `DELETE /api/equipe/leads/{id}` : apaga de vez (pedido do titular, LGPD art. 18). Só administrador. Grava na auditoria quem apagou e quando, sem nome nem número.
- Toda mudança vai para a auditoria da equipe que já existe.

**LD4. Tela "Leads do site"** (`frontend/src/app/equipe/leads/`, rota `/admin/equipe/leads`, item no grupo "Deu Retorno" do menu, logo abaixo de "Cadastros", com o número de `novos` ao lado como o contador de "Esperando a equipe")
- Lista com: quando (relativo: "há 5 min", "ontem"), nome, WhatsApp formatado `(42) 99999-9999`, tipo de negócio, mensagens por dia, status (etiqueta colorida), origem (`fonte` / `utm_campaign` ou "manual"), e a nota cortada.
- Filtros: status (padrão: `novo` + `em_contato`), tipo de negócio, período (7, 30, 90 dias, tudo) e busca. Os filtros ficam na URL.
- Ações na linha: **Abrir conversa** (o link `wa.me` já vem na lista, campo `link_conversa`, e abre em nova aba no próprio clique, sem esperar a API, para não cair no bloqueio de pop-up; a chamada à rota `abrir-conversa` sai em paralelo só para mudar o status), **mudar status** (com motivo quando perdido), **anotar**, e no menu "…" **Apagar** (só administrador, confirmação dizendo que não tem volta).
- Botão "Cadastrar lead" (formulário igual ao da LP, para o botão direto).
- Estado vazio: "Nenhum lead ainda. Quem preencher o formulário do site aparece aqui."
- Temas claro e escuro; no celular (390 px) vira cartão por lead, com "Abrir conversa" como botão principal do cartão.

**LD5. Retenção e Política**
- Tarefa diária (mesmo agendador das outras limpezas): apaga `equipe.lead` com `status` em (`perdido`, `novo`, `em_contato`) e `atualizado_em` há mais de 12 meses (P8). `virou_cliente` também sai depois de 12 meses: a partir daí os dados vivem no cliente.
- `termos/privacidade/5.md` a partir da v4: linha nova na tabela do §6, `Contato deixado no formulário ou no botão do site | 12 meses sem virar cliente; depois é apagado`, e no §2.1 trocar "nome, e-mail, telefone e nome da empresa" por "nome, WhatsApp, tipo de negócio e quantas mensagens recebe por dia". `manifesto.json` com `sha256` novo e `exige_novo_aceite: false`. `PublicacaoDosTermosTest` verde.

### Parte B: `assistente-lp`

**LD6. Configuração** (`src/config.ts`): `site.empresa.whatsappVendas` (P1) e, por nicho, `contato: { ligado: true }`. Campo vazio = bloco some (regra do site).

**LD7. Bloco do formulário** (`src/components/secoes/Contato.astro` + `src/scripts/contato.ts` + lógica pura em `src/lib/contato.ts`)
- Título "Prefere conversar antes de testar?", linha de apoio, e os campos da D1. **Tipo de negócio vem marcado pelo nicho da página** (na `/estetica/`, "Estética/clínica").
- Botão de enviar secundário (petróleo), texto "Chamar no WhatsApp". Abaixo, o texto da P7.
- Máscara do WhatsApp enquanto digita; erro em português, na linha do campo, sem apagar o que foi digitado.
- No envio: `fetch('/api/site/lead', { method: 'POST', keepalive: true })` com os campos, `pagina`, `campanha` (de `origemDaVisita` + UTMs de `PARAMETROS_REPASSADOS`, sem `fbclid`/`gclid`), `politica_versao` (de `site.juridico`) e a isca. Espera **até 3 s** (`AbortController`); em qualquer resultado, `location.assign(wa.me/<whatsappVendas>?text=<P3>)` (D5, D6).
- Isca: campo `site` fora da tela (não `display:none`), `tabindex=-1`, `autocomplete=off`, `aria-hidden`.
- Medição (só se ligada e com o consentimento que já existe): evento Umami `lead_formulario` com `nicho` e a origem; Pixel `Lead` só se o pixel estiver ligado e aceito. Nada de nome ou número na medição.

**LD8. Botão direto do WhatsApp** (`src/components/BotaoWhatsapp.astro`)
- "Falar no WhatsApp" no bloco da LD7 (abaixo do formulário: "Não quer preencher? Fale direto.") e no Fechamento.
- Link `wa.me/<whatsappVendas>?text=<P4>`; evento Umami `lead_whatsapp_direto`.
- Visual: botão contornado, ícone monocromático na cor do texto. **Sem verde do WhatsApp** (manual da marca).

**LD9. Caddy do site** (`deploy/deuretorno.caddy`): antes do `file_server`,
```
@lead path /api/site/lead
handle @lead {
	request_body {
		max_size 4KB
	}
	reverse_proxy atendimento:8000
}
```
A CSP não muda. `caddy validate` antes do reload (regra do arquivo). Confirmar que o app recebe o IP real pelo `X-Forwarded-For` (`server.forward-headers-strategy=native`, só proxy em rede privada).

**LD10. Testes e build**: `scripts/verificar-dist.ts` continua recusando texto de espaço reservado; o build falha se `contato.ligado` estiver ligado e `whatsappVendas` vazio.

## Fora do escopo

- **A IA mandar a primeira mensagem** para o lead (D10).
- Aviso de lead novo por WhatsApp para a Ju (Fase 2).
- Ligar o lead à conversa e ao cadastro automaticamente (Fase 2).
- Exportar CSV, funil e relatórios de leads.
- E-mail, CNPJ ou dados do negócio no formulário.
- Página inicial e páginas de marcenaria e imobiliárias (o bloco já nasce pronto para elas).
- Publicar a LP (segue o `deploy/checklist-publicacao.md`; `site.indexar` continua `false`).

## Fase 2 (opcional, registrar; não implementar nesta spec)

**A IA da Deu Retorno responde o lead em menos de 1 minuto.** Faz sentido e é a melhor prova de venda, **desde que seja pelo caminho de entrada**:
1. O número de destino (P1) vira um número **dedicado à venda**, conectado ao sistema na conta da instalação (a "demonstração"), com o agente configurado a partir do prompt da IA de vendas do playbook (`20-Vendas/playbook/`).
2. O lead manda a mensagem pronta (P3 ou P4); a IA responde em até 1 minuto, tira dúvidas, qualifica e passa para a Ju (fila "Esperando a equipe").
3. O sistema liga a conversa ao lead pelo número e a tela de leads mostra "Conversou com a IA" e o link da conversa.
4. Aviso de lead novo por WhatsApp para a Ju (mensagem do sistema para o número dela, não para o lead).

Riscos da Fase 2: usar a Evolution (API não oficial) no número de vendas arrisca o bloqueio dele, então use um número que não seja o pessoal da Ju; e a IA de vendas fala em nome da empresa, então o prompt passa pela revisão do Abner antes. Quando a migração para a API oficial da Meta acontecer, esse número é um dos primeiros a ir.

## Arquivos e interfaces

**`assistente-java`**
- `src/main/resources/db/migration/V<próximo>__leads_do_site.sql`
- `src/main/java/br/com/confirmia/assistente/equipe/leads/` (novo subpacote): `LeadsDoSiteController` (rota pública), `LeadsDaEquipeController`, `LeadsDoSite` (regras: normalização, D9, limites), `ModelosDosLeads` (leitura e validação do corpo), `infra/RepositorioDeLeads`, `LimpezaDosLeads`.
- `base/equipe/provisionamento/LimitesDeTaxa`: tipos novos `lead-ip`, `lead-numero`, `lead-dia`.
- `base/email/ModelosDeEmail`: `leadNovo(...)` e `limiteDeLeads(...)`.
- `base/seguranca/CatalogoDePermissoes`: rotas novas.
- `docs/contrato/openapi-atendimento.json`.
- `src/main/resources/termos/privacidade/5.md`, `termos/manifesto.json`.
- `frontend/src/app/equipe/leads/` (`leads.page.ts`, `leads.service.ts`, `lead-novo.ts`), `app.routes.ts`, `shell.ts` (menu e contador), `core/api.ts` (tipos).
- `docs/pendencias.md`: decisões tomadas na implementação.

**`assistente-lp`**
- `src/config.ts`, `src/lib/tipos.ts`, `src/lib/contato.ts`, `src/scripts/contato.ts`, `src/components/secoes/Contato.astro`, `src/components/BotaoWhatsapp.astro`, `src/pages/estetica/index.astro`, `src/components/secoes/Fechamento.astro`, `deploy/deuretorno.caddy`, `scripts/verificar-dist.ts`.
- `npm run termos -- ../assistente-java` depois do LD5 na `main` do app (Política v5 na cópia do site).
- `docs/pendencias.md`.

## Critérios de aceite

**Rota pública (LD2)**
- **CALD.1** Corpo válido grava um lead `novo`, `envios = 1`, com `campanha` só com as chaves permitidas, e responde `202 {"ok": true}`.
- **CALD.2** WhatsApp em `(42) 99999-9999`, `42999999999`, `+55 42 99999-9999` e `5542999999999` vira `5542999999999`. DDD inexistente (`20`), menos de 10 ou mais de 13 dígitos dá `422` com `loc` no campo `whatsapp`.
- **CALD.3** Nome vazio, com 1 caractere, com mais de 60 ou com `http` dá `422`. Nicho fora da lista dá `422`. Volume ausente grava `null`.
- **CALD.4** Isca preenchida: `202` e nada gravado.
- **CALD.5** Mesmo número em menos de 24 h: o mesmo lead é atualizado, `envios = 2`, `atualizado_em` novo; não cria linha (D9). Depois de 24 h com o anterior `perdido`: cria novo.
- **CALD.6** Sexta tentativa do mesmo IP na hora, quarta do mesmo número no dia, ou a 201ª do dia: `202` e nada gravado; o estouro do total manda **um** e-mail à equipe no dia.
- **CALD.7** Corpo acima de 4 KB é recusado sem gravar (`413` no app; o Caddy também corta).
- **CALD.8** Nenhum nome, número ou IP aparece no log da rota (teste com captura de log).
- **CALD.9** `assistente.site.leads-ligado=false`: `404`. Com o cadastro fechado (`cadastro-aberto=false`), a rota de lead continua funcionando.
- **CALD.10** Lead novo dispara o e-mail à equipe sem o número (P6); sem carteiro, o lead é gravado igual e a resposta é `202`.

**Equipe (LD3, LD4)**
- **CALD.11** `GET /api/equipe/leads` sem sessão: `401`; com sessão de cliente ou de acesso: `403`; com a equipe: lista paginada, mais nova primeiro, com `novos`.
- **CALD.12** Filtros por status, nicho, dias e busca (por nome e por número com ou sem máscara) devolvem só o que casa.
- **CALD.13** `PATCH` para `perdido` sem `motivo_perda`: `422`. A primeira saída de `novo` grava `primeiro_contato_em`; as seguintes não mudam.
- **CALD.14** `abrir-conversa` devolve `https://wa.me/55...?text=` com a mensagem sugerida codificada e muda `novo` para `em_contato`; em `perdido` não muda o status.
- **CALD.15** Cadastro manual grava com `pagina = "manual"` e passa pelas mesmas regras do CALD.2 e do CALD.3.
- **CALD.16** `DELETE` por quem não é administrador: `403`; pelo administrador: some do banco e fica a linha na auditoria sem nome nem número.
- **CALD.17** Um cliente (qualquer `tenant_id`) nunca lê `equipe.lead`: consulta fora da camada da equipe volta vazia (RLS).
- **CALD.18** A tela lista, filtra (filtros na URL), muda status com motivo, anota, abre a conversa em nova aba e mostra o contador de novos no menu; claro, escuro e 390 px.

**Retenção e Política (LD5)**
- **CALD.19** A limpeza apaga leads com `atualizado_em` há mais de 12 meses e mantém os mais novos (relógio injetado).
- **CALD.20** Privacidade v5 publicada com a linha da retenção e o §2.1 novo; `PublicacaoDosTermosTest`, `ManifestoDosTermosTest` e `ManifestoDosTermosQaTest` verdes; quem aceitou a v4 não é bloqueado.

**Site (LD6 a LD10)**
- **CALD.21** Na `/estetica/`, o bloco aparece depois do Plano com "Estética/clínica" marcado; o botão principal da tela continua sendo o cadastro (um coral por tela).
- **CALD.22** Envio válido: a página faz o `POST /api/site/lead` com os campos, `pagina`, `campanha` sem `fbclid`/`gclid` e `politica_versao`, e depois vai para `wa.me/<whatsappVendas>` com a mensagem da P3 (com a faixa, se preenchida).
- **CALD.23** Com a API respondendo `429`, `500`, sem rede, ou demorando mais de 3 s, a página vai para o WhatsApp do mesmo jeito, no máximo 3 s depois do clique.
- **CALD.24** Campo inválido mostra o erro na linha, não envia e não apaga o que foi digitado.
- **CALD.25** O botão direto leva a `wa.me/<whatsappVendas>` com a mensagem da P4, sem chamar a API.
- **CALD.26** Eventos `lead_formulario` e `lead_whatsapp_direto` só saem com a medição ligada e o consentimento dado, e nunca levam nome ou número.
- **CALD.27** O texto da P7 aparece com o link para `/privacidade/`; nada verde do WhatsApp na página.
- **CALD.28** `deploy/deuretorno.caddy` passa no `caddy validate` com a rota `@lead`; a CSP não mudou.
- **CALD.29** Build recusa `contato.ligado = true` com `whatsappVendas` vazio.

## Testes exigidos

- **App, unidade:** normalização do WhatsApp e lista de DDDs (CALD.2), validação do corpo (CALD.3), montagem do link `wa.me` (CALD.14).
- **App, integração** (`TesteDeIntegracao`, Postgres do Testcontainers): CALD.1, 4 a 7, 9 a 17, 19 e 20. `EnvioDeEmail` com o carteiro falso; relógio injetado para D9 e retenção. Nenhuma chamada de rede.
- **App, contrato:** `ContratoDasRotasAtendimentoTest` com as rotas novas.
- **App, log:** CALD.8 com captura do appender.
- **App, arquitetura:** o ArchUnit não pode ganhar violação nova; o store do módulo `equipe` não cresce.
- **Painel:** testes do componente e do serviço (`ng test`) para CALD.18, com a API em mock.
- **Site, Vitest:** `src/lib/contato.ts` (máscara, validação, mensagem P3 e P4, montagem da `campanha`), `src/scripts/contato.ts` com `fetch` falso para 202, 429, 500, erro de rede e espera de 3 s (CALD.22 a 24), componente pelo Astro Container (CALD.21, 25, 27), e o build (CALD.29).
- **Site, Playwright:** fluxo completo contra o preview com a rota `/api/site/lead` interceptada (`page.route`); a navegação para `wa.me` é interceptada e conferida, **nunca aberta de verdade**. Celular 390 px e desktop.
- **Caddy:** `caddy validate` do arquivo (CALD.28).

## Verificação ponta a ponta

1. App local com Postgres, `assistente.site.leads-ligado=true`, carteiro falso.
2. Site em `npm run dev` com o proxy do Vite/Astro apontando `/api/site/lead` para o app local (ou Caddy local com o bloco da LD9).
3. Preencher o formulário na `/estetica/` com dados de teste (número inventado `42 90000-0001`, nunca um número real), conferir que o navegador tenta abrir `wa.me/<whatsappVendas>` com a mensagem certa (interceptar; **não enviar nada no WhatsApp**).
4. No painel, `/admin/equipe/leads`: o lead aparece em `novo`, o contador do menu mostra 1, o e-mail falso chegou sem o número.
5. "Abrir conversa": o link sai certo e o status vira `em_contato`. Mudar para `perdido` com motivo, anotar, apagar como administrador.
6. Repetir o envio do mesmo número: `envios = 2`, sem linha nova.
7. Derrubar o app e enviar de novo: a página vai para o WhatsApp em até 3 s.
8. Capturas da página (desktop e 390 px) e da tela de leads (claro, escuro e 390 px) no PR.

## Entrega

- **PR 1 (`assistente-java`)**: LD1 a LD5. Matriz CALD → teste no corpo, P1 a P8 com o valor usado, capturas. Entrada em Atualizações só "Para a equipe" ("Nova tela: Leads do site").
- **PR 2 (`assistente-lp`)**: LD6 a LD10, depois do PR 1 na `main` (para a cópia da Política v5). `npm test`, `npm run test:e2e` e `npm run build` verdes; capturas antes e depois.
- A publicação da LP segue o checklist; o bloco da LD9 só vai para a VPS junto com a página.

## Decisões em aberto (para o Abner)

1. **P1:** qual número recebe os leads hoje (o de suporte, `42 99933-2773`, ou outro da Ju)?
2. **P2:** o cadastro de 30 dias continua sendo o botão principal e o formulário entra como alternativa? Se a Ju quiser o WhatsApp como ação principal, a página muda de ordem e a spec troca o CALD.21.
3. **Fase 2:** vale separar já um número só para vendas, para a IA atender os leads? É ele que transforma o formulário na prova do produto.
