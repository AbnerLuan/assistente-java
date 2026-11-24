package br.com.confirmia.assistente.canal;

import java.io.ByteArrayOutputStream;

/**
 * Decodificador de base64 que ignora o que está fora do alfabeto (quebra de linha, espaço, asterisco) e só recusa texto não
 * ASCII e preenchimento incorreto. É o que a mídia da Evolution sempre passou: os bytes vão para o transcritor e o LLM.
 */
final class Base64Tolerante {

	private Base64Tolerante() {
	}

	static byte[] decodificar(String texto) {
		var saida = new ByteArrayOutputStream();
		int quad = 0;
		int pads = 0;
		int esquerda = 0;
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (c > 127) {
				throw new IllegalArgumentException("a string deve ter só ASCII");
			}
			if (c == '=') {
				if (quad >= 2 && quad + ++pads >= 4) {
					quad = 0;
					break;
				}
				continue;
			}
			int v = c >= 'A' && c <= 'Z' ? c - 'A' : c >= 'a' && c <= 'z' ? c - 'a' + 26
					: c >= '0' && c <= '9' ? c - '0' + 52 : c == '+' ? 62 : c == '/' ? 63 : -1;
			if (v < 0) {
				continue;
			}
			pads = 0;
			switch (quad) {
				case 0 -> {
					esquerda = v;
					quad = 1;
				}
				case 1 -> {
					saida.write((esquerda << 2) | (v >> 4));
					esquerda = v & 0xf;
					quad = 2;
				}
				case 2 -> {
					saida.write((esquerda << 4) | (v >> 2));
					esquerda = v & 0x3;
					quad = 3;
				}
				default -> {
					saida.write((esquerda << 6) | v);
					quad = 0;
				}
			}
		}
		if (quad != 0) {
			throw new IllegalArgumentException("preenchimento incorreto do base64");
		}
		return saida.toByteArray();
	}
}
