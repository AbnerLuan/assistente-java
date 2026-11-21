# 12a — ATENDIMENTO: a mensagem chega, o estado da conversa anda e a equipe é avisada

## Objetivo

Portar para Java o que o ATENDIMENTO faz com uma mensagem do WhatsApp **sem pedir decisão a nenhum provedor**:

- o caminho do webhook no perfil ATENDIMENTO (`_processar_no_modulo`);
- o registro da fala do cliente e do atendente;
- a máquina de estados da conversa (`ia`, `humano`, `silenciada`), com bloqueios e a volta à IA por tempo;
- o cálculo de quando a IA deve ser pedida (`responder_em`, pelos modos e pelo horário comercial no `Clock`);
- os comandos `#ia` e `#silenciar` no chat consigo mesmo;
- o aviso à equipe no grupo interno e os realertas;
- a retenção diária e a exclusão por titular.

Ao fim da 12a, o Java recebe a conversa do ATENDIMENTO como o Python e deixa o `responder_em` gravado igual. Ninguém
consome esse `responder_em` até a 12b, que traz o agendador, o pedido e a IA na nuvem. Nenhum teste fala com a
Evolution real, com a Anthropic ou com o endpoint da empresa.

## Decisões

- **D1. A spec 12 foi dividida em 12a e 12b** (recomendação, regra de autonomia, 2026-11-20).
  - O recorte do roteiro soma ~1.250 linhas de Python, contando linhas não vazias, sem comentário e sem docstring. Os
    arquivos são `__init__` 35, `estado` 294, `modos` 39, `comandos` 67, `horario` 101, `transferencia` 230, `pedido`
    110, `provedor` 65, `retencao` 135 e `nuvem` 170.
  - A conferência no Python mostrou duas peças sem as quais o recorte não funciona:
    - o agendador (`agendador.py`, 625). É ele que pede, envia e transfere. Sem ele, `provedor`, `nuvem`, `pedido` e
      as transferências automáticas não têm chamador (D2);
    - o caminho do webhook no ATENDIMENTO (`roteamento.py`, ~125), que a D2 da spec 08 deixou para a 12.
  - Com essas peças e o pedaço do `endpoint.py` que a nuvem usa (~120), o total fica em ~2.100 linhas, acima do teto
    de ~900 por spec.
  - **Fronteira.** A 12a é tudo o que acontece **sem pedir decisão a um provedor**, ~1.060 linhas: a mensagem chega,
    o estado anda, o atendente comanda, a equipe é avisada e os dados expiram. Só manda duas coisas ao WhatsApp, a
    resposta de comando e o aviso à equipe, e nunca chama LLM.
  - A 12b, ~1.035 linhas, é tudo o que **pede e entrega a decisão**: `pedido`, o resto do `provedor`, `nuvem`, o
    contrato da resposta e o agendador.
  - A 12b depende da 12a. A divisão espelha a do Python, que mexe nas mesmas tabelas por dois caminhos: o webhook
    grava o `responder_em` e o laço o consome.
- **D2. O agendador sai da spec 16 e entra na 12b.** O roteiro ("16: envio em massa e agendador") contava
  `agendador.py` junto com o envio em massa. A conferência mostrou que ele é o núcleo da conversa: faz o pedido, envia a
  resposta, aplica as transferências automáticas e recupera os interrompidos na subida. A 16 fica com o envio em massa
  e o envio pelo painel (`envio_massa.py`, `envio.py`, `rotas_envio.py`, ~800 linhas).
- **D3. Recorte da 12a**, conferido função por função:
  - `C:\Git\Assistente\modulos\atendimento\__init__.py` (35): `abrir_conversa`, `tratar`, `comando_consigo_mesmo`,
    `numero_criado`, `ao_subir`, mais os ganchos `numero_de_comandos` e `jid_e_do_numero_de_comandos` (D5). O
    `router()` é da 14 (painel) e da 13 (`/gateway/retorno`);
  - `estado.py` inteiro (294). `registrar_envio_em_massa` entra porque é estado, e o seu chamador vem na 16;
  - `modos.py` inteiro (39), com `motivo_da_resposta` (só a regra; a rota que a usa é da 14);
  - `horario.py` inteiro (101) e `comandos.py` inteiro (67);
  - `transferencia.py` inteiro (230): gatilhos (`turnos_da_ia`, `falhas_seguidas`, `ja_transferida_por`), aviso à
    equipe, realertas e `retomar_depois_da_queda`. Quem dispara as automáticas e chama `retomar_depois_da_queda` é o
    agendador (12b); as funções e o laço de realertas são daqui;
  - `retencao.py` inteiro (135): `ler_dias`, `expurgar`, o laço das 04:00 e `apagar_titular` com os fios da
    assistente técnica. A rota `DELETE` do titular é da 14;
  - `provedor.py`, só a escolha (~30): `ler_provedor`, `PROVEDOR`, `CHAVE_ANTHROPIC`, `nuvem_ativa`, `configurado` e
    `avisar_sem_provedor`. O `endpoint.avisar_sem_endpoint` (`endpoint.py:216-229`, ~12) vem junto, porque é a outra
    metade do aviso;
  - `roteamento.py`: `tratar_no_modulo` (`:232-238`), `TIPOS_DE_TEXTO`, `TIPOS_DE_MIDIA` e `TIPOS_DO_MODULO`
    (`:525-532`), `_legenda`, `_ids_do_numero` e `_entrada_do_modulo` (`:535-609`), e `_processar_no_modulo`
    (`:646-720`), menos o desvio para `_comando_do_colaborador` (D5).
