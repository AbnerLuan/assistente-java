# U5, U15 — Vocabulário

Origem: pedido do dono, rodada 5 (30/11/2026), seção "U15. Vocabulário" de `docs/pedidos/2026-11-30-rodada-5/spec-u-ajustes-uiux-rodada-5.md`. Uma entrega, uma branch (`spec-u5-u15-vocabulario`, criada sobre `spec-u5-u14-ia-num-lugar-so`), um PR. Só texto visível: o contrato da API, os nomes de rota, de campo e de chave não mudam.

## Objetivo
Um termo por ideia em todas as telas do cliente e nas telas da equipe que o cliente alcança pelo "Ver como" (WhatsApp e IA, IA (avançado)): sai o vocabulário interno (colaborador, atendente, "a empresa" como sistema da IA, "IA na nuvem", "Ouvido", nome da instância, US$), entra o da mesma conversa do dono do negócio.

## Decisões
- **Alcance (sessão):** `cliente/**`, as abas de `numeros/numero/**` (o "Ver como" as abre), `atendimento/envios/**`, os rótulos compartilhados de modo (`ROTULO_MODO`, `MODO_CURTO`) e o catálogo de ajuda contextual (`shared/ajuda/textos.ts`) nas seções Números, Atendimento (configuração, comandos, IA, lista e conversa, visão geral, sombra, aguardando) e no glossário. A TELA Ajuda do cliente (`ajuda.page.ts`, `public/ajuda/cliente.json`) não muda. Ficam de fora: modelos de nicho, termos jurídicos, entradas do catálogo só do PESSOAL (agentes, serviços, custos, conversas por agente), a descrição das permissões da equipe e a aba Integração da Documentação.
- **"IA pausada" é o termo único** para o modo antes chamado "Desligado (só registra)", "Desligado" e "modo Desligado" (`ROTULO_MODO.desligado`, `MODO_CURTO.desligado`, motivo, resumo, ajuda, aviso do QR). O selo "IA desligada" da conversa (a IA parada só para aquele contato) virou "IA pausada para este contato", para não repetir o selo "IA pausada" da situação.
- **"equipe"** no lugar de colaborador/atendente/pessoa quando se fala de quem responde: modo "Equipe primeiro" (o valor `humano_primeiro` da API não muda), "Passar para a equipe", "Grupo interno da equipe", "Por membro da equipe" (indicadores). "pessoa" como contato do cliente ("Sobre a pessoa", "como a pessoa prefere ser chamada") e como usuário do painel (tela Equipe: "Convidar pessoa") não são quem responde e ficam (exceções justificadas no teste de varredura). As chaves que casam o texto que o servidor grava (`'colaborador ou cliente não associado no sistema da empresa'` etc. em `rotulos-do-cliente.ts`) não mudam: são chave de leitura, não texto mostrado.
- **"a empresa" quando é o sistema da IA** vira "a IA": ajuda do pedido de resposta, do agrupamento, do limite de turnos, da mensagem de transferência, do horário, do modo sombra e as mensagens "IA não configurada no servidor" (sem "endpoint da empresa" nem "gateway da empresa").
- **Onde as mensagens são processadas** diz direto: "As mensagens dos clientes, as instruções e a base são enviadas à Anthropic, que fornece a IA, para gerar as respostas." O cartão "IA na nuvem" passa a "IA", "Quem responde: IA", "Custos da IA" e o modelo "Padrão da instalação" a "Modelo padrão".
- **"Ouvido: Ativo"** vira "Recebendo mensagens: Sim/Não" no resumo do número e no glossário.
- **Nome da instância (`atend-c4-1`)**: sai do cartão da conexão no "Ver como" (`RAIZ_DO_NUMERO` diferente de `/numeros`). Na operação dos números da equipe (`/numeros`) continua, porque é a identificação da conexão. A aba Técnico da ficha hoje só lista conversas e logs: mostrar a instância lá exige o dado vir da API e fica como pendência (`docs/pendencias.md`), não é feito aqui.
- **Fuso:** a ajuda perde a frase "Nome do fuso (IANA), como America/Sao_Paulo"; sobra a explicação de que o horário vale no fuso escolhido.
- **Custo em reais, com a cotação da ficha (sessão):** `cotacaoDoDolar()` de `shared/formatos-da-equipe.ts` (a que a ficha e a lista de Clientes da equipe já usam; padrão 5,50, ajustável na tela Custos). Aplicada ao gasto da IA em Quem responde (Hoje e Últimos 30 dias) e ao "Limite diário" dos ajustes em IA (avançado), com `formatarBrl`. A API continua em dólar. Estimativa, não cobrança.
- **Quadro "Como ler esta tela"** (`GLOSSARIO`): saem as notas `(substitui "Status")` e `(substitui "Celular")`.

