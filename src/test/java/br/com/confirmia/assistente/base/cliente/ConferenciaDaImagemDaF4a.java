package br.com.confirmia.assistente.base.cliente;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * CÓPIA da ConferenciaDoIsolamento da imagem da F4a (a do d7efe73, que confere {@code public} e o schema {@code equipe}), para provar que a volta de 12 para 10 sobe
 * sobre o schema da V11 e da V12 (spec F4, CAF4.24). Não é código de produção: não mude. Texto original:
 *
 * Na subida, recusa rodar sem o isolamento que a V4 e a V5 montam (spec F2a). O Flyway não ajuda: depois do {@code voltar-f2a.sql} o histórico segue na V5,
 * a migração não roda de novo, e um banco mexido à mão passa despercebido. Confere pelo catálogo (global, sem cliente):
 * <ol>
 * <li>o usuário da aplicação não é superusuário nem tem {@code BYPASSRLS} (senão o RLS é decoração);</li>
 * <li>toda tabela de {@code public} fora das globais conhecidas tem {@code tenant_id}, RLS ligada <b>e forçada</b> e <b>exatamente uma</b> política, a
 * {@code isolamento_por_cliente}, permissiva, para todos os comandos e papéis, com {@code USING} e {@code WITH CHECK} iguais a
 * {@code tenant_id = app_cliente_atual()} ({@code id = ...} em {@code cliente}): política a mais soma por OR e anula o isolamento;</li>
 * <li>{@code app_cliente_atual()} tem a definição da V4 e não é {@code SECURITY DEFINER};</li>
 * <li>nenhum índice {@code volta_f2a_*} (a marca do {@code voltar-f2a.sql});</li>
 * <li>a camada da equipe (V10, spec F4, D2): toda tabela do schema {@code equipe} tem RLS ligada e forçada, <b>exatamente uma</b> política, a
 * {@code camada_da_equipe} (permissiva, todos os comandos, {@code USING} e {@code WITH CHECK} por {@code equipe.app_camada_atual() = 'equipe'}), nenhuma coluna
 * {@code tenant_id}, e {@code equipe.app_camada_atual()} tem a definição da V10 e não é {@code SECURITY DEFINER}.</li>
 * </ol>
 */
final class ConferenciaDaImagemDaF4a implements SmartInitializingSingleton {

	/** As tabelas de {@code public} sem {@code tenant_id}, de propósito (D5); {@code cliente} tem a política por {@code id}. */
	static final Set<String> GLOBAIS = Set.of("flyway_schema_history", "parceiro", "meta", "log_servidor", "painel_passe_usado", "cliente");
	/** O corpo de {@code app_cliente_atual()} na V4, sem espaços sobrando. */
	static final String DEFINICAO = "SELECT nullif(current_setting('app.tenant_id', true), '')::bigint";
	/** O corpo de {@code equipe.app_camada_atual()} na V10, sem espaços sobrando. */
	static final String DEFINICAO_DA_CAMADA = "SELECT nullif(current_setting('app.camada', true), '')";
	private static final String POLITICA = "isolamento_por_cliente";
	private static final String POLITICA_DA_CAMADA = "camada_da_equipe";
	private static final String ESPERADA_DA_CAMADA = "app_camada_atual='equipe'";
	private static final String CAMINHO = "Para reaplicar a F2a restaure o backup anterior à V4 (deploy/vps/restaurar.sh; docs/pendencias.md, voltar-f2a.sql) e suba de novo.";

	private record Tabela(String nome, boolean temCliente, boolean rls, boolean forcada) {
	}

	private record Politica(String nome, boolean permissiva, String comando, String papeis, String usando, String comCheck) {
	}

	private final JdbcClient jdbc;

