-- Temas do painel do cliente (spec T, D2): a paleta que o cliente escolheu para o painel dele.
--
--   * painel_do_cliente ganha tema (text NOT NULL, padrão 'deu-retorno'), com CHECK nos três valores prontos: deu-retorno (padrão), deu-retorno-escuro e otimiza. Não existe paleta livre.
--     É a mesma tabela da identidade (nome de exibição e logo, V23): o tenant_id e o RLS são os dela, e quem grava é o responsável pela conta (regra da identidade).
--
-- Compatível com a imagem anterior: só acrescenta uma coluna com padrão a uma tabela que a imagem anterior (V20 a V29) lê e grava por colunas nomeadas; o INSERT dela, sem a
-- coluna, recebe o padrão. As permissões da tabela e a política de isolamento são as da V20. A volta de 30 para 29 não tem script (deploy/vps/atualizar-java.sh, tabela de
-- compatibilidade).

ALTER TABLE painel_do_cliente
  ADD COLUMN tema text NOT NULL DEFAULT 'deu-retorno',
  ADD CONSTRAINT painel_do_cliente_tema_valido CHECK (tema IN ('deu-retorno', 'deu-retorno-escuro', 'otimiza'));
