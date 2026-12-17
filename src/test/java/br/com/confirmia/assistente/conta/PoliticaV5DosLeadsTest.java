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
 * Spec LD, LD5 e D8, CALD.20: a política de privacidade v5 (a linha da retenção do contato do site e o §2.1 novo) é a vigente, sem novo aceite; a v4 continua servida, intacta, a quem a
 * aceitou; quem aceitou a v4 não é bloqueado. {@code PublicacaoDosTermosTest}, {@code ManifestoDosTermosTest} e {@code ManifestoDosTermosQaTest} seguem verdes (rodam na mesma suíte).
 */
class PoliticaV5DosLeadsTest extends BaseDaConta {

	private static final String SHA_DA_V4 = "0ffc42efdd80fa80960933bcb699ef2d9bb250151450cc041ee0ad10e92eb338";

	private static String texto(String arquivo) throws Exception {
		return new String(new ClassPathResource(arquivo).getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	@Test
	void cald20_a_v5_traz_a_linha_da_retencao_e_o_paragrafo_2_1_novo() throws Exception {
		String v5 = texto("termos/privacidade/5.md");
		assertThat(v5).contains("Versão 5 ·")
				.contains("| Contato deixado no formulário ou no botão do site | 12 meses sem virar cliente; depois é apagado |")
				.contains("se você preencher um formulário, nome, WhatsApp, tipo de negócio e quantas mensagens recebe por dia.")
				.doesNotContain("nome, e-mail, telefone e nome da empresa");
		// a linha da retenção fica dentro da tabela do §6
		String tabela = v5.substring(v5.indexOf("## 6."), v5.indexOf("## 7."));
		assertThat(tabela).contains("Contato deixado no formulário ou no botão do site").doesNotContain("Contatos de visitantes que não viraram clientes");
		// o resto da v4 não mudou: só a versão, o §2.1 e a linha nova (que troca a antiga dos visitantes)
		var v4 = texto("termos/privacidade/4.md").lines().toList();
		var linhasDaV5 = new java.util.ArrayList<>(v5.lines().toList());
		linhasDaV5.removeIf(l -> l.startsWith("Versão 5") || l.startsWith("- **Dados:** endereço IP") || l.startsWith("| Contato deixado no formulário"));
		var linhasDaV4 = new java.util.ArrayList<>(v4);
		linhasDaV4.removeIf(
				l -> l.startsWith("Versão 4") || l.startsWith("- **Dados:** endereço IP") || l.startsWith("| Contatos de visitantes que não viraram clientes"));
		assertThat(linhasDaV5).isEqualTo(linhasDaV4);
	}

	@Test
	void cald20_o_manifesto_traz_a_v5_com_o_hash_do_arquivo_e_sem_novo_aceite() throws Exception {
		var lista = corpo(obter("/api/conta/termos", null));
		boolean achou = false;
		for (var d : lista) {
			if ("privacidade".equals(d.get("documento").asString())) {
				achou = true;
				assertThat(d.get("versao").asString()).isEqualTo("5");
				assertThat(d.get("exige_novo_aceite").asBoolean()).isFalse();
				var bytes = new ClassPathResource("termos/privacidade/5.md").getContentAsByteArray();
				assertThat(d.get("sha256").asString()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
			}
		}
		assertThat(achou).isTrue();
		assertThat(status(obter("/api/conta/termos/privacidade/5", null))).isEqualTo(200);
	}

	@Test
	void cald20_a_v4_segue_servida_intacta_a_quem_a_aceitou_e_quem_aceitou_a_v4_nao_e_bloqueado() throws Exception {
		var bytes = new ClassPathResource("termos/privacidade/4.md").getContentAsByteArray();
		assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))).isEqualTo(SHA_DA_V4);

		var cliente = criarCliente("Clínica A", "a@exemplo.com.br");
		liberarDaTrocaDeSenha(cliente);
		PostgresDeTeste.compartilhado().semearComoDono(cliente.clienteId(),
				"INSERT INTO aceite (documento, versao, sha256, aceito_em, origem) VALUES ('privacidade', '4', '" + SHA_DA_V4 + "', now(), 'painel')");
		String token = tokenDoUsuarioNoCliente(cliente.usuarioId());
		var lida = obter("/api/conta/termos/privacidade/4", token);
		assertThat(status(lida)).isEqualTo(200);
		assertThat(texto(lida)).isEqualTo(new String(bytes, StandardCharsets.UTF_8));
		// sem aceite novo pendente: nenhuma rota do cliente pede que ele aceite a v5
		var situacao = obter("/api/conta/situacao", token);
		assertThat(status(situacao)).isEqualTo(200);
		assertThat(corpo(situacao).get("aceites_pendentes")).isEmpty();
		assertThat(status(obter("/api/conta/aceites", token))).isEqualTo(200);
		// quem não aceitou a v4 não lê a v4 (só a vigente é pública)
		assertThat(status(obter("/api/conta/termos/privacidade/4", null))).isEqualTo(404);
	}
}
