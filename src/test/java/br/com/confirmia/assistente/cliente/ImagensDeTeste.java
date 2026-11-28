package br.com.confirmia.assistente.cliente;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import javax.imageio.ImageIO;

/** Imagens sintéticas para os testes do logo (spec P, P3, D15): PNG e JPEG de verdade (ImageIO) e cabeçalhos mínimos de WebP, sem arquivo nem dado real. */
final class ImagensDeTeste {

	private ImagensDeTeste() {
	}

	static byte[] png(int largura, int altura) {
		return codificar("png", largura, altura);
	}

	static byte[] jpeg(int largura, int altura) {
		return codificar("jpg", largura, altura);
	}

	private static byte[] codificar(String formato, int largura, int altura) {
		try {
			var imagem = new BufferedImage(largura, altura, BufferedImage.TYPE_INT_RGB);
			var saida = new ByteArrayOutputStream();
			ImageIO.write(imagem, formato, saida);
			return saida.toByteArray();
		}
		catch (java.io.IOException falha) {
			throw new IllegalStateException(falha);
		}
	}

	/** WebP com a peça VP8 (com perda): só o cabeçalho de quadro (largura e altura em 14 bits), o bastante para o servidor ler as dimensões. */
	static byte[] webpComPerda(int largura, int altura) {
		var b = cabecalhoWebp("VP8 ", 10);
		int d = 20;
		b[d + 3] = (byte) 0x9D;
		b[d + 4] = 0x01;
		b[d + 5] = 0x2A;
		b[d + 6] = (byte) (largura & 0xFF);
		b[d + 7] = (byte) ((largura >> 8) & 0x3F);
		b[d + 8] = (byte) (altura & 0xFF);
		b[d + 9] = (byte) ((altura >> 8) & 0x3F);
		return b;
	}

	/** WebP sem perda (VP8L): 14 bits de largura-1 e 14 de altura-1 depois da assinatura 0x2F. */
	static byte[] webpSemPerda(int largura, int altura) {
		var b = cabecalhoWebp("VP8L", 10);
		int d = 20;
		b[d] = 0x2F;
		int bits = (largura - 1) | ((altura - 1) << 14);
		for (int k = 0; k < 4; k++) {
			b[d + 1 + k] = (byte) ((bits >> (8 * k)) & 0xFF);
		}
		return b;
	}

	/** WebP estendido (VP8X): largura-1 e altura-1 em 24 bits cada. */
	static byte[] webpEstendido(int largura, int altura) {
		var b = cabecalhoWebp("VP8X", 10);
		int d = 20;
		for (int k = 0; k < 3; k++) {
			b[d + 4 + k] = (byte) (((largura - 1) >> (8 * k)) & 0xFF);
			b[d + 7 + k] = (byte) (((altura - 1) >> (8 * k)) & 0xFF);
		}
		return b;
	}

	private static byte[] cabecalhoWebp(String peca, int tamanhoDaPeca) {
		var b = new byte[20 + Math.max(tamanhoDaPeca, 10)];
		System.arraycopy("RIFF".getBytes(StandardCharsets.US_ASCII), 0, b, 0, 4);
		int riff = b.length - 8;
		for (int k = 0; k < 4; k++) {
			b[4 + k] = (byte) ((riff >> (8 * k)) & 0xFF);
		}
		System.arraycopy("WEBP".getBytes(StandardCharsets.US_ASCII), 0, b, 8, 4);
		System.arraycopy(peca.getBytes(StandardCharsets.US_ASCII), 0, b, 12, 4);
		for (int k = 0; k < 4; k++) {
			b[16 + k] = (byte) ((tamanhoDaPeca >> (8 * k)) & 0xFF);
		}
		return b;
	}

	/** O mesmo arquivo com lixo no fim até ter exatamente {@code tamanho} bytes (a imagem continua começando como PNG ou JPEG: o teto é só de tamanho). */
	static byte[] ateOTamanho(byte[] imagem, int tamanho) {
		return Arrays.copyOf(imagem, tamanho);
	}

	static String base64(byte[] bytes) {
		return Base64.getEncoder().encodeToString(bytes);
	}

	static String base64(String texto) {
		return base64(texto.getBytes(StandardCharsets.UTF_8));
	}
}
