-- Números que a IA não responde (spec G, entrega G3; o número V35 é o reservado à G: a V33 é da D e a V34 da I1).
--
--   * contato_ignorado: um contato marcado "IA não responde" para um número conectado. A mensagem dele continua chegando e aparece em Conversas, mas a IA não responde
--     (nada mais muda). `contato` é só dígitos com DDI ou, quando o WhatsApp não expõe o telefone, o identificador "<id>@lid". `apelido` é opcional (até 60 caracteres).
--     Única por (número, contato). A aplicação lê, inclui e apaga; a marca nunca se corrige (para trocar o apelido, remove e inclui de novo).
--
-- Compatível com a imagem anterior (V32): só uma tabela nova, com tenant_id e a política padrão; nada que ela use muda. A volta de 35 para 32 não tem script
-- (deploy/vps/atualizar-java.sh, tabela de compatibilidade).

CREATE TABLE contato_ignorado (
  tenant_id  bigint NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id),
  numero_id  bigint NOT NULL,
  contato    text NOT NULL CHECK (contato ~ '^[0-9]{8,20}$' OR contato ~ '^[0-9]{1,30}@lid$'),
  apelido    text CHECK (apelido IS NULL OR char_length(apelido) BETWEEN 1 AND 60),
  criado_em  timestamptz NOT NULL,
  criado_por text NOT NULL,
  PRIMARY KEY (tenant_id, numero_id, contato),
  CONSTRAINT contato_ignorado_numero_id_fkey FOREIGN KEY (tenant_id, numero_id) REFERENCES numero(tenant_id, id) ON DELETE CASCADE
);

ALTER TABLE contato_ignorado ENABLE ROW LEVEL SECURITY;
ALTER TABLE contato_ignorado FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON contato_ignorado
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

-- O ALTER DEFAULT PRIVILEGES da V2 deu tudo: a marca não se corrige pela aplicação
REVOKE ALL ON TABLE contato_ignorado FROM ${usuario_app};
GRANT SELECT, INSERT, DELETE ON TABLE contato_ignorado TO ${usuario_app};
