package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** CA07.22: as 3 rotas pedem numeros editar (inclusive o GET /qr), 401 sem token, e a auditoria com o status real. */
class PermissoesEAuditoriaDaConexaoTest extends BaseDeConexao {

	private static final String AUSENTE = "Token ausente: faça login em /api/auth/login";
	private static final String INVALIDO = "Token inválido ou expirado";

	// port: test_achado_qr_* (test_spec13_permissoes.py:363-382)
	@Test
	void ca07_22_usuario_so_com_ver_recebe_403_numeros_no_qr_sem_pedido_e_sem_mudar_o_status() {
		long b = numero("b", "close");
		long ver = criarUsuario("so-ver", Map.of("numeros", "ver"));
		var antes = todosOsNumeros();
		var r = enviar("GET", "/api/numeros/" + b + "/qr", tokenDoUsuario(ver), null);
		espera(r, 403, "numeros");
		assertThat(evo.pedidos()).isEmpty();
		assertThat(todosOsNumeros()).isEqualTo(antes);
		assertThat(statusDe(b)).isEqualTo("desconhecido");
		assertThat(estado.pareamentoDe(b)).isEmpty();
	}

	@Test
	void ca07_22_so_ver_tambem_leva_403_em_reconectar_e_conectar_novo() {
		long b = numero("b", "close");
		long ver = criarUsuario("so-ver", Map.of("numeros", "ver"));
		espera(enviar("POST", "/api/numeros/" + b + "/reconectar", tokenDoUsuario(ver), null), 403, "numeros");
		espera(enviar("POST", "/api/numeros/conectar-novo", tokenDoUsuario(ver),
				corpoJson("instancia", "joao-vendas", "apelido", "J")), 403, "numeros");
		assertThat(evo.pedidos()).isEmpty();
		assertThat(linha("joao-vendas")).isNull();
	}

