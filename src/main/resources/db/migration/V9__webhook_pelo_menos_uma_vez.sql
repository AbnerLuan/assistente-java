-- Webhook "pelo menos uma vez" (spec F3, F3c, D16 e D17): o evento de mensagem é gravado em webhook_evento antes do 200 (estado 'recebido', com o corpo)
-- e marcado 'tratado' só depois de tratado; o reprocesso retoma o que ficou 'recebido'. A mensagem recebida do ATENDIMENTO passa a ter um ponto de
-- idempotência (índice único parcial), para o reprocesso não gravá-la duas vezes (garantia 6).
--
-- Compatível com a imagem da F3b (V8): só acrescenta colunas com DEFAULT, um índice parcial novo e um índice único que o código antigo já respeita
-- (ele nunca grava dois 'user'/'atendente' com o mesmo wa_msg_id na conversa). O DEFAULT 'tratado' faz o INSERT de três colunas da imagem anterior
-- continuar certo. A volta de 9 para 8 não tem script (deploy/vps/atualizar-java.sh, tabela de compatibilidade); os 'recebido' pendentes são perdidos
-- por ela, como antes da F3c (runbook).

-- Falha alto (sem apagar nada) se já há duplicata do que o índice único vai garantir. O RLS é forçado também para o dono do schema: sem cliente em
-- app.tenant_id esta conferência não veria linha nenhuma, então conta cliente a cliente (o limite é a sequência do id) e devolve o valor de antes.
-- Só a contagem vai para a mensagem: nunca o conteúdo nem o wa_msg_id.
DO $$
DECLARE
  anterior text := current_setting('app.tenant_id', true);
  ultimo bigint;
  cliente bigint;
  duplicadas bigint := 0;
  neste bigint;
BEGIN
  SELECT last_value INTO ultimo FROM cliente_id_seq;
  FOR cliente IN 1..greatest(ultimo, 1) LOOP
    PERFORM set_config('app.tenant_id', cliente::text, true);
    SELECT count(*) INTO neste FROM (
      SELECT 1 FROM mensagem WHERE wa_msg_id IS NOT NULL AND papel IN ('user', 'atendente')
      GROUP BY tenant_id, conversa_id, papel, wa_msg_id HAVING count(*) > 1) d;
    duplicadas := duplicadas + neste;
  END LOOP;
  PERFORM set_config('app.tenant_id', coalesce(anterior, ''), true);
  IF duplicadas > 0 THEN
    RAISE EXCEPTION 'V9: % grupo(s) de mensagem com o mesmo (cliente, conversa, papel, wa_msg_id): resolva as duplicatas antes (nada foi apagado)', duplicadas;
  END IF;
END
$$;

ALTER TABLE webhook_evento
  ADD COLUMN estado text NOT NULL DEFAULT 'tratado' CHECK (estado IN ('recebido', 'tratado', 'falhou')),
  ADD COLUMN corpo jsonb,
  ADD COLUMN tentativas integer NOT NULL DEFAULT 0,
  ADD COLUMN tentativa_em timestamptz;

-- O nome ix_webhook_evento_recebido já é do índice por recebido_em (V1): este leva o nome do que ele serve
CREATE INDEX ix_webhook_evento_pendente ON webhook_evento (tenant_id, tentativa_em) WHERE estado = 'recebido';

CREATE UNIQUE INDEX ux_mensagem_wa_msg_id ON mensagem (tenant_id, conversa_id, papel, wa_msg_id)
  WHERE wa_msg_id IS NOT NULL AND papel IN ('user', 'atendente');
