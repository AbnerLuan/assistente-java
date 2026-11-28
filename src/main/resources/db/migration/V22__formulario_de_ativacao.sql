-- Conta e cadastro, fatia C3 (spec C, D9, D10, D19 e D20): o formulário de ativação e a fila de aprovação pela equipe. Vem depois da C2 (V17) e das migrações reservadas a
-- outras fatias (V18 a V21).
--
--   * formulario_de_ativacao (tabela de negócio, D9): uma linha por cliente, com as respostas em jsonb, a versão do formulário e o momento do envio (nulo = rascunho). A aplicação lê,
--     insere e atualiza; apaga só para o expurgo dos recusados (D19). O cliente vê só o próprio (RLS).
--   * equipe.ativacao.dados_apagados_em: o expurgo dos recusados marca quando apagou o formulário e o usuário (90 dias depois da recusa), para não olhar de novo.
--   * equipe.aprovar_cliente(...): a aprovação (a liberação da C1, equipe.liberar_cliente, e o cadastro de cobrança equipe.conta com razão social e documento do formulário) numa
--     transação só: ou o cliente fica ativo com a conta, ou nada muda.
--   * equipe.recusar_cliente(...): a recusa (cliente encerrado, motivo guardado só em equipe.ativacao, auditoria no cliente) numa transação só, com o cliente travado: uma aprovação
--     concorrente espera e encontra a situação mudada (uma ganha, a outra recebe falso).
--   * equipe.anonimizar_cliente_recusado(bigint): o expurgo dos recusados (D19) troca o nome do cliente (a aplicação não tem UPDATE em cliente) por "cliente encerrado #<id>"; só para
--     cliente 'encerrado' com recusado_em na ativação.
--   * equipe.aprovados_desde(timestamptz): só a contagem de aprovações do período (o aviso à equipe, D20, e a fila, D10), que qualquer conexão da aplicação pode perguntar: não devolve
--     nenhum dado de cliente.
--
-- Compatível com a imagem anterior (V17): só acrescenta (uma tabela de negócio com tenant_id e política, uma coluna anulável e funções). A volta de 22 para 17 não tem script
-- (deploy/vps/atualizar-java.sh, tabela de compatibilidade).

-- Falha clara se o papel não existe (o dono do schema não cria papel nem BYPASSRLS)
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${usuario_resolvedor}' AND NOT rolcanlogin AND rolbypassrls AND NOT rolsuper) THEN
    RAISE EXCEPTION 'o papel ${usuario_resolvedor} (NOLOGIN BYPASSRLS) não existe: rode deploy/vps/postgres-assistente.sh como superusuário antes desta migração';
  END IF;
END
$$;

-- O formulário de ativação: uma linha por cliente (PK = tenant_id, como limite_do_cliente). enviado_em nulo = rascunho; depois de enviado só a equipe muda
CREATE TABLE formulario_de_ativacao (
  tenant_id             bigint PRIMARY KEY DEFAULT app_cliente_atual() REFERENCES cliente(id),
  respostas             jsonb NOT NULL DEFAULT '{}'::jsonb,
  versao_do_formulario  integer NOT NULL DEFAULT 1,
  enviado_em            timestamptz,
  criado_em             timestamptz NOT NULL,
  atualizado_em         timestamptz NOT NULL
);

ALTER TABLE formulario_de_ativacao ENABLE ROW LEVEL SECURITY;
ALTER TABLE formulario_de_ativacao FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON formulario_de_ativacao
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

-- O ALTER DEFAULT PRIVILEGES da V2 deu tudo: SELECT, INSERT e UPDATE (o rascunho muda) e DELETE (só o expurgo dos recusados, D19)
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE formulario_de_ativacao TO ${usuario_app};

ALTER TABLE equipe.ativacao ADD COLUMN dados_apagados_em timestamptz;

-- Trocar o dono de uma função exige CREATE no schema ao novo dono: só durante esta migração
GRANT USAGE, CREATE ON SCHEMA equipe TO ${usuario_resolvedor};

-- A aprovação (D10, D11): a liberação da C1 e a conta de cobrança com a razão social e o documento do formulário, numa transação só. Falso (sem gravar nada) se o cliente não está
-- pendente, a ativação já foi decidida ou fora da camada; a função da C1 já trava o cliente e confere antes de gravar. O upsert da conta só roda depois da liberação, na mesma transação
CREATE FUNCTION equipe.aprovar_cliente(p_cliente bigint, p_membro_id bigint, p_membro_login text, p_momento text, p_grade jsonb, p_razao_social text, p_documento text,
    p_email_cobranca text) RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
DECLARE
  momento timestamptz := p_momento::timestamptz;
BEGIN
  IF equipe.app_camada_atual() IS DISTINCT FROM 'equipe' THEN
    RETURN false;
  END IF;
  IF NOT equipe.liberar_cliente(p_cliente, p_membro_id, p_membro_login, p_momento, p_grade) THEN
    RETURN false;
  END IF;
  -- A conta só nasce aqui (o cliente é liberado uma vez, sob o travamento da liberação): atualiza se já existir, senão cria
  UPDATE equipe.conta SET razao_social = p_razao_social, documento = p_documento, atualizado_em = momento WHERE cliente_id = p_cliente;
  IF NOT FOUND THEN
    INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, criado_em, atualizado_em)
      VALUES (p_cliente, p_razao_social, p_documento, p_email_cobranca, momento, momento);
  END IF;
  RETURN true;
