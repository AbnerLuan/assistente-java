package br.com.confirmia.assistente.logs;

import java.util.regex.Pattern;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import org.springframework.boot.logging.logback.ExtendedWhitespaceThrowableProxyConverter;
import org.springframework.boot.logging.logback.WhitespaceThrowableProxyConverter;

import br.com.confirmia.assistente.base.texto.PythonTexto;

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

	// Os links do cadastro (spec C, C2, D16): o token da verificação, da redefinição e do convite vai no fragmento #t=, o código de troca do Google em #c=; e os campos token e codigo dos
	// corpos dessas rotas (verificar, redefinir, trocar) ficam fora do log mesmo com o DEBUG do Spring MVC ligado. A máscara é idempotente
	private static final Pattern LINK_DO_CADASTRO = Pattern.compile("(#[tc]=)(?!\\[token\\])[^\\s\"',;}\\])]+");
	private static final Pattern CAMPO_DO_CADASTRO = Pattern.compile("(\"(?:token|codigo)\"\\s*[:=]\\s*\")[^\"]*(\")");

	// A Central (spec 11a): a query e a chave do desfazer ficam fora do log, mesmo com o DEBUG do cliente HTTP ligado (a linha do pedido)
	private static final Pattern QUERY_DA_CENTRAL = Pattern.compile("(/api/v1/integracao/[^\\s?\"']*)\\?[^\\s\"']*");
	private static final Pattern CHAVE_DA_CENTRAL = Pattern.compile("(/api/v1/integracao/registros/)[^\\s?\"'/]+");
	// As escritas da 11c (spec 11c, D15): o id do item e o corpo do fio do cliente HTTP (valores e textos do dono) ficam fora do log
	private static final Pattern ID_DA_CENTRAL = Pattern.compile("(/api/v1/integracao/(?:lancamentos|pendencias|movimentacoes|compras))/[0-9]+");
	// Corpo no fio: a linha que abre com { ou [ e toda linha de conteúdo que não é cabeçalho, inclusive a continuação que começa com aspas (só a linha vazia fica; os pedaços seguintes de uma resposta maior que o
	// buffer do Apache HC saem em outras linhas, crus). Cabeçalho, linha de status, tamanho de chunk e linha em branco terminam em [\r][\n]"
	private static final Pattern CORPO_NO_FIO = Pattern.compile(
			"(?m)(http-(?:outgoing|incoming)-[0-9]+ (?:>>|<<) \")(?:(?:\\{|\\[(?!\\\\r\\]))|(?!\"[ \\t\\r]*$)(?!\\[\\\\r\\])(?![^\\r\\n]*\\[\\\\n\\]\"[ \\t]*$))[^\\r\\n]*(\")");
	private static final int TAMANHO_MINIMO_DO_TOKEN = 8;
	/** O valor do CENTRAL_TOKEN (spec 11a, D9): como veio do .env e com o strip. Vazio quando não há token de 8+ caracteres. */
	private static volatile String[] tokensDaCentral = new String[0];

	private TokenNoLog() {
	}

	/**
	 * O valor do token da Central passa a sair como {@code ***} em todo log (mensagem, argumentos e pilha com as causas), como o
	 * {@code mascarar_segredos} do Python (registro_logs.py:45-104). Com menos de 8 caracteres depois do strip, vazio ou nulo, não
	 * troca nada e esquece o anterior. A troca é literal, não regex.
	 */
	public static void definirTokenDaCentral(String valor) {
		String limpo = valor == null ? "" : PythonTexto.strip(valor);
		if (PythonTexto.tamanho(limpo) < TAMANHO_MINIMO_DO_TOKEN) {
			tokensDaCentral = new String[0];
		}
		else if (limpo.equals(valor)) {
			tokensDaCentral = new String[]{limpo};
		}
		else {
			// A forma crua (com os espaços e o CR do .env) primeiro: ela contém a com strip
			tokensDaCentral = new String[]{valor, limpo};
		}
	}

	public static String mascarar(String texto) {
		if (texto == null) {
			return null;
		}
		String semLink = CAMPO_DO_CADASTRO.matcher(LINK_DO_CADASTRO.matcher(texto).replaceAll("$1[token]")).replaceAll("$1[token]$2");
		String semPasse = PASSE_NA_URL.matcher(semLink).replaceAll("$1[passe]");
		String comBearer = BEARER.matcher(TOKEN_NA_URL.matcher(semPasse).replaceAll("$1[token]")).replaceAll("$1 [token]");
		String saida = CHAVE_DA_CENTRAL.matcher(QUERY_DA_CENTRAL.matcher(comBearer).replaceAll("$1?[query]")).replaceAll("$1[chave]");
		saida = CORPO_NO_FIO.matcher(ID_DA_CENTRAL.matcher(saida).replaceAll("$1/{id}")).replaceAll("$1[corpo]$2");
		for (String token : tokensDaCentral) {
			saida = saida.replace(token, "***");
		}
		return saida;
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
