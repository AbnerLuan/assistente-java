package br.com.confirmia.assistente.base.google;

/**
 * Qualquer falha da conversa com o Google (troca do código, JWKS, {@code id_token} que não vale). A mensagem diz o motivo em palavras, nunca traz token, código, segredo nem o
 * corpo da resposta: quem captura redireciona para {@code /admin/login#erro=google} sem detalhe.
 */
public final class FalhaNoGoogle extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public FalhaNoGoogle(String motivo) {
		super(motivo);
	}

	public FalhaNoGoogle(String motivo, Throwable causa) {
		super(motivo, causa);
	}
}
