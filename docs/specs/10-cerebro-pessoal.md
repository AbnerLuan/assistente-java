# 10 — Cérebro do PESSOAL: laço do LLM, ferramentas, memória automática, custos, serviço e transcrição

## Objetivo

Preencher os três ganchos que a spec 08 deixou (`CerebroDoAgente`, `EncaminhamentoAoServico` e `Transcritor`) com o
que o Python faz depois de decidir que a mensagem vai ao destino:

- o laço do Claude com ferramentas (`web_search`, `lembretes`, `historico`), restrito às ferramentas habilitadas
  (garantia 6);
- a gravação do par de mensagens e a memória automática (fatos e resumo gerados pelo Haiku);
- uma linha em `uso` com o custo de cada chamada;
- o encaminhamento ao serviço externo pela rede segura;
- a transcrição de áudio.

Com isso o PESSOAL responde no Java como no Python. Nenhum teste nem script fala com a Anthropic real, com a Evolution
real ou com um serviço real. Tudo vai para servidores falsos no loopback, com roteiro determinístico.

## Decisões

- **D1. Recorte** (recomendação, regra de autonomia, 2026-11-20). Entram:
  - `C:\Git\Assistente\agentes.py`:
    - constantes e `carimbo_agora` (`:29-52`);
    - ferramentas de lembrete `criar_lembrete`, `listar_lembretes` e `cancelar_lembrete` (`:57-80`);
    - registro de ferramentas, `_busca_na_web`, as definições de lembrete e histórico, `buscar_historico`,
      `nomes_das_ferramentas`, `ferramentas_do_agente` e `ferramentas_da_conversa` (`:179-339`);
    - system prompt e laço: `ler_perfil`, `de_quem`, `montar_system_prompt`, `conversar` e `_conversar` (`:378-536`);
    - memória: `trecho_da_conversa`, `agente_da_conversa`, `PROMPT_EXTRACAO`, `extrair_fatos`, `PROMPT_RESUMO`,
      `corte_da_janela` e `resumir_historico` (`:539-741`);
    - escrita do histórico: `quem_fala`, `prefixo_do_usuario`, `_escapar_linha`, `escapar_digitado`,
      `conteudo_do_usuario` e `conteudo_do_assistente` (`:824-838`, `:902-904`, `:918-934` e `:1018-1024`);
    - o resto do `responder`, do `carimbo_agora` em diante (`:1060-1113`).
  - `C:\Git\Assistente\custos.py:1-93`: `Preco`, `PRECOS`, `PRECO_BUSCA_WEB`, `preco_do_modelo`, `contagens`,
    `custo_usd` e `registrar`. Vieram da spec 06 (D2 dela).
  - `C:\Git\Assistente\roteamento.py:122-179`: `encaminhar_para_servico` e `postar_no_servico`.
  - `C:\Git\Assistente\whatsapp.py:130-158`: `transcrever`. Veio da spec 08 (D2 dela).
  - As funções do `db.py` que esse caminho chama e que o Java ainda não tem:
    - `sem_acento` (`:54-61`);
    - `gravar_mensagem`, `janela`, `contexto` e `tamanho_da_janela` (`:453-506`);
    - `mensagem_continua`, `_escapar_like`, `buscar_mensagens` e `separar_para_extracao` (`:526-569`);
    - `gravar_uso` (`:570-594`);
    - `criar_lembrete`, `lembretes_pendentes` e `cancelar_lembrete` (`:651-674`).

    `gravar_resumo`, `limpar_contexto`, fatos e perfil já estão no Java (spec 06).

  Somam **~745 linhas** de Python (não vazias, sem comentário e sem docstring), contadas por script:
  - `agentes.py`: ~502;
  - `custos.py`: ~65;
  - `roteamento.py`: ~47;
  - `whatsapp.py`: ~17;
  - `db.py`: ~114.

  O roteiro previa ~900, com comandos, limite e lembretes, que a spec 08 levou. **Fica numa spec só**, abaixo do teto
  de ~900. Se a implementação estourar, a divisão já está pronta:
  - **10a**: cliente Anthropic, laço, ferramentas, custos, system prompt e escrita do histórico (D2 a D7, D9 e D10);
  - **10b**: memória automática, serviço e transcrição (D8, D11 e D12).

  A 10a já entrega resposta real. A 10b só acrescenta efeitos depois da resposta ou em outro destino.
- **D2. Cliente da Anthropic por HTTP cru, não pelo SDK Java** (recomendação). `agentes/ClienteAnthropic` faz
  `POST {assistente.anthropic.url}/v1/messages` com o corpo montado em árvore Jackson. O Java não usa o SDK Java por
  três motivos:
  - o corpo precisa sair igual ao do Python, com `cache_control` no topo, `output_config.effort`, ferramentas de
    servidor (`web_search_20260209`) e os blocos da resposta ecoados crus;
  - a paridade compara o pedido recebido pela Anthropic falsa;
  - a spec 05 já fala com `/v1/models` do mesmo jeito.

  O cliente reproduz o comportamento do `anthropic==1.8.0` do `.venv` do Python (conferido em
  `anthropic/_constants.py` e `_base_client.py:830-910`):
  - cabeçalhos `x-api-key` (a `ANTHROPIC_API_KEY` crua do `nucleo/Segredos`), `anthropic-version: 2023-06-01` e
    `content-type: application/json`;
  - timeout de 120 s **por etapa** (`AsyncAnthropic(timeout=120)`, `agentes.py:30`): conexão e cada leitura, pelo
    `ClienteHttp` (Apache HttpClient 5). Fica configurável em `assistente.anthropic.timeout`, com padrão `120s`; os
    testes usam 1 s;
  - **2 retentativas** (`DEFAULT_MAX_RETRIES`):
    - `x-should-retry: true` sempre tenta de novo, e `false` nunca;
    - sem esse cabeçalho, tentam de novo os status 408, 409, 429 e ≥ 500, a conexão recusada e o timeout;
    - a espera é a de `retry-after-ms`/`retry-after` quando passa de 0, até 4.294.967 s (o SDK desta versão não tem o
      teto de 60 s);
    - sem esses cabeçalhos, a espera é `min(0,5 × 2^n, 8) × (1 − 0,25 × aleatório)`.

    A espera passa por uma interface injetável (`Espera`), e os testes não dormem;
  - erro final (4xx sem retentativa, ou as retentativas esgotadas) lança `ErroDaAnthropic(status, tipo)`. No log vão só
    o tipo e o status: nem o corpo do pedido, nem a chave, nem o corpo da resposta (D14).
- **D3. O laço** (`agentes/LacoDoAgente`, `_conversar`, `agentes.py:471-536`). Parâmetros:
  - `model` do agente;
  - `max_tokens` 4000;
  - `system` da D10;
  - `cache_control {"type": "ephemeral"}` no topo;
  - `tools` só se a lista da D4 não for vazia;
  - `output_config {"effort": "low"}`, menos para os modelos que começam por `claude-haiku-` ou `claude-sonnet-4-5`
    (`MODELOS_SEM_EFFORT`).

  Regras do laço:
  - **No máximo 5 chamadas por resposta** (`for _ in range(5)`, `:489`).
  - Cada chamada que volta grava uma linha em `uso` com o tipo `resposta` (D9) e o INFO `Claude (<modelo>):
    entrada=.. cache_lido=.. cache_gravado=.. saída=..` (`:494-501`).
  - `tool_use`: para cada bloco `tool_use`, na ordem, monta um `tool_result`. Depois manda de volta
    `{"role": "assistant", "content": <blocos crus da resposta>}` e `{"role": "user", "content": [resultados]}`.
  - `pause_turn`: ecoa só o assistant (`:527-529`).
  - Outro `stop_reason`: para.
  - O texto final é a junção dos blocos `text` da **última** resposta, com `strip()`. Vazio lança
    `Claude não devolveu texto (stop_reason=<x>)` (`:533-535`), o que vale também para a quinta resposta ainda em
    `tool_use`.
  - Os blocos da resposta voltam crus (`JsonNode`), sem passar por classe Java, para `server_tool_use` e
    `web_search_tool_result` irem idênticos.
