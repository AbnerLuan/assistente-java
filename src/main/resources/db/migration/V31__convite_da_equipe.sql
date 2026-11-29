-- Convite da Equipe por e-mail (spec E, D3): o painel do cliente convida pessoas por e-mail, e quem convida roda numa sessão de cliente.
--
--   * equipe.codigo (V17) só abre na camada da equipe (a política da V10/V17 não muda: a imagem anterior confere "exatamente essa política" na subida). O convite do cliente passa por
--     quatro funções SECURITY DEFINER do papel resolvedor (como as da V17), que valem só para o cliente da conexão (public.app_cliente_atual()) e só para os códigos 'convite':
--       equipe.emitir_convite(hash, usuario, expira_em, momento)   grava o convite de um usuário do cliente da conexão;
--       equipe.convites_pendentes()                                os usuários do cliente com convite não usado e o fim do prazo do mais novo;
--       equipe.descartar_convites(usuario, antes_de)               apaga os não usados do usuário (com id menor que antes_de; nulo apaga todos);
--       equipe.descartar_convite(id)                               apaga um convite não usado do cliente (o e-mail do convite não saiu).
--     Sem cliente na conexão (camada da equipe, sem contexto) nenhuma delas faz nada. O aceite do convite segue pela equipe.redefinir_senha da V17, na camada da equipe.
--
-- Compatível com a imagem anterior (V30): só acrescenta funções e permissões ao papel resolvedor; nenhuma política muda. A volta de 31 para 30 não tem script
-- (deploy/vps/atualizar-java.sh, tabela de compatibilidade).

-- Falha clara se o papel não existe (o dono do schema não cria papel nem BYPASSRLS)
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${usuario_resolvedor}' AND NOT rolcanlogin AND rolbypassrls AND NOT rolsuper) THEN
    RAISE EXCEPTION 'o papel ${usuario_resolvedor} (NOLOGIN BYPASSRLS) não existe: rode deploy/vps/postgres-assistente.sh como superusuário antes desta migração';
  END IF;
END
$$;

-- Trocar o dono de uma função exige CREATE no schema ao novo dono: só durante esta migração
GRANT USAGE, CREATE ON SCHEMA equipe TO ${usuario_resolvedor};

CREATE FUNCTION equipe.emitir_convite(p_hash text, p_usuario bigint, p_expira_em text, p_momento text) RETURNS bigint LANGUAGE plpgsql SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
DECLARE
  cliente bigint := public.app_cliente_atual();
  novo bigint;
BEGIN
  IF cliente IS NULL OR NOT EXISTS (SELECT 1 FROM public.painel_usuario WHERE tenant_id = cliente AND id = p_usuario) THEN
    RETURN NULL;
  END IF;
  INSERT INTO equipe.codigo (tipo, hash, cliente_id, usuario_id, expira_em, criado_em)
    VALUES ('convite', p_hash, cliente, p_usuario, p_expira_em::timestamptz, p_momento::timestamptz) RETURNING id INTO novo;
  RETURN novo;
END
$$;

CREATE FUNCTION equipe.convites_pendentes() RETURNS TABLE (r_usuario bigint, r_expira_em timestamptz) LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
  SELECT k.usuario_id, max(k.expira_em) FROM equipe.codigo k
    WHERE k.tipo = 'convite' AND k.usado_em IS NULL AND k.cliente_id = public.app_cliente_atual()
    GROUP BY k.usuario_id
$$;

CREATE FUNCTION equipe.descartar_convites(p_usuario bigint, p_antes_de bigint) RETURNS integer LANGUAGE plpgsql SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
DECLARE
  apagados integer;
BEGIN
  DELETE FROM equipe.codigo
    WHERE tipo = 'convite' AND usado_em IS NULL AND cliente_id = public.app_cliente_atual() AND usuario_id = p_usuario
      AND (p_antes_de IS NULL OR id < p_antes_de);
  GET DIAGNOSTICS apagados = ROW_COUNT;
  RETURN apagados;
END
$$;

CREATE FUNCTION equipe.descartar_convite(p_id bigint) RETURNS integer LANGUAGE plpgsql SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
DECLARE
  apagados integer;
BEGIN
  DELETE FROM equipe.codigo WHERE id = p_id AND tipo = 'convite' AND usado_em IS NULL AND cliente_id = public.app_cliente_atual();
  GET DIAGNOSTICS apagados = ROW_COUNT;
  RETURN apagados;
END
$$;

ALTER FUNCTION equipe.emitir_convite(text, bigint, text, text) OWNER TO ${usuario_resolvedor};
ALTER FUNCTION equipe.convites_pendentes() OWNER TO ${usuario_resolvedor};
ALTER FUNCTION equipe.descartar_convites(bigint, bigint) OWNER TO ${usuario_resolvedor};
ALTER FUNCTION equipe.descartar_convite(bigint) OWNER TO ${usuario_resolvedor};

REVOKE CREATE ON SCHEMA equipe FROM ${usuario_resolvedor};

-- O que o papel lê e grava a mais do que a V17 deu: inserir e apagar códigos, e achar o usuário do cliente
GRANT INSERT (tipo, hash, cliente_id, usuario_id, expira_em, criado_em), DELETE ON TABLE equipe.codigo TO ${usuario_resolvedor};
GRANT SELECT (tenant_id, id) ON TABLE public.painel_usuario TO ${usuario_resolvedor};
GRANT USAGE ON SEQUENCE equipe.codigo_id_seq TO ${usuario_resolvedor};

-- Quem executa: só a aplicação (o EXECUTE padrão é de PUBLIC)
REVOKE ALL ON FUNCTION equipe.emitir_convite(text, bigint, text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION equipe.convites_pendentes() FROM PUBLIC;
REVOKE ALL ON FUNCTION equipe.descartar_convites(bigint, bigint) FROM PUBLIC;
REVOKE ALL ON FUNCTION equipe.descartar_convite(bigint) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION equipe.emitir_convite(text, bigint, text, text) TO ${usuario_app};
GRANT EXECUTE ON FUNCTION equipe.convites_pendentes() TO ${usuario_app};
GRANT EXECUTE ON FUNCTION equipe.descartar_convites(bigint, bigint) TO ${usuario_app};
GRANT EXECUTE ON FUNCTION equipe.descartar_convite(bigint) TO ${usuario_app};
