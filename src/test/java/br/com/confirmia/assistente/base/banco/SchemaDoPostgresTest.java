package br.com.confirmia.assistente.base.banco;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * Spec F1a, CAF1a.1 a CAF1a.3: o schema do Flyway (V1 e V2) contra o schema v17 do SQLite, as permissões do usuário da aplicação e as
 * chaves estrangeiras. PostgreSQL real (Testcontainers), banco novo por teste.
 */
class SchemaDoPostgresTest {

	private static final Path SCHEMA_V17 = Path.of("src/test/resources/migracao/schema.sql");
	private static final Set<String> FORA = Set.of("schema_migracao", "historico_migrado");
	/** Colunas 0/1 do v17 (as com CHECK IN (0, 1) e as duas do painel_usuario, que não tinham o CHECK). */
	private static final Set<String> BOOLEANAS = Set.of("agente.ativo", "conversa.autorizada", "conversa.responder_sempre", "lembrete.cancelado",
			"numero.principal", "numero.ativo", "servico.ativo", "servico.permite_rede_interna", "painel_usuario.ativo", "painel_usuario.trocar_senha");

	/** tabela -> coluna -> tipo do SQLite (ex.: INTEGER, TEXT, REAL), lido do schema v17 num SQLite em memória. */
	private static final java.util.Set<String> JSONB = java.util.Set.of("ferramentas_json", "comandos_autorizados_json");

	private static Map<String, Map<String, String>> colunasDoSqlite() throws Exception {
		var tabelas = new TreeMap<String, Map<String, String>>();
		try (Connection c = DriverManager.getConnection("jdbc:sqlite::memory:"); Statement s = c.createStatement()) {
			s.executeUpdate(Files.readString(SCHEMA_V17));
			try (var rs = s.executeQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name")) {
				var nomes = new ArrayList<String>();
				while (rs.next()) {
					nomes.add(rs.getString(1));
				}
				for (String nome : nomes) {
					var colunas = new LinkedHashMap<String, String>();
					try (var info = c.createStatement().executeQuery("SELECT name, type FROM pragma_table_info('" + nome + "')")) {
						while (info.next()) {
							colunas.put(info.getString(1), info.getString(2).toUpperCase());
						}
					}
					tabelas.put(nome, colunas);
				}
			}
		}
		FORA.forEach(tabelas::remove);
		return tabelas;
	}

	/** O tipo que o Escopo 2 manda para a coluna. */
	private static String tipoEsperado(String tabela, String coluna, String tipoSqlite) {
		if (BOOLEANAS.contains(tabela + "." + coluna)) {
			return "boolean";
		}
		// V3 (F1c, D4): o texto chega à API, então json; só estas duas ficam jsonb (lidas só com parse)
		if (coluna.endsWith("_json") || coluna.equals("alvo")) {
			return JSONB.contains(coluna) ? "jsonb" : "json";
		}
		// V3 (F1c, D5): o dia do aviso e as chaves cruas da Central
		if (tabela.equals("conversa") && coluna.equals("limite_avisado_em")) {
			return "date";
		}
		if (tabela.equals("central_lembrete") && coluna.equals("lembrar_em") || tabela.equals("central_revisao") && coluna.equals("gerada_em")) {
			return "text";
		}
		if (coluna.endsWith("_em") || coluna.endsWith("_desde")) {
			return "timestamp with time zone";
		}
		return switch (tipoSqlite) {
			case "REAL" -> "double precision";
			case "INTEGER" -> "bigint";
			default -> "text";
		};
	}

