package br.com.confirmia.assistente.sessao;

import static br.com.confirmia.assistente.sessao.PasseBase.JWT_ATENDIMENTO;
import static br.com.confirmia.assistente.sessao.PasseBase.MASTER;
import static br.com.confirmia.assistente.sessao.PasseBase.URL_ATENDIMENTO;
import static br.com.confirmia.assistente.sessao.PasseBase.URL_PESSOAL;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.nucleo.RelogioDeTeste;
import br.com.confirmia.assistente.sessao.PaineisDeTeste.Painel;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CA09.14 (D15): dois contextos Spring no mesmo JVM, PESSOAL e ATENDIMENTO, cada um com o seu JWT_SECRET e o seu SQLite
 * temporário, o mesmo PAINEL_MASTER_SECRET e o mesmo relógio; e o reinício do CA09.4 (o contexto reaberto no mesmo arquivo
 * SQLite). Só loopback. O passe sai de um contexto pela rota e entra no outro.
 */
@ExtendWith(OutputCaptureExtension.class)
class PasseDoisPaineisTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String JWT_PESSOAL = "segredo-jwt-do-pessoal-dos-dois-paineis-com-mais-de-32";
	private static final AtomicLong BLOCOS = new AtomicLong();

	private static Painel pessoal;
	private static Painel atendimento;

	@BeforeAll
	static void subirOsDois() {
		pessoal = PaineisDeTeste.painel("PESSOAL", JWT_PESSOAL, PaineisDeTeste.novoBanco(), MASTER, URL_ATENDIMENTO);
		atendimento = PaineisDeTeste.painel("ATENDIMENTO", JWT_ATENDIMENTO, PaineisDeTeste.novoBanco(), MASTER,
				URL_PESSOAL);
	}

	@AfterAll
	static void fechar() {
		for (Painel p : new Painel[] { pessoal, atendimento }) {
			if (p != null) {
				p.close();
			}
		}
	}

	@BeforeEach
	void relogioProprio() {
		PaineisDeTeste.RELOGIO.definir(RelogioDeTeste.INICIO.plusDays(30 * BLOCOS.incrementAndGet()));
	}

	// --- apoio ---

	private static long agora() {
		return PaineisDeTeste.RELOGIO.instant().getEpochSecond();
	}

	static String tokenDoDono(String jwt) {
		return PasseBase.hs256(PasseBase.CABECALHO_HS256,
				"{\"sub\":\"admin\",\"iat\":" + agora() + ",\"exp\":" + (agora() + 3600) + "}", jwt);
	}

	private static MvcResult chamar(Painel p, String metodo, String url, String token, String corpo) {
		try {
			var b = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(metodo), url);
			if (token != null) {
				b.header("Authorization", "Bearer " + token);
			}
			if (corpo != null) {
				b.contentType("application/json").content(corpo.getBytes(StandardCharsets.UTF_8));
			}
			return p.mvc().perform(b).andReturn();
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static String texto(MvcResult r) {
		return new String(r.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
	}

	private static JsonNode corpo(MvcResult r) {
		return JSON.readTree(texto(r));
	}

	private static int status(MvcResult r) {
		return r.getResponse().getStatus();
	}

	/** O dono do painel de origem pede o passe pela rota. */
	private static String emitir(Painel origem) {
		var r = chamar(origem, "POST", "/api/auth/passe", tokenDoDono(origem.jwtSecret()), null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		String url = corpo(r).get("url").asString();
		return url.substring(url.indexOf("#passe=") + 7);
	}

	private static MvcResult trocar(Painel destino, String passe) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("passe", passe);
		return chamar(destino, "POST", "/api/auth/passe/trocar", null, JSON.writeValueAsString(corpo));
	}

	private static boolean assinadoCom(String token, String segredo) {
		String[] p = token.split("\\.");
		return java.security.MessageDigest.isEqual(
				PasseBase.hmac("HmacSHA256", segredo, p[0] + "." + p[1]),
				java.util.Base64.getUrlDecoder().decode(p[2]));
	}

	private static long linhas(Painel p, String tabela) {
		return p.jdbc().sql("SELECT count(*) FROM " + tabela).query(Long.class).single();
	}

	// --- CA09.14 ---

	@Test
	void ca09_14_passe_do_pessoal_vale_no_atendimento_e_e_recusado_no_pessoal(CapturedOutput saida) {
		// port: test_spec09_passe.py::test_dois_perfis_passe_do_pessoal_aceito_no_atendimento_e_recusado_no_pessoal
		long pessoalAntes = linhas(pessoal, "painel_passe_usado");
		long atendimentoAntes = linhas(atendimento, "painel_passe_usado");
		String paraAtendimento = emitir(pessoal);
		String outro = emitir(pessoal);
		// no próprio PESSOAL não vale (aud=ATENDIMENTO, iss=PESSOAL) e não gasta o jti
		assertThat(status(trocar(pessoal, outro))).isEqualTo(401);
		assertThat(linhas(pessoal, "painel_passe_usado")).isEqualTo(pessoalAntes);
		// o mesmo passe no ATENDIMENTO vale uma vez
		var r = trocar(atendimento, paraAtendimento);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		String token = corpo(r).get("token").asString();
		assertThat(assinadoCom(token, JWT_ATENDIMENTO)).isTrue();
		assertThat(assinadoCom(token, JWT_PESSOAL)).isFalse();
		var s = chamar(atendimento, "GET", "/api/status", token, null);
		assertThat(status(s)).isEqualTo(200);
		assertThat(corpo(s).get("perfil").asString()).isEqualTo("ATENDIMENTO");
		// o Bearer do PESSOAL não vale no ATENDIMENTO, e o do ATENDIMENTO não vale no PESSOAL
		assertThat(status(chamar(atendimento, "GET", "/api/status", tokenDoDono(JWT_PESSOAL), null))).isEqualTo(401);
		assertThat(status(chamar(pessoal, "GET", "/api/status", token, null))).isEqualTo(401);
		// uso único (port: test_ca09_4_passe_emitido_pela_rota_so_vale_uma_vez)
		var replay = trocar(atendimento, paraAtendimento);
		assertThat(status(replay)).isEqualTo(401);
		assertThat(texto(replay)).isEqualTo("{\"detail\":\"Passe inválido ou expirado\"}");
		assertThat(linhas(atendimento, "painel_passe_usado")).isEqualTo(atendimentoAntes + 1);
		assertThat(saida.getAll()).doesNotContain(paraAtendimento).doesNotContain(MASTER);
	}

	@Test
	void ca09_14_a_volta_atendimento_para_pessoal_e_simetrica() {
		String paraPessoal = emitir(atendimento);
		String proprio = emitir(atendimento);
		assertThat(status(trocar(atendimento, proprio))).isEqualTo(401);
		var r = trocar(pessoal, paraPessoal);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		String token = corpo(r).get("token").asString();
		assertThat(assinadoCom(token, JWT_PESSOAL)).isTrue();
		assertThat(assinadoCom(token, JWT_ATENDIMENTO)).isFalse();
		var s = chamar(pessoal, "GET", "/api/status", token, null);
		assertThat(corpo(s).get("perfil").asString()).isEqualTo("PESSOAL");
		assertThat(corpo(s).get("outro_painel").asBoolean()).isTrue();
		assertThat(status(trocar(pessoal, paraPessoal))).isEqualTo(401);
		// o token do ATENDIMENTO não vale no PESSOAL
		String doAtendimento = tokenDoDono(JWT_ATENDIMENTO);
		assertThat(status(chamar(pessoal, "GET", "/api/status", doAtendimento, null))).isEqualTo(401);
	}

	@Test
	void ca09_14_o_emitir_nao_grava_nada_e_so_o_destino_guarda_o_jti() {
		long antesP = linhas(pessoal, "painel_passe_usado");
		long antesA = linhas(atendimento, "painel_passe_usado");
		String p = emitir(pessoal);
		assertThat(linhas(pessoal, "painel_passe_usado")).isEqualTo(antesP);
		assertThat(status(trocar(atendimento, p))).isEqualTo(200);
		assertThat(linhas(atendimento, "painel_passe_usado")).isEqualTo(antesA + 1);
		assertThat(linhas(pessoal, "painel_passe_usado")).isEqualTo(antesP);
		for (Painel painel : new Painel[] { pessoal, atendimento }) {
			String despejo = PaineisDeTeste.despejo(painel.arquivo());
			assertThat(despejo).doesNotContain(p).doesNotContain(MASTER).doesNotContain(p.split("\\.")[2]);
		}
	}

	@Test
	void ca09_14_segredo_mestre_diferente_nos_dois_lados_da_401() {
		// port: test_spec09_passe.py::test_dois_perfis_segredo_mestre_diferente_dos_dois_lados_401
		String p = emitir(pessoal);
		try (var outroMestre = PaineisDeTeste.painel("ATENDIMENTO", JWT_ATENDIMENTO, PaineisDeTeste.novoBanco(),
				"outro-segredo-mestre-de-um-lado-so-com-32+", URL_PESSOAL)) {
			var r = trocar(outroMestre, p);
			assertThat(status(r)).isEqualTo(401);
			assertThat(texto(r)).isEqualTo("{\"detail\":\"Passe inválido ou expirado\"}");
			assertThat(linhas(outroMestre, "painel_passe_usado")).isZero();
		}
	}

	@Test
	void ca09_14_destino_desligado_da_404_sem_o_passe_na_resposta() {
		// port: test_spec09_passe.py::test_dois_perfis_lado_destino_desligado_404
		String p = emitir(pessoal);
		try (var desligado = PaineisDeTeste.painel("ATENDIMENTO", JWT_ATENDIMENTO, PaineisDeTeste.novoBanco(), "", "")) {
			var r = trocar(desligado, p);
			assertThat(status(r)).isEqualTo(404);
			assertThat(texto(r)).doesNotContain(p);
			assertThat(linhas(desligado, "painel_passe_usado")).isZero();
			var e = chamar(desligado, "POST", "/api/auth/passe", tokenDoDono(JWT_ATENDIMENTO), null);
			assertThat(status(e)).isEqualTo(404);
		}
	}

	// --- CA09.4: reinício no mesmo arquivo SQLite ---

	private static String passeParaAtendimento(String jti) {
		return PasseBase.hs256(PasseBase.CABECALHO_HS256, "{\"sub\":\"admin\",\"iss\":\"PESSOAL\",\"aud\":\"ATENDIMENTO\",\"iat\":" + agora() + ",\"exp\":"
				+ (agora() + 60) + ",\"jti\":\"" + jti + "\"}", MASTER);
	}

	@Test
	void ca09_4_passe_usado_continua_401_depois_de_reiniciar_o_contexto_e_um_novo_da_200() {
		// port: test_spec09_passe.py::test_ca09_4_replay_depois_de_reinicio
		Path banco = PaineisDeTeste.novoBanco();
		String usado = PasseBase.hs256(PasseBase.CABECALHO_HS256, "{\"sub\":\"admin\",\"iss\":\"PESSOAL\",\"aud\":\"ATENDIMENTO\","
				+ "\"iat\":" + agora() + ",\"exp\":" + (agora() + 60) + ",\"jti\":\"jtiReinicio00000000001\"}", MASTER);
		try (var antes = PaineisDeTeste.painel("ATENDIMENTO", JWT_ATENDIMENTO, banco, MASTER, URL_PESSOAL)) {
			assertThat(status(trocar(antes, usado))).isEqualTo(200);
		}
		try (var depois = PaineisDeTeste.painel("ATENDIMENTO", JWT_ATENDIMENTO, banco, MASTER, URL_PESSOAL)) {
			var r = trocar(depois, usado);
			assertThat(status(r)).isEqualTo(401);
			assertThat(texto(r)).isEqualTo("{\"detail\":\"Passe inválido ou expirado\"}");
			String novo = PasseBase.hs256(PasseBase.CABECALHO_HS256, "{\"sub\":\"admin\",\"iss\":\"PESSOAL\",\"aud\":\"ATENDIMENTO\","
					+ "\"iat\":" + agora() + ",\"exp\":" + (agora() + 60) + ",\"jti\":\"jtiReinicio00000000002\"}", MASTER);
			assertThat(status(trocar(depois, novo))).isEqualTo(200);
			assertThat(linhas(depois, "painel_passe_usado")).isEqualTo(2);
		}
	}

	@Test
	void ca09_4_dois_contextos_no_mesmo_arquivo_dividem_o_anti_replay() {
		// o Python e o Java no mesmo SQLite (D5): aqui, dois contextos Java no mesmo arquivo
		Path banco = PaineisDeTeste.novoBanco();
		String p = passeParaAtendimento("jtiDivididoNoArquivo001");
		try (var a = PaineisDeTeste.painel("ATENDIMENTO", JWT_ATENDIMENTO, banco, MASTER, URL_PESSOAL);
				var b = PaineisDeTeste.painel("ATENDIMENTO", JWT_ATENDIMENTO, banco, MASTER, URL_PESSOAL)) {
			assertThat(status(trocar(a, p))).isEqualTo(200);
			assertThat(status(trocar(b, p))).isEqualTo(401);
			assertThat(linhas(b, "painel_passe_usado")).isOne();
		}
	}

	@Test
	void ca09_14_o_tempo_e_o_do_relogio_de_teste_nos_dois_lados() {
		long antes = linhas(atendimento, "painel_passe_usado");
		String p = emitir(pessoal);
		PaineisDeTeste.RELOGIO.avancar(Duration.ofSeconds(61));
		assertThat(status(trocar(atendimento, p))).isEqualTo(401);
		// O expurgo (D5) roda em todo trocar com corpo válido, também no recusado: as linhas de outros testes, 30 dias atrás
		// no relógio compartilhado, podem sumir; o que não pode é o jti deste passe ter sido gravado
		String jti = JSON.readTree(java.util.Base64.getUrlDecoder().decode(p.split("\\.")[1])).get("jti").asString();
		assertThat(atendimento.jdbc().sql("SELECT count(*) FROM painel_passe_usado WHERE jti = ?").param(jti).query(Long.class)
			.single()).isZero();
		assertThat(linhas(atendimento, "painel_passe_usado")).isLessThanOrEqualTo(antes);
		Map<String, Object> vazio = Map.of();
		assertThat(vazio).isEmpty();
	}
}
