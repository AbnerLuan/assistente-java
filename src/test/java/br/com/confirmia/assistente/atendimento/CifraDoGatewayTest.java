package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.atendimento.CifraDoGateway.ErroCifra;
import tools.jackson.databind.JsonNode;

/**
 * CA13.8: a cifra AES-256-GCM do contrato v2 (gateway.py:237-265), com o vetor sintético do contrato, o IV novo a cada cifra, o
 * claro compacto com {@code ensure_ascii=False} e as recusas, com o Base64 estrito conferido contra o {@code b64decode(validate=True)}.
 */
class CifraDoGatewayTest {

	private static final byte[] CHAVE = GatewayFalso.CHAVE;

	@Test
	void ca13_8_ida_e_volta_e_formato() {
		var dados = new LinkedHashMap<String, Object>();
		dados.put("idPedido", "abc");
		dados.put("texto", "ação 😀 \n ok");
		dados.put("n", List.of(1, 2));
		String payload = CifraDoGateway.cifrar(dados, CHAVE);
		assertThat(CifraDoGateway.decifrar(payload, CHAVE)).isEqualTo(dados);
		byte[] bruto = Base64.getDecoder().decode(payload);
		byte[] claro = CifraDoGateway.claro(dados).getBytes(StandardCharsets.UTF_8);
		assertThat(bruto).hasSize(12 + claro.length + 16);
	}

	// port: test_spec28_gateway.py::test_ca28_3_iv_novo_em_mil_cifras
	@Test
	void ca13_8_iv_novo_em_mil_cifras() {
		var ivs = new HashSet<String>();
		for (int i = 0; i < 1000; i++) {
			byte[] bruto = Base64.getDecoder().decode(CifraDoGateway.cifrar(Map.of("a", 1), CHAVE));
			ivs.add(Base64.getEncoder().encodeToString(java.util.Arrays.copyOf(bruto, 12)));
		}
		assertThat(ivs).hasSize(1000);
	}

	// port: test_spec28_gateway.py::test_ca28_3_vetor_do_contrato
	@Test
	void ca13_8_vetor_do_contrato_decifra_e_cifra_com_o_iv_fixo() {
		JsonNode v = Oraculo13a.secao("vetor");
		byte[] chave = Base64.getDecoder().decode(v.get("chave").asString());
		@SuppressWarnings("unchecked")
		var esperado = (Map<String, Object>) Oraculo13a.objeto(v.get("claro"));
		assertThat(CifraDoGateway.decifrar(v.get("payload").asString(), chave)).isEqualTo(esperado);
		byte[] iv = new byte[] { 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11 };
		assertThat(CifraDoGateway.cifrar(esperado, chave, iv)).isEqualTo(v.get("payload").asString());
	}

	static Stream<Arguments> claros() {
		return Oraculo13a.linhas("claros").stream().map(l -> Arguments.of(l.get(0), l.get(1).asString()));
	}

	@ParameterizedTest(name = "ca13_8_claro #{index}")
	@MethodSource("claros")
	void ca13_8_o_claro_sai_compacto_e_sem_escapar_unicode(JsonNode dados, String esperado) {
		@SuppressWarnings("unchecked")
		var mapa = (Map<String, Object>) Oraculo13a.objeto(dados);
		assertThat(CifraDoGateway.claro(mapa)).isEqualTo(esperado);
	}

	static Stream<Arguments> base64() {
		return Oraculo13a.linhas("base64_estrito").stream().map(l -> Arguments.of(Oraculo13a.texto(l.get(0)), l.get(1)));
	}

	// port: test_spec28_gateway.py::test_ca28_3_recusas (o Base64 estrito: alfabeto padrão, padding obrigatório, sem espaço, sem - nem _)
	@ParameterizedTest(name = "ca13_8_base64 #{index}")
	@MethodSource("base64")
	void ca13_8_base64_estrito_igual_ao_b64decode_validate_do_python(String payload, JsonNode esperado) {
		if (esperado.has("ok")) {
			assertThat(CifraDoGateway.decifrar(payload, CHAVE)).isEqualTo(Oraculo13a.objeto(esperado.get("ok")));
			return;
		}
		assertThatThrownBy(() -> CifraDoGateway.decifrar(payload, CHAVE)).isInstanceOf(ErroCifra.class)
			.satisfies(e -> {
				assertThat(e.getMessage()).isEqualTo(esperado.get("erro").asString());
			});
	}

