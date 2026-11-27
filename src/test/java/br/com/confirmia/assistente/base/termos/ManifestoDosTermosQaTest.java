package br.com.confirmia.assistente.base.termos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** QA da C1 (CAC.4): manifestos hostis. Qualquer defeito do manifesto derruba a subida com {@link IllegalStateException}, nunca sobe pela metade. */
class ManifestoDosTermosQaTest {

	private static DocumentosVigentes manifesto(String pasta) {
		return new DocumentosVigentes(new ClassPathResource(pasta + "/manifesto.json"));
	}

	@Test
	void cac4_documento_duplicado_derruba_a_subida() {
		assertThatThrownBy(() -> manifesto("termos-qa-duplicado")).isInstanceOf(IllegalStateException.class).hasMessageContaining("duas vezes");
	}

	@Test
	void cac4_documento_sem_titulo_derruba_a_subida() {
		assertThatThrownBy(() -> manifesto("termos-qa-sem-titulo")).isInstanceOf(IllegalStateException.class).hasMessageContaining("titulo");
	}

	@Test
	void cac4_versao_com_barra_ou_ponto_ponto_derruba_a_subida() {
		assertThatThrownBy(() -> manifesto("termos-qa-versao-hostil")).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void cac4_documentos_que_nao_e_lista_ou_json_quebrado_derruba_a_subida() {
		assertThatThrownBy(() -> manifesto("termos-qa-nao-lista")).isInstanceOf(IllegalStateException.class).hasMessageContaining("documentos");
		assertThatThrownBy(() -> manifesto("termos-qa-json-quebrado")).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void cac4_manifesto_vazio_sobe_sem_vigentes_e_arquivo_vazio_tem_o_hash_do_vazio() {
		assertThat(manifesto("termos-qa-vazio").vigentes()).isEmpty();
		assertThat(manifesto("termos-qa-arquivo-vazio").vigente("a").orElseThrow().sha256())
				.isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
	}

	@Test
	void so_resolve_codigo_que_esta_no_manifesto_mesmo_com_arquivo_ao_lado() {
		var termos = manifesto("termos-qa-fora-do-manifesto");
		assertThat(termos.texto("a", "1")).contains("texto de a");
		assertThat(termos.texto("escondido", "1")).isEmpty();
		assertThat(termos.existe("escondido", "1")).isFalse();
		assertThat(termos.sha256("escondido", "1")).isEmpty();
	}

	/**
	 * O pedido do dono: "termos com o hash adulterado no arquivo devem derrubar a subida". O manifesto que declara {@code sha256} e cujo arquivo nao confere nao pode
	 * subir. A spec CAC.4 so exige o arquivo inexistente e o SHA calculado na subida (nada declarado para comparar); este teste fica vermelho se a producao ignora o campo.
	 */
	@Test
	void cac4_manifesto_com_sha256_declarado_que_nao_confere_com_o_arquivo_derruba_a_subida() {
		assertThatThrownBy(() -> manifesto("termos-qa-hash-adulterado")).isInstanceOf(IllegalStateException.class).hasMessageContaining("sha256");
	}

	@Test
	void cac4_manifesto_com_sha256_declarado_que_confere_sobe() throws Exception {
		var esperado = java.util.HexFormat.of()
				.formatHex(java.security.MessageDigest.getInstance("SHA-256").digest("# a1\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		assertThat(manifesto("termos-qa-hash-certo").vigente("a").orElseThrow().sha256()).isEqualTo(esperado);
	}
}
