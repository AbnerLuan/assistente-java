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
import ch.qos.logback.core.ConsoleAppender;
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
	private final List<ConsoleAppender<ILoggingEvent>> consoles = new ArrayList<>();

	LogCompleto() {
		var codificador = new PatternLayoutEncoder();
		codificador.setContext(contexto);
		codificador.setPattern("%-5level %logger{30} - %m%n%wEx");
		codificador.start();
		anexo.setContext(contexto);
		anexo.setEncoder(codificador);
		anexo.setOutputStream(saida);
		anexo.start();
		// Com o DEBUG ligado, o fio do cliente HTTP (corpos de ate 5 MB) iria tambem para o console do surefire: dezenas de MB
		// num pipe do Windows que o Maven drena devagar. A thread de log fica bloqueada em FileOutputStream.write por segundos
		// (jstack) e o esperarEnvios de 10 s estoura. Enquanto este captor existe o console fica desligado; ele so guarda em memoria.
		for (var it = raiz.iteratorForAppenders(); it.hasNext();) {
			var a = it.next();
			if (a instanceof ConsoleAppender<?>) {
				@SuppressWarnings("unchecked")
				var console = (ConsoleAppender<ILoggingEvent>) a;
				consoles.add(console);
			}
		}
		consoles.forEach(raiz::detachAppender);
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
		consoles.forEach(raiz::addAppender);
		for (int i = 0; i < ligados.size(); i++) {
			ligados.get(i).setLevel(antes.get(i));
		}
	}
}
