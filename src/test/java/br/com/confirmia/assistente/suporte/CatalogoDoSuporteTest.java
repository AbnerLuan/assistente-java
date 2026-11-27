package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * O catálogo do banco das tabelas do suporte (spec Suporte; CAS.6 e CAS.11): o resumo só tem as colunas e os tipos da V18 (nenhuma de texto livre vindo da conversa), e a
 * camada da equipe protege as tabelas (RLS forçada, política única, sem tenant_id).
 */
class CatalogoDoSuporteTest {

	/** Coluna -> tipo, exatamente a V18 (nenhuma coluna de texto traz conteúdo de conversa: só estados e datas). */
	private static final Map<String, String> V18 = new LinkedHashMap<>();

	static {
		V18.put("cliente_id", "bigint");
		V18.put("situacao", "text");
		V18.put("assinatura", "text");
		V18.put("numeros_total", "integer");
		V18.put("numeros_conectados", "integer");
		V18.put("numero_pior_status", "text");
		V18.put("numero_pior_status_em", "timestamp with time zone");
		V18.put("ultima_recebida_em", "timestamp with time zone");
		V18.put("falhas_24h", "integer");
		V18.put("esperando_agora", "integer");
		V18.put("custo_ia_mes_usd", "numeric");
		V18.put("limite_custo_ia_usd", "numeric");
		V18.put("custo_ia_percentual", "integer");
		V18.put("inicio_do_teste", "date");
		V18.put("minutos_de_suporte_mes", "integer");
		V18.put("calculado_em", "timestamp with time zone");
		V18.put("erro_em", "timestamp with time zone");
	}

	private static Map<String, String> colunas(Connection c, String tabela) throws SQLException {
		var saida = new LinkedHashMap<String, String>();
		try (var s = c.prepareStatement(
				"SELECT column_name, data_type FROM information_schema.columns WHERE table_schema = 'equipe' AND table_name = ? ORDER BY ordinal_position")) {
			s.setString(1, tabela);
			try (var rs = s.executeQuery()) {
				while (rs.next()) {
					saida.put(rs.getString(1), rs.getString(2));
				}
			}
		}
		return saida;
	}

	@Test
	void cas6_o_resumo_so_tem_as_colunas_e_os_tipos_da_v18() throws SQLException {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection()) {
			assertThat(colunas(c, "resumo_do_cliente")).isEqualTo(V18);
		}
	}

	@Test
	void a_camada_protege_o_resumo_rls_forcada_politica_unica_e_sem_tenant_id() throws SQLException {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement()) {
			try (var rs = s.executeQuery("SELECT relrowsecurity, relforcerowsecurity FROM pg_class WHERE oid = 'equipe.resumo_do_cliente'::regclass")) {
				assertThat(rs.next()).isTrue();
				assertThat(rs.getBoolean(1)).isTrue();
				assertThat(rs.getBoolean(2)).isTrue();
			}
			try (var rs = s.executeQuery("SELECT string_agg(polname, ',') FROM pg_policy WHERE polrelid = 'equipe.resumo_do_cliente'::regclass")) {
				assertThat(rs.next()).isTrue();
				assertThat(rs.getString(1)).isEqualTo("camada_da_equipe");
			}
			assertThat(colunas(c, "resumo_do_cliente")).doesNotContainKey("tenant_id");
		}
	}

	@Test
	void a_aplicacao_le_insere_e_atualiza_o_resumo_mas_nao_apaga() throws SQLException {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT string_agg(privilege_type, ',' ORDER BY privilege_type) FROM information_schema.role_table_grants "
						+ "WHERE table_schema = 'equipe' AND table_name = 'resumo_do_cliente' AND grantee = '" + PostgresDeTeste.APP + "'")) {
			assertThat(rs.next()).isTrue();
			assertThat(rs.getString(1)).isEqualTo("INSERT,SELECT,UPDATE");
		}
	}
}