## Escopo
Os textos da tabela "Hoje → Passa a ser" do pedido nas telas do alcance acima, testes que conferiam o texto antigo (trocando a expectativa), teste de varredura, entrada em Atualizações e pendências.

## Fora do escopo
Tela Ajuda do cliente; modelos de nicho; termos jurídicos; nomes de rota, campo, chave e valor de API; telas só da equipe (Clientes, Auditoria, Documentação, Custos, Usuários); mostrar a instância na aba Técnico.

## Arquivos e interfaces
Painel: `shared/ajuda/textos.ts`, `atendimento/atendimento.service.ts`, `atendimento/envios/envios.service.ts`, `cliente/{rotulos-do-cliente,bloqueados-do-numero,textos-da-ia-so-leitura,ia-avancada.page,conversas.page}.ts`, `cliente/indicadores/indicadores-do-cliente.page.ts`, `numeros/qr.dialog.ts`, `numeros/numero/{aba-resumo,aba-quem-responde,aba-conexao,aba-contatos,aba-equipe,aba-limites,aba-comandos,campos-numericos,motivo-ia,numero-contexto,numero.page}.ts`, `equipe/qualidade-da-ia/qualidade-da-ia-do-cliente.ts` (cita o rótulo do modo). Sem mudança de Java, de contrato ou de migração.

## Critérios de aceite
- **CAU5.15.1** Nenhuma tela do alcance diz "Desligado", "Desligado (só registra)" ou "modo Desligado": o modo é "IA pausada" (select de Quem responde, resumo, motivo, ajuda).
- **CAU5.15.2** Nenhuma tela do alcance chama quem responde de colaborador, atendente ou pessoa: é "equipe" ou "alguém da equipe" (modo "Equipe primeiro", botões, ajuda, indicadores por membro da equipe).
- **CAU5.15.3** "A empresa" querendo dizer o sistema da IA vira "a IA" (ajuda e avisos de configuração).
- **CAU5.15.4** Sem "IA na nuvem", "fora da empresa" nem "Padrão da instalação": o cartão é "IA", o modelo é "Modelo padrão" e a ajuda diz onde as mensagens são processadas.
- **CAU5.15.5** O resumo do número diz "Recebendo mensagens: Sim/Não" (não "Ouvido: Ativo").
- **CAU5.15.6** O nome da instância não aparece no cartão da conexão no "Ver como"; aparece na operação dos números da equipe.
- **CAU5.15.7** A ajuda do fuso não traz "(IANA)" nem exemplo de nome de fuso.
- **CAU5.15.8** O gasto da IA e o limite diário aparecem em reais (`R$`), pela cotação da ficha (`cotacaoDoDolar()`), nunca em `US$`.
- **CAU5.15.9** O quadro "Como ler esta tela" não traz as notas entre parênteses `(substitui ...)`.
- **CAU5.15.10** Varredura: os termos antigos não aparecem nos fontes das telas do alcance, salvo as exceções listadas e justificadas no teste.

## Testes exigidos
- CAU5.15.1, .3, .4, .5, .7, .9, .10: `spec-u5-u15-vocabulario.spec.ts` (varredura dos fontes, detector provado com casos bons e ruins, exceções com motivo) e os specs existentes que conferiam o texto antigo, agora com o novo (`spec38-*`, `spec11-ajuda`, `spec12-nuvem`, `spec-u5-estado-do-whatsapp-e-da-ia`, entre outros).
- CAU5.15.2: varredura mais as expectativas de `aba-contatos`, indicadores do cliente e envios.
- CAU5.15.6: `spec-u5-u15-vocabulario.spec.ts` renderiza a aba Conexão com a raiz do "Ver como" e com `/numeros`.
- CAU5.15.8: o mesmo spec renderiza Quem responde com gasto e IA (avançado) com limite, com a cotação padrão e com a cotação guardada.

## Verificação ponta a ponta
- `ng test` completo; capturas nos temas claro e escuro, 1366 e 390 px, de Quem responde, IA (avançado), Conexão, resumo do número e Conversas. Depois do deploy: no "Ver como", WhatsApp e IA mostra "IA pausada", "Equipe primeiro", "Recebendo mensagens" e os custos em R$.