- **D4. Ferramentas e garantia 6** (`agentes/RegistroDeFerramentas`, `agentes.py:299-339`).
  - Registro por perfil, na ordem fixa do Python, que é a ordem em que as ferramentas vão ao modelo:
    1. `web_search`;
    2. `lembretes` (só no PESSOAL);
    3. `historico`;
    4. `central` (só no PESSOAL, pelo encaixe da D13).
  - Executores:
    - `criar_lembrete`, `listar_lembretes` e `cancelar_lembrete`, só no PESSOAL;
    - `buscar_historico`;
    - os da Central (D13).
  - Oferecidas ao modelo = nomes válidos de `agente.ferramentas_json` ∩ registro do perfil ∩ o que a conversa permite
    (as `central_*` só onde `conversaPermitida`, D13).
    - `ferramentas_json` ilegível gera o ERROR `ferramentas_json inválido no agente <id>` e nenhuma ferramenta.
    - Um valor que não é lista também dá nenhuma ferramenta.
  - **Só executa o que foi oferecido e tem executor** (`habilitadas`, `:482`). Qualquer outro nome pedido pelo modelo
    vira um `tool_result` `is_error: true` com `Erro: a ferramenta <nome> não está habilitada neste agente.` (`:508-512`)
    e não executa nada. Isso vale para nome inventado, `web_search` pedido como ferramenta de cliente, ferramenta do
    outro perfil e ferramenta não habilitada no agente.
  - `web_search` vai como `{"type": "web_search_20250305" | "web_search_20260209", "name": "web_search", "max_uses": 3,
    "user_location": {...}}`. O primeiro tipo vale para os prefixos `MODELOS_BUSCA_BASICA` (`:182-190`).
  - O executor recebe a conversa da mensagem antes dos argumentos do modelo. Nenhum argumento escolhe conversa, jid ou
    número (garantia 3).
- **D5. Erros das ferramentas no texto do Python** (`agentes.py:514-521`).
  - Exceção no executor vira `tool_result` com `content` `Erro: <str(e)>` e `is_error: true`. Sem exceção, vai a saída
    com `is_error: false`.
  - O texto precisa ser o do Python, porque o modelo o lê e a paridade compara. `nucleo/ArgumentosDoPython` reproduz a
    chamada `f(conversa, **input)`:
    - argumento obrigatório faltando: `<f>() missing 1 required positional argument: '<arg>'`, com a forma plural do
      Python para dois ou mais;
    - argumento a mais: `<f>() got an unexpected keyword argument '<arg>'`;
    - `conversa` no input: `<f>() got multiple values for argument 'conversa'`.
  - `nucleo/PythonInt` reproduz o `int(x)` sobre valores JSON:
    - real trunca;
    - `true` vale 1;
    - texto com espaço em volta, `_` entre dígitos ou dígito Unicode decimal converte;
    - `'3.0'` dá `invalid literal for int() with base 10: '3.0'`;
    - `NaN` dá `cannot convert float NaN to integer`;
    - infinito dá `cannot convert float infinity to integer`;
    - `null`, lista e objeto dão `int() argument must be a string, a bytes-like object or a real number, not
      'NoneType'|'list'|'dict'`.
  - `nucleo/PythonStr` reproduz o `str(x)` sobre valores JSON: `None`, `True`, o `repr` de lista e dict do Python e
    real pelo `ReprDeFloat` da spec 06.
  - A tabela cobre os casos dos testes portados e os da paridade. Um caso sem par explícito usa a mensagem mais
    próxima do Python e entra nas pendências.
- **D6. Ferramentas de lembrete** (`agentes.py:57-80`), presas ao `conversa_id` (garantia 3).
  - `criar_lembrete(quando, texto)`:
    - `quando` passa por um `strptime` com `%Y-%m-%dT%H:%M` (`nucleo/Strptime`), com as regras do `_strptime` do
      Python: campos de 1 ou 2 dígitos, dígitos Unicode do `\d` e as mensagens `time data '<x>' does not match format
      '%Y-%m-%dT%H:%M'` e `unconverted data remains: <resto>`;
    - momento até `agora()` do `Clock` dá `Esse horário já passou.`;
    - grava com `disparar_em` em `isoformat(timespec="seconds")` e devolve `Lembrete <id> criado para dd/MM/yyyy
      HH:mm.`.
  - `listar_lembretes()`: `Nenhum lembrete pendente.` ou uma linha `<id>: dd/MM/yyyy HH:mm - <texto>` por lembrete
    pendente, em ordem de `disparar_em`.
  - `cancelar_lembrete(id)`: `int(id)` pela D5. Lembrete de outra conversa ou já disparado dá `Não existe lembrete
    pendente com id <id>.`; senão devolve `Lembrete <id> cancelado.`. O `<id>` da mensagem é o valor que o modelo
    mandou, pelo `str` do Python.
- **D7. Busca no histórico** (`agentes.py:229-296`, `db.py:535-549`).
  - `termos`: `str(termos).split()`, com o espaço Unicode do Python (`PythonTexto`), até 10 termos. Sem termos dá
    `Informe ao menos uma palavra-chave em termos.`.
  - `limite`: `int(limite)`, preso entre 1 e 10, com padrão 5.
  - Só busca antes da janela atual (`antes_de` = primeiro id da janela, ou 2^63-1 sem janela) e depois do último
    `LIMPAR`.
  - Cada termo vira `%<termo sem acento, com \ % _ escapados>%` com `ESCAPE '\'`.
  - Cada resultado:
    - passa por `para_exibicao` (spec 06) com `foi_migrada`;
    - `quem` vale `assistente`, o autor limpo (em grupo) ou `usuário`;
    - a data sai em `dd/MM/yyyy HH:mm`, ou `sem data`;
    - o texto vai com `strip()`, cortado em 500 caracteres, com `rstrip()` e `…`, e recuado.
  - Mensagens fixas: `Nenhuma mensagem antiga desta conversa tem todos estes termos: <termos>.` e o cabeçalho `<n>
    mensagem(ns) antiga(s), da mais recente para a mais antiga:`.
  - **`sem_acento` é uma função SQLite** registrada em toda conexão do pool, como o `create_function` de `db.py:76`:
    NFKD, sem os caracteres de classe combinatória diferente de 0 e `casefold()`. O JDK não tem `casefold` (ß vira
    `ss`, ﬁ vira `fi`) nem a classe combinatória, então entra o **ICU4J** (dependência nova:
    `UCharacter.foldCase(..., FOLD_CASE_DEFAULT)` e `UCharacter.getCombiningClass`). Valor que não é texto devolve
    `NULL`. Diferença de versão Unicode (ICU 16 contra o 15.1 do Python 3.13) é divergência aceita, como a D4 da
    spec 06.
