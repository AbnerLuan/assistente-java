package br.com.confirmia.assistente.base.termos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Spec C, C1, D8, CAC.4: o manifesto dos termos. O hash de cada texto é o SHA-256 do arquivo, calculado na subida; um manifesto que cita arquivo que não existe
 * derruba a subida com a mensagem do que falta; versão antiga continua legível; código e versão fora do padrão nunca chegam ao sistema de arquivos.
 */
class ManifestoDosTermosTest {

	private static DocumentosVigentes manifesto(String pasta) {
		return new DocumentosVigentes(new ClassPathResource(pasta + "/manifesto.json"));
	}

	private static String sha256(String texto) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	void cac4_lista_as_versoes_vigentes_com_o_hash_do_arquivo() throws Exception {
		var termos = manifesto("termos-de-teste");
		assertThat(termos.vigentes()).extracting(DocumentoDeTermo::codigo, DocumentoDeTermo::versao, DocumentoDeTermo::exigeNovoAceite)
				.containsExactly(org.assertj.core.groups.Tuple.tuple("termos-de-uso", "2", true),
						org.assertj.core.groups.Tuple.tuple("privacidade", "1", false));
		assertThat(termos.vigente("termos-de-uso").orElseThrow().sha256()).isEqualTo(sha256("# Termos de uso v2 (de teste)\n"));
		assertThat(termos.vigente("privacidade").orElseThrow().sha256()).isEqualTo(sha256("# Privacidade v1 (de teste)\n"));
		assertThat(termos.vigente("nao-existe")).isEmpty();
	}

	@Test
	void cac4_o_manifesto_que_cita_arquivo_inexistente_derruba_a_subida_com_mensagem_clara() {
		assertThatThrownBy(() -> manifesto("termos-sem-arquivo")).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("termos-de-uso/1.md").hasMessageContaining("não existe");
	}

	@Test
	// O serviço lê a versão antiga; quem a pode ver pela API é o TermosController (spec Z, N1: só o cliente que a aceitou, AceitesTest)
	void versao_antiga_continua_legivel_e_a_que_nao_existe_nao() throws Exception {
		var termos = manifesto("termos-de-teste");
		assertThat(termos.texto("termos-de-uso", "1")).contains("# Termos de uso v1 (de teste)\n");
		assertThat(termos.sha256("termos-de-uso", "1")).contains(sha256("# Termos de uso v1 (de teste)\n"));
		assertThat(termos.existe("termos-de-uso", "3")).isFalse();
		assertThat(termos.existe("privacidade", "2")).isFalse();
	}

	@Test
	void codigo_e_versao_fora_do_padrao_nao_chegam_ao_sistema_de_arquivos() {
		var termos = manifesto("termos-de-teste");
		for (String[] par : new String[][]{{"../termos-sem-arquivo", "manifesto"}, {"termos-de-uso", "../1"}, {"termos-de-uso", "1/../../x"}, {"Termos", "1"},
				{"termos-de-uso", ""}, {"termos-de-uso", "1\u0000"}, {"", "1"}}) {
			assertThat(termos.texto(par[0], par[1])).as(par[0] + " " + par[1]).isEmpty();
		}
	}

	@Test
	void manifesto_inexistente_ou_malformado_derruba_a_subida() {
		assertThatThrownBy(() -> manifesto("termos-que-nao-existe")).isInstanceOf(IllegalStateException.class).hasMessageContaining("manifesto");
	}
}
