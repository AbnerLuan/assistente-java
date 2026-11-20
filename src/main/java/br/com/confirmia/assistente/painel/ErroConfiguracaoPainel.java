package br.com.confirmia.assistente.painel;

/** A configuração do outro painel (PAINEL_MASTER_SECRET e PAINEL_OUTRO_URL) é inválida: a subida falha. Nunca leva o valor. */
public class ErroConfiguracaoPainel extends RuntimeException {

	public ErroConfiguracaoPainel(String mensagem) {
		super(mensagem);
	}
}
