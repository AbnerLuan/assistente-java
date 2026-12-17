package br.com.confirmia.assistente.base.equipe.leads;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * O link {@code wa.me} que a tela da equipe abre para falar com o lead (spec LD, LD3): o número e a mensagem sugerida, já codificada. Quem envia é a pessoa da equipe, no WhatsApp dela;
 * o sistema só monta o link.
 */
public final class ConversaComOLead {

	private ConversaComOLead() {
	}

	/** A mensagem sugerida: o nome do lead e o de quem da equipe vai chamar. */
	public static String mensagem(String nomeDoLead, String quemChama) {
		return "Oi, " + nomeDoLead + "! Aqui é " + quemChama
				+ ", da Deu Retorno. Vi que você deixou seu contato no site. Posso te contar em 2 minutos como funciona?";
	}

	public static String link(String whatsapp, String nomeDoLead, String quemChama) {
		String texto = URLEncoder.encode(mensagem(nomeDoLead, quemChama), StandardCharsets.UTF_8).replace("+", "%20");
		return "https://wa.me/" + whatsapp + "?text=" + texto;
	}
}