	@Test
	void caf1a_1_todas_as_tabelas_e_colunas_do_v17_existem_com_os_tipos_da_regra() throws Exception {
		var banco = PostgresDeTeste.vazio();
		// Dado um PG vazio, o Flyway roda V1, V2 e V3 como dono (o schema do v17; a V4 e a V5, cliente e RLS, são da F2)
		assertThat(SchemaDoPostgres.aplicarAte(banco.comoDono(), PostgresDeTeste.APP, "3")).isEqualTo(3);

		var esperado = colunasDoSqlite();
		var obtido = new TreeMap<String, Map<String, String>>();
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT table_name, column_name, data_type FROM information_schema.columns WHERE table_schema = 'public' "
						+ "AND table_name <> 'flyway_schema_history' ORDER BY table_name, ordinal_position")) {
			while (rs.next()) {
				obtido.computeIfAbsent(rs.getString(1), k -> new LinkedHashMap<>()).put(rs.getString(2), rs.getString(3));
			}
		}
		assertThat(obtido.keySet()).as("tabelas").containsExactlyElementsOf(esperado.keySet());
		var diferencas = new ArrayList<String>();
		esperado.forEach((tabela, colunas) -> {
			var achadas = obtido.get(tabela);
			var faltam = new TreeSet<>(colunas.keySet());
			faltam.removeAll(achadas.keySet());
			var sobram = new TreeSet<>(achadas.keySet());
			sobram.removeAll(colunas.keySet());
			if (!faltam.isEmpty() || !sobram.isEmpty()) {
				diferencas.add(tabela + ": faltam " + faltam + ", sobram " + sobram);
			}
			colunas.forEach((coluna, tipoSqlite) -> {
				String tipo = tipoEsperado(tabela, coluna, tipoSqlite);
				if (achadas.containsKey(coluna) && !tipo.equals(achadas.get(coluna))) {
					diferencas.add(tabela + "." + coluna + ": esperado " + tipo + ", veio " + achadas.get(coluna));
				}
			});
		});
		assertThat(diferencas).isEmpty();
	}

	@Test
	void caf1a_1_o_id_de_cada_tabela_com_rowid_do_sqlite_e_identity_e_nenhum_outro() throws Exception {
		var banco = PostgresDeTeste.migrado();
		var identidades = new TreeSet<String>();
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement();
				var rs = s.executeQuery("SELECT table_name || '.' || column_name FROM information_schema.columns WHERE table_schema = 'public' "
						+ "AND is_identity = 'YES'")) {
			while (rs.next()) {
				identidades.add(rs.getString(1));
			}
		}
		var esperadas = new TreeSet<String>();
		for (var tabela : colunasDoSqlite().entrySet()) {
			// Só as tabelas cujo id era INTEGER PRIMARY KEY (rowid) do SQLite: as demais têm chave composta ou textual
			if (tabela.getValue().containsKey("id")) {
				esperadas.add(tabela.getKey() + ".id");
			}
		}
		// V4 (spec F2a): o cadastro de parceiros e de clientes
		esperadas.addAll(List.of("parceiro.id", "cliente.id"));
		// V13 (VR): a reserva de cada tentativa da retomada
		esperadas.add("retomada_envio.id");
		// V14 (spec C, C1): o aceite do cliente
		esperadas.add("aceite.id");
		// V16 (VP): o resumo do próximo passo
		esperadas.add("proximo_passo.id");
		// V21 (R1): o relatório emitido
		esperadas.add("relatorio_emitido.id");
		// V27 (J): a reserva do aviso e o registro de acesso
		esperadas.addAll(List.of("aviso_juridico.id", "registro_de_acesso.id"));
		// V37 (M): os fatos da memória do contato
		esperadas.add("memoria_fato.id");
		// V44 (AG1): as tabelas da agenda com identidade
		esperadas.addAll(List.of("agenda.id", "agenda_recurso.id", "agenda_servico.id", "agenda_compromisso.id", "agenda_ocupacao.id", "agenda_bloqueio.id",
				"agenda_evento.id",
				"agenda_espera.id", "agenda_envio.id"));
		// V49 (AG6): a fila de vagas
		esperadas.add("agenda_vaga.id");
		// V50 (AG7): o registro dos comandos do grupo e os telefones do dono
		esperadas.addAll(List.of("agenda_comando.id", "agenda_aviso_telefone.id", "agenda_recado.id", "agenda_recado_item.id"));
		assertThat(identidades).isEqualTo(esperadas);
	}

	private static List<String> executarComo(Banco banco, boolean dono, String... comandos) throws SQLException {
		var recusas = new ArrayList<String>();
		try (Connection c = (dono ? banco.comoDono() : banco.comoApp()).getConnection()) {
			for (String comando : comandos) {
				try (Statement s = c.createStatement()) {
					s.execute(comando);
					recusas.add("ACEITO: " + comando);
				}
				catch (SQLException erro) {
					recusas.add(erro.getSQLState());
				}
			}
		}
		return recusas;
	}

	@Test
	void caf1a_2_a_aplicacao_nao_cria_nem_apaga_nem_altera_nem_trunca() throws Exception {
		var banco = PostgresDeTeste.migrado();
		// 42501 = insufficient_privilege
		assertThat(executarComo(banco, false, "CREATE TABLE intrusa (id int)", "DROP TABLE meta", "ALTER TABLE meta ADD COLUMN x text",
				"TRUNCATE meta", "DROP INDEX ix_uso_criado", "CREATE INDEX ix_x ON meta(chave)", "SELECT * FROM flyway_schema_history"))
				.containsOnly("42501");
	}

	@Test
	void caf1a_2_a_aplicacao_le_grava_apaga_e_usa_as_sequencias() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoApp().getConnection(); Statement s = c.createStatement()) {
			s.executeUpdate("INSERT INTO numero (instancia, apelido, criado_em) VALUES ('i', 'a', now())");
			s.executeUpdate("UPDATE numero SET apelido = 'b'");
			try (var rs = s.executeQuery("SELECT apelido FROM numero")) {
				assertThat(rs.next()).isTrue();
				assertThat(rs.getString(1)).isEqualTo("b");
			}
			try (var rs = s.executeQuery("SELECT nextval(pg_get_serial_sequence('numero', 'id'))")) {
				assertThat(rs.next()).isTrue();
				assertThat(rs.getLong(1)).isEqualTo(2);
			}
			assertThat(s.executeUpdate("DELETE FROM numero")).isEqualTo(1);
		}
	}

	@Test
	void caf1a_2_tabelas_futuras_do_dono_ja_nascem_com_o_acesso_da_aplicacao() throws Exception {
		var banco = PostgresDeTeste.migrado();
		assertThat(executarComo(banco, true, "CREATE TABLE futura (id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, v text)"))
				.containsExactly("ACEITO: CREATE TABLE futura (id bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, v text)");
		try (Connection c = banco.comoApp().getConnection(); Statement s = c.createStatement()) {
			assertThat(s.executeUpdate("INSERT INTO futura (v) VALUES ('x')")).isEqualTo(1);
		}
	}

	@Test
	void caf1a_2_o_dono_e_dono_de_todas_as_tabelas_e_a_aplicacao_nao_e_dona_nem_passa_por_cima_de_rls() throws Exception {
		var banco = PostgresDeTeste.migrado();
		try (Connection c = banco.comoDono().getConnection(); Statement s = c.createStatement()) {
			var donos = new LinkedHashSet<String>();
			int tabelas = 0;
			try (var rs = s.executeQuery("SELECT tableowner FROM pg_tables WHERE schemaname = 'public'")) {
				while (rs.next()) {
					donos.add(rs.getString(1));
					tabelas++;
				}
			}
			// as 30 do schema v17 (sem schema_migracao), parceiro e cliente (V4), o histórico do Flyway, que também é do dono, as 2 da F3b (V8), as 3 da V13 (retomada), o aceite da C1 (V14), a da V16 (próximo passo), a identidade do usuário da V17 (C2) e a da V20 (painel do cliente), o formulário de ativação (V22) e o valor médio da V26 (R3) e o aviso jurídico e o registro de acesso (V27, J) e os contatos ignorados (V35, G3)
			assertThat(tabelas).isEqualTo(75);
			assertThat(donos).containsExactly(PostgresDeTeste.DONO);
			try (var rs = s.executeQuery("SELECT rolname, rolbypassrls, rolsuper, rolcreatedb, rolcreaterole FROM pg_roles WHERE rolname IN ('"
					+ PostgresDeTeste.APP + "', '" + PostgresDeTeste.DONO + "')")) {
				int achados = 0;
				while (rs.next()) {
					achados++;
					assertThat(rs.getBoolean("rolbypassrls")).as(rs.getString("rolname") + " bypassrls").isFalse();
					assertThat(rs.getBoolean("rolsuper")).isFalse();
					assertThat(rs.getBoolean("rolcreatedb")).isFalse();
					assertThat(rs.getBoolean("rolcreaterole")).isFalse();
				}
				assertThat(achados).isEqualTo(2);
			}
		}
	}

	private static String codigoDaRecusa(Banco banco, String comando) throws SQLException {
		try (Connection c = banco.comoApp().getConnection(); Statement s = c.createStatement()) {
			s.execute(comando);
			return "ACEITO";
		}
		catch (SQLException erro) {
			return erro.getSQLState();
		}
	}

	private static void sql(Banco banco, String... comandos) throws SQLException {
		try (Connection c = banco.comoApp().getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
	}

	@Test
	void caf1a_3_filha_com_pai_inexistente_e_recusada_com_23503() throws Exception {
		var banco = PostgresDeTeste.migrado();
		sql(banco, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('i', 'a', now())",
				"INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) VALUES (1, 'j', 'individual', now())",
				"INSERT INTO painel_usuario (login, nome, senha_hash, criado_em, atualizado_em) VALUES ('l', 'n', 'h', now(), now())",
				"INSERT INTO atendimento_envio_lote (chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, "
						+ "login, aceite_em, criado_em, atualizado_em) VALUES ('c', 1, 't', 1, 2, '08:00', '18:00', 'pausado', 'l', now(), now(), now())");
		String agora = "now()";
		var orfas = List.of(
				"INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) VALUES (999, 'x', 'individual', " + agora + ")",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo) VALUES (999, 'x', 'user', 'c')",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, pedido_id) VALUES (1, 'x', 'user', 'c', 999)",
				"INSERT INTO fato (conversa_id, jid, texto, origem, criado_em) VALUES (999, 'x', 't', 'auto', " + agora + ")",
				"INSERT INTO perfil (conversa_id, jid, conteudo_md, atualizado_em) VALUES (999, 'x', 'm', " + agora + ")",
				"INSERT INTO lembrete (conversa_id, jid, texto, disparar_em) VALUES (999, 'x', 't', " + agora + ")",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (999, 'f', 'ver')",
				"INSERT INTO atendimento_conversa (conversa_id, atualizado_em) VALUES (999, " + agora + ")",
				"INSERT INTO atendimento_config (numero_id, atualizado_em) VALUES (999, " + agora + ")",
				"INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em) VALUES ('p', 999, 'real', " + agora + ")",
				"INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, ultima_msg_cliente_id) VALUES ('p', 1, 'real', " + agora + ", 999)",
				"INSERT INTO atendimento_evento (conversa_id, tipo, origem, criado_em) VALUES (999, 't', 'o', " + agora + ")",
				"INSERT INTO atendimento_comando (numero_id, wa_msg_id, jid, remetente, origem, tipo, criado_em) VALUES (999, 'w', 'j', 'r', 'corporativo', 'texto', "
						+ agora + ")",
				"INSERT INTO atendimento_envio_lote (chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, estado, login, "
						+ "aceite_em, criado_em, atualizado_em) VALUES ('d', 999, 't', 1, 2, '08:00', '18:00', 'pausado', 'l', now(), now(), now())",
				"INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, atualizado_em) VALUES (999, 1, '1', " + agora + ")",
				"INSERT INTO atendimento_envio_painel (chave, conversa_id, numero_id, texto_sha256, login, estado, criado_em) VALUES ('k', 999, 1, 's', 'l', "
						+ "'enviando', " + agora + ")",
				"INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (999, 'w', " + agora + ")",
				"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em) VALUES (999, 'w', " + agora + ")",
				"INSERT INTO bloqueio_contato (numero_id, jid, criado_em) VALUES (999, 'j', " + agora + ")");
		var codigos = new ArrayList<String>();
		for (String comando : orfas) {
			codigos.add(codigoDaRecusa(banco, comando));
		}
		assertThat(codigos).as(orfas.toString()).containsOnly("23503");
	}

	@Test
	void caf1a_3_numero_com_conversa_nao_e_apagado_e_o_resto_segue_o_on_delete_de_hoje() throws Exception {
		var banco = PostgresDeTeste.migrado();
		sql(banco, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('i', 'a', now())",
				"INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) VALUES (1, 'j', 'individual', now())",
				"INSERT INTO fato (conversa_id, jid, texto, origem, criado_em) VALUES (1, 'j', 't', 'auto', now())");
		// conversa -> numero não tem cascade (como hoje)
		assertThat(codigoDaRecusa(banco, "DELETE FROM numero WHERE id = 1")).isEqualTo("23503");
		// o resto cai em cascata com a conversa
		sql(banco, "DELETE FROM conversa WHERE id = 1");
		try (Connection c = banco.comoApp().getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery("SELECT count(*) FROM fato")) {
			rs.next();
			assertThat(rs.getLong(1)).isZero();
		}
	}

	@Test
	void caf1a_3_as_colunas_sem_fk_de_proposito_aceitam_o_id_orfao_como_hoje() throws Exception {
		var banco = PostgresDeTeste.migrado();
		sql(banco, "INSERT INTO numero (instancia, apelido, criado_em, destino_padrao_tipo, destino_padrao_id) VALUES ('i', 'a', now(), 'AGENTE', 777)",
				// destino polimórfico e colunas com 0 como "nenhum" (aqui com um id que não existe)
				"INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em, destino_tipo, destino_id, contexto_desde_id, extraido_ate_id, janela_desde_id) "
						+ "VALUES (1, 'j', 'individual', now(), 'AGENTE', 888, 999, 999, 999)",
				// custo sobrevive à conversa e ao agente; auditoria fica sem o usuário; reservas da Central sem a conversa
				"INSERT INTO uso (jid, agente_id, modelo, tipo, custo_usd, criado_em, conversa_id) VALUES ('j', 4242, 'm', 'resposta', 0.5, now(), 4343)",
				"INSERT INTO painel_auditoria (usuario_id, login, metodo, rota, status, criado_em) VALUES (4444, 'l', 'GET', '/r', 200, now())",
				"INSERT INTO central_lembrete (pendencia_id, lembrar_em, conversa_id, reservado_em) VALUES (1, now(), 4545, now())",
				"INSERT INTO central_revisao (competencia, gerada_em, conversa_id, reservado_em) VALUES ('2026-10', now(), 4646, now())");
	}

	@Test
	void caf1a_3_o_check_do_destino_da_conversa_recusa_o_que_o_sqlite_recusava() throws Exception {
		var banco = PostgresDeTeste.migrado();
		sql(banco, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('i', 'a', now())");
		String base = "INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em, destino_tipo, destino_id, destino_modulo) VALUES (1, 'j%d', 'individual', now(), ";
		// válidos: nenhum, MODULO + módulo, tipo + id
		sql(banco, base.formatted(1) + "NULL, NULL, NULL)", base.formatted(2) + "'MODULO', NULL, 'm')", base.formatted(3) + "'AGENTE', 5, NULL)");
		// inválidos: id sem tipo (o NULL de um "=" deixaria passar), MODULO com id, MODULO sem módulo, tipo sem id, tipo com módulo
		assertThat(List.of(codigoDaRecusa(banco, base.formatted(4) + "NULL, 5, NULL)"), codigoDaRecusa(banco, base.formatted(5) + "NULL, NULL, 'm')"),
				codigoDaRecusa(banco, base.formatted(6) + "'MODULO', 5, 'm')"), codigoDaRecusa(banco, base.formatted(7) + "'MODULO', NULL, NULL)"),
				codigoDaRecusa(banco, base.formatted(8) + "'AGENTE', NULL, NULL)"), codigoDaRecusa(banco, base.formatted(9) + "'AGENTE', 5, 'm')")))
				.containsOnly("23514");
	}

	@Test
	void caf1a_1_as_unicidades_e_indices_parciais_do_v17_seguem_valendo() throws Exception {
		var banco = PostgresDeTeste.migrado();
		sql(banco, "INSERT INTO numero (instancia, apelido, criado_em, principal) VALUES ('i1', 'a', now(), true)",
				"INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) VALUES (1, 'j', 'individual', now())",
				"INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em) VALUES ('p1', 1, 'real', now())",
				"INSERT INTO central_lembrete (pendencia_id, lembrar_em, reservado_em) VALUES (1, '2026-11-24T10:00:00-03:00', now())");
		// 23505 = unique_violation: um só número principal; um só pedido em aberto por conversa; (numero, jid); a chave da Central
		assertThat(List.of(codigoDaRecusa(banco, "INSERT INTO numero (instancia, apelido, criado_em, principal) VALUES ('i2', 'a', now(), true)"),
				codigoDaRecusa(banco, "INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em) VALUES ('p2', 1, 'real', now())"),
				codigoDaRecusa(banco, "INSERT INTO conversa (numero_id, jid, tipo_jid, criada_em) VALUES (1, 'j', 'individual', now())"),
				codigoDaRecusa(banco, "INSERT INTO central_lembrete (pendencia_id, lembrar_em, reservado_em) VALUES (1, '2026-11-24T10:00:00-03:00', now())")))
				.containsOnly("23505");
		// o que o índice parcial permite: segundo número não principal e pedido concluído
		sql(banco, "INSERT INTO numero (instancia, apelido, criado_em) VALUES ('i3', 'a', now())",
				"INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em) VALUES ('p3', 1, 'real', now(), now())");
		assertThatThrownBy(() -> sql(banco, "INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j', 'm', 'nao_existe', 1, now())"))
				.isInstanceOf(SQLException.class);
	}
}