- **D4. O encaixe da spec 13** (gateway, endpoint e retorno da empresa) é uma interface com padrão nesta entrega:
  - `atendimento/EmpresaDoAtendimento`:
    - `configurado()`: padrão `false`, o `endpoint.configurado()` sem `ATENDIMENTO_LLM_URL`;
    - `gatewayAtivo()`: padrão `false`, o Python sem `ATENDIMENTO_LLM_MODO=gateway`.
  - Com o provedor `empresa` (o padrão), a 12a se comporta como o Python sem o endpoint configurado. O pedido não é
    agendado, e o WARNING `Atendimento: número <id> em modo sombra, mas o endpoint da empresa não está configurado
    (ATENDIMENTO_LLM_URL): nenhum pedido é feito` (`endpoint.py:228-229`) sai uma vez por número por hora.
  - A 12a não lê `ATENDIMENTO_LLM_URL`, `ATENDIMENTO_LLM_AUTH_CABECALHO` nem `ATENDIMENTO_LLM_AUTH_VALOR`. Quem lê é a
    13.
- **D5. Número de comandos (spec 27 do Python).**
  - Entram os dois ganchos só de leitura que impedem o número de comandos de abrir conversa:
    - `numero_de_comandos` e `jid_e_do_numero_de_comandos` (`tarefas.py:75-98`);
    - `estado.numero_de_comandos_id` e `comandos_autorizados` (`estado.py:63-76`).
  - O tratamento da mensagem do colaborador vai para a 13: `_comando_do_colaborador` (`roteamento.py:612-643`),
    `origem_do_remetente` e `comando_do_colaborador`. Fica a interface `atendimento/ComandoDoColaborador`, chamada onde
    o Python chamaria `_comando_do_colaborador`. O padrão grava o DEBUG `Mensagem <id> ao número de comandos (instância
    <i>): tratada na spec 13` e não grava nada no banco. O papel `comandos` só se configura pela rota da 14, então em
    produção esse padrão nunca roda.
- **D6. Atomicidade igual à do asyncio.**
  - O Python é de uma thread só, e cada trecho sem `await` é atômico. Isso vale também para as mudanças de estado do
    painel e dos comandos, que não seguram o lock da conversa (`agendador.py:479-482`).
  - No Java, cada função de `estado.py`, `transferencia.py` e `retencao.py` que no Python roda sem `await` vira **uma
    transação** `BEGIN IMMEDIATE` na conexão única (o pool é de 1, spec 03). As leituras de antes do `with
    db.transacao()` ficam dentro dela. Exemplos: `voltar_por_timeout`, `agendar_resposta`, `mudar_estado` e
    `transferir`.
  - O lock da conversa (`LocksDeConversa`) só é pego onde o Python o pega. É o mesmo raciocínio da D3 da spec 07.
- **D7. Peças reaproveitadas, sem duplicar regra:**
  - `FilaDaConversa` (D7 da 08) dá a ordem de chegada; `LocksDeConversa`, `TravasDeEnvio` e `Canais.doNumero` vêm da
    03 e da 08;
  - os envios em dúvida (`ecoEmDuvida`, D8 da 08) passam a ter aqui o seu consumidor;
  - `Entrada` e `idsDoBot` vêm da 08; o `Transcritor` vem da 10;
  - `EscritaDoHistorico.conteudoDoUsuario`, `MARCADORES` e `escaparDigitado` vêm da 10; `ExibicaoDeMensagem` vem da
    06;
  - `Jids` (`telefone_do_jid`, `identidade`, `limparNome`) e `Lids` vêm da 03;
  - `RepositorioDeConversas` (`obter_conversa`, `conversa_por_jid`) vem da 06; `tocar_conversa` e `gravar_mensagem`,
    da 08;
  - o JSON no formato do `json.dumps`, com separadores `", "` e `": "` e `ensure_ascii` como em cada ponto do Python,
    vem da 06;
  - `PythonTexto`, para o `\s` e o `\d` Unicode do Python, vem da 08; `Monotonico` vem da 07.

  O `GanchoNumeroCriado` (spec 02) passa a chamar `ConfigDoAtendimento.garantirConfig`, sem duplicar o `INSERT`.
- **D8. Sem registro genérico de módulos.** O Python tem `modulos/` com `REGISTRADOS` e `de_conversa_nova`, mas só
  existe o módulo `atendimento`, e só no ATENDIMENTO.
  - O Java liga o `ProcessadorDoAtendimento` da spec 03 direto ao `atendimento/ProcessadorDoModulo`.
  - `tratar_no_modulo` confere `destino_modulo == "atendimento"`. Com outro valor, grava o WARNING `Conversa <id> aponta
    para o módulo <repr>, que não está registrado neste perfil` (`roteamento.py:235-236`).
- **D9. Separação dos perfis (garantia 8).**
  - Todo bean de `atendimento/` leva `@NoPerfilAtendimento`, uma anotação nova em `nucleo/`: um
    `@ConditionalOnProperty` sobre `assistente.perfil=ATENDIMENTO`. No PESSOAL esses beans nem existem, como o módulo
    nem é importado no Python (`modulos/__init__.py:24-27`).
  - O `ProcessadorDoAtendimento` padrão da spec 03 continua só no PESSOAL, onde nunca é chamado.
- **D10. Horário pelo `Clock`.**
  - `agora_no_fuso(fuso)` é o instante do `Clock` no fuso do número: `ZonedDateTime.now(relogio)` convertido para
    `ZoneId.of(fuso)`, como o `agora_utc().astimezone(ZoneInfo(fuso))` de `relogio.py`.
  - `db.agora()` é a hora local do `Clock`, sem fuso, em segundos (`RepositorioDeNumeros.agora`).
  - O fuso é válido quando passa no regex do Python (`horario.py:124`) e está em `ZoneId.getAvailableZoneIds()`, com
    maiúsculas e minúsculas exatas. É divergência aceita: um nome que só o `tzdata` do Python conhece (`Factory`,
    `localtime`) ou a grafia com outra caixa num sistema de arquivos sem caixa vira "fuso desconhecido" no Java.
    `ZoneId.of("Z")` e afins não valem, porque não estão nessa lista.
