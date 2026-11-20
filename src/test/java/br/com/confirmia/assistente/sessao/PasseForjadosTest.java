package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA09.5: os 83 passes forjados de {@code _todos_os_forjados} do Python dão 401 genérico, sem o valor na resposta e sem
 * linha em {@code painel_passe_usado}; o controle dá 200; e as regras de formato da D3 (base64url canônico, crit, kid, NaN,
 * chave repetida), cada uma com um caso que passa e um que recusa.
 */
class PasseForjadosTest extends PasseBase {

	private static final String PESSOAL = "PESSOAL";

	private static Map<String, Object> sem(Map<String, Object> base, String chave) {
		var m = new LinkedHashMap<>(base);
		m.remove(chave);
		return m;
	}

	private static Map<String, Object> com(Map<String, Object> base, Object... pares) {
		var m = new LinkedHashMap<>(base);
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		return m;
	}

	private static String hs(Map<String, Object> claims, String segredo) {
		return hs256(claims, segredo);
	}

	private static String algoritmo(String alg, Map<String, Object> claims, String hmac) {
		return montar("{\"alg\":\"" + alg + "\",\"typ\":\"JWT\"}", jsonDe(claims), MASTER, hmac);
	}

	/** Os 83 casos, na ordem do Python. O perfil daqui é PESSOAL (o dos testes desta classe). */
	static Map<String, String> todosOsForjados(long agora) {
		var base = claimsValidas(PESSOAL, agora);
		var umAno = com(base, "exp", agora + 365L * 86400);
		String cab = CABECALHO;
		var c = new LinkedHashMap<String, String>();
		c.put("alg-none", hs256("{\"alg\":\"none\",\"typ\":\"JWT\"}", jsonDe(base), null));
		c.put("alg-none-com-assinatura", hs256("{\"alg\":\"none\",\"typ\":\"JWT\"}", jsonDe(base), MASTER));
		c.put("alg-None", hs256("{\"alg\":\"None\",\"typ\":\"JWT\"}", jsonDe(base), null));
		c.put("alg-hs256-minusculo", hs256("{\"alg\":\"hs256\",\"typ\":\"JWT\"}", jsonDe(base), MASTER));
		c.put("alg-hs512", algoritmo("HS512", base, "HmacSHA512"));
		c.put("alg-hs384", algoritmo("HS384", base, "HmacSHA384"));
		c.put("alg-rs256-hmac", hs256("{\"alg\":\"RS256\",\"typ\":\"JWT\"}", jsonDe(base), MASTER));
		c.put("alg-rs256-lixo", b64("{\"alg\":\"RS256\",\"typ\":\"JWT\"}") + "." + b64(jsonDe(base)) + "."
				+ b64("x".repeat(256)));
		c.put("alg-es256", hs256("{\"alg\":\"ES256\",\"typ\":\"JWT\"}", jsonDe(base), MASTER));
		c.put("sem-alg", hs256("{\"typ\":\"JWT\"}", jsonDe(base), MASTER));
		c.put("header-nao-objeto", b64("[1]") + "." + b64(jsonDe(base)) + "." + b64("x"));
		c.put("jwt-secret-pessoal", hs(base, SEGREDO));
		c.put("jwt-secret-atendimento", hs(base, JWT_ATENDIMENTO));
		c.put("segredo-vazio", hs256(cab, jsonDe(base), ""));
		c.put("master-com-espaco", hs(base, MASTER + " "));
		c.put("master-truncado", hs(base, MASTER.substring(0, MASTER.length() - 1)));
		c.put("master-maiusculo", hs(base, MASTER.toUpperCase()));
		String valido = hs(base, MASTER);
		c.put("sem-assinatura", valido.substring(0, valido.lastIndexOf('.')) + ".");
		c.put("dois-segmentos", valido.substring(0, valido.lastIndexOf('.')));
		c.put("quatro-segmentos", valido + ".x");
		String[] partes = valido.split("\\.");
		c.put("payload-trocado", partes[0] + "." + b64(jsonDe(com(base, "sub", "root"))) + "." + partes[2]);
		for (String claim : List.of("sub", "iss", "aud", "iat", "exp", "jti")) {
			c.put("sem-" + claim, hs(sem(base, claim), MASTER));
		}
		c.put("aud-lista", hs(com(base, "aud", List.of(PESSOAL)), MASTER));
		c.put("aud-lista-com-os-dois", hs(com(base, "aud", List.of("PESSOAL", "ATENDIMENTO")), MASTER));
		c.put("iss-lista", hs(com(base, "iss", List.of("ATENDIMENTO")), MASTER));
		c.put("exp-texto", hs(com(base, "exp", String.valueOf(agora + 60)), MASTER));
		c.put("iat-texto", hs(com(base, "iat", String.valueOf(agora)), MASTER));
		c.put("exp-float", hs(com(base, "exp", new Cru((agora + 59) + ".5")), MASTER));
		c.put("iat-float", hs(com(base, "iat", new Cru(agora + ".5")), MASTER));
		c.put("exp-bool", hs(com(base, "exp", true), MASTER));
		c.put("iat-null", hs(com(base, "iat", null), MASTER));
		c.put("exp-gigante", hs(com(base, "exp", new BigInteger("10").pow(30)), MASTER));
		c.put("exp-infinito", hs(com(base, "exp", new Cru("Infinity")), MASTER));
		c.put("sub-null", hs(com(base, "sub", null), MASTER));
		c.put("sub-lista", hs(com(base, "sub", List.of("admin")), MASTER));
		c.put("jti-int", hs(com(base, "jti", new BigInteger("12345678901234567890")), MASTER));
		c.put("jti-lista", hs(com(base, "jti", List.of("a".repeat(22))), MASTER));
		c.put("sub-root", hs(com(base, "sub", "root"), MASTER));
		c.put("sub-Admin", hs(com(base, "sub", "Admin"), MASTER));
		c.put("sub-admin-espaco", hs(com(base, "sub", "admin "), MASTER));
		c.put("sub-vazio", hs(com(base, "sub", ""), MASTER));
		c.put("sub-colaborador", hs(com(base, "sub", "colaborador:5511999990000"), MASTER));
		c.put("aud-do-outro", hs(com(base, "aud", "ATENDIMENTO"), MASTER));
		c.put("iss-proprio", hs(com(base, "iss", PESSOAL), MASTER));
		c.put("aud-e-iss-proprios", hs(com(base, "aud", PESSOAL, "iss", PESSOAL), MASTER));
		c.put("aud-invertido", hs(com(base, "aud", "ATENDIMENTO", "iss", PESSOAL), MASTER));
		c.put("aud-minusculo", hs(com(base, "aud", "pessoal"), MASTER));
		c.put("aud-com-espaco", hs(com(base, "aud", PESSOAL + " "), MASTER));
		c.put("iss-vazio", hs(com(base, "iss", ""), MASTER));
		c.put("jti-vazio", hs(com(base, "jti", ""), MASTER));
		c.put("jti-15", hs(com(base, "jti", "a".repeat(15)), MASTER));
		c.put("jti-65", hs(com(base, "jti", "a".repeat(65)), MASTER));
		c.put("jti-enorme", hs(com(base, "jti", "a".repeat(2000)), MASTER));
		c.put("jti-barra", hs(com(base, "jti", "aaaaaaaaaaaaaaaa/b"), MASTER));
		c.put("jti-mais", hs(com(base, "jti", "aaaaaaaaaaaaaaaa+b"), MASTER));
		c.put("jti-igual", hs(com(base, "jti", "aaaaaaaaaaaaaaaa=="), MASTER));
		c.put("jti-quebra-de-linha", hs(com(base, "jti", "aaaaaaaaaaaaaaaa\n"), MASTER));
		c.put("jti-nul", hs(com(base, "jti", "aaaaaaaaaaaaaaaa\u0000"), MASTER));
		c.put("jti-unicode", hs(com(base, "jti", "ááááááááááááááááá"), MASTER));
		c.put("jti-emoji", hs(com(base, "jti", "aaaaaaaaaaaaaaaa😀"), MASTER));
		c.put("jti-sql", hs(com(base, "jti", "a' OR '1'='1' --aa"), MASTER));
		c.put("jti-espacos", hs(com(base, "jti", " ".repeat(22)), MASTER));
		c.put("exp-um-ano", hs(umAno, MASTER));
		c.put("exp-igual-iat", hs(com(base, "exp", agora), MASTER));
		c.put("exp-antes-de-iat", hs(com(base, "iat", agora, "exp", agora - 1), MASTER));
		c.put("validade-61", hs(com(base, "exp", agora + 61), MASTER));
		c.put("iat-futuro-1h", hs(com(base, "iat", agora + 3600, "exp", agora + 3660), MASTER));
		c.put("iat-zero-exp-futuro", hs(com(base, "iat", 0, "exp", agora + 30), MASTER));
		c.put("iat-negativo", hs(com(base, "iat", -1_000_000_000_000L, "exp", agora + 30), MASTER));
		c.put("payload-lista", hs256(cab, jsonDe(List.of(base)), MASTER));
		c.put("payload-texto", hs256(cab, jsonDe("admin"), MASTER));
		c.put("vazio-de-conteudo", "...");
		c.put("texto-qualquer", "nao-sou-um-jwt");
		c.put("espacos", "   ");
		c.put("bearer-prefixo", "Bearer " + valido);
		c.put("com-espaco-em-volta", " " + valido + " ");
		c.put("base64-invalido", "@@@.@@@.@@@");
		c.put("unicode", "ç😀.مر.‮");
		return c;
	}

