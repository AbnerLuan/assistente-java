package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAG1.7: um cliente não lê nem grava agenda de outro. Nas tabelas da agenda, a conexão da aplicação como o cliente B não vê as linhas de A, não as altera e não insere linha com o
 * tenant_id de A; a chave estrangeira composta recusa apontar compromisso de B para conversa, número, serviço ou recurso de A; e as operações e o motor chamados como B com ids de A
 * devolvem {@code nao_encontrado}.
 */
class AgendaEntreClientesTest {

	private static final List<String> TABELAS = List.of("agenda", "agenda_numero", "agenda_recurso", "agenda_servico", "agenda_servico_recurso",
			"agenda_compromisso", "agenda_ocupacao",
			"agenda_bloqueio", "agenda_evento", "agenda_espera", "agenda_envio", "agenda_vaga");

	private static AgendaDeTeste a;
	private static AgendaDeTeste b;
	private static long compromissoDeA;
	private static long bloqueioDeA;

	@BeforeAll
	static void semear() {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		a = new AgendaDeTeste(banco, 1, true);
		a.montar();
		a.semearConversa(1, 1, "5500000000101@s.whatsapp.net");
		a.configuracao.apontarNumero(1, a.agendaId);
		compromissoDeA = a.operacoes.marcar(a.pedidoDoPainel(terca("15:00"))).id();
		bloqueioDeA = a.operacoes.bloquear(new PedidoDeBloqueio(a.agendaId, null, terca("10:00"), terca("11:00"), "x", Autor.painel(7))).id();
		banco.semearComoDono(1,
				"INSERT INTO agenda_espera (agenda_id, conversa_id, servico_id, valido_ate, criado_em) VALUES (" + a.agendaId + ", 1, " + a.corteId
						+ ", '2026-12-31', now())",
				"INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em) VALUES (1, " + compromissoDeA
						+ ", 'lembrete', now(), now())",
				// AG6: a vaga da lista de espera é de A
				"INSERT INTO agenda_vaga (agenda_id, recurso_ids, periodo, motivo, criada_em) VALUES (" + a.agendaId + ", ARRAY[" + a.carlaId
						+ "]::bigint[], tstzrange(now() + interval '1 day', now() + interval '1 day 1 hour', '[)'), 'cancelado', now())");
		b = new AgendaDeTeste(banco, 2, true);
	}