- **D11. Tarefas de fundo.**
  - O laço de realertas (a cada 60 s) e o da retenção (às 04:00 do `Clock`) sobem no ATENDIMENTO por
    `atendimento/TarefasDoAtendimento` (`SmartLifecycle`).
  - Ficam ligados por `assistente.atendimento.tarefas-de-fundo`: padrão `true`, `false` no `application-test.yml`. É a
    fixture do Python que troca os laços, como a D9 da 07 e a D14 da 08.
  - Nos testes, `Realertas.realertar()` e `Retencao.expurgar(momento)` são chamados direto.
  - No Python os realertas são filho do agendador e começam depois da recuperação (`agendador.py:850`). A 12b move a
    subida deles para lá, sem mudar o comportamento.
- **D12. Configuração lida na subida, recusada como no Python:**
  - `ATENDIMENTO_PROVEDOR` (`assistente.atendimento.provedor`): vazio ou ausente vale `empresa`. Outro valor derruba a
    subida com `ATENDIMENTO_PROVEDOR precisa ser empresa ou nuvem (ou ficar vazia, que é empresa)`
    (`provedor.py:271-273`). `nuvem` sem `ANTHROPIC_API_KEY` derruba com `ATENDIMENTO_PROVEDOR=nuvem precisa da
    ANTHROPIC_API_KEY desta instalação no .env do atendimento` (`:275-277`). Nenhuma das mensagens leva o valor lido;
  - `RETENCAO_MENSAGENS_DIAS` (padrão 180) e `RETENCAO_PEDIDOS_DIAS` (padrão 90) aceitam de 1 a 3650, só com 1 a 4
    dígitos ASCII. Fora disso derrubam com `<NOME> precisa ser um número de dias de 1 a 3650` (`retencao.py:387-393`).
  - Tudo só no ATENDIMENTO: no PESSOAL essas variáveis nem são lidas.
- **D13. Avisos "uma vez por hora"** (`provedor.py:311-325`, `endpoint.py:216-229`): por número, num mapa em memória
  com o `Monotonico` (comparação `agora - ultimo < 3600`), zerado na subida.
- **D14. Logs.** Mesmos textos do Python, com `getSimpleName()` onde o Python põe `type(e).__name__` (D16 da 07). Nenhum
  texto de mensagem do cliente ou do atendente vai para o log, nem nenhum telefone além dos que o Python já loga (o jid
  em "sem módulo").
- **D15. Testes portados com troca de preparo.**
  - No Python, a configuração do número sobe pelo `PUT /api/atendimento/numeros/{id}/config`, que é rota da 14. No
    Java ela é semeada por `ConfigDoAtendimento.atualizarConfig` (o mesmo `atualizar_config`, `estado.py:87-96`), e o
    teste confere o comportamento, não a rota.
  - Teste cuja asserção é a própria rota fica com a 14.
- **D16. Trava absoluta.**
  - Nenhum WhatsApp real: só a `EvolutionFalsa` no loopback, e o canal no profile `test` recusa URL fora dele (D16 da
    08).
  - Nenhuma Anthropic real: a `AnthropicFalsa` da 10 fica como sentinela, e todo teste da 12a termina conferindo **zero**
    pedidos a ela, como o `assert claude.chamadas == []` do Python.
  - Nenhum endpoint de empresa: a 12a nem tem cliente para isso.
  - O `SemRedeTest` segue cobrindo toda URL externa.
- **D17. Paridade** em `scripts/paridade/paridade_atendimento.py --parte a`, nas portas 19200-19299. Os detalhes estão
  na Verificação.

## Escopo

- O caminho do webhook no ATENDIMENTO (`ProcessadorDoModulo`), na ordem de `roteamento.py:646-720`, já dentro da
  `FilaDaConversa`:
  1. o grupo (`@g.us`) sai sem nada, nem pendente;
  2. o tipo fora de `TIPOS_DO_MODULO` sai com DEBUG;
  3. sob o lock `(numero_id, jid)`: o número de comandos vai para o encaixe da 13; o chat com o número de comandos é
     ignorado;
  4. `fromMe`: sem `key.id`, WARNING e para; com registro em `mensagem_enviada` deste número, é eco; o eco em dúvida é
     consumido. A mensagem de outro número do bot é ignorada;
  5. `idsDoBot`. O `fromMe` sem o telefone do próprio número falha fechado;
  6. o chat consigo mesmo vira comando só se for `fromMe` no jid do telefone do número, e nunca vira conversa;
  7. conversa existente não autorizada ou sem destino válido é ignorada;
  8. monta a `Entrada` (texto, imagem sem baixar, áudio transcrito até 120 s, mídia com legenda);
  9. abre a conversa se não existe (o `fromMe` abre sem apelido) e trata no módulo: o atendente vira
     `registrar_atendente`, e o cliente vira `registrar_cliente` e `agendar_resposta`.
- `ConfigDoAtendimento`: `garantir_config`, `garantir_configs` na subida (`ao_subir`), `config`, `atualizar_config`,
  `numero_de_comandos_id`, `comandos_autorizados` e `tem_conversa_aguardando`.
- `EstadoDaConversa`, a máquina de estados: `garantir_linha`, `linha`, `_evento`, `_trocar_estado`, `abrir_conversa`,
  `registrar_cliente`, `registrar_atendente` (com `origem` e `dentro`), `registrar_envio_em_massa`, `voltar_por_timeout`,
  `agendar_resposta`, `_ligar_resposta_do_atendente`, `mudar_estado`, `respostas_na_ultima_hora`, `parar_por_limite` e
  `transferir`.
- `BloqueiosDeContato`: `bloqueado`, `listar_bloqueios`, `conversa_do_atendimento`, `bloquear` e `desbloquear`.
- `Modos`: `REAIS`, `real`, `responder_em`, `motivo_da_resposta` e `MOTIVOS_QUE_RESPONDEM`.
- `HorarioComercial`: `validar_horario`, `validar_fuso`, `dentro_agora`, `dentro_do_horario` e `verificador`, com
  `HorarioInvalido`.
