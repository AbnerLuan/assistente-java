package br.com.confirmia.assistente.agentes;

import java.util.List;

/**
 * Ponte pública (spec 12a) para as falsas da spec 10, que são de pacote: o {@code atendimento/BaseDoAtendimento} usa a
 * AnthropicFalsa só como SENTINELA (todo teste da 12a termina com zero pedidos a ela, CA12.1) e o TranscritorFalso como o
 * transcritor lateral. Tudo no loopback; nenhuma regra nova aqui. Sem JID nem host neste arquivo (a TravaDoCerebroTest varre
 * este pacote).
 */
public final class PonteDasFalsas {

	private PonteDasFalsas() {
	}

	// --- Anthropic: sentinela ---

	public static String anthropicUrl() {
		return AnthropicFalsa.compartilhada().url();
	}

	public static String anthropicChave() {
		return AnthropicFalsa.CHAVE;
	}

	public static void anthropicZerar() {
		AnthropicFalsa.compartilhada().zerar();
	}

	/** Todo pedido que chegou à Anthropic falsa, de qualquer rota (inclusive os fora de POST /v1/messages). */
	public static int anthropicPedidos() {
		var falsa = AnthropicFalsa.compartilhada();
		return falsa.pedidos().size() + falsa.estranhas().size();
	}

	/** Os corpos dos pedidos à Anthropic falsa (para conferir que nenhum segredo entrou). */
	public static List<String> anthropicCorpos() {
		return AnthropicFalsa.compartilhada().pedidos().stream().map(p -> p.texto()).toList();
	}

	// --- transcritor lateral ---

	public static String transcritorUrl() {
		return TranscritorFalso.compartilhado().url();
	}

	public static void transcritorZerar() {
		TranscritorFalso.compartilhado().zerar();
	}

	public static void transcritorDevolver(String texto) {
		TranscritorFalso.compartilhado().devolver(texto);
	}

	public static void transcritorResponder(int status, String corpo) {
		TranscritorFalso.compartilhado().responder(status, corpo);
	}

	public static void transcritorSilencio() {
		TranscritorFalso.compartilhado().silencio();
	}

	public static int transcritorPedidos() {
		return TranscritorFalso.compartilhado().pedidos().size();
	}
}
