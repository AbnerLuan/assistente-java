package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.OperacoesDaAgenda;

/**
 * CAG5.4: nenhum envio a contato bloqueado, ignorado da IA, "sem interesse" ou sem telefone, nem com o portão fechado ou a agenda desativada (marcados {@code pulada} com o motivo, ou nem
 * lidos). CAG5.5: o compromisso cancelado ou remarcado depois da reserva não recebe a mensagem do horário antigo (conferido sob o lock, antes do POST).
 */
class ElegibilidadeDoEnvioTest extends BaseDaConfirmacao {

	@Autowired
	EnvioDoCompromisso envioDoCompromisso;
	@Autowired
	ConsultasDaAgenda consultas;
	@Autowired
	OperacoesDaAgenda operacoes;

	@Test
	void cag5_4_bloqueado_ignorado_sem_interesse_e_sem_telefone_ficam_pulados_com_o_motivo() {
		long bloqueada = conversaDe(CLI, "Bia");
		long ignorada = conversaDe(CLI2, "Ivo");
		long semInteresse = conversaDe(CLI3, "Sem");
		long a = compromisso("Bia", null, bloqueada, sexta(9, 0), "marcado");
		long b = compromisso("Ivo", null, ignorada, sexta(10, 0), "marcado");
		long c = compromisso("Sem", null, semInteresse, sexta(11, 0), "marcado");
		long d = compromisso("Nina", null, null, sexta(12, 0), "marcado");
		semearAg("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (" + numA + ", '" + CLI + "', 'teste', now())");
		semearAg("INSERT INTO contato_ignorado (numero_id, contato, criado_em, criado_por) VALUES (" + numA + ", '" + CLI2.replace(SUFIXO, "")
				+ "', now(), 'teste')");
		semearAg("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (" + numA + ", '" + CLI3 + "', 'palavra', now())");

		for (int i = 0; i < 6; i++) {
			passarEVoltar(200);
		}
		assertThat(estadoDoEnvio(a, "confirmacao")).isEqualTo("pulada");
		assertThat(motivoDoEnvio(a, "confirmacao")).isEqualTo("bloqueado");
		assertThat(motivoDoEnvio(b, "confirmacao")).isEqualTo("ia_desligada");
		assertThat(motivoDoEnvio(c, "confirmacao")).isEqualTo("sem_interesse");
		assertThat(motivoDoEnvio(d, "confirmacao")).isEqualTo("sem_telefone");
		assertThat(envios()).as("nada saiu para ninguém").isEmpty();
	}

	@Test
	void cag5_4_com_o_portao_fechado_ou_a_agenda_desativada_nada_sai_e_nada_muda() {
		long conversa = conversaDe(CLI, "Ana");
		long c = compromisso("Ana", null, conversa, sexta(10, 0), "marcado");
		semearAg("UPDATE agenda SET ativa = false WHERE id = 1");
		assertThat(laco.voltarEmCadaCliente()).isZero();
		semearAg("UPDATE agenda SET ativa = true WHERE id = 1");
		ligarAFuncao(false);
		assertThat(laco.voltarEmCadaCliente()).isZero();
		assertThat(passarEVoltar(300)).isZero();
		assertThat(envios()).isEmpty();
		assertThat(linhasDeEnvio(c, "confirmacao")).isEmpty();
		assertThat(contarDaAgenda("agenda_envio")).isZero();
	}

	@Test
	void cag5_5_cancelado_ou_remarcado_depois_da_reserva_nao_recebe_a_mensagem_do_horario_antigo() {
		long conversa = conversaDe(CLI, "Ana");
		long conversa2 = conversaDe(CLI2, "Beto");
		long cancelado = compromisso("Ana", null, conversa, sexta(10, 0), "marcado");
		long remarcado = compromisso("Beto", null, conversa2, sexta(11, 0), "marcado");
		// o laço leu os dois como candidatos...
		var agenda = consultas.agenda();
		var candidatos = consultas.paraConfirmar(agenda.idGravado(), java.time.LocalDate.of(2026, 10, 16));
		assertThat(candidatos).hasSize(2);
		var ctx = new EnvioDoCompromisso.Contexto(agenda, SP, consultas.numerosDaAgenda(agenda.idGravado()));
		// ...e antes do POST um foi cancelado e o outro remarcado
		semearAg("UPDATE agenda_compromisso SET situacao = 'cancelado' WHERE id = " + cancelado);
		semearAg("UPDATE agenda_compromisso SET inicio = '" + sexta(14, 0) + "', fim = '" + sexta(15, 0) + "' WHERE id = " + remarcado);

		for (var c : candidatos) {
			assertThat(envioDoCompromisso.tentar(c, "confirmacao", numA, ctx)).isFalse();
		}
		assertThat(envios()).as("nenhuma mensagem do horário antigo").isEmpty();
		assertThat(motivoDoEnvio(cancelado, "confirmacao")).isEqualTo("situacao_mudou");
		assertThat(motivoDoEnvio(remarcado, "confirmacao")).isEqualTo("horario_mudou");
		assertThat(estadoDoEnvio(remarcado, "confirmacao")).isEqualTo("pulada");
	}
}
