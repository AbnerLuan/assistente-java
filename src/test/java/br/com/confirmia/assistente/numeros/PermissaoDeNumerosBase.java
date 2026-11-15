package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA02.1: as 7 rotas exigem o token e a função {@code numeros}: GETs com {@code ver}, escritas com {@code editar}.
 * Roda nos dois perfis (as subclasses trocam o perfil do contexto).
 */
abstract class PermissaoDeNumerosBase extends NumerosComEvolution {

	private static final String AUSENTE = "Token ausente: faça login em /api/auth/login";
	private static final String INVALIDO = "Token inválido ou expirado";

	/** método, url (com {id} e {inst}), corpo (com {inst}) */
	static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> rotas() {
		return listaDeRotas().stream().map(r -> org.junit.jupiter.params.provider.Arguments.of((Object) r));
	}

	static List<Object[]> listaDeRotas() {
		return List.of(
				new Object[] { "GET", "/api/numeros", null },
				new Object[] { "POST", "/api/numeros", "{\"instancia\":\"{inst}\",\"apelido\":\"Novo\"}" },
				new Object[] { "PATCH", "/api/numeros/{id}", "{\"apelido\":\"Outro nome\"}" },
				new Object[] { "DELETE", "/api/numeros/{id}", null },
				new Object[] { "POST", "/api/numeros/{id}/sincronizar-webhook", null },
				new Object[] { "GET", "/api/numeros/{id}/status", null },
				new Object[] { "POST", "/api/numeros/{id}/desconectar", null });
	}

	private long alvo;

	private void prepararAlvo() {
		alvo = semearNumero(inst("alvo"));
		evo.instancia(inst("alvo"), "open", JID_DO_BOT);
	}

	private MvcResult chamarRota(Object[] rota, String token) {
		String url = ((String) rota[1]).replace("{id}", String.valueOf(alvo));
		String corpo = rota[2] == null ? null : ((String) rota[2]).replace("{inst}", inst("novo"));
		return enviar((String) rota[0], url, token, corpo);
	}

	private void nadaMudou(List<Map<String, Object>> antes) {
		assertThat(todosOsNumeros()).isEqualTo(antes);
		assertThat(evo.pedidos()).as("nenhum pedido à Evolution").isEmpty();
	}

	@ParameterizedTest
	@MethodSource("rotas")
	void ca02_1_sem_token_da_401_token_ausente_e_nao_toca_nada(Object[] rota) {
		prepararAlvo();
		var antes = todosOsNumeros();
		var r = chamarRota(rota, null);
		assertThat(status(r)).isEqualTo(401);
		assertThat(corpo(r).get("detail").asString()).isEqualTo(AUSENTE);
		nadaMudou(antes);
		// port: test_api_numeros_sem_token_401
	}

	@ParameterizedTest
	@MethodSource("rotas")
	void ca02_1_token_ruim_expirado_ou_de_outro_segredo_da_401_invalido(Object[] rota) {
		prepararAlvo();
		var antes = todosOsNumeros();
		String expirado = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofSeconds(-10))), SEGREDO);
		String outroSegredo = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofHours(1))),
				"outro-segredo-qualquer-com-mais-de-32-bytes");
		for (String token : new String[] { "lixo", "a.b.c", expirado, outroSegredo }) {
			var r = chamarRota(rota, token);
			assertThat(status(r)).as(token).isEqualTo(401);
			assertThat(corpo(r).get("detail").asString()).isEqualTo(INVALIDO);
		}
		nadaMudou(antes);
		// port: test_rotas_sem_token_401_sem_evolution, test_rotas_token_expirado_e_alg_none_401
	}

	@ParameterizedTest
	@MethodSource("rotas")
	void ca02_1_usuario_sem_a_funcao_numeros_da_403_numeros(Object[] rota) {
		prepararAlvo();
		long semNada = criarUsuario("sem-nada", Map.of());
		long outraFuncao = criarUsuario("so-logs", Map.of("logs", "ver"));
		var antes = todosOsNumeros();
		for (long id : new long[] { semNada, outraFuncao }) {
			var r = chamarRota(rota, tokenDoUsuario(id));
			espera(r, 403, "numeros");
		}
		nadaMudou(antes);
	}

	@ParameterizedTest
	@MethodSource("rotas")
	void ca02_1_so_ver_le_mas_as_escritas_dao_403_numeros(Object[] rota) {
		prepararAlvo();
		long id = criarUsuario("so-ver", Map.of("numeros", "ver"));
		var antes = todosOsNumeros();
		var r = chamarRota(rota, tokenDoUsuario(id));
		boolean leitura = rota[0].equals("GET");
		if (leitura) {
			assertThat(status(r)).as(texto(r)).isEqualTo(200);
		}
		else {
			espera(r, 403, "numeros");
			nadaMudou(antes);
		}
	}

	@Test
	void ca02_1_editar_e_o_dono_passam_nas_7_rotas() {
		for (String quem : new String[] { "editar", "dono" }) {
			evo.zerar();
			jdbc.sql("DELETE FROM numero WHERE principal = 0").update();
			prepararAlvo();
			String token = quem.equals("dono") ? tokenDoDono()
					: tokenDoUsuario(criarUsuario("editor-" + System.nanoTime(), Map.of("numeros", "editar")));
			var codigos = new java.util.ArrayList<Integer>();
			for (Object[] rota : listaDeRotas()) {
				// o DELETE vai por último (a ordem da lista tem o DELETE no meio): cuidado abaixo
				if (rota[0].equals("DELETE")) {
					continue;
				}
				codigos.add(status(chamarRota(rota, token)));
			}
			codigos.add(status(chamarRota(listaDeRotas().get(3), token)));
			assertThat(codigos).as(quem).containsExactly(200, 201, 200, 200, 200, 200, 200);
		}
	}

	@Test
	void ca02_1_usuario_inativo_da_401_mesmo_com_editar() {
		prepararAlvo();
		long inativo = criarUsuario("inativo", Map.of("numeros", "editar"), 1, 0, 0);
		assertThat(status(chamarRota(listaDeRotas().getFirst(), tokenDoUsuario(inativo)))).isEqualTo(401);
	}
}
