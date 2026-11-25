package br.com.confirmia.assistente.base.tempo;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import br.com.confirmia.assistente.base.banco.FusoDaInstalacao;

/**
 * Fonte única do tempo (como o relogio.py): hora no fuso da instalação ({@code assistente.fuso}, padrão o fuso da JVM). O fuso da sessão do
 * banco sai da mesma chave. Os testes trocam por um relógio fixo.
 */
@Configuration
class RelogioConfig {

	@Bean
	Clock relogio(Environment ambiente) {
		return Clock.system(FusoDaInstalacao.de(ambiente));
	}

	/** Em produção, o System.nanoTime(); os testes trocam por um que anda junto com o relógio de teste. */
	@Bean
	Monotonico monotonico() {
		return System::nanoTime;
	}
}
