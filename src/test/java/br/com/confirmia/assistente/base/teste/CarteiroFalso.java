package br.com.confirmia.assistente.base.teste;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.base.email.CarteiroDeEmail;
import br.com.confirmia.assistente.base.email.Email;
import br.com.confirmia.assistente.base.email.FalhaNoEnvio;

/** O carteiro dos testes do cadastro (spec C, C2): guarda cada e-mail na memória do processo, nada sai pela rede. Pode ficar desligado ou falhar de propósito. */
public final class CarteiroFalso implements CarteiroDeEmail {

	private static final Pattern TOKEN_NO_LINK = Pattern.compile("#[tc]=([A-Za-z0-9_-]+)");

	private final List<Email> enviados = new CopyOnWriteArrayList<>();
	private volatile boolean ligado = true;
	private volatile boolean falhando;

	@Override
	public boolean ligado() {
		return ligado;
	}

	@Override
	public void enviar(Email email) {
		if (falhando) {
			throw new FalhaNoEnvio("falha de teste", true);
		}
		enviados.add(email);
	}

	public void zerar() {
		enviados.clear();
		ligado = true;
		falhando = false;
	}

	public void desligar() {
		ligado = false;
	}

	public void falhar() {
		falhando = true;
	}

	public List<Email> enviados() {
		return List.copyOf(enviados);
	}

	public Email ultimo() {
		return enviados.getLast();
	}

	/** O token do link {@code #t=...} do texto do último e-mail. */
	public String tokenDoUltimo() {
		return tokenDe(ultimo());
	}

	public static String tokenDe(Email email) {
		Matcher m = TOKEN_NO_LINK.matcher(email.texto());
		if (!m.find()) {
			throw new IllegalStateException("o e-mail não tem link com token");
		}
		return m.group(1);
	}
}