- **D8. Memória automática** (`agentes.py:539-741`). Fatos e resumo **são gerados pelo LLM** no Python
  (`claude-haiku-4-5`, `MODELO_MEMORIA`) e entram aqui. O perfil não é gerado: só se escreve à mão (spec 06).
  - **Quando**: depois de a resposta chegar ao WhatsApp e o par ser gravado (`:1104-1113`):
    - `separar_para_extracao(id, 10, 20)` decide a extração, marcando `extraido_ate_id` na mesma transação;
    - `tamanho_da_janela > 60` e a conversa fora do conjunto `resumindo` decidem o resumo.
  - **Onde roda**: `agentes/TarefasDepoisDaMensagem`, numa thread virtual, **fora do lock** e depois de soltá-lo, como as
    `BackgroundTasks` do FastAPI. Extração e resumo da mesma mensagem rodam em sequência; mensagens diferentes rodam em
    paralelo. Os testes esperam pelo `aguardar()` da peça.
  - **Extração** (`extrair_fatos`):
    - `max_tokens` 500, sem `system`, sem ferramentas e sem `output_config`;
    - o `PROMPT_EXTRACAO` é literal, com `hoje` em `dd/MM/yyyy`, perfil (`(vazio)`), fatos (`(nenhum)`) e o trecho de
      `trecho_da_conversa`;
    - grava `uso` com o tipo `extracao` e o `agente_id` de `agente_da_conversa`;
    - descarta se a conversa sumiu, se `criada_em` mudou ou se a última mensagem do bloco não continua igual
      (`mensagem_continua`), com o INFO de `:620`;
    - relê os fatos, aceita cada linha com `strip().lstrip("-•*").strip()`, recusa `NADA` (pelo `upper()` do Python) e
      as repetidas (pelo `lower()` do Python) e grava com `origem 'auto'`;
    - logs de `:632` e `:634` (limite sugerido de 100);
    - qualquer exceção só gera `Falha ao extrair fatos da conversa`.
  - **Resumo** (`resumir_historico`):
    - um por conversa por vez (`resumindo`, um conjunto concorrente);
    - `corte_da_janela` com `JANELA_MAX` 60 e `JANELA_MIN` 30, recuando até um `user`;
    - `max_tokens` 1500 e o `PROMPT_RESUMO` literal;
    - grava `uso` com o tipo `resumo`;
    - resumo vazio dá o WARNING de `:719`;
    - numa transação, relê `CAMPOS_DO_RESUMO` e `mensagem_continua`. Se nada mudou, `gravar_resumo` e
      `janela_desde_id` = último id que sai; senão, o INFO de descarte `:734`;
    - exceção só gera `Falha ao resumir o histórico da conversa`.
- **D9. Custos e `uso`** (`custos/TabelaDePrecos`, `custos/RegistroDeUso`, `custos.py:1-93`).
  - `PRECOS` literal, com as 14 linhas e os valores de `custos.py:21-36`, e `PRECO_BUSCA_WEB = 10/1000`.
  - Prefixo mais longo primeiro. Casa o nome igual ou `prefixo-`, então `claude-haiku-4-5-20251001` casa e
    `claude-opus-50` não casa com `claude-opus-5`.
  - Modelo desconhecido usa o máximo de cada coluna (10; 12,5; 1,0; 50). O WARNING `Modelo '<m>' sem preço na tabela:
    custo calculado pelo preço mais caro` sai uma vez por modelo, com o `repr` de `str` do Python.
  - `contagens`: cada campo de `usage` (e `server_tool_use.web_search_requests`) vale se for inteiro JSON > 0. Bool,
    real, texto, `null` ou ausente valem 0.
  - `custo_usd` na **mesma ordem de operações** do Python em `double`: `(e×p.entrada + cg×p.cache_gravado + cl×p.cache_lido
    + s×p.saida) / 1_000_000 + buscas × 0,01`. O valor gravado em `uso.custo_usd` precisa ser bit a bit o do Python, e a
    paridade compara o `repr`.
  - `registrar` nunca lança. Falha (inclusive inteiro acima de 2^63-1, que no Python dá `OverflowError` no sqlite3) gera
    o ERROR `Falha ao registrar o custo da chamada (<tipo>, <modelo>)` e não grava nada.
  - `gravar_uso` grava `conversa_id`, o `jid` recebido (não relido: a conversa pode ter sido apagada), `agente_id`,
    `modelo`, `tipo`, as cinco contagens, `custo_usd` e `criado_em` do `Clock`.
  - Chamada que falhou (exceção, timeout) não grava `uso`. As voltas anteriores do laço ficam gravadas.
- **D10. Turno, system prompt e escrita do histórico** (`agentes.py:378-451`, `:824-934`, `:1018-1113`).
  - `carimbo_agora()`: `[<dia da semana>, dd/MM/yyyy HH:mm]` pelo `Clock`, com os dias em português (`DIAS_SEMANA`).
  - `montar_system_prompt`: um bloco `text` com `cache_control ephemeral`, juntando com `\n\n`, na ordem:
    1. o `system_prompt` do agente;
    2. o aviso de grupo, com a frase extra sem `responder_sempre`, ou o aviso individual com `de_quem`;
    3. o aviso dos marcadores;
    4. `# Perfil <de> (escrito à mão)`, se `ler_perfil` não for vazio (sem `<!--...-->`, e só títulos conta como
       vazio);
    5. `# Fatos que você já aprendeu <sobre>`, com `- <fato>` por linha;
    6. `# Resumo da conversa anterior`, recuado por `recuar_linhas`.

    Os textos são literais do Python. Nada que muda a cada mensagem entra aqui.
  - `escapar_digitado` e `_escapar_linha` entram na `conversas/ExibicaoDeMensagem` da spec 06, ao lado de
    `desescaparDigitado`, porque são inversas (`test_conteudo_e_exibicao_sao_inversos`).
  - `quem_fala` (`(…NNNN) Nome` ou `(…????) Participante`), `prefixo_do_usuario`, `conteudo_do_usuario` e
    `conteudo_do_assistente`, com o recuo de grupo, são portados literalmente.
  - **Turno**: `db.contexto(id)` (janela de até 80, começando por `user`) mais a mensagem nova.
    - Papel fora de `user`/`assistant` na janela lança e nada é enviado. A exceção cai no tratador da spec 08 (garantia
      4), e o motivo é que o Python chama `db.contexto` fora do `try` (`:1093`).
    - Imagem vai como `[{"type": "image", "source": {"type": "base64", "media_type", "data"}}, {"type": "text",
      "text": "<prefixo> <legenda escapada ou 'Mandei esta imagem sem legenda.'>"}]`, com base64 padrão com
      preenchimento. No histórico fica só o `texto_usuario`, com o marcador `[imagem]`.
  - **Chamada**: dentro de `canal.digitando(jid)` (spec 08). Exceção de qualquer tipo dá o ERROR `Falha ao chamar a API
    da Anthropic`, envia `Deu problema para gerar a resposta. Tenta de novo daqui a pouco.` (`:1099`) e não grava nada.
  - **Gravação**: só se o envio da resposta deu `ok`, numa transação: `user` com `autor_jid`/`autor_nome` e depois
    `assistant` com `conteudo_do_assistente`. `gravar_mensagem` usa o `jid` relido da conversa (`_JID_DA_CONVERSA`).
- **D11. Serviço** (`servicos/EncaminhamentoHttp`, implementa o `EncaminhamentoAoServico` da spec 08,
  `roteamento.py:122-179`).
  - `encaminhar`: serviço inexistente ou inativo dá o WARNING de `:126` e nada mais. Senão, `postar` vai para
    `TarefasDepoisDaMensagem` (fora do lock), com o `CanalDaMensagem` do contexto.
  - `postar`, num `try` que só loga `Serviço '<nome>' falhou para <jid>: <tipo>`, com o tipo pelo
    `NomesDeExcecaoHttpx` da spec 05, sem traceback (os cabeçalhos podem ter segredo):
    1. grava a mensagem `user` com `conteudo_do_usuario`;
    2. lê `headers_json`;
    3. confere a URL pela `RedeSegura` da spec 05 (`conferirUrl` e `conferirPedido`, com `permite_rede_interna`).
       Recusa dá `Serviço '<nome>' recusado para <jid>: <motivo>`, com o código do motivo (`rede_interna`,
       `host_nao_resolve`, `url_invalida`), e para sem pedido;
    4. `POST` de `entrada.paraServico()` com os cabeçalhos do serviço, sem redirecionamento, sem retry e com prazo
       total de 10 s (`TIMEOUT_SERVICO`, o mesmo `PrazoTotal` do teste de serviço);
    5. status fora de 2xx é falha.
  - **Resposta**: corpo que não é JSON (o `json.loads`, com `NaN`) para em silêncio. Sem `reply` em texto com algo
    além de espaço, também para.
  - **Envio**: sob o lock da conversa (garantia 9), pelo `CanalDaMensagem`.
    - Com `ok`, grava o `assistant` com `conteudo_do_assistente`.
    - Exceção no envio gera `Falha ao repassar a resposta do serviço '<nome>'`.
    - A chamada direta sem canal busca o número da conversa. Número inexistente gera o WARNING de `:169`.
  - Nem a URL, nem os cabeçalhos, nem o corpo vão para o log.
  - O limite diário não se aplica (spec 08), e nenhum `uso` é gravado.
