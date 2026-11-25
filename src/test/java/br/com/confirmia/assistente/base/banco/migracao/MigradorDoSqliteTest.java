package br.com.confirmia.assistente.base.banco.migracao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * Spec F1a, CAF1a.4 a CAF1a.7: o migrador do SQLite v17 sintético para o PostgreSQL do Testcontainers, como dono do schema. Nenhum dado real.
 */
class MigradorDoSqliteTest {

	private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

	private static String um(Banco banco, String consulta) throws SQLException {
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			return rs.next() ? rs.getString(1) : null;
		}
	}

	private static Instant instante(Banco banco, String consulta) throws SQLException {
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getObject(1, OffsetDateTime.class).toInstant();
		}
	}

	private static long linhasNoDestino(Banco banco) throws SQLException {
		long total = 0;
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement()) {
			var tabelas = new ArrayList<String>();
			try (var rs = s.executeQuery("SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'")) {
				while (rs.next()) {
					tabelas.add(rs.getString(1));
				}
			}
			for (String t : tabelas) {
				try (var rs = s.executeQuery("SELECT count(*) FROM " + t)) {
					rs.next();
					total += rs.getLong(1);
				}
			}
		}
		return total;
	}

	@Test
	void caf1a_4_cada_valor_chega_com_o_tipo_certo_e_o_instante_certo_do_fuso_do_parametro() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migradoNaV3();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO);

			// sem deslocamento: vale o fuso do parâmetro (São Paulo = UTC-3)
			assertThat(instante(banco, "SELECT criado_em FROM numero WHERE id = 1")).isEqualTo(Instant.parse("2026-11-24T13:00:00Z"));
			// outro número, o mesmo formato
			assertThat(instante(banco, "SELECT criado_em FROM numero WHERE id = 8")).isEqualTo(Instant.parse("2026-11-24T13:00:00Z"));
			// idem, em outra coluna de data
			assertThat(instante(banco, "SELECT status_em FROM numero WHERE id = 5")).isEqualTo(Instant.parse("2026-11-24T13:00:00Z"));
			// só o formato que a borda devolve migra (os outros divergem na conferência): também o número 5 vale o fuso do parâmetro
			assertThat(instante(banco, "SELECT criado_em FROM numero WHERE id = 5")).isEqualTo(Instant.parse("2026-11-24T13:00:00Z"));
			assertThat(instante(banco, "SELECT respondida_em FROM atendimento_pedido WHERE id = 2")).isEqualTo(Instant.parse("2026-11-24T15:00:00Z"));
			// V3 (F1c, D5): as chaves da Central são texto cru, sem conversão
			assertThat(um(banco, "SELECT lembrar_em FROM central_lembrete WHERE pendencia_id = 12")).isEqualTo("2026-12-01T09:00:00-03:00");
			assertThat(um(banco, "SELECT gerada_em FROM central_revisao")).isEqualTo("2026-11-01T03:00:00+00:00");
			// nulo continua nulo
			assertThat(um(banco, "SELECT status_em FROM numero WHERE id = 1")).isNull();
			assertThat(um(banco, "SELECT criado_em FROM mensagem WHERE id = 20")).isNull();

			// 0/1 viram boolean
			assertThat(um(banco, "SELECT principal::text || ativo::text FROM numero WHERE id = 1")).isEqualTo("truetrue");
			assertThat(um(banco, "SELECT principal::text || ativo::text FROM numero WHERE id = 5")).isEqualTo("falsefalse");
			assertThat(um(banco, "SELECT autorizada::text || responder_sempre::text FROM conversa WHERE id = 3")).isEqualTo("truefalse");
			assertThat(um(banco, "SELECT cancelado::text FROM lembrete WHERE id = 6")).isEqualTo("true");
			assertThat(um(banco, "SELECT ativo::text || trocar_senha::text FROM painel_usuario WHERE id = 1")).isEqualTo("truefalse");

			// JSON vira jsonb (valor, não texto)
			assertThat(um(banco, "SELECT jsonb_typeof(ferramentas_json) FROM agente WHERE id = 2")).isEqualTo("array");
			assertThat(um(banco, "SELECT ferramentas_json->>2 FROM agente WHERE id = 2")).isEqualTo("ação");
			assertThat(um(banco, "SELECT (headers_json->'b')::text FROM servico WHERE id = 1")).isEqualTo("1.50");
			assertThat(um(banco, "SELECT headers_json->>'u' FROM servico WHERE id = 1")).isEqualTo("ç");
			assertThat(um(banco, "SELECT (alvo->>'id') FROM painel_auditoria WHERE id = 1")).isEqualTo("5");
			assertThat(um(banco, "SELECT (alvo IS NULL)::text FROM painel_auditoria WHERE id = 2")).isEqualTo("true");

			// REAL vira double precision, inclusive o 0 gravado como inteiro
			assertThat(um(banco, "SELECT limite_diario_usd::text FROM conversa WHERE id = 3")).isEqualTo("1.5");
			assertThat(um(banco, "SELECT custo_usd::text FROM uso WHERE id = 2")).isEqualTo("0.0123456789");

			// unicode e aspas chegam inteiros
			assertThat(um(banco, "SELECT apelido FROM conversa WHERE id = 3")).isEqualTo("Olá, ação 😀 日本語");
			assertThat(um(banco, "SELECT conteudo FROM mensagem WHERE id = 7")).isEqualTo("Olá! ação 😀 日本語 [{\"type\": \"text\"}] 'aspas' \" \\ barra");

			// o ciclo mensagem <-> pedido
			assertThat(um(banco, "SELECT pedido_id::text FROM mensagem WHERE id = 20")).isEqualTo("2");
			assertThat(um(banco, "SELECT ultima_msg_cliente_id::text FROM atendimento_pedido WHERE id = 2")).isEqualTo("7");

			assertThat(conferencia.ok()).isTrue();
		}
	}

	/** F1c, D4 e D5: o texto do JSON das colunas json chega como estava (ordem, espaços, escape de NUL) e o dia do aviso vira date. */
	@Test
	void caff1c_o_json_guarda_o_texto_e_o_dia_do_aviso_vira_date() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			String texto = "{\"b\": 1.50,  \"a\": \"\\u0000x\"}";
			origem.sql("UPDATE servico SET headers_json = '" + texto + "' WHERE id = 1");
			origem.sql("UPDATE conversa SET limite_avisado_em = '2026-11-23' WHERE id = 3");
			origem.sql("UPDATE conversa SET limite_avisado_em = '2026-11-22T10:00:00' WHERE id = 10");
			var banco = PostgresDeTeste.migradoNaV3();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO);

			assertThat(conferencia.ok()).isTrue();
			assertThat(um(banco, "SELECT headers_json::text FROM servico WHERE id = 1")).isEqualTo(texto);
			assertThat(um(banco, "SELECT pg_typeof(headers_json)::text FROM servico WHERE id = 1")).isEqualTo("json");
			assertThat(um(banco, "SELECT pg_typeof(ferramentas_json)::text FROM agente WHERE id = 2")).isEqualTo("jsonb");
			assertThat(um(banco, "SELECT to_char(limite_avisado_em, 'YYYY-MM-DD') FROM conversa WHERE id = 3")).isEqualTo("2026-11-23");
			assertThat(um(banco, "SELECT to_char(limite_avisado_em, 'YYYY-MM-DD') FROM conversa WHERE id = 10")).isEqualTo("2026-11-22");
		}
	}

	@Test
	void caf1a_4_os_ids_sao_os_mesmos_e_o_proximo_insert_nao_colide() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migradoNaV3();
			MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO);

			assertThat(um(banco, "SELECT string_agg(id::text, ',' ORDER BY id) FROM numero")).isEqualTo("1,5,8");
			assertThat(um(banco, "SELECT string_agg(id::text, ',' ORDER BY id) FROM conversa")).isEqualTo("3,10");
			assertThat(um(banco, "SELECT string_agg(id::text, ',' ORDER BY id) FROM mensagem")).isEqualTo("7,20");

			// como aplicação, sem informar o id: o do número e o da conversa vêm depois do último que o AUTOINCREMENT já gastou (9 e 11), não do maior id
			try (Connection c = banco.comoApp().getConnection(); Statement s = c.createStatement()) {
				try (var rs = s.executeQuery("INSERT INTO numero (instancia, apelido, criado_em) VALUES ('nova', 'n', now()) RETURNING id")) {
					rs.next();
					// o AUTOINCREMENT do SQLite já gastou o 9 (apagado): nunca reaproveita
					assertThat(rs.getLong(1)).isEqualTo(10);
				}
				try (var rs = s
						.executeQuery("INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) VALUES (1, 'novo', 'individual', now()) RETURNING id")) {
					rs.next();
					assertThat(rs.getLong(1)).isEqualTo(12);
				}
				try (var rs = s.executeQuery("INSERT INTO mensagem (conversa_id, jid, papel, conteudo) VALUES (3, 'j', 'user', 'c') RETURNING id")) {
					rs.next();
					assertThat(rs.getLong(1)).isEqualTo(21);
				}
				try (var rs = s.executeQuery(
						"INSERT INTO agente (nome, system_prompt, modelo, criado_em, atualizado_em) VALUES ('n', 'p', 'm', now(), now()) RETURNING id")) {
					rs.next();
					assertThat(rs.getLong(1)).isEqualTo(3);
				}
			}
		}
	}

	@Test
	void caf1a_4_a_conferencia_mostra_contagens_e_hashes_iguais_nas_duas_pontas_e_nao_tem_conteudo() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migradoNaV3();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO);

			assertThat(conferencia.ok()).isTrue();
			assertThat(conferencia.tabelas()).hasSize(30);
			for (var linha : conferencia.tabelas()) {
				assertThat(linha.origem()).as(linha.tabela()).isEqualTo(linha.destino());
				assertThat(linha.hashOrigem()).as(linha.tabela()).isEqualTo(linha.hashDestino()).hasSize(64);
				// a contagem do destino é a do PG, a da origem é a do SQLite (menos o que não vai)
				assertThat(linha.destino()).as(linha.tabela()).isEqualTo(Long.parseLong(um(banco, "SELECT count(*) FROM " + linha.tabela())));
			}
			assertThat(conferencia.tabelas().stream().filter(l -> l.tabela().equals("mensagem")).findFirst().orElseThrow().destino()).isEqualTo(2);
			String texto = conferencia.texto();
			assertThat(texto).contains("mensagem").contains("OK").doesNotContain("DIVERGE").doesNotContain("日本語").doesNotContain("hash-sintetico")
					.doesNotContain("Admin");
			// as tabelas vazias também são conferidas (contagem 0 e hash da soma vazia)
			assertThat(conferencia.tabelas().stream().filter(l -> l.tabela().equals("atendimento_conversa")).findFirst().orElseThrow().destino()).isEqualTo(1);
		}
	}

	@Test
	void caf1a_4_o_fuso_do_parametro_muda_so_as_datas_sem_deslocamento() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migradoNaV3();
			MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), ZoneId.of("UTC"));

			assertThat(instante(banco, "SELECT criado_em FROM numero WHERE id = 1")).isEqualTo(Instant.parse("2026-11-24T10:00:00Z"));
			assertThat(instante(banco, "SELECT criado_em FROM numero WHERE id = 5")).isEqualTo(Instant.parse("2026-11-24T10:00:00Z"));
			// texto cru da Central: o fuso do parâmetro não o toca
			assertThat(um(banco, "SELECT lembrar_em FROM central_lembrete WHERE pendencia_id = 12")).isEqualTo("2026-12-01T09:00:00-03:00");
		}
	}

	@Test
	void caf1a_4_tabelas_sem_nenhuma_linha_migram_e_conferem() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			var banco = PostgresDeTeste.migradoNaV3();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO);
			assertThat(conferencia.ok()).isTrue();
			assertThat(conferencia.totalDeLinhas()).isZero();
			assertThat(linhasNoDestino(banco)).isZero();
		}
	}

	@Test
	void caf1a_4_o_sqlite_de_origem_nao_e_alterado() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			byte[] antes = java.nio.file.Files.readAllBytes(origem.arquivo());
			MigradorDoSqlite.migrar(origem.arquivo(), PostgresDeTeste.migradoNaV3().comoDono(), SAO_PAULO);
			assertThat(java.nio.file.Files.readAllBytes(origem.arquivo())).isEqualTo(antes);
		}
	}

	static Stream<Arguments> valoresForaDoTipo() {
		return Stream.of(
				Arguments.of("data inválida (mês 13)", "UPDATE webhook_evento SET recebido_em = '2026-13-45T10:00:00'", "webhook_evento", "recebido_em"),
				Arguments.of("data só com o dia", "UPDATE webhook_evento SET recebido_em = '2026-11-24'", "webhook_evento", "recebido_em"),
				Arguments.of("data vazia", "UPDATE webhook_evento SET recebido_em = ''", "webhook_evento", "recebido_em"),
				Arguments.of("data em palavras", "UPDATE webhook_evento SET recebido_em = 'ontem'", "webhook_evento", "recebido_em"),
				Arguments.of("29 de fevereiro que não existe", "UPDATE webhook_evento SET recebido_em = '2026-02-29T10:00:00'", "webhook_evento",
						"recebido_em"),
				Arguments.of("hora 24", "UPDATE webhook_evento SET recebido_em = '2026-11-24T24:00:00'", "webhook_evento", "recebido_em"),
				Arguments.of("data numérica", "UPDATE webhook_evento SET recebido_em = 20261124", "webhook_evento", "recebido_em"),
				Arguments.of("boolean 2", "UPDATE painel_usuario SET ativo = 2", "painel_usuario", "ativo"),
				Arguments.of("boolean em texto", "UPDATE painel_usuario SET trocar_senha = 'sim'", "painel_usuario", "trocar_senha"),
				Arguments.of("JSON quebrado", "UPDATE servico SET headers_json = '{\"a\": " + SqliteSintetico.CONTEUDO_SECRETO + "'", "servico",
						"headers_json"),
				Arguments.of("JSON com lixo depois", "UPDATE agente SET ferramentas_json = '[] " + SqliteSintetico.CONTEUDO_SECRETO + "'", "agente",
						"ferramentas_json"),
				Arguments.of("JSON vazio", "UPDATE agente SET ferramentas_json = ''", "agente", "ferramentas_json"),
				Arguments.of("NaN do Python", "UPDATE servico SET headers_json = '{\"a\": NaN}'", "servico", "headers_json"),
				Arguments.of("JSON com NUL num jsonb", "UPDATE agente SET ferramentas_json = '[\"\\u0000\"]'", "agente", "ferramentas_json"),
				Arguments.of("inteiro com texto", "UPDATE uso SET tokens_entrada = '" + SqliteSintetico.CONTEUDO_SECRETO + "' WHERE id = 1", "uso",
						"tokens_entrada"),
				Arguments.of("real com texto", "UPDATE uso SET custo_usd = '" + SqliteSintetico.CONTEUDO_SECRETO + "' WHERE id = 2", "uso", "custo_usd"),
				Arguments.of("inteiro fracionário", "UPDATE uso SET tokens_saida = 1.5 WHERE id = 1", "uso", "tokens_saida"),
				Arguments.of("BLOB em texto", "UPDATE fato SET texto = x'414243'", "fato", "texto"),
				Arguments.of("texto com NUL", "UPDATE fato SET texto = 'a' || char(0) || 'b'", "fato", "texto"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("valoresForaDoTipo")
	void caf1a_5_valor_fora_do_tipo_falha_sem_gravar_nada_e_diz_tabela_linha_e_coluna_sem_o_conteudo(String caso, String comando, String tabela, String coluna)
			throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql(comando);
			var banco = PostgresDeTeste.migradoNaV3();

			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO)).isInstanceOf(ErroDeMigracao.class)
					.hasMessageContaining("tabela " + tabela).hasMessageContaining("linha (rowid) ").hasMessageContaining("coluna " + coluna)
					.hasMessageNotContaining(SqliteSintetico.CONTEUDO_SECRETO).hasMessageNotContaining("2026-13").hasMessageNotContaining("ontem");
			// a transação foi desfeita: as tabelas anteriores (numero, conversa...) não ficaram gravadas
			assertThat(linhasNoDestino(banco)).isZero();
		}
	}

	@Test
	void caf1a_5_a_mensagem_traz_o_id_da_linha_ruim() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("UPDATE painel_usuario SET ativo = 2");
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), PostgresDeTeste.migradoNaV3().comoDono(), SAO_PAULO))
					.hasMessageContaining("tabela painel_usuario, linha (rowid) 1, coluna ativo");
		}
	}

	@Test
	void caf1a_5_linha_filha_sem_pai_na_origem_falha_com_a_restricao_e_sem_gravar() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			// o SQLite sem foreign_keys deixa gravar; o PostgreSQL não
			origem.sql("INSERT INTO fato (id, conversa_id, jid, texto, origem, criado_em) VALUES (99, 12345, '" + SqliteSintetico.CONTEUDO_SECRETO
					+ "', 'x', 'auto', '2026-11-24T09:03:00')");
			var banco = PostgresDeTeste.migradoNaV3();
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO)).isInstanceOf(ErroDeMigracao.class)
					.hasMessageContaining("tabela fato").hasMessageContaining("linha (rowid) 99").hasMessageContaining("fato_conversa_id_fkey")
					.hasMessageContaining("23503").hasMessageNotContaining(SqliteSintetico.CONTEUDO_SECRETO);
			assertThat(linhasNoDestino(banco)).isZero();
		}
	}

	@Test
	void caf1a_5_filha_sem_pai_numa_fk_adiada_tambem_falha() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			origem.sql("UPDATE mensagem SET pedido_id = 4040 WHERE id = 20");
			var banco = PostgresDeTeste.migradoNaV3();
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO)).isInstanceOf(ErroDeMigracao.class)
					.hasMessageContaining("mensagem_pedido_id_fkey").hasMessageContaining("23503");
			assertThat(linhasNoDestino(banco)).isZero();
		}
	}

	@Test
	void caf1a_6_destino_com_dados_e_recusado_antes_de_gravar() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migradoNaV3();
			try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement()) {
				s.executeUpdate("INSERT INTO meta (chave, valor) VALUES ('ja-existia', 'x')");
			}
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO)).isInstanceOf(ErroDeMigracao.class)
					.hasMessageContaining("já tem dados").hasMessageContaining("meta");
			// só a linha que já estava lá
			assertThat(linhasNoDestino(banco)).isEqualTo(1);
		}
	}

	@Test
	void caf1a_6_rodar_duas_vezes_recusa_a_segunda_e_nao_duplica() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migradoNaV3();
			var primeira = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO);
			long depoisDaPrimeira = linhasNoDestino(banco);
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO)).isInstanceOf(ErroDeMigracao.class)
					.hasMessageContaining("já tem dados");
			assertThat(linhasNoDestino(banco)).isEqualTo(depoisDaPrimeira).isEqualTo(primeira.totalDeLinhas());
		}
	}

	@Test
	void caf1a_6_destino_sem_o_schema_e_recusado() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), PostgresDeTeste.vazio().comoDono(), SAO_PAULO))
					.isInstanceOf(ErroDeMigracao.class).hasMessageContaining("Flyway");
		}
	}

	@Test
	void caf1a_7_historico_migrado_schema_migracao_e_meta_do_v1_nao_vao_e_o_resto_da_meta_vai() throws Exception {
		try (var origem = SqliteSintetico.comCasosDeBorda()) {
			var banco = PostgresDeTeste.migradoNaV3();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO);

			assertThat(um(banco, "SELECT string_agg(chave || '=' || valor, ',' ORDER BY chave) FROM meta")).isEqualTo("chave_normal=valor-normal");
			assertThat(um(banco, "SELECT count(*) FROM pg_tables WHERE schemaname = 'public' AND tablename IN ('historico_migrado', 'schema_migracao')"))
					.isEqualTo("0");
			assertThat(conferencia.tabelas().stream().map(MigradorDoSqlite.LinhaDaConferencia::tabela)).doesNotContain("historico_migrado", "schema_migracao");
			// a contagem da origem da meta já não conta as chaves do v1
			assertThat(conferencia.tabelas().stream().filter(l -> l.tabela().equals("meta")).findFirst().orElseThrow().origem()).isEqualTo(1);
		}
	}

	@Test
	void caf1a_7_chave_que_so_parece_a_do_v1_vai() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("INSERT INTO meta (chave, valor) VALUES ('Migracao_V1', 'maiuscula'), ('outra_migracao_v1', 'no meio'), ('migracao_v2', 'v2')");
			var banco = PostgresDeTeste.migradoNaV3();
			MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO);
			assertThat(um(banco, "SELECT count(*) FROM meta")).isEqualTo("3");
		}
	}

	@Test
	void origem_em_outra_versao_do_schema_ou_com_tabela_desconhecida_e_recusada() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("UPDATE schema_migracao SET versao = 16");
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), PostgresDeTeste.migradoNaV3().comoDono(), SAO_PAULO))
					.isInstanceOf(ErroDeMigracao.class).hasMessageContaining("versão 16");
		}
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("CREATE TABLE tabela_nova_que_ninguem_migrou (x TEXT)");
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), PostgresDeTeste.migradoNaV3().comoDono(), SAO_PAULO))
					.isInstanceOf(ErroDeMigracao.class).hasMessageContaining("tabela_nova_que_ninguem_migrou");
		}
		assertThatThrownBy(() -> MigradorDoSqlite.migrar(Path.of("nao-existe.db"), PostgresDeTeste.migradoNaV3().comoDono(), SAO_PAULO))
				.isInstanceOf(ErroDeMigracao.class);
	}

	@Test
	void coluna_a_mais_na_origem_e_recusada() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("ALTER TABLE meta ADD COLUMN extra TEXT");
			assertThatThrownBy(() -> MigradorDoSqlite.migrar(origem.arquivo(), PostgresDeTeste.migradoNaV3().comoDono(), SAO_PAULO))
					.isInstanceOf(ErroDeMigracao.class).hasMessageContaining("colunas de meta").hasMessageContaining("extra");
		}
	}

	@Test
	void mais_linhas_que_um_lote_migram_inteiras() throws Exception {
		try (var origem = SqliteSintetico.vazio()) {
			origem.sql("INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (1, 'i', 'a', '2026-11-24T10:00:00')");
			origem.sql("INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (1, 1, 'j', 'individual', '2026-11-24T10:00:00')");
			var linhas = new ArrayList<String>();
			for (int i = 1; i <= 1234; i++) {
				linhas.add("(" + i + ", 1, 'j', 'user', 'texto " + i + "', '2026-11-24T10:00:00')");
			}
			origem.sql("INSERT INTO mensagem (id, conversa_id, jid, papel, conteudo, criado_em) VALUES " + String.join(",", linhas));
			var banco = PostgresDeTeste.migradoNaV3();
			var conferencia = MigradorDoSqlite.migrar(origem.arquivo(), banco.comoDono(), SAO_PAULO);
			assertThat(conferencia.ok()).isTrue();
			assertThat(um(banco, "SELECT count(*) FROM mensagem")).isEqualTo("1234");
			assertThat(List.of(um(banco, "SELECT max(id) FROM mensagem"))).containsExactly("1234");
		}
	}
}