	@Test
	void ca07_22_sem_a_funcao_numeros_da_403_nas_tres_rotas() {
		long b = numero("b", "close");
		long nada = criarUsuario("sem-nada", Map.of());
		long outra = criarUsuario("so-logs", Map.of("logs", "ver"));
		for (long u : new long[]{nada, outra}) {
			espera(enviar("GET", "/api/numeros/" + b + "/qr", tokenDoUsuario(u), null), 403, "numeros");
			espera(enviar("POST", "/api/numeros/" + b + "/reconectar", tokenDoUsuario(u), null), 403, "numeros");
			espera(enviar("POST", "/api/numeros/conectar-novo", tokenDoUsuario(u),
					corpoJson("instancia", "joao-vendas", "apelido", "J")), 403, "numeros");
		}
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca07_22_editar_e_o_dono_passam_nas_tres_rotas() {
		long editor = criarUsuario("editor", Map.of("numeros", "editar"));
		for (String quem : new String[]{"editar", "dono"}) {
			String token = quem.equals("dono") ? tokenDoDono() : tokenDoUsuario(editor);
			long b = numero("b-" + quem.charAt(0), "close");
			assertThat(status(enviar("GET", "/api/numeros/" + b + "/qr", token, null))).as(quem).isEqualTo(200);
			assertThat(status(enviar("POST", "/api/numeros/" + b + "/reconectar", token, null))).as(quem).isEqualTo(200);
			assertThat(status(enviar("POST", "/api/numeros/conectar-novo", token,
					corpoJson("instancia", "novo-" + quem.charAt(0), "apelido", "N")))).as(quem).isEqualTo(201);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"GET:/api/numeros/1/qr", "POST:/api/numeros/1/reconectar"})
	void ca07_22_sem_token_da_401_token_ausente_e_nao_toca_a_evolution(String rota) {
		String[] p = rota.split(":");
		var r = enviar(p[0], p[1], null, null);
		espera(r, 401, AUSENTE);
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca07_22_conectar_novo_sem_token_da_401_e_token_ruim_da_401_invalido() {
		espera(enviar("POST", "/api/numeros/conectar-novo", null, corpoJson("instancia", "x", "apelido", "X")), 401, AUSENTE);
		for (String ruim : new String[]{"lixo", "a.b.c"}) {
			espera(enviar("POST", "/api/numeros/conectar-novo", ruim, corpoJson("instancia", "x", "apelido", "X")), 401, INVALIDO);
		}
		for (String ruim : new String[]{"lixo", "a.b.c"}) {
			espera(enviar("GET", "/api/numeros/1/qr", ruim, null), 401, INVALIDO);
			espera(enviar("POST", "/api/numeros/1/reconectar", ruim, null), 401, INVALIDO);
		}
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca07_22_usuario_inativo_ou_de_sessao_derrubada_da_401() {
		long inativo = criarUsuario("inativo", Map.of("numeros", "editar"), 1, 0, 0);
		assertThat(status(enviar("GET", "/api/numeros/1/qr", tokenDoUsuario(inativo), null))).isEqualTo(401);
		long velho = criarUsuario("velho", Map.of("numeros", "editar"), 2, 1, 0);
		assertThat(status(enviar("GET", "/api/numeros/1/qr", tokenDoUsuario(velho, 1), null))).isEqualTo(401);
		assertThat(evo.pedidos()).isEmpty();
	}

	// ---------------------------------------------------------------- auditoria

	@Test
	void ca07_22_conectar_novo_e_reconectar_gravam_uma_linha_com_o_status_real_e_o_qr_nao_vai_junto() {
		long b = numero("b", "close");
		assertThat(status(conectarNovo("joao-vendas", "J"))).isEqualTo(201);
		assertThat(status(conectarNovo("joao-vendas", "J"))).isEqualTo(409);
		assertThat(status(post("/api/numeros/conectar-novo", corpoJson("instancia", "x y", "apelido", "A")))).isEqualTo(422);
		evo.falhar("fetch", "500");
		assertThat(status(conectarNovo("c", "C"))).isEqualTo(502);
		evo.zerar();
		evo.instancia("b", "close", null);
		evo.falhar("state", "500"); // o reconectar nao usa o fetch
		assertThat(status(reconectar(b))).isEqualTo(502);
		evo.zerar();
		evo.instancia("b", "close", null);
		assertThat(status(reconectar(b))).isEqualTo(200);
		var l = auditoriaDeNumeros();
		assertThat(l).extracting(x -> x.get("metodo")).containsOnly("POST");
		assertThat(l).extracting(x -> x.get("rota")).containsExactly("/api/numeros/conectar-novo", "/api/numeros/conectar-novo",
				"/api/numeros/conectar-novo", "/api/numeros/conectar-novo", "/api/numeros/{id}/reconectar",
				"/api/numeros/{id}/reconectar");
		assertThat(l).extracting(x -> x.get("status")).containsExactly(201L, 409L, 422L, 502L, 502L, 200L);
		assertThat(l).extracting(x -> x.get("alvo")).containsExactly(null, null, null, null, "{\"id\": " + b + "}",
				"{\"id\": " + b + "}");
	}

	@Test
	void ca07_22_o_get_qr_nao_grava_auditoria() {
		long b = numero("b", "close");
		assertThat(status(qr(b))).isEqualTo(200);
		assertThat(status(qr(b))).isEqualTo(200);
		assertThat(connects()).isEqualTo(1);
		assertThat(auditoriaDeNumeros()).isEmpty();
	}

	@Test
	void ca07_22_so_ver_com_corpo_json_invalido_no_conectar_novo_da_403_antes_do_corpo_e_audita_403() {
		long ver = criarUsuario("so-ver", Map.of("numeros", "ver"));
		var r = chamar(MockMvcRequestBuilders.post("/api/numeros/conectar-novo")
				.header("Authorization", "Bearer " + tokenDoUsuario(ver)).contentType(MediaType.APPLICATION_JSON)
				.content("{".getBytes(StandardCharsets.UTF_8)));
		// FI-1, regra 4: permissão antes do corpo
		assertThat(status(r)).isEqualTo(403);
		assertThat(auditoriaDeNumeros()).hasSize(1);
		assertThat(auditoriaDeNumeros().getFirst().get("status")).isEqualTo(403L);
		assertThat(evo.pedidos()).isEmpty();
	}

	// ---------------------------------------------------------------- herdados (D16 / CA07.23)

	@Test
	void ca07_23_json_invalido_sem_token_no_conectar_novo_da_401_antes_do_corpo_e_sem_auditoria() {
		var r = chamar(MockMvcRequestBuilders.post("/api/numeros/conectar-novo").contentType(MediaType.APPLICATION_JSON)
				.content("{".getBytes(StandardCharsets.UTF_8)));
		// FI-1, regra 4: token antes do corpo
		assertThat(status(r)).isEqualTo(401);
		assertThat(auditoriaDeNumeros()).isEmpty();
	}

	@Test
	void ca07_23_corpo_acima_de_1_mib_da_413_no_conectar_novo_sem_ler_nem_chamar_a_evolution() {
		byte[] enorme = ("{\"instancia\":\"x\",\"apelido\":\"" + "a".repeat(1_048_576 + 10) + "\"}").getBytes(StandardCharsets.UTF_8);
		var r = chamar(MockMvcRequestBuilders.post("/api/numeros/conectar-novo")
				.header("Authorization", "Bearer " + tokenDoDono()).contentType(MediaType.APPLICATION_JSON).content(enorme));
		assertThat(status(r)).isEqualTo(413);
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca07_23_utf8_invalido_no_corpo_do_conectar_novo_da_400() {
		byte[] ruim = new byte[]{'{', '"', 'a', '"', ':', '"', (byte) 0xff, (byte) 0xfe, '"', '}'};
		var r = chamar(MockMvcRequestBuilders.post("/api/numeros/conectar-novo")
				.header("Authorization", "Bearer " + tokenDoDono()).contentType(MediaType.APPLICATION_JSON).content(ruim));
		assertThat(status(r)).as(texto(r)).isEqualTo(400);
		assertThat(evo.pedidos()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "9223372036854775808", "abc", "1.5", "99999999999999999999999"})
	void ca07_23_id_do_caminho_fora_de_1_a_2_63_menos_1_da_422_em_qr_e_reconectar(String id) {
		var a = enviar("GET", "/api/numeros/" + id + "/qr", tokenDoDono(), null);
		var b = enviar("POST", "/api/numeros/" + id + "/reconectar", tokenDoDono(), null);
		for (var r : new org.springframework.test.web.servlet.MvcResult[]{a, b}) {
			assertThat(status(r)).as(id + ": " + texto(r)).isEqualTo(422);
			assertThat(corpo(r).get("detail").isArray()).isTrue();
		}
		assertThat(evo.pedidos()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"1", "9223372036854775807"})
	void ca07_23_id_nos_limites_dentro_do_contrato_da_404_e_nao_422(String id) {
		jdbc.sql("DELETE FROM numero").update();
		espera(enviar("GET", "/api/numeros/" + id + "/qr", tokenDoDono(), null), 404, "Número não encontrado");
		espera(enviar("POST", "/api/numeros/" + id + "/reconectar", tokenDoDono(), null), 404, "Número não encontrado");
		assertThat(evo.pedidos()).isEmpty();
	}
}
