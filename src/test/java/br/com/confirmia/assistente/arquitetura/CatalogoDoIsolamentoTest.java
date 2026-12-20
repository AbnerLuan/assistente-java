package br.com.confirmia.assistente.arquitetura;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * O catálogo do banco prova o isolamento (spec F2a, CAF2.1 a CAF2.3): toda tabela nova de {@code public} ou tem {@code tenant_id}, RLS ligada e
 * forçada e a política {@code isolamento_por_cliente}, ou está em {@link TabelasGlobais} com o motivo. As regras são funções sobre um banco, para o
 * caso de quebra rodar nelas num banco de rascunho com uma tabela a mais.
 */
class CatalogoDoIsolamentoTest {

	private static final String POLITICA = "isolamento_por_cliente";

	/** As tabelas do catálogo (relkind r e p) de public, com o que as regras precisam. */
	private static Map<String, Long> tabelas(Connection c) throws SQLException {
		var mapa = new TreeMap<String, Long>();
		try (Statement s = c.createStatement();
				ResultSet rs = s.executeQuery("SELECT c.relname, c.oid FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
						+ "WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p')")) {
			while (rs.next()) {
				mapa.put(rs.getString(1), rs.getLong(2));
			}
		}
		return mapa;
	}

	private static List<String> tabelasDeNegocio(Connection c) throws SQLException {
		var negocio = new ArrayList<>(tabelas(c).keySet());
		negocio.removeAll(TabelasGlobais.MOTIVOS.keySet());
		return negocio;
	}

	private static String sem(String expressao) {
		return expressao.replaceAll("[\\s()]", "");
	}

	/** CAF2.1: o que falta a cada tabela para estar protegida. Vazio = tudo certo. */
	static List<String> violacoesDeIsolamento(DataSource dono) throws SQLException {
		var violacoes = new ArrayList<String>();
		try (Connection c = dono.getConnection(); Statement s = c.createStatement()) {
			var tabelas = tabelas(c);
			for (String globalTabela : TabelasGlobais.MOTIVOS.keySet()) {
				if (!tabelas.containsKey(globalTabela)) {
					violacoes.add(globalTabela + ": está em TabelasGlobais e não existe");
				}
				else if (!globalTabela.equals("cliente") && colunaTenant(s, globalTabela)) {
					violacoes.add(globalTabela + ": é global e tem tenant_id");
				}
			}
			for (String tabela : tabelasDeNegocio(c)) {
				violacoes.addAll(violacoesDaTabela(s, tabela));
			}
			violacoes.addAll(violacoesDaFuncao(s));
		}
		return violacoes;
	}

	/** A definição de {@code app_cliente_atual()} é a da V4 e a função não é SECURITY DEFINER (uma constante ou outra regra desfaria o isolamento). */
	private static List<String> violacoesDaFuncao(Statement s) throws SQLException {
		var v = new ArrayList<String>();
		try (ResultSet rs = s
				.executeQuery("SELECT prosrc, prosecdef FROM pg_proc WHERE proname = 'app_cliente_atual' AND pronamespace = 'public'::regnamespace")) {
			if (!rs.next()) {
				v.add("app_cliente_atual(): não existe");
				return v;
			}
			if (!normalizado(rs.getString(1)).equals(corpoDaV4())) {
				v.add("app_cliente_atual(): definição diferente da V4");
			}
			if (rs.getBoolean(2)) {
				v.add("app_cliente_atual(): é SECURITY DEFINER");
			}
		}
		return v;
	}

	private static String normalizado(String texto) {
		return texto.replaceAll("\\s+", " ").strip();
	}

