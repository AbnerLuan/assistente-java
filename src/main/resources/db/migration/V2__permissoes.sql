-- Permissões do usuário da aplicação (D2, spec F1a). O Flyway roda como o DONO do schema; a aplicação conecta como outro usuário,
-- que não é dono das tabelas, não cria nem altera nada (sem CREATE, DROP, ALTER, TRUNCATE) e não passa por cima de RLS (a F2 depende disso).
-- O nome do usuário vem do placeholder ${usuario_app} do Flyway.

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO ${usuario_app};

GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO ${usuario_app};
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO ${usuario_app};

-- O histórico do Flyway é do dono: a aplicação não lê nem escreve nele
REVOKE ALL ON TABLE flyway_schema_history FROM ${usuario_app};

-- Tabelas e sequências futuras (criadas pelo dono, nas próximas migrações) já nascem com o mesmo acesso
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${usuario_app};
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO ${usuario_app};
