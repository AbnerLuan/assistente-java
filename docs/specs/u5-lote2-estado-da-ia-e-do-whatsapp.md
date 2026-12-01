# U5 (Lote 2) — Estado da IA e do WhatsApp calculados num lugar só

Pedido: `docs/pedidos/2026-11-30-rodada-5/spec-u-ajustes-uiux-rodada-5.md`, itens U4 e U5. Branch `spec-u5-lote2-estado`.

## Objetivo
Hoje a mesma conta diz "a IA responde" e "não responde" conforme a tela, e "WhatsApp conectando" com o número principal conectado. O resultado esperado: o servidor calcula, por número, "a IA responde agora?" (com motivo) e "o WhatsApp está conectado?"; todas as telas leem desses dois campos.

## Causa confirmada
- U4: quatro regras. (a) `Modos.motivoDaResposta` (via `ResumoDosNumeros`) não olha conexão, serviços nem limite; (b) a regra real do envio está em `PreparacaoDoPedido` (ignorados, modo, serviços, provedor, estado da conversa, número parado, horário, limite por hora, limite de custo); (c) o checklist do Início usa "salvou uma vez" e "algum número conectado"; (d) o front tem `motivoEfetivo` (trata "conectando" como desconectado), o selo da conversa que só olha o estado da conversa, e o aviso de serviços olha o cliente inteiro.
- U5: `numero.status` copia o `state` da Evolution; depois do logout ela manda `connecting` e o número fica "conectando"; `sessao_encerrada` só existe em memória e o front a usa como dica.

## Decisões
- D1. Função pura `RespostaDaIa.decidir(Fatos) -> Resposta(responde, motivo, frase)`, em `atendimento/`. Ordem: `inativo` (só equipe) → `comandos` → `desconectado` → `desligado` (sombra = `sombra`, "acompanhado") → `sem_servicos` → `sem_provedor` (só equipe) → horário (`dentro_do_horario` quando o modo é só fora do horário) → `limite` → sim (`ia_primeiro`, `humano_primeiro`, `fora_do_horario`, `fora_do_horario_sem_horario`). `Modos.motivoDaResposta` passa a delegar a ela (mesmo contrato para quem o chama).
- D2. `LeitorDaRespostaDaIa` (`@Component`) carrega os fatos sob RLS (nunca sem contexto de cliente) e serve `ResumoDosNumeros` (equipe e número, `paraEquipe=true`) e o painel do cliente (`paraEquipe=false`: não lista número inativo e não considera provedor).
- D3. O envio NÃO muda. Divergências conhecidas e documentadas: (i) o envio só para com `status = desconectado`; a função trata como desconectado tudo que não é `conectado` de verdade (o campo `conexao` de D5), inclusive `conectando` sem QR pendente, porque sem sessão a Evolution não entrega; (ii) o limite diário por conversa (`limite_diario_usd`) é da conversa e não entra na função por número; (iii) conversa em estado diferente de `ia`, contato ignorado e "última mensagem não é do cliente" são exceções por conversa e continuam só no envio. O teste de paridade cobre os fatos iguais e fixa (i) como divergência esperada.
- D4. O limite de custo do mês é lido sem efeito colateral (`ConsumoDoCliente`/`LimitesDoCliente`, só no provedor nuvem), sem passar por `PortaoDosLimites.custoEstourado` (que registra aviso).
- D5. `EstadoDasConexoes.conexao(numeroId, status)`: `conectado` se `status = conectado`; `conectando` só com pareamento ativo (dentro de `PRAZO_PAREAMENTO`); senão `desconectado`. Campo novo `conexao` em `GET /api/numeros` (e nas saídas do mesmo `NumeroSaida`). `status` gravado e o que o envio usa não mudam.
- D6. `GET /api/cliente/painel` ganha `ia_por_numero[] = {numero_id, apelido, principal, conexao, com_servicos, responde, motivo, frase}` (só no modo cliente; omitido na operação, o golden da operação não muda; número inativo fora da lista). Os passos `conectar` e `base` passam a olhar o número principal (sem marcado, o primeiro); o passo `ia` é novo e só fica "feito" quando o número principal responde. A conexão de cada número vem de `/api/numeros` (campo `conexao`), que o front já relê a cada 15 s.
- D7. Formato do número do WhatsApp conectado: um formatador só (`whatsappLegivel`, "(85) 98466-2609") em Conexão, Meu WhatsApp, QR e lista de números; o jid da aba Técnico passa por `contatoDoWhatsapp`. `shared/telefone.ts` fica (formata o contato do cliente da clínica nas conversas; ver pendências).
- D8. O motivo de uma sessão encerrada ainda se perde no restart (fica só em memória). Sem migração; registrado em `docs/pendencias.md`.

