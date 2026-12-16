-- O cartão no teste pelo checkout recorrente do Asaas e o anual em 12x no cartão (spec AS, DAS.2 e DAS.4): a assinatura guarda o checkout (id, link e validade) e o parcelamento do
-- Asaas (installment), e a periodicidade ganha 'anual_parcelado'. Só colunas anuláveis e um CHECK alargado: a imagem anterior ignora as colunas e segue funcionando (mesma regra das
-- V29 e V53). O preço do plano (equipe.preco_do_plano) continua mensal ou anual: o anual parcelado usa o preço anual da assinatura e o parcelamento do plano (V53).
ALTER TABLE equipe.assinatura
  ADD COLUMN asaas_checkout_id     text UNIQUE,
  ADD COLUMN checkout_link         text,
  ADD COLUMN checkout_expira_em    timestamptz,
  ADD COLUMN asaas_parcelamento_id text UNIQUE,
  ADD COLUMN asaas_checkouts_anteriores text[],
  ADD COLUMN asaas_duplicada_id text;
ALTER TABLE equipe.assinatura DROP CONSTRAINT assinatura_periodicidade_check;
ALTER TABLE equipe.assinatura ADD CONSTRAINT assinatura_periodicidade_check CHECK (periodicidade IN ('mensal', 'anual', 'anual_parcelado'));
COMMENT ON COLUMN equipe.assinatura.asaas_checkout_id IS 'checkout recorrente do Asaas (cartão no teste, spec AS DAS.2); a ligação acontece no SUBSCRIPTION_CREATED com este checkoutSession';
COMMENT ON COLUMN equipe.assinatura.asaas_checkouts_anteriores IS 'ids dos checkouts anteriores ao atual (link vencido, depois outro gerado): se o cliente pagou o antigo, o SUBSCRIPTION_CREATED dele ainda liga a assinatura';
COMMENT ON COLUMN equipe.assinatura.asaas_duplicada_id IS 'assinatura do Asaas criada por um checkout nosso depois de a cobrança já estar ligada a outra: cancelada no Asaas pela régua até dar certo (sem cobrança em dobro)';
COMMENT ON COLUMN equipe.assinatura.asaas_parcelamento_id IS 'installment do Asaas do anual parcelado no cartão (spec AS DAS.4)';

-- Os fatos da cobrança (V54) com o parcelamento do anual no cartão (o id do parcelamento e o parcelamento do plano) (mesma assinatura e mesmo dono; a imagem anterior ignora a chave nova)
CREATE OR REPLACE FUNCTION equipe.fatos_da_cobranca(p_cliente bigint) RETURNS jsonb LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$
  SELECT CASE WHEN p_cliente IS NOT NULL AND (coalesce(equipe.app_camada_atual() = 'equipe', false) OR coalesce(p_cliente = public.app_cliente_atual(), false)) THEN (
      SELECT jsonb_build_object(
        'assinatura', jsonb_build_object(
          'id', a.id, 'cliente_id', a.cliente_id, 'plano_codigo', p.codigo, 'plano_nome', p.nome, 'periodicidade', a.periodicidade, 'estado', a.estado,
          'teste_ate', a.teste_ate, 'suspensa_por', a.suspensa_por, 'cancelar_em', a.cancelar_em, 'cancelada_em', a.cancelada_em, 'preco_id', a.preco_id,
          'reajuste_preco_id', a.reajuste_preco_id, 'reajuste_em', a.reajuste_em, 'asaas_assinatura_id', a.asaas_assinatura_id, 'forma', a.forma,
          'valor_no_asaas_centavos', a.valor_no_asaas_centavos, 'cartao_confirmado_em', a.cartao_confirmado_em, 'criado_em', a.criado_em, 'asaas_parcelamento_id', a.asaas_parcelamento_id,
          'anual_parcelas', p.anual_parcelas, 'anual_parcela_centavos', p.anual_parcela_centavos,
          'conta_de_teste', coalesce((SELECT t.conta_de_teste FROM equipe.ativacao t WHERE t.cliente_id = a.cliente_id), false),
          'preco_valor_centavos', (SELECT x.valor_centavos FROM equipe.preco_do_plano x WHERE x.id = a.preco_id),
          'reajuste_valor_centavos', (SELECT x.valor_centavos FROM equipe.preco_do_plano x WHERE x.id = a.reajuste_preco_id)),
        'pagamentos', (SELECT coalesce(jsonb_agg(jsonb_build_object('id', g.id, 'vencimento', g.vencimento, 'valor_centavos', g.valor_centavos, 'forma', g.forma,
            'estado', g.estado, 'pago_em', g.pago_em, 'link_fatura', g.link_fatura, 'asaas_cobranca_id', g.asaas_cobranca_id,
            'asaas_assinatura_id', g.asaas_assinatura_id) ORDER BY g.vencimento DESC, g.id DESC), '[]'::jsonb) FROM equipe.pagamento g WHERE g.assinatura_id = a.id),
        'condicoes', (SELECT coalesce(jsonb_agg(jsonb_build_object('id', c.id, 'tipo', c.tipo, 'valor', c.valor, 'inicio', c.inicio, 'fim', c.fim,
            'encerrada_em', c.encerrada_em) ORDER BY c.id), '[]'::jsonb) FROM equipe.condicao_comercial c WHERE c.assinatura_id = a.id))
      FROM equipe.assinatura a JOIN equipe.plano p ON p.id = a.plano_id
      WHERE a.cliente_id = p_cliente
      ORDER BY (a.estado <> 'cancelada') DESC, a.id DESC LIMIT 1)
    ELSE NULL END
$$;