	static List<String> nomes() {
		return new ArrayList<>(todosOsForjados(0).keySet());
	}

	@Test
	void ca09_5_sao_83_casos() {
		assertThat(nomes()).hasSize(83).doesNotHaveDuplicates();
	}

	@ParameterizedTest
	@MethodSource("nomes")
	void ca09_5_passe_forjado_401_generico(String caso) {
		// port: test_spec09_passe.py::test_ca09_5_passe_forjado_401_generico
		String valor = registrar(todosOsForjados(agoraEpoch()).get(caso));
		var r = trocar(valor);
		recusado(r);
		assertThat(valor.isBlank() || !texto(r).contains(valor.strip())).isTrue();
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_5_controle_o_passe_base_dos_forjados_passa() {
		// port: test_spec09_passe.py::test_ca09_5_controle_o_passe_base_dos_forjados_passa
		aceito(trocar(registrar(hs256(claimsValidas(), MASTER))));
	}

	// --- tipos de iat/exp: inteiro estrito de JSON ---

	@ParameterizedTest
	@ValueSource(strings = { "60.0", "1e2", "6E1", "-0.0", "1.0e0", "true", "null", "\"60\"", "[60]", "{\"a\":1}" })
	void ca09_5_exp_que_nao_e_inteiro_de_json_recusa(String exp) {
		var claims = com(claimsValidas(), "exp", new Cru(exp));
		recusado(trocar(registrar(hs256(claims, MASTER))));
		var iat = com(claimsValidas(), "iat", new Cru(exp));
		recusado(trocar(registrar(hs256(iat, MASTER)), ip(2)));
		assertThat(jtiUsados()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "99999999999999999999999999999999999999", "-99999999999999999999999999999999999999" })
	void ca09_5_inteiro_fora_de_long_recusa_sem_estourar(String enorme) {
		recusado(trocar(registrar(hs256(com(claimsValidas(), "exp", new Cru(enorme)), MASTER))));
		recusado(trocar(registrar(hs256(com(claimsValidas(), "iat", new Cru(enorme)), MASTER)), ip(2)));
		recusado(trocar(registrar(hs256(com(claimsValidas(), "iat", new Cru("-" + "9".repeat(400)), "exp",
				new Cru("9".repeat(400))), MASTER)), ip(3)));
		assertThat(jtiUsados()).isEmpty();
	}

	// --- D3: formato do PyJWT ---

	private static String trocarUltimoCaractere(String segmento, int delta) {
		String alfabeto = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
		int i = alfabeto.indexOf(segmento.charAt(segmento.length() - 1));
		return segmento.substring(0, segmento.length() - 1) + alfabeto.charAt(i + delta);
	}

	@Test
	void ca09_5_d3_bits_finais_diferentes_de_zero_recusam_e_o_canonico_passa() {
		String valido = hs256(claimsValidas(), MASTER);
		String[] p = valido.split("\\.");
		// 32 bytes = 43 caracteres: o último leva 2 bits sobrando, que têm de ser zero
		assertThat(p[2]).hasSize(43);
		String ultimo = p[2].substring(42);
		String alfabeto = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
		assertThat(alfabeto.indexOf(ultimo.charAt(0)) & 3).isZero();
		String naoCanonico = p[0] + "." + p[1] + "." + trocarUltimoCaractere(p[2], 1);
		recusado(trocar(registrar(naoCanonico)));
		assertThat(jtiUsados()).isEmpty();
		aceito(trocar(registrar(valido), ip(2)));
	}

	@Test
	void ca09_5_d3_bits_finais_no_payload_tambem_recusam() {
		// payload de tamanho que sobra bits: acrescenta um espaço ao JSON até o segmento não fechar em múltiplo de 3 bytes
		var claims = claimsValidas();
		String json = jsonDe(claims);
		for (int i = 0; i < 3; i++) {
			String texto = json + " ".repeat(i);
			String payload = b64(texto);
			if (texto.getBytes(StandardCharsets.UTF_8).length % 3 == 0) {
				continue;
			}
			String ruim = trocarUltimoCaractere(payload, 1);
			String base = b64(CABECALHO) + "." + ruim;
			String passe = base + "." + b64(hmac("HmacSHA256", MASTER, base));
			recusado(trocar(registrar(passe), ip(10 + i)));
			String certo = b64(CABECALHO) + "." + payload;
			aceito(trocar(registrar(certo + "." + b64(hmac("HmacSHA256", MASTER, certo))), ip(20 + i)));
			return;
		}
		throw new AssertionError("sem tamanho que sobre bits");
	}

	private String comSegmentos(String cabecalho, String payload) {
		String base = cabecalho + "." + payload;
		return registrar(base + "." + b64(hmac("HmacSHA256", MASTER, base)));
	}

	@Test
	void ca09_5_d3_padding_canonico_no_payload_e_aceito_e_igual_a_mais_ou_no_cabecalho_recusa() {
		// conferido no PyJWT 2.15.1 do .venv: "=" só vale como o padding que fecha o segmento em múltiplo de 4
		String cab = b64(CABECALHO);
		assertThat(cab.length() % 4).isZero();
		String json = jsonDe(claimsValidas());
		String payload = null;
		for (int extra = 0; extra < 3 && payload == null; extra++) {
			byte[] bytes = (json + " ".repeat(extra)).getBytes(StandardCharsets.UTF_8);
			if (bytes.length % 3 == 2) {
				payload = b64(bytes);
			}
		}
		assertThat(payload).isNotNull();
		assertThat(payload.length() % 4).isEqualTo(3);
		aceito(trocar(comSegmentos(cab, payload + "=")));
		recusado(trocar(comSegmentos(cab, payload + "=="), ip(1)));
		recusado(trocar(comSegmentos(cab + "=", payload), ip(2)));
		recusado(trocar(comSegmentos(cab + "===", payload), ip(3)));
		recusado(trocar(comSegmentos(cab, payload.substring(0, 8) + "=" + payload.substring(8)), ip(4)));
		assertThat(jtiUsados()).hasSize(1);
	}

	@Test
	void ca09_5_d3_alfabeto_padrao_e_tamanho_resto_1_recusam() {
		String payload = b64(jsonDe(claimsValidas()));
		String cab = b64(CABECALHO);
		// '+' e '/' não são do alfabeto url
		recusado(trocar(comSegmentos(cab, "+" + payload.substring(1)), ip(1)));
		recusado(trocar(comSegmentos(cab, "/" + payload.substring(1)), ip(2)));
		// len % 4 == 1
		recusado(trocar(comSegmentos(cab + "A", payload), ip(3)));
		assertThat(jtiUsados()).isEmpty();
	}

	private String comCabecalho(String cabecalhoJson) {
		return registrar(hs256(cabecalhoJson, jsonDe(claimsValidas()), MASTER));
	}

	@Test
	void ca09_5_d3_crit_b64_com_b64_true_e_aceito() {
		aceito(trocar(comCabecalho("{\"alg\":\"HS256\",\"typ\":\"JWT\",\"crit\":[\"b64\"],\"b64\":true}")));
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"alg\":\"HS256\",\"crit\":[\"b64\"],\"b64\":false}",
			"{\"alg\":\"HS256\",\"crit\":[\"b64\"]}", "{\"alg\":\"HS256\",\"crit\":[]}",
			"{\"alg\":\"HS256\",\"crit\":\"b64\",\"b64\":true}", "{\"alg\":\"HS256\",\"crit\":[1],\"b64\":true}",
			"{\"alg\":\"HS256\",\"crit\":[\"exp\"],\"exp\":1}", "{\"alg\":\"HS256\",\"b64\":false}",
			"{\"alg\":\"HS256\",\"kid\":1}", "{\"alg\":\"HS256\",\"kid\":null}", "{\"alg\":\"HS256\",\"kid\":[\"a\"]}",
			"{\"alg\":\"HS256\",\"alg\":\"none\"}", "{\"alg\":[\"HS256\"]}", "{\"alg\":null}", "{\"alg\":\"HS256 \"}",
			"\"HS256\"", "null", "{}" })
	void ca09_5_d3_cabecalho_que_o_pyjwt_recusa(String cabecalho) {
		recusado(trocar(comCabecalho(cabecalho)));
		assertThat(jtiUsados()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"alg\":\"HS256\",\"kid\":\"minha-chave\"}", "{\"alg\":\"HS256\",\"typ\":\"outro\"}",
			"{\"alg\":\"HS256\",\"extra\":NaN}", "{\"alg\":\"none\",\"alg\":\"HS256\"}", "{\"typ\":\"JWT\",\"alg\":\"HS256\"}",
			"{ \"alg\" : \"HS256\" }", "{\"alg\":\"HS256\",\"b64\":true}" })
	void ca09_5_d3_cabecalho_que_o_pyjwt_aceita(String cabecalho) {
		aceito(trocar(comCabecalho(cabecalho)));
	}

