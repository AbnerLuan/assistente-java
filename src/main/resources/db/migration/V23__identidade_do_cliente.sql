-- Painel do cliente, fatia P3 (spec P, D15): logo e nome de exibição do cliente. Reservada como V22 na spec; entra como V23 porque a V22 é da C3 (os números das specs são reserva).
--
--   * painel_do_cliente ganha nome_exibicao (até 60), logo (bytea, até 256 KiB), logo_tipo (só PNG, JPEG ou WebP: sem SVG, que carrega script) e logo_sha256 (o ETag).
--     O logo mora no banco do cliente: o RLS e o backup valem sem disco novo na VPS. As quatro colunas do logo nascem juntas ou ficam todas nulas.
--
-- Compatível com a imagem anterior: só acrescenta colunas anuláveis a uma tabela que a imagem anterior (V20 ou V22) lê por colunas nomeadas; as permissões da tabela (SELECT,
-- INSERT, UPDATE) e a política de isolamento são as da V20. A volta de 23 para 22 não tem script (deploy/vps/atualizar-java.sh, tabela de compatibilidade).

ALTER TABLE painel_do_cliente
  ADD COLUMN nome_exibicao text CHECK (nome_exibicao IS NULL OR (char_length(nome_exibicao) BETWEEN 1 AND 60)),
  ADD COLUMN logo          bytea CHECK (logo IS NULL OR (octet_length(logo) BETWEEN 1 AND 262144)),
  ADD COLUMN logo_tipo     text CHECK (logo_tipo IS NULL OR logo_tipo IN ('image/png', 'image/jpeg', 'image/webp')),
  ADD COLUMN logo_sha256   text CHECK (logo_sha256 IS NULL OR logo_sha256 ~ '^[0-9a-f]{64}$'),
  ADD CONSTRAINT painel_do_cliente_logo_completo CHECK ((logo IS NULL) = (logo_tipo IS NULL) AND (logo IS NULL) = (logo_sha256 IS NULL));
