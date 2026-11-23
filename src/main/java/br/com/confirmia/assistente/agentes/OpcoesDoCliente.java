package br.com.confirmia.assistente.agentes;

import java.time.Duration;

/**
 * A política de um chamador do {@link ClienteAnthropic} (spec 17, D3): quantas retentativas, o prazo de conexão e o de cada
 * leitura. O cérebro do PESSOAL fica com {@link #DO_CEREBRO} (como antes); a assistente técnica do ATENDIMENTO, com
 * {@link #DA_ASSISTENTE} (o {@code max_retries=1} e o {@code Timeout(90, connect=10)} dela).
 */
public record OpcoesDoCliente(int maxRetentativas, Duration conexao, Duration leitura) {

	public static final OpcoesDoCliente DA_ASSISTENTE = new OpcoesDoCliente(1, Duration.ofSeconds(10), Duration.ofSeconds(90));
	public static final OpcoesDoCliente DO_CEREBRO = new OpcoesDoCliente(2, Duration.ofSeconds(120), Duration.ofSeconds(120));
}
