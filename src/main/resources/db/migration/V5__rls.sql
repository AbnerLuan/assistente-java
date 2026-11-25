-- RLS (spec F2, F2a, D8): cada tabela de negócio só mostra e só aceita as linhas do cliente da conexão (app_cliente_atual(), posta na retirada da
-- conexão). FORCE: vale também para o dono do schema (o Flyway e as migrações de dados definem app.tenant_id antes de mexer em dado). A aplicação
-- não é dona e não tem BYPASSRLS. Superusuário (backup, restauração, contar.sh) passa pelo RLS.
--
-- Sem valor em app.tenant_id, app_cliente_atual() é NULL: a política não devolve linha e o INSERT falha no NOT NULL de tenant_id.

ALTER TABLE admin ENABLE ROW LEVEL SECURITY;
ALTER TABLE admin FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON admin
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE agente ENABLE ROW LEVEL SECURITY;
ALTER TABLE agente FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON agente
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE numero ENABLE ROW LEVEL SECURITY;
ALTER TABLE numero FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON numero
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE conversa ENABLE ROW LEVEL SECURITY;
ALTER TABLE conversa FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON conversa
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE atendimento_pedido ENABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_pedido FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON atendimento_pedido
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE mensagem ENABLE ROW LEVEL SECURITY;
ALTER TABLE mensagem FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON mensagem
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE fato ENABLE ROW LEVEL SECURITY;
ALTER TABLE fato FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON fato
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE perfil ENABLE ROW LEVEL SECURITY;
ALTER TABLE perfil FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON perfil
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE lembrete ENABLE ROW LEVEL SECURITY;
ALTER TABLE lembrete FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON lembrete
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE servico ENABLE ROW LEVEL SECURITY;
ALTER TABLE servico FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON servico
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE uso ENABLE ROW LEVEL SECURITY;
ALTER TABLE uso FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON uso
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE mensagem_enviada ENABLE ROW LEVEL SECURITY;
ALTER TABLE mensagem_enviada FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON mensagem_enviada
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE webhook_evento ENABLE ROW LEVEL SECURITY;
ALTER TABLE webhook_evento FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON webhook_evento
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE bloqueio_contato ENABLE ROW LEVEL SECURITY;
ALTER TABLE bloqueio_contato FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON bloqueio_contato
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE central_lembrete ENABLE ROW LEVEL SECURITY;
ALTER TABLE central_lembrete FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON central_lembrete
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE central_revisao ENABLE ROW LEVEL SECURITY;
ALTER TABLE central_revisao FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON central_revisao
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE painel_usuario ENABLE ROW LEVEL SECURITY;
ALTER TABLE painel_usuario FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON painel_usuario
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE painel_permissao ENABLE ROW LEVEL SECURITY;
ALTER TABLE painel_permissao FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON painel_permissao
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE painel_auditoria ENABLE ROW LEVEL SECURITY;
ALTER TABLE painel_auditoria FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON painel_auditoria
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE assistente_tecnica_mensagem ENABLE ROW LEVEL SECURITY;
ALTER TABLE assistente_tecnica_mensagem FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON assistente_tecnica_mensagem
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE atendimento_config ENABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_config FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON atendimento_config
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE atendimento_conversa ENABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_conversa FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON atendimento_conversa
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE atendimento_evento ENABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_evento FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON atendimento_evento
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE atendimento_comando ENABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_comando FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON atendimento_comando
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE atendimento_envio_lote ENABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_envio_lote FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON atendimento_envio_lote
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE atendimento_envio_item ENABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_envio_item FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON atendimento_envio_item
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

ALTER TABLE atendimento_envio_painel ENABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_envio_painel FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON atendimento_envio_painel
  USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());

-- cliente: cada um enxerga só a própria linha (a aplicação tem só SELECT, V4)
ALTER TABLE cliente ENABLE ROW LEVEL SECURITY;
ALTER TABLE cliente FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_cliente ON cliente
  USING (id = app_cliente_atual()) WITH CHECK (id = app_cliente_atual());