	private static long contar(DataSource fonte, String comando) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement(); var rs = s.executeQuery(comando)) {
			rs.next();
			return rs.getLong(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static String executar(DataSource fonte, String comando) {
		try (Connection c = fonte.getConnection(); Statement s = c.createStatement()) {
			return "OK " + s.executeUpdate(comando);
		}
		catch (SQLException erro) {
			return erro.getSQLState();
		}
	}

	@Test
	void cada_tabela_so_mostra_e_altera_as_linhas_do_proprio_cliente() {
		for (String tabela : TABELAS) {
			assertThat(contar(a.fonte, "SELECT count(*) FROM " + tabela)).as("A vê as suas em " + tabela).isPositive();
			assertThat(contar(b.fonte, "SELECT count(*) FROM " + tabela + " WHERE tenant_id = 1")).as("B não vê as de A em " + tabela).isZero();
			assertThat(executar(b.fonte, "DELETE FROM " + tabela + " WHERE tenant_id = 1")).as("B não apaga as de A em " + tabela).isIn("OK 0", "42501");
			if (!tabela.equals("agenda_evento")) {
				assertThat(executar(b.fonte, "UPDATE " + tabela + " SET tenant_id = tenant_id WHERE tenant_id = 1")).as("B não altera as de A em " + tabela)
						.isEqualTo("OK 0");
			}
			assertThat(contar(a.fonte, "SELECT count(*) FROM " + tabela)).as("as de A seguem inteiras em " + tabela).isPositive();
		}
		assertThat(a.contar("agenda_compromisso")).isEqualTo(1);
	}

	@Test
	void b_nao_insere_linha_com_o_tenant_de_a() {
		assertThat(executar(b.fonte,
				"INSERT INTO agenda (tenant_id, nome, fuso, criado_em, atualizado_em) VALUES (1, 'Intrusa', 'America/Sao_Paulo', now(), now())"))
				.isEqualTo("42501");
		assertThat(executar(b.fonte, "INSERT INTO agenda_bloqueio (tenant_id, agenda_id, periodo, origem, criado_em) VALUES (1, " + a.agendaId
				+ ", tstzrange(now(), now() + interval '1 hour', '[)'), 'painel', now())")).isEqualTo("42501");
		assertThat(a.contar("agenda")).isEqualTo(1);
		assertThat(contar(b.fonte, "SELECT count(*) FROM agenda WHERE tenant_id = 1")).isZero();
	}

	@Test
	void a_chave_estrangeira_composta_recusa_apontar_para_o_cliente_vizinho() {
		b.agendaId = b.configuracao.salvarAgenda(Agenda.padrao("Agenda de B", "America/Sao_Paulo", AgendaDeTeste.SEG_A_SEX)).id();
		String compromisso = "INSERT INTO agenda_compromisso (agenda_id, %s, titulo, contato_nome, situacao, origem, inicio, fim, criado_em, atualizado_em) VALUES ("
				+ b.agendaId
				+ ", %s, 'x', 'Ana', 'marcado', 'painel', now() + interval '1 day', now() + interval '2 day', now(), now())";
		assertThat(executar(b.fonte, compromisso.formatted("conversa_id", "1"))).as("conversa de A").isEqualTo("23503");
		assertThat(executar(b.fonte, compromisso.formatted("servico_id", a.corteId))).as("serviço de A").isEqualTo("23503");
		assertThat(executar(b.fonte,
				"INSERT INTO agenda_compromisso (agenda_id, titulo, contato_nome, situacao, origem, inicio, fim, criado_em, atualizado_em) VALUES ("
						+ a.agendaId
						+ ", 'x', 'Ana', 'marcado', 'painel', now() + interval '1 day', now() + interval '2 day', now(), now())"))
				.as("agenda de A").isEqualTo("23503");
		assertThat(executar(b.fonte, "INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (1, " + b.agendaId + ")")).as("número de A").isEqualTo("23503");
		long recursoDeB = b.recurso(Tipo.PROFISSIONAL, "Bia", 0);
		long servicoDeB = b.servico("Corte de B", 30, null, null, 0, true, recursoDeB);
		assertThat(executar(b.fonte,
				"INSERT INTO agenda_servico_recurso (agenda_id, servico_id, recurso_id) VALUES (" + b.agendaId + ", " + servicoDeB + ", " + a.carlaId + ")"))
				.as("recurso de A").isEqualTo("23503");
		assertThat(executar(b.fonte, "INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (" + compromissoDeA + ", " + recursoDeB
				+ ", tstzrange(now(), now() + interval '1 hour', '[)'))")).as("compromisso de A").isEqualTo("23503");
		// AG6 (CAG6.9): a vaga não aponta a agenda de A, e a entrada da espera de B não aponta o pendente de A como oferta
		assertThat(executar(b.fonte, "INSERT INTO agenda_vaga (agenda_id, recurso_ids, periodo, motivo, criada_em) VALUES (" + a.agendaId
				+ ", '{}', tstzrange(now(), now() + interval '1 hour', '[)'), 'cancelado', now())")).as("agenda de A na vaga").isEqualTo("23503");
		assertThat(
				executar(b.fonte, "INSERT INTO agenda_espera (agenda_id, conversa_id, servico_id, compromisso_id, valido_ate, criado_em) VALUES (" + b.agendaId
						+ ", NULL, " + servicoDeB + ", " + compromissoDeA + ", '2026-12-31', now())"))
				.as("oferta de A na espera de B").isNotEqualTo("OK 1");
	}

	@Test
	void operacoes_e_motor_como_b_com_ids_de_a_devolvem_nao_encontrado() {
		var autor = Autor.painel(9);
		var consulta = new ConsultaDeHorarios(a.agendaId, a.corteId, terca("09:00"), terca("18:00"), null, null, 3);
		var codigos = List.of(
				AgendaDeTeste.erro(() -> b.motor.horariosLivres(consulta)).codigo(),
				AgendaDeTeste.erro(() -> b.operacoes.marcar(a.pedidoDoPainel(terca("16:00")))).codigo(),
				AgendaDeTeste.erro(() -> b.operacoes.cancelar(compromissoDeA, autor)).codigo(),
				AgendaDeTeste.erro(() -> b.operacoes.aprovar(compromissoDeA, autor)).codigo(),
				AgendaDeTeste.erro(() -> b.operacoes.confirmar(compromissoDeA, autor)).codigo(),
				AgendaDeTeste.erro(() -> b.operacoes.marcarFalta(compromissoDeA, autor)).codigo(),
				AgendaDeTeste.erro(() -> b.operacoes.marcarAtendido(compromissoDeA, autor)).codigo(),
				AgendaDeTeste.erro(() -> b.operacoes.remarcar(compromissoDeA, terca("16:00"), Map.of(), autor)).codigo(),
				AgendaDeTeste.erro(() -> b.operacoes.bloquear(new PedidoDeBloqueio(a.agendaId, null, terca("10:00"), terca("11:00"), "x", autor))).codigo(),
				AgendaDeTeste.erro(() -> b.operacoes.removerBloqueio(bloqueioDeA, autor)).codigo(),
				AgendaDeTeste.erro(() -> b.configuracao.salvarRecurso(new Recurso(null, a.agendaId, Tipo.SALA, "Invasora", null, 0, true))).codigo(),
				AgendaDeTeste.erro(() -> b.configuracao.salvarServico(new Servico(null, a.agendaId, "Invasor", 30, null, null, 0, true, "", true, List.of())))
						.codigo(),
				AgendaDeTeste.erro(() -> b.configuracao.salvarAgenda(a.repositorio.agenda(a.agendaId).orElseThrow())).codigo(),
				AgendaDeTeste.erro(() -> b.configuracao.ativar(a.agendaId)).codigo(),
				AgendaDeTeste.erro(() -> b.configuracao.desativar(a.agendaId)).codigo(),
				AgendaDeTeste.erro(() -> b.configuracao.apontarNumero(1, a.agendaId)).codigo());
		assertThat(codigos).hasSize(16).containsOnly("nao_encontrado");
		// nada de A mudou
		assertThat(a.contar("agenda_compromisso")).isEqualTo(1);
		assertThat(a.contar("agenda_bloqueio")).isEqualTo(1);
		assertThat(a.repositorio.compromisso(compromissoDeA, false).orElseThrow().situacao()).isEqualTo(Situacao.MARCADO);
		assertThat(a.repositorio.agenda(a.agendaId).orElseThrow().ativa()).isFalse();
	}
}
