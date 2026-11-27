# Acordo de tratamento de dados pessoais (LGPD) — anexo do contrato

Versão 1.1 (revisada) · [DATA] · Volta para [[Jurídico]] · Anexo do [[Contrato de licença e prestação de serviço]]

**Controlador:** o Cliente (empresa ou profissional que contrata o Deu Retorno).
**Operador:** [RAZÃO SOCIAL], CNPJ [CNPJ], [ENDEREÇO], Ponta Grossa/PR ("Deu Retorno").

## 1. Papéis
1.1. O Cliente decide por que e como são tratados os dados das pessoas que falam com a sua empresa pelo WhatsApp ("contatos"). Ele é o **controlador** (LGPD art. 5º VI).
1.2. A Deu Retorno trata esses dados em nome do Cliente e segundo as instruções dele, dadas por este acordo, pelo contrato, pelo painel e pelas configurações da IA. Ela é o **operador** (art. 5º VII e art. 39).
1.3. Para os dados do próprio Cliente e da sua equipe (cadastro, login, cobrança, uso do painel, registro de aceite), a Deu Retorno é **controladora**, conforme a [[Política de privacidade]]. Este acordo não trata desses dados.

## 2. O que é tratado
| Item | Detalhe |
|---|---|
| Titulares | Contatos que escrevem para o WhatsApp do Cliente |
| Dados | Telefone, nome do perfil, conteúdo das mensagens (texto e transcrição de áudio), horários, status do atendimento, etiquetas, pré-agendamento (nome, procedimento de interesse, preferência de horário), registro das retomadas e marca "não quero receber retomada" |
| Dado sensível | Não é pedido. A IA é instruída a não perguntar nem registrar informação de saúde, a não repetir nem resumir o que o contato contar de saúde e a transferir a conversa com o motivo "pergunta de saúde". Se o contato mencionar algo de saúde por conta própria, a mensagem fica no histórico, sob as regras deste acordo, e não é usada para classificar, decidir, treinar ou qualquer outra finalidade. Mesmo assim, as partes tratam as conversas como **podendo conter dado de saúde** (art. 5º II e art. 11) |
| Operações | Receber, armazenar, transcrever áudio (no servidor da Deu Retorno), enviar o texto ao provedor de IA para gerar a resposta, responder, classificar, fazer o pré-agendamento, transferir, retomar, exibir no painel, copiar para o Cliente, apagar |
| Finalidade | Atendimento comercial do Cliente: responder, qualificar, pré-agendar, transferir e retomar contatos |
| Duração | Enquanto o contrato durar, mais o prazo de encerramento da cláusula 9 |

## 3. Instruções do Cliente
3.1. A Deu Retorno só trata os dados para a finalidade acima. Não usa dados dos contatos para marketing próprio, não vende, não cruza com outras bases e não os usa para treinar modelos de IA.
3.2. As instruções são as deste acordo e as configurações do painel. Outras instruções (por exemplo, uma cópia especial ou um prazo de retenção diferente) devem ser dadas por escrito, pelo painel ou por e-mail. Se uma instrução parecer contrária à lei, a Deu Retorno avisa o Cliente e pode deixar de cumpri-la.
3.3. **Base legal e transparência são do Cliente.** O Cliente define a base legal de cada tratamento e informa os contatos de que o atendimento é automatizado e feito com a Deu Retorno como operador (art. 9º). Para dado de saúde, a base precisa ser uma das do art. 11; o legítimo interesse não serve para dado sensível.
3.4. **Retomada (mensagens proativas).** A retomada vem desligada. Ao ligá-la, o Cliente declara ter base legal para mandar mensagem a quem o procurou (em regra, legítimo interesse, art. 7º IX e art. 10) e assume a responsabilidade pelos textos que configurar. O sistema garante, acima do que o Cliente configura:
- só retoma quem escreveu primeiro e cuja última mensagem tem no máximo 30 dias;
- no máximo 3 tentativas por silêncio (padrão 1, 3 e 7 dias) e 6 por contato em 30 dias;
- teto diário por número (padrão 30), espaçamento entre envios e pausa automática depois de falhas;
- só texto, sem link e sem mencionar procedimento ou nome, dentro da janela de horário (entre 8h e 20h, padrão 9h às 19h) e nos dias escolhidos;
- para na hora quando o contato responde ou diz "parar", "não quero" ou algo equivalente, e o contato continua sendo atendido quando escrever.
Na API oficial do WhatsApp, a Meta também exige o consentimento (opt-in) do contato para mensagens iniciadas pela empresa; nesse caso, obtê-lo e registrá-lo é responsabilidade do Cliente.

