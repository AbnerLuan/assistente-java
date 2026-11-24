-- Ajustes de tipo da troca para o PostgreSQL (spec F1c, D4 e D5). O contrato da API manda: o que chega à API como texto, ou com a ordem
-- das chaves, não pode passar por um tipo que o reescreva.
--
-- D4: json (o texto guardado, como o SQLite) no lugar de jsonb: o jsonb reordena as chaves, tira espaços e recusa \u0000. Ficam jsonb as
-- colunas só lidas com parse (agente.ferramentas_json, atendimento_config.comandos_autorizados_json).
-- D5: a data do aviso do limite guarda só o dia; as chaves da Central chegam cruas da Central (texto) e são chave primária.
-- Os índices parciais com predicado booleano (WHERE NOT cancelado, WHERE principal) já nasceram assim na V1.

ALTER TABLE servico ALTER COLUMN headers_json DROP DEFAULT;
ALTER TABLE servico ALTER COLUMN headers_json TYPE json USING headers_json::json;
ALTER TABLE servico ALTER COLUMN headers_json SET DEFAULT '{}';

ALTER TABLE atendimento_config ALTER COLUMN horario_json DROP DEFAULT;
ALTER TABLE atendimento_config ALTER COLUMN horario_json TYPE json USING horario_json::json;
ALTER TABLE atendimento_config ALTER COLUMN horario_json SET DEFAULT '{}';

ALTER TABLE atendimento_evento ALTER COLUMN dados_json DROP DEFAULT;
ALTER TABLE atendimento_evento ALTER COLUMN dados_json TYPE json USING dados_json::json;
ALTER TABLE atendimento_evento ALTER COLUMN dados_json SET DEFAULT '{}';

ALTER TABLE painel_auditoria ALTER COLUMN alvo TYPE json USING alvo::json;
ALTER TABLE assistente_tecnica_mensagem ALTER COLUMN fontes_json TYPE json USING fontes_json::json;
ALTER TABLE atendimento_pedido ALTER COLUMN mensagens_json TYPE json USING mensagens_json::json;

ALTER TABLE conversa ALTER COLUMN limite_avisado_em TYPE date USING limite_avisado_em::date;

ALTER TABLE central_lembrete ALTER COLUMN lembrar_em TYPE text
  USING to_char(lembrar_em AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"+00:00"');
ALTER TABLE central_revisao ALTER COLUMN gerada_em TYPE text
  USING to_char(gerada_em AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS"Z"');

-- D3 (contrato): o total() do SQLite soma os reais com compensação (Kahan-Babuska-Neumaier, desde o SQLite 3.43) e o sum() do PostgreSQL soma na
-- ordem, o que muda o último dígito de um custo somado (3.3 e 3.3000000000000003). soma_real repete a conta do SQLite passo a passo, em ponto
-- flutuante igual, e vale 0 sem linha ou sem valor (como o total()); valor nulo não entra (SFUNC STRICT).
CREATE FUNCTION soma_real_passo(estado double precision[], valor double precision) RETURNS double precision[]
LANGUAGE plpgsql IMMUTABLE STRICT AS $$
DECLARE
  s double precision := estado[1];
  t double precision := estado[1] + valor;
BEGIN
  IF abs(s) > abs(valor) THEN
    RETURN ARRAY[t, estado[2] + ((s - t) + valor)];
  END IF;
  RETURN ARRAY[t, estado[2] + ((valor - t) + s)];
END $$;

CREATE FUNCTION soma_real_final(estado double precision[]) RETURNS double precision
LANGUAGE sql IMMUTABLE AS 'SELECT $1[1] + $1[2]';

CREATE AGGREGATE soma_real(double precision) (SFUNC = soma_real_passo, STYPE = double precision[], INITCOND = '{0,0}', FINALFUNC = soma_real_final);
