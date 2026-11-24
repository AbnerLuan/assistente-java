package br.com.confirmia.assistente.central;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/** CA26.4: {@code assistente.central.timeout} tem padrão de 10 s e o valor configurado vale. */
class CentralPropertiesTest {

	private static CentralProperties ligar(Map<String, String> propriedades) {
		return new Binder(new MapConfigurationPropertySource(propriedades)).bindOrCreate("assistente.central", CentralProperties.class);
	}

	@Test
	void ca26_4_sem_propriedade_o_timeout_padrao_e_10_segundos() {
		assertThat(ligar(Map.of()).timeout()).isEqualTo(Duration.ofSeconds(10));
	}

	@Test
	void ca26_4_o_timeout_configurado_vale() {
		assertThat(ligar(Map.of("assistente.central.timeout", "3s")).timeout()).isEqualTo(Duration.ofSeconds(3));
		assertThat(ligar(Map.of("assistente.central.timeout", "250ms")).timeout()).isEqualTo(Duration.ofMillis(250));
		assertThat(ligar(Map.of("assistente.central.timeout", "PT45S")).timeout()).isEqualTo(Duration.ofSeconds(45));
	}
}
