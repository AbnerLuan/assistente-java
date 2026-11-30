-- O cliente de cada registro do log do servidor (spec O, O6, D6): a aba Técnico da ficha mostra os logs só daquele cliente, e Administração > Logs ganha o filtro "por cliente".
-- A tabela log_servidor segue GLOBAL (sem tenant_id, sem RLS; o gravador a escreve com conexão própria e sem contexto): a coluna nova é um dado do próprio registro, nunca uma política.
-- O gravador a preenche com o cliente que estava ligado na thread de quem logou (ContextoDoCliente.atual()); sem cliente (subida, tarefa do sistema, login) fica nula, e nula é "do sistema".
-- Os registros anteriores a esta migração ficam nulos: contam como do sistema e só aparecem em Administração > Logs, nunca na ficha de um cliente (o lado seguro: nada de um cliente aparece no de outro).
-- O nome não é tenant_id de propósito: a conferência do isolamento trata tenant_id como a coluna da política por cliente, e aqui não há política.
--
-- Compatível com a imagem anterior (V39): só acrescenta uma coluna nula e um índice; o INSERT da imagem anterior nomeia as colunas e segue valendo. A volta para a anterior fica com o elo 40 -> 39
-- de deploy/vps/atualizar-java.sh.

ALTER TABLE log_servidor ADD COLUMN cliente_id bigint;

-- A consulta da ficha anda pelo id do mais novo para o mais antigo dentro de um cliente; o parcial deixa de fora o que é do sistema
CREATE INDEX ix_log_servidor_cliente ON log_servidor (cliente_id, id DESC) WHERE cliente_id IS NOT NULL;
