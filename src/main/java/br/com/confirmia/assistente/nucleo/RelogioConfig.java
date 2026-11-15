package br.com.confirmia.assistente.nucleo;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Fonte única do tempo (como o relogio.py): hora local do processo. Os testes trocam por um relógio fixo. */
@Configuration
class RelogioConfig {

	@Bean
	Clock relogio() {
		return Clock.systemDefaultZone();
	}
}