- `ComandosDoAtendente`: `normalizar_telefone`, `formas_do_telefone`, `executar` e `tratar`.
- `Transferencias`: `AUTOMATICAS`, `turnos_da_ia`, `falhas_seguidas`, `ja_transferida_por`, `motivo_para_equipe`,
  `transferida_pelo_sistema`, `motivo_da_conversa`, `formatar_telefone`, `ultima_do_cliente`, `texto_do_aviso` e
  `avisar`.
- `Realertas`: `retomar_depois_da_queda`, `realertar` e o laço.
- `Retencao`: `ler_dias`, `expurgar`, `segundos_ate_o_expurgo`, o laço, `apagar_titular`, `_apagar_fios_da_assistente`,
  `_citam_a_conversa` e `_padrao_do_telefone`.
- `EscolhaDoProvedor`: `ler_provedor`, `nuvem_ativa`, `configurado` e `avisar_sem_provedor`, mais o aviso sem endpoint.
- Os encaixes `EmpresaDoAtendimento` (D4) e `ComandoDoColaborador` (D5), com os padrões.
- `TarefasDoAtendimento` (D11), `@NoPerfilAtendimento` (D9) e as chaves novas no `application.properties` e no
  `application-test.yml`.
- Testes portados (lista em Testes exigidos), a parte `a` da paridade e a seção da fatia 12a no `docs/poc-medicao.md`.

## Fora do escopo

- **12b:**
  - `pedido.py`, o resto do `provedor.py` (`chamar`, `limite_atingido`, `concorrencia`, `transporte`), `nuvem.py`,
    `Resultado`/`validar` do `endpoint.py` e `agendador.py`;
  - quem consome `responder_em`, faz o pedido, envia a resposta da IA e dispara as transferências automáticas;
  - a recuperação na subida.
- **13:** o cliente HTTP do endpoint da empresa (`endpoint.py`, menos o que a D3 trouxe), `gateway.py`, `retorno.py`,
  `tarefas.py` (menos os ganchos da D5), `_comando_do_colaborador`, `pedido.de_teste`, a integração técnica, e a
  leitura e validação de `ATENDIMENTO_LLM_URL`, `ATENDIMENTO_LLM_AUTH_*`, `ATENDIMENTO_LLM_MODO` e afins.
- **14:** todas as rotas `/api/atendimento/*`, inclusive a configuração por número (validações de faixa do `PUT`), os
  bloqueios pela API, a mudança de estado pelo painel, a exclusão por titular pela API, a lista de aguardando, o
  resumo dos números e os modos.
- **15, 16 e 17:** indicadores e sugestões; envio em massa e envio pelo painel (quem chama `registrar_envio_em_massa` e
  `registrar_atendente(origem='painel_mensagem', dentro=...)`); assistente técnica (a 12a só apaga os fios dela na
  exclusão por titular).
- **18:** o expurgo diário de `webhook_evento` e `mensagem_enviada` (pendência da spec 03), o deploy e o compose.
- Mudança de schema, rota HTTP nova ou qualquer envio de mídia.

## Arquivos e interfaces

- **`nucleo/`:** `NoPerfilAtendimento`, uma anotação com `@ConditionalOnProperty(name = "assistente.perfil",
  havingValue = "ATENDIMENTO")`.
- **`atendimento/`** (pacote novo; todo bean leva `@NoPerfilAtendimento`):
  - `ProcessadorDoModulo`, que implementa `webhook/ProcessadorDoAtendimento`, com `EntradaDoModulo`
    (`_entrada_do_modulo`, `_ids_do_numero`) e `TiposDoModulo`;
  - `ModuloAtendimento`: `abrirConversa`, `tratar`, `comandoConsigoMesmo`, `numeroDeComandos`,
    `jidEDoNumeroDeComandos` e `aoSubir`;
  - `ConfigDoAtendimento`, com o record `Config` (todas as colunas de `atendimento_config`);
  - `EstadoDaConversa`, com o record `LinhaDeEstado` e `EstadoRecusado`;
  - `BloqueiosDeContato`, `Modos`, `HorarioComercial` (com `HorarioInvalido`), `ComandosDoAtendente`, `Transferencias`,
    `Realertas` e `Retencao` (com `ErroConfiguracao`);
  - `EscolhaDoProvedor`, `EmpresaDoAtendimento` (interface), `EmpresaNaoConfigurada` (o padrão),
    `ComandoDoColaborador` (interface), `ComandoDoColaboradorPadrao` e `TarefasDoAtendimento`.
- **Alterados:**
  - `numeros/banco/GanchoNumeroCriado` passa a chamar `ConfigDoAtendimento.garantirConfig`;
  - `webhook/TratadoresPadrao`: o `ProcessadorDoAtendimento` padrão só no PESSOAL.
- **Configuração:**
  - `assistente.atendimento.provedor` (`${ATENDIMENTO_PROVEDOR:}`);
  - `assistente.atendimento.retencao-mensagens-dias` e `-pedidos-dias` (`${RETENCAO_*_DIAS:}`);
  - `assistente.atendimento.tarefas-de-fundo` (`true`; `false` no teste).
  - A presença de `ANTHROPIC_API_KEY` vem do `nucleo/Segredos` (spec 10), lida só como booleano aqui.
- **Tabelas** (só leitura e escrita, sem DDL, garantia 2): `atendimento_config`, `atendimento_conversa`,
  `atendimento_evento`, `bloqueio_contato`, `conversa`, `mensagem`, `mensagem_enviada`, `meta` (só leitura),
  `atendimento_pedido` (resposta do atendente e retenção), `atendimento_comando`, `atendimento_envio_painel`,
  `atendimento_envio_lote`/`_item`, `assistente_tecnica_mensagem` e `uso` (retenção e titular).
- **Testes:**
  - `atendimento/BaseDoAtendimento`: profile `test`, `assistente.perfil=ATENDIMENTO`, dois números `atend-a`/`atend-b`
    e ajudantes `clienteDiz`, `atendenteDiz`, `comando` e `config(...)`;
  - `EvolutionFalsa` (grupo e próprio chat), `AnthropicFalsa` como sentinela, `TranscritorFalso`, `RelogioDeTeste` e
    `MonotonicoDeTeste`.

