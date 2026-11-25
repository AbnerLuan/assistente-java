package br.com.confirmia.assistente.base.banco;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.zaxxer.hikari.HikariDataSource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF1c.2: o adaptador da borda (D3) devolve o texto/tipo de hoje, pela regra da coluna, no PESSOAL (UTC) e no ATENDIMENTO
 * (America/Sao_Paulo), no PostgreSQL real do Testcontainers. O texto de data escrito sem fuso e relido dá o mesmo texto (D2).
 */
class AdaptadorDaBordaTest {

	private static final ZoneId UTC = ZoneId.of("UTC");
	private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

	private static PostgresDeTeste.Banco banco;
	private static HikariDataSource crua;
	private static DataSource pessoal;
	private static DataSource atendimento;
	private static HikariDataSource cruaDoAtendimento;

	@BeforeAll
	static void montar() {
		banco = PostgresDeTeste.migrado();
		// Um pool de cada fuso, contra o mesmo banco (cada um de uma conexão): é o que cada instalação faria
		crua = banco.poolCruDaApp(UTC);
		pessoal = AdaptadorDaBorda.envolver(crua, UTC);
		cruaDoAtendimento = banco.poolCruDaApp(SAO_PAULO);
		atendimento = AdaptadorDaBorda.envolver(cruaDoAtendimento, SAO_PAULO);
	}

	@AfterAll
	static void fechar() {
		crua.close();
		cruaDoAtendimento.close();
	}

	private static DataSource de(ZoneId fuso) {
		return fuso.equals(UTC) ? pessoal : atendimento;
	}

	private static void comoDono(String... comandos) throws Exception {
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
	}

	private static JdbcClient jdbc(ZoneId fuso) {
		return JdbcClient.create(de(fuso));
	}

	// --- datas: o texto sem fuso que o código escreve volta igual, no fuso da instalação ---

