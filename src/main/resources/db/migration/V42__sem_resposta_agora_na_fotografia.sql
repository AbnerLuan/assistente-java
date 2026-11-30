-- "Sem resposta agora" na fotografia dos clientes (spec U5, lote 4, U9): a coluna esperando_agora passa a guardar só "esperando a equipe" (conversa passada para a equipe e ainda
-- sem resposta dela, a definição única de atendimento/EsperandoAEquipe) e o indicador antigo (a última mensagem é do contato há mais de 15 min, ou a equipe demora) vai para esta
-- coluna. Só acrescenta uma coluna anulável a equipe.resumo_do_cliente: a imagem anterior ignora a coluna e segue funcionando (o upsert dela não a cita). Linha antiga fica
-- null até a próxima fotografia (5 min).
ALTER TABLE equipe.resumo_do_cliente ADD COLUMN sem_resposta_agora integer;
COMMENT ON COLUMN equipe.resumo_do_cliente.sem_resposta_agora IS 'conversas sem resposta agora (a última mensagem é do contato há mais de 15 min, ou a equipe demora): outro indicador que esperando_agora (spec U5, U9)';
