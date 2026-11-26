package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.TestPropertySource;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * Spec 18b, D7 (CA18.10): com {@code assistente.expurgo.tarefas-de-fundo=true} o expurgo roda uma vez na subida e de novo 24 h depois
 * (pelo {@code MonotonicoDeTeste}). O appender e um bean (ligado depois de o logging subir e antes do start do expurgo), para ver a rodada da subida (que, com o banco ainda
 * sem schema, pode terminar no ERROR "Falha no expurgo diario": o que conta e que rodou).
 */
@Timeout(120)
@TestPropertySource(properties = "assistente.expurgo.tarefas-de-fundo=true")
class ExpurgoDiarioAgendadoTest extends TesteBase {

	private static volatile ListAppender<ILoggingEvent> EVENTOS;

	/**
	 * O appender nasce como bean: o Boot reinicia o Logback ao subir o primeiro contexto da JVM e apagaria um appender ligado antes
	 * (inicializador estatico). O bean existe depois de o logging estar de pe e antes do start() do SmartLifecycle do expurgo, entao
	 * ainda ve a rodada da subida.
	 */
	@TestConfiguration
	static class AppenderDoExpurgo {

		@Bean
		ListAppender<ILoggingEvent> eventosDoExpurgo() {
			var a = new ListAppender<ILoggingEvent>();
			a.start();
			var raiz = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
			raiz.setLevel(Level.INFO);
			raiz.addAppender(a);
			EVENTOS = a;
			return a;
		}
	}

	private static long rodadas() {
		List<ILoggingEvent> copia = List.copyOf(EVENTOS.list);
		return copia.stream().map(ILoggingEvent::getFormattedMessage)
				.filter(m -> m.startsWith("Expurgo: ") && m.contains("evento(s) do webhook") || m.startsWith("Falha no expurgo diário")).count();
	}

	private static void esperarRodadas(long minimo) throws InterruptedException {
		long limite = System.nanoTime() + Duration.ofSeconds(20).toNanos();
		while (System.nanoTime() < limite && rodadas() < minimo) {
			Thread.sleep(20);
		}
		assertThat(rodadas()).isGreaterThanOrEqualTo(minimo);
	}

	@Test
	void ca18_10_roda_uma_vez_na_subida_e_de_novo_24_horas_depois() throws Exception {
		esperarRodadas(1);
		long naSubida = rodadas();
		relogio.avancar(Duration.ofHours(23));
		Thread.sleep(600);
		assertThat(rodadas()).as("antes das 24 h nao roda de novo").isEqualTo(naSubida);
		relogio.avancar(Duration.ofHours(1).plusSeconds(1));
		esperarRodadas(naSubida + 1);
		assertThat(EVENTOS.list.stream().map(ILoggingEvent::getFormattedMessage))
				.contains("Expurgo: 0 evento(s) do webhook e 0 envio(s) antigos apagados (cliente 1)");
	}
}
