-- Valor médio de uma avaliação (spec R, fatia R3, D7 e D8; o número V26 é o da ordem de merge, a spec reservava a V34): a conta em reais do relatório do dia 20 e da
-- prévia usa o valor que a clínica informou (avaliações marcadas × valor médio). Uma linha por cliente; o relatório emitido guarda o valor usado na hora, então
-- trocar o valor aqui nunca muda um relatório já emitido.
--
-- valor_medio_centavos: 1 a 10.000.000 (R$ 0,01 a R$ 100.000,00), inteiro: nunca ponto flutuante para dinheiro.
-- A aplicação lê, insere e atualiza; não apaga (a configuração só cai com o cliente).
--
-- Compatível com a imagem anterior: só uma tabela nova, com tenant_id e a política padrão; nada que ela use muda. A volta para a anterior não tem script
-- (deploy/vps/atualizar-java.sh, tabela de compatibilidade). A chave assistente.relatorios.conta-em-reais.ativo, desligada, deixa tudo isto parado.

CREATE TABLE relatorio_config (
  tenant_id            bigint NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id),
  valor_medio_centavos bigint NOT NULL CHECK (valor_medio_centavos BETWEEN 1 AND 10000000),
  atualizado_em        timestamptz NOT NULL,
  atualizado_por       text NOT NULL,
  PRIMARY KEY (tenant_id)
);

ALTER TABLE relatorio_config ENABLE ROW LEVEL SECURITY;
ALTER TABLE relatorio_config FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON relatorio_config
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

-- O ALTER DEFAULT PRIVILEGES da V2 deu tudo: a configuração não se apaga pela aplicação
REVOKE ALL ON TABLE relatorio_config FROM ${usuario_app};
GRANT SELECT, INSERT, UPDATE ON TABLE relatorio_config TO ${usuario_app};
