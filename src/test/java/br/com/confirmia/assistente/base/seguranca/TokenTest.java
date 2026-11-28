package br.com.confirmia.assistente.base.seguranca;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** CA01.1: o checar_token do Python. Porta o ca30_8_sem_token_token_ruim_ou_expirado_401 e o do usuário inativo. */
class TokenTest extends TesteBase {

	private static final String AUSENTE = "Token ausente: faça login em /api/auth/login";
	private static final String INVALIDO = "Token inválido ou expirado";

	private void esperar401(MvcResult r, String detalhe) {
		assertThat(status(r)).isEqualTo(401);
		assertThat(corpo(r).get("detail").asString()).isEqualTo(detalhe);
		assertThat(r.getResponse().getHeader("WWW-Authenticate")).isEqualTo("Bearer");
	}

	private MvcResult comCabecalho(String rota, String authorization) {
		var b = pedido(rota, null);
		if (authorization != null) {
			b.header("Authorization", authorization);
		}
		return chamar(b);
	}

	@ParameterizedTest
	@ValueSource(strings = {"/api/logs", "/api/logs/origens"})
	void ca01_1_sem_header_ou_esquema_diferente_de_bearer_da_401_token_ausente(String rota) {
		esperar401(comCabecalho(rota, null), AUSENTE);
		esperar401(comCabecalho(rota, ""), AUSENTE);
		esperar401(comCabecalho(rota, "Basic abc"), AUSENTE);
		esperar401(comCabecalho(rota, "Bearer"), AUSENTE);
		esperar401(comCabecalho(rota, "Bearer   "), AUSENTE);
		esperar401(comCabecalho(rota, tokenDoDono()), AUSENTE); // sem o esquema
	}

	@Test
	void ca01_1_esquema_bearer_vale_em_qualquer_caixa() {
		assertThat(status(comCabecalho("/api/logs", "bEaReR " + tokenDoDono()))).isEqualTo(200);
	}

	@ParameterizedTest
	@ValueSource(strings = {"/api/logs", "/api/logs/origens"})
	void ca01_1_token_ruim_da_401_invalido_com_www_authenticate(String rota) {
		esperar401(chamar(pedido(rota, "lixo")), INVALIDO);
		esperar401(chamar(pedido(rota, "a.b.c")), INVALIDO);
		esperar401(chamar(pedido(rota, "")), AUSENTE);
	}

