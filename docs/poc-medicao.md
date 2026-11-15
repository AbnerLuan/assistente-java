# PoC dos logs em Java: medição (rascunho)

Rascunho do implementador. O tempo por etapa é medido pelo dono no relógio; aqui ficam o que deu trabalho, as
diferenças Python x Java e a contagem de testes. A projeção para o backend inteiro fica para o dono.

## Tamanho

- Código de produção: 17 arquivos Java, cerca de 850 linhas (`nucleo/` 11 arquivos, `logs/` 6).
- Testes: 101 métodos (172 execuções contando os parametrizados), mais o `contextLoads` que já existia.
- Python equivalente para a mesma fatia: `listar_logs`, `listar_origens_dos_logs`, `instante`, `checar_token` e
  `conferir_permissao` somam algumas centenas de linhas em `rotas.py`; o Java é maior porque tipa e valida à mão o que o
  FastAPI/pydantic dão de graça (ver abaixo).

## Testes: portados x novos

- `tests/painel/test_spec30_logs.py` tem 65 funções. **Portadas: 55** (31 de filtros e origens, 23 de permissão e
  auditoria, 1 do `instante()`), que viraram cerca de **61 métodos Java** (algumas funções do Python viraram vários
  métodos; as parametrizadas viraram `@ParameterizedTest`).
- **Não portadas: 10**, todas fora do recorte: plano de consulta sem ordenação temporária (EXPLAIN do SQLite do Python),
  índice de nível (migração), catálogo de permissões, perfil ATENDIMENTO (o Java não tem perfil), `/api/eu` e catálogo,
  API de usuários só aceita `ver`, usuário novo sem a função, usuário com `logs` não ganha outras telas, tela de
  auditoria, garantia 3 com `mascarar_segredos` (gravação, fora do recorte).
- **Novos: cerca de 40 métodos**: token (alg `none`/HS512, `exp` no limite, `v` float/booleano, sub fora do padrão,
  401 antes do 422), permissão lida do banco a cada pedido, 403 antes do 422, contrato lido do OpenAPI (nomes, limites,
  padrões, enum), banco de teste (schema completo, banco limpo por teste, Java não altera tabela), casos de quebra da
  spec (NUL, bytes inválidos na URL, `%`/`_`, 500 registros com o mesmo `criado_em`, `antes_de` no maior INTEGER) e
  unidades de data.

## O que foi mais trabalhoso

1. **Reproduzir o que o FastAPI/pydantic fazem sozinhos**: coerção de `int` e `bool` das query strings, 422 por
   parâmetro, "último valor vence" em parâmetro repetido, `len()` em caracteres, enum, `pattern`. No Spring isso virou
   um parser de parâmetros escrito à mão (`ParametrosDeLogs`), porque `@RequestParam` tipado devolve 400 e não 422.
2. **Datas ISO**: `datetime.fromisoformat` (3.11+) aceita muita forma; escrevi um regex que cobre as comuns.
3. **Token**: reproduzir o `jwt.decode` do PyJWT (ver diferenças) e o `exp <= agora`.
4. **Erros no formato do FastAPI**: `@RestControllerAdvice` + `HandlerInterceptor`; o Spring Security ficou só como
   moldura (cadeia `permitAll`, sem CSRF e sem sessão), senão ele responde 401/403 no formato dele.
5. **Infra de teste**: SQLite em memória compartilhada recriado do `schema-python.sql` a cada teste, relógio mutável
   com fuso fixo, tokens montados à mão (para poder montar `alg: none`).
6. Descobrir os nomes de pacote do Boot 4 / Jackson 3 (`tools.jackson.*`; `AutoConfigureMockMvc` em
   `org.springframework.boot.webmvc.test.autoconfigure`).

## Diferenças de comportamento Python x Java que apareceram

- **Interceptor antes do binding**: no FastAPI o 401/403 vem antes do 422 (as dependências rodam primeiro); no Spring
  isso só vale se a conferência estiver num interceptor, não no controller. Há teste.
- **`min(id)`/`max(id)` sem linhas**: `JdbcClient.query(ResultSetExtractor)` não aceita `null` ("No result from
  ResultSetExtractor"), o que deu 500 no período sem registros. O Python devolve `None` e segue. Os testes pegaram.
- **JSON numérico**: no PyJWT `type(v) is int` recusa `True`; no Jackson `true` é nó booleano e `1.0` é nó de ponto
  flutuante, então recusei por `isIntegralNumber()`. `exp` booleano/texto também recusado (o PyJWT faz `int(exp)`).
- **PyJWT**: `exp <= agora` já vence; `nbf` e `iat` no futuro recusam; `alg` tem de ser HS256 (inclusive `none`).
  A assinatura foi conferida à mão com HMAC-SHA256, porque as bibliotecas Java (ex.: Nimbus) recusam segredo com menos
  de 256 bits e aceitam o algoritmo que o cabeçalho disser conforme a configuração; o PyJWT não tem a primeira
  restrição. Base64url é decodificado sem padding.
- **Dígitos**: `Integer.parseInt` do Java aceita dígitos Unicode ("٣"); o Python-teste espera 422. Usei `[0-9]`.
- **Tamanho de texto**: `String.length()` conta UTF-16, o `len()` do Python conta pontos de código (emoji = 2 x 1);
  usei `codePointCount`.
- **Booleano `auto`**: o pydantic aceita `1/0/true/false/yes/no/on/off/t/f/y/n` em qualquer caixa; reproduzido.
- **Datas**: Java `LocalDateTime` não limita o ano a 1..9999 (o Python lança `OverflowError`/`ValueError`): conferi o
  ano depois da conversão de fuso e da soma do dia. `ZoneOffset` do Java só vai até 18h (o Python vai a 23h59). Datas
  de semana ISO (`2026-W41-1`) não são aceitas no Java. Fração de segundo é truncada para milissegundos nos dois.
- **Fuso local**: o Python usa o fuso do processo (`astimezone()`); no Java vem do `Clock` injetado, o que deixou o
  teste determinístico.
- **LIKE**: igual (é o mesmo SQLite): `ESCAPE '\'`, `%`, `_` e `\` escapados; é case-insensitive só para ASCII nos dois.
  NUL na busca não deu 500 nem truncou (conferido por teste).
- **Inteiros do SQLite**: o `sqlite-jdbc` devolve `Integer` para INTEGER pequeno e `Long` para grande; só afetou os
  testes. O `id` sai como número JSON, como no Python.
- **Auditoria**: o `alvo` é `json.dumps` do Python (`", "` e `": "` como separadores); montei a string à mão para sair
  idêntica e legível pelo painel. O `criado_em` é `LocalDateTime` do `Clock` em segundos (`db.agora()`).
- **422**: o corpo é `{"detail": "parametro_invalido"}` (texto fixo, sem eco do valor) e não a lista de erros do
  pydantic; a spec D3 aceita, o painel só lê o status.
- **Booleano de `ativo`/`trocar_senha`**: lidos como inteiro (0/1), como o Python faz com truthiness.

## Pendências desta entrega

- A verificação ponta a ponta com o Python no mesmo SQLite sintético (spec, "Verificação ponta a ponta") **não foi
  executada** por este implementador: exige subir o app Python. O pacote de testes cobre o contrato por lógica e pelo
  OpenAPI, mas não compara byte a byte com respostas reais do Python.
- Tempo por etapa e projeção: com o dono.
