-- O nome do cliente aprovado (spec Q1, A1): o cliente nasce com o nome da PESSOA (o do Google ou o digitado no cadastro) e o painel mostrava "abner santos" no lugar da clínica.
-- Na aprovação, a equipe passa a nome do cliente o "nome da clínica" do formulário de ativação.
--
--   * equipe.nomear_cliente_da_clinica(bigint, text): só na camada da equipe, só para cliente ATIVO de autocadastro com a aprovação gravada em equipe.ativacao (o cliente criado pela
--     equipe, origem 'equipe', mantém o nome que a equipe deu), com o nome já aparado e não vazio. Verdadeiro se trocou. Clientes que já existem não são tocados (sem migração de dados).
--
-- Compatível com a imagem anterior (V31 e antes): só acrescenta uma função que ela não chama. A volta de 32 para 31 não tem script (deploy/vps/atualizar-java.sh, tabela de
-- compatibilidade). O papel assistente_resolvedor já tem UPDATE (nome) em cliente (V22) e SELECT (origem, aprovado_em) em equipe.ativacao (V22).

-- O novo dono da função precisa de CREATE no schema só enquanto o ALTER ... OWNER roda (como na V22)
GRANT USAGE, CREATE ON SCHEMA equipe TO ${usuario_resolvedor};

CREATE FUNCTION equipe.nomear_cliente_da_clinica(p_cliente bigint, p_nome text) RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
DECLARE
  v_nome text := btrim(regexp_replace(coalesce(p_nome, ''), '\s+', ' ', 'g'));
BEGIN
  IF equipe.app_camada_atual() IS DISTINCT FROM 'equipe' OR p_cliente IS NULL OR v_nome = '' THEN
    RETURN false;
  END IF;
  UPDATE public.cliente SET nome = left(v_nome, 120)
    WHERE id = p_cliente AND situacao = 'ativo'
      AND EXISTS (SELECT 1 FROM equipe.ativacao a
                  WHERE a.cliente_id = p_cliente AND a.origem = 'autocadastro' AND a.aprovado_em IS NOT NULL);
  RETURN FOUND;
END
$$;

ALTER FUNCTION equipe.nomear_cliente_da_clinica(bigint, text) OWNER TO ${usuario_resolvedor};

REVOKE CREATE ON SCHEMA equipe FROM ${usuario_resolvedor};

REVOKE ALL ON FUNCTION equipe.nomear_cliente_da_clinica(bigint, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION equipe.nomear_cliente_da_clinica(bigint, text) TO ${usuario_app};
