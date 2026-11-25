-- A volta da F2a (spec F2, F2a escopo 8). MANUAL, com o ok do dono; nunca roda no deploy nem no cron.
--
-- Para a imagem ANTERIOR à F2a (a da F1c: schema V3, sem tenant_id nem RLS) rodar sobre o schema que a V4 e a V5 deixaram. Rode como o DONO do
-- schema, no banco da instalação, com a aplicação parada e DEPOIS de ter posto a imagem anterior como a atual:
--
--   docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U <dono> -d <banco> < deploy/vps/voltar-f2a.sql
--
-- O que faz (tudo numa transação):
--   1. desliga o RLS das 27 tabelas de negócio e de cliente (a imagem anterior não põe app.tenant_id: com o RLS ligado leria zero linha);
--   2. volta o DEFAULT de tenant_id para 1 (a imagem anterior insere sem a coluna; app_cliente_atual() sem valor seria NULL e o NOT NULL recusaria);
--   3. recria as chaves únicas que a imagem anterior usa como alvo do ON CONFLICT e como regra (sem tenant_id): válidas SÓ com um cliente.
-- As colunas tenant_id, as chaves compostas, a tabela cliente e o histórico do Flyway (V4 e V5 aplicadas) ficam: a imagem anterior ignora migrações
-- aplicadas que não conhece ("future" é o padrão do Flyway) e as FKs compostas aceitam o tenant_id 1 de todas as linhas.
--
-- ATENÇÃO:
--   * Só vale com UM cliente (o 1, o da instalação): é o caso dos dois bancos de produção. Com um segundo cliente com dados, as chaves da etapa 3
--     podem falhar (nome de agente repetido, por exemplo) e a transação inteira volta atrás: nada muda.
--   * Para ir de novo à F2a depois desta volta, restaure o backup anterior à V4 ou desfaça o schema por uma spec: a V4 não roda sobre este estado.
--   * Não apaga dado nenhum. Pode rodar de novo (idempotente). Os índices volta_f2a_* são a marca: a aplicação nova recusa subir com eles (ConferenciaDoIsolamento).

BEGIN;

-- 1. RLS desligado (sem FORCE): a imagem anterior volta a ver tudo
ALTER TABLE admin NO FORCE ROW LEVEL SECURITY;
ALTER TABLE agente NO FORCE ROW LEVEL SECURITY;
ALTER TABLE numero NO FORCE ROW LEVEL SECURITY;
ALTER TABLE conversa NO FORCE ROW LEVEL SECURITY;
ALTER TABLE atendimento_pedido NO FORCE ROW LEVEL SECURITY;
ALTER TABLE mensagem NO FORCE ROW LEVEL SECURITY;
ALTER TABLE fato NO FORCE ROW LEVEL SECURITY;
ALTER TABLE perfil NO FORCE ROW LEVEL SECURITY;
ALTER TABLE lembrete NO FORCE ROW LEVEL SECURITY;
ALTER TABLE servico NO FORCE ROW LEVEL SECURITY;
ALTER TABLE uso NO FORCE ROW LEVEL SECURITY;
ALTER TABLE mensagem_enviada NO FORCE ROW LEVEL SECURITY;
ALTER TABLE webhook_evento NO FORCE ROW LEVEL SECURITY;
ALTER TABLE bloqueio_contato NO FORCE ROW LEVEL SECURITY;
ALTER TABLE central_lembrete NO FORCE ROW LEVEL SECURITY;
ALTER TABLE central_revisao NO FORCE ROW LEVEL SECURITY;
ALTER TABLE painel_usuario NO FORCE ROW LEVEL SECURITY;
ALTER TABLE painel_permissao NO FORCE ROW LEVEL SECURITY;
ALTER TABLE painel_auditoria NO FORCE ROW LEVEL SECURITY;
ALTER TABLE assistente_tecnica_mensagem NO FORCE ROW LEVEL SECURITY;
ALTER TABLE atendimento_config NO FORCE ROW LEVEL SECURITY;
ALTER TABLE atendimento_conversa NO FORCE ROW LEVEL SECURITY;
ALTER TABLE atendimento_evento NO FORCE ROW LEVEL SECURITY;
ALTER TABLE atendimento_comando NO FORCE ROW LEVEL SECURITY;
ALTER TABLE atendimento_envio_lote NO FORCE ROW LEVEL SECURITY;
ALTER TABLE atendimento_envio_item NO FORCE ROW LEVEL SECURITY;
ALTER TABLE atendimento_envio_painel NO FORCE ROW LEVEL SECURITY;
ALTER TABLE cliente NO FORCE ROW LEVEL SECURITY;

