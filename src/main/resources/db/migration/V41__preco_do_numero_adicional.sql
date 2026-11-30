-- O preço de cada número de WhatsApp adicional, por plano (spec O, O7): só cadastro em Planos e preços, para a cobrança usar depois. Nada é cobrado por ele hoje. Coluna nula = a equipe
-- ainda não definiu. Só acrescenta uma coluna anulável à tabela equipe.plano (que a aplicação já altera): a imagem anterior ignora a coluna e segue funcionando.
ALTER TABLE equipe.plano
  ADD COLUMN preco_numero_adicional_centavos bigint CHECK (preco_numero_adicional_centavos IS NULL OR preco_numero_adicional_centavos >= 0);
COMMENT ON COLUMN equipe.plano.preco_numero_adicional_centavos IS 'preço de cada número de WhatsApp além do primeiro, em centavos; só cadastro (spec O, O7), sem cobrança automática';