## 4. Suboperadores
4.1. O Cliente autoriza a Deu Retorno a usar os suboperadores abaixo. A Deu Retorno exige deles obrigações de proteção de dados compatíveis com este acordo e responde perante o Cliente pelo que eles fizerem no serviço.
| Suboperador | Função | Local |
|---|---|---|
| Anthropic | Gera as respostas da IA; recebe o texto das conversas. Pelos termos comerciais, não usa dados da API para treinar modelos [A CONFIRMAR na conta] | Estados Unidos |
| [A CONFIRMAR: provedor de hospedagem; a nota interna do produto indica Hostinger] | Servidor onde rodam o sistema, o banco de dados, a transcrição de áudio e a conexão com o WhatsApp (Evolution API instalada pela Deu Retorno) | [A CONFIRMAR: São Paulo, Brasil] |
4.2. **Não são suboperadores da Deu Retorno:** a Meta/WhatsApp, plataforma em que o próprio Cliente mantém a conta do número; o Asaas e a Resend, que tratam só dados do Cliente (cobrança e e-mails da conta), não dos contatos; e o Google Agenda, se o Cliente ligar a integração com a própria agenda, caso em que só nome, procedimento de interesse e telefone vão para o evento.
4.3. **Mudanças:** a lista atualizada fica em [A CONFIRMAR: página ou painel]. A Deu Retorno avisa o Cliente por e-mail com pelo menos 15 dias de antecedência antes de incluir ou trocar um suboperador. O Cliente pode se opor por motivo razoável de proteção de dados. Se não houver solução, ele pode rescindir sem multa, com devolução do valor pago e não usado.
4.4. **Transferência internacional:** feita conforme o art. 33 da LGPD e a Resolução CD/ANPD nº 19/2024. [A CONFIRMAR: mecanismo. O correto é a Deu Retorno (exportadora, operadora) assinar com a Anthropic as cláusulas-padrão da ANPD, Anexo II, "Opção B" (transferência entre operadores, com o Cliente como "Terceiro Controlador"). Os acordos públicos da Anthropic e da Resend hoje citam só as cláusulas europeias e britânicas. Enquanto isso não for resolvido, este item deve dizer apenas que a transferência é necessária à execução do serviço (art. 33 IX), sem afirmar que há cláusulas-padrão.] A Deu Retorno fornece ao Cliente as informações de que ele precisa para publicar o aviso de transferência internacional (Res. 19/2024, art. 17 §2º).

## 5. Segurança e sigilo
5.1. A Deu Retorno adota, no mínimo: conexão criptografada; separação de dados por cliente no banco, com regras que impedem acesso cruzado; login com permissões por usuário; registro de todo acesso da equipe Deu Retorno a dados do Cliente; cópias de segurança diárias guardadas por até 14 dias, com a cópia da conexão do WhatsApp cifrada; acesso interno restrito a quem precisa; ambiente de teste sem dados reais; registros (logs) técnicos sem conteúdo de mensagens.
5.2. Todas as pessoas da Deu Retorno com acesso aos dados se comprometem por escrito a manter sigilo (art. 47).
5.3. A Deu Retorno mantém o registro das operações de tratamento que faz como operadora (art. 37), em forma simplificada enquanto for agente de pequeno porte (Res. CD/ANPD nº 2/2022, art. 9º).

## 6. Acesso da equipe Deu Retorno
Para suporte e configuração, a equipe pode acessar a conta do Cliente em modo de leitura ("ver como o cliente"). Todo acesso fica registrado (quem, quando, o quê) e o Cliente pode ver esse registro [A CONFIRMAR: no painel ou a pedido]. Acesso com alteração só com pedido do Cliente registrado.

