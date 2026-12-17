package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Spec medicao-do-cadastro, CAM.7 e CAM.8: a config pública só ganha o bloco {@code medicao} com a ferramenta ligada e completa (ligada sem dado válido continua desligada),
 * e o texto vigente da Política descreve a medição, com o hash do manifesto conferindo.
 */
class MedicaoDoCadastroTest {

	private static final String SITE = "0b9c7a52-1f3e-4d6a-8c2b-5e7d9f1a3b40";

	@Test
	void cam7_desligada_por_padrao_nao_ha_bloco() {
		assertThat(new ConfigDaMedicao(false, "", "", false, "").paraATela()).isNull();
		// chave ligada mas sem os dados: continua desligada
		assertThat(new ConfigDaMedicao(true, "", "", true, "").paraATela()).isNull();
	}

	@Test
	void cam7_dados_invalidos_nao_ligam() {
		// http, sem host, com credencial na URL, id do site fora do formato, pixel com letras
		assertThat(new ConfigDaMedicao(true, "http://metricas.exemplo.com/script.js", SITE, false, "").paraATela()).isNull();
		assertThat(new ConfigDaMedicao(true, "https:///script.js", SITE, false, "").paraATela()).isNull();
		assertThat(new ConfigDaMedicao(true, "https://u:s@metricas.exemplo.com/script.js", SITE, false, "").paraATela()).isNull();
		assertThat(new ConfigDaMedicao(true, "https://metricas.exemplo.com/script.js", "nao-e-uuid", false, "").paraATela()).isNull();
		assertThat(new ConfigDaMedicao(false, "", "", true, "abc123").paraATela()).isNull();
		assertThat(new ConfigDaMedicao(true, "https://exemplo.com/a b", SITE, false, "").paraATela()).isNull();
	}

	@Test
	void cam7_cada_ferramenta_liga_sozinha() {
		var umami = new ConfigDaMedicao(true, " https://metricas.exemplo.com/script.js ", SITE, false, "").paraATela();
		assertThat(umami).containsOnlyKeys("umami");
		assertThat(umami.get("umami")).isEqualTo(java.util.Map.of("script_url", "https://metricas.exemplo.com/script.js", "website_id", SITE));
		var pixel = new ConfigDaMedicao(false, "", "", true, "123456789012345").paraATela();
		assertThat(pixel).containsOnlyKeys("meta_pixel");
		assertThat(pixel.get("meta_pixel")).isEqualTo(java.util.Map.of("id", "123456789012345"));
	}

	@Test
	void cam8_a_politica_vigente_descreve_a_medicao_e_o_hash_do_manifesto_confere() throws Exception {
		var texto = new String(new ClassPathResource("termos/privacidade/5.md").getContentAsByteArray(), StandardCharsets.UTF_8);
		assertThat(texto).doesNotContain("[A CONFIRMAR: quais ferramentas").doesNotContain("[A CONFIRMAR: se há aviso de cookies");
		assertThat(texto).contains("Umami").contains("sem cookies").contains("Pixel da Meta").contains("Aceitar");
		var manifesto = new String(new ClassPathResource("termos/manifesto.json").getContentAsByteArray(), StandardCharsets.UTF_8);
		var hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8)));
		assertThat(manifesto).contains("\"codigo\": \"privacidade\"").contains(hash);
		// sem novo aceite: a vigente é a 5 (spec LD, LD5) e não exige aceite de novo
		var bloco = manifesto.substring(manifesto.indexOf("\"codigo\": \"privacidade\""));
		bloco = bloco.substring(0, bloco.indexOf('}'));
		assertThat(bloco).contains("\"versao\": \"5\"").contains("\"exige_novo_aceite\": false");
	}
}