END
$$;

-- A recusa (D10): trava o cliente pendente, confere que a ativação não foi decidida e então grava o motivo (só aqui, nunca na auditoria nem no e-mail), a situação 'encerrado' e a
-- linha na auditoria do cliente. Falso, sem gravar nada, se o cliente não está pendente, a ativação já foi decidida ou fora da camada
CREATE FUNCTION equipe.recusar_cliente(p_cliente bigint, p_membro_login text, p_momento text, p_motivo text) RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
DECLARE
  momento timestamptz := p_momento::timestamptz;
BEGIN
  IF equipe.app_camada_atual() IS DISTINCT FROM 'equipe' THEN
    RETURN false;
  END IF;
  PERFORM 1 FROM public.cliente WHERE id = p_cliente AND situacao = 'pendente' FOR UPDATE;
  IF NOT FOUND THEN
    RETURN false;
  END IF;
  UPDATE equipe.ativacao SET recusado_em = momento, motivo_recusa = p_motivo
    WHERE equipe.ativacao.cliente_id = p_cliente AND aprovado_em IS NULL AND recusado_em IS NULL;
  IF NOT FOUND THEN
    RETURN false;
  END IF;
  INSERT INTO public.painel_auditoria (tenant_id, usuario_id, login, metodo, rota, alvo, status, criado_em)
    VALUES (p_cliente, NULL, p_membro_login, 'POST', '/api/equipe/cadastros/recusar', jsonb_build_object('cliente_id', p_cliente), 200, momento);
  UPDATE public.cliente SET situacao = 'encerrado' WHERE id = p_cliente;
  RETURN true;
END
$$;

-- O nome do cliente recusado é dado pessoal (nasce como o nome da pessoa): 90 dias depois da recusa o expurgo o troca por um marcador. Só cliente 'encerrado' com a recusa gravada na ativação;
-- falso fora da camada ou fora dessa condição
CREATE FUNCTION equipe.anonimizar_cliente_recusado(p_cliente bigint) RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
BEGIN
  IF equipe.app_camada_atual() IS DISTINCT FROM 'equipe' THEN
    RETURN false;
  END IF;
  UPDATE public.cliente SET nome = 'cliente encerrado #' || id
    WHERE id = p_cliente AND situacao = 'encerrado'
      AND EXISTS (SELECT 1 FROM equipe.ativacao a WHERE a.cliente_id = p_cliente AND a.recusado_em IS NOT NULL);
  RETURN FOUND;
END
$$;

-- Só a contagem das aprovações a partir de um momento: sem dado de cliente, pode ser perguntada de qualquer conexão (o aviso à equipe sai da rota do cliente que envia o formulário)
CREATE FUNCTION equipe.aprovados_desde(p_desde timestamptz) RETURNS integer LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$ SELECT count(*)::integer FROM equipe.ativacao WHERE origem = 'autocadastro' AND aprovado_em >= p_desde $$;

ALTER FUNCTION equipe.aprovar_cliente(bigint, bigint, text, text, jsonb, text, text, text) OWNER TO ${usuario_resolvedor};
ALTER FUNCTION equipe.recusar_cliente(bigint, text, text, text) OWNER TO ${usuario_resolvedor};
ALTER FUNCTION equipe.aprovados_desde(timestamptz) OWNER TO ${usuario_resolvedor};
ALTER FUNCTION equipe.anonimizar_cliente_recusado(bigint) OWNER TO ${usuario_resolvedor};

REVOKE CREATE ON SCHEMA equipe FROM ${usuario_resolvedor};

-- O que o papel faz a mais: a conta de cobrança (insere e atualiza só estas colunas), a ativação (recusa) e a leitura da origem e da aprovação (a contagem)
GRANT INSERT (cliente_id, razao_social, documento, email_cobranca, criado_em, atualizado_em), UPDATE (razao_social, documento, atualizado_em), SELECT (cliente_id)
  ON TABLE equipe.conta TO ${usuario_resolvedor};
GRANT UPDATE (nome) ON TABLE public.cliente TO ${usuario_resolvedor};
GRANT SELECT (origem, aprovado_em), UPDATE (recusado_em, motivo_recusa) ON TABLE equipe.ativacao TO ${usuario_resolvedor};

-- Quem executa: só a aplicação (o EXECUTE padrão é de PUBLIC)
REVOKE ALL ON FUNCTION equipe.aprovar_cliente(bigint, bigint, text, text, jsonb, text, text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION equipe.recusar_cliente(bigint, text, text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION equipe.aprovados_desde(timestamptz) FROM PUBLIC;
REVOKE ALL ON FUNCTION equipe.anonimizar_cliente_recusado(bigint) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION equipe.aprovar_cliente(bigint, bigint, text, text, jsonb, text, text, text) TO ${usuario_app};
GRANT EXECUTE ON FUNCTION equipe.recusar_cliente(bigint, text, text, text) TO ${usuario_app};
GRANT EXECUTE ON FUNCTION equipe.aprovados_desde(timestamptz) TO ${usuario_app};
GRANT EXECUTE ON FUNCTION equipe.anonimizar_cliente_recusado(bigint) TO ${usuario_app};
