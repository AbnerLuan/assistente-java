package br.com.confirmia.assistente.base.tempo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** CA30.2: o fuso do log não toca no relógio de negócio, que segue no fuso padrão da JVM. */
class RelogioConfigTest {

	@Test
	void ca30_2_clock_de_producao_no_fuso_padrao_da_jvm() {
		assertThat(new RelogioConfig().relogio(new MockEnvironment()).getZone()).isEqualTo(ZoneId.systemDefault());
	}
}
