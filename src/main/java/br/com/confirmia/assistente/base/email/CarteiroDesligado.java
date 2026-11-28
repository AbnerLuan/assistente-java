package br.com.confirmia.assistente.base.email;

/** Sem {@code EMAIL_API_KEY}: nenhum e-mail sai. Tudo o que depende dele responde {@code 503 email_indisponivel}; a ativação pela equipe segue com a senha temporária. */
public final class CarteiroDesligado implements CarteiroDeEmail {

	@Override
	public boolean ligado() {
		return false;
	}

	@Override
	public void enviar(Email email) {
		throw new FalhaNoEnvio("O envio de e-mail está desligado (sem EMAIL_API_KEY)", true);
	}
}
