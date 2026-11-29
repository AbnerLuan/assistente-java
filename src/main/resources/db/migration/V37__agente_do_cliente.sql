-- O agente do cliente nasce do modelo do segmento (spec I3; V34 é da I1, a V33, a V35 e a V36 são de outras entregas em andamento). Três leituras para quem roda na sessão
-- de um cliente ou no "ver como" da equipe (a camada da equipe não se abre ali), todas SECURITY DEFINER do resolvedor, só leitura:
--
--   * equipe.ia_segmento_versao(segmento, versao): uma versão específica do modelo (a "Modelo vN disponível" compara a versão do cliente com a publicada);
--   * equipe.ia_segmentos_publicados(): a última versão de cada segmento (GET /api/atendimento/nichos passa a ler do banco);
--   * equipe.ia_segmento_do_cliente_atual(): o segmento do PRÓPRIO cliente do contexto (equipe.ativacao.nicho de app_cliente_atual()); nunca devolve o de outro cliente.
--
-- E a ligação dos números que já existem ao segmento (item 3 da I3): o número de um cliente com ativação que ainda não tem nicho passa a ter o nicho da ativação e a versão 1
-- do modelo, SEM tocar nas instruções, na base, na mensagem nem na retomada que ele já tem (o texto não muda). Só vale onde existe a versão 1 do segmento. Nada é
-- ligado a um cliente sem ativação (a instalação) nem a quem já tem nicho (aplicado pela equipe).
--
-- Compatível com a imagem anterior (V34): só funções novas, uma permissão de coluna e valores em colunas que ela já lê (nicho, nicho_versao). A volta para a anterior fica
-- com o elo 37 -> 36 de deploy/vps/atualizar-java.sh (a 36 é reservada a outra entrega).

GRANT USAGE, CREATE ON SCHEMA equipe TO ${usuario_resolvedor};

CREATE FUNCTION equipe.ia_segmento_versao(p_segmento text, p_versao integer) RETURNS TABLE (r_versao integer, r_nome text, r_regras text, r_instrucoes text,
    r_base_secoes text, r_retomadas text, r_mensagem_transferencia text, r_ajustes text) LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
  SELECT v.versao, v.nome, v.regras, v.instrucoes, v.base_secoes::text, v.retomadas::text, v.mensagem_transferencia, v.ajustes::text
    FROM equipe.ia_modelo_segmento_versao v WHERE v.segmento = p_segmento AND v.versao = p_versao
$$;

CREATE FUNCTION equipe.ia_segmentos_publicados() RETURNS TABLE (r_segmento text, r_versao integer, r_nome text) LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
  SELECT DISTINCT ON (v.segmento) v.segmento, v.versao, v.nome FROM equipe.ia_modelo_segmento_versao v ORDER BY v.segmento, v.versao DESC
$$;

CREATE FUNCTION equipe.ia_segmento_do_cliente_atual() RETURNS text LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
  SELECT a.nicho FROM equipe.ativacao a WHERE a.cliente_id = public.app_cliente_atual()
$$;

ALTER FUNCTION equipe.ia_segmento_versao(text, integer) OWNER TO ${usuario_resolvedor};
ALTER FUNCTION equipe.ia_segmentos_publicados() OWNER TO ${usuario_resolvedor};
ALTER FUNCTION equipe.ia_segmento_do_cliente_atual() OWNER TO ${usuario_resolvedor};

REVOKE CREATE ON SCHEMA equipe FROM ${usuario_resolvedor};

GRANT SELECT (nicho) ON TABLE equipe.ativacao TO ${usuario_resolvedor};

REVOKE ALL ON FUNCTION equipe.ia_segmento_versao(text, integer) FROM PUBLIC;
REVOKE ALL ON FUNCTION equipe.ia_segmentos_publicados() FROM PUBLIC;
REVOKE ALL ON FUNCTION equipe.ia_segmento_do_cliente_atual() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION equipe.ia_segmento_versao(text, integer) TO ${usuario_app};
GRANT EXECUTE ON FUNCTION equipe.ia_segmentos_publicados() TO ${usuario_app};
GRANT EXECUTE ON FUNCTION equipe.ia_segmento_do_cliente_atual() TO ${usuario_app};

-- A ligação dos números existentes. O dono do schema também é forçado pelo RLS: só nesta transação a camada da equipe é aberta (para ler a ativação e a versão 1) e a
-- tabela do número deixa de ser forçada; o FORCE volta antes do fim (a migração é uma transação só e o estado final é o de antes).
SELECT set_config('app.camada', 'equipe', true);
ALTER TABLE atendimento_config NO FORCE ROW LEVEL SECURITY;

UPDATE atendimento_config c SET nicho = a.nicho, nicho_versao = 1
  FROM equipe.ativacao a
 WHERE a.cliente_id = c.tenant_id AND c.nicho IS NULL AND c.nicho_versao IS NULL
   AND EXISTS (SELECT 1 FROM equipe.ia_modelo_segmento_versao v WHERE v.segmento = a.nicho AND v.versao = 1);

ALTER TABLE atendimento_config FORCE ROW LEVEL SECURITY;
SELECT set_config('app.camada', '', true);
