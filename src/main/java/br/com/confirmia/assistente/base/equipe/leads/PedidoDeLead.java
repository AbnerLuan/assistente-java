package br.com.confirmia.assistente.base.equipe.leads;

import java.util.Map;

import org.jspecify.annotations.Nullable;

/** O que o formulário do site (ou o cadastro à mão da equipe) manda, já validado na borda: o WhatsApp normalizado e a campanha só com as chaves permitidas. */
public record PedidoDeLead(String nome, String whatsapp, String nicho, @Nullable String volume, String pagina, Map<String, String> campanha,
		String politicaVersao) {

	public static final java.util.List<String> NICHOS = java.util.List.of("estetica", "marcenaria", "imobiliaria", "outro");
	public static final java.util.List<String> VOLUMES = java.util.List.of("ate_20", "20_50", "mais_50");
	public static final String PAGINA_MANUAL = "manual";

	/** O nome do tipo de negócio como a equipe o lê (a tela e o e-mail). */
	public static String rotuloDoNicho(String nicho) {
		return switch (nicho) {
			case "estetica" -> "Estética/clínica";
			case "marcenaria" -> "Marcenaria/planejados";
			case "imobiliaria" -> "Imobiliária";
			default -> "Outro";
		};
	}

	/** A faixa de mensagens por dia como a equipe a lê. */
	public static String rotuloDoVolume(@Nullable String volume) {
		return switch (volume == null ? "" : volume) {
			case "ate_20" -> "até 20";
			case "20_50" -> "20 a 50";
			case "mais_50" -> "mais de 50";
			default -> "não informado";
		};
	}

	@Override
	public String toString() {
		return "PedidoDeLead[]";
	}
}
