# Em espera (stand by)

Itens validados como boa ideia, mas fora da fila agora. Revisar quando houver clínica pagante pedindo.

## Mais de um WhatsApp conectado por cliente (Abner, 29/11)

- Pedido: o cliente poder conectar 1 ou mais números, conforme a equipe liberar no painel da equipe.
- O que já existe: a configuração da IA, as conversas e os limites já são por `numero_id`; um cliente com dois
  números é possível no banco.
- O que falta: limite de números por cliente na ficha da equipe; escolher o número em Meu WhatsApp, Configurar a IA,
  Conversas e Relatórios; cobrança por número adicional (preço e regra no plano); a lista de números ignorados (spec G)
  já nasce por número.
- Por que esperar: é a maior das cinco mudanças do teste e nenhuma clínica pediu ainda.

## Ideias para a V2

### Lembrete de retorno por serviço, com a agenda (Abner, 29/11)

- Ideia: com a agenda ligada, cada serviço tem o tempo médio até o cliente voltar (ex.: limpeza de pele a cada 45
  dias, toxina a cada 4 a 6 meses). Quando o prazo chega, a IA chama o cliente de forma proativa para marcar.
- Depende de: integração com a agenda (saber o que foi feito e quando); cadastro do serviço com o intervalo de
  retorno (no modelo do segmento como padrão, ajustável pelo cliente); memória do contato (spec M) para saber o
  histórico.
- Cuidados: mensagem ativa no WhatsApp pela Evolution aumenta o risco de bloqueio do número; na API oficial da Meta
  exige modelo de mensagem aprovado e consentimento do contato. Limite de frequência por contato, opção "não quero
  receber lembretes" e respeito ao horário de atendimento.
- Por que vale: é receita recorrente que a clínica hoje perde por esquecimento; dá para medir (lembretes enviados →
  agendamentos).

### Pesquisa de satisfação depois do atendimento (Abner, 29/11)

- Ideia: quando a conversa termina (ou depois do procedimento, com a agenda), mandar uma pergunta curta de
  satisfação (nota de 1 a 5 e um comentário opcional) e mostrar o resultado nos Relatórios.
- Formato: na Evolution, botões interativos não são confiáveis em conexão não oficial; a enquete do WhatsApp
  costuma funcionar e é o caminho mais provável (testar antes). Na API oficial da Meta, é modelo de mensagem com
  botões de resposta rápida, aprovado pela Meta. Plano B em qualquer canal: texto pedindo um número de 1 a 5, que a IA
  entende.
- Cuidados: uma pesquisa por atendimento, nunca depois de reclamação já passada para a equipe; nota baixa vira alerta
  para a equipe do cliente; mesmo risco de mensagem ativa da ideia anterior se for enviada depois de 24 h.
- Por que vale: dá ao cliente uma prova de qualidade do atendimento pela IA, e nota baixa chega a tempo de recuperar o
  cliente.

### Serviço avulso: perfil da empresa no Google para o cliente (Abner, 29/11)

- Ideia: a Ju cria ou arruma o Perfil de Empresa no Google da clínica (categoria, horário, fotos, link do WhatsApp,
  serviços) como serviço pago à parte, entregue manualmente (encaixa na "vitrine de módulos e serviços" já prevista).
- Clínica é elegível (atende presencialmente); o Deu Retorno em si não é (ver conversa de 29/11).
- Regras: o perfil fica no nome e na conta Google da clínica, com a Ju como administradora, nunca dona; a verificação é
  feita pela clínica (muitas vezes por vídeo no local).
- Sinergia: o link "Falar no WhatsApp" do perfil traz conversas que a IA já atende; a pesquisa de satisfação pode
  convidar para avaliar no Google, mas **para todos os clientes**, nunca só para quem deu nota alta (o Google proíbe
  filtrar quem é convidado a avaliar).
- Pesar antes: tempo da Ju por cliente (estimar após fazer 2 ou 3) e se o preço cobre esse tempo sem tirar foco das
  vendas do plano.

### Avisos e resumos para o dono pelo WhatsApp (Abner, 29/11)

- Resumo da manhã (agenda, pré-agendamentos, quem espera resposta, retomadas que deram certo), alertas na hora
  (cliente esperando, WhatsApp desconectado, limite de uso, pagamento atrasado) e avisos agendados pelo dono.
- Reaproveitar: grupo interno e realertas do atendimento (`Realertas`, `grupo_interno_jid`, `alerta_sem_resposta_min`)
  e os resumos e lembretes do assistente pessoal.
- Enviar de um número do Deu Retorno, não do número do cliente; o dono escolhe o que recebe e o horário.
- Risco: envio ativo em volume pela Evolution; na API oficial, modelos aprovados.

### Provedor da IA configurável, no geral ou por cliente (Abner, 29/11)

- Lista de provedores homologados cadastrada no admin (endereço, chave como segredo, modelos, preço), escolhida no
  padrão ou por cliente; nunca URL livre digitada. Cada provedor entra no acordo de dados como suboperador e precisa de
  teste de ouro do contrato de resposta (formato estruturado, cache). O modelo por cliente já está na spec I.

### Serviço avulso: gerar páginas de venda (LPs) para o cliente (Abner, 29/11)

- A equipe (com o fluxo de páginas que já usamos para o Deu Retorno) monta uma página de venda para o cliente, com o
  botão de WhatsApp levando para o número atendido pela IA; cobrado à parte, entregue manualmente (vitrine de serviços).
- Pesar: tempo da Ju/Abner por página, hospedagem e domínio (de quem é), manutenção, e não prometer resultado de
  anúncio. Fazer 1 ou 2 para medir antes de pôr preço.