## Critérios de aceite

Os textos citados estão em `C:\Git\Assistente\modulos\atendimento\` (sem prefixo) ou no arquivo indicado.

- **CA12.1 Trava e segredos.**
  - No profile `test`, nenhum teste da 12a faz pedido fora do loopback.
  - Todo teste de integração termina com **zero** pedidos à `AnthropicFalsa` e com os `sendText` feitos só à
    `EvolutionFalsa`.
  - Com `ATENDIMENTO_LLM_AUTH_VALOR=SEGREDO-SENTINELA-12A` no ambiente do teste, a sentinela não aparece em nenhum log,
    tabela ou corpo enviado à falsa, porque a 12a nunca lê a variável (D4).
  - O texto das mensagens do cliente não aparece em nenhum log da 12a (D14).
- **CA12.2 Subida e configuração.**
  - Com `ATENDIMENTO_PROVEDOR` ausente, vazio ou `empresa`, o provedor é `empresa`. Com `xyz`, a subida falha com o
    texto de `provedor.py:271-273`, sem `xyz`. Com `nuvem` e sem chave (ou chave em branco), falha com `:275-277`.
  - `RETENCAO_MENSAGENS_DIAS` com `0`, `3651`, `-1`, `1e3`, `٣` ou `10000` derruba com `retencao.py:392`; vazio vale
    180.
  - Na subida, todo número sem linha em `atendimento_config` ganha uma, com o modo `desligado` e
    `mensagem_transferencia = "Vou verificar os detalhes com atenção e já te retorno."` (`estado.py:31`, `:45-51`). A
    linha que já existe não muda.
  - `config()` de número sem linha cria a linha na primeira leitura (`:54-60`).
- **CA12.3 Filtros antes do lock** (`roteamento.py:652-656`, `:525-532`).
  - A mensagem de grupo não grava nada, nem pendente nem conversa.
  - `reactionMessage`, `protocolMessage`, `pollCreationMessage` e tipo ausente gravam nada e dão 200.
  - Os nove tipos de mídia de `:528-531` são aceitos.
- **CA12.4 Cliente novo** (`estado.py:106-113`, `:149-187`; `db.py:283-295`).
  - A primeira mensagem cria uma conversa só: `autorizada=1`, `destino_tipo='MODULO'`, `destino_modulo='atendimento'`,
    o `limite_diario_usd` da config naquele momento e o apelido do `pushName` limpo.
  - A linha de estado nasce `ia`, ou `silenciada` se o contato está bloqueado no número.
  - A mensagem fica com papel `user`, carimbo e texto escapado (`conteudo_do_usuario`), `autor_nome` e `wa_msg_id`.
  - `ultimo_cliente_em` é gravado.
  - O apelido nulo, de conversa aberta pelo atendente, é preenchido pela primeira mensagem do cliente com nome.
  - O texto vazio ou só de espaços não cria nada.
  - Trocar o limite na config depois não muda o da conversa existente.
- **CA12.5 Entrada** (`roteamento.py:555-609`, `estado.py:26`, `:160-164`).
  - A imagem é gravada com `[imagem] <legenda>`, sem baixar.
  - A mídia é gravada com `[mídia] <legenda>`.
  - O áudio acima de 120 s, sem duração, com duração `NaN`, `Infinity`, `bool` ou negativa grava `[áudio] (não
    transcrito)` sem chamar `getBase64FromMediaMessage`.
  - O áudio de 0 a 120 s (o 120 inclusive) baixa e grava a transcrição do `TranscritorFalso`. Se a transcrição falha,
    grava `(não transcrito)`.
  - Em nenhum desses casos sai `sendText`. O "não entendi" do PESSOAL não existe aqui.
  - O texto digitado `[imagem] x` continua texto (escapado), e o painel não o mostra como imagem.
- **CA12.6 Atendente** (`estado.py:266-303`).
  - O `fromMe` sem registro grava papel `atendente`, com texto puro escapado e marcador só na mídia.
  - Zera `aguardando_humano_desde` e `alertas_enviados` e grava `ultimo_humano_em`.
  - Se o estado era `ia`, vira `humano`, com evento `estado_alterado`, origem `atendente_mensagem` e `dados_json =
    {"wa_msg_id": "<id>"}` no formato do `json.dumps`.
  - A segunda mensagem do atendente não gera outro evento. `silenciada` continua `silenciada`.
  - O pedido sombra mais recente iniciado há até 30 min, ainda sem resposta, recebe o texto como `resposta_atendente`.
    Só a primeira mensagem conta. Aos 31 min, nada (`:249-263`).
  - O atendente pode iniciar o contato: abre a conversa sem apelido.
- **CA12.7 Eco e outros números** (`roteamento.py:668-691`).
  - O `fromMe` com registro em `mensagem_enviada` **deste** número é eco e não grava nada. O registro de outro número
    não vale.
  - O `fromMe` sem `key.id` grava o WARNING `fromMe sem key.id na instância <i>: ignorado`.
  - O eco de um envio em dúvida da 08 (timeout ou `ok` sem `key.id`) é consumido uma vez, com o INFO `Eco de um envio
    sem confirmação da Evolution (<id>) ignorado`. O segundo eco igual vira atendente.
  - A mensagem de outro número do bot, pelo `key.id` ou por envio em curso, é ignorada.
  - O `fromMe` sem o telefone do número e com a Evolution fora grava o WARNING de `:690` e nada muda.
  - A sequência intercalada de cliente, duplicado, eco e atendente dá exatamente o histórico do Python
    (`test_sequencia_intercalada_com_duplicados_e_eco`).
- **CA12.8 Chat consigo mesmo e comandos** (`comandos.py`).
  - O `fromMe` no jid do telefone do número executa o comando; vindo pelo LID ou de outro chat, nunca. O chat consigo
    mesmo nunca vira conversa.
  - Respostas:
    - `#ia <tel>` responde `✅ IA reativada para <nome>`, e `#silenciar <tel>` responde `🔇 IA silenciada para <nome>`
      (`:82`). O nome é o apelido, senão o telefone do jid;
    - o comando desconhecido ou o telefone inválido responde `Comandos: #ia <telefone>, #silenciar <telefone>` (`:18`);
    - a conversa que não existe responde `Não achei conversa com <tel> neste número` (`:73`);
    - o contato bloqueado responde `Contato bloqueado no painel: desbloqueie antes` (`:19`);
    - texto sem `#` não tem resposta.
  - `normalizar_telefone` (`:27-37`): só `[0-9\s()+.\-]`; DDI 55 para 10 ou 11 dígitos sem `+`; o `+` vale depois de
    espaços e parênteses; de 8 a 20 dígitos. `formas_do_telefone` (`:40-48`) com e sem o nono dígito.
  - A resposta sai pelo canal do número sob o lock do próprio chat. `mensagem_enviada` é gravada antes de soltar
    (garantia 9), e o eco da resposta é ignorado. A falha de envio grava só o log de `:95` ou `:98`.
