# RS: limites da IA por conversa e regra de saúde da estética

## Objetivo
A IA parava no meio de um agendamento normal (6 respostas de duas mensagens batiam no teto de 12) e toda dúvida de saúde encerrava o atendimento dela.

## Decisões
- O teto por conversa vale por 24 horas (dono, 2027-01-02) e conta respostas, não mensagens (sessão).
- Padrão de mensagens por hora em número novo: 100 (sessão). Número existente não muda.
- Dúvida de saúde antes do procedimento: a IA não opina e oferece a avaliação; problema depois do procedimento vai para a equipe (dono, 2027-01-02).

## Escopo
- `Transferencias.turnosDaIa` conta rodadas da IA nas últimas 24 h, depois da última mensagem do atendente e da última volta à IA.
- Padrão `max_respostas_hora` = 100 em número novo, na tela e nos ajustes padrão. Textos de ajuda e guia.
- Regras do segmento `estetica`, versão 3, publicadas no banco (dado, não código). Itens 1 e 3 a 4:
  - 1: "Você não orienta sobre saúde. Nunca diga se a pessoa pode ou não pode fazer um procedimento e nunca fale de contraindicação, efeito colateral, dose, medicamento, gravidez, doença, alergia ou cuidado antes ou depois de um procedimento."
  - 3: dúvida ou relato antes do procedimento → responder, sem repetir nem comentar, dizendo que a profissional avalia isso na avaliação, antes de qualquer procedimento, e oferecer horário só para a avaliação.
  - 4: problema depois de um procedimento, sintoma ou mal-estar agora, urgência, ou insistência por uma resposta → transferir com `pergunta_de_saude`.

## Fora do escopo
- Mudar os números existentes; tela nova.

## Critérios de aceite
- **CARS.1** Duas ou três mensagens seguidas da IA contam uma resposta.
- **CARS.2** Resposta de mais de 24 horas atrás não conta.
- **CARS.3** Mensagem do atendente e volta à IA continuam zerando a conta.
- **CARS.4** Número novo nasce com 100 mensagens por hora; o existente mantém o valor.

## Testes exigidos
- CARS.1 a 3: `AvisoEquipeTest`, `Transferencia07Test`. CARS.4: `ConfigDoNumeroTest`.

## Verificação ponta a ponta
- Esteira; depois do deploy, na conta de teste: pedir desconto, perguntar sobre gravidez e relatar reação a um procedimento.
