package br.com.confirmia.assistente.base.email;

/** Quem entrega o e-mail (spec C, C2, D17). Trocar de provedor é trocar o adaptador; nada mais no código sabe qual é. */
public interface CarteiroDeEmail {

	/** Há provedor configurado? Sem ele ({@link CarteiroDesligado}) o cadastro por e-mail responde {@code 503 email_indisponivel}. */
	boolean ligado();

	/** Entrega o e-mail ou lança {@link FalhaNoEnvio}. */
	void enviar(Email email);
}