- **CA12.9 Conversas que não são do módulo** (`roteamento.py:703-718`, `:232-238`).
  - A conversa não autorizada grava o INFO `Ignorada: conversa <id> não autorizada`.
  - O destino `AGENTE` ou `SERVICO` grava o WARNING `Conversa <id> sem destino válido neste perfil (<repr>)` e nunca
    chama o cérebro da 10.
  - A pendente antiga continua ignorada.
- **CA12.10 Número de comandos** (D5).
  - A mensagem ao número com papel `comandos` vai ao `ComandoDoColaborador` e não abre conversa.
  - No chat com o número de comandos visto de outro número do bot (telefone com ou sem o nono dígito, ou LID), a
    mensagem é ignorada.
  - O padrão não grava nada no banco.
- **CA12.11 Quando pedir** (`estado.py:223-246`, `modos.py:458-474`). Tabela de casos, com `agrupamento_s=8` e
  `carencia_s=120`:
  - `desligado`: nada;
  - `sombra` e `ia_primeiro`: agora + 8 s. A segunda mensagem empurra;
  - `humano_primeiro`: agora + 120 s na primeira. As seguintes dão `max(responder_em, agora + 8)`, sem renovar a
    carência;
  - `so_fora_do_horario`: nada dentro do horário, agora + 8 s fora;
  - nos modos reais, só com estado `ia`. O `sombra` ignora o estado, menos `silenciada`;
  - sem provedor configurado, nada é agendado, e o aviso de `endpoint.py:228-229` ou de `provedor.py:324-325` sai uma
    vez por número por hora, de novo só depois de 3600 s no `Monotonico`;
  - `motivo_da_resposta` (`modos.py:477-498`) dá, para cada combinação, o primeiro motivo da lista.
- **CA12.12 Horário comercial pelo `Clock`** (`horario.py`).
  - Para o número com `{"sex": [["08:00","12:00"],["13:30","18:00"]], "feriados": ["2026-12-25"]}` e fuso
    `America/Sao_Paulo`, o `RelogioDeTeste` em UTC dá:
    - sexta 08:00:00 local: dentro;
    - 11:59:59: dentro;
    - 12:00:00: fora;
    - 13:30:00: dentro;
    - 18:00:00: fora;
    - sábado: fora;
    - 25/12: fora.
  - `{}` dá sempre fora. O mesmo instante com fuso `Asia/Tokyo` cai em outro dia.
  - O horário gravado inválido ou o fuso desconhecido dão fora, com o WARNING de `:196` ou de `:212-213`, sem exceção.
  - `validar_horario` e `validar_fuso` devolvem as mensagens de `:134`, `:137`, `:144`, `:149`, `:152`, `:157-158`,
    `:164`, `:167`, `:171`, `:178` e `:183`, com o corte de 100 e de 64 caracteres. Normalizam as faixas em ordem e os
    feriados sem repetição.
- **CA12.13 Volta à IA por tempo** (`estado.py:194-220`).
  - Com `retorno_ia_min=30`, o humano há 30 min exatos volta para `ia` na próxima mensagem do cliente, com evento
    origem `timeout` e `{"retorno_ia_min": 30}`. Há 29 min, continua.
  - Com `aguardando_humano_desde`, não volta.
  - A referência é a maior entre `ultimo_humano_em` e o último evento `para='humano'`: a passagem pelo painel conta.
  - `silenciada` não volta. Nada é enviado.
- **CA12.14 Máquina de estados** (`estado.py:133-146`, `:327-394`, `:411-438`).
  - `mudar_estado`:
    - o estado fora de `ia`, `humano` e `silenciada` dá `EstadoRecusado("estado deve ser ia, humano, silenciada")`;
    - o contato bloqueado dá `contato bloqueado neste número: desbloqueie antes de mudar o estado`, menos para
      `silenciada`;
    - a conversa sem linha dá `LookupError`;
    - devolve `false` se o estado já era o pedido;
    - `ia` limpa `aguardando_humano_desde`, e nos modos reais também `responder_em`.
  - Passar para `humano` num modo real zera `responder_em`. Passar para `silenciada` zera aguardando, alertas e motivo.
  - `bloquear` silencia a conversa do atendimento com evento `bloqueado`/`bloqueio`, e atualiza o motivo se já
    bloqueado. Não mexe em conversa de outro destino.
  - `desbloquear` leva `silenciada` para `humano`, nunca para `ia`, e devolve `false` sem bloqueio.
  - `transferir` só sai de `ia`. Grava `aguardando_humano_desde`, o motivo, `alertas_enviados=0`, `responder_em=NULL`
    e o evento com `{"motivo": ...}`. De outro estado, devolve `false` sem evento.
- **CA12.15 Isolamento (garantia 3).**
  - O mesmo cliente escrevendo a `atend-a` e `atend-b` tem duas conversas, com estados, eventos, bloqueios e
    `responder_em` independentes.
  - O `#ia` em `atend-a` não mexe na conversa de `atend-b`.
  - O mesmo `key.id` em dois números são duas mensagens.
  - Toda consulta da 12a filtra por `conversa_id` ou `numero_id`, nunca só por `jid`, o que se confere por leitura no
    revisor.
