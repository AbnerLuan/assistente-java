package br.com.confirmia.assistente.numeros.conexao;

import java.util.Optional;

/**
 * O status gravado em {@code numero.status} e a tradução do {@code state} que a Evolution informa (open, connecting, close).
 * Outro {@code state} não tem status: cada chamador decide o que fazer (não gravar, ou gravar "desconhecido").
 */
public enum StatusDaConexao {

	CONECTADO("conectado"), CONECTANDO("conectando"), DESCONECTADO("desconectado");

	private final String valor;

	StatusDaConexao(String valor) {
		this.valor = valor;
	}

	/** O texto que vai para o banco e para o painel. */
	public String valor() {
		return valor;
	}

	/** O status do {@code state} da Evolution; vazio para qualquer outro texto (ou nulo). */
	public static Optional<StatusDaConexao> daEvolution(String state) {
		if (state == null) {
			return Optional.empty();
		}
		return switch (state) {
			case "open" -> Optional.of(CONECTADO);
			case "connecting" -> Optional.of(CONECTANDO);
			case "close" -> Optional.of(DESCONECTADO);
			default -> Optional.empty();
		};
	}
}
