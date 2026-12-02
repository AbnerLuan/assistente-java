package br.com.confirmia.assistente.base.cliente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.banco.migracao.SchemaDoPostgres;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste.Banco;

/**
 * CAG1.19 (spec AG1): a V44 sobe sobre a V43 sem mexer no que existe, cria a extensão btree_gist como o dono (não superusuário), as dez tabelas com RLS ligada e forçada e a política,
 * os privilégios (sem UPDATE/DELETE em agenda_evento), a restrição de exclusão e as chaves estrangeiras (cascatas e SET NULL (conversa_id)). A volta é o elo 44 -> 43 do
 * atualizar-java.sh (deploy/tests, test_flyway_no_rollback.py).
 */
class MigracaoDaV44Test {

	static final List<String> TABELAS = List.of("agenda", "agenda_numero", "agenda_recurso", "agenda_servico", "agenda_servico_recurso", "agenda_compromisso",
			"agenda_ocupacao",
			"agenda_bloqueio", "agenda_evento", "agenda_espera", "agenda_envio");

	static String um(DataSource fonte, String consulta) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(consulta)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	static void executar(DataSource fonte, String... comandos) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
			for (String comando : comandos) {
				s.execute(comando);
			}
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void cag1_19_a_v44_sobe_sobre_a_v43_cria_a_extensao_como_o_dono_e_as_tabelas_com_rls_forcada() {
		var banco = PostgresDeTeste.vazio();
		var dono = banco.comoDonoSemCliente();
		SchemaDoPostgres.aplicarAte(dono, PostgresDeTeste.APP, "43");
		var s = banco.comoSuperusuario();
		assertThat(um(s, "SELECT to_regclass('public.agenda') IS NULL")).as("antes da V44 a agenda não existe").isEqualTo("t");
		assertThat(um(s, "SELECT count(*) FROM pg_extension WHERE extname = 'btree_gist'")).isEqualTo("0");
		assertThat(um(s, "SELECT rolsuper FROM pg_roles WHERE rolname = '" + PostgresDeTeste.DONO + "'")).as("o dono do Flyway não é superusuário")
				.isEqualTo("f");

		assertThat(SchemaDoPostgres.aplicar(dono, PostgresDeTeste.APP)).as("a V44 é nova sobre a V43").isGreaterThanOrEqualTo(1);

		assertThat(Integer.parseInt(um(s, "SELECT max(version::int)::text FROM flyway_schema_history WHERE success"))).isGreaterThanOrEqualTo(44);
		assertThat(um(s, "SELECT count(*) FROM pg_extension WHERE extname = 'btree_gist'")).as("a V44 cria a extensão pelo dono").isEqualTo("1");
		for (String tabela : TABELAS) {
			assertThat(um(s, "SELECT count(*) FROM " + tabela)).as(tabela).isEqualTo("0");
			assertThat(um(s, "SELECT relrowsecurity AND relforcerowsecurity FROM pg_class WHERE oid = '" + tabela + "'::regclass")).as("RLS de " + tabela)
					.isEqualTo("t");
			assertThat(um(s, "SELECT count(*) FROM pg_policy WHERE polrelid = '" + tabela + "'::regclass AND polname = 'isolamento_por_cliente'"))
					.as("política de " + tabela)
					.isEqualTo("1");
			assertThat(um(s, "SELECT coalesce(bool_or(a.grantee = 0), false) FROM pg_class c, aclexplode(c.relacl) a WHERE c.oid = '" + tabela + "'::regclass"))
					.as("o público não alcança " + tabela).isEqualTo("f");
			assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', '" + tabela + "', 'SELECT')")).isEqualTo("t");
			assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', '" + tabela + "', 'INSERT')")).isEqualTo("t");
			String alteravel = "agenda_evento".equals(tabela) ? "f" : "t";
			assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', '" + tabela + "', 'UPDATE')")).as("UPDATE em " + tabela)
					.isEqualTo(alteravel);
			assertThat(um(s, "SELECT has_table_privilege('" + PostgresDeTeste.APP + "', '" + tabela + "', 'DELETE')")).as("DELETE em " + tabela)
					.isEqualTo(alteravel);
		}
		assertThat(um(s, "SELECT count(*) FROM pg_constraint WHERE conrelid = 'agenda_ocupacao'::regclass AND contype = 'x'")).as("a restrição de exclusão")
				.isEqualTo("1");
	}

	private static void semear(Banco banco, long cliente, long id) {
		banco.semearComoDono(cliente,
				"INSERT INTO numero (id, instancia, apelido, criado_em) VALUES (" + id + ", 'inst-" + id + "', 'n', now())",
				"INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (" + id + ", " + id + ", 'j-" + id + "', 'individual', now())",
				"INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (" + id + ", 'Agenda', 'America/Sao_Paulo', now(), now())",
				"INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (" + id + ", " + id + ", 'profissional', 'Carla')",
				"INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min) VALUES (" + id + ", " + id + ", 'Corte', 30)",
				"INSERT INTO agenda_servico_recurso (agenda_id, servico_id, recurso_id) VALUES (" + id + ", " + id + ", " + id + ")",
				"INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + id + ", " + id + ")");
	}

