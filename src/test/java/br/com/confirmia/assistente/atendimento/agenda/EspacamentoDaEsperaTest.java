package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** CAG6.7 (DG6.4): o espaçamento do número vale para as ofertas: duas vagas na mesma volta rendem uma oferta, e a outra sai quando o espaçamento passa. */
class EspacamentoDaEsperaTest extends BaseDaEspera {

	@Test
	void cag6_7_duas_vagas_na_mesma_volta_rendem_uma_oferta_e_a_outra_espera_o_espacamento() {
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		entrar(ana, dias(), periodos());
		var b = entrar(bia, dias(), periodos());
		liberar(ocupar(quintaProxima(14, 0)));
		liberar(ocupar(quintaProxima(16, 0)));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(ofertasRecebidas(CLI)).hasSize(1);
		assertThat(enviadasAo(CLI2)).isEmpty();
		assertThat(situacaoDaEntrada(b.id())).isEqualTo("ativa");

		assertThat(voltaDaEspera(200)).isEqualTo(1);
		assertThat(ofertasRecebidas(CLI2)).hasSize(1);
	}
}