ALTER TABLE admin DISABLE ROW LEVEL SECURITY;
ALTER TABLE agente DISABLE ROW LEVEL SECURITY;
ALTER TABLE numero DISABLE ROW LEVEL SECURITY;
ALTER TABLE conversa DISABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_pedido DISABLE ROW LEVEL SECURITY;
ALTER TABLE mensagem DISABLE ROW LEVEL SECURITY;
ALTER TABLE fato DISABLE ROW LEVEL SECURITY;
ALTER TABLE perfil DISABLE ROW LEVEL SECURITY;
ALTER TABLE lembrete DISABLE ROW LEVEL SECURITY;
ALTER TABLE servico DISABLE ROW LEVEL SECURITY;
ALTER TABLE uso DISABLE ROW LEVEL SECURITY;
ALTER TABLE mensagem_enviada DISABLE ROW LEVEL SECURITY;
ALTER TABLE webhook_evento DISABLE ROW LEVEL SECURITY;
ALTER TABLE bloqueio_contato DISABLE ROW LEVEL SECURITY;
ALTER TABLE central_lembrete DISABLE ROW LEVEL SECURITY;
ALTER TABLE central_revisao DISABLE ROW LEVEL SECURITY;
ALTER TABLE painel_usuario DISABLE ROW LEVEL SECURITY;
ALTER TABLE painel_permissao DISABLE ROW LEVEL SECURITY;
ALTER TABLE painel_auditoria DISABLE ROW LEVEL SECURITY;
ALTER TABLE assistente_tecnica_mensagem DISABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_config DISABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_conversa DISABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_evento DISABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_comando DISABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_envio_lote DISABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_envio_item DISABLE ROW LEVEL SECURITY;
ALTER TABLE atendimento_envio_painel DISABLE ROW LEVEL SECURITY;
ALTER TABLE cliente DISABLE ROW LEVEL SECURITY;

-- 2. DEFAULT 1: o cliente da instalação, que é o único
ALTER TABLE admin ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE agente ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE numero ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE conversa ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE atendimento_pedido ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE mensagem ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE fato ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE perfil ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE lembrete ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE servico ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE uso ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE mensagem_enviada ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE webhook_evento ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE bloqueio_contato ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE central_lembrete ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE central_revisao ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE painel_usuario ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE painel_permissao ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE painel_auditoria ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE assistente_tecnica_mensagem ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE atendimento_config ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE atendimento_conversa ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE atendimento_evento ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE atendimento_comando ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE atendimento_envio_lote ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE atendimento_envio_item ALTER COLUMN tenant_id SET DEFAULT 1;
ALTER TABLE atendimento_envio_painel ALTER COLUMN tenant_id SET DEFAULT 1;

-- 3. As chaves únicas de antes (alvos do ON CONFLICT e regras da imagem anterior), só válidas com um cliente. Se um deles falhar (dado de um segundo
--    cliente), a transação inteira volta atrás.
CREATE UNIQUE INDEX IF NOT EXISTS volta_f2a_admin_jid ON admin (jid);
CREATE UNIQUE INDEX IF NOT EXISTS volta_f2a_agente_nome ON agente (nome);
CREATE UNIQUE INDEX IF NOT EXISTS volta_f2a_servico_nome ON servico (nome);
CREATE UNIQUE INDEX IF NOT EXISTS volta_f2a_central_lembrete ON central_lembrete (pendencia_id, lembrar_em);
CREATE UNIQUE INDEX IF NOT EXISTS volta_f2a_central_revisao ON central_revisao (competencia, gerada_em);
CREATE UNIQUE INDEX IF NOT EXISTS volta_f2a_envio_lote_chave ON atendimento_envio_lote (chave);
CREATE UNIQUE INDEX IF NOT EXISTS volta_f2a_envio_painel_chave ON atendimento_envio_painel (chave);
CREATE UNIQUE INDEX IF NOT EXISTS volta_f2a_config_um_comandos ON atendimento_config (papel) WHERE papel = 'comandos';
CREATE UNIQUE INDEX IF NOT EXISTS volta_f2a_numero_principal ON numero (principal) WHERE principal;

COMMIT;
