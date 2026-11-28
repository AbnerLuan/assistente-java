-- Correção de segurança: a trilha de auditoria só aceita inclusão. O ALTER DEFAULT PRIVILEGES da V2 deu SELECT, INSERT, UPDATE e DELETE de painel_auditoria à aplicação; um
-- bug ou uma injeção poderia reescrever ou apagar o rastro. A aplicação passa a ter só SELECT e INSERT.
--
--   * A única reescrita legítima era o expurgo dos recusados (C3, D19), que troca o login (o e-mail da pessoa) por usuario_expurgado:<id>. Passa a ser a função
--     equipe.anonimizar_login_da_auditoria(cliente, usuario, agora): do papel do resolvedor (que ganha UPDATE só na coluna login, e SELECT só nas colunas da condição; ele não
--     faz login), com search_path fixo, sem EXECUTE para PUBLIC, e que confere sozinha a condição (camada da equipe; usuário do cliente; cliente 'encerrado' com a recusa
--     gravada há 90 dias ou mais de p_agora). Só mexe nas linhas daquele usuário e só na coluna login.
--   * Nenhum outro código atualiza ou apaga painel_auditoria; a auditoria não tem prazo de expurgo (decisão do prazo pendente, docs/pendencias.md).
--
-- Compatível com a imagem anterior: ela só insere e lê a auditoria; o único UPDATE dela (o expurgo dos recusados) passa a falhar com 42501 (só o expurgo diário, que roda
-- uma vez por dia e se repete no dia seguinte). Sem script de volta (deploy/vps/atualizar-java.sh, tabela de compatibilidade).

REVOKE UPDATE, DELETE ON TABLE public.painel_auditoria FROM ${usuario_app};

-- O novo dono da função precisa de CREATE no schema só enquanto o ALTER ... OWNER roda (como na V22)
GRANT USAGE, CREATE ON SCHEMA equipe TO ${usuario_resolvedor};

-- p_agora vem da aplicação (o relógio injetável dela), como o p_momento das outras funções da equipe: a retenção é contada a partir dele
CREATE FUNCTION equipe.anonimizar_login_da_auditoria(p_cliente bigint, p_usuario bigint, p_agora timestamptz) RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
BEGIN
  IF equipe.app_camada_atual() IS DISTINCT FROM 'equipe' OR p_cliente IS NULL OR p_usuario IS NULL OR p_agora IS NULL THEN
    RETURN false;
  END IF;
  PERFORM 1
    FROM public.cliente c
    JOIN equipe.ativacao a ON a.cliente_id = c.id
    JOIN public.painel_usuario u ON u.tenant_id = c.id
    WHERE c.id = p_cliente AND c.situacao = 'encerrado' AND u.id = p_usuario
      AND a.recusado_em IS NOT NULL AND a.recusado_em <= p_agora - interval '90 days';
  IF NOT FOUND THEN
    RETURN false;
  END IF;
  UPDATE public.painel_auditoria SET login = 'usuario_expurgado:' || p_usuario WHERE tenant_id = p_cliente AND usuario_id = p_usuario;
  RETURN true;
END
$$;

ALTER FUNCTION equipe.anonimizar_login_da_auditoria(bigint, bigint, timestamptz) OWNER TO ${usuario_resolvedor};

REVOKE CREATE ON SCHEMA equipe FROM ${usuario_resolvedor};

GRANT SELECT (tenant_id, usuario_id), UPDATE (login) ON TABLE public.painel_auditoria TO ${usuario_resolvedor};

REVOKE ALL ON FUNCTION equipe.anonimizar_login_da_auditoria(bigint, bigint, timestamptz) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION equipe.anonimizar_login_da_auditoria(bigint, bigint, timestamptz) TO ${usuario_app};