	@Test
	void ca09_5_d3_claim_extra_com_nan_e_aceita() {
		var claims = claimsValidas();
		String json = jsonDe(claims);
		String comNan = json.substring(0, json.length() - 1) + ",\"extra\":NaN,\"outra\":-Infinity}";
		aceito(trocar(registrar(hs256(CABECALHO, comNan, MASTER))));
	}

	@Test
	void ca09_5_d3_chave_repetida_fica_com_a_ultima() {
		var claims = claimsValidas();
		String json = jsonDe(claims);
		// a primeira "sub" é errada e a última certa: vale; ao contrário, recusa
		String certa = "{\"sub\":\"root\"," + json.substring(1);
		aceito(trocar(registrar(hs256(CABECALHO, certa, MASTER))));
		var outra = claimsValidas();
		String errada = json.substring(0, json.length() - 1) + ",\"sub\":\"root\"}";
		recusado(trocar(registrar(hs256(CABECALHO, errada, MASTER)), ip(2)));
		var aud = jsonDe(outra);
		recusado(trocar(registrar(hs256(CABECALHO, aud.substring(0, aud.length() - 1) + ",\"aud\":\"ATENDIMENTO\"}",
				MASTER)), ip(3)));
	}

	@Test
	void ca09_5_d3_mais_de_4300_digitos_e_aninhamento_fundo_recusam_sem_estourar() {
		String json = jsonDe(claimsValidas());
		// 4300 ou 4301 dígitos não cabem no corpo de 4096 bytes: o 422 é do tamanho (a regra dos dígitos é do
		// DecodificadorDoPasseTest, direto no decodificador)
		for (int n : new int[] { 4300, 4301 }) {
			String digitos = json.substring(0, json.length() - 1) + ",\"x\":" + "9".repeat(n) + "}";
			assertThat(status(trocar(registrar(hs256(CABECALHO, digitos, MASTER)), ip(n % 100)))).isEqualTo(422);
		}
		String fundo = json.substring(0, json.length() - 1) + ",\"x\":" + "[".repeat(1000) + "]".repeat(1000) + "}";
		recusado(trocar(registrar(hs256(CABECALHO, fundo, MASTER)), ip(3)));
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_5_d3_payload_com_bom_e_surrogate_cru_em_texto_e_aceito() throws Exception {
		var bom = new ByteArrayOutputStream();
		bom.write(new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF });
		bom.write(jsonDe(claimsValidas()).getBytes(StandardCharsets.UTF_8));
		String base = b64(CABECALHO) + "." + b64(bom.toByteArray());
		aceito(trocar(registrar(base + "." + b64(hmac("HmacSHA256", MASTER, base)))));

		String json = jsonDe(claimsValidas());
		var surrogate = new ByteArrayOutputStream();
		surrogate.write((json.substring(0, json.length() - 1) + ",\"x\":\"").getBytes(StandardCharsets.UTF_8));
		surrogate.write(new byte[] { (byte) 0xED, (byte) 0xA0, (byte) 0x80 });
		surrogate.write("\"}".getBytes(StandardCharsets.UTF_8));
		String base2 = b64(CABECALHO) + "." + b64(surrogate.toByteArray());
		aceito(trocar(registrar(base2 + "." + b64(hmac("HmacSHA256", MASTER, base2))), ip(2)));
	}

	@Test
	void ca09_5_d3_payload_em_utf8_invalido_ou_utf16_recusa() throws Exception {
		String base = b64(CABECALHO) + "." + b64(new byte[] { '{', (byte) 0xFF, '}' });
		recusado(trocar(registrar(base + "." + b64(hmac("HmacSHA256", MASTER, base)))));
		String utf16 = b64(jsonDe(claimsValidas()).getBytes(StandardCharsets.UTF_16LE));
		String base2 = b64(CABECALHO) + "." + utf16;
		recusado(trocar(registrar(base2 + "." + b64(hmac("HmacSHA256", MASTER, base2))), ip(2)));
	}

	@Test
	void ca09_5_assinatura_so_e_conferida_antes_de_ler_o_payload() {
		// payload ilegível com assinatura errada e payload ilegível com assinatura certa: os dois 401, nenhum 500
		String base = b64(CABECALHO) + "." + b64("{\"a\":");
		recusado(trocar(registrar(base + "." + b64(hmac("HmacSHA256", MASTER, base)))));
		recusado(trocar(registrar(base + "." + b64("x")), ip(2)));
	}
}
