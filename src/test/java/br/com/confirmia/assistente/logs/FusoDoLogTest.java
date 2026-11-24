package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.TesteDeIntegracao;

/** CA30.1: o carimbo do log sai em America/Sao_Paulo, qualquer que seja o fuso padrão da JVM. */
@ExtendWith(OutputCaptureExtension.class)
class FusoDoLogTest extends TesteDeIntegracao {

	private static final Logger LOG = LoggerFactory.getLogger(FusoDoLogTest.class);
	private static final String MARCA = "spec30-marca-do-fuso-do-log";
	private static final Pattern CARIMBO = Pattern
			.compile("(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}(?:Z|[-+]\\d{2}:\\d{2}))\\s.*" + MARCA);

	@Test
	void ca30_1_carimbo_do_log_em_sao_paulo(CapturedOutput saida) {
		Instant antes = Clock.systemUTC().instant();
		LOG.info(MARCA);
		Instant depois = Clock.systemUTC().instant();

		Matcher m = CARIMBO.matcher(saida.getOut());
		assertThat(m.find()).as("linha com a marca e o carimbo no formato do Spring Boot: %s", saida.getOut()).isTrue();
		OffsetDateTime carimbo = OffsetDateTime.parse(m.group(1));
		Instant escrito = carimbo.toInstant();
		assertThat(carimbo.getOffset()).isEqualTo(ZoneId.of("America/Sao_Paulo").getRules().getOffset(escrito));
		assertThat(carimbo.getOffset().getTotalSeconds()).isEqualTo(-3 * 3600);
		assertThat(escrito).isBetween(antes.minusMillis(1), depois.plus(Duration.ofMillis(1)));
	}
}
