package br.com.confirmia.assistente.atendimento;

import java.time.Duration;

/**
 * Os prazos do transporte da empresa (D17): conexão, leitura do síncrono e do gateway, prazo total da chamada, do {@code /auth} e do
 * {@code /integracao}, e o prazo do teste de integração do painel (13b, {@code PRAZO_TESTE_S}). Em produção são constantes
 * ({@link #PADRAO}); os testes injetam um {@code @Primary} curto.
 */
public record PrazosDaEmpresa(Duration conexao, Duration leituraSincrono, Duration leituraGateway, Duration total, Duration auth,
		Duration integracao, Duration teste) {

	public static final PrazosDaEmpresa PADRAO = new PrazosDaEmpresa(Duration.ofSeconds(10), Duration.ofSeconds(300), Duration.ofSeconds(30),
			Duration.ofSeconds(300), Duration.ofSeconds(15), Duration.ofSeconds(30), Duration.ofSeconds(30));

	/** Os seis prazos da 13a; o do teste do painel fica nos 30 s de produção. */
	public PrazosDaEmpresa(Duration conexao, Duration leituraSincrono, Duration leituraGateway, Duration total, Duration auth,
			Duration integracao) {
		this(conexao, leituraSincrono, leituraGateway, total, auth, integracao, Duration.ofSeconds(30));
	}

	/** Os mesmos prazos com outro prazo de teste. */
	public PrazosDaEmpresa comTeste(Duration novo) {
		return new PrazosDaEmpresa(conexao, leituraSincrono, leituraGateway, total, auth, integracao, novo);
	}
}