	@ParameterizedTest
	@ValueSource(strings = {"UTC", "America/Sao_Paulo"})
	void caf1c_2_data_escrita_sem_fuso_volta_como_o_mesmo_texto_com_segundos(String zona) throws Exception {
		ZoneId fuso = ZoneId.of(zona);
		var jdbc = jdbc(fuso);
		jdbc.sql("INSERT INTO painel_auditoria (login, metodo, rota, status, criado_em) VALUES ('x', 'GET', '/r" + zona.length() + "', 200, ?)")
				.param("2026-10-12T10:00:00").update();

		String getString = jdbc.sql("SELECT criado_em FROM painel_auditoria WHERE rota = '/r" + zona.length() + "'").query(String.class).single();
		assertThat(getString).isEqualTo("2026-10-12T10:00:00");
		// o mapa genérico (o que vira o JSON da API) e o getObject também
		var linha = jdbc.sql("SELECT criado_em FROM painel_auditoria WHERE rota = '/r" + zona.length() + "'").query().singleRow();
		assertThat(linha.get("criado_em")).isEqualTo("2026-10-12T10:00:00");
		// o instante guardado é o do fuso da instalação (a sessão e o adaptador usam o mesmo)
		Instant esperado = java.time.LocalDateTime.parse("2026-10-12T10:00:00").atZone(fuso).toInstant();
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT extract(epoch FROM criado_em) FROM painel_auditoria WHERE rota = '/r" + zona.length() + "'")) {
			rs.next();
			assertThat(rs.getLong(1)).isEqualTo(esperado.getEpochSecond());
		}
	}

	@Test
	void caf1c_2_o_mesmo_instante_sai_com_a_hora_do_fuso_de_cada_instalacao() throws Exception {
		comoDono("INSERT INTO painel_auditoria (login, metodo, rota, status, criado_em) VALUES ('x', 'GET', '/instante', 200, '2026-10-12T13:00:00+00:00')");
		String sql = "SELECT criado_em FROM painel_auditoria WHERE rota = '/instante'";
		assertThat(jdbc(UTC).sql(sql).query(String.class).single()).isEqualTo("2026-10-12T13:00:00");
		assertThat(jdbc(SAO_PAULO).sql(sql).query(String.class).single()).isEqualTo("2026-10-12T10:00:00");
	}

	@ParameterizedTest
	@ValueSource(strings = {"UTC", "America/Sao_Paulo"})
	void caf1c_2_o_log_do_servidor_leva_sempre_os_milissegundos_e_so_ele(String zona) throws Exception {
		var jdbc = jdbc(ZoneId.of(zona));
		jdbc.sql("INSERT INTO log_servidor (criado_em, nivel, origem, mensagem) VALUES (?, 'INFO', 'o', ?)")
				.params("2026-10-12T10:00:00.123", "ms-" + zona.length())
				.update();
		jdbc.sql("INSERT INTO log_servidor (criado_em, nivel, origem, mensagem) VALUES (?, 'INFO', 'o', ?)")
				.params("2026-10-12T10:00:00.000", "seg-" + zona.length())
				.update();
		assertThat(jdbc.sql("SELECT criado_em FROM log_servidor WHERE mensagem = ?").param("ms-" + zona.length()).query(String.class).single())
				.isEqualTo("2026-10-12T10:00:00.123");
		assertThat(jdbc.sql("SELECT criado_em FROM log_servidor WHERE mensagem = ?").param("seg-" + zona.length()).query(String.class).single())
				.isEqualTo("2026-10-12T10:00:00.000");
		// coluna calculada não tem origem: formato geral, sem milissegundos
		assertThat(jdbc.sql("SELECT max(criado_em) FROM log_servidor").query(String.class).single()).isEqualTo("2026-10-12T10:00:00");
	}

	@Test
	void caf1c_2_as_chaves_da_central_sao_texto_cru_e_nao_passam_pela_regra_de_data() {
		var jdbc = jdbc(SAO_PAULO);
		jdbc.sql("INSERT INTO central_lembrete (pendencia_id, lembrar_em, reservado_em) VALUES (7, ?, ?)")
				.params("2026-12-01T09:00:00-03:00", "2026-10-12T10:00:00").update();
		jdbc.sql("INSERT INTO central_revisao (competencia, gerada_em, reservado_em) VALUES ('2026-10', ?, ?)")
				.params("2026-11-01T03:00:00Z", "2026-10-12T10:00:00")
				.update();
		assertThat(jdbc.sql("SELECT lembrar_em FROM central_lembrete WHERE pendencia_id = 7").query(String.class).single())
				.isEqualTo("2026-12-01T09:00:00-03:00");
		assertThat(jdbc.sql("SELECT gerada_em FROM central_revisao").query(String.class).single()).isEqualTo("2026-11-01T03:00:00Z");
		// a coluna de data ao lado continua pela regra geral
		assertThat(jdbc.sql("SELECT reservado_em FROM central_lembrete WHERE pendencia_id = 7").query(String.class).single()).isEqualTo("2026-10-12T10:00:00");
		// comparação de texto contra a chave (o que o repositório da Central faz)
		assertThat(jdbc.sql("SELECT count(*) FROM central_lembrete WHERE pendencia_id = 7 AND lembrar_em = ?").param("2026-12-01T09:00:00-03:00")
				.query(Long.class).single()).isEqualTo(1L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"UTC", "America/Sao_Paulo"})
	void caf1c_2_o_dia_do_aviso_do_limite_e_date_e_volta_como_aaaa_mm_dd(String zona) throws Exception {
		var jdbc = jdbc(ZoneId.of(zona));
		comoDono("INSERT INTO numero (instancia, apelido, criado_em) VALUES ('inst-" + zona.length() + "', 'a', now())");
		long numero = jdbc.sql("SELECT id FROM numero WHERE instancia = 'inst-" + zona.length() + "'").query(Long.class).single();
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em, limite_avisado_em) VALUES (?, 'j', 'individual', ?, ?)")
				.params(numero, "2026-10-12T10:00:00", "2026-10-12")
				.update();
		assertThat(jdbc.sql("SELECT limite_avisado_em FROM conversa WHERE numero_id = ?").param(numero).query(String.class).single()).isEqualTo("2026-10-12");
		assertThat(jdbc.sql("SELECT limite_avisado_em FROM conversa WHERE numero_id = ?").param(numero).query().singleRow().get("limite_avisado_em"))
				.isEqualTo("2026-10-12");
		// o UPDATE do LimiteDiario: IS DISTINCT FROM com o texto do dia
		assertThat(jdbc.sql("UPDATE conversa SET limite_avisado_em = ? WHERE numero_id = ? AND limite_avisado_em IS DISTINCT FROM ?")
				.params("2026-10-12", numero, "2026-10-12")
				.update()).isZero();
		assertThat(jdbc.sql("UPDATE conversa SET limite_avisado_em = ? WHERE numero_id = ? AND limite_avisado_em IS DISTINCT FROM ?")
				.params("2026-10-13", numero, "2026-10-13")
				.update()).isOne();
	}

	@Test
	void caf1c_2_nulo_continua_nulo_em_todos_os_tipos() throws Exception {
		comoDono("INSERT INTO numero (instancia, apelido, criado_em) VALUES ('nulo', 'a', now())");
		var jdbc = jdbc(SAO_PAULO);
		var linha = jdbc.sql("SELECT status_em, telefone, principal FROM numero WHERE instancia = 'nulo'").query().singleRow();
		assertThat(linha.get("status_em")).isNull();
		assertThat(jdbc.sql("SELECT status_em FROM numero WHERE instancia = 'nulo'").query(String.class).optional()).isEmpty();
		comoDono("INSERT INTO servico (nome, webhook_url, criado_em) VALUES ('s-nulo', 'http://x', now())",
				"INSERT INTO painel_auditoria (login, metodo, rota, status, criado_em) VALUES ('x', 'GET', '/nulo', 200, now())");
		assertThat(jdbc.sql("SELECT alvo FROM painel_auditoria WHERE rota = '/nulo'").query().singleRow().get("alvo")).isNull();
	}

	// --- json e jsonb: o texto guardado, nunca PGobject ---

	@Test
	void caf1c_2_json_volta_como_string_com_a_ordem_das_chaves_os_espacos_e_o_escape_de_nul() {
		var jdbc = jdbc(UTC);
		String texto = "{\"b\": 1.50,  \"a\": \"\\u0000x\", \"c\": [3, 1]}";
		jdbc.sql("INSERT INTO servico (nome, webhook_url, headers_json, criado_em) VALUES ('s-json', 'http://x', ?, ?)").params(texto, "2026-10-12T10:00:00")
				.update();
		assertThat(jdbc.sql("SELECT headers_json FROM servico WHERE nome = 's-json'").query(String.class).single()).isEqualTo(texto);
		Object genericoo = jdbc.sql("SELECT headers_json FROM servico WHERE nome = 's-json'").query().singleRow().get("headers_json");
		assertThat(genericoo).isInstanceOf(String.class).isEqualTo(texto);
		// o padrão da coluna
		jdbc.sql("INSERT INTO servico (nome, webhook_url, criado_em) VALUES ('s-padrao', 'http://x', ?)").param("2026-10-12T10:00:00").update();
		assertThat(jdbc.sql("SELECT headers_json FROM servico WHERE nome = 's-padrao'").query(String.class).single()).isEqualTo("{}");
	}

	@Test
	void caf1c_2_jsonb_tambem_volta_como_string() {
		var jdbc = jdbc(UTC);
		jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, ferramentas_json, criado_em, atualizado_em) VALUES ('a-jsonb', 'p', 'm', ?, ?, ?)")
				.params("[\"lembretes\", \"fatos\"]", "2026-10-12T10:00:00", "2026-10-12T10:00:00").update();
		Object valor = jdbc.sql("SELECT ferramentas_json FROM agente WHERE nome = 'a-jsonb'").query().singleRow().get("ferramentas_json");
		assertThat(valor).isInstanceOf(String.class).isEqualTo("[\"lembretes\", \"fatos\"]");
	}

	// --- boolean: Integer 0/1 nas leituras genéricas, boolean em getBoolean ---

	@Test
	void caf1c_2_boolean_sai_como_inteiro_0_1_em_getObject_getInt_getLong_e_getString_e_como_boolean_em_getBoolean() throws Exception {
		comoDono("INSERT INTO numero (instancia, apelido, criado_em, principal, ativo) VALUES ('bool-a', 'a', now(), true, false)");
		try (Connection c = pessoal.getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT principal, ativo FROM numero WHERE instancia = 'bool-a'")) {
			rs.next();
			assertThat(rs.getObject(1)).isEqualTo(1);
			assertThat(rs.getObject("ativo")).isEqualTo(0);
			assertThat(rs.getInt(1)).isEqualTo(1);
			assertThat(rs.getInt("ativo")).isZero();
			assertThat(rs.getLong(1)).isEqualTo(1L);
			assertThat(rs.getString(1)).isEqualTo("1");
			assertThat(rs.getString("ativo")).isEqualTo("0");
			assertThat(rs.getBoolean(1)).isTrue();
			assertThat(rs.getBoolean("ativo")).isFalse();
			assertThat(rs.wasNull()).isFalse();
		}
		var linha = jdbc(UTC).sql("SELECT principal, ativo FROM numero WHERE instancia = 'bool-a'").query().singleRow();
		assertThat(linha).containsEntry("principal", 1).containsEntry("ativo", 0);
		// coluna calculada booleana (o que o painel monta)
		assertThat(jdbc(UTC).sql("SELECT (ativo = false) AS fora FROM numero WHERE instancia = 'bool-a'").query().singleRow().get("fora")).isEqualTo(1);
		assertThat(jdbc(UTC).sql("SELECT principal FROM numero WHERE instancia = 'bool-a'").query(Integer.class).single()).isEqualTo(1);
		assertThat(jdbc(UTC).sql("SELECT ativo FROM numero WHERE instancia = 'bool-a'").query(Boolean.class).single()).isFalse();
	}

	@Test
	void caf1c_2_booleano_nulo_vira_nulo_e_wasnull_responde() throws Exception {
		try (Connection c = pessoal.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery("SELECT NULL::boolean AS b, 5 AS n")) {
			rs.next();
			assertThat(rs.getObject(1)).isNull();
			assertThat(rs.getInt(1)).isZero();
			assertThat(rs.wasNull()).isTrue();
			assertThat(rs.getString("b")).isNull();
			assertThat(rs.getInt("n")).isEqualTo(5);
			assertThat(rs.wasNull()).isFalse();
		}
	}

	@Test
	void caf1c_2_bigint_sai_como_integer_quando_cabe_e_long_quando_nao_como_o_sqlite() {
		Map<String, Object> linha = jdbc(UTC).sql("SELECT 12::bigint AS pequeno, 3000000000::bigint AS grande, NULL::bigint AS nulo").query().singleRow();
		assertThat(linha.get("pequeno")).isInstanceOf(Integer.class).isEqualTo(12);
		assertThat(linha.get("grande")).isInstanceOf(Long.class).isEqualTo(3_000_000_000L);
		assertThat(linha.get("nulo")).isNull();
		// getLong e getInt seguem como o chamador pede
		assertThat(jdbc(UTC).sql("SELECT 12::bigint").query(Long.class).single()).isEqualTo(12L);
		assertThat(jdbc(UTC).sql("SELECT count(*) FROM numero WHERE false").query().singleRow().get("count")).isEqualTo(0);
	}

	@Test
	void caf1c_2_os_outros_tipos_passam_sem_mudar() {
		Map<String, Object> linha = jdbc(UTC).sql("SELECT 12::bigint AS n, 1.5::double precision AS d, 'ç'::text AS t").query().singleRow();
		assertThat(linha.get("n")).isEqualTo(12);
		assertThat(linha.get("d")).isEqualTo(1.5);
		assertThat(linha.get("t")).isEqualTo("ç");
	}
}
