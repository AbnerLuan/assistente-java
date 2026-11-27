package br.com.confirmia.assistente.base.email;

/**
 * Um e-mail pronto para sair. {@code chaveDeIdempotencia} (por exemplo {@code verificacao:<id do código>}) vai no cabeçalho {@code Idempotency-Key}: uma repetição depois
 * de um prazo estourado não manda dois e-mails. O destinatário nunca vai para log.
 */
public record Email(String para, String assunto, String html, String texto, String chaveDeIdempotencia) {

	@Override
	public String toString() {
		return "Email[" + chaveDeIdempotencia + "]";
	}
}
