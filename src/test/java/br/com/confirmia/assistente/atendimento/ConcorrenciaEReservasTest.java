package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;

/** CA12.26 e CA12.33 (unidade): lerConcorrencia contra o Python e a ReservasDaHora (_Reserva, agendador.py:362-384). */
class ConcorrenciaEReservasTest {

	static Stream<JsonNode> lerCasos() {
		return Oraculo12b.linhas("ler_concorrencia").stream();
	}

	// port: test_spec05_endpoint_sombra.py::test_concorrencia_valida, test_concorrencia_invalida
	@ParameterizedTest
	@MethodSource("lerCasos")
	void ca12_26_ler_concorrencia_igual_ao_python(JsonNode caso) {
		String valor = caso.get(0).isNull() ? null : caso.get(0).asString();
		boolean gateway = caso.get(1).asBoolean();
		if (caso.get(3).isNull()) {
			assertThat(ProvedorDoAtendimento.lerConcorrencia(valor, gateway)).isEqualTo(caso.get(2).asInt());
		}
		else {
			assertThatThrownBy(() -> ProvedorDoAtendimento.lerConcorrencia(valor, gateway)).isInstanceOf(IllegalStateException.class)
					.hasMessage(caso.get(3).asString());
		}
	}

	@Test
	void ca12_26_faixas_e_padroes() {
		assertThat(ProvedorDoAtendimento.lerConcorrencia(null, false)).isEqualTo(10);
		assertThat(ProvedorDoAtendimento.lerConcorrencia(null, true)).isEqualTo(100);
		assertThatThrownBy(() -> ProvedorDoAtendimento.lerConcorrencia("51", false))
				.hasMessage("ATENDIMENTO_LLM_CONCORRENCIA precisa ser um número de 1 a 50");
		assertThatThrownBy(() -> ProvedorDoAtendimento.lerConcorrencia("501", true))
				.hasMessage("ATENDIMENTO_LLM_CONCORRENCIA precisa ser um número de 1 a 500 com ATENDIMENTO_LLM_MODO=gateway");
	}

	// port: test_spec06_ia_respondendo.py::test_reserva_* (a _Reserva)
	@Test
	void ca12_33_reserva_faz_solta_parcial_e_solta_o_resto() {
		var reservas = new ReservasDaHora();
		var r = reservas.reserva(7L);
		r.fazer(3);
		assertThat(reservas.reservadas(7L)).isEqualTo(3);
		r.soltar(1);
		assertThat(r.n()).isEqualTo(2);
		assertThat(reservas.reservadas(7L)).isEqualTo(2);
		r.soltar(null);
		assertThat(r.n()).isZero();
		assertThat(reservas.reservadas(7L)).isZero();
		r.soltar(null);
		assertThat(reservas.reservadas(7L)).isZero();
	}

	@Test
	void ca12_33_soltar_nunca_passa_do_que_a_reserva_tem_e_numeros_nao_se_misturam() {
		var reservas = new ReservasDaHora();
		var a = reservas.reserva(1L);
		var a2 = reservas.reserva(1L);
		var b = reservas.reserva(2L);
		a.fazer(2);
		a2.fazer(2);
		b.fazer(1);
		assertThat(reservas.reservadas(1L)).isEqualTo(4);
		assertThat(reservas.reservadas(2L)).isEqualTo(1);
		a.soltar(10);
		assertThat(reservas.reservadas(1L)).isEqualTo(2);
		a.soltar(0);
		a2.soltar(null);
		assertThat(reservas.reservadas(1L)).isZero();
		assertThat(reservas.reservadas(2L)).isEqualTo(1);
		b.soltar(null);
		assertThat(reservas.reservadas(2L)).isZero();
	}
}
