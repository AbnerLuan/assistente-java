-- Modelo do nicho (spec "Atendimento que vende", fatia VE; a spec reservava a V26, a C1 ocupa a V14 e a V13 é a VR): o número guarda qual modelo a equipe
-- aplicou e quando. Os textos do modelo moram em arquivos versionados (src/main/resources/nichos) e são copiados para ia_instrucoes, ia_base, a retomada
-- e mensagem_transferencia; só as regras do nicho (regras.md) são lidas do arquivo a cada pedido.
--
-- Compatível com a imagem anterior: só três colunas nullable em atendimento_config, que ela não conhece nem lê (as colunas são listadas, nunca SELECT * para a
-- API). A volta para a anterior não tem script (deploy/vps/atualizar-java.sh, tabela de compatibilidade). A chave assistente.modelo-de-nicho.ativo,
-- desligada, deixa o prompt idêntico ao de hoje.

ALTER TABLE atendimento_config ADD COLUMN nicho text;
ALTER TABLE atendimento_config ADD COLUMN nicho_versao integer CHECK (nicho_versao IS NULL OR nicho_versao >= 1);
ALTER TABLE atendimento_config ADD COLUMN nicho_aplicado_em timestamptz;
