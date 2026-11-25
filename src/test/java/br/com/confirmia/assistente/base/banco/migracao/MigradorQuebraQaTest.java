package br.com.confirmia.assistente.base.banco.migracao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.nio.file.Path;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * QA da F1c: tentativas de quebrar o migrador SQLite para PostgreSQL. Datas com e sem fração e fuso, texto com emoji e acento, JSON fora de
 * ordem, boolean 0/1, tabela vazia e a prova de que a conferência (contagem + hash) acusa divergência (gatilho no destino que adultera o
 * que foi gravado). Só dado sintético.
 */
class MigradorQuebraQaTest {

	private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

	private static String um(Banco banco, String consulta) throws Exception {
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			return rs.next() ? rs.getString(1) : null;
		}
	}

	private static Instant instante(Banco banco, String consulta) throws Exception {
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getObject(1, OffsetDateTime.class).toInstant();
		}
	}

	private static void comoDono(Banco banco, String... comandos) throws Exception {
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
	}

	private static long linhasNoDestino(Banco banco) throws Exception {
		return Long.parseLong(um(banco, "SELECT (SELECT count(*) FROM fato) + (SELECT count(*) FROM numero) + (SELECT count(*) FROM conversa) "
				+ "+ (SELECT count(*) FROM mensagem) + (SELECT count(*) FROM uso) + (SELECT count(*) FROM servico)"));
	}

	// --- datas ---

	static List<Arguments> datas() {
		return List.of(
				Arguments.of("sem segundos", "2026-11-24T10:00", "America/Sao_Paulo", "2026-11-24T13:00:00Z"),
				Arguments.of("fração de 1 dígito", "2026-11-24T10:00:00.5", "America/Sao_Paulo", "2026-11-24T13:00:00.500Z"),
				Arguments.of("fração de 9 dígitos é truncada em microssegundos", "2026-11-24T10:00:00.123456789", "UTC", "2026-11-24T10:00:00.123456Z"),
				Arguments.of("fração .9999999 trunca, não arredonda", "2026-11-24T10:00:00.9999999", "UTC", "2026-11-24T10:00:00.999999Z"),
				Arguments.of("Z manda sobre o fuso", "2026-11-24T10:00:00Z", "America/Sao_Paulo", "2026-11-24T10:00:00Z"),
				Arguments.of("deslocamento +05:30", "2026-11-24T10:00:00+05:30", "America/Sao_Paulo", "2026-11-24T04:30:00Z"),
				Arguments.of("deslocamento sem dois-pontos -0300", "2026-11-24T10:00:00-0300", "UTC", "2026-11-24T13:00:00Z"),
				Arguments.of("espaço no lugar do T com fração e deslocamento", "2026-11-24 10:00:00.250+00:00", "America/Sao_Paulo",
						"2026-11-24T10:00:00.250Z"),
				Arguments.of("virada de ano em São Paulo", "2026-12-31T23:59:59", "America/Sao_Paulo", "2027-01-01T02:59:59Z"),
				Arguments.of("29 de fevereiro de ano bissexto", "2028-02-29T12:00:00", "UTC", "2028-02-29T12:00:00Z"),
				Arguments.of("ano 1 (limite inferior do PostgreSQL com data de 4 dígitos)", "0001-01-01T00:00:00Z", "UTC", "0001-01-01T00:00:00Z"),
				Arguments.of("ano 0000 (o PostgreSQL grava como 1 a.C. e devolve o mesmo instante)", "0000-01-01T00:00:00Z", "UTC", "0000-01-01T00:00:00Z"),
				Arguments.of("ano 9999", "9999-12-31T23:59:59.999999Z", "UTC", "9999-12-31T23:59:59.999999Z"),
				Arguments.of("lacuna do horário de verão em Nova York (2:30 não existe)", "2026-03-08T02:30:00", "America/New_York",
						"2026-03-08T07:30:00Z"),
				Arguments.of("repetição do horário de verão em Nova York (1:30 ocorre duas vezes: vale a primeira)", "2026-11-01T01:30:00",
						"America/New_York", "2026-11-01T05:30:00Z"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("datas")
	void qa_f1c_data_chega_no_instante_certo_e_a_conferencia_fecha(String caso, String texto, String fuso, String esperado) throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("INSERT INTO numero (id, instancia, apelido, criado_em, status_em) VALUES (1, 'i', 'a', ?, ?)", texto, texto);
			var banco = PostgresDeTeste.migrado();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), ZoneId.of(fuso));
			assertThat(conferencia.ok()).as(conferencia.texto()).isTrue();
			assertThat(instante(banco, "SELECT criado_em FROM numero")).isEqualTo(Instant.parse(esperado));
			assertThat(instante(banco, "SELECT status_em FROM numero")).isEqualTo(Instant.parse(esperado));
		}
	}

	@ParameterizedTest(name = "recusa limpa: {0}")
	@MethodSource("datasRecusadas")
	void qa_f1c_data_malformada_e_recusada_com_erro_de_migracao_e_nada_gravado(String caso, String texto) throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (1, 'i', 'a', ?)", texto);
			var banco = PostgresDeTeste.migrado();
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP)).isInstanceOf(ErroDeMigracao.class)
					.hasMessageContaining("coluna criado_em");
			assertThat(um(banco, "SELECT count(*) FROM numero")).isEqualTo("0");
		}
	}

	static List<Arguments> datasRecusadas() {
		return List.of(Arguments.of("z minúsculo", "2026-11-24T10:00:00z"), Arguments.of("deslocamento +25:00", "2026-11-24T10:00:00+25:00"),
				Arguments.of("espaços nas pontas", " 2026-11-24T10:00:00"), Arguments.of("barra no lugar de hífen", "2026/11/24T10:00:00"),
				Arguments.of("só hora", "10:00:00"), Arguments.of("5 dígitos de ano", "12026-11-24T10:00:00"),
				Arguments.of("segundo 60", "2026-11-24T10:00:60"), Arguments.of("fração com 10 dígitos", "2026-11-24T10:00:00.1234567890"),
				Arguments.of("quebra de linha no fim", "2026-11-24T10:00:00\n"));
	}

	// --- texto ---

	static List<Arguments> textos() {
		return List.of(
				Arguments.of("emoji, acento e CJK", "Olá 😀 ação 日本語 𝄞"),
				Arguments.of("acento decomposto (NFD) não vira NFC", "e\u0301 a\u0303"),
				Arguments.of("CRLF, tab e separadores de linha unicode", "a\r\nb\tc\u2028d\u2029e\u0085f"),
				Arguments.of("controle U+0001 e DEL", "a\u0001b\u007fc"),
				Arguments.of("não-caracteres e U+FFFD", "a\uffffb\ufffe\ufffd"),
				Arguments.of("string vazia (não vira nulo)", ""),
				Arguments.of("a palavra NULL e aspas", "NULL ' \" \\ ; -- /* */ $$ %s ?"),
				Arguments.of("espaços nas pontas preservados", "  \u00a0x\u3000 "),
				Arguments.of("texto grande (1 MB)", "ab😀".repeat(250_000)));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("textos")
	void qa_f1c_texto_chega_byte_a_byte_igual(String caso, String valor) throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("INSERT INTO mensagem (id, conversa_id, jid, papel, conteudo, criado_em) VALUES (100, 3, 'j', 'user', ?, '2026-11-24T09:01:00')", valor);
			origem.sql("UPDATE conversa SET apelido = ? WHERE id = 10", valor);
			var banco = PostgresDeTeste.migrado();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP);
			assertThat(conferencia.ok()).as(conferencia.texto()).isTrue();
			assertThat(um(banco, "SELECT conteudo FROM mensagem WHERE id = 100")).isEqualTo(valor);
			assertThat(um(banco, "SELECT apelido FROM conversa WHERE id = 10")).isEqualTo(valor);
			assertThat(um(banco, "SELECT (apelido IS NULL)::text FROM conversa WHERE id = 10")).isEqualTo("false");
		}
	}

	@Test
	void qa_f1c_surrogate_solto_no_sqlite_e_recusado_sem_vazar_o_conteudo() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("INSERT INTO mensagem (id, conversa_id, jid, papel, conteudo, criado_em) VALUES (100, 3, 'j', 'user', ?, '2026-11-24T09:01:00')",
					"abc\ud800def");
			var banco = PostgresDeTeste.migrado();
			// o driver do SQLite grava surrogate solto como "?" ou o lança como erro; qualquer das duas é aceita, desde que nunca um 500 cru
			try {
				var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP);
				assertThat(conferencia.ok()).isTrue();
				assertThat(um(banco, "SELECT conteudo FROM mensagem WHERE id = 100")).doesNotContain("\ud800");
			}
			catch (ErroDeMigracao esperado) {
				assertThat(esperado.getMessage()).doesNotContain("abc");
			}
		}
	}

	@Disabled("Achado QA F1c: bytes UTF-8 inválidos no SQLite viram U+FFFD em silêncio e a conferência fecha OK (o hash é do texto já trocado)")
	@Test
	void qa_f1c_sondagem_texto_com_bytes_utf8_invalidos_no_sqlite() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("INSERT INTO mensagem (id, conversa_id, jid, papel, conteudo, criado_em) VALUES (100, 3, 'j', 'user', CAST(x'61ff62' AS TEXT), "
					+ "'2026-11-24T09:01:00')");
			var banco = PostgresDeTeste.migrado();
			// Corrupção silenciosa seria: migrar "ok" gravando U+FFFD no lugar do byte inválido. O aceitável é recusar ou, no mínimo, não passar calado.
			try {
				var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP);
				String gravado = um(banco, "SELECT conteudo FROM mensagem WHERE id = 100");
				assertThat(gravado).as("conteúdo gravado a partir de bytes UTF-8 inválidos (conferência ok=" + conferencia.ok() + ")")
						.doesNotContain("\ufffd");
			}
			catch (ErroDeMigracao recusado) {
				assertThat(recusado.getMessage()).contains("mensagem");
			}
		}
	}

	// --- JSON ---

	@Test
	void qa_f1c_json_fora_de_ordem_com_escapes_e_espacos_chega_com_o_texto_exato_nas_colunas_json() throws Exception {
		String headers = "{ \"z\" : 1.50 ,\n \"a\":\"\\u00e7\\u0000\\ud83d\\ude00\", \"m\" : [ 3, 2,1 ], \"a\" : \"duplicada\" }";
		String horario = "{\"sex\": [[\"08:00\",\"18:00\"]],\"seg\":[[\"08:00\", \"12:00\"]]}";
		String dados = "{\"b\":1e2,\"a\":-0.0}";
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("UPDATE servico SET headers_json = ?", headers);
			origem.sql("UPDATE atendimento_config SET horario_json = ?", horario);
			origem.sql("UPDATE atendimento_evento SET dados_json = ?", dados);
			origem.sql("UPDATE painel_auditoria SET alvo = ? WHERE id = 1", "[]");
			var banco = PostgresDeTeste.migrado();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP);
			assertThat(conferencia.ok()).as(conferencia.texto()).isTrue();
			assertThat(um(banco, "SELECT headers_json::text FROM servico")).isEqualTo(headers);
			assertThat(um(banco, "SELECT horario_json::text FROM atendimento_config")).isEqualTo(horario);
			assertThat(um(banco, "SELECT dados_json::text FROM atendimento_evento")).isEqualTo(dados);
			assertThat(um(banco, "SELECT alvo::text FROM painel_auditoria WHERE id = 1")).isEqualTo("[]");
		}
	}

	@Test
	void qa_f1c_jsonb_com_chaves_fora_de_ordem_numeros_equivalentes_e_chave_duplicada_confere() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("UPDATE agente SET ferramentas_json = ?", "[{\"z\": 1.50, \"a\": 1e2, \"a\": 7, \"m\": 12345678901234567890.123456789}, 0.0, -0, 1E-7, \"\\u00e7\", null, true]");
			origem.sql("UPDATE atendimento_config SET comandos_autorizados_json = ?", "{\"b\":[1,2,{\"y\":0.10,\"x\":1e400}],\"a\":\"\\ud83d\\ude00\"}");
			var banco = PostgresDeTeste.migrado();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP);
			assertThat(conferencia.ok()).as(conferencia.texto()).isTrue();
			assertThat(um(banco, "SELECT (ferramentas_json->0->>'a')::text FROM agente WHERE id = 2")).isEqualTo("7");
			assertThat(um(banco, "SELECT ferramentas_json->>4 FROM agente WHERE id = 2")).isEqualTo("ç");
			assertThat(um(banco, "SELECT comandos_autorizados_json->>'a' FROM atendimento_config")).isEqualTo("😀");
		}
	}

	@Test
	void qa_f1c_json_com_escape_de_surrogate_solto_nunca_estoura_excecao_crua() throws Exception {
		for (String coluna : List.of("servico.headers_json", "agente.ferramentas_json")) {
			try (var origem = SqliteSintetico.comCasosDeBorda()) {
				String[] partes = coluna.split("\\.");
				origem.sql("UPDATE " + partes[0] + " SET " + partes[1] + " = ?", "[\"\\ud800\"]");
				var banco = PostgresDeTeste.migrado();
				try {
					assertThat(MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP).ok()).as(coluna).isTrue();
				}
				catch (ErroDeMigracao esperado) {
					assertThat(esperado.getMessage()).as(coluna).doesNotContain("ud800");
					assertThat(linhasNoDestino(banco)).isZero();
				}
			}
		}
	}

	@Test
	void qa_f1c_json_muito_aninhado_ou_so_escalar_nao_derruba_o_migrador() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("UPDATE agente SET ferramentas_json = ?", "[".repeat(400) + "]".repeat(400));
			origem.sql("UPDATE servico SET headers_json = ?", "\"so uma string\"");
			var banco = PostgresDeTeste.migrado();
			assertThat(MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP).ok()).isTrue();
		}
	}

	// --- boolean, real, inteiro, vazio ---

	@Test
	void qa_f1c_todo_boolean_0_e_1_vira_boolean_e_valor_fora_disso_e_recusado() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("UPDATE conversa SET autorizada = 0, responder_sempre = 1 WHERE id = 3");
			origem.sql("UPDATE conversa SET autorizada = 1, responder_sempre = 1 WHERE id = 10");
			origem.sql("UPDATE servico SET ativo = 0, permite_rede_interna = 0");
			origem.sql("UPDATE painel_usuario SET ativo = 0, trocar_senha = 1");
			origem.sql("UPDATE lembrete SET cancelado = 0");
			var banco = PostgresDeTeste.migrado();
			assertThat(MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP).ok()).isTrue();
			assertThat(um(banco, "SELECT autorizada::text || responder_sempre::text FROM conversa WHERE id = 3")).isEqualTo("falsetrue");
			assertThat(um(banco, "SELECT autorizada::text || responder_sempre::text FROM conversa WHERE id = 10")).isEqualTo("truetrue");
			assertThat(um(banco, "SELECT ativo::text || permite_rede_interna::text FROM servico")).isEqualTo("falsefalse");
			assertThat(um(banco, "SELECT ativo::text || trocar_senha::text FROM painel_usuario")).isEqualTo("falsetrue");
			assertThat(um(banco, "SELECT cancelado::text FROM lembrete")).isEqualTo("false");
		}
	}

	@Test
	void qa_f1c_reais_extremos_chegam_iguais_e_a_conferencia_fecha() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("INSERT INTO uso (id, jid, modelo, tipo, custo_usd, criado_em) VALUES (1, 'j', 'm', 'resposta', 1.7976931348623157e308, '2026-11-24T09:00:00')");
			origem.sql("INSERT INTO uso (id, jid, modelo, tipo, custo_usd, criado_em) VALUES (2, 'j', 'm', 'resposta', 4.9e-324, '2026-11-24T09:00:00')");
			origem.sql("INSERT INTO uso (id, jid, modelo, tipo, custo_usd, criado_em) VALUES (3, 'j', 'm', 'resposta', -0.0, '2026-11-24T09:00:00')");
			origem.sql("INSERT INTO uso (id, jid, modelo, tipo, custo_usd, criado_em) VALUES (4, 'j', 'm', 'resposta', 0.1, '2026-11-24T09:00:00')");
			origem.sql("INSERT INTO uso (id, jid, modelo, tipo, custo_usd, criado_em) VALUES (5, 'j', 'm', 'resposta', 123456789012345678, '2026-11-24T09:00:00')");
			origem.sql("INSERT INTO uso (id, jid, modelo, tipo, custo_usd, criado_em, tokens_entrada, tokens_saida) VALUES (6, 'j', 'm', 'resposta', 0, "
					+ "'2026-11-24T09:00:00', 9223372036854775807, -9223372036854775808)");
			var banco = PostgresDeTeste.migrado();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP);
			assertThat(conferencia.ok()).as(conferencia.texto()).isTrue();
			assertThat(um(banco, "SELECT custo_usd::text FROM uso WHERE id = 1")).isEqualTo("1.7976931348623157e+308");
			assertThat(um(banco, "SELECT custo_usd::text FROM uso WHERE id = 4")).isEqualTo("0.1");
			assertThat(um(banco, "SELECT tokens_entrada::text || ',' || tokens_saida::text FROM uso WHERE id = 6"))
					.isEqualTo("9223372036854775807,-9223372036854775808");
		}
	}

	@Test
	void qa_f1c_real_infinito_no_sqlite_nao_estoura_excecao_crua() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("INSERT INTO uso (id, jid, modelo, tipo, custo_usd, criado_em) VALUES (1, 'j', 'm', 'resposta', 9e999, '2026-11-24T09:00:00')");
			var banco = PostgresDeTeste.migrado();
			try {
				assertThat(MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP).ok()).isTrue();
			}
			catch (ErroDeMigracao esperado) {
				assertThat(um(banco, "SELECT count(*) FROM uso")).isEqualTo("0");
			}
		}
	}

	@Test
	void qa_f1c_uma_tabela_vazia_no_meio_de_um_banco_cheio_confere_com_zero_e_hash_zero() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("DELETE FROM fato");
			origem.sql("DELETE FROM perfil");
			var banco = PostgresDeTeste.migrado();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SP);
			assertThat(conferencia.ok()).isTrue();
			var fato = conferencia.tabelas().stream().filter(l -> l.tabela().equals("fato")).findFirst().orElseThrow();
			assertThat(fato.origem()).isZero();
			assertThat(fato.destino()).isZero();
			assertThat(fato.hashOrigem()).isEqualTo("0".repeat(64)).isEqualTo(fato.hashDestino());
			assertThat(um(banco, "SELECT count(*) FROM fato")).isEqualTo("0");
		}
	}

	// --- a conferência acusa divergência ---

	private static void gatilho(Banco banco, String tabela, String corpo) throws Exception {
		comoDono(banco, "CREATE FUNCTION f_qa_" + tabela + "() RETURNS trigger LANGUAGE plpgsql AS $f$ BEGIN " + corpo + " END $f$",
				"CREATE TRIGGER t_qa BEFORE INSERT ON " + tabela + " FOR EACH ROW EXECUTE FUNCTION f_qa_" + tabela + "()");
	}

	private static void esperaDivergencia(Path origem, Banco banco, String tabela) throws Exception {
		assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem, banco.comoDono(), SP)).isInstanceOf(ErroDeMigracao.class)
				.hasMessageContaining("A conferência divergiu").hasMessageContaining(tabela).hasMessageContaining("DIVERGE")
				.hasMessageNotContaining(SqliteSintetico.CONTEUDO_SECRETO);
		// a transação foi desfeita: nada ficou gravado
		assertThat(linhasNoDestino(banco)).isZero();
	}


	@Test
	void qa_f1c_conferencia_acusa_texto_adulterado_no_destino() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migrado();
			gatilho(banco, "fato", "NEW.texto := NEW.texto || ' '; RETURN NEW;");
			esperaDivergencia(origem.arquivo(), banco, "fato");
		}
	}

	@Test
	void qa_f1c_conferencia_acusa_linha_perdida_no_destino_pela_contagem() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migrado();
			gatilho(banco, "fato", "RETURN NULL;");
			esperaDivergencia(origem.arquivo(), banco, "fato");
		}
	}

	@Test
	void qa_f1c_conferencia_acusa_data_deslocada_em_um_microssegundo() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migrado();
			gatilho(banco, "numero", "NEW.criado_em := NEW.criado_em + interval '1 microsecond'; RETURN NEW;");
			esperaDivergencia(origem.arquivo(), banco, "numero");
		}
	}

	@Test
	void qa_f1c_conferencia_acusa_boolean_invertido() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migrado();
			gatilho(banco, "painel_usuario", "NEW.ativo := NOT NEW.ativo; RETURN NEW;");
			esperaDivergencia(origem.arquivo(), banco, "painel_usuario");
		}
	}

	@Test
	void qa_f1c_conferencia_acusa_real_com_um_bit_de_diferenca() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migrado();
			gatilho(banco, "uso", "NEW.custo_usd := NEW.custo_usd * (1 + 1e-15); RETURN NEW;");
			// custo 0 não muda com o fator: o 0.0123456789 da linha 2 muda
			esperaDivergencia(origem.arquivo(), banco, "uso");
		}
	}

	@Test
	void qa_f1c_conferencia_acusa_valor_trocado_entre_duas_linhas() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("INSERT INTO fato (id, conversa_id, jid, texto, origem, criado_em) VALUES (5, 3, 'j', 'B', 'auto', '2026-11-24T09:03:00')");
			origem.sql("UPDATE fato SET texto = 'A' WHERE id = 4");
			var banco = PostgresDeTeste.migrado();
			// texto de cada linha trocado pelo da outra: o conjunto de textos é o mesmo, as linhas não
			gatilho(banco, "fato", "NEW.texto := CASE WHEN NEW.texto = 'A' THEN 'B' ELSE 'A' END; RETURN NEW;");
			esperaDivergencia(origem.arquivo(), banco, "fato");
		}
	}

	@Test
	void qa_f1c_conferencia_acusa_json_com_valor_diferente_e_numero_diferente() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migrado();
			gatilho(banco, "servico", "NEW.headers_json := '{\"b\": 1.51, \"a\": [1, 2, {\"c\": null}], \"u\": \"ç\"}'::json; RETURN NEW;");
			esperaDivergencia(origem.arquivo(), banco, "servico");
		}
	}

	/**
	 * Limite conhecido da conferência: o hash das colunas json usa a forma canônica (chaves em ordem, número sem zeros), então uma
	 * reordenação de chaves ou de espaços no destino NÃO é acusada, embora a D4 diga que o texto guardado chega à API.
	 */
	@Disabled("Achado QA F1c: o hash canônico ordena as chaves do json, então reordenar/reformatar o texto no destino não é acusado")
	@Test
	void qa_f1c_sondagem_conferencia_acusa_json_so_reordenado_na_coluna_que_preserva_o_texto() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migrado();
			gatilho(banco, "servico", "NEW.headers_json := '{\"u\": \"ç\", \"b\": 1.50, \"a\": [1, 2, {\"c\": null}]}'::json; RETURN NEW;");
			esperaDivergencia(origem.arquivo(), banco, "servico");
		}
	}
}