	// port: test_spec28_gateway.py::test_ca28_3_recusas
	@Test
	void ca13_8_recusas_levantam_erro_cifra_com_as_mensagens_do_python_sem_payload_nem_chave() {
		String chaveB64 = Base64.getEncoder().encodeToString(CHAVE);
		String bom = CifraDoGateway.cifrar(Map.of("a", 1), CHAVE);
		byte[] bruto = Base64.getDecoder().decode(bom);
		bruto[bruto.length - 1] ^= 1;
		Map<String, String> casos = new LinkedHashMap<>();
		casos.put("tag", Base64.getEncoder().encodeToString(bruto));
		casos.put("outra_chave", CifraDoGateway.cifrar(Map.of("a", 1), new byte[32]));
		casos.put("curto", Base64.getEncoder().encodeToString(new byte[27]));
		Map<String, String> msgs = new LinkedHashMap<>();
		msgs.put("tag", "o payload não decifra com a chave (tag inválida)");
		msgs.put("outra_chave", "o payload não decifra com a chave (tag inválida)");
		msgs.put("curto", "o payload tem menos de 28 bytes");
		casos.put("nao_json", CifraDeTeste.cifrarTexto("isto nao e json", CHAVE));
		msgs.put("nao_json", "o texto decifrado não é JSON");
		casos.put("lista", CifraDeTeste.cifrarTexto("[1, 2]", CHAVE));
		msgs.put("lista", "o texto decifrado não é um objeto JSON");
		casos.put("vazio", "");
		msgs.put("vazio", "o payload tem menos de 28 bytes");
		casos.forEach((nome, valor) -> assertThatThrownBy(() -> CifraDoGateway.decifrar(valor, CHAVE)).as(nome)
			.isInstanceOf(ErroCifra.class).hasMessage(msgs.get(nome)).satisfies(e -> {
				assertThat(valor.isEmpty() || !e.getMessage().contains(valor)).isTrue();
				assertThat(e.getMessage()).doesNotContain(chaveB64);
			}));
		assertThatThrownBy(() -> CifraDoGateway.decifrar(null, CHAVE)).isInstanceOf(ErroCifra.class).hasMessage("o payload não é um texto");
	}

	@Test
	void ca13_8_texto_decifrado_que_nao_e_utf8_e_recusado() throws Exception {
		// 0xFF 0xFE nunca é UTF-8 válido
		byte[] iv = new byte[12];
		var c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
		c.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(CHAVE, "AES"), new javax.crypto.spec.GCMParameterSpec(128, iv));
		byte[] cifrado = c.doFinal(new byte[] { (byte) 0xFF, (byte) 0xFE, '{', '}' });
		byte[] tudo = new byte[12 + cifrado.length];
		System.arraycopy(iv, 0, tudo, 0, 12);
		System.arraycopy(cifrado, 0, tudo, 12, cifrado.length);
		assertThatThrownBy(() -> CifraDoGateway.decifrar(Base64.getEncoder().encodeToString(tudo), CHAVE)).isInstanceOf(ErroCifra.class)
			.hasMessage("o texto decifrado não é UTF-8");
	}

	@Test
	void ca13_8_o_json_decifrado_segue_o_json_loads_do_python() {
		// NaN aceito, último valor de chave repetida vale, int distinto de float
		var m = CifraDoGateway.decifrar(CifraDeTeste.cifrarTexto("{\"a\":1,\"a\":2,\"b\":NaN,\"c\":3.0,\"d\":3}", CHAVE), CHAVE);
		assertThat(m.get("a")).isEqualTo(2);
		assertThat(m.get("b")).isInstanceOf(Double.class);
		assertThat(m.get("c")).isInstanceOf(Double.class);
		assertThat(m.get("d")).isInstanceOf(Integer.class);
	}
}
