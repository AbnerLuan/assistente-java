package br.com.confirmia.assistente.base.tempo;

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

	/** Em produção, o System.nanoTime(); os testes trocam por um que anda junto com o relógio de teste. */
	@Bean
	Monotonico monotonico() {
		return System::nanoTime;
	}
}
