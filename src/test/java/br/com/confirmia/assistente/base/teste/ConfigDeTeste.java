package br.com.confirmia.assistente.base.teste;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import br.com.confirmia.assistente.base.tempo.Monotonico;

@TestConfiguration
class ConfigDeTeste {

	@Bean
	@Primary
	RelogioDeTeste relogioDeTeste() {
		return new RelogioDeTeste();
	}

	/** D5 da spec 07: o monotonico dos testes e o do RelogioDeTeste (anda junto com o avancar). */
	@Bean
	@Primary
	Monotonico monotonicoDeTeste(RelogioDeTeste relogio) {
		return relogio.monotonico();
	}
}
