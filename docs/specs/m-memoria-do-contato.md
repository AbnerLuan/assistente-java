# M — Memória do contato no atendimento (fatos, sobre a pessoa, resumo)

Pedido do dono de 29/11 (`docs/pedidos/2026-11-28-ajustes/spec-m-memoria-do-contato.md`; entrou na V1 às 18h07). Branch `spec-m-memoria-do-contato`, sobre o lote C (cadeia até a V36). Migração **V37**. Entregas M1, M2 e M3 (a M3 entrou na V1 às 18h17).

## Objetivo
No atendimento, a IA só vê a conversa recente: quem volta semanas depois é tratado como desconhecido. Cada contato do cliente (o cliente do nosso cliente) ganha uma memória curta (fatos, "sobre a pessoa" e resumo) que a IA lê para personalizar e que a equipe do cliente vê, corrige e apaga no painel da conversa. O código nasce atrás de chave desligada; ligar em produção só depois da política de privacidade atualizada (pendência do dono).

## Decisões
- **D1 (dono, 29/11):** memória por conversa, no modelo do assistente pessoal (fatos, sobre a pessoa, resumo). Tabelas novas no atendimento (as `fato`/`perfil` do pessoal ficam como estão); o desenho é copiado, o código não é compartilhado (garantia 7).
- **D2 (dono, 29/11):** nada de dado sensível. O cliente é o controlador; nós somos operador. Não se guarda saúde, documento, dado financeiro, religião, orientação, menor de idade (e, por prudência, origem racial, opinião política, filiação sindical, dado biométrico ou genético: o art. 5º, II, da LGPD). "Interesse em limpeza de pele" é interesse de compra e pode; "tem rosácea" é saúde e não pode. Decisão do dono (29/11): o interesse em tratamento estético (acne, melasma, manchas, pele sensível/oleosa/seca, rugas, flacidez, celulite, estrias, gordura localizada) também pode, só com moldura de interesse ("quer tratar", "interesse em", "procura") e sem descritor clínico ou de gravidade ("severa", "cística", "sofre de", "diagnóstico", "reage a tudo", "inflamada", "dermatologista"); sem moldura ("tem acne") é barrado; condição médica, doença diagnosticada, remédio, gravidez, alergia, cirurgia, dor e médico não, e a parte médica barra o fato inteiro. A regra vai no prompt da extração e num filtro de código que roda **antes de gravar** e **antes de pôr no prompt**; na dúvida, o filtro descarta.
- **D3 (dono, 29/11):** o que pode ser guardado: como prefere ser chamada, serviços de interesse, o que já fez com a empresa, preferência de dia e horário, como conheceu, objeções ditas (preço, distância), próximo passo combinado. Até 15 fatos (200 caracteres cada) e "sobre a pessoa" de até 600 caracteres; o resumo, até 600.
- **D4 (dono, 29/11):** a extração roda depois, não durante: com a conversa 30 minutos sem mensagem nova, um modelo barato (Haiku) lê o trecho novo e atualiza a memória. Não atrasa a resposta.
- **D5 (dono, 29/11):** a memória entra no contexto como conteúdo, não como instrução: bloco `<memoria_do_contato>` depois da base, com o aviso de que pode estar desatualizada e de que o nome do WhatsApp não confirma identidade.
- **D6 (dono, 29/11):** o cliente controla: vê, edita, apaga um fato, apaga tudo e desliga a memória do número. Apagar é apagar de verdade; apagar a conversa (exclusão do titular, expurgo) leva a memória junto (`ON DELETE CASCADE`).
- **D7 (dono, 29/11):** custo dentro do limite: o custo da extração entra em `uso` (tipo `extracao`) e conta no consumo do cliente; no limite de custo do cliente (teto mensal) ou no limite diário da conversa, a extração não roda.
- **D8 (dono, 29/11, 18h17, M3):** a memória vale nas retomadas e no envio em massa só pelo **nome preferido**: `{nome}` no texto vira o nome preferido do contato e, na falta, o primeiro nome dele no WhatsApp. Nenhum outro fato vai a texto em massa (interesse, histórico, resumo); o envio em massa continua dependendo da liberação por cliente (O5, fora desta entrega).
- **Decisões de implementação** (detalhes em `docs/pendencias.md`, seção "Spec M"): (a) o "Lembrar dos contatos" por número fica na tabela própria `memoria_numero`, sem mexer em `atendimento_config`; (b) o prompt de extração é uma constante do código nesta entrega: a camada editável e versionada do prompt (spec I) fica para depois; (c) "apagar tudo" apaga fatos, "sobre" e resumo e deixa só o marcador da última mensagem lida, para a extração não reler o histórico e recriar o que foi apagado; (d) o módulo é do `atendimento` (subpacote `memoria`), só no perfil ATENDIMENTO.

