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
	private final java.util.Set<String> destinatariosQueFalham = java.util.concurrent.ConcurrentHashMap.newKeySet();

	@Override
	public boolean ligado() {
		return ligado;
	}

	@Override
	public void enviar(Email email) {
		if (falhando || destinatariosQueFalham.contains(email.para())) {
			throw new FalhaNoEnvio("falha de teste", true);
		}
		enviados.add(email);
	}

	public void zerar() {
		enviados.clear();
		ligado = true;
		falhando = false;
		destinatariosQueFalham.clear();
	}

	/** Só o e-mail para este endereço falha (o provedor recusa um destinatário; os outros saem). */
	public void falharPara(String endereco) {
		destinatariosQueFalham.add(endereco);
	}

	/** Volta a entregar para todos (o que {@link #falharPara} e {@link #falhar} faziam falhar). */
	public void liberar() {
		falhando = false;
		destinatariosQueFalham.clear();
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
