package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** CAG5b.4: no fechamento atrasado o teto é o do dia da véspera: o número que o bateu às 18:00 tem o motivo {@code teto}, e não {@code janela}. */
@TestPropertySource(properties = "assistente.agenda.envios.teto-por-numero-dia=1")
class FechamentoAtrasadoComTetoTest extends BaseDaConfirmacao {

	@Test
	void cag5b_4_teto_batido_as_18h_da_vespera_e_laco_parado_as_3h_da_motivo_teto() {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 3, 0, 0));
		long enviada = compromisso("Bia", null, conversaDe(CLI2, "Bia"), sexta(12, 0), "marcado");
		long pendente = compromisso("Ana", null, conversaDe(CLI, "Ana"), sexta(10, 0), "marcado");
		semearAg("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + numA + ", " + enviada
				+ ", 'confirmacao', '" + sexta(12, 0) + "', '" + emSp(15, 18, 0) + "', 'enviada')");
		laco.voltarEmCadaCliente();
		assertThat(estadoDoEnvio(pendente, "confirmacao")).isEqualTo("pulada");
		assertThat(motivoDoEnvio(pendente, "confirmacao")).isEqualTo("teto");
	}
}
