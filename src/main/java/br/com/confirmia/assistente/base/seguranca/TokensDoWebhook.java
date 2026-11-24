package br.com.confirmia.assistente.base.seguranca;

/**
 * O token HMAC do webhook de uma instância da Evolution. Quem só precisa do token (a máscara do log do servidor) depende desta
 * interface, não do módulo que o gera ({@code numeros}).
 */
public interface TokensDoWebhook {

	String token(String instancia);
}
