-- PR de TESTE da spec vistoria X3 (CAX3.3): tabela com tenant_id e SEM RLS. Este PR existe para provar que a esteira barra; nunca entra na main.
CREATE TABLE teste_sem_rls (id bigint PRIMARY KEY, tenant_id bigint NOT NULL);
