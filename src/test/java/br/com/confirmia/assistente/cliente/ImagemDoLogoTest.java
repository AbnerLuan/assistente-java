package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

/** O reconhecimento do logo (spec P, P3, D15, CAP.18): tipo pelos bytes mágicos e dimensões pelo cabeçalho do formato, sem decodificar a imagem. Sem Spring, sem rede. */
class ImagemDoLogoTest {

	@Test
	void cap18_reconhece_png_jpeg_e_webp_pelos_bytes_e_le_as_dimensoes() {
		var png = ImagemDoLogo.ler(ImagensDeTeste.png(120, 80)).orElseThrow();
		assertThat(png).isEqualTo(new ImagemDoLogo.Lida("image/png", 120, 80));
		var jpeg = ImagemDoLogo.ler(ImagensDeTeste.jpeg(64, 48)).orElseThrow();
		assertThat(jpeg).isEqualTo(new ImagemDoLogo.Lida("image/jpeg", 64, 48));
		assertThat(ImagemDoLogo.ler(ImagensDeTeste.webpComPerda(300, 200)).orElseThrow()).isEqualTo(new ImagemDoLogo.Lida("image/webp", 300, 200));
		assertThat(ImagemDoLogo.ler(ImagensDeTeste.webpSemPerda(1024, 1)).orElseThrow()).isEqualTo(new ImagemDoLogo.Lida("image/webp", 1024, 1));
		assertThat(ImagemDoLogo.ler(ImagensDeTeste.webpEstendido(1025, 7)).orElseThrow()).isEqualTo(new ImagemDoLogo.Lida("image/webp", 1025, 7));
	}

	@Test
	void cap18_svg_html_gif_texto_e_vazio_nao_sao_imagens_aceitas() {
		for (String texto : new String[]{"<svg xmlns=\"http://www.w3.org/2000/svg\"/>", "<html><script>alert(1)</script></html>",
				"GIF89a\u0001\u0000\u0001\u0000",
				"%PDF-1.4", "", "PK\u0003\u0004"}) {
			assertThat(ImagemDoLogo.ler(texto.getBytes(StandardCharsets.UTF_8))).as(texto).isEmpty();
		}
		assertThat(ImagemDoLogo.ler(new byte[]{(byte) 0x89, 'P', 'N'})).as("PNG cortado na assinatura").isEmpty();
	}

	@Test
	void cap18_cabecalho_truncado_ou_sem_dimensao_nao_vale() {
		var soAssinatura = new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
		assertThat(ImagemDoLogo.dentroDoLimite(ImagemDoLogo.ler(soAssinatura).orElseThrow())).isFalse();
		assertThat(ImagemDoLogo.dentroDoLimite(ImagemDoLogo.ler(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 4, 0, 0}).orElseThrow()))
				.isFalse();
		assertThat(ImagemDoLogo.dentroDoLimite(new ImagemDoLogo.Lida("image/png", 0, 10))).isFalse();
	}

	@Test
	void cap18_o_limite_e_de_1024_por_1024_inclusive() {
		assertThat(ImagemDoLogo.dentroDoLimite(new ImagemDoLogo.Lida("image/png", 1024, 1024))).isTrue();
		assertThat(ImagemDoLogo.dentroDoLimite(new ImagemDoLogo.Lida("image/png", 1, 1))).isTrue();
		assertThat(ImagemDoLogo.dentroDoLimite(new ImagemDoLogo.Lida("image/png", 1025, 10))).isFalse();
		assertThat(ImagemDoLogo.dentroDoLimite(new ImagemDoLogo.Lida("image/png", 10, 1025))).isFalse();
		// o PNG de verdade, uma dimensão acima
		assertThat(ImagemDoLogo.dentroDoLimite(ImagemDoLogo.ler(ImagensDeTeste.png(1025, 2)).orElseThrow())).isFalse();
		assertThat(ImagemDoLogo.dentroDoLimite(ImagemDoLogo.ler(ImagensDeTeste.png(1024, 2)).orElseThrow())).isTrue();
	}

	@Test
	void cap18_dimensao_gigante_no_cabecalho_nao_estoura_o_inteiro() {
		var b = ImagensDeTeste.png(10, 10);
		// largura 0xFFFFFFFF no IHDR
		for (int k = 16; k < 20; k++) {
			b[k] = (byte) 0xFF;
		}
		var lida = ImagemDoLogo.ler(b).orElseThrow();
		assertThat(lida.largura()).isPositive();
		assertThat(ImagemDoLogo.dentroDoLimite(lida)).isFalse();
	}
}
