package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/**
 * CAG6.3: sem resposta até o fim do prazo da oferta o pendente expira (AG1), a entrada volta a {@code ativa}, a vaga reaparece e a próxima entrada recebe a oferta na volta seguinte; quem
 * não respondeu não recebe de novo o mesmo início.
 */
class EsperaSemRespostaTest extends BaseDaEspera {

	@Test
	void cag6_3_a_oferta_sem_resposta_expira_e_vai_a_proxima_sem_repetir_a_primeira() {
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		var a = entrar(ana, dias(), periodos());
		var b = entrar(bia, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(ofertasRecebidas(CLI)).hasSize(1);
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ofertada");

		// 31 min depois (a oferta vale 30): expira o pendente, que reabre o horário
		relogio.avancar(Duration.ofMinutes(31));
		assertThat(operacoesDaAgenda.expirarVencidos()).isEqualTo(1);
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);

		assertThat(situacaoDaEntrada(a.id())).as("quem não respondeu volta à fila").isEqualTo("ativa");
		assertThat(situacaoDaEntrada(b.id())).isEqualTo("ofertada");
		assertThat(ofertasRecebidas(CLI2)).hasSize(1);
		assertThat(ofertasRecebidas(CLI)).as("a primeira não recebe o mesmo início de novo").hasSize(1);
		assertThat(ofertasEmAberto()).isEqualTo(1);
		assertThat(jdbc.sql(
				"SELECT count(*) FROM agenda_evento e JOIN agenda_compromisso c ON c.id = e.compromisso_id WHERE e.tipo = 'expirado' AND c.wa_msg_id LIKE 'espera:%'")
				.query(Long.class).single()).as("a oferta expirou pelo vencimento da AG1").isEqualTo(1);
	}

	@Test
	void cag6_3_a_queda_depois_do_pendente_e_antes_do_envio_nao_prende_o_horario() {
		long ana = conversaDe(CLI, "Ana");
		var a = entrar(ana, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		// a oferta foi criada e o processo caiu antes de reservar a mensagem: pendente e entrada ofertada, sem linha de envio
		var oferta = espera.ofertar(espera.vagasPendentes(10).getFirst().id(), relogio.instant(), br.com.confirmia.assistente.agenda.FiltroDaOferta.TODOS)
				.oferta()
				.orElseThrow();
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ofertada");
		assertThat(ofertasEmAberto()).isEqualTo(1);

		relogio.avancar(Duration.ofMinutes(6));
		lacoDaEspera.voltarEmCadaCliente();

		assertThat(oferta.compromissoId()).isPositive();
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = ?").param(oferta.compromissoId()).query(String.class).single())
				.as("a oferta sem mensagem é cancelada").isEqualTo("cancelado");
		assertThat(contarDaAgenda("agenda_ocupacao")).as("o horário volta a ficar livre").isZero();
	}
}
