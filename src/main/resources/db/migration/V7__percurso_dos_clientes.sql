-- Percurso dos clientes pelas tarefas de fundo (spec F3, F3a, D2 e D5): a aplicação só enxerga a própria linha de cliente (política por id) e a
-- tabela numero só do cliente da conexão, então listar os clientes e as instâncias de todos exige atravessar o RLS. Duas funções SECURITY DEFINER
-- mínimas, do mesmo papel ${usuario_resolvedor} da V6 (NOLOGIN BYPASSRLS): clientes_do_percurso() devolve só (id, situacao) e
-- instancias_do_webhook() só os nomes das instâncias (para mascarar os tokens de webhook de todos os clientes nos logs, garantia 4).
--
-- Compatível com a imagem da F2b (V6): só acrescenta funções e permissões ao papel; nenhuma tabela, política ou coluna muda. A volta de 7 para 6
-- não tem script (deploy/vps/atualizar-java.sh, tabela de compatibilidade).

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${usuario_resolvedor}' AND NOT rolcanlogin AND rolbypassrls AND NOT rolsuper) THEN
    RAISE EXCEPTION 'o papel ${usuario_resolvedor} (NOLOGIN BYPASSRLS) não existe: rode deploy/vps/postgres-assistente.sh como superusuário antes desta migração';
  END IF;
END
$$;

-- Trocar o dono de uma função exige que o novo dono tenha CREATE no schema: só durante esta migração
GRANT USAGE, CREATE ON SCHEMA public TO ${usuario_resolvedor};

CREATE FUNCTION clientes_do_percurso() RETURNS TABLE (id bigint, situacao text) LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$ SELECT c.id, c.situacao FROM public.cliente c ORDER BY c.id $$;

CREATE FUNCTION instancias_do_webhook() RETURNS SETOF text LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$ SELECT n.instancia FROM public.numero n $$;

ALTER FUNCTION clientes_do_percurso() OWNER TO ${usuario_resolvedor};
ALTER FUNCTION instancias_do_webhook() OWNER TO ${usuario_resolvedor};

REVOKE CREATE ON SCHEMA public FROM ${usuario_resolvedor};

-- O que o papel lê além da V6: só as colunas que a função usa
GRANT SELECT (id, situacao) ON TABLE cliente TO ${usuario_resolvedor};

REVOKE ALL ON FUNCTION clientes_do_percurso() FROM PUBLIC;
REVOKE ALL ON FUNCTION instancias_do_webhook() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION clientes_do_percurso() TO ${usuario_app};
GRANT EXECUTE ON FUNCTION instancias_do_webhook() TO ${usuario_app};