- **D12. Transcrição de áudio: o mesmo faster-whisper, num serviço lateral** (recomendação; pendência aberta pela
  spec 08).
  - O Python usa `faster-whisper==1.2.1` (CTranslate2 4.8.2) dentro do processo:
    - modelo `WHISPER_MODELO` (padrão `large-v3-turbo`), `WHISPER_DEVICE` (`cpu`) e `WHISPER_COMPUTE` (`int8`);
    - carga no primeiro áudio;
    - `language="pt"` e `vad_filter=True`;
    - segmentos com `strip()`, juntados por espaço (`whatsapp.py:134-158`).
  - Alternativas descartadas:
    - **whisper.cpp por JNI**: outro motor, com transcrições diferentes, biblioteca nativa no Windows e no Linux e risco
      de derrubar a JVM;
    - **API externa** (OpenAI e afins): produto novo, custo, e o áudio do dono sairia da VPS;
    - **processo por áudio**: recarregaria um modelo de ~1,6 GB a cada mensagem.
  - Decisão: **`transcritor/`**, um serviço HTTP mínimo em Python, neste repo, que roda exatamente o código e as versões
    do Python:
    - `POST /transcrever` com o corpo `application/octet-stream` devolve `{"texto": "..."}`;
    - `GET /saude`;
    - as mesmas variáveis `WHISPER_*`;
    - modelo carregado uma vez, sob lock, no primeiro pedido;
    - transcrição numa thread, como o `asyncio.to_thread`.
  - O Java chama por `webhook/TranscritorHttp`, que implementa o `Transcritor` da spec 08:
    - URL em `assistente.transcritor.url` (`TRANSCRITOR_URL`);
    - sem redirecionamento e sem retry;
    - prazo total de 180 s. O Python não tem prazo, mas um áudio de 120 s leva bem menos que isso no CPU. É desvio
      consciente: sem prazo, o lock da conversa ficaria preso para sempre;
    - qualquer falha (sem URL, recusa, timeout, status fora de 2xx, JSON sem `texto` em texto) lança e cai no caminho
      da spec 08: ERROR `Falha ao baixar ou transcrever o áudio` e a resposta `Não consegui entender o áudio...`.
  - O serviço só escuta na rede interna do compose, sem segredo próprio. A subida dele na VPS fica para a spec 18.
- **D13. Encaixe da Central** (spec 11). `agentes/CentralDoCerebro` é uma interface com quatro pontos:
  - `ferramentas()`, para o registro `central`;
  - `executores()`;
  - `conversaPermitida(conversa)`;
  - `iniciarTurno(mensagemId)`/`encerrarTurno(turno)`, em volta do laço (`conversar`, `:457-468`).

  A implementação padrão desta entrega não tem ferramentas nem executores, nunca permite e não faz nada no turno.
  Assim, um agente com `central` habilitada não recebe nenhuma `central_*`, e um `tool_use` `central_*` cai no erro da
  D4. No ATENDIMENTO o bean da Central nem existe, como o `central = None` do Python. A spec 11 só troca o bean. Os
  agentes da paridade não habilitam `central`.
- **D14. Segredos** (garantia 5).
  - A `ANTHROPIC_API_KEY` só aparece no cabeçalho `x-api-key` dos pedidos à Anthropic.
  - O system prompt e as mensagens só levam `system_prompt`, perfil, fatos, resumo e histórico. Nenhum segredo do
    ambiente entra.
  - Os logs desta spec nunca levam chave, cabeçalho de serviço, URL de serviço, corpo de pedido à Anthropic nem corpo
    de resposta. O ERROR da Anthropic leva só o tipo e o status, o que é desvio consciente: o `log.exception` do Python
    imprime a mensagem do SDK com o corpo do erro.
  - O texto das mensagens não vai para o log, como na spec 08.
- **D15. Trava: nada sai para a Anthropic, a Evolution ou um serviço reais.** Regra do dono, sem exceção.
  - No profile `test`:
    - `assistente.anthropic.url` e `assistente.transcritor.url` apontam para o loopback;
    - o `SemRedeTest` cobre as duas;
    - o `ClienteAnthropic` e o `TranscritorHttp` recusam subir com URL fora de `127.0.0.1`/`localhost`.
  - Nos testes, a `AnthropicFalsa` (servidor HTTP no próprio processo, porta efêmera):
    - registra cada pedido (cabeçalhos e corpo);
    - responde por um **roteiro** determinístico: uma fila por modelo, com respostas `text`, `tool_use` (ids fixos),
      `pause_turn`, `usage` configurável, status de erro, `x-should-retry`, `retry-after` e silêncio;
    - sem roteiro, responde `resposta do agente` (e `NADA` para o Haiku), como o `ClaudeFalso` do `conftest.py:141-170`.
  - Serviços de teste: um servidor falso no loopback com `permite_rede_interna=1`.
  - A paridade recusa rodar se `ANTHROPIC_BASE_URL`, `EVOLUTION_URL` ou `TRANSCRITOR_URL` não forem as portas dela, e
    não lê `.env`.
- **D16. Herdado.**
  - `Clock` para `agora()`, `hoje()`, o carimbo e `criado_em`.
  - `Monotonico` (spec 07) só onde houver prazo em memória.
  - Nenhuma tabela nova (garantia 2).
  - Toda consulta nova filtra por `conversa_id` (garantia 3): janela, contexto, busca, extração, lembretes e uso.
  - Webhook sempre 200 (garantia 4, spec 08).
  - Envio sob o lock, com registro antes de soltar (garantia 9, spec 08).
  - Logs com `getSimpleName()` onde o Python põe `type(e).__name__`, ou com o nome do httpx quando houver par.

## Escopo

- **Cliente Anthropic** (D2), com retentativas, timeout por etapa e a trava da D15.
- **`CerebroDoAgente` real** (`agentes/RespostaComLlm`): o turno, a chamada, o envio e a gravação da D10, mais o laço
  da D3.
- **Ferramentas** (D4 a D7): registro, `web_search`, lembretes, busca no histórico e a função SQLite `sem_acento`.
- **Memória automática** (D8): extração de fatos e resumo, em `TarefasDepoisDaMensagem`.
- **Custos** (D9): tabela, contagens, custo e gravação de `uso` nos três tipos (`resposta`, `extracao`, `resumo`).
- **Serviço** (D11) e **transcrição** (D12), com o `transcritor/` e o teste dele.
- **Encaixe da Central** (D13), só a interface e o padrão vazio.
- **`AnthropicFalsa`**, servidor de serviço falso e transcritor falso, para os testes e para a paridade.
- **`scripts/paridade/paridade_cerebro.py`** (portas 18800-18899) e a seção da fatia em **`docs/poc-medicao.md`**.
- **`docs/pendencias.md`**: fecha a pendência do motor de transcrição (spec 08) e abre a da subida do `transcritor/`
  na VPS (spec 18).

## Fora do escopo

- Ferramentas `central_*`, turno da Central, lembretes e revisões da Central (spec 11). Aqui só o encaixe (D13).
- A IA do ATENDIMENTO (`ia_respondendo`, sugestões, assistente técnica: specs 12, 15 e 17) e o "módulo" da garantia 6
  no ATENDIMENTO.
- Comandos, limite diário, recusas de imagem e áudio, disparo de lembretes e canal: spec 08, já feitos.
- `modelos_disponiveis` (spec 05, já feito). O retry do `/v1/models` continua na pendência (b) da spec 05.
- Perfil gerado por LLM (não existe no Python).
- Streaming, prompt caching além dos dois `cache_control` do Python, troca de modelo da memória, SDK Java da Anthropic.
- Subida do `transcritor/` na VPS e o volume do modelo (spec 18).
- Mudança de schema, no repo Python ou em rota do painel. Nenhuma rota HTTP nova no Java.