## Escopo

### M1 — Memória e uso pela IA
1. Migração **V37**: `memoria_fato`, `memoria_contato` e `memoria_numero`, com `tenant_id`, RLS forçado, FKs compostas `(tenant_id, conversa_id)` e `(tenant_id, numero_id)` com `ON DELETE CASCADE`, grants mínimos.
2. Chave geral `assistente.memoria-do-contato.ativo` (padrão `false`) e, por número, "Lembrar dos contatos" (padrão desligado). Chave desligada: nada é gravado, lido, extraído nem entra no contexto; o `system` é idêntico ao de hoje byte a byte.
3. `FiltroDeSensiveis` (D2): texto normalizado (sem acento, minúsculo) contra categorias (saúde, documento, financeiro, religião, orientação, menor de idade, origem racial, política e sindical, biometria); aplicado a fato, "sobre" e resumo (por frase) ao gravar, ao editar e ao montar o prompt.
4. `ExtratorDaMemoria` e o laço `LacoDaMemoria`: a cada 60 s, em cada cliente ativo, as conversas do atendimento de número com a memória ligada, com a última mensagem há 30 min ou mais e mensagem do contato ainda não lida. Respeita o limite de custo (D7), grava o custo (`uso.tipo = 'extracao'`), só grava se a conversa continua a mesma, nunca derruba nada, falha vira log sem conteúdo.
5. `MemoriaDoContato.bloco(...)`: o bloco `<memoria_do_contato>` (D5), acrescentado ao fim do `system` em `IaNaNuvem.chamar`; sem memória, sem chave ou sem a opção do número, nada é acrescentado.

### M3 — Nome nas retomadas e no envio em massa
1. `memoria_contato.nome_preferido` (V37, até 40 caracteres), extraído junto com o resto (só letras, filtro de sensíveis), editável pelo painel (`nome_preferido` no `PUT .../memoria`) e apagado com "apagar tudo".
2. `NomeNoTexto`: `{nome}` no texto da tentativa de retomada e no texto do lote de envio em massa é trocado no momento do envio (nome preferido se o número lembra dos contatos; senão o primeiro nome do WhatsApp; sem nome, o `{nome}` some com a vírgula e o espaço antes dele). Chave geral desligada: o texto sai como foi escrito, byte a byte.
3. O texto do lote recusa (422 `texto_invalido`) variáveis de memória além de `{nome}` (`{interesse}`, `{fato}`, `{resumo}`, `{sobre}`, `{historico}`, `{servico}` e parentes) quando a chave está ligada.
4. Divergência do pedido: hoje a retomada envia textos fixos escritos pelo cliente (não há pedido à IA que a escreva), então o bloco `<memoria_do_contato>` não tem onde entrar nela; o que a retomada ganha é o `{nome}`. Se a retomada passar a ser redigida pela IA, o bloco vem de `MemoriaDoContato.bloco(...)`, o mesmo do pedido de resposta.

### M2 — Memória no painel
1. Rotas (só ATENDIMENTO, no contrato): `GET|PUT|DELETE /api/atendimento/conversas/{conversa_id}/memoria` (ler; editar "sobre" e resumo; apagar tudo), `POST /api/atendimento/conversas/{conversa_id}/memoria/fatos`, `PUT|DELETE .../memoria/fatos/{fato_id}`, `GET|PUT /api/atendimento/numeros/{numero_id}/memoria` (a chave e "Lembrar dos contatos" do número). Permissões: `atendimento_conversas` (ver/editar) e `cliente_config` (ver/editar; a função "Configurar a IA" do cliente, não o config técnico).
2. No painel da conversa do atendimento, a seção **Memória** (Sobre a pessoa, Fatos com editar/apagar/adicionar, Resumo, "Atualizado em", "Apagar memória deste contato" com confirmação).
3. Em Configurar a IA, etapa "Como responde": "Lembrar dos contatos entre conversas: Sim / Não", com a frase do que é guardado e do que nunca é.

## Fora do escopo
- Memória compartilhada entre números ou entre clientes; uso em envio em massa ou retomadas; lembretes por contato.
- A camada editável e versionada do prompt de extração em Configurações › IA (spec I): fica o prompt fixo no código.
- A ficha da equipe (O4): chave e contagens por cliente (M2.3 do pedido) ficam para a entrega O4, que cria a aba; a equipe do Deu Retorno nunca lê a memória pelo painel da equipe.
- Fatos da memória (além do nome preferido) em texto de envio em massa ou retomada.
- Tudo de `standby.md`.

