-- Canal oficial da Meta (spec META, lote 1, D1/D3/D4/D6/D7/D10/D13): a fundação do banco. Só aditiva (a imagem anterior não conhece as colunas nem as tabelas e segue funcionando).
--   * numero.canal ('evolution' padrão | 'meta') e numero.meta_phone_number_id (único): a escolha do canal por número e a chave de resolução do webhook da Meta.
--   * numero_meta (1:1 com numero): as credenciais por cliente; o token só existe cifrado (AES-256-GCM, CifraDaMeta), nunca em claro.
--   * meta_template_estado, meta_status_mensagem, meta_custo_diario: estado dos templates, status dos envios e contagem por categoria.
--   * conversa.ultima_entrada_em: a janela de 24 h (D6).
--   * cliente_do_phone_number_id(text): SECURITY DEFINER, igual à cliente_da_instancia da V6.
-- Toda tabela nova tem tenant_id e a política isolamento_por_cliente (RLS ligada e forçada, como a V37 e a V43).

ALTER TABLE numero ADD COLUMN canal text NOT NULL DEFAULT 'evolution' CHECK (canal IN ('evolution', 'meta'));
ALTER TABLE numero ADD COLUMN meta_phone_number_id text UNIQUE;
ALTER TABLE conversa ADD COLUMN ultima_entrada_em timestamptz;

CREATE TABLE numero_meta (
  tenant_id        bigint      NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id),
  numero_id        bigint      NOT NULL,
  phone_number_id  text        NOT NULL CHECK (char_length(phone_number_id) BETWEEN 1 AND 64),
  waba_id          text        NOT NULL CHECK (char_length(waba_id) BETWEEN 1 AND 64),
  token_cifrado    text        NOT NULL,
  token_expira_em  timestamptz,
  display_phone    text,
  verificado_em    timestamptz,
  criado_em        timestamptz NOT NULL,
  atualizado_em    timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, numero_id),
  FOREIGN KEY (tenant_id, numero_id) REFERENCES numero(tenant_id, id) ON DELETE CASCADE
);

CREATE TABLE meta_template_estado (
  tenant_id     bigint      NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id),
  numero_id     bigint      NOT NULL,
  template      text        NOT NULL CHECK (char_length(template) BETWEEN 1 AND 100),
  idioma        text        NOT NULL DEFAULT 'pt_BR',
  estado        text        NOT NULL CHECK (estado IN ('PENDING', 'APPROVED', 'REJECTED', 'PAUSED', 'DISABLED')),
  atualizado_em timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, numero_id, template, idioma),
  FOREIGN KEY (tenant_id, numero_id) REFERENCES numero(tenant_id, id) ON DELETE CASCADE
);

CREATE TABLE meta_status_mensagem (
  tenant_id   bigint      NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id),
  numero_id   bigint      NOT NULL,
  wa_msg_id   text        NOT NULL,
  status      text        NOT NULL CHECK (status IN ('sent', 'delivered', 'read', 'failed')),
  codigo_erro integer,
  recebido_em timestamptz NOT NULL,
  PRIMARY KEY (tenant_id, numero_id, wa_msg_id, status),
  FOREIGN KEY (tenant_id, numero_id) REFERENCES numero(tenant_id, id) ON DELETE CASCADE
);

CREATE TABLE meta_custo_diario (
  tenant_id  bigint  NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id),
  numero_id  bigint  NOT NULL,
  dia        date    NOT NULL,
  categoria  text    NOT NULL CHECK (char_length(categoria) BETWEEN 1 AND 40),
  quantidade integer NOT NULL DEFAULT 0 CHECK (quantidade >= 0),
  PRIMARY KEY (tenant_id, numero_id, dia, categoria),
  FOREIGN KEY (tenant_id, numero_id) REFERENCES numero(tenant_id, id) ON DELETE CASCADE
);

ALTER TABLE numero_meta ENABLE ROW LEVEL SECURITY;
ALTER TABLE numero_meta FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON numero_meta
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());
ALTER TABLE meta_template_estado ENABLE ROW LEVEL SECURITY;
ALTER TABLE meta_template_estado FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON meta_template_estado
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());
ALTER TABLE meta_status_mensagem ENABLE ROW LEVEL SECURITY;
ALTER TABLE meta_status_mensagem FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON meta_status_mensagem
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());
ALTER TABLE meta_custo_diario ENABLE ROW LEVEL SECURITY;
ALTER TABLE meta_custo_diario FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON meta_custo_diario
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

-- Trocar o dono de uma função exige que o novo dono tenha CREATE no schema: só durante esta migração (como a V6)
GRANT USAGE, CREATE ON SCHEMA public TO ${usuario_resolvedor};

-- Resolução do cliente pelo webhook da Meta (antes de haver cliente na conexão): mesma forma e mesmo dono da cliente_da_instancia (V6)
CREATE FUNCTION cliente_do_phone_number_id(p_phone_number_id text) RETURNS bigint LANGUAGE sql STABLE SECURITY DEFINER
  SET search_path = pg_catalog, pg_temp
  AS $$ SELECT tenant_id FROM public.numero WHERE meta_phone_number_id = p_phone_number_id $$;
ALTER FUNCTION cliente_do_phone_number_id(text) OWNER TO ${usuario_resolvedor};
REVOKE ALL ON FUNCTION cliente_do_phone_number_id(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION cliente_do_phone_number_id(text) TO ${usuario_app};
GRANT SELECT (meta_phone_number_id) ON numero TO ${usuario_resolvedor};
REVOKE CREATE ON SCHEMA public FROM ${usuario_resolvedor};
