-- O preço do plano anual parcelado no cartão, por plano (spec X lote 4, X16, DXL4.14): só cadastro em Planos e preços; a cobrança parcelada ainda não existe. O preço anual
-- à vista continua em equipe.preco_do_plano (periodicidade 'anual'). Colunas nulas = a equipe não definiu a forma no cartão. As duas colunas andam juntas (ambas nulas ou ambas
-- preenchidas). Só acrescenta colunas anuláveis à tabela equipe.plano (que a aplicação já altera, sem RLS por cliente: é da camada da equipe): a imagem anterior ignora as colunas
-- e segue funcionando.
ALTER TABLE equipe.plano
  ADD COLUMN anual_parcelas smallint CHECK (anual_parcelas IS NULL OR anual_parcelas BETWEEN 2 AND 24),
  ADD COLUMN anual_parcela_centavos bigint CHECK (anual_parcela_centavos IS NULL OR anual_parcela_centavos > 0),
  ADD CONSTRAINT plano_anual_no_cartao_junto CHECK ((anual_parcelas IS NULL) = (anual_parcela_centavos IS NULL));
COMMENT ON COLUMN equipe.plano.anual_parcelas IS 'número de parcelas do anual no cartão (2 a 24); só cadastro (spec X lote 4), sem cobrança parcelada';
COMMENT ON COLUMN equipe.plano.anual_parcela_centavos IS 'valor de cada parcela do anual no cartão, em centavos; o total é parcelas x parcela; só cadastro (spec X lote 4)';
