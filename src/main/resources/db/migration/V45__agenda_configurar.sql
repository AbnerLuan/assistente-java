-- Agenda (spec AG2, configurar no painel do cliente): a primeira vez em que a agenda foi ligada (agenda.ligada_em, nula = o assistente de 4 passos ainda não terminou) e o tipo
-- 'agenda_sugestao' em uso (a sugestão de serviços a partir da base da IA grava o custo sem conversa).
--
-- Compatível com a imagem anterior: só acrescenta uma coluna nula (que ela não lê) e relaxa um CHECK (a imagem anterior não grava o tipo novo). A volta de 45 para 44 fica com o elo
-- 45 -> 44 de deploy/vps/atualizar-java.sh.

ALTER TABLE agenda ADD COLUMN ligada_em timestamptz;
-- A agenda que já está ativa foi ligada alguma vez: a tela abre as abas, não o assistente (a data é a da última mudança, o que há de mais próximo). Como na V24: o FORCE do RLS vale também
-- para o dono do schema, então só nesta transação a tabela deixa de ser forçada, para a correção correr em todos os clientes de uma vez; o FORCE volta antes do fim.
ALTER TABLE agenda NO FORCE ROW LEVEL SECURITY;
UPDATE agenda SET ligada_em = atualizado_em WHERE ativa AND ligada_em IS NULL;
ALTER TABLE agenda FORCE ROW LEVEL SECURITY;

ALTER TABLE uso DROP CONSTRAINT uso_tipo_check;
ALTER TABLE uso ADD CONSTRAINT uso_tipo_check
  CHECK (tipo IN ('resposta','extracao','resumo','atendimento_sombra','atendimento_resposta','agenda_sugestao'));
