-- X, lote 2 (DXL2.2): as etapas da ativação que a equipe confere ou combina com o cliente (serviços conferidos; conversa de ativação, com data e hora).
-- O resto da lista do Início do cliente se calcula dos fatos (cadastro aprovado, número conectado, modo do número). Só aditiva: a imagem anterior não lê a tabela.
-- O cliente só lê; quem grava é a rota da equipe, de dentro do cliente (o RLS vale como nas outras tabelas).
CREATE TABLE ativacao_etapa (
  tenant_id      bigint      NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id),
  etapa          text        NOT NULL CHECK (etapa IN ('servicos_conferidos', 'conversa_de_ativacao')),
  estado         text        NOT NULL CHECK (estado IN ('falta', 'andamento', 'feito')),
  marcada_para   timestamptz,
  atualizado_em  timestamptz NOT NULL,
  atualizado_por bigint,
  PRIMARY KEY (tenant_id, etapa),
  -- a data combinada é só da conversa de ativação
  CONSTRAINT ativacao_etapa_data_so_da_conversa CHECK (marcada_para IS NULL OR etapa = 'conversa_de_ativacao')
);

ALTER TABLE ativacao_etapa ENABLE ROW LEVEL SECURITY;
ALTER TABLE ativacao_etapa FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON ativacao_etapa USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());
