-- X, lote 3 (DXL3.2, DXL3.3): o término previsto do acompanhado (modo 'sombra') por número. Nula fora do acompanhado. O modo nunca muda sozinho na data.
--
-- Compatível com a imagem anterior: só acrescenta uma coluna nula que ela não lê (a lista de colunas da config é explícita). A volta de 52 para 51 fica com o elo
-- 52 -> 51 de deploy/vps/atualizar-java.sh.

ALTER TABLE atendimento_config ADD COLUMN acompanhado_ate timestamptz;
-- Não há data de início do acompanhamento no banco: os números que já estão em 'sombra' ganham atualizado_em + 7 dias (o mesmo critério da V45; atualizado_em é igual ou posterior
-- à entrada em 'sombra', então a data só pode sair mais tarde que a real). Como na V24 e na V45: o FORCE do RLS vale também para o dono do schema, então só nesta transação
-- a tabela deixa de ser forçada, para a correção correr em todos os clientes de uma vez; o FORCE volta antes do fim.
ALTER TABLE atendimento_config NO FORCE ROW LEVEL SECURITY;
UPDATE atendimento_config SET acompanhado_ate = atualizado_em + interval '7 days' WHERE modo = 'sombra';
ALTER TABLE atendimento_config FORCE ROW LEVEL SECURITY;
