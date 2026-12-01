-- A marca de "não lida" por pessoa (spec U5, lote 6, U17, D1 e D5): até que mensagem da conversa cada usuário do cliente já leu. Uma linha por (conversa, usuário), gravada quando a pessoa
-- abre a conversa no painel (a leitura do detalhe); a conversa é "não lida" para ela quando há mensagem do contato (papel user) com id maior que lida_ate_mensagem_id (sem linha = nada lido).
-- A equipe Deu Retorno (inclusive o "ver como") não tem usuário no cliente: nunca grava linha aqui, então a leitura dela jamais marca como lida para o cliente.
--
-- Tabela de negócio nova, com tenant_id e a política de isolamento por cliente (RLS ligada e forçada). As chaves estrangeiras são compostas, com ON DELETE CASCADE: apagar a conversa
-- (exclusão do titular, expurgo) ou o usuário leva a marca junto. A aplicação lê, insere, corrige e apaga (o padrão do ALTER DEFAULT PRIVILEGES da V2).
--
-- Compatível com a imagem anterior (V41/V42): só tabela nova e índice; nada que ela use muda. A volta de 43 para 42 fica com o elo 43 -> 42 de deploy/vps/atualizar-java.sh.

CREATE TABLE conversa_leitura (
  tenant_id            bigint      NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id),
  conversa_id          bigint      NOT NULL,
  usuario_id           bigint      NOT NULL,
  lida_ate_mensagem_id bigint      NOT NULL CHECK (lida_ate_mensagem_id >= 0),
  lida_em              timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, conversa_id, usuario_id),
  FOREIGN KEY (tenant_id, conversa_id) REFERENCES conversa(tenant_id, id) ON DELETE CASCADE,
  FOREIGN KEY (tenant_id, usuario_id) REFERENCES painel_usuario(tenant_id, id) ON DELETE CASCADE
);

-- A cascata de apagar o usuário e a consulta "as conversas que esta pessoa já leu" andam pelo usuário
CREATE INDEX ix_conversa_leitura_usuario ON conversa_leitura(tenant_id, usuario_id);

ALTER TABLE conversa_leitura ENABLE ROW LEVEL SECURITY;
ALTER TABLE conversa_leitura FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON conversa_leitura
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());
