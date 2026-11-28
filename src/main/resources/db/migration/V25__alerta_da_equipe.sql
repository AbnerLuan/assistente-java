-- Os alertas à equipe por e-mail (spec Suporte, S4, D11 e D12; o número V25 é o da ordem de merge, a spec reservava a V32): uma linha por (cliente, tipo, dia) em
-- equipe.alerta_da_equipe, gravada depois que o e-mail do alerta saiu, para a mesma condição não avisar duas vezes no mesmo dia. Só ids, o tipo e datas: nada de nome,
-- telefone, conversa nem valor. Fica no schema equipe, FORA de public, com RLS ligada e FORÇADA e a política única camada_da_equipe, sem tenant_id: a coluna cliente_id tem
-- chave estrangeira com ON DELETE CASCADE, então o expurgo do cliente leva as linhas junto (D12).
--
-- A aplicação lê e insere; não altera nem apaga (o alerta enviado é um fato).
--
-- Compatível com a imagem anterior: só acrescenta uma tabela do schema equipe (a ConferenciaDoIsolamento dela olha só public). A volta para a anterior não tem script
-- (deploy/vps/atualizar-java.sh, tabela de compatibilidade). A chave assistente.suporte.alertas.ativo, desligada, deixa tudo isto parado.

CREATE TABLE equipe.alerta_da_equipe (
  cliente_id bigint      NOT NULL REFERENCES public.cliente (id) ON DELETE CASCADE,
  tipo       text        NOT NULL CHECK (tipo IN ('numero_desconectado', 'limite_80', 'limite_100', 'fotografia_falhou')),
  dia        date        NOT NULL,
  enviado_em timestamptz NOT NULL,
  PRIMARY KEY (cliente_id, tipo, dia)
);

ALTER TABLE equipe.alerta_da_equipe ENABLE ROW LEVEL SECURITY;
ALTER TABLE equipe.alerta_da_equipe FORCE ROW LEVEL SECURITY;
CREATE POLICY camada_da_equipe ON equipe.alerta_da_equipe
  USING (equipe.app_camada_atual() = 'equipe') WITH CHECK (equipe.app_camada_atual() = 'equipe');

REVOKE ALL ON TABLE equipe.alerta_da_equipe FROM PUBLIC;
REVOKE ALL ON TABLE equipe.alerta_da_equipe FROM ${usuario_app};
GRANT SELECT, INSERT ON TABLE equipe.alerta_da_equipe TO ${usuario_app};
