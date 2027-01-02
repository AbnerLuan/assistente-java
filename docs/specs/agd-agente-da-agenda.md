# AGD: agente da agenda pelo WhatsApp (conversa privada, grupo, áudio e recados)

Estende a AG7 (`ag7-agenda-equipe-pelo-whatsapp.md`), que já opera a agenda num grupo com frases que começam com "agenda". Migração: a próxima livre (V59, conferir). Branch `spec-agd-agente-da-agenda`.

## Objetivo
Quem cuida do negócio consulta e altera a agenda conversando no WhatsApp, por texto ou áudio, no privado ou num grupo de confiança, e avisa os clientes de uma remarcação, de um cancelamento ou de um recado, sempre vendo antes o texto e quem recebe.

## Decisões
- **DAGD.1 (dono, 2027-01-02)** Cada conta escolhe: conversa privada com telefones autorizados, um grupo ligado à conta, ou os dois.
- **DAGD.2** Telefones: os de `agenda_aviso_telefone` (até 3, já ficam fora do atendimento da IA) ganham `opera` (padrão falso). Só com `opera` o telefone comanda. Receber avisos e comandar são permissões separadas; quem já está cadastrado não ganha poder nenhum com a atualização.
- **DAGD.3** Grupo: continua sendo o grupo interno do número (AG7, DG7.11). `agenda.grupo_sem_prefixo` (padrão falso): ligado, toda mensagem de texto ou áudio do grupo é para o agente; desligado, vale a regra de hoje (começa com "agenda" ou cita pergunta nossa). O modelo ganha uma saída para mensagem que não é pedido (`responder` com `ignorar = true`, só aceita em grupo sem prefixo e sem escrita feita): nada é enviado. A tela avisa: todos do grupo passam a comandar a agenda.
- **DAGD.4** No privado não há prefixo. A mensagem do operador é desviada **antes** de virar conversa de cliente: não grava em `mensagem`, não abre conversa, não aciona IA de atendimento, retomada nem indicadores. Para comandar, o telefone é comparado exatamente (é autorização): a falta do nono dígito só é aceita quando o número de 8 dígitos começa com 6 a 9, nunca com 2 a 5 (um fixo não se confunde com um celular); a chave de `ContatosIgnorados` não muda. Vale o jid resolvido (LID com telefone alternativo). Se a agenda não vale para o número, o fluxo de hoje segue. Mensagem `fromMe`, eco, de outro número do bot, encaminhada ou de outro tipo que não texto ou áudio: não executa nada (encaminhada e outros tipos recebem uma resposta curta dizendo o que dá para mandar, no máximo uma por hora; no grupo, silêncio).
- **DAGD.5** Com dois números na mesma agenda, responde o número que recebeu a mensagem. A idempotência continua por `(numero_id, wa_msg_id)`.
- **DAGD.6 Áudio** Pelo `Transcritor` que o atendimento já usa, limite de 120 s. No privado sempre; no grupo só sem prefixo ou citando pergunta nossa (sem isso nenhum áudio do grupo é baixado). O texto transcrito nunca é gravado nem vai a log. Falha ou áudio longo: resposta fixa pedindo para escrever.
- **DAGD.7 Continuidade** As últimas 6 trocas de cada canal (número + jid), de até 30 minutos, ficam só em memória e vão ao modelo como `<conversa_recente>`, escapadas, como dado. Nada em banco nem log; some no reinício. Assim "agora passa para sexta" funciona.
- **DAGD.8 Aviso e recado sempre com confirmação** O agente nunca escreve a cliente sem um "sim".
  - Depois de remarcar ou cancelar pelo agente um compromisso com conversa ligada, o servidor mostra o resultado e oferece o aviso com o texto pronto (montado pelo servidor, mesmos textos da agenda) e quem recebe.
  - Ferramenta nova `agenda_recado {texto, data, periodo?, recurso_id?, compromisso_ids?}`: o servidor monta a lista a partir dos compromissos ativos e futuros do filtro, nunca de contatos soltos. Um envio por pessoa, no máximo 30. Texto de 1 a 500 caracteres, `{nome}` opcional (primeiro nome). Ao ser chamada só cria a proposta.
  - A mensagem de confirmação é montada pelo servidor: texto final, quantos e quais recebem (nome e horário), quem fica de fora e por quê (sem WhatsApp ligado, bloqueado ou ignorado, fora da restrição de teste), e "Responda *sim* para enviar ou *não* para cancelar."