	/** O corpo de app_cliente_atual() como a V4 o escreve (entre os $$). */
	private static String corpoDaV4() {
		try {
			String v4 = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/db/migration/V4__cliente_e_tenant.sql"));
			int inicio = v4.indexOf("AS $$", v4.indexOf("FUNCTION app_cliente_atual")) + "AS $$".length();
			return normalizado(v4.substring(inicio, v4.indexOf("$$", inicio)));
		}
		catch (java.io.IOException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static boolean colunaTenant(Statement s, String tabela) throws SQLException {
		try (ResultSet rs = s.executeQuery("SELECT 1 FROM information_schema.columns WHERE table_schema = 'public' AND table_name = '" + tabela
				+ "' AND column_name = 'tenant_id'")) {
			return rs.next();
		}
	}

	private static List<String> violacoesDaTabela(Statement s, String tabela) throws SQLException {
		var v = new ArrayList<String>();
		String dados = null;
		try (ResultSet rs = s.executeQuery("SELECT data_type, is_nullable, column_default FROM information_schema.columns WHERE table_schema = 'public' "
				+ "AND table_name = '" + tabela + "' AND column_name = 'tenant_id'")) {
			if (!rs.next()) {
				v.add(tabela + ": sem tenant_id");
			}
			else {
				dados = rs.getString(1);
				if (!"bigint".equals(dados)) {
					v.add(tabela + ": tenant_id não é bigint");
				}
				if (!"NO".equals(rs.getString(2))) {
					v.add(tabela + ": tenant_id aceita nulo");
				}
				String padrao = rs.getString(3);
				if (padrao == null || !padrao.contains("app_cliente_atual()")) {
					v.add(tabela + ": tenant_id sem DEFAULT app_cliente_atual()");
				}
			}
		}
		if (dados != null) {
			try (ResultSet rs = s.executeQuery("SELECT 1 FROM pg_constraint k WHERE k.contype = 'f' AND k.conrelid = 'public." + tabela + "'::regclass "
					+ "AND k.confrelid = 'public.cliente'::regclass AND k.conkey = ARRAY[(SELECT attnum FROM pg_attribute WHERE attrelid = k.conrelid "
					+ "AND attname = 'tenant_id')]")) {
				if (!rs.next()) {
					v.add(tabela + ": tenant_id sem FK para cliente");
				}
			}
		}
		try (ResultSet rs = s.executeQuery("SELECT relrowsecurity, relforcerowsecurity FROM pg_class WHERE oid = 'public." + tabela + "'::regclass")) {
			rs.next();
			if (!rs.getBoolean(1)) {
				v.add(tabela + ": RLS desligada");
			}
			if (!rs.getBoolean(2)) {
				v.add(tabela + ": RLS sem FORCE");
			}
		}
		// exatamente uma política: as permissivas se somam por OR, então uma a mais (USING (true)) anula o isolamento
		try (ResultSet rs = s.executeQuery("SELECT count(*) FROM pg_policy WHERE polrelid = 'public." + tabela + "'::regclass")) {
			rs.next();
			if (rs.getLong(1) != 1) {
				v.add(tabela + ": " + rs.getLong(1) + " políticas (exatamente uma, " + POLITICA + ")");
			}
		}
		try (ResultSet rs = s.executeQuery("SELECT pg_get_expr(polqual, polrelid), pg_get_expr(polwithcheck, polrelid), polcmd, polroles::text FROM pg_policy "
				+ "WHERE polrelid = 'public." + tabela + "'::regclass AND polname = '" + POLITICA + "'")) {
			if (!rs.next()) {
				v.add(tabela + ": sem a política " + POLITICA);
			}
			else {
				if (!"tenant_id=app_cliente_atual".equals(sem(rs.getString(1)))) {
					v.add(tabela + ": USING da política é " + rs.getString(1));
				}
				if (rs.getString(2) == null || !"tenant_id=app_cliente_atual".equals(sem(rs.getString(2)))) {
					v.add(tabela + ": WITH CHECK da política é " + rs.getString(2));
				}
				if (!"*".equals(rs.getString(3)) || !"{0}".equals(rs.getString(4))) {
					v.add(tabela + ": a política não vale para todos os comandos e papéis");
				}
			}
		}
		return v;
	}

	/** CAF2.2: chaves estrangeiras e únicas das tabelas de negócio. */
	static List<String> violacoesDeChaves(DataSource dono) throws SQLException {
		var violacoes = new ArrayList<String>();
		try (Connection c = dono.getConnection(); Statement s = c.createStatement()) {
			var negocio = new TreeSet<>(tabelasDeNegocio(c));
			// FKs entre tabelas de negócio: tenant_id dos dois lados (as colunas locais e as referenciadas)
			var derivadas = new TreeMap<String, TreeSet<String>>();
			try (ResultSet rs = s.executeQuery("SELECT k.conname, k.conrelid::regclass::text, k.confrelid::regclass::text, "
					+ "(SELECT array_agg(a.attname::text ORDER BY a.attnum) FROM pg_attribute a WHERE a.attrelid = k.conrelid AND a.attnum = ANY (k.conkey)), "
					+ "(SELECT array_agg(a.attname::text ORDER BY a.attnum) FROM pg_attribute a WHERE a.attrelid = k.confrelid AND a.attnum = ANY (k.confkey)) "
					+ "FROM pg_constraint k WHERE k.contype = 'f'")) {
				while (rs.next()) {
					String filha = rs.getString(2);
					String pai = rs.getString(3);
					if (!negocio.contains(filha) || !negocio.contains(pai)) {
						continue;
					}
					var locais = List.of((String[]) rs.getArray(4).getArray());
					var remotas = List.of((String[]) rs.getArray(5).getArray());
					if (!locais.contains("tenant_id") || !remotas.contains("tenant_id")) {
						violacoes.add(rs.getString(1) + ": FK de " + filha + " para " + pai + " sem tenant_id dos dois lados");
					}
					else {
						locais.stream().filter(col -> !col.equals("tenant_id")).forEach(col -> derivadas.computeIfAbsent(filha, k -> new TreeSet<>()).add(col));
					}
				}
			}
			// únicas e primárias (inclusive índices parciais)
			try (ResultSet rs = s.executeQuery("SELECT i.indrelid::regclass::text, i.indexrelid::regclass::text, "
					+ "(SELECT array_agg(a.attname::text ORDER BY a.attnum) FROM pg_attribute a WHERE a.attrelid = i.indrelid AND a.attnum = ANY (i.indkey)) "
					+ "FROM pg_index i WHERE i.indisunique AND i.indrelid IN (SELECT c.oid FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
					+ "WHERE n.nspname = 'public' AND c.relkind IN ('r', 'p'))")) {
				while (rs.next()) {
					String tabela = rs.getString(1);
					if (!negocio.contains(tabela)) {
						continue;
					}
					// índice único só por expressão (lower(texto)) não tem coluna: array_agg é NULL e nada prova o tenant_id
					var colunas = rs.getArray(3) == null ? List.<String>of() : List.of((String[]) rs.getArray(3).getArray());
					boolean temTenant = colunas.contains("tenant_id");
					boolean eId = colunas.equals(List.of("id"));
					boolean derivada = colunas.stream().anyMatch(col -> derivadas.getOrDefault(tabela, new TreeSet<>()).contains(col));
					boolean global = ChavesGlobais.MOTIVOS.containsKey(tabela + "(" + String.join(", ", colunas) + ")");
					if (!temTenant && !eId && !derivada && !global) {
						violacoes.add(rs.getString(2) + ": chave única de " + tabela + colunas
								+ " sem tenant_id, que não é id, não deriva de FK composta e não está em ChavesGlobais");
					}
				}
			}
		}
		return violacoes;
	}

	/**
	 * CAF4.1 (spec F4, D2): o que falta a cada tabela do schema {@code equipe} para estar fechada: RLS ligada e forçada, exatamente a política
	 * {@code camada_da_equipe} (permissiva, todos os comandos, {@code USING} e {@code WITH CHECK} por {@code equipe.app_camada_atual() = 'equipe'}), nenhuma coluna
	 * {@code tenant_id}; e {@code equipe.app_camada_atual()} com a definição da V10 e sem SECURITY DEFINER. Vazio = tudo certo.
	 */
	static List<String> violacoesDaCamada(DataSource dono) throws SQLException {
		var v = new ArrayList<String>();
		try (Connection c = dono.getConnection(); Statement s = c.createStatement()) {
			var tabelas = new ArrayList<String>();
			try (ResultSet rs = s.executeQuery("SELECT c.relname FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'equipe' "
					+ "AND c.relkind IN ('r', 'p') ORDER BY 1")) {
				while (rs.next()) {
					tabelas.add(rs.getString(1));
				}
			}
			for (String tabela : tabelas) {
				try (ResultSet rs = s.executeQuery("SELECT relrowsecurity, relforcerowsecurity FROM pg_class WHERE oid = 'equipe." + tabela + "'::regclass")) {
					rs.next();
					if (!rs.getBoolean(1)) {
						v.add("equipe." + tabela + ": RLS desligada");
					}
					if (!rs.getBoolean(2)) {
						v.add("equipe." + tabela + ": RLS sem FORCE");
					}
				}
				try (ResultSet rs = s.executeQuery("SELECT 1 FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = '" + tabela
						+ "' AND column_name = 'tenant_id'")) {
					if (rs.next()) {
						v.add("equipe." + tabela + ": tem tenant_id");
					}
				}
				var politicas = new ArrayList<String>();
				try (ResultSet rs = s.executeQuery("SELECT polname, polpermissive, polcmd, polroles::text, coalesce(pg_get_expr(polqual, polrelid), ''), "
						+ "coalesce(pg_get_expr(polwithcheck, polrelid), '') FROM pg_policy WHERE polrelid = 'equipe." + tabela
						+ "'::regclass ORDER BY polname")) {
					while (rs.next()) {
						politicas.add(rs.getString(1));
						boolean certa = "camada_da_equipe".equals(rs.getString(1)) && rs.getBoolean(2) && "*".equals(rs.getString(3))
								&& "{0}".equals(rs.getString(4))
								&& daCamada(rs.getString(5)) && daCamada(rs.getString(6));
						if (!certa) {
							v.add("equipe." + tabela + ": a política " + rs.getString(1)
									+ " não é a camada_da_equipe (permissiva, todos os comandos, USING e WITH CHECK pela chave)");
						}
					}
				}
				if (!politicas.equals(List.of("camada_da_equipe"))) {
					v.add("equipe." + tabela + ": não tem exatamente a política camada_da_equipe: " + politicas);
				}
			}
			try (ResultSet rs = s
					.executeQuery("SELECT prosrc, prosecdef FROM pg_proc WHERE proname = 'app_camada_atual' AND pronamespace = 'equipe'::regnamespace")) {
				if (!rs.next()) {
					v.add("equipe.app_camada_atual(): não existe");
				}
				else {
					if (!normalizado(rs.getString(1)).equals("SELECT nullif(current_setting('app.camada', true), '')")) {
						v.add("equipe.app_camada_atual(): definição diferente da V10");
					}
					if (rs.getBoolean(2)) {
						v.add("equipe.app_camada_atual(): é SECURITY DEFINER");
					}
				}
			}
		}
		return v;
	}

	private static boolean daCamada(String expressao) {
		return sem(expressao.replace("equipe.", "").replace("::text", "")).equals("app_camada_atual='equipe'");
	}

	@Test
	void caf4_1_a_camada_da_equipe_cumpre_a_regra_em_toda_tabela_do_schema_equipe() throws Exception {
		var banco = PostgresDeTeste.migrado();
		assertThat(violacoesDaCamada(banco.comoDonoSemCliente())).isEmpty();
		// as de public seguem as regras da F2 sem mudança, e nada da camada mora em public
		assertThat(violacoesDeIsolamento(banco.comoDonoSemCliente())).isEmpty();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement();
				ResultSet rs = s
						.executeQuery("SELECT string_agg(c.relname, ',' ORDER BY c.relname) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
								+ "WHERE n.nspname = 'equipe' AND c.relkind IN ('r', 'p')")) {
			rs.next();
			// V10 (membro), V11 (acesso), V12 (o modelo comercial) e V14 (ativacao, da C1) V17 (cadastro, codigo e tentativa, da C2), V18 e V19 (resumo_do_cliente e atendimento_de_suporte, do suporte) e V25 (alerta_da_equipe, do suporte) e V27 (registro_de_acesso_do_membro, da J) e V29 (preco_do_plano, condicao_comercial, evento_da_assinatura e evento_asaas, da cobrança) e V34 (ia_regras_fixas_versao, ia_modelo_segmento_versao e ia_rascunho, da I1) e V39 (funcao_do_cliente, da O5) e V47 (ia_regras_da_agenda_versao, da AG4) e V57 (lead, dos leads do site): tudo fora de public
			assertThat(rs.getString(1))
					.isEqualTo(
							"acesso,alerta_da_equipe,assinatura,atendimento_de_suporte,ativacao,cadastro,codigo,condicao_comercial,conta,dados_cadastrais,evento_asaas,evento_da_assinatura,funcao_do_cliente,historico_da_conta_de_teste,ia_modelo_segmento_versao,ia_rascunho,ia_regras_da_agenda_versao,ia_regras_fixas_versao,lead,membro,membro_permissao,pagamento,plano,preco_do_plano,registro_de_acesso_do_membro,resumo_do_cliente,tentativa");
			assertThat(tabelasDeNegocio(c)).as("a camada não entra na lista das 67 de public").hasSize(67).doesNotContain("membro", "acesso", "conta", "plano",
					"assinatura", "pagamento", "ativacao", "resumo_do_cliente", "atendimento_de_suporte", "alerta_da_equipe", "registro_de_acesso_do_membro");
		}
	}

	@Test
	void caf4_1_tabela_nova_na_camada_sem_politica_ou_com_tenant_id_faz_o_teste_reprovar() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE TABLE equipe.nova (id bigint PRIMARY KEY, valor text)");
			s.execute("CREATE TABLE equipe.nova_com_cliente (id bigint PRIMARY KEY, tenant_id bigint)");
			s.execute("ALTER TABLE equipe.nova_com_cliente ENABLE ROW LEVEL SECURITY");
			s.execute("ALTER TABLE equipe.nova_com_cliente FORCE ROW LEVEL SECURITY");
			s.execute(
					"CREATE POLICY camada_da_equipe ON equipe.nova_com_cliente USING (equipe.app_camada_atual() = 'equipe') WITH CHECK (equipe.app_camada_atual() = 'equipe')");
		}
		assertThat(violacoesDaCamada(banco.comoDonoSemCliente())).contains("equipe.nova: RLS desligada", "equipe.nova: RLS sem FORCE",
				"equipe.nova: não tem exatamente a política camada_da_equipe: []", "equipe.nova_com_cliente: tem tenant_id")
				.noneMatch(v -> v.startsWith("equipe.nova_com_cliente: RLS") || v.startsWith("equipe.nova_com_cliente: não tem exatamente"));
	}

	@Test
	void caf4_1_politica_a_mais_ou_diferente_ou_funcao_alterada_faz_o_teste_reprovar() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			// uma política a mais soma por OR e abriria a camada para qualquer um
			s.execute("CREATE POLICY aberta ON equipe.membro USING (true)");
		}
		assertThat(violacoesDaCamada(banco.comoDonoSemCliente())).anyMatch(v -> v.startsWith("equipe.membro: a política aberta"))
				.contains("equipe.membro: não tem exatamente a política camada_da_equipe: [aberta, camada_da_equipe]");
		var outro = PostgresDeTeste.migrado();
		try (Connection c = outro.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE OR REPLACE FUNCTION equipe.app_camada_atual() RETURNS text LANGUAGE sql STABLE SECURITY DEFINER AS $$ SELECT 'equipe'::text $$");
		}
		assertThat(violacoesDaCamada(outro.comoDonoSemCliente())).contains("equipe.app_camada_atual(): definição diferente da V10",
				"equipe.app_camada_atual(): é SECURITY DEFINER");
	}

	@Test
	void caf2_1_o_schema_migrado_cumpre_a_regra_em_toda_tabela_de_negocio() throws Exception {
		var banco = PostgresDeTeste.migrado();
		assertThat(violacoesDeIsolamento(banco.comoDonoSemCliente())).isEmpty();
		try (Connection c = banco.comoDonoSemCliente().getConnection()) {
			// as 27 tabelas da D6, as 2 da F3b, as 3 da V13 (retomada), o aceite da C1, a da V16 (próximo passo) e a identidade do usuário da V17, o painel da V20 e o relatório emitido da V21 e o formulário de ativação da V22 e o valor médio da V26 (R3) e o aviso jurídico e o registro de acesso da V27 (J) e os contatos ignorados da V35 (G3) (limite_do_cliente e aviso_de_limite; a conferência por catálogo não depende de lista à mão; este número fixa a decisão)
			assertThat(tabelasDeNegocio(c)).hasSize(67);
			assertThat(tabelas(c).keySet().stream().filter(TabelasGlobais.MOTIVOS::containsKey).collect(Collectors.toSet()))
					.containsExactlyInAnyOrderElementsOf(TabelasGlobais.MOTIVOS.keySet());
		}
	}

	@Test
	void caf2_1_a_politica_do_cliente_e_por_id_e_nada_de_tenant_id_nele() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			try (ResultSet rs = s.executeQuery("SELECT relrowsecurity, relforcerowsecurity FROM pg_class WHERE oid = 'public.cliente'::regclass")) {
				rs.next();
				assertThat(rs.getBoolean(1)).isTrue();
				assertThat(rs.getBoolean(2)).isTrue();
			}
			try (ResultSet rs = s
					.executeQuery("SELECT pg_get_expr(polqual, polrelid) FROM pg_policy WHERE polrelid = 'public.cliente'::regclass AND polname = '"
							+ POLITICA + "'")) {
				assertThat(rs.next()).isTrue();
				assertThat(sem(rs.getString(1))).isEqualTo("id=app_cliente_atual");
			}
			assertThat(colunaTenant(s, "cliente")).isFalse();
		}
	}

	@Test
	void caf2_1_tabela_nova_sem_tenant_id_faz_o_teste_reprovar() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE TABLE tabela_nova (id bigint PRIMARY KEY, valor text)");
		}
		assertThat(violacoesDeIsolamento(banco.comoDonoSemCliente())).anyMatch(v -> v.startsWith("tabela_nova: sem tenant_id"));
	}

	@Test
	void caf2_1_tabela_nova_com_tenant_id_mas_sem_politica_faz_o_teste_reprovar() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("CREATE TABLE tabela_nova (id bigint PRIMARY KEY, tenant_id bigint NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id))");
			s.execute("ALTER TABLE tabela_nova ENABLE ROW LEVEL SECURITY");
		}
		assertThat(violacoesDeIsolamento(banco.comoDonoSemCliente()))
				.contains("tabela_nova: RLS sem FORCE", "tabela_nova: sem a política isolamento_por_cliente")
				.noneMatch(v -> v.startsWith("tabela_nova: tenant_id"));
	}

	@Test
	void caf2_1_tabela_global_com_tenant_id_ou_ausente_faz_o_teste_reprovar() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("ALTER TABLE meta ADD COLUMN tenant_id bigint");
		}
		assertThat(violacoesDeIsolamento(banco.comoDonoSemCliente())).contains("meta: é global e tem tenant_id");
	}

	@Test
	void caf2_2_toda_fk_entre_tabelas_de_negocio_leva_tenant_id_e_toda_chave_unica_tem_dono() throws Exception {
		var banco = PostgresDeTeste.migrado();
		assertThat(violacoesDeChaves(banco.comoDonoSemCliente())).isEmpty();
	}

	@Test
	void caf2_2_fk_simples_ou_chave_global_nova_faz_o_teste_reprovar() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			s.execute("ALTER TABLE fato ADD CONSTRAINT fato_simples FOREIGN KEY (conversa_id) REFERENCES conversa(id)");
			s.execute("ALTER TABLE servico ADD CONSTRAINT servico_webhook_global UNIQUE (webhook_url)");
		}
		assertThat(violacoesDeChaves(banco.comoDonoSemCliente())).anyMatch(v -> v.startsWith("fato_simples:"))
				.anyMatch(v -> v.contains("servico_webhook_global"));
	}

	@Test
	void caf2_2_as_chaves_globais_listadas_existem_de_verdade() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			for (String chave : ChavesGlobais.MOTIVOS.keySet()) {
				String tabela = chave.substring(0, chave.indexOf('('));
				String coluna = chave.substring(chave.indexOf('(') + 1, chave.length() - 1);
				try (ResultSet rs = s.executeQuery("SELECT 1 FROM pg_index i WHERE i.indisunique AND i.indrelid = 'public." + tabela + "'::regclass "
						+ "AND (SELECT array_agg(a.attname::text ORDER BY a.attnum) FROM pg_attribute a WHERE a.attrelid = i.indrelid "
						+ "AND a.attnum = ANY (i.indkey)) = ARRAY['" + coluna.replace(", ", "','") + "']")) {
					assertThat(rs.next()).as(chave).isTrue();
				}
			}
		}
	}

	@Test
	void caf2_3_o_usuario_da_aplicacao_nao_passa_por_cima_do_isolamento() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDonoSemCliente().getConnection(); Statement s = c.createStatement()) {
			try (ResultSet rs = s.executeQuery("SELECT rolsuper, rolbypassrls, oid FROM pg_roles WHERE rolname = '" + PostgresDeTeste.APP + "'")) {
				assertThat(rs.next()).isTrue();
				assertThat(rs.getBoolean(1)).as("superusuário").isFalse();
				assertThat(rs.getBoolean(2)).as("BYPASSRLS").isFalse();
			}
			try (ResultSet rs = s
					.executeQuery("SELECT count(*) FROM pg_class c JOIN pg_roles r ON r.oid = c.relowner JOIN pg_namespace n ON n.oid = c.relnamespace "
							+ "WHERE n.nspname = 'public' AND r.rolname = '" + PostgresDeTeste.APP + "'")) {
				rs.next();
				assertThat(rs.getLong(1)).as("objetos de public que a aplicação possui").isZero();
			}
			try (ResultSet rs = s
					.executeQuery("SELECT count(*) FROM pg_proc p JOIN pg_roles r ON r.oid = p.proowner JOIN pg_namespace n ON n.oid = p.pronamespace "
							+ "WHERE n.nspname = 'public' AND r.rolname = '" + PostgresDeTeste.APP + "'")) {
				rs.next();
				assertThat(rs.getLong(1)).as("funções que a aplicação possui").isZero();
			}
			assertThat(privilegios(s, "parceiro")).isEmpty();
			assertThat(privilegios(s, "flyway_schema_history")).isEmpty();
			assertThat(privilegios(s, "cliente")).containsExactly("SELECT");
			for (String sequencia : List.of("cliente_id_seq", "parceiro_id_seq")) {
				try (ResultSet rs = s.executeQuery(
						"SELECT has_sequence_privilege('" + PostgresDeTeste.APP + "', 'public." + sequencia + "', 'USAGE') OR has_sequence_privilege('"
								+ PostgresDeTeste.APP + "', 'public." + sequencia + "', 'SELECT')")) {
					rs.next();
					assertThat(rs.getBoolean(1)).as("a aplicação não usa a sequência " + sequencia).isFalse();
				}
			}
			// F3b (D11, D15): a aplicação só lê o limite e só lê e insere o aviso; C1 (D8): o aceite e a painel_auditoria (V28) só leem e inserem (o histórico não se corrige nem se apaga); P2 (V20): o painel_do_cliente e R3 (V26): o relatorio_config leem, inserem e atualizam, nunca apagam; o resto tem acesso total
			for (String tabela : tabelasDeNegocio(c)) {
				var esperados = switch (tabela) {
					case "limite_do_cliente" -> List.of("SELECT");
					case "aviso_de_limite", "aceite", "relatorio_emitido", "painel_auditoria", "agenda_evento" -> List.of("INSERT", "SELECT");
					// V27 (J): a reserva do aviso e o registro de acesso só se leem, se inserem e se apagam (o expurgo de 6 meses; nada se corrige)
					case "aviso_juridico", "registro_de_acesso", "contato_ignorado" -> List.of("DELETE", "INSERT", "SELECT");
					case "painel_do_cliente", "relatorio_config" -> List.of("INSERT", "SELECT", "UPDATE");
					default -> List.of("DELETE", "INSERT", "SELECT", "UPDATE");
				};
				assertThat(privilegios(s, tabela)).as(tabela).containsExactlyElementsOf(esperados);
			}
		}
	}

	private static List<String> privilegios(Statement s, String tabela) throws SQLException {
		var achados = new ArrayList<String>();
		for (String privilegio : List.of("DELETE", "INSERT", "SELECT", "UPDATE", "TRUNCATE", "REFERENCES", "TRIGGER")) {
			try (ResultSet rs = s.executeQuery("SELECT has_table_privilege('" + PostgresDeTeste.APP + "', 'public." + tabela + "', '" + privilegio + "')")) {
				rs.next();
				if (rs.getBoolean(1)) {
					achados.add(privilegio);
				}
			}
		}
		return achados;
	}
}
