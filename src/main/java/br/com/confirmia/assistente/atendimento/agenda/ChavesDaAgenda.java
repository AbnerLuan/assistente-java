package br.com.confirmia.assistente.atendimento.agenda;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/** A chave de envio de um efeito: um UUID v4 (o formato que o envio pelo painel exige) derivado de {@code (evento, tipo)}, igual a cada tentativa. */
final class ChavesDaAgenda {

	private ChavesDaAgenda() {
	}

	static String deEvento(long eventoId, String tipo) {
		try {
			byte[] h = MessageDigest.getInstance("SHA-256").digest(("agenda:" + eventoId + ":" + tipo).getBytes(StandardCharsets.UTF_8));
			h[6] = (byte) ((h[6] & 0x0f) | 0x40);
			h[8] = (byte) ((h[8] & 0x3f) | 0x80);
			long alto = 0;
			long baixo = 0;
			for (int i = 0; i < 8; i++) {
				alto = (alto << 8) | (h[i] & 0xff);
				baixo = (baixo << 8) | (h[8 + i] & 0xff);
			}
			return new UUID(alto, baixo).toString();
		}
		catch (NoSuchAlgorithmException impossivel) {
			throw new IllegalStateException(impossivel);
		}
	}
}
