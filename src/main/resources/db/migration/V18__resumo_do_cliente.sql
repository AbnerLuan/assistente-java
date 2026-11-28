-- A fotografia dos clientes para a lista da equipe (spec Suporte, S1, D2, D3 e D12; o número V18 é o previsto na ordem de merge, a spec reservava a V30): uma linha por
-- cliente em equipe.resumo_do_cliente, gravada a cada 5 min por FotografiaDosClientes, só com contagens, estados e datas (nunca conteúdo de conversa, telefone nem
-- nome de contato). Fica no schema equipe, FORA de public, com RLS ligada e FORÇADA e a política única camada_da_equipe, sem tenant_id: a coluna cliente_id tem chave
-- estrangeira com ON DELETE CASCADE, então o expurgo do cliente leva a linha junto (D12).
--
-- A aplicação lê, insere e atualiza (a fotografia é um upsert); não apaga. minutos_de_suporte_mes fica em 0 até a S2 (V19); erro_em guarda a hora da última falha da
-- fotografia daquele cliente, sem mensagem.
--
-- Compatível com a imagem anterior: só acrescenta uma tabela do schema equipe (a ConferenciaDoIsolamento dela olha só public). A volta para a anterior não tem script
-- (deploy/vps/atualizar-java.sh, tabela de compatibilidade). A chave assistente.suporte.ativo, desligada, deixa tudo isto parado.

CREATE TABLE equipe.resumo_do_cliente (
  cliente_id             bigint PRIMARY KEY REFERENCES public.cliente (id) ON DELETE CASCADE,
  situacao               text,
  assinatura             text,
  numeros_total          integer,
  numeros_conectados     integer,
  numero_pior_status     text,
  numero_pior_status_em  timestamptz,
  ultima_recebida_em     timestamptz,
  falhas_24h             integer,
  esperando_agora        integer,
  custo_ia_mes_usd       numeric(12,4),
  limite_custo_ia_usd    numeric(12,4),
  custo_ia_percentual    integer,
  inicio_do_teste        date,
  minutos_de_suporte_mes integer NOT NULL DEFAULT 0,
  calculado_em           timestamptz NOT NULL,
  erro_em                timestamptz
);

ALTER TABLE equipe.resumo_do_cliente ENABLE ROW LEVEL SECURITY;
ALTER TABLE equipe.resumo_do_cliente FORCE ROW LEVEL SECURITY;
CREATE POLICY camada_da_equipe ON equipe.resumo_do_cliente
  USING (equipe.app_camada_atual() = 'equipe') WITH CHECK (equipe.app_camada_atual() = 'equipe');

REVOKE ALL ON TABLE equipe.resumo_do_cliente FROM PUBLIC;
REVOKE ALL ON TABLE equipe.resumo_do_cliente FROM ${usuario_app};
GRANT SELECT, INSERT, UPDATE ON TABLE equipe.resumo_do_cliente TO ${usuario_app};
