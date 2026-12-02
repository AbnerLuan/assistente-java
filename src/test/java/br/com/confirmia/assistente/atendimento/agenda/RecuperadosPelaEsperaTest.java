package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Autor;

/**
 * CAG6.5 (DG6.10): o indicador "horários recuperados pela lista de espera" conta só as ofertas que viraram marcado; a recusada (cancelada), a expirada e a que ainda espera resposta não contam.
 */
class RecuperadosPelaEsperaTest extends BaseDaEspera {

	@Test
	void cag6_5_conta_so_a_oferta_que_virou_marcado() {
		long a = conversaDe(CLI, "Ana");
		long b = conversaDe(CLI2, "Bia");
		long c = conversaDe(CLI3, "Carlos");
		entrar(a, dias(), periodos());
		entrar(b, dias(), periodos());
		entrar(c, dias(), periodos());
		for (int hora : new int[] { 14, 15, 16 }) {
			liberar(ocupar(quintaProxima(hora, 0)));
		}
		// uma oferta por volta (o espaçamento do número): três voltas, três ofertas
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(voltaDaEspera(200)).isEqualTo(1);
		assertThat(voltaDaEspera(200)).isEqualTo(1);
		assertThat(ofertasEmAberto()).isEqualTo(3);

		var ofertas = jdbc.sql("SELECT id FROM agenda_compromisso WHERE wa_msg_id LIKE 'espera:%' ORDER BY id").query(Long.class).list();
		LocalDate hoje = LocalDate.of(2026, 10, 15);
		assertThat(consultasDaAgenda.recuperadosPelaEspera(hoje, hoje)).as("nenhuma virou marcado ainda").isZero();

		operacoesDaAgenda.aprovar(ofertas.get(0), Autor.ia());
		operacoesDaAgenda.cancelar(ofertas.get(1), Autor.ia());
		assertThat(consultasDaAgenda.recuperadosPelaEspera(hoje, hoje)).isEqualTo(1);

		relogio.avancar(Duration.ofMinutes(31));
		operacoesDaAgenda.expirarVencidos();
		assertThat(consultasDaAgenda.recuperadosPelaEspera(hoje, hoje)).as("a expirada não conta").isEqualTo(1);
		assertThat(consultasDaAgenda.recuperadosPelaEspera(hoje.plusDays(1), hoje.plusDays(5))).as("fora do período").isZero();
	}
}
