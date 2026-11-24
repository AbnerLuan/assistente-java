package br.com.confirmia.assistente.central;

import java.time.Duration;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.ia.TravaDeRede;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.config.Segredos;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.logs.TokenNoLog;

/**
 * CENTRAL_URL, CENTRAL_TOKEN e CENTRAL_NUMERO (central.py:35-42), lidos crus na subida pelo {@link Segredos} com o {@code strip()}
 * do Python (só espaço vale como vazio) e o {@code rstrip("/")} da URL. Só no PESSOAL: no ATENDIMENTO o bean não existe, como o
 * {@code central = None} do Python. No profile de teste a URL fora do loopback derruba a subida (a mensagem cita a propriedade e
 * nunca o token).
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
@EnableConfigurationProperties(CentralProperties.class)
public class ConfigDaCentral {

	private static final Pattern DIGITOS = Pattern.compile("[0-9]{10,15}");

	private final String url;
	private final String token;
	private final String numero;
	private final Duration timeout;

	ConfigDaCentral(Segredos segredos, Environment ambiente, CentralProperties propriedades) {
		this.url = semBarraNoFim(PythonTexto.strip(vazioSeNulo(segredos.centralUrl())));
		this.token = PythonTexto.strip(vazioSeNulo(segredos.centralToken()));
		this.numero = PythonTexto.strip(vazioSeNulo(segredos.centralNumero()));
		this.timeout = propriedades.timeout();
		TravaDeRede.conferir("assistente.central.url", url, ambiente);
		// O valor do token fica fora de todo log (D9)
		TokenNoLog.definirTokenDaCentral(vazioSeNulo(segredos.centralToken()));
	}

	private static String vazioSeNulo(String valor) {
		return valor == null ? "" : valor;
	}

	private static String semBarraNoFim(String valor) {
		int fim = valor.length();
		while (fim > 0 && valor.charAt(fim - 1) == '/') {
			fim--;
		}
		return valor.substring(0, fim);
	}

	public String url() {
		return url;
	}

	public String token() {
		return token;
	}

	public String numero() {
		return numero;
	}

	public Duration timeout() {
		return timeout;
	}

	public boolean configurada() {
		return !url.isEmpty() && !token.isEmpty();
	}

	/**
	 * O jid único que pode usar a Central (central.py:172-180): {@code meuJid} se o número está vazio; senão o número sem
	 * {@code [\s+()-]} (o {@code \s} do Python), se tiver de 10 a 15 dígitos ASCII; senão null (tudo bloqueado).
	 */
	public static @Nullable String jidDoDono(String centralNumeroJaComStrip, @Nullable String meuJid) {
		if (centralNumeroJaComStrip == null || centralNumeroJaComStrip.isEmpty()) {
			return meuJid;
		}
		var limpo = new StringBuilder();
		centralNumeroJaComStrip.codePoints().forEach(c -> {
			if (!PythonTexto.espaco(c) && c != '+' && c != '(' && c != ')' && c != '-') {
				limpo.appendCodePoint(c);
			}
		});
		return DIGITOS.matcher(limpo).matches() ? limpo + "@s.whatsapp.net" : null;
	}
}