## Arquivos e interfaces
- `src/main/resources/db/migration/V37__memoria_do_contato.sql`; `Dockerfile` (label 37); `deploy/vps/atualizar-java.sh` (elo `37) echo 36`); `deploy/tests/test_flyway_no_rollback.py` (banco além do último elo: 38).
- `atendimento/memoria/`: `PropriedadesDaMemoria`, `FiltroDeSensiveis`, `RepositorioDaMemoria`, `MemoriaDoContato` (serviço: leitura, edição, bloco do prompt), `ExtratorDaMemoria`, `LacoDaMemoria`, `MemoriaDaConversaController`, `MemoriaDoNumeroController`.
- `NomeNoTexto`; `atendimento/IaNaNuvem.java` (bloco no `system`), `envios/EnvioEmMassa` e `envios/TrabalhadorDoEnvioEmMassa`, `retomada/LacoDaRetomada` ({nome}), `base/seguranca/CatalogoDePermissoes.java` (rotas), `docs/contrato/openapi-atendimento.json`, goldens e `rotas-entre-clientes.json`.
- Painel: `frontend/src/app/atendimento/` (seção Memória da conversa) e a etapa "Como responde" de Configurar a IA; entrada no topo de `src/main/resources/novidades.md`.

## Critérios de aceite
- **CAM1.1** Depois de 30 min sem mensagem, a memória do contato é atualizada com fatos permitidos da conversa.
- **CAM1.2** Mensagens com informação de saúde, documento ou dado financeiro (e as demais categorias da D2) não geram fato: o filtro barra mesmo se a IA devolver o fato proibido.
- **CAM1.3** Com memória, o pedido à IA leva o bloco `<memoria_do_contato>`; sem memória, com a chave desligada ou com a opção do número desligada, o contexto é idêntico ao de antes (byte a byte).
- **CAM1.4** No limite de custo, a extração não roda.
- **CAM1.5** Um cliente nunca lê memória de outro (banco, RLS e rotas).
- **CAM2.1** Editar, apagar e adicionar fato pelo painel reflete no próximo pedido à IA.
- **CAM2.2** "Apagar memória deste contato" remove tudo (fatos, "sobre" e resumo).
- **CAM2.3** Desligar a memória do número para a extração e tira o bloco do contexto.
- **CAM3.1** Retomada com `{nome}` leva o nome preferido (ou o do WhatsApp); com a chave desligada, o texto é o de antes, byte a byte (ver divergência na M3.4: o bloco `<memoria_do_contato>` não se aplica a texto fixo).
- **CAM3.2** Envio em massa substitui `{nome}` pelo nome preferido ou pelo do WhatsApp e recusa outras variáveis de memória.
- **CAM2.4** Apagar a conversa (exclusão do titular) leva a memória junto.

## Testes exigidos
- CAM1.1, CAM1.4, CAM1.5, CAM2.2, CAM2.4 → integração com PostgreSQL e a IA simulada (`BaseDaNuvem`, relógio injetado).
- CAM1.2 → conjunto fixo de textos com dado sensível contra o filtro, mais a IA simulada devolvendo fatos proibidos para provar que o filtro barra, e o filtro barrando também na montagem do prompt; controles de textos permitidos.
- CAM1.3 → corpo do pedido com a chave desligada idêntico ao golden; com a chave ligada e sem memória também; com memória, só o bloco a mais.
- CAM3.1 e CAM3.2 → integração de `NomeNoTexto` (nome preferido, reserva, sem nome, memória desligada no número, chave desligada) e do lote (texto com `{interesse}` recusado).
- CAM2.x → integração das rotas (golden de erro, contrato, isolamento entre clientes) e spec do Angular.
- Migração: `MigracaoDaV37Test` (tabelas, RLS, grants, FKs) e `VoltaDaV37ParaV36Test`.

## Verificação ponta a ponta
- `python scripts/suite.py backend`; com o número de teste e a chave ligada: dizer o nome preferido e um interesse, esperar 30 min, ver a memória no painel, voltar a conversar e ver a IA usar o nome; apagar a memória e conferir que sumiu.
- Pendência do dono (fora do código): termos de uso e política de privacidade dizendo que o Deu Retorno guarda memória dos contatos por conta do cliente, o que guarda, o que nunca guarda e como apagar; publicar antes de ligar a chave.