## Arquivos e interfaces

- **`agentes/`**:
  - `ClienteAnthropic`, com `ErroDaAnthropic` e `Espera` (interface);
  - `LacoDoAgente`;
  - `RespostaComLlm` (implementa `CerebroDoAgente`);
  - `RegistroDeFerramentas`, `FerramentasDeLembrete` e `BuscaNoHistorico`;
  - `SystemPromptDoAgente`, com `carimboAgora`, `deQuem` e `lerPerfil`;
  - `EscritaDoHistorico`, com `quemFala`, `conteudoDoUsuario` e `conteudoDoAssistente`;
  - `ExtracaoDeFatos`, `ResumoDoHistorico`, `TarefasDepoisDaMensagem` (com `aguardar()` para os testes) e
    `CentralDoCerebro` (interface, com o padrão vazio).
- **`conversas/`**:
  - `ExibicaoDeMensagem` ganha `escaparDigitado`;
  - `RepositorioDeConversas` ganha `gravarMensagem`, `janela`, `contexto`, `tamanhoDaJanela`, `mensagemContinua`,
    `buscarMensagens` e `separarParaExtracao`;
  - os lembretes ganham `criar`, `pendentes` e `cancelar` (por `conversa_id`).
- **`custos/`**: `TabelaDePrecos`, `ContagensDeUso` e `RegistroDeUso` (`registrar` nunca lança).
- **`servicos/`**: `EncaminhamentoHttp`, que implementa o `EncaminhamentoAoServico` da spec 08.
- **`webhook/`**: `TranscritorHttp`, que implementa o `Transcritor` da spec 08.
- **`nucleo/`**:
  - `SemAcento`, registrada como função SQLite em toda conexão;
  - `ArgumentosDoPython`, `PythonInt`, `PythonStr` e `Strptime` (D5 e D6).
- **`transcritor/`** (Python, fora do Maven): `servidor.py`, `requirements.txt` (com `faster-whisper==1.2.1`, as
  versões do repo Python) e `test_servidor.py`, com um `WhisperModel` falso e sem baixar modelo. A suíte `tudo` roda
  esse teste.
- **`pom.xml`**: ICU4J (D7).
- **Propriedades**:
  - `assistente.anthropic.timeout=120s`;
  - `assistente.transcritor.url=${TRANSCRITOR_URL:}`;
  - `assistente.transcritor.timeout=180s`.

  No `application-test.yml`, a URL do transcritor vai no loopback e o timeout da Anthropic em `1s`.
- **Tabelas**, sem migração:
  - `mensagem`;
  - `conversa` (`extraido_ate_id`, `janela_desde_id`, `resumo*`, `contexto_desde_id`);
  - `fato`, `perfil`, `lembrete`, `uso`, `agente` e `servico`;
  - `numero`, `meta` e `historico_migrado` (pelo `foi_migrada`).
- **Testes**: `ca10_N_...`, com `// port: <arquivo>::<teste>` nos portados.

## Critérios de aceite

- **CA10.1 Trava** (D15). Com a suíte inteira e a paridade rodadas:
  - nenhum pedido sai do loopback;
  - o `SemRedeTest` cobre `anthropic.url` e `transcritor.url`;
  - o profile `test` recusa subir com `assistente.anthropic.url=https://api.anthropic.com` ou com transcritor fora do
    loopback;
  - todo `/v1/messages` da suíte aparece no registro da `AnthropicFalsa`;
  - `paridade_cerebro.py` termina com erro, antes de subir qualquer lado, se uma das URLs não for a do script.
- **CA10.2 Pedido à Anthropic** (D2, D3, `agentes.py:471-490`). Uma mensagem de texto para um agente com as três
  ferramentas leva a falsa a receber um `POST /v1/messages` com:
  - `x-api-key` igual à chave sintética e `anthropic-version: 2023-06-01`;
  - `model` do agente e `max_tokens: 4000`;
  - `cache_control: {"type": "ephemeral"}` no topo e `system` com um bloco `cache_control`;
  - `output_config: {"effort": "low"}`, ausente para `claude-haiku-4-5` e `claude-sonnet-4-5-20250929`;
  - `tools` nesta ordem: `web_search`, `criar_lembrete`, `listar_lembretes`, `cancelar_lembrete`, `buscar_historico`.
    Agente sem ferramentas não manda `tools` (`test_agente_sem_ferramentas_nao_manda_tools`);
  - `messages` com a janela da conversa e a mensagem nova carimbada por último.

  O `web_search` é `web_search_20250305` para `claude-haiku-4-5` e `claude-opus-4-5`, e `web_search_20260209` para
  `claude-sonnet-5`.
- **CA10.3 Laço: limite de iterações** (`agentes.py:489`, `:533-535`). Com o roteiro de 10 `tool_use`
  `listar_lembretes` seguidos, ocorrem estas coisas:
  - a falsa recebe **exatamente 5** pedidos;
  - `uso` ganha 5 linhas `resposta`;
  - o ERROR `Falha ao chamar a API da Anthropic` sai;
  - a resposta enviada é `Deu problema para gerar a resposta. Tenta de novo daqui a pouco.` (`:1099`);
  - nada é gravado em `mensagem` (`test_ferramenta_em_loop_infinito`).

  Com 4 `tool_use` e um texto, a resposta é o texto e há 5 pedidos.
- **CA10.4 Laço: `tool_use` e `pause_turn`.**
  - Depois de um `tool_use`, o segundo pedido traz o `assistant` com os blocos crus da primeira resposta (inclusive um
    bloco de tipo desconhecido e campos extras, byte a byte no JSON) e o `user` com um `tool_result` por bloco, na
    ordem, com o `tool_use_id` certo.
  - Dois `tool_use` na mesma resposta dão dois resultados.
  - `pause_turn` reenvia só o `assistant`, e a resposta final é o texto da última (`test_pause_turn_continua`).
  - Blocos `text` múltiplos são juntados e passam por `strip()`.
  - Texto vazio ou só espaços dá a resposta de erro de CA10.3 (`test_claude_resposta_vazia`).
- **CA10.5 Ferramenta desabilitada pedida pelo modelo** (garantia 6, `agentes.py:507-512`).
  - Um `tool_use` para `apagar_tudo`, para `buscar_historico` num agente só com `lembretes`, para `criar_lembrete` no
    ATENDIMENTO, para `web_search` como ferramenta de cliente ou para `central_lancar` (D13) volta como `tool_result`
    `is_error: true` com `Erro: a ferramenta <nome> não está habilitada neste agente.`.
  - Nenhum executor roda (nenhuma linha em `lembrete`, nenhuma consulta de busca), e o laço segue até o texto final,
    que é enviado (`test_ferramenta_desconhecida`).
  - `ferramentas_json` corrompido dá o ERROR de `agentes.py:322`, nenhuma `tools` e a resposta normal
    (`test_ferramentas_json_corrompido`).
- **CA10.6 Ferramentas de lembrete** (D6), sempre na conversa da mensagem:
  - `criar_lembrete` com um `quando` futuro grava na conversa e devolve `Lembrete <id> criado para dd/MM/yyyy HH:mm.`;
  - `quando` igual a `ontem` dá `Erro: time data 'ontem' does not match format '%Y-%m-%dT%H:%M'`;
  - uma data passada dá `Erro: Esse horário já passou.`;
  - sem `quando`, dá `Erro: criar_lembrete() missing 1 required positional argument: 'quando'`;
  - com `jid` extra, dá `Erro: criar_lembrete() got an unexpected keyword argument 'jid'`, e nada é gravado em outra
    conversa (`test_ferramenta_criar_lembrete_invalido_vira_erro`);
  - `listar_lembretes` de B não mostra os de A (`test_ferramenta_listar_lembretes_nao_vaza`);
  - `cancelar_lembrete` com o id de um lembrete de A, pedido em B, dá `Erro: Não existe lembrete pendente com id <id>.`
    e o lembrete continua (`test_ferramenta_cancelar_lembrete_de_outro_jid`);
  - `id` igual a `"abc"`, `1.9` (cancela o 1), `true` e `null` seguem o `int()` da D5.
