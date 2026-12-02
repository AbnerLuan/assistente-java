-- Agenda (spec AG3, calendário no painel do cliente): nasce a função de painel 'agenda' (DAG3.1). Todo usuário de cliente (tenant <> 1) que edita atendimento_conversas (Recepção, Gestão, responsável
-- e as grades personalizadas de quem atende conversas) ganha agenda:editar; sem isso o PerfisDaEquipe passaria a ver os usuários de hoje como "personalizado". O cliente 1 (a instalação) não muda.
--
-- Compatível com a imagem anterior: só acrescenta linhas em painel_permissao, e a imagem anterior ignora função que não conhece (Permissoes#efetivas filtra pelo catálogo). A volta de 46 para 45 fica
-- com o elo 46 -> 45 de deploy/vps/atualizar-java.sh.

-- Como na V20 e na V24: o FORCE do RLS vale também para o dono do schema; só nesta transação ele deixa de ser forçado, para a gravação correr em todos os clientes de uma vez (o tenant_id vai explícito).
ALTER TABLE painel_permissao NO FORCE ROW LEVEL SECURITY;

INSERT INTO painel_permissao (tenant_id, usuario_id, funcao, nivel)
SELECT tenant_id, usuario_id, 'agenda', 'editar'
  FROM painel_permissao
 WHERE tenant_id <> 1 AND funcao = 'atendimento_conversas' AND nivel = 'editar'
ON CONFLICT DO NOTHING;

ALTER TABLE painel_permissao FORCE ROW LEVEL SECURITY;
