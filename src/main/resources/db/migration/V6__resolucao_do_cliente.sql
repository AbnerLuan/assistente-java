-- Resolução do cliente por fonte confiável (spec F2, F2b, D9): antes de haver cliente na conexão, a aplicação precisa descobrir de quem é o login, o
-- usuário do token e a instância da Evolution, e a tabela de cada um está sob RLS forçado. Três funções SECURITY DEFINER mínimas, que só devolvem o
-- tenant_id (ou NULL), pertencem a um papel NOLOGIN BYPASSRLS próprio (${usuario_resolvedor}, criado como superusuário pelo postgres-assistente.sh):
-- como o FORCE prende também o dono do schema, só um papel com BYPASSRLS atravessa a política. Nada mais atravessa o RLS.
--
-- Compatível com a imagem da F2a (V5): só acrescenta funções e permissões ao papel novo; nenhuma tabela, política ou coluna muda. A volta de 6 para 5
-- não tem script (deploy/vps/atualizar-java.sh trata o banco na 6 como na 5).

-- Falha clara se o papel não existe (o dono do schema não cria papel nem BYPASSRLS)
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${usuario_resolvedor}' AND NOT rolcanlogin AND rolbypassrls AND NOT rolsuper) THEN
    RAISE EXCEPTION 'o papel ${usuario_resolvedor} (NOLOGIN BYPASSRLS) não existe: rode deploy/vps/postgres-assistente.sh como superusuário antes desta migração';
  END IF;
END
$$;

-- Trocar o dono de uma função exige que o novo dono tenha CREATE no schema: só durante esta migração
GRANT USAGE, CREATE ON SCHEMA public TO ${usuario_resolvedor};

-- search_path fixo e tabelas qualificadas: nenhum objeto do chamador (nem de pg_temp) entra na resolução de nomes
CREATE FUNCTION cliente_do_login(p_login text) RETURNS bigint LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$ SELECT tenant_id FROM public.painel_usuario WHERE login = p_login $$;

CREATE FUNCTION cliente_do_usuario(p_id bigint) RETURNS bigint LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$ SELECT tenant_id FROM public.painel_usuario WHERE id = p_id $$;

CREATE FUNCTION cliente_da_instancia(p_instancia text) RETURNS bigint LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$ SELECT tenant_id FROM public.numero WHERE instancia = p_instancia $$;

ALTER FUNCTION cliente_do_login(text) OWNER TO ${usuario_resolvedor};
ALTER FUNCTION cliente_do_usuario(bigint) OWNER TO ${usuario_resolvedor};
ALTER FUNCTION cliente_da_instancia(text) OWNER TO ${usuario_resolvedor};

REVOKE CREATE ON SCHEMA public FROM ${usuario_resolvedor};

-- O que o papel lê: só as colunas que as funções usam
GRANT SELECT (id, login, tenant_id) ON TABLE painel_usuario TO ${usuario_resolvedor};
GRANT SELECT (instancia, tenant_id) ON TABLE numero TO ${usuario_resolvedor};

-- Quem executa: só a aplicação (o EXECUTE padrão é de PUBLIC)
REVOKE ALL ON FUNCTION cliente_do_login(text) FROM PUBLIC;
REVOKE ALL ON FUNCTION cliente_do_usuario(bigint) FROM PUBLIC;
REVOKE ALL ON FUNCTION cliente_da_instancia(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION cliente_do_login(text) TO ${usuario_app};
GRANT EXECUTE ON FUNCTION cliente_do_usuario(bigint) TO ${usuario_app};
GRANT EXECUTE ON FUNCTION cliente_da_instancia(text) TO ${usuario_app};
