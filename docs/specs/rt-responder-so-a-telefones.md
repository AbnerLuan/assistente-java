# RT: número em teste responde só a alguns telefones

## Objetivo
Testar a IA de verdade num WhatsApp que também recebe mensagens de outras pessoas, sem que ela responda a elas.

## Decisões
- A IA do número em teste responde só ao telefone do dono (dono, 2027-01-02).
- Configuração da instalação, sem tabela nem tela (sessão, 2027-01-02). O telefone fica só no `.env`.
- Formato errado derruba a subida, para a trava nunca virar "responde a todos".

## Escopo
- `assistente.resposta-restrita.telefones`: `<id do número>:<telefone com DDI>`, separados por vírgula; vazia = como hoje.
- Contato fora da lista no número restrito é tratado como "a IA não responde": a mensagem fica em Conversas, sem pedido à IA e sem envio. Vale também para a retomada, a memória do contato e as mensagens da agenda (aprovado e vencido).
- No `.env` da instalação: `ASSISTENTE_RESPOSTARESTRITA_TELEFONES`. A subida registra quantos telefones cada número restrito tem; sem essa linha no log, a trava não está valendo.

## Fora do escopo
- Tela, rota e mudança no contrato. O envio manual pelo painel e os avisos ao grupo interno e ao dono da agenda continuam.

## Arquivos e interfaces
- `PropriedadesDaRespostaRestrita` (nova), `ContatosIgnorados`, `EfeitosDaAgenda`, `RepositorioDaRetomada`, `RepositorioDaMemoria`, `application.properties`.

## Critérios de aceite
- **CART.1** Dado um número restrito, quando um telefone liberado escreve (com ou sem o nono dígito), então a IA responde.
- **CART.2** Dado um número restrito, quando outro contato escreve, então a mensagem é gravada e nada é pedido à IA nem enviado.
- **CART.3** Os outros números continuam respondendo a todos.
- **CART.4** Valor fora do formato reprova a subida, sem mostrar o telefone no erro.
- **CART.5** No número restrito, "Não é cliente" continua valendo, inclusive para o telefone liberado.
- **CART.6** No número restrito, retomada, memória e mensagem de agendamento aprovado não alcançam contato fora da lista.

## Testes exigidos
- CART.6: `RetomadaRestritaTest`, `MemoriaRestritaTest`, `EfeitosRestritosDaAgendaTest`.
- CART.1, 2, 3 e 5: `RespostaRestritaTest` (de ponta a ponta, com Evolution e IA falsas).
- CART.4: `PropriedadesDaRespostaRestritaTest` (unitário).

## Verificação ponta a ponta
- Suíte na esteira. Depois do deploy: configurar o `.env.atendimento`, recriar o serviço, conferir saúde e só então mudar o modo do número.
