package br.com.confirmia.assistente.nucleo;

import java.util.regex.Pattern;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter;
import org.springframework.boot.logging.logback.WhitespaceThrowableProxyConverter;

/**
 * Token do webhook fora do log (spec 03, D6; main.py:35-57). Qualquer texto com
 * {@code /webhook/evolution/<instancia>/<token>} sai com {@code [token]}, e {@code Bearer <valor>} vira
 * {@code Bearer [token]}. Vale para todo log da aplicação, inclusive a mensagem da exceção e a da causa (mais rígido
 * que o Python): os conversores abaixo entram no {@code logback-spring.xml} no lugar do {@code %m} e do {@code %wEx}.
 */
public final class TokenNoLog {

	private static final Pattern TOKEN_NA_URL = Pattern.compile("(/webhook/evolution/[^/?#\\s]+/)[^/?#\\s]+");
	// O callback do gateway leva o token de retorno no Authorization: segunda camada. O lookbehind faz o papel do
	// word boundary do Python (nem [A-Za-z0-9_] antes de "Bearer")
	private static final Pattern BEARER = Pattern.compile("(?i)(?<![A-Za-z0-9_])(bearer)\\s+[^\\s,;\"']+");

	// O passe do outro painel vai no fragmento da URL do emitir (spec 09, D12): o DEBUG do Spring MVC logaria o corpo da resposta.
	// O lookahead deixa a máscara idempotente
	private static final Pattern PASSE_NA_URL = Pattern.compile("(#passe=)(?!\\[passe\\])[^\\s\"',;}\\])]+");

	private TokenNoLog() {
	}

	public static String mascarar(String texto) {
		if (texto == null) {
			return null;
		}
		String semPasse = PASSE_NA_URL.matcher(texto).replaceAll("$1[passe]");
		return BEARER.matcher(TOKEN_NA_URL.matcher(semPasse).replaceAll("$1[token]")).replaceAll("$1 [token]");
	}

	/** %m, %msg e %message. */
	public static class Mensagem extends MessageConverter {

		@Override
		public String convert(ILoggingEvent evento) {
			return mascarar(super.convert(evento));
		}
	}

	/** %wex. */
	public static class Excecao extends WhitespaceThrowableProxyConverter {

		@Override
		protected String throwableProxyToString(IThrowableProxy proxy) {
			return mascarar(super.throwableProxyToString(proxy));
		}
	}

	/** %wEx (o padrão do Spring Boot). */
	public static class ExcecaoEstendida extends ExtendedWhitespaceThrowableProxyConverter {

		@Override
		protected String throwableProxyToString(IThrowableProxy proxy) {
			return mascarar(super.throwableProxyToString(proxy));
		}
	}
}