## 7. Incidentes de segurança
7.1. Se a Deu Retorno souber de um incidente de segurança que afete ou possa afetar dados dos contatos, avisa o Cliente **sem demora e em até 48 horas**, com o que se sabe até ali: o que aconteceu, quais dados e quantos titulares, as medidas tomadas e as recomendadas. Informações que faltarem são enviadas assim que obtidas.
7.2. Cabe ao Cliente, como controlador, avaliar o risco e comunicar a ANPD e os titulares quando o incidente puder trazer risco ou dano relevante. O prazo é de **3 dias úteis** a partir do momento em que o Cliente souber que o incidente afetou dados pessoais (Res. CD/ANPD nº 15/2024, arts. 6º e 9º), contado em dobro se o Cliente for agente de pequeno porte e não houver risco à integridade física ou moral dos titulares. Dado de saúde é um dos fatores de risco relevante (art. 5º da mesma resolução). A Deu Retorno fornece as informações e ajuda a redigir as comunicações.
7.3. A Deu Retorno guarda o seu próprio registro de cada incidente, com as medidas tomadas, por pelo menos 5 anos, para ajudar o Cliente a cumprir o art. 10 da Res. CD/ANPD nº 15/2024.

## 8. Direitos dos titulares
8.1. A Deu Retorno encaminha ao Cliente em até 2 dias úteis os pedidos de contatos que receber (acesso, correção, exclusão, portabilidade, oposição, parar de receber mensagens) e não responde por conta própria, salvo instrução do Cliente.
8.2. O Cliente atende os pedidos pelo painel quando houver a função. Quando ela não existir ou o Cliente não conseguir, a Deu Retorno executa a pedido dele, em até 5 dias úteis, para que o Cliente cumpra o prazo de 15 dias do art. 19 da LGPD.
8.3. **Exclusão e lista de supressão:** quando um contato pede a exclusão dos seus dados, a Deu Retorno apaga as conversas e os dados dele, mas mantém na lista "não quero receber retomada" apenas um código derivado do número (hash), para nunca voltar a enviar retomada a quem pediu para parar. Esse código ainda é dado pessoal (art. 12 e art. 13 §4º), protegido como tal, e só serve para isso.

## 9. Retenção, devolução e exclusão
9.1. Conversas: apagadas automaticamente depois de [A CONFIRMAR: o padrão do sistema é 180 dias desde a mensagem; confirmar o valor em produção]. O Cliente pode pedir prazo menor por escrito. O registro das retomadas enviadas fica 90 dias.
9.2. Fim do contrato: a conta fica 30 dias em modo suspenso, para consulta e para o Cliente pedir uma cópia dos dados (devolução). Depois disso, a Deu Retorno encerra a conta e apaga os dados dos contatos, inclusive das cópias de segurança no ciclo delas (até 14 dias), salvo guarda obrigatória por lei. A Deu Retorno confirma a exclusão por escrito quando o Cliente pedir.
9.3. A lista "não quero receber retomada" do Cliente é apagada junto com a conta.

## 10. Auditoria e informações
10.1. A Deu Retorno fornece ao Cliente, quando ele pedir, em até 15 dias: descrição das medidas de segurança, lista atualizada de suboperadores, registros de acesso da equipe à conta dele e as informações necessárias para um relatório de impacto (art. 38), se o Cliente precisar fazer um.
10.2. Auditoria por documentos e questionário: a qualquer tempo, de forma razoável. Auditoria presencial ou por terceiro: no máximo uma vez a cada 12 meses (ou depois de um incidente), com 15 dias de aviso, por conta do Cliente, com sigilo e sem acesso a dados de outros clientes.

## 11. Responsabilidade
11.1. Cada parte responde pelos danos que causar por descumprir a LGPD ou este acordo. A Deu Retorno responde solidariamente, como se fosse controladora, quando descumprir a lei ou as instruções lícitas do Cliente (art. 42 §1º I).
11.2. O Cliente responde pela base legal, pela informação aos contatos, pela decisão de ligar a retomada e pelo conteúdo que configurar na IA.
11.3. Os limites de valor do contrato (cláusula 12) valem entre as partes e não limitam os direitos dos titulares.

## 12. Encarregados
Deu Retorno: [NOME], [E-MAIL DO ENCARREGADO]. Cliente: informado no painel (pode ser o próprio responsável).

## 13. Vigência
Vale enquanto o contrato durar e, quanto à exclusão e ao sigilo, até que sejam cumpridos. Em caso de conflito com o contrato, prevalece este acordo no que trata de dados pessoais.

---
*Nota interna (não publicar):* revisão de 26/11/2026; ver `00-relatorio.md`. O item 4.4 é o ponto mais frágil hoje: pedir à Anthropic as cláusulas-padrão brasileiras por escrito.
