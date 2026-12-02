package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * CAG6.7 (DG6.4): as ofertas só saem entre 08:00 e 20:00 no fuso da agenda, contam no teto do número, respeitam o espaçamento entre mensagens do número e a oferta nunca é criada
 * quando o envio não pode sair agora (o horário não fica preso a uma mensagem parada). Horário a menos de 2 h não é ofertado (OfertaDaEsperaTest).
 */
@TestPropertySource(properties = "assistente.agenda.envios.teto-por-numero-dia=1")
class FreiosDaEsperaTest extends BaseDaEspera {

	@Test
	void cag6_7_fora_da_janela_nao_oferta_e_a_vaga_espera_ate_as_8() {
		long ana = conversaDe(CLI, "Ana");
		var a = entrar(ana, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		relogio.definir(LocalDateTime.of(2026, 10, 15, 21, 0));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(ofertasEmAberto()).as("sem mensagem não há oferta").isZero();
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ativa");
		assertThat(vagasPendentes()).as("a vaga fica para a volta seguinte").isEqualTo(1);

		relogio.definir(LocalDateTime.of(2026, 10, 16, 8, 30));
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(ofertasRecebidas(CLI)).hasSize(1);
	}

	@Test
	void cag6_7_a_oferta_conta_no_teto_do_numero_e_a_segunda_espera_o_dia_seguinte() {
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		entrar(ana, dias(), periodos());
		var b = entrar(bia, dias(), periodos());
		liberar(ocupar(quintaProxima(14, 0)));
		liberar(ocupar(quintaProxima(16, 0)));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).as("o teto é 1: só uma oferta hoje").isEqualTo(1);
		assertThat(ofertasRecebidas(CLI)).hasSize(1);
		assertThat(voltaDaEspera(300)).isZero();
		assertThat(enviadasAo(CLI2)).isEmpty();
		assertThat(situacaoDaEntrada(b.id())).isEqualTo("ativa");

		relogio.definir(LocalDateTime.of(2026, 10, 16, 9, 0));
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(ofertasRecebidas(CLI2)).hasSize(1);
	}
}