- **CA10.7 Busca no histórico** (D7), com os casos de `test_qa_historico.py:401-560`:
  - acha sem acento e sem caixa (`sao paulo`, `SÃO PAULO`, `São` em NFD, `strasse` acha `Straße`);
  - exige todos os termos;
  - `%`, `_`, `\`, `'`, o `％` de largura total e `'; DROP TABLE mensagem; --` são literais;
  - unicode (hebraico, árabe, emoji, japonês) funciona;
  - `abc\x00zzz` não acha tudo;
  - fica isolada por conversa;
  - ignora o que veio antes do `LIMPAR` e o que está na janela;
  - `limite` 0, -5, 50, `"4"` e `true` dão 1, 1, 10, 4 e 1;
  - `"abc"`, `null`, `Infinity`, `NaN`, `[]` e `{}` viram `tool_result` de erro com a mensagem do `int()`;
  - termos vazios dão `Erro: Informe ao menos uma palavra-chave em termos.`;
  - os resultados vêm recuados, sem linha na margem que comece por `- ` ou `[`;
  - um texto de 100 mil caracteres é cortado em 500 com `…`;
  - mensagem sem `criado_em` sai como `sem data`;
  - pelo modelo, `{"termos": "segredo", "jid": <outro>}` dá erro e não vaza (`test_ferramenta_via_claude_nao_aceita_jid_de_outro`).
- **CA10.8 Erro e timeout da Anthropic** (D2, `agentes.py:1097-1100`). Para cada caso, o webhook responde `200 {"ok":
  true}` e o lock é solto (a próxima mensagem da conversa é tratada):

  | Caso | Pedidos | Espera |
  |---|---|---|
  | 400 `invalid_request_error` | 1 | — |
  | 401 | 1 | — |
  | 429 com `retry-after: 2` | 3 | `Espera` recebe 2 s duas vezes |
  | 500 e 529 | 3 | 0,5 e 1 s (com o jitter da D2) |
  | 500 com `x-should-retry: false` | 1 | — |
  | 400 com `x-should-retry: true` | 3 | — |
  | silêncio além do timeout (1 s nos testes) | 3 | — |
  | conexão recusada | 3 | — |

  Em todos os casos, o resultado final é o mesmo:
  - ERROR `Falha ao chamar a API da Anthropic`, com o tipo e o status, sem o corpo;
  - resposta `Deu problema para gerar a resposta. Tenta de novo daqui a pouco.`;
  - nada em `mensagem`;
  - nenhuma linha nova em `uso` para a chamada que falhou;
  - `digitando` encerrado (`test_digitando_cancelado_no_webhook_quando_claude_falha`).

  O 500 seguido de 200 responde normalmente, com uma linha em `uso`. Um erro na 3ª volta do laço deixa as 2 linhas das
  voltas anteriores e os efeitos das ferramentas já executadas.
- **CA10.9 Turno, carimbo e gravação** (D10).
  - Com o `Clock` em 2026-10-02 10:00 (sexta), a mensagem vai como `[sexta-feira, 02/10/2026 10:00] oi`.
  - Em grupo, a mensagem vai como `[...] (…1234) Nome: texto`, com o corpo recuado.
  - Depois do envio `ok`, `mensagem` ganha `user` e depois `assistant`, nessa ordem, numa transação, com
    `autor_jid`/`autor_nome`. Em grupo, a resposta é gravada recuada com `"  "`.
  - Envio falho não grava nada (`test_envio_falhou_nao_grava`).
  - Doze mensagens seguidas mantêm o histórico alternado, começando por `user`, com no máximo 81 itens
    (`test_historico_alterna_e_comeca_por_user`).
  - Uma janela com papel `atendente` não chama a Anthropic e não envia nada.
  - Os casos de escape de `tests/mensagens/test_volta8_qa2.py` e `test_volta8_qa3.py` passam, com
    `escaparDigitado` ∘ `desescaparDigitado` = identidade no fuzz de `test_volta8_qa4.py`:
    - marcador digitado chega escapado ao Claude;
    - colchete parecido ou letra de outro alfabeto chegam escapados;
    - um carimbo válido digitado não leva barra;
    - legenda e transcrição usam `primeira=false`.
- **CA10.10 Imagem.** Imagem jpeg aceita pela spec 08 chega como bloco `image` base64 igual aos bytes da Evolution
  falsa, seguido do texto com a legenda escapada ou `Mandei esta imagem sem legenda.`. No histórico fica
  `[carimbo] [imagem] <legenda>`, sem os bytes (`test_imagem_sem_legenda_grava_so_marcador`,
  `test_turno_com_imagem_*`).
- **CA10.11 System prompt** (`agentes.py:403-451`).
  - Bate com o texto do Python (golden) nos casos individual com e sem apelido, grupo com e sem `responder_sempre`, com
    perfil, fatos e resumo.
  - O perfil só com títulos e comentários não entra (`test_perfil_so_com_titulos_e_comentarios_nao_entra`).
  - Os fatos e o perfil são só da conversa (`test_chamada_usa_system_modelo_tools_e_memoria_do_jid`).
  - O resumo vai recuado, sem linha começando por `[`.
  - Duas mensagens seguidas dão o mesmo `system` (`test_system_estavel_entre_mensagens`).
- **CA10.12 Custo gravado** (D9).
  - Cada volta do laço grava uma linha `uso` com estes campos:
    - `tipo='resposta'`;
    - `conversa_id`, `jid` e `agente_id`;
    - o `modelo`;
    - as cinco contagens da `usage` da falsa;
    - `custo_usd` e `criado_em` do `Clock`.

    Isso vale também quando o Claude não devolve texto (`test_cada_volta_do_laco_grava_uma_linha`,
    `test_custo_gravado_quando_claude_nao_devolve_texto`).
  - Para `claude-sonnet-5` com 1.000 de entrada, 2.000 de cache lido, 3.000 de cache gravado, 500 de saída e 2 buscas,
    `custo_usd` é exatamente o `float` do Python, conferido pelo `repr` no teste e na paridade.
  - Prefixo mais longo vence (`claude-opus-5-5-20260101` usa 4/5/0,20/20).
  - Modelo desconhecido usa o máximo, com o WARNING uma vez só.
  - `usage` com `null`, bool, real, texto, negativo ou campo ausente conta 0.
  - Falha ao gravar (tabela trancada, inteiro gigante) dá o ERROR de `custos.py:92`, e a resposta segue.
  - Conversa não autorizada não gera custo.
  - Dez mensagens simultâneas de conversas diferentes gravam um `uso` cada (`test_mensagens_simultaneas_gravam_um_uso_cada`).
  - O `/api/custos` da spec 06 soma os três tipos.
- **CA10.13 Extração de fatos** (D8).
  - Na 5ª troca (10 mensagens), a falsa recebe um pedido `claude-haiku-4-5` com `max_tokens 500` e o `PROMPT_EXTRACAO`
    exato.
  - A resposta `- Mora em Recife\nNADA\n\n• Tem um gato` grava os dois fatos com `origem 'auto'`, e o 10º par dispara
    a 2ª (`test_extracao_a_cada_10_mensagens`).
  - Linhas repetidas ou já conhecidas, sem diferenciar caixa, não duplicam.
  - Falha na extração não derruba nada.
  - Comandos não contam.
  - A extração de A não grava em B.
  - Conversa apagada, ou recriada com o mesmo jid, durante a extração descarta os fatos (`test_qa_volta1.py`).
  - A extração roda fora do lock: a próxima mensagem da conversa é respondida enquanto a falsa segura o Haiku.
  - Grava um `uso` `extracao` com o `agente_id`.
- **CA10.14 Resumo** (D8).
  - Passando de 60 mensagens na janela, a falsa recebe o `PROMPT_RESUMO` exato com o trecho que sai (até ficar ~30,
    começando por `user`).
  - O resumo é gravado com `resumo_versao + 1`, e `janela_desde_id` avança.
  - Grava um `uso` `resumo`.
  - Falha ou resumo vazio não avança a janela.
  - O resumo é descartado (INFO de `:734`) quando, durante a chamada, acontece um destes: `LIMPAR`, `PUT`/`DELETE`
    `/resumo` pelo painel, conversa apagada ou recriada, ou mensagem trocada.
  - Uma mensagem nova durante o resumo fica na janela.
  - Um resumo por conversa por vez, e duas conversas resumem juntas.
  - Dois webhooks simultâneos disparam um resumo só.
  - Funciona em grupo.

  Casos de `test_qa_historico.py` e `test_qa_volta1.py`.
- **CA10.15 Serviço** (D11), com o servidor falso:
  - o corpo é o de `whatsapp.py:117-127`, com os cabeçalhos do serviço;
  - um `reply` `recebido ✅` é enviado sob o lock, e `mensagem` ganha `user` e `assistant`;
  - nenhuma chamada à Anthropic (`test_posta_payload_normalizado_com_headers`);
  - sem `reply`, com `reply` não texto, vazio ou só espaços, ou corpo que não é JSON: nada é enviado, e só o `user` é
    gravado;
  - 500, 302 (não seguido), conexão recusada e servidor que trava (prazo total de 10 s) dão o WARNING com o nome do
    httpx, e nada é enviado;
  - envio que falha não grava o `assistant`;
  - `headers_json` corrompido dá falha, sem quebrar nada;
  - serviço inativo ou inexistente dá o WARNING de `roteamento.py:126`;
  - comando não é interpretado;
  - em grupo, a menção é filtrada e o texto vai recuado;
  - áudio transcrito e imagem (sem baixar) são encaminhados;
  - URL da rede interna sem `permite_rede_interna` dá o WARNING `recusado ... rede_interna`, sem pedido nenhum ao
    servidor falso;
  - `postar` direto com a conversa apagada não lança;
  - o lock da conversa não fica preso durante o POST: a próxima mensagem é tratada enquanto o serviço segura.

  `test_servico.py`, os 16.
- **CA10.16 Transcrição** (D12).
  - Com o transcritor falso no loopback, o áudio válido da spec 08 é baixado uma vez, enviado em `POST /transcrever`
    com os bytes e o texto devolvido segue ao Claude como `[carimbo] [áudio] <transcrição escapada>` (recuada em
    grupo) e ao serviço como `tipo: audio` (`test_audio_transcrito_vai_para_claude`,
    `test_servico_recebe_audio_transcrito`).
  - Os casos abaixo dão a resposta e o ERROR da spec 08:
    - transcritor fora;
    - 500;
    - JSON sem `texto`;
    - `texto` não textual;
    - prazo de 180 s estourado (nos testes, prazo configurado curto);
    - `TRANSCRITOR_URL` vazia.
  - `transcritor/test_servidor.py` prova, com um `WhisperModel` falso, quatro coisas:
    - carga única sob concorrência;
    - `language="pt"` e `vad_filter=True`;
    - segmentos com `strip()` juntados por espaço;
    - corpo vazio não derruba o servidor.
- **CA10.17 Segredo fora do prompt e do log** (D14, garantia 5). Os valores sintéticos únicos abaixo nunca aparecem em
  nenhum corpo de pedido à Anthropic falsa, em nenhum corpo enviado à Evolution falsa nem ao serviço (fora os cabeçalhos
  do próprio serviço) e em nenhuma linha do log capturado (`OutputCaptureExtension`), em todos os casos de CA10.2 a
  CA10.16, inclusive nos erros:
  - `ANTHROPIC_API_KEY`, `JWT_SECRET`, `WEBHOOK_SECRET` e `EVOLUTION_KEY`;
  - o token do webhook;
  - os valores dos cabeçalhos do serviço e a URL do serviço.

  A chave aparece só no cabeçalho `x-api-key`.
- **CA10.18 Isolamento** (garantia 3). Com a mesma pessoa em dois números e duas conversas no mesmo número, nada vaza
  entre as conversas: contexto, fatos, perfil, resumo, lembretes, busca, extração e `uso`. Prova pelo corpo dos pedidos
  à falsa, como `test_ca29_6`. Nenhuma consulta nova filtra só por `jid` (teste estático, como
  `test_nenhuma_funcao_de_db_por_conversa_recebe_jid`).
- **CA10.19 Perfis** (garantia 8).
  - No ATENDIMENTO, o registro não tem `lembretes` nem `central`, e não existe bean da Central.
  - O `RespostaComLlm` não é o destino de nenhuma conversa: o `ProcessadorDoAtendimento` continua o esqueleto.
  - No PESSOAL, um agente com `central` não recebe `central_*` (D13).
- **CA10.20 Webhook sempre 200 e concorrência** (garantias 4 e 9).
  - Nenhuma falha desta spec muda o `200 {"ok": true}`: Anthropic, ferramenta, extração, resumo, serviço, transcritor
    ou `uso`.
  - Dez conversas com a falsa segurando a resposta são atendidas em paralelo.
  - Duas mensagens da mesma conversa são respondidas em ordem, com o histórico alternado
    (`test_mesma_conversa_em_serie_historico_alternado`).
  - Todo `sendText` da resposta acontece com o lock seguro.
- **CA10.21 Contrato e herdados.**
  - Nenhuma rota nova nem mudada: os OpenAPI continuam batendo.
  - As paridades das specs 02, 03, 06, 07 e 08 continuam com 0 diferenças.
  - Na `paridade_envio.py`, a sentinela da Anthropic continua com zero pedidos.

## Testes exigidos

- **Integração** (`TesteDeIntegracao`, SQLite temporário, `RelogioDeTeste` + `MonotonicoDeTeste`), entrando pelo
  receptor do webhook e esperando o processamento e o `TarefasDepoisDaMensagem.aguardar()`. Valem para CA10.2 a CA10.20
  nos dois perfis. O ambiente usa:
  - `EvolutionFalsa`, `AnthropicFalsa` e servidor de serviço falso no loopback;
  - transcritor falso no loopback;
  - `Espera` de teste, que registra as esperas sem dormir.
- **Concorrência real** (`CountDownLatch`, `@RepeatedTest`) em CA10.12, CA10.13, CA10.14, CA10.15 e CA10.20.
- **Unitários**:
  - `TabelaDePrecos` e `custo_usd`, numa tabela com os `float` calculados pelo Python e colados como literal;
  - `ContagensDeUso`;
  - `PythonInt`, `PythonStr`, `ArgumentosDoPython` e `Strptime`, com as mensagens exatas;
  - `SemAcento` (ß, ﬁ, NFD, combinantes, `NULL`);
  - `corte_da_janela`;
  - `quemFala`, `escaparDigitado` (fuzz de ida e volta) e o `system` golden;
  - a política de retentativa do `ClienteAnthropic`.
- **CA10.1**: `SemRedeTest` e testes de subida com URL fora do loopback.
- **CA10.17** com `OutputCaptureExtension` e valores sintéticos únicos.
- **Portados de `C:\Git\Assistente\tests\`** (contagem por função `test_`, sem expandir o `parametrize`; a medição
  conta):
  - `agente/`:
    - `test_agente.py`: **20** (chamada, ferramentas, `pause_turn`, extração e system; `test_limpar_com_argumento_vai_para_claude`
      completa o "em parte" da 08);
    - `test_qa_historico.py`: **39**:
      - busca: 17;
      - contexto e janela: 5;
      - resumo: 14;
      - ferramentas pelo modelo: 2;
      - `digitando` com falha: 1;
    - `test_qa_custos.py`: **12** (os 7 de preço que a spec 06 deixou e 5 do laço);
    - `test_qa_volta1.py`: **12** (fatos e resumo descartados e versões);
    - `test_servico.py`: **16**;
    - `test_concorrencia_lembretes.py`: **1** (`test_extracao_simultanea_nao_duplica_fatos`) e o complemento de 2.
  - `webhook/`:
    - `test_webhook.py`: **3** (`mensagem_autorizada_responde_e_grava`, `imagem_sem_legenda_grava_so_marcador` e
      `unicode_no_texto`) e o complemento dos 4 "em parte" da 08;
    - `test_spec02_canal.py`: **2** (`mesma_conversa_em_serie_historico_alternado` e `webhook_unicode_no_numero_2`);
    - `test_volta1.py`: **1** (`audio_de_servico_encaminha_transcricao`) e o complemento de 2.
  - `autoria/`:
    - `test_volta3.py`: **2**;
    - `test_volta5.py`: **3** e o complemento de 6;
    - `test_volta7.py`: **2**;
    - `test_volta7_qa.py`: **6**, `test_volta7_qa2.py`: **7** e `test_volta7_qa3.py`: **8**;
    - `test_volta7_qa4.py`: **4** e `test_volta7_qa5.py`: **6**.
  - `mensagens/`:
    - `test_volta8_qa.py`: **2**, `test_volta8_qa2.py`: **8** e `test_volta8_qa3.py`: **11**;
    - `test_volta8_qa4.py`: **2** e `test_volta8_qa5.py`: **2**;
    - `test_mensagens_exibicao.py`: **1**.

  Somam **170 portados diretos**, mais os **~16 "em parte" da spec 08**, que aqui ganham a parte do cérebro, e a parte
  LLM dos 45 testes misturados da spec 06 (já dentro dos números acima). Os **43** que tocam a Central
  (`test_qa_central.py`, `test_spec16_*`, `test_spec19_*`, `test_spec34_*`, `test_contrato_central.py` e
  `ca02_8_*`) ficam para a spec 11. O `ClaudeFalso` do Python vira roteiro da `AnthropicFalsa` HTTP, que exercita o
  cliente real. A lista final, com os nomes, vai para a seção da fatia.
- **Dado sintético**:
  - chave `chave-anthropic-falsa-<único>`;
  - agentes `Agente Teste` e modelos da tabela;
  - JIDs `55000000000NN@s.whatsapp.net` e grupos `120363000000000NN@g.us`;
  - serviços `http://127.0.0.1:<porta>/hook` com `permite_rede_interna=1`, ou `https://servico.exemplo.test` para a
    recusa;
  - áudio de bytes inventados;
  - nenhum dado real.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde (Maven e `transcritor/test_servidor.py`), sem regressão nas specs 01-08.
- **`scripts/paridade/paridade_cerebro.py`**, com o Python do `.venv` do repo Python, nos dois perfis, termina com
  `TOTAL DIFERENÇAS: 0`.
  - **Portas reservadas 18800-18899**, e no fim nada fica escutando nelas:

    | Porta | Uso |
    |---|---|
    | 18801 | Evolution falsa (`evolution_falsa.py`) |
    | 18802 | Anthropic falsa (`anthropic_falsa.py`, nova) |
    | 18803 | serviço falso |
    | 18804 | transcritor falso |
    | 18810 | Python |
    | 18820 | Java |
  - **Ambiente**: o sintético dos scripts anteriores (importa `paridade_numeros.py`), com
    `ANTHROPIC_BASE_URL=http://127.0.0.1:18802`, `ANTHROPIC_API_KEY` sintética,
    `EVOLUTION_URL=http://127.0.0.1:18801` e `TRANSCRITOR_URL=http://127.0.0.1:18804`, conferidos antes de subir
    (CA10.1). O script não lê `.env` e usa banco novo fora dos repos (recusa `memoria.db*`).
  - **Transcrição no lado Python**: o `subir_python.py` troca `whatsapp.transcrever` por um cliente do transcritor falso
    (mesmo contrato da D12), para que os dois lados recebam a mesma transcrição. O Python nunca carrega o
    faster-whisper na paridade.
  - **Anthropic falsa com roteiro idêntico para os dois lados**:
    - o caso vem de um marcador `#caso:<nome>` no texto da última mensagem `user` (ou do modelo, para o Haiku), e o
      roteiro é a lista de respostas do caso;
    - os ids de `tool_use` são fixos, as datas de `criar_lembrete` são futuras e fixas (`2099-01-01T09:00`) e a
      `usage` é fixa por caso;
    - a falsa é zerada entre os lados e registra cada pedido (caminho, `x-api-key` confere, `anthropic-version` e
      corpo).
  - **Semeadura** (cada lado recebe uma cópia do mesmo banco):
    - número `teste` com telefone;
    - agentes com as três ferramentas, sem ferramentas, só `lembretes`, `claude-haiku-4-5` e modelo desconhecido;
    - conversas individual, de grupo com `responder_sempre`, com destino serviço (válido, com `reply`, sem `reply`, que
      trava e da rede interna sem permissão);
    - fatos, perfil com comentários e resumo;
    - uma conversa com 59 mensagens na janela, para disparar o resumo, e uma com 9 desde a última extração;
    - lembretes de A e de B;
    - histórico antigo para a busca, com acentos, `ß` e curingas.
  - **Sequência, no PESSOAL**:
    - resposta simples, individual e em grupo;
    - `tool_use` de cada ferramenta: criar (válido, passado, `ontem`, sem `quando`, com `jid`), listar, cancelar
      (próprio, de outra conversa, `"abc"`) e buscar (acento, curinga, limite lixo);
    - ferramenta desabilitada e inventada;
    - `pause_turn` com `web_search`;
    - laço de 10 `tool_use` (CA10.3);
    - texto vazio;
    - 400, 429 com `retry-after: 1` e 500 três vezes (CA10.8). Os dois lados dormem a espera real do SDK, e só o
      número e o corpo dos pedidos entram na comparação, não o intervalo (o jitter é aleatório);
    - imagem com legenda;
    - áudio (transcritor falso) para agente e para serviço;
    - extração e resumo disparados;
    - serviço com `reply`, sem `reply`, 500, timeout e rede interna.
  - **Sequência, no ATENDIMENTO**: só a prova de CA10.19 (nenhum pedido à Anthropic falsa pelo caminho do PESSOAL).
  - **Comparação, por caso**:
    - status e corpo do webhook;
    - os pedidos recebidos pela Anthropic falsa, em ordem e com o corpo JSON inteiro;
    - os `sendText` da Evolution falsa, em ordem;
    - os pedidos ao serviço falso e ao transcritor falso;
    - as tabelas `mensagem` (papel, conteúdo, autor), `fato` (texto, origem), `lembrete` (texto, `disparar_em`,
      `cancelado`), `conversa` (`resumo`, `resumo_versao`, `janela_desde_id`, `extraido_ate_id`) e `uso` (todas as
      colunas, com `custo_usd` pelo `repr`).
  - **Normalizações**: só o carimbo (`[<dia>, dd/MM/yyyy HH:mm]` vira `<carimbo>`), `Hoje é dd/MM/yyyy` no prompt de
    extração, horários gravados (`<ts>`), `BOT<n>` e os ids gerados de lembrete (`<id>`). O `Clock` não é
    compartilhado entre os processos. `sendPresence` conta só se ocorreu (o número depende do tempo).
- **`docs/poc-medicao.md`** ganha a seção **"Fatia 10: cérebro do PESSOAL (laço do LLM, ferramentas, memória, custos,
  serviço e transcrição)"**, no formato da fatia 05:
  - suíte (execuções e falhas, Maven e `transcritor/`);
  - paridade (passos por perfil, diferenças e pedidos à Anthropic falsa por lado);
  - tamanho (linhas Java de produção contra as ~745 do Python, D1);
  - portados (170 diretos + ~16 complementos, com a lista) e novos;
  - achados do QA, do revisor e da paridade, em especial as mensagens de erro do Python (D5) e o `custo_usd` bit a
    bit;
  - tabela de tempo e tokens por etapa;
  - custo por linha comparado às fatias 05, 06 e 08.

  O esperado é perto de 1,2× da fatia 08, porque a semântica de texto do Python (`int()`, `str()`, `strptime`,
  `casefold`) pesa mais que o CRUD. O fator observado vai para a seção.
