package br.com.confirmia.assistente.base.equipe.cobranca;

/**
 * O que a cobrança pede ao Asaas depois de uma mudança, sem conhecer o cliente HTTP (spec A, A2): existe só com {@code assistente.cobranca.asaas.ativo} ligado. Tudo é "tenta e, se
 * falhar, deixa a marca para a régua repetir"; nada aqui lança para quem chamou.
 */
public interface DoAsaas {

	/** Cancela no Asaas a assinatura já cancelada aqui (D6); a marca {@code cancelamento_no_asaas_pendente} sai se deu certo. */
	void cancelarPendente(long assinaturaId);

	/** Confere o valor da cobrança pendente e o da assinatura contra o cálculo e corrige o que diverge (D15b). */
	void conferirValor(long assinaturaId);
}