	private static final String COMPROMISSO = "INSERT INTO agenda_compromisso (id, agenda_id, servico_id, conversa_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) "
			+ "VALUES (%d, %d, %d, %d, 'Ana', '2026-12-10T15:00:00Z', '2026-12-10T15:30:00Z', 'marcado', 'painel', now(), now())";

	@Test
	void a_restricao_de_exclusao_recusa_a_sobreposicao_no_mesmo_recurso_e_deixa_o_encaixe() {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 1, 101);
		var app = banco.comoAppDoCliente(1);
		executar(app, String.format(COMPROMISSO, 1, 101, 101, 101), String.format(COMPROMISSO, 2, 101, 101, 101),
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (1, 101, tstzrange('2026-12-10T15:00:00Z', '2026-12-10T15:30:00Z'))");
		assertThatThrownBy(() -> executar(app,
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (2, 101, tstzrange('2026-12-10T15:00:00Z', '2026-12-10T15:30:00Z'))"))
				.hasMessageContaining("agenda_ocupacao_sem_sobreposicao");
		executar(app,
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (2, 101, tstzrange('2026-12-10T15:30:00Z', '2026-12-10T16:00:00Z'))",
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo, encaixe) VALUES (2, 101, tstzrange('2026-12-10T15:00:00Z', '2026-12-10T15:30:00Z'), true)");
		assertThat(um(app, "SELECT count(*) FROM agenda_ocupacao")).isEqualTo("3");
	}

	@Test
	void as_cascatas_e_o_set_null_da_conversa() {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 1, 101);
		var app = banco.comoAppDoCliente(1);
		var s = banco.comoSuperusuario();
		executar(app, String.format(COMPROMISSO, 1, 101, 101, 101),
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (1, 101, tstzrange('2026-12-10T15:00:00Z', '2026-12-10T15:30:00Z'))",
				"INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (1, 'criado', 'painel', now())",
				"INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em) VALUES (101, 1, 'confirmacao', '2026-12-10T15:00:00Z', now())");
		assertThatThrownBy(() -> executar(app, "UPDATE agenda_evento SET tipo = 'faltou'")).as("só inclusão").hasMessageContaining("permission denied");
		assertThatThrownBy(() -> executar(app, "DELETE FROM agenda_evento")).hasMessageContaining("permission denied");
		assertThatThrownBy(() -> executar(app, "DELETE FROM agenda_servico")).as("serviço com histórico não se apaga")
				.hasMessageContaining("violates foreign key");
		assertThatThrownBy(() -> executar(app, "DELETE FROM agenda_recurso")).as("recurso com ocupação não se apaga")
				.hasMessageContaining("violates foreign key");

		executar(banco.comoDonoDoCliente(1), "DELETE FROM conversa WHERE id = 101");
		assertThat(um(s, "SELECT count(*) FROM agenda_compromisso")).as("apagar a conversa não apaga o compromisso").isEqualTo("1");
		assertThat(um(s, "SELECT conversa_id IS NULL FROM agenda_compromisso")).as("só a conversa_id é anulada").isEqualTo("t");
		assertThat(um(s, "SELECT tenant_id FROM agenda_compromisso")).as("o tenant_id fica").isEqualTo("1");

		executar(banco.comoDonoDoCliente(1), "DELETE FROM numero WHERE id = 101");
		assertThat(um(s, "SELECT count(*) FROM agenda_numero")).as("apagar o número tira o apontamento").isEqualTo("0");
		assertThat(um(s, "SELECT count(*) FROM agenda_envio")).as("e as reservas do número").isEqualTo("0");

		executar(app, "DELETE FROM agenda_compromisso");
		assertThat(um(s, "SELECT (SELECT count(*) FROM agenda_ocupacao) + (SELECT count(*) FROM agenda_evento) + (SELECT count(*) FROM agenda_envio)"))
				.as("apagar o compromisso leva ocupações, eventos e envios").isEqualTo("0");
		executar(app, "DELETE FROM agenda");
		assertThat(
				um(s, "SELECT (SELECT count(*) FROM agenda_servico) + (SELECT count(*) FROM agenda_recurso) + (SELECT count(*) FROM agenda_servico_recurso)"))
				.as("apagar a agenda leva serviços e recursos").isEqualTo("0");
	}

	@Test
	void apagar_a_agenda_com_historico_leva_tudo_sem_depender_da_ordem() {
		var banco = PostgresDeTeste.migrado();
		semear(banco, 1, 101);
		var app = banco.comoAppDoCliente(1);
		executar(app, String.format(COMPROMISSO, 1, 101, 101, 101),
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (1, 101, tstzrange('2026-12-10T15:00:00Z', '2026-12-10T15:30:00Z'))");
		executar(app, "DELETE FROM agenda");
		assertThat(um(app, "SELECT (SELECT count(*) FROM agenda_compromisso) + (SELECT count(*) FROM agenda_ocupacao) + (SELECT count(*) FROM agenda_servico)"))
				.isEqualTo("0");
	}
}
