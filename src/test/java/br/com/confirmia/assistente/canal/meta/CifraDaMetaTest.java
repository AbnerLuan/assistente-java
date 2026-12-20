package br.com.confirmia.assistente.canal.meta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.canal.meta.CifraDaMeta.ErroCifra;

/** CAMETA.11: a cifra do token da Meta (AES-256-GCM, formato da CifraDoGateway): ida e volta, IV distinto, chave errada falha, nada vaza. Token e chaves sintéticos. */
class CifraDaMetaTest {

	private static final byte[] CHAVE = chave((byte) 7);
	private static final String TOKEN = "EAAG-token-sintetico-0001-abcd";

	private static byte[] chave(byte b) {
		byte[] k = new byte[32];
		java.util.Arrays.fill(k, b);
		return k;
	}

	@Test
	void camet11_ida_e_volta_e_formato_iv_cifrado_tag() {
		String payload = CifraDaMeta.cifrar(TOKEN, CHAVE);
		assertThat(CifraDaMeta.decifrar(payload, CHAVE)).isEqualTo(TOKEN);
		assertThat(Base64.getDecoder().decode(payload)).hasSize(12 + TOKEN.getBytes(StandardCharsets.UTF_8).length + 16);
		assertThat(payload).doesNotContain(TOKEN);
	}

	@Test
	void camet11_iv_distinto_a_cada_gravacao() {
		String a = CifraDaMeta.cifrar(TOKEN, CHAVE);
		String b = CifraDaMeta.cifrar(TOKEN, CHAVE);
		assertThat(a).isNotEqualTo(b);
		assertThat(java.util.Arrays.copyOf(Base64.getDecoder().decode(a), 12)).isNotEqualTo(java.util.Arrays.copyOf(Base64.getDecoder().decode(b), 12));
	}

	@Test
	void camet11_chave_errada_adulteracao_e_lixo_falham_sem_vazar_token_nem_payload() {
		String payload = CifraDaMeta.cifrar(TOKEN, CHAVE);
		assertThatThrownBy(() -> CifraDaMeta.decifrar(payload, chave((byte) 8))).isInstanceOf(ErroCifra.class).hasMessageNotContaining(TOKEN)
				.hasMessageNotContaining(payload);
		byte[] bruto = Base64.getDecoder().decode(payload);
		bruto[bruto.length - 1] ^= 1;
		String adulterado = Base64.getEncoder().encodeToString(bruto);
		assertThatThrownBy(() -> CifraDaMeta.decifrar(adulterado, CHAVE)).isInstanceOf(ErroCifra.class).hasMessageNotContaining(adulterado);
		assertThatThrownBy(() -> CifraDaMeta.decifrar("!!nao-base64!!", CHAVE)).isInstanceOf(ErroCifra.class);
		assertThatThrownBy(() -> CifraDaMeta.decifrar("QUJD", CHAVE)).isInstanceOf(ErroCifra.class);
		assertThatThrownBy(() -> CifraDaMeta.decifrar(null, CHAVE)).isInstanceOf(ErroCifra.class);
	}

	@Test
	void camet11_chave_de_tamanho_errado_nao_vaza_o_token_na_mensagem() {
		assertThatThrownBy(() -> CifraDaMeta.cifrar(TOKEN, new byte[5])).isInstanceOf(IllegalStateException.class).hasMessageNotContaining(TOKEN);
	}

	@Test
	void camet11_so_os_4_ultimos_caracteres_saem() {
		assertThat(CifraDaMeta.ultimos4(TOKEN)).isEqualTo("abcd");
		assertThat(CifraDaMeta.ultimos4("abc")).isEmpty();
	}
}
