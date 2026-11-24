package br.com.confirmia.assistente.base.seguranca;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Achado do revisor: segredo vazio ou curto deixaria forjar um token de dono. Como o MINIMO_JWT_SECRET do Python. */
class SegredoDoTokenTest {

	@ParameterizedTest
	@ValueSource(strings = {"", "curto", "1234567890123456789012345678901"})
	void ca01_1_segredo_vazio_ou_curto_nao_sobe_e_nao_mostra_o_valor(String segredo) {
		assertThatThrownBy(() -> new ServicoDeToken(segredo, null, Clock.systemUTC()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("JWT_SECRET")
				.satisfies(e -> {
					if (!segredo.isEmpty()) {
						assertThat(e.getMessage()).doesNotContain(segredo);
					}
				});
	}

	@ParameterizedTest
	@ValueSource(strings = {"12345678901234567890123456789012", "🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀"})
	void ca01_1_segredo_com_32_caracteres_sobe(String segredo) {
		new ServicoDeToken(segredo, null, Clock.systemUTC());
	}
}