## Escopo
Back: `RespostaDaIa`, `LeitorDaRespostaDaIa`, `Modos`, `ResumoDosNumeros` (motivos novos `desconectado`, `sem_servicos`, `limite`, campo `frase`), `EstadoDasConexoes.conexao`, `NumeroSaida.conexao`, `PainelDoCliente` (`ia_por_numero`, passos). Front: `motivo-ia.ts` (sem `motivoEfetivo`), `numero.page`, `aba-resumo`, `numeros.page`, indicadores, selo da conversa/lista, Configurar a IA (aviso de serviços por número), shell (selo do topo), Início (checklist), QR (formato), Técnico (formato). Docs: contrato, Atualizações, pendências.

## Fora do escopo
- Mudar o envio, o `numero.status` gravado, o agendador ou o webhook. Migração. Persistir o motivo da sessão encerrada. Limite diário por conversa na função. U1-U3 e Lotes 3 em diante.

## Arquivos e interfaces
- Novos: `atendimento/RespostaDaIa.java`, `atendimento/LeitorDaRespostaDaIa.java`.
- Alterados: ver Escopo. Contrato: `docs/contrato/openapi-atendimento.json` (descrições de `/api/numeros`, `/api/cliente/painel`, `/api/atendimento/numeros/resumo`; os esquemas de resposta já são abertos, sem mudança de rota).

## Critérios de aceite
- **CAU5.4.1** A função devolve, na ordem de D1, o primeiro motivo que vale; cada motivo tem teste, e a ordem é testada com dois motivos juntos.
- **CAU5.4.2** Para fatos iguais, `RespostaDaIa` e `PreparacaoDoPedido` concordam (D3); a divergência `conectando` sem QR está fixada em teste.
- **CAU5.4.3** `GET /api/atendimento/numeros/resumo` traz `motivo` e `frase` da função (inclui `desconectado`, `sem_servicos`, `limite`), por número e sem vazar entre clientes.
- **CAU5.4.4** `GET /api/cliente/painel` traz `ia_por_numero`; o passo "A IA responde" só fica feito quando o principal responde; senão mostra motivo e o botão que resolve.
- **CAU5.4.5** Selo da conversa e da lista: "IA respondendo" só se número e conversa deixam; conversa "Sim" e número que não responde mostra "IA pausada neste número".
- **CAU5.4.6** Meu WhatsApp e WhatsApp e IA usam a mesma frase, uma vez por tela; `motivoEfetivo` não existe mais.
- **CAU5.5.1** `conexao` é `conectado`, `conectando` (só com pareamento ativo dentro do prazo) ou `desconectado`; depois de logout (Evolution manda `connecting`) o número aparece `desconectado`.
- **CAU5.5.2** Selo do topo: "WhatsApp conectado", "<apelido> desconectado" ou "N números desconectados", levando a Meu WhatsApp; etiqueta e faixa leem só `conexao`.
- **CAU5.5.3** O passo "conectar" olha o número principal; se outro caiu, o aviso aparece fora do checklist.
- **CAU5.5.4** Todo número mostrado ao usuário passa por `whatsappLegivel` (conexão, Meu WhatsApp, QR em tela cheia, Técnico); nunca `...@s.whatsapp.net` nem 55... cru.

## Testes exigidos
- CAU5.4.1/2: unitário `RespostaDaIaTest` e `RespostaDaIaParidadeTest` (contra `PreparacaoDoPedido`).
- CAU5.4.3/4/5.5.1: integração das rotas (cliente e equipe, dois clientes isolados) e `EstadoDasConexoes`.
- CAU5.4.4-6, 5.5.2-4: specs Angular (Início, conversa, lista, Meu WhatsApp, numero.page, shell), `ng build`.

## Verificação ponta a ponta
Testes dos pacotes `atendimento`, `numeros`, `cliente`, `isolamento`; specs Angular afetados; `npx ng build`; capturas em `C:/Temp/wtr5l2-shots` (conta com um número conectado e outro com sessão encerrada; conversa com número pausado; 3 temas, 390 px).

## Revisão do lote (decisões da sessão principal)
- O passo `ia` usa fatos duradouros (conectado, modo com IA, serviços, provedor); `dentro_do_horario`, `limite` e `limite_hora` são passageiros e não desmarcam. Selo com `dentro_do_horario`: "IA responde fora do horário".
- Motivo novo `limite_hora` (limite do mês segue `limite`); `sem_provedor` também no painel do cliente, com frase própria; principal inativo entra em `ia_por_numero` (motivo `inativo`).
- Releitura forçada do painel mantém o painel atual em qualquer erro.
- CAU5.4.4 passa a ler assim: o passo `ia` só fica "feito" quando os fatos duradouros valem no principal.

