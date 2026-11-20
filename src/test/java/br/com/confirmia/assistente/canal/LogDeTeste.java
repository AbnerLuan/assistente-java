package br.com.confirmia.assistente.canal;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;

/**
 * Captura o log do pacote br.com.confirmia em DEBUG (o root fica em INFO e o console não mostra DEBUG), com a mensagem já
 * formatada e a pilha. Como o caplog do Python: o texto cru do registro, antes de qualquer máscara do console.
 */
public final class LogDeTeste implements AutoCloseable {

	private final Logger logger = (Logger) LoggerFactory.getLogger("br.com.confirmia");
	private final ListAppender<ILoggingEvent> anexo = new ListAppender<>();
	private final Level nivelAntes;

	public LogDeTeste() {
		nivelAntes = logger.getLevel();
		logger.setLevel(Level.DEBUG);
		anexo.start();
		logger.addAppender(anexo);
	}

	/** Cada registro como "NIVEL mensagem", mais a pilha quando houver. */
	public List<String> linhas() {
		var lista = new ArrayList<String>();
		for (ILoggingEvent e : new ArrayList<>(anexo.list)) {
			String pilha = e.getThrowableProxy() == null ? "" : "\n" + ThrowableProxyUtil.asString(e.getThrowableProxy());
			// O nível do Python (caplog, levelname) é WARNING; o do logback é WARN
			String nivel = e.getLevel() == Level.WARN ? "WARNING" : e.getLevel().toString();
			lista.add(nivel + " " + e.getFormattedMessage() + pilha);
		}
		return lista;
	}

	public String tudo() {
		return String.join("\n", linhas());
	}

	/** Há um registro do nível dado cuja mensagem contém o trecho? */
	public boolean tem(String nivel, String trecho) {
		return linhas().stream().anyMatch(l -> l.startsWith(nivel + " ") && l.contains(trecho));
	}

	public long quantos(String nivel, String trecho) {
		return linhas().stream().filter(l -> l.startsWith(nivel + " ") && l.contains(trecho)).count();
	}

	@Override
	public void close() {
		logger.detachAppender(anexo);
		logger.setLevel(nivelAntes);
		anexo.stop();
	}
}
