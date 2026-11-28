-- Painel do cliente, fatia P4 (spec P, D16, CAP.21 e CAP.22): a equipe da clínica. Reservada como V23 na spec; entra como V24 porque a V23 é da P3 (os números das specs são reserva).
--
--   * limite_do_cliente.usuarios: quantos usuários o cliente pode ter (D16). NULL ou sem linha = o padrão da configuração (assistente.limites.padrao.usuarios), como numeros (V14).
--     O cliente da instalação (o 1) não passa pelo teto. A aplicação só lê; quem grava é a equipe.
--   * Migração de dados: o responsável de cada cliente que não é o da instalação (quem tem atendimento_exclusao editar, que só ele recebe) ganha cliente_equipe editar, a função
--     nova que abre /api/cliente/usuarios. Quem já tem não muda (ON CONFLICT DO NOTHING). O cliente 1 não muda.
--
-- Compatível com a imagem anterior (V23): só acrescenta uma coluna anulável e linhas de permissão. A imagem anterior não conhece cliente_equipe e ignora a linha (função fora do
-- catálogo não vale). A volta de 24 para 23 não tem script (deploy/vps/atualizar-java.sh, tabela de compatibilidade).

ALTER TABLE limite_do_cliente ADD COLUMN usuarios integer CHECK (usuarios >= 0);

-- Como na V20: o FORCE do RLS vale também para o dono do schema, e a lista de clientes não é visível sem escolher um cliente; só nesta transação o dono deixa de ser forçado nas
-- duas tabelas de permissão, para a troca correr em todos os clientes de uma vez (o tenant_id vai explícito). O FORCE volta antes do fim.
ALTER TABLE painel_usuario NO FORCE ROW LEVEL SECURITY;
ALTER TABLE painel_permissao NO FORCE ROW LEVEL SECURITY;

INSERT INTO painel_permissao (tenant_id, usuario_id, funcao, nivel)
SELECT tenant_id, usuario_id, 'cliente_equipe', 'editar'
  FROM painel_permissao
 WHERE tenant_id <> 1 AND funcao = 'atendimento_exclusao' AND nivel = 'editar'
ON CONFLICT DO NOTHING;

ALTER TABLE painel_usuario FORCE ROW LEVEL SECURITY;
ALTER TABLE painel_permissao FORCE ROW LEVEL SECURITY;
