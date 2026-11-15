package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.ZoneId;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.nucleo.ErroHttp;

/** Porta o test_instante_unitario do Python (o instante() de rotas.py), com a zona local fixa. */
class InstantesTest {

	private static final ZoneId ZONA = ZoneId.of("America/Sao_Paulo");

	private static String c(String valor, String campo, boolean fim) {
		return Instantes.converter(valor, campo, fim, ZONA);
	}

	@Test
	void ca01_3_instante_unitario() {
		assertThat(c(null, "desde", false)).isNull();
		assertThat(c("2026-10-10", "desde", false)).isEqualTo("2026-10-10T00:00:00.000");
		assertThat(c("2026-10-10", "ate", true)).isEqualTo("2026-10-11T00:00:00.000");
		assertThat(c("2026-10-10T08:30:15", "ate", true)).isEqualTo("2026-10-10T08:30:15.000");
		assertThat(c("  2026-10-10T08:30:15.123456 ", "desde", false)).isEqualTo("2026-10-10T08:30:15.123");
		assertThat(c("2026-10-10 08:30", "desde", false)).isEqualTo("2026-10-10T08:30:00.000");
		assertThat(c("20261010T083015", "desde", false)).isEqualTo("2026-10-10T08:30:15.000");
		assertThat(c("2026-10-10T08:30:15.1", "desde", false)).isEqualTo("2026-10-10T08:30:15.100");
		// truncado, nunca arredondado, como o isoformat(timespec="milliseconds")
		assertThat(c("2026-10-10T08:30:15.9999999", "desde", false)).isEqualTo("2026-10-10T08:30:15.999");
	}

	@Test
	void ca01_3_instante_com_fuso_converte_para_a_zona_local() {
		assertThat(c("2026-10-10T13:00:00Z", "desde", false)).isEqualTo("2026-10-10T10:00:00.000");
		assertThat(c("2026-10-10T13:00:00+00:00", "desde", false)).isEqualTo("2026-10-10T10:00:00.000");
		assertThat(c("2026-10-10T10:00:00-03:00", "desde", false)).isEqualTo("2026-10-10T10:00:00.000");
		assertThat(c("2026-10-10T10:00:00-0300", "desde", false)).isEqualTo("2026-10-10T10:00:00.000");
	}

	@Test
	void ca01_3_instante_invalido_ou_extremo_e_422_sem_eco() {
		for (String ruim : new String[] { "9999-12-31", "0001-01-01T00:00:00+14:00", "x", "", "2026-02-30", "2026-10-10T24:00",
				"2026-10-10T10:60", "2026-10-10T10:00:60", "2026-1-1", "10/10/2026", "2026-10-10T10:00:00+25:00" }) {
			boolean fim = ruim.equals("9999-12-31");
			assertThatThrownBy(() -> c(ruim, "ate", fim)).isInstanceOfSatisfying(ErroHttp.class, e -> {
				assertThat(e.status()).isEqualTo(422);
				assertThat(e.getMessage()).isEqualTo("ate deve ser uma data ou data e hora ISO");
			});
		}
	}
}