	ConferenciaDaImagemDaF4a(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void afterSingletonsInstantiated() {
		conferir();
	}

	void conferir() {
		ContextoDoCliente.global(() -> {
			conferirOUsuario();
			conferirAsTabelas();
			conferirAFuncao();
			conferirAsMarcasDaVolta();
			conferirACamadaDaEquipe();
			return null;
		});
	}

	private void conferirOUsuario() {
		var papel = jdbc.sql("SELECT rolsuper, rolbypassrls FROM pg_roles WHERE rolname = current_user")
				.query((rs, i) -> new boolean[]{rs.getBoolean(1), rs.getBoolean(2)})
				.optional();
		if (papel.isPresent() && papel.get()[0]) {
			throw new IllegalStateException(
					"A aplicação conectou como superusuário do banco: o RLS não vale para ele. Use o usuário da aplicação (sem superusuário). " + CAMINHO);
		}
		if (papel.isPresent() && papel.get()[1]) {
			throw new IllegalStateException(
					"O usuário da aplicação tem BYPASSRLS: o RLS não vale para ele. Tire o atributo ou use o usuário da aplicação. " + CAMINHO);
		}
	}

	private void conferirAsTabelas() {
		List<Tabela> tabelas = jdbc
				.sql("SELECT c.relname, EXISTS (SELECT 1 FROM pg_attribute a WHERE a.attrelid = c.oid AND a.attname = 'tenant_id' AND NOT a.attisdropped), "
						+ "c.relrowsecurity, c.relforcerowsecurity FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p') "
						+ "ORDER BY c.relname")
				.query((rs, i) -> new Tabela(rs.getString(1), rs.getBoolean(2), rs.getBoolean(3), rs.getBoolean(4))).list();
		var semRls = new ArrayList<String>();
		for (Tabela t : tabelas) {
			boolean global = GLOBAIS.contains(t.nome()) && !t.nome().equals("cliente");
			if (global) {
				continue;
			}
			if (!t.nome().equals("cliente") && !t.temCliente()) {
				throw new IllegalStateException(
						"A tabela " + t.nome() + " não tem tenant_id e não está entre as globais conhecidas: os dados de todos os clientes ficariam juntos. "
								+ CAMINHO);
			}
			if (!(t.rls() && t.forcada())) {
				semRls.add(t.nome());
			}
		}
		if (!semRls.isEmpty()) {
			throw new IllegalStateException(
					"O isolamento por cliente está desligado no banco: tabela(s) sem RLS ligada e forçada: " + String.join(", ", semRls) + ". " + CAMINHO);
		}
		for (Tabela t : tabelas) {
			if (GLOBAIS.contains(t.nome()) && !t.nome().equals("cliente")) {
				continue;
			}
			conferirAPolitica(t.nome(), t.nome().equals("cliente") ? "id=app_cliente_atual" : "tenant_id=app_cliente_atual");
		}
	}

	private void conferirAPolitica(String tabela, String esperada) {
		List<Politica> politicas = jdbc.sql("SELECT polname::text, polpermissive, polcmd::text, polroles::text, coalesce(pg_get_expr(polqual, polrelid), ''), "
				+ "coalesce(pg_get_expr(polwithcheck, polrelid), '') FROM pg_policy WHERE polrelid = ?::regclass ORDER BY polname")
				.param("public." + tabela)
				.query((rs, i) -> new Politica(rs.getString(1), rs.getBoolean(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6)))
				.list();
		boolean certa = politicas.size() == 1;
		if (certa) {
			Politica p = politicas.getFirst();
			certa = POLITICA.equals(p.nome()) && p.permissiva() && "*".equals(p.comando()) && "{0}".equals(p.papeis()) && esperada.equals(sem(p.usando()))
					&& esperada.equals(sem(p.comCheck()));
		}
		if (!certa) {
			throw new IllegalStateException(
					"A tabela " + tabela + " não tem exatamente a política " + POLITICA + " (permissiva, para todos os comandos, USING e WITH CHECK por "
							+ esperada.replace("=", " = ") + "()); políticas encontradas: " + politicas.stream().map(Politica::nome).toList() + ". " + CAMINHO);
		}
	}

	private void conferirAFuncao() {
		var funcao = jdbc
				.sql("SELECT prosrc, prosecdef FROM pg_proc WHERE proname = 'app_cliente_atual' AND pronamespace = 'public'::regnamespace AND pronargs = 0")
				.query((rs, i) -> new Object[]{rs.getString(1), rs.getBoolean(2)}).optional();
		if (funcao.isEmpty()) {
			throw new IllegalStateException("A função app_cliente_atual() não existe: as políticas não têm de onde ler o cliente. " + CAMINHO);
		}
		if ((boolean) funcao.get()[1] || !DEFINICAO.equals(((String) funcao.get()[0]).replaceAll("\\s+", " ").strip())) {
			throw new IllegalStateException(
					"A função app_cliente_atual() foi alterada (definição diferente da V4 ou SECURITY DEFINER): o cliente da conexão não é mais o que vale. "
							+ CAMINHO);
		}
	}

	private void conferirACamadaDaEquipe() {
		boolean existe = jdbc.sql("SELECT EXISTS (SELECT 1 FROM pg_namespace WHERE nspname = 'equipe')").query(Boolean.class).single();
		if (!existe) {
			throw new IllegalStateException("O schema equipe (a camada da equipe, V10) não existe: o dono não teria onde ficar. " + CAMINHO);
		}
		List<Tabela> tabelas = jdbc
				.sql("SELECT c.relname, EXISTS (SELECT 1 FROM pg_attribute a WHERE a.attrelid = c.oid AND a.attname = 'tenant_id' AND NOT a.attisdropped), "
						+ "c.relrowsecurity, c.relforcerowsecurity FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'equipe' AND c.relkind IN ('r', 'p') "
						+ "ORDER BY c.relname")
				.query((rs, i) -> new Tabela(rs.getString(1), rs.getBoolean(2), rs.getBoolean(3), rs.getBoolean(4))).list();
		for (Tabela t : tabelas) {
			if (t.temCliente()) {
				throw new IllegalStateException(
						"A tabela equipe." + t.nome() + " tem tenant_id: a camada da equipe é acima dos clientes e não tem cliente. " + CAMINHO);
			}
			if (!(t.rls() && t.forcada())) {
				throw new IllegalStateException(
						"A camada da equipe está sem isolamento: a tabela equipe." + t.nome() + " não tem RLS ligada e forçada. " + CAMINHO);
			}
			conferirAPoliticaDaCamada(t.nome());
		}
		var funcao = jdbc
				.sql("SELECT prosrc, prosecdef FROM pg_proc WHERE proname = 'app_camada_atual' AND pronamespace = 'equipe'::regnamespace AND pronargs = 0")
				.query((rs, i) -> new Object[]{rs.getString(1), rs.getBoolean(2)}).optional();
		if (funcao.isEmpty()) {
			throw new IllegalStateException("A função equipe.app_camada_atual() não existe: as políticas da camada não têm de onde ler a chave. " + CAMINHO);
		}
		if ((boolean) funcao.get()[1] || !DEFINICAO_DA_CAMADA.equals(((String) funcao.get()[0]).replaceAll("\\s+", " ").strip())) {
			throw new IllegalStateException(
					"A função equipe.app_camada_atual() foi alterada (definição diferente da V10 ou SECURITY DEFINER): a chave da camada não é mais a que vale. "
							+ CAMINHO);
		}
	}

	private void conferirAPoliticaDaCamada(String tabela) {
		List<Politica> politicas = jdbc.sql("SELECT polname::text, polpermissive, polcmd::text, polroles::text, coalesce(pg_get_expr(polqual, polrelid), ''), "
				+ "coalesce(pg_get_expr(polwithcheck, polrelid), '') FROM pg_policy WHERE polrelid = ?::regclass ORDER BY polname")
				.param("equipe." + tabela)
				.query((rs, i) -> new Politica(rs.getString(1), rs.getBoolean(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6)))
				.list();
		boolean certa = politicas.size() == 1;
		if (certa) {
			Politica p = politicas.getFirst();
			certa = POLITICA_DA_CAMADA.equals(p.nome()) && p.permissiva() && "*".equals(p.comando()) && "{0}".equals(p.papeis())
					&& ESPERADA_DA_CAMADA.equals(daCamada(p.usando())) && ESPERADA_DA_CAMADA.equals(daCamada(p.comCheck()));
		}
		if (!certa) {
			throw new IllegalStateException("A tabela equipe." + tabela + " não tem exatamente a política " + POLITICA_DA_CAMADA
					+ " (permissiva, para todos os comandos, USING e WITH CHECK por equipe.app_camada_atual() = 'equipe'); políticas encontradas: "
					+ politicas.stream().map(Politica::nome).toList() + ". " + CAMINHO);
		}
	}

	/** A expressão da política da camada sem espaços, parênteses de grupo, o qualificador do schema e o cast de texto que o {@code pg_get_expr} põe. */
	private static String daCamada(String expressao) {
		return sem(expressao.replace("equipe.", "").replace("::text", ""));
	}

	private void conferirAsMarcasDaVolta() {
		List<String> volta = jdbc.sql("SELECT indexname FROM pg_indexes WHERE schemaname = 'public' AND indexname LIKE 'volta\\_f2a\\_%' ORDER BY indexname")
				.query(String.class)
				.list();
		if (!volta.isEmpty()) {
			throw new IllegalStateException(
					"O banco passou pelo voltar-f2a.sql (índice(s) " + String.join(", ", volta) + "): as chaves únicas globais da volta "
							+ "valem só com um cliente. " + CAMINHO);
		}
	}

	private static String sem(String expressao) {
		return expressao.replaceAll("[\\s()]", "");
	}
}
