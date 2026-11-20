package br.com.confirmia.assistente.agentes;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.OutputStreamAppender;

/**
 * O log como o console o escreve (CA11a.9): um appender de verdade no root, com o padrão do console e as regras de conversão
 * do {@code logback-spring.xml} (o {@code %m} e o {@code %wEx} do TokenNoLog), com o DEBUG ligado em {@code org.apache.hc}
 * (cabeçalhos e fio do cliente HTTP) e em {@code br.com.confirmia}. O {@code LogDeTeste} guarda o registro cru; este guarda
 * o texto que sairia no console, já mascarado: é nele que o valor do token da Central não pode aparecer.
 */
final class LogCompleto implements AutoCloseable {

	private final LoggerContext contexto = (LoggerContext) LoggerFactory.getILoggerFactory();
	private final ByteArrayOutputStream saida = new ByteArrayOutputStream();
	private final OutputStreamAppender<ILoggingEvent> anexo = new OutputStreamAppender<>();
	private final Logger raiz = contexto.getLogger(Logger.ROOT_LOGGER_NAME);
	private final List<Logger> ligados = new ArrayList<>();
	private final List<Level> antes = new ArrayList<>();

	LogCompleto() {
		var codificador = new PatternLayoutEncoder();
		codificador.setContext(contexto);
		codificador.setPattern("%-5level %logger{30} - %m%n%wEx");
		codificador.start();
		anexo.setContext(contexto);
		anexo.setEncoder(codificador);
		anexo.setOutputStream(saida);
		anexo.start();
		raiz.addAppender(anexo);
		for (String nome : List.of("org.apache.hc", "br.com.confirmia")) {
			Logger l = contexto.getLogger(nome);
			ligados.add(l);
			antes.add(l.getLevel());
			l.setLevel(Level.DEBUG);
		}
	}

	String tudo() {
		synchronized (saida) {
			return saida.toString(StandardCharsets.UTF_8);
		}
	}

	@Override
	public void close() {
		raiz.detachAppender(anexo);
		anexo.stop();
		for (int i = 0; i < ligados.size(); i++) {
			ligados.get(i).setLevel(antes.get(i));
		}
	}
}