	@Test
	void ca01_1_assinatura_errada() {
		var token = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofHours(1))),
				"outro-segredo-qualquer-com-mais-de-32-chars!!");
		esperar401(pegar(token), INVALIDO);
	}

	@Test
	void ca01_1_alg_diferente_de_hs256_inclusive_none() {
		String corpo = payload("\"admin\"", null, expiraEm(Duration.ofHours(1)));
		esperar401(pegar(assinar("{\"alg\":\"HS512\",\"typ\":\"JWT\"}", corpo, SEGREDO)), INVALIDO);
		esperar401(pegar(assinar("{\"alg\":\"none\",\"typ\":\"JWT\"}", corpo, SEGREDO)), INVALIDO);
		esperar401(pegar(assinar("{\"alg\":\"None\"}", corpo, SEGREDO)), INVALIDO);
		esperar401(pegar(assinar("{\"typ\":\"JWT\"}", corpo, SEGREDO)), INVALIDO);
		// alg none de verdade: sem assinatura
		var semAssinatura = java.util.Base64.getUrlEncoder().withoutPadding()
				.encodeToString("{\"alg\":\"none\"}".getBytes()) + "."
				+ java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(corpo.getBytes()) + ".";
		esperar401(pegar(semAssinatura), INVALIDO);
	}

	@Test
	void ca01_1_exp_vencido_ausente_ou_invalido() {
		esperar401(pegar(assinar(CABECALHO, payload("\"e:1\"", "1", expiraEm(Duration.ofSeconds(-5))), SEGREDO)),
				INVALIDO);
		// no PyJWT, exp igual a agora já venceu
		esperar401(pegar(assinar(CABECALHO, payload("\"e:1\"", "1", expiraEm(Duration.ZERO)), SEGREDO)), INVALIDO);
		esperar401(pegar(assinar(CABECALHO, payload("\"e:1\"", "1", null), SEGREDO)), INVALIDO);
		esperar401(pegar(assinar(CABECALHO, "{\"sub\":\"e:1\",\"v\":1,\"exp\":\"amanha\"}", SEGREDO)), INVALIDO);
		esperar401(pegar(assinar(CABECALHO, "{\"sub\":\"e:1\",\"v\":1,\"exp\":true}", SEGREDO)), INVALIDO);
		// vale por um segundo a mais
		assertThat(status(pegar(assinar(CABECALHO, payload("\"e:1\"", "1", expiraEm(Duration.ofSeconds(1))), SEGREDO))))
				.isEqualTo(200);
	}

	@Test
	void ca01_1_token_expira_quando_o_relogio_avanca() {
		String token = tokenDoDono();
		assertThat(status(pegar(token))).isEqualTo(200);
		relogio.avancar(Duration.ofHours(2));
		esperar401(pegar(token), INVALIDO);
	}

	@Test
	void ca01_1_sub_ausente_ou_fora_do_padrao() {
		long exp = expiraEm(Duration.ofHours(1));
		esperar401(pegar(assinar(CABECALHO, payload(null, "1", exp), SEGREDO)), INVALIDO);
		for (String sub : new String[]{"\"ADMIN\"", "\"root\"", "\"u:0\"", "\"u:01\"", "\"u:abc\"", "\"u:\"",
				"\"u:1234567890123456789\"", "\"x:1\"", "\" u:1\"", "\"u:1 \"", "\"u:1\\n\"", "\"\"", "1", "true", "null",
				"[\"admin\"]", "{\"a\":1}"}) {
			esperar401(pegar(assinar(CABECALHO, payload(sub, "1", exp), SEGREDO)), INVALIDO);
		}
	}

	@Test
	void ca01_1_v_ausente_booleano_ou_diferente_da_versao_da_sessao() {
		long id = usuarioComLogs("ana");
		long exp = expiraEm(Duration.ofHours(1));
		assertThat(status(pegar(tokenDoUsuario(id, 1)))).isEqualTo(200);
		for (String v : new String[]{null, "true", "false", "2", "0", "-1", "\"1\"", "1.0", "1.5", "null", "[1]",
				"99999999999999999999"}) {
			esperar401(pegar(assinar(CABECALHO, payload("\"u:" + id + "\"", v, exp), SEGREDO)), INVALIDO);
		}
	}

	@Test
	void ca01_1_v_true_nao_vale_nem_como_versao_1() {
		// O caso clássico: o True do PyJWT passaria por int
		long id = usuarioComLogs("ana");
		assertThat(jdbc.sql("SELECT versao_sessao FROM painel_usuario WHERE id = ?").param(id).query(Long.class)
				.single()).isEqualTo(1L);
		esperar401(pegar(assinar(CABECALHO, payload("\"u:" + id + "\"", "true", expiraEm(Duration.ofHours(1))), SEGREDO)),
				INVALIDO);
	}

	@Test
	void ca01_1_versao_antiga_do_usuario_derrubado_da_401() {
		long id = criarUsuario("comlogs2", Map.of("logs", "ver"), 2, 1, 0);
		esperar401(pegar(tokenDoUsuario(id, 1)), INVALIDO);
		assertThat(status(pegar(tokenDoUsuario(id, 2)))).isEqualTo(200);
	}

	@Test
	void ca01_1_usuario_inexistente_ou_inativo() {
		esperar401(pegar(tokenDoUsuario(4242)), INVALIDO);
		long inativo = criarUsuario("inativo", Map.of("logs", "ver"), 1, 0, 0);
		esperar401(pegar(tokenDoUsuario(inativo)), INVALIDO);
	}

	@Test
	void ca01_1_sub_do_dono_da_equipe_passa() {
		var r = pegar(tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).toString()).isEqualTo("{\"itens\":[],\"proximo\":null}");
	}

	@Test
	void cax2_sub_admin_de_antes_da_f4_da_401() {
		String antigo = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(java.time.Duration.ofHours(1))), SEGREDO);
		esperar401(pegar(antigo), INVALIDO);
	}

	@Test
	void ca01_1_o_erro_nao_vaza_o_token_nem_o_segredo() {
		var r = pegar("lixo-que-nao-pode-voltar");
		assertThat(texto(r)).doesNotContain("lixo-que-nao-pode-voltar").doesNotContain(SEGREDO);
	}

	@Test
	void ca01_1_401_vem_antes_do_422() {
		esperar401(pegar("lixo", "limite", "0"), INVALIDO);
	}
}