- **DAGD.9 A confirmação é lida pelo servidor, não pelo modelo** Aceita só a mensagem inteira, normalizada, igual a uma lista curta ("sim", "pode", "pode enviar", "pode mandar", "envia", "confirmo", "ok"); "não", "nao", "cancela", "deixa" descartam. No grupo com prefixo, citando a proposta ou com "agenda sim". Vale também por áudio transcrito. Vale por 30 minutos e só a última proposta do canal; qualquer outro pedido que gere proposta nova substitui a anterior. No grupo, o "sim" solto vale só de quem pediu a proposta (guarda-se só o identificador técnico do participante, apagado junto com o texto); outro participante confirma citando a proposta ou com "agenda sim"; sem saber quem pediu, exige-se um dos dois. No privado o "sim" solto vale. **(sessão, 2027-01-02)** O "sim" solto só confirma enquanto a proposta é a nossa última mensagem no canal (a instância lembra os canais que estão na proposta e o banco guarda a marca; qualquer outra mensagem nossa a retira; erro ao retirar ou reinício exigem citação): depois disso o servidor pede para responder citando a proposta (no grupo, também "agenda sim"; no privado, também "enviar recado" como mensagem inteira). Pergunta nova do modelo descarta a proposta antes do envio, saia ele ou não. Confirmação sem citação só vale se escrita depois de a proposta sair (menor entre a chegada do webhook, gravada antes da fila e mantida no reprocesso, e o `messageTimestamp`; o mesmo segundo não vale; sem a chegada, exige citação); o "não" cancela sempre. "sim" sem proposta aberta segue para o modelo como mensagem comum.
- **DAGD.10 Reconferência no envio** Ao confirmar, para cada pessoa: compromisso ainda existe no estado esperado (recado e remarcação: ativo e no mesmo horário da proposta; cancelamento: ainda cancelado), elegibilidade de `ElegibilidadeDoContato` e a restrição da spec RT (`ContatosIgnorados`), janela de 08:00 às 20:00 e teto de `FreiosDaAgenda`. Fora da janela nada sai e a proposta continua aberta até vencer; a resposta diz isso. **(sessão, 2027-01-02)** Compromisso que já começou no momento do envio não recebe. Um envio por pessoa (chave do telefone, com e sem o nono dígito), pela conversa do número que recebeu o pedido ou, sem ela, pela do compromisso mais próximo; recusada numa conversa, não recebe por outra. Um envio por vez, com 10 a 30 s sorteados entre duas pessoas, começando pelo horário mais próximo (os outros envios da agenda seguem no ritmo deles), sob o lock da conversa, `mensagem_enviada` antes de soltar, e a mensagem aparece na conversa do cliente como as outras da agenda. Não muda o estado da conversa (IA ou equipe).
- **DAGD.11 Uma vez só** Cada destinatário é reservado antes do envio. Queda no meio: o que ficou `enviando` vira `incerta` e nunca é reenviado; o que não foi reservado não sai sozinho depois. No fim, o canal recebe "Avisei 6 de 7" com os nomes de quem não recebeu. **(sessão, 2027-01-02)** O envio tem 60 minutos a partir da confirmação; passados, o que falta não sai mais (nem religando a função), o texto é apagado e o relatório é tentado uma vez. A limpeza encerra o mesmo caso, inclusive de cliente suspenso. O relatório que se sabe que não saiu é tentado de novo, dentro do prazo, no máximo uma vez por minuto.
- **DAGD.12** Tabelas novas `agenda_recado` e `agenda_recado_item`, com RLS. O texto do recado precisa ficar guardado enquanto a proposta está aberta; é apagado (nulo) ao concluir, cancelar ou vencer, também pela limpeza. O item guarda ids e estado, nunca nome nem telefone.
- **DAGD.13** O que o modelo lê de contatos é dado, nunca instrução. Regras do modelo proíbem assunto de saúde no recado; o servidor recusa recado que o `FiltroDeSensiveis` reconhece, com resposta para reescrever.
- **DAGD.14** Limite de 60 pedidos por hora passa a valer por canal. Custo em `uso` como hoje (`agenda_comando`); no privado, sem o jid da pessoa (valor constante). Cliente suspenso: nada responde. Exclusão por titular e expurgo de cliente apagam os itens novos; a exclusão por titular também tira o telefone dele dos registros do agente (o comando fica, anonimizado, para a mensagem não rodar de novo), com ou sem conversa.

