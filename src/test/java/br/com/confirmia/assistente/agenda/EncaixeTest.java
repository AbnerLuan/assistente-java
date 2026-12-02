package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** CAG1.5: o encaixe é só da equipe. Sem encaixe o banco recusa a sobreposição (23P01); com origem ia e encaixe o código recusa e o CHECK também. */
class EncaixeTest {

	private static String sqlState(AgendaDeTeste t, String comando) {
		try (Connection c = t.fonte.getConnection(); Statement s = c.createStatement()) {
			s.execute(comando);
			return "ACEITO";
		}
		catch (SQLException erro) {
			return erro.getSQLState();
		}
	}

	@Test
	void cag1_5_a_equipe_encaixa_e_sem_encaixe_o_banco_recusa() {
		var t = AgendaDeTeste.nova();
		var primeiro = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));

		assertThat(AgendaDeTeste.erro(() -> t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")))).codigo()).isEqualTo("horario_ocupado");

		var encaixado = t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("15:00")), Map.of(Tipo.PROFISSIONAL, t.carlaId), true, false, null, null));
		assertThat(encaixado.encaixe()).isTrue();
		assertThat(encaixado.id()).isNotEqualTo(primeiro.id());
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + encaixado.id() + " AND encaixe")).isEqualTo(1);
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + primeiro.id() + " AND NOT encaixe")).isEqualTo(1);
	}

	@Test
	void o_banco_recusa_a_ocupacao_sobreposta_sem_encaixe_por_sql_direto() {
		var t = AgendaDeTeste.nova();
		var primeiro = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		var segundo = t.operacoes.marcar(t.com(t.pedidoDoPainel(terca("16:00")), null, false, false, null, null));
		String sql = "INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo, encaixe) VALUES (" + segundo.id() + ", " + t.carlaId + ", tstzrange('"
				+ terca("15:30") + "', '" + terca("16:30") + "', '[)'), false)";
		assertThat(sqlState(t, sql)).isEqualTo("23P01");
		assertThat(sqlState(t, sql.replace("false)", "true)"))).as("com encaixe o banco deixa").isEqualTo("ACEITO");
		assertThat(primeiro.id()).isNotEqualTo(segundo.id());
	}

	@Test
	void a_ia_nao_encaixa_no_codigo_nem_no_banco() {
		var t = AgendaDeTeste.nova();
		var pedido = t.com(t.pedidoDaIa(terca("15:00")), null, true, false, null, null);
		assertThat(AgendaDeTeste.erro(() -> t.operacoes.marcar(pedido)).codigo()).isEqualTo("encaixe_so_da_equipe");
		assertThat(t.contar("agenda_compromisso")).isZero();
		String sql = "INSERT INTO agenda_compromisso (agenda_id, titulo, contato_nome, situacao, origem, encaixe, inicio, fim, criado_em, atualizado_em) VALUES ("
				+ t.agendaId
				+ ", 'Livre', 'Ana', 'marcado', 'ia', true, now() + interval '1 day', now() + interval '2 day', now(), now())";
		assertThat(sqlState(t, sql)).as("CHECK NOT (encaixe AND origem = 'ia')").isEqualTo("23514");
		assertThat(sqlState(t, sql.replace("'ia', true", "'painel', true"))).isEqualTo("ACEITO");
	}
}
