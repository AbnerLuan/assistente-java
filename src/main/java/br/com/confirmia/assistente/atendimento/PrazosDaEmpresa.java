package br.com.confirmia.assistente.atendimento;

import java.time.Duration;

/**
 * Os prazos do transporte da empresa (D17): conexão, leitura do síncrono e do gateway, prazo total da chamada, do {@code /auth} e do
 * {@code /integracao}. Em produção são constantes ({@link #PADRAO}); os testes injetam um {@code @Primary} curto.
 */
public record PrazosDaEmpresa(Duration conexao, Duration leituraSincrono, Duration leituraGateway, Duration total, Duration auth, Duration integracao) {

	public static final PrazosDaEmpresa PADRAO = new PrazosDaEmpresa(Duration.ofSeconds(10), Duration.ofSeconds(300), Duration.ofSeconds(30),
			Duration.ofSeconds(300), Duration.ofSeconds(15), Duration.ofSeconds(30));
}
