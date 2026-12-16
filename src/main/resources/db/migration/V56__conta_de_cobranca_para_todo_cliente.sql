-- AS2 (conta de cobrança para todo cliente): equipe.gravar_dados_cadastrais (V33) passa a criar a linha de equipe.conta quando ela não existe (cliente criado pela equipe), e o backfill
-- cria a linha dos clientes que já têm dados vigentes e não têm conta. Só a função muda (mesma assinatura, dono e concessões da V33, que CREATE OR REPLACE preserva): a imagem anterior
-- roda sobre a V56 e as linhas novas são do mesmo formato.
CREATE OR REPLACE FUNCTION equipe.gravar_dados_cadastrais(p_cliente bigint, p_dados jsonb, p_base integer, p_tipo text, p_id bigint, p_momento timestamptz) RETURNS jsonb
    LANGUAGE plpgsql SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
DECLARE
  v_camada boolean := coalesce(equipe.app_camada_atual() = 'equipe', false);
  v_atual  equipe.dados_cadastrais;
  v_novo   equipe.dados_cadastrais;
  v_versao integer;
  v_conta_doc text;
BEGIN
  IF p_cliente IS NULL OR p_dados IS NULL OR p_momento IS NULL
     OR NOT ((p_tipo = 'cliente' AND NOT v_camada AND p_cliente = public.app_cliente_atual()) OR (p_tipo = 'equipe' AND v_camada))
     OR NOT EXISTS (SELECT 1 FROM public.cliente WHERE id = p_cliente) THEN
    RETURN jsonb_build_object('resultado', 'negada');
  END IF;
  SELECT * INTO v_atual FROM equipe.dados_cadastrais WHERE cliente_id = p_cliente ORDER BY versao DESC LIMIT 1;
  v_novo := jsonb_populate_record(NULL::equipe.dados_cadastrais, p_dados);
  -- D6: a trava olha a versão vigente E a conta de cobrança (se a equipe apagou o documento da ficha, a conta ainda guarda o que vale)
  SELECT documento INTO v_conta_doc FROM equipe.conta WHERE cliente_id = p_cliente;
  IF p_tipo = 'cliente'
     AND ((v_atual.tipo_pessoa IS NOT NULL AND v_novo.tipo_pessoa IS DISTINCT FROM v_atual.tipo_pessoa)
          OR (v_atual.documento IS NOT NULL AND v_novo.documento IS DISTINCT FROM v_atual.documento)
          OR (v_conta_doc IS NOT NULL AND ((v_novo.documento IS NOT NULL AND v_novo.documento <> v_conta_doc)
              OR (v_novo.tipo_pessoa IS NOT NULL AND v_novo.tipo_pessoa IS DISTINCT FROM v_atual.tipo_pessoa
                  AND v_novo.tipo_pessoa IS DISTINCT FROM CASE length(v_conta_doc) WHEN 11 THEN 'fisica' WHEN 14 THEN 'juridica' END))))
     AND EXISTS (SELECT 1 FROM equipe.pagamento g WHERE g.cliente_id = p_cliente AND g.estado = 'pago') THEN
    RETURN jsonb_build_object('resultado', 'bloqueada');
  END IF;
  BEGIN
    v_versao := equipe.inserir_versao_dos_dados(p_cliente, p_dados, p_base, p_tipo, p_id, CASE p_tipo WHEN 'cliente' THEN 'painel' ELSE 'equipe' END, p_momento);
  EXCEPTION WHEN unique_violation THEN
    RETURN jsonb_build_object('resultado', 'conflito');
  END;
  IF v_versao = -1 THEN
    RETURN jsonb_build_object('resultado', 'conflito');
  END IF;
  IF v_versao = 0 THEN
    RETURN jsonb_build_object('resultado', 'sem_mudanca', 'versao', coalesce(v_atual.versao, 0));
  END IF;
  -- D8: equipe.conta segue sendo o registro de cobrança; a cópia da versão vigente, na mesma transação (o que a versão deixou vazio não apaga o que a conta já tem)
  UPDATE equipe.conta SET razao_social = coalesce(nullif(v_novo.nome_legal, ''), razao_social), documento = coalesce(nullif(v_novo.documento, ''), documento),
      email_cobranca = coalesce(nullif(v_novo.email_fiscal, ''), email_cobranca), atualizado_em = p_momento
    WHERE cliente_id = p_cliente;
  -- AS2 (DAS2.1): o cliente criado pela equipe não tem linha em equipe.conta (só a aprovação a criava); sem ela a ligação no Asaas recusava para sempre.
  -- Só nasce com razão social, documento e e-mail TODOS preenchidos: conta com '' seria lida como dado real (a aprovação só atualiza a conta que existe, a trava D6 compara o documento
  -- vazio, o aviso mandaria para ''). Ficha incompleta não cria; a aprovação continua criando como antes
  IF NOT FOUND AND coalesce(v_novo.nome_legal, '') <> '' AND coalesce(v_novo.documento, '') <> '' AND coalesce(v_novo.email_fiscal, '') <> '' THEN
    INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, criado_em, atualizado_em)
      VALUES (p_cliente, v_novo.nome_legal, v_novo.documento, v_novo.email_fiscal, p_momento, p_momento);
  END IF;
  RETURN jsonb_build_object('resultado', 'gravada', 'versao', v_versao);
END
$$;

-- DAS2.2: o backfill, idempotente e só da versão vigente completa (os três preenchidos). A camada da equipe abre só nesta transação (o RLS forçado vale para o dono), como na carga inicial da V33
SELECT set_config('app.camada', 'equipe', true);
INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, criado_em, atualizado_em)
  SELECT d.cliente_id, d.nome_legal, d.documento, d.email_fiscal, now(), now()
    FROM equipe.dados_cadastrais d
    WHERE d.versao = (SELECT max(v.versao) FROM equipe.dados_cadastrais v WHERE v.cliente_id = d.cliente_id)
      AND coalesce(d.nome_legal, '') <> '' AND coalesce(d.documento, '') <> '' AND coalesce(d.email_fiscal, '') <> ''
      AND NOT EXISTS (SELECT 1 FROM equipe.conta c WHERE c.cliente_id = d.cliente_id);
SELECT set_config('app.camada', '', true);