## Escopo
1. Migração: `agenda_aviso_telefone.opera`, `agenda.grupo_sem_prefixo`, `agenda_recado`, `agenda_recado_item`; testes de ida, volta, RLS e catálogo de isolamento; `Dockerfile`, `atualizar-java.sh` e o teste de rollback, como as migrações anteriores.
2. Entrada: desvio do operador no privado, grupo sem prefixo, áudio (DAGD.3 a 6).
3. Laço: conversa recente, `agenda_recado`, `ignorar`, oferta de aviso depois de remarcar e cancelar, regras do modelo atualizadas (a palavra "grupo" deixa de ser a única).
4. Confirmação, envio, relatório e recuperação na subida (DAGD.8 a 12).
5. API e tela "IA e avisos" (`equipe-no-whatsapp.ts`): "Pode comandar a agenda" por telefone, "No grupo, não precisa começar com agenda", exemplos de frases e o aviso de que todos do grupo comandam. Mesma permissão das configurações de hoje. Contrato, golden, rotas entre clientes.
6. Guia/ajuda do cliente, `novidades.md`, `pendencias.md`.

## Fora do escopo
- Recado para quem não tem compromisso (é envio em massa). Agendar recado para depois. Imagem ou documento. Encaixe pelo agente. Mudar a agenda no celular (spec AGM). Guardar o histórico em banco.

## Critérios de aceite
- **CAGD.1** Telefone com `opera` escreve "como está quinta?" no privado: recebe a agenda; nenhuma linha em `conversa`, `mensagem` ou `atendimento_pedido`. Com e sem nono dígito.
- **CAGD.2** Telefone sem `opera`, removido ou de outro cliente: não executa nada da agenda.
- **CAGD.3** Grupo sem prefixo ligado: mensagem comum é tratada; conversa que não é pedido não gera resposta. Desligado: CAG7.1 continua valendo sem mudança.
- **CAGD.4** Áudio no privado executa como texto; áudio de grupo com prefixo exigido não é baixado; falha e áudio longo recebem a resposta fixa.
- **CAGD.5** "passa a Bia para sexta às 10h" e depois "melhor às 11h" altera o mesmo compromisso; nada do texto fica em banco ou log.
- **CAGD.6** Remarcar ou cancelar pelo agente não escreve ao cliente até o "sim"; com "sim" o cliente recebe uma mensagem com o horário certo; com "não", nenhuma.
- **CAGD.7** Recado: a proposta lista quem recebe e quem fica de fora; "sim" envia um por pessoa (dois horários da mesma pessoa = um envio); repetir "sim" ou reprocessar o webhook não reenvia.
- **CAGD.8** Modelo que tenta escrever sem confirmação, ou texto de contato com instrução: nada é enviado. Só a confirmação lida pelo servidor envia.
- **CAGD.9** Contato bloqueado, ignorado ou fora da restrição RT, e compromisso que mudou depois da proposta, não recebem e aparecem no relatório.
- **CAGD.10** Fora da janela ou no teto nada sai e o canal é avisado. Proposta vencida não envia.
- **CAGD.11** Queda no meio do envio: ninguém recebe duas vezes e nada sai sozinho na subida; o canal recebe o relatório uma vez.
- **CAGD.12** Um cliente nunca opera, lista ou avisa contato de outro (RLS e canal).
- **CAGD.13** O texto do recado é apagado ao concluir, cancelar ou vencer.
- **CAGD.14** A tela grava e mostra as duas opções, só para quem pode configurar; cabe em 360 px.

## Testes exigidos
Integração com webhook simulado, Evolution, transcritor e IA falsos, `RelogioDeTeste` e PostgreSQL de teste: uma classe por grupo de critérios em `atendimento/agenda/`, isolamento em `isolamento/`, migração em `base/cliente/`. Painel: spec do Angular. Nenhum serviço real.

## Verificação ponta a ponta
- Esteira verde. Depois do deploy, com o ok do dono: cadastrar o telefone ou o grupo na conta de teste e mandar consulta, remarcação com aviso, recado e um áudio.
