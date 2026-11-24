package br.com.confirmia.assistente.central;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.base.teste.RelogioDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * Spec 11c, CA11c.6 (D5): o {@code TurnoDaCentral.hoje}, calculado uma vez, na criacao, como
 * {@code LocalDate.now(relogio.withZone(America/Sao_Paulo))}. O oraculo do Python ({@code hoje} do casos-python.json) traz instantes em UTC
 * e o dia de Brasilia. Nenhuma dependencia do fuso da JVM: o mesmo resultado com o relogio em UTC, em Brasilia e em Toquio.
 */
class TurnoHojeTest {

	static Stream<Arguments> casos() {
		return OraculoDaCentral.casos("hoje", c -> c.get("instante").asString());
	}

	// port: test_spec47_edicoes_central.py::test_d5b_mes_atual_e_hoje_vem_do_fuso_de_brasilia, test_spec46_gastos_fixos.py::test_mes_atual_vem_do_fuso_de_brasilia,
	// test_qa_spec48.py::test_ca48_1_virada_de_dia_em_brasilia_usa_hoje_do_fuso_e_nao_do_utc
	@ParameterizedTest(name = "{0}")
	@MethodSource("casos")
	void ca11c_6_hoje_do_turno_bate_com_o_python_em_qualquer_fuso_da_jvm(String rotulo, JsonNode caso) {
		Instant instante = Instant.parse(caso.get("instante").asString().replace("+00:00", "Z"));
		for (ZoneId fuso : new ZoneId[]{ZoneOffset.UTC, ZoneId.of("America/Sao_Paulo"), ZoneId.of("Asia/Tokyo"), ZoneId.of("Pacific/Kiritimati")}) {
			var turno = TurnoDaCentral.novo("MSG", Clock.fixed(instante, fuso));
			assertThat(turno.hoje).as(fuso.toString()).isEqualTo(LocalDate.parse(caso.get("hoje").asString()));
			assertThat(turno.hoje.toString().substring(0, 7)).isEqualTo(caso.get("mes").asString());
		}
	}

	// port: test_spec47_edicoes_central.py::test_v1_hoje_congelado_no_turno_mesma_chave_apos_meia_noite
	@Test
	void ca11c_6_o_hoje_fica_congelado_no_turno_mesmo_com_o_relogio_andando() {
		var relogio = new RelogioDeTeste();
		relogio.definir(Instant.parse("2026-11-01T02:59:59Z")); // 23:59:59 de 31/10 em Brasilia
		var turno = TurnoDaCentral.novo("MMN", relogio);
		assertThat(turno.hoje).isEqualTo(LocalDate.of(2026, 10, 31));
		relogio.avancar(Duration.ofSeconds(2)); // 00:00:01 de 01/11
		assertThat(turno.hoje).isEqualTo(LocalDate.of(2026, 10, 31));
		assertThat(TurnoDaCentral.novo("MMN", relogio).hoje).isEqualTo(LocalDate.of(2026, 11, 1));
	}

	@Test
	void ca11c_6_fora_de_turno_cada_turno_calcula_o_proprio_hoje_e_a_base_aleatoria() {
		var relogio = new RelogioDeTeste();
		relogio.definir(Instant.parse("2026-12-01T02:00:00Z"));
		var a = TurnoDaCentral.novo(null, relogio);
		var b = TurnoDaCentral.novo(null, relogio);
		assertThat(a.hoje).isEqualTo(LocalDate.of(2026, 11, 30));
		assertThat(a.base).isNotEqualTo(b.base);
		assertThat(a.deterministico).isFalse();
	}
}