- **CA12.16 Concorrência na mesma conversa.**
  - 20 webhooks do mesmo jid, enviados juntos (cliente e atendente intercalados), dão uma conversa só, as mensagens na
    ordem de chegada (D7 da 08) e uma transição `ia→humano` só.
  - A primeira mensagem de dois webhooks simultâneos cria uma conversa.
  - O bloqueio aplicado no meio de uma rajada deixa a conversa `silenciada`. Nenhuma mensagem seguinte a tira de lá.
  - `mudar_estado` em 10 threads contra `registrar_atendente` termina num estado coerente, com um evento por transição
    efetiva. Nenhuma exceção de banco trancado sai do webhook, que sempre responde `200 {"ok": true}` (garantia 4).
  - A rajada em jids diferentes não espera um pelo outro.
- **CA12.17 Aviso à equipe** (`transferencia.py:111-244`). Texto exato, linha a linha:
  ```
  🔔 Cliente aguardando atendimento
  Número: <apelido ou instância>
  Cliente: <nome> (<42 99999-8888>)
  Motivo: <motivo>
  Última mensagem: "<texto>"
  ```
  - O telefone segue `formatar_telefone` (`:135-145`): 13 dígitos, 12 dígitos e estrangeiro com `+`. Sem nome nem
    telefone, fica `(sem telefone)`.
  - O motivo da automática vira o texto de `AUTOMATICAS` (`:31-41`), só se a origem foi `sistema`. Vazio vira `(sem
    motivo)`.
  - A última mensagem fica numa linha, com marcador de mídia, e é cortada em 100 caracteres com `…` (`:148-165`).
  - Sem grupo configurado, não envia. O número inativo grava o INFO de `:225-226`.
  - O aviso é enviado sob o lock `(numero_id, grupo)` e relê `_ainda_aguardando` já com o lock.
  - Grava `mensagem_enviada` com `conversa_id` nulo. A falha da Evolution grava o ERROR de `:239-240`, devolve
    `false` e nunca lança.
- **CA12.18 Realertas** (`transferencia.py:250-342`).
  - Com `alerta_sem_resposta_min=10`, só saem:
    - um realerta aos 20 min e outro aos 30 min de espera, no máximo 2;
    - nunca a menos de 10 min do último aviso ou da retomada.
  - O realerta começa com `⏰ Ainda aguardando (há <n> min)`.
  - `alertas_enviados` sobe **antes** do envio, só se não mudou desde a leitura, junto com o evento `aviso_equipe` de
    `{"realerta": n, "espera_min": m}`. O envio que falha não devolve a contagem.
  - O atendente respondendo entre a leitura e o envio cancela o realerta.
  - `retomar_depois_da_queda` grava `avisos_retomados` com `{"fora_desde": ...}` para cada conversa aguardando com
    menos de 2 realertas.
- **CA12.19 Retenção** (`retencao.py:405-540`).
  - Com o `Clock` em 2026-11-20 04:00, `expurgar` apaga:
    - as mensagens das conversas do atendimento com mais de 180 dias;
    - os pedidos e os comandos concluídos há mais de 90 dias;
    - os envios do painel incertos ou sem mensagem há mais de 30 dias;
    - os lotes encerrados há mais de 90 dias.
  - O que tem exatamente o prazo fica. Os pedidos e comandos em aberto ficam, e as conversas de outro destino ficam.
  - `segundos_ate_o_expurgo` dá o próximo 04:00 (às 04:00:00 em ponto, o de amanhã).
  - `apagar_titular` devolve as contagens de `:523-535`:
    - anonimiza `uso.jid` para `(apagado)` e mantém o bloqueio;
    - apaga os itens de lote com as duas formas do telefone;
    - apaga os fios da assistente técnica que citam a conversa (só inteiro JSON, nunca `true`) ou o telefone com
      separadores, mas não o telefone colado em outro dígito.
- **CA12.20 Separação dos perfis (garantia 8).**
  - Com `assistente.perfil=PESSOAL`, não existe nenhum bean de `atendimento/` (nem processador, nem laços, nem
    `ConfigDoAtendimento`), e `ATENDIMENTO_PROVEDOR=xyz` não derruba a subida.
  - O `fromMe` sem registro no PESSOAL não grava nada (`test_ca04_3_pessoal_fromme_sem_registro_nao_grava_nada`).
  - No ATENDIMENTO, a conversa antiga com destino `AGENTE` não chama o cérebro, e não há laço de lembretes nem bean da
    Central.
  - O canal recusa a instância sem `atend-` (D4 da 08).
- **CA12.21 Paridade da parte `a`** com `TOTAL DIFERENÇAS: 0` (Verificação).

## Testes exigidos

- **Unitários:**
  - `Modos.responderEm` e `motivoDaResposta`, em tabela;
  - `HorarioComercial`: bordas, fusos e todas as mensagens;
  - `ComandosDoAtendente.normalizarTelefone` e `formasDoTelefone`;
  - `Transferencias.formatarTelefone`, `textoDoAviso` e `motivoParaEquipe`;
  - `Retencao.lerDias`, `segundosAteOExpurgo` e `padraoDoTelefone`;
  - `EscolhaDoProvedor.lerProvedor`.
- **Integração** (`TesteDeIntegracao`, profile `test`, `BaseDoAtendimento`):
  - o webhook pelo `MockMvc` com payloads da Evolution;
  - envios e falhas pela `EvolutionFalsa`, inclusive o envio lento para os ecos;
  - `RelogioDeTeste` e `MonotonicoDeTeste`;
  - concorrência com threads reais (CA12.16);
  - subida falhando por contexto (CA12.2).
