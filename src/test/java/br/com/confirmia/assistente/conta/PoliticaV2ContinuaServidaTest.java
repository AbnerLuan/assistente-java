package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import br.com.confirmia.assistente.base.teste.BaseDaConta;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec medicao-do-cadastro, CAM.8: com a versão 4 da privacidade vigente (spec CN), a versão 2 (que 1 cliente aceitou em produção) segue servida, intacta, com o mesmo hash de antes
 * ({@code 5ac5c40a...}), a quem a aceitou; a vigente é pública e traz o hash da 3.
 */
class PoliticaV2ContinuaServidaTest extends BaseDaConta {

	private static final String SHA_DA_V2 = "5ac5c40abe584c970aea6453748447258ebc9aeb49c4c9e246c5078a10ac47aa";

	@Test
	void cam8_a_versao_2_da_privacidade_segue_servida_com_o_hash_de_antes() throws Exception {
		var bytes = new ClassPathResource("termos/privacidade/2.md").getContentAsByteArray();
		assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))).isEqualTo(SHA_DA_V2);

		var cliente = criarCliente("Clínica A", "a@exemplo.com.br");
		liberarDaTrocaDeSenha(cliente);
		PostgresDeTeste.compartilhado().semearComoDono(cliente.clienteId(),
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('privacidade', '2', '" + SHA_DA_V2 + "', now(), 'painel')");
		var lida = obter("/api/conta/termos/privacidade/2", tokenDoUsuarioNoCliente(cliente.usuarioId()));
		assertThat(status(lida)).isEqualTo(200);
		assertThat(texto(lida)).isEqualTo(new String(bytes, StandardCharsets.UTF_8));
		// a vigente é pública
		assertThat(status(obter("/api/conta/termos/privacidade/4", null))).isEqualTo(200);
		var lista = corpo(obter("/api/conta/termos", null));
		for (var d : lista) {
			if ("privacidade".equals(d.get("documento").asString())) {
				assertThat(d.get("versao").asString()).isEqualTo("4");
				assertThat(d.get("sha256").asString()).isNotEqualTo(SHA_DA_V2);
				assertThat(d.get("exige_novo_aceite").asBoolean()).isFalse();
			}
		}
	}
}
