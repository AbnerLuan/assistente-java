package br.com.confirmia.assistente.cliente;

import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * O que o servidor aceita como logo (spec P, D15): PNG, JPEG ou WebP, reconhecidos pelos bytes (nunca pelo nome nem pelo tipo que o cliente declarou), até 1024 por 1024. Sem SVG
 * (carrega script), sem GIF. As dimensões saem do cabeçalho do próprio formato, sem decodificar a imagem (nenhum decodificador de imagem roda sobre dado do cliente).
 */
final class ImagemDoLogo {

	static final int LADO_MAXIMO = 1024;

	/** O tipo reconhecido e as dimensões lidas do cabeçalho. */
	record Lida(String tipo, int largura, int altura) {
	}

	private ImagemDoLogo() {
	}

	/** O tipo pelos bytes mágicos, ou vazio (HTML, SVG, GIF e o resto). */
	static Optional<String> tipo(byte[] b) {
		if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G' && b[4] == '\r' && b[5] == '\n' && b[6] == 0x1A
				&& b[7] == '\n') {
			return Optional.of("image/png");
		}
		if (b.length >= 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
			return Optional.of("image/jpeg");
		}
		if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
			return Optional.of("image/webp");
		}
		return Optional.empty();
	}

	/** O tipo e as dimensões; vazio quando o tipo não é aceito. Cabeçalho truncado ou sem dimensão: {@code largura} e {@code altura} 0 (a imagem não vale). */
	static Optional<Lida> ler(byte[] b) {
		return tipo(b).map(tipo -> {
			int[] lado = switch (tipo) {
				case "image/png" -> png(b);
				case "image/jpeg" -> jpeg(b);
				default -> webp(b);
			};
			return new Lida(tipo, lado[0], lado[1]);
		});
	}

	static boolean dentroDoLimite(Lida lida) {
		return lida.largura() >= 1 && lida.altura() >= 1 && lida.largura() <= LADO_MAXIMO && lida.altura() <= LADO_MAXIMO;
	}

	private static final int[] SEM_LADO = {0, 0};

	/** PNG: a primeira peça tem de ser a IHDR (8 bytes de assinatura, 4 de tamanho, "IHDR", largura e altura de 4 bytes). */
	private static int[] png(byte[] b) {
		if (b.length < 24 || b[12] != 'I' || b[13] != 'H' || b[14] != 'D' || b[15] != 'R' || inteiro(b, 8, 4) != 13) {
			return SEM_LADO;
		}
		return lado(inteiro(b, 16, 4), inteiro(b, 20, 4));
	}

	/** JPEG: percorre as marcas até a primeira SOFn (quadro), que traz altura e largura. */
	private static int[] jpeg(byte[] b) {
		int i = 2;
		while (i + 4 <= b.length) {
			if ((b[i] & 0xFF) != 0xFF) {
				return SEM_LADO;
			}
			int marca = b[i + 1] & 0xFF;
			if (marca == 0xFF) {
				i++;
				continue;
			}
			if (marca == 0xD8 || marca == 0x01 || (marca >= 0xD0 && marca <= 0xD7)) {
				i += 2;
				continue;
			}
			if (marca == 0xD9 || marca == 0xDA) {
				return SEM_LADO;
			}
			int tamanho = inteiro(b, i + 2, 2);
			boolean quadro = marca >= 0xC0 && marca <= 0xCF && marca != 0xC4 && marca != 0xC8 && marca != 0xCC;
			if (quadro) {
				return i + 9 <= b.length ? lado(inteiro(b, i + 7, 2), inteiro(b, i + 5, 2)) : SEM_LADO;
			}
			if (tamanho < 2) {
				return SEM_LADO;
			}
			i += 2 + tamanho;
		}
		return SEM_LADO;
	}

	/** WebP: a primeira peça depois de "WEBP" é VP8 (com perda), VP8L (sem perda) ou VP8X (estendida). */
	private static int[] webp(byte[] b) {
		if (b.length < 30) {
			return SEM_LADO;
		}
		String peca = new String(b, 12, 4, java.nio.charset.StandardCharsets.US_ASCII);
		int dados = 20;
		return switch (peca) {
			case "VP8 " -> b[dados + 3] == (byte) 0x9D && b[dados + 4] == 0x01 && b[dados + 5] == 0x2A
					? lado(pequeno(b, dados + 6, 2) & 0x3FFF, pequeno(b, dados + 8, 2) & 0x3FFF) : SEM_LADO;
			case "VP8L" -> b[dados] == 0x2F ? lado(1 + (pequeno(b, dados + 1, 4) & 0x3FFF), 1 + ((pequeno(b, dados + 1, 4) >> 14) & 0x3FFF)) : SEM_LADO;
			case "VP8X" -> lado(1 + pequeno(b, dados + 4, 3), 1 + pequeno(b, dados + 7, 3));
			default -> SEM_LADO;
		};
	}

	private static int[] lado(int largura, int altura) {
		return new int[]{largura, altura};
	}

	/** Inteiro sem sinal, big-endian; valores acima de {@link Integer#MAX_VALUE} viram o maior int (nunca passam do limite). */
	private static int inteiro(byte[] b, int de, int bytes) {
		long v = 0;
		for (int k = 0; k < bytes; k++) {
			v = (v << 8) | (b[de + k] & 0xFF);
		}
		return v > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) v;
	}

	private static int pequeno(byte[] b, int de, int bytes) {
		int v = 0;
		for (int k = bytes - 1; k >= 0; k--) {
			v = (v << 8) | (b[de + k] & 0xFF);
		}
		return v;
	}

	@Nullable
	static String extensao(String tipo) {
		return switch (tipo) {
			case "image/png" -> "png";
			case "image/jpeg" -> "jpg";
			case "image/webp" -> "webp";
			default -> null;
		};
	}
}