- **Portados de `C:\Git\Assistente\tests\`**, por função `test_` sem expandir o `parametrize` e com `// port:` no Java.
  A separação fina é conferida na fase vermelha, e as mudanças vão para as pendências.
  - `test_spec04_atendimento.py`: **65** de 129. Ficam fora:
    - 29 de rota, para a 14 (`test_api_*`, `test_bloqueio_*`, `test_put_config_*` e afins);
    - 35 de subida, migração 0004, bootstrap, PESSOAL e barreiras do canal, já portados nas specs 02-08 ou só do
      Python.
  - `atendimento/test_qa_spec05_horario.py`: **9** de 13 (4 da validação pelo `PUT`, 14);
  - `atendimento/test_qa_spec06_comandos.py`: **16** de 19 (3 do papel `comandos`, 13);
  - `atendimento/test_spec06_ia_respondendo.py`: **20** de 110: `#ia`/`#silenciar`, volta à IA por tempo,
    `test_modos_responder_em_unidade` e o atendente que limpa aguardando. O resto é da 12b, com 7 para a 13/14;
  - `atendimento/test_spec07_transferencia_alertas.py`: **22** de 60 (aviso, texto e realertas; 25 na 12b, 13 na 14);
  - `atendimento/test_qa_spec07_alertas.py`: **13** de 34 (15 na 12b, 6 na 14);
  - `atendimento/test_spec08_retencao_titular.py`: **30** de 48 (5 na 12b, 12 na 14, 1 na 17);
  - `atendimento/test_spec08_deploy.py`: **6** de 59 (`ler_dias` e o provedor na subida; o resto é deploy, da 18);
  - `atendimento/test_spec12_nuvem.py`: **8** de 79 (`test_ca12_1_*` e `test_ca12_2_*` do `ler_provedor` e
    `test_ca12_9_empresa_configurado_ignora_a_chave`; 51 na 12b);
  - `atendimento/test_spec43_passagem.py`: **3** de 7 (texto padrão da passagem);
  - `atendimento/test_qa_spec43_ataques.py`: **3** de 6;
  - `atendimento/test_qa_revisao_final.py`: **5** de 21;
  - `atendimento/test_revisao_final_05_07.py`: **11** de 26;
  - `atendimento/test_spec27_comandos.py`: **4** de 38 (o número de comandos não abre conversa; o resto é da 13);
  - `atendimento/test_qa_spec27_ataques.py`: **6** de 54 (idem).

  Somam **~221 portados**.
- **Novos:**
  - CA12.1 (sentinela de segredo);
  - CA12.16 (concorrência com threads, que o Python não precisa);
  - CA12.20 (contexto PESSOAL sem beans);
  - a atomicidade da D6: `voltar_por_timeout` com um `mudar_estado` no meio não grava dois eventos.
- **Dado sintético:** telefones `55429...`, `example.com`, grupo `120363000000000000@g.us`, nenhum dado real.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01-11.
- **`scripts/paridade/paridade_atendimento.py --parte a`:**
  - **Portas** 19200-19299: Evolution falsa 19201, Anthropic falsa sentinela 19202, Python 19210 e Java 19220. Um lado
    por vez, cada um num banco copiado do mesmo seed (como a 11b).
  - **Recusa rodar:**
    - se `EVOLUTION_URL` não for `http://127.0.0.1:19201` ou `ANTHROPIC_BASE_URL` não for `http://127.0.0.1:19202`;
    - se `ATENDIMENTO_LLM_URL` ou `ATENDIMENTO_LLM_AUTH_VALOR` estiverem no ambiente;
    - se houver `.env` no diretório;
    - se o banco for `memoria.db*`.
  - **Ambiente:**
    - `PERFIL=ATENDIMENTO`, `TZ=America/Sao_Paulo`, segredos sintéticos;
    - `ATENDIMENTO_PROVEDOR=nuvem` com `ANTHROPIC_API_KEY=sk-sintetica`, para o `responder_em` ser gravado;
    - `agrupamento_s=3600` e `carencia_s=7200`, para nada vencer durante a corrida.
  - **Seed:**
    - três números `atend-*`, com telefone gravado, um por modo real, e mais um `sombra`, um `desligado` e um
      `so_fora_do_horario` com o horário montado pelo script para cobrir ou não o minuto atual;
    - um grupo interno;
    - bloqueios;
    - uma conversa `humano` há 31 min, uma aguardando há 25 min com `alerta_sem_resposta_min=10` e uma conversa antiga
      com destino `AGENTE`;
    - `meta.atendimento_vivo_em` com a hora da subida, para o Python não aplicar a retomada da queda, que é da 12b;
    - nenhum pedido em aberto.
  - **Sequência** (webhooks pela porta do lado):
    - cliente novo com texto, `extendedTextMessage`, imagem com legenda, mídias, áudio de 300 s e áudio sem duração
      (sem transcrição dos dois lados);
    - `fromMe` atendente, eco registrado, `fromMe` sem `key.id`, grupo e `reactionMessage`;
    - comandos no próprio chat: `#ia`, `#silenciar`, `#xyz`, `#ia 123`, telefone sem conversa, contato bloqueado e
      nono dígito;
    - volta à IA por tempo e cliente bloqueado;
    - espera de 70 s pelo realerta.
  - **Compara:**
    - os `sendText` à falsa (jid e texto, em ordem por jid);
    - as tabelas `conversa`, `mensagem`, `atendimento_conversa`, `atendimento_evento` (`dados_json` cru),
      `atendimento_config` e `mensagem_enviada`. `meta` fica fora;
    - `responder_em` normalizado como diferença em segundos para `ultimo_cliente_em`, e os outros horários
      normalizados;
    - zero pedidos à Anthropic falsa dos dois lados.
- **`docs/poc-medicao.md`, seção "Fatia 12a: ATENDIMENTO, estado da conversa, comandos, avisos e retenção":**
  - suíte e paridade (passos e diferenças);
  - tamanho contra ~1.060 linhas de Python;
  - portados contra novos;
  - divergências aceitas (D10);
  - etapas com relógio e tokens;
  - fator por linha, comparado com a 06 (estado em banco) e a 08 (envio sob lock).
