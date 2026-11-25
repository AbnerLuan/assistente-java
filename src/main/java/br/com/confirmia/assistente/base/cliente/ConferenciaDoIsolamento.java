package br.com.confirmia.assistente.base.cliente;

import java.util.List;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Na subida, recusa rodar sem o isolamento que a V5 liga (spec F2a): toda tabela de negócio (e {@code cliente}) com RLS ligada <b>e forçada</b>, e nenhum
 * índice {@code volta_f2a_*}. O Flyway não ajuda aqui: depois do {@code voltar-f2a.sql} o histórico segue na V5, a migração não roda de novo e a imagem
 * pós-F2a subiria sem RLS e com chaves únicas globais. Lê só o catálogo (global, sem cliente).
 */
@Component
final class ConferenciaDoIsolamento implements SmartInitializingSingleton {

	private static final String CAMINHO = "Para reaplicar a F2a restaure o backup anterior à V4 (deploy/vps/restaurar.sh; docs/pendencias.md, voltar-f2a.sql) e suba de novo.";

	private final JdbcClient jdbc;

	ConferenciaDoIsolamento(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void afterSingletonsInstantiated() {
		conferir();
	}

	void conferir() {
		List<String> semRls = ContextoDoCliente.global(() -> jdbc.sql("SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
				+ "WHERE n.nspname = 'public' AND c.relkind = 'r' AND (c.relname = 'cliente' OR EXISTS (SELECT 1 FROM pg_attribute a WHERE a.attrelid = c.oid "
				+ "AND a.attname = 'tenant_id' AND NOT a.attisdropped)) AND NOT (c.relrowsecurity AND c.relforcerowsecurity) ORDER BY c.relname")
				.query(String.class).list());
		if (!semRls.isEmpty()) {
			throw new IllegalStateException("O isolamento por cliente está desligado no banco: tabela(s) sem RLS ligada e forçada: " + String.join(", ", semRls)
					+ ". " + CAMINHO);
		}
		List<String> volta = ContextoDoCliente.global(() -> jdbc.sql("SELECT indexname FROM pg_indexes WHERE schemaname = 'public' "
				+ "AND indexname LIKE 'volta\\_f2a\\_%' ORDER BY indexname").query(String.class).list());
		if (!volta.isEmpty()) {
			throw new IllegalStateException(
					"O banco passou pelo voltar-f2a.sql (índice(s) " + String.join(", ", volta) + "): as chaves únicas globais da volta "
							+ "valem só com um cliente. " + CAMINHO);
		}
	}
}
