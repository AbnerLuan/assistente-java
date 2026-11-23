package br.com.confirmia.assistente.atendimento.assistente;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;

/**
 * O {@code caplog} da spec 17 (CA17.29, D14): captura em DEBUG o pacote {@code br.com.confirmia} E o logger de nome {@code assistente}
 * (o do Python, que a produção pode usar com {@code LoggerFactory.getLogger("assistente")}), com a mensagem já formatada e a pilha.
 * O texto cru do registro, antes de qualquer máscara do console.
 */
final class LogDaAssistente implements AutoCloseable {

	private final List<Logger> loggers = new ArrayList<>();
	private final List<Level> niveisAntes = new ArrayList<>();
	private final ListAppender<ILoggingEvent> anexo = new ListAppender<>();

	LogDaAssistente() {
		anexo.start();
		for (String nome : List.of("br.com.confirmia", "assistente")) {
			Logger l = (Logger) LoggerFactory.getLogger(nome);
			loggers.add(l);
			niveisAntes.add(l.getLevel());
			l.setLevel(Level.DEBUG);
			l.addAppender(anexo);
		}
	}

	List<String> linhas() {
		var lista = new ArrayList<String>();
		for (ILoggingEvent e : new ArrayList<>(anexo.list)) {
			String pilha = e.getThrowableProxy() == null ? "" : "\n" + ThrowableProxyUtil.asString(e.getThrowableProxy());
			String nivel = e.getLevel() == Level.WARN ? "WARNING" : e.getLevel().toString();
			lista.add(nivel + " " + e.getFormattedMessage() + pilha);
		}
		return lista;
	}

	String tudo() {
		return String.join("\n", linhas());
	}

	boolean tem(String nivel, String trecho) {
		return linhas().stream().anyMatch(l -> l.startsWith(nivel + " ") && l.contains(trecho));
	}

	@Override
	public void close() {
		for (int i = 0; i < loggers.size(); i++) {
			loggers.get(i).detachAppender(anexo);
			loggers.get(i).setLevel(niveisAntes.get(i));
		}
		anexo.stop();
	}
}
