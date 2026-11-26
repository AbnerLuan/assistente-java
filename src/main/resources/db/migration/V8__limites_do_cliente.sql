-- Limites por cliente (spec F3, F3b, D11, D12, D15). limite_do_cliente guarda o teto de cada cliente (NULL = sem limite; cliente sem linha usa os
-- padrões da configuração, assistente.limites.padrao.*): a aplicação só LÊ (o cliente não sobe o próprio limite; quem grava é o dono por SQL até a F4).
-- aviso_de_limite guarda uma linha por (cliente, tipo, período, limiar) cruzado, e a chave composta faz do INSERT ... ON CONFLICT DO NOTHING a prova de
-- que só um processo avisou (D15); a aplicação lê e insere. As duas tabelas de negócio nascem com tenant_id e a política de isolamento da V5.
--
-- Compatível com a imagem da F3a (V7): só acrescenta tabelas novas (com tenant_id e política, o que a ConferenciaDoIsolamento dela aceita) e índices;
-- nada que ela use muda. A volta de 8 para 7 não tem script (deploy/vps/atualizar-java.sh, tabela de compatibilidade).

CREATE TABLE limite_do_cliente (
  tenant_id             bigint PRIMARY KEY DEFAULT app_cliente_atual() REFERENCES cliente(id),
  mensagens_por_hora    integer CHECK (mensagens_por_hora >= 0),
  custo_ia_mes_usd      numeric(12,4) CHECK (custo_ia_mes_usd >= 0 AND custo_ia_mes_usd <> 'NaN'),
  envio_em_massa_por_dia integer CHECK (envio_em_massa_por_dia >= 0),
  atualizado_em         timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE aviso_de_limite (
  tenant_id bigint NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id),
  tipo      text NOT NULL CHECK (tipo IN ('custo_ia_mes', 'mensagens_por_hora', 'envio_em_massa_dia')),
  periodo   text NOT NULL,
  limiar    integer NOT NULL CHECK (limiar IN (80, 100)),
  valor     numeric(12,4) NOT NULL,
  limite    numeric(12,4) NOT NULL,
  criado_em timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, tipo, periodo, limiar)
);

ALTER TABLE limite_do_cliente ENABLE ROW LEVEL SECURITY;
ALTER TABLE limite_do_cliente FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON limite_do_cliente
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE aviso_de_limite ENABLE ROW LEVEL SECURITY;
ALTER TABLE aviso_de_limite FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON aviso_de_limite
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

-- O ALTER DEFAULT PRIVILEGES da V2 deu tudo às duas: a aplicação só lê o limite, e só lê e insere o aviso
REVOKE ALL ON TABLE limite_do_cliente FROM ${usuario_app};
GRANT SELECT ON TABLE limite_do_cliente TO ${usuario_app};
REVOKE ALL ON TABLE aviso_de_limite FROM ${usuario_app};
GRANT SELECT, INSERT ON TABLE aviso_de_limite TO ${usuario_app};

-- O cliente 1 (PESSOAL e a operação do Deu Retorno) nasce sem limite: produção idêntica. O FORCE vale para o dono, então o cliente da conexão é posto só aqui
SET LOCAL app.tenant_id = '1';
INSERT INTO limite_do_cliente (tenant_id) VALUES (1);

-- O consumo é contado por cliente e por período (custo do mês e mensagens da última hora)
CREATE INDEX ix_uso_cliente_criado ON uso(tenant_id, criado_em);
CREATE INDEX ix_mensagem_enviada_cliente_enviada ON mensagem_enviada(tenant_id, enviada_em);
