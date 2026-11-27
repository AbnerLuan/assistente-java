-- Painel do cliente, fatia P2 (spec P, D6, D14, CAP.16): configurar a IA e Meu WhatsApp. Reservada como V20 (a spec dizia V21; as V17 a V19 são das fatias C2, S1 e S2).
--
--   * painel_do_cliente (tabela de negócio, D14): o que o painel do cliente guarda de cada cliente: quando as instruções da IA foram revisadas pela primeira vez e quando
--     o responsável dispensou os primeiros passos. A aplicação lê, insere e atualiza; nada se apaga.
--   * Migração de dados (D13 da conta, D5): o responsável de cada cliente que não é o da instalação (o primeiro usuário, o de menor id, como a conta C1 define) perde
--     atendimento_config e atendimento_sombra (funções técnicas, que a barreira da D5 já ignora para ele) e ganha cliente_config no maior nível que tinha nas duas (editar se alguma era editar, senão ver). O cliente 1 (a instalação, onde
--     correm o PESSOAL e a operação) não muda.
--
-- Compatível com a imagem anterior (V19): só acrescenta uma tabela de negócio com tenant_id e política (a ConferenciaDoIsolamento da anterior a aceita). A única mudança em
-- dado é a troca de permissões acima: a imagem anterior não conhece cliente_config e ignora a linha, então um responsável de cliente (só os de teste existem) perde
-- Configurar a IA até o reenvio. A volta de 20 para 19 não tem script (deploy/vps/atualizar-java.sh, tabela de compatibilidade).

CREATE TABLE painel_do_cliente (
  tenant_id                        bigint PRIMARY KEY DEFAULT app_cliente_atual() REFERENCES cliente(id),
  instrucoes_revisadas_em          timestamptz,
  primeiros_passos_dispensados_em  timestamptz,
  atualizado_em                    timestamptz NOT NULL DEFAULT now()
);

ALTER TABLE painel_do_cliente ENABLE ROW LEVEL SECURITY;
ALTER TABLE painel_do_cliente FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON painel_do_cliente
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

-- O ALTER DEFAULT PRIVILEGES da V2 deu tudo: a aplicação não apaga a linha
REVOKE ALL ON TABLE painel_do_cliente FROM ${usuario_app};
GRANT SELECT, INSERT, UPDATE ON TABLE painel_do_cliente TO ${usuario_app};

-- As permissões gravadas dos responsáveis (D13 da conta, spec P D5). O FORCE do RLS vale também para o dono do schema, e a lista de clientes (a própria tabela cliente tem RLS)
-- não é visível sem escolher um cliente; então, só nesta transação, o dono deixa de ser forçado nas duas tabelas de permissão e a troca corre em todos os clientes de uma vez
-- (o tenant_id vai explícito). O FORCE volta antes do fim: a migração é uma transação só e o estado final é o de antes.
ALTER TABLE painel_usuario NO FORCE ROW LEVEL SECURITY;
ALTER TABLE painel_permissao NO FORCE ROW LEVEL SECURITY;

WITH responsavel AS (
  SELECT tenant_id, min(id) AS usuario_id FROM painel_usuario WHERE tenant_id <> 1 GROUP BY tenant_id
), trocados AS (
  DELETE FROM painel_permissao p USING responsavel r
   WHERE p.tenant_id = r.tenant_id AND p.usuario_id = r.usuario_id AND p.funcao IN ('atendimento_config', 'atendimento_sombra')
  RETURNING p.tenant_id, p.usuario_id, p.nivel
)
-- O nível novo é o maior que a pessoa já tinha nas duas funções antigas: editar se alguma era editar, senão ver (a troca nunca sobe o privilégio)
INSERT INTO painel_permissao (tenant_id, usuario_id, funcao, nivel)
SELECT tenant_id, usuario_id, 'cliente_config', CASE WHEN bool_or(nivel = 'editar') THEN 'editar' ELSE 'ver' END FROM trocados GROUP BY tenant_id, usuario_id
ON CONFLICT DO NOTHING;

ALTER TABLE painel_usuario FORCE ROW LEVEL SECURITY;
ALTER TABLE painel_permissao FORCE ROW LEVEL SECURITY;
