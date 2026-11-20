package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA05.13 (D10): cada rota nova segue o catálogo de permissões: livre ({@code /api/status}, {@code /api/opcoes},
 * {@code /api/docs}), {@code ver} ou {@code editar} na função da rota ({@code agentes}, {@code servicos}) e, só em
 * {@code /api/agentes/{id}/conversas}, {@code conversas} {@code ver}; no ATENDIMENTO, agentes e serviços só para o dono
 * (403 {@code agentes}/{@code servicos} para usuário, mesmo com a linha gravada). Roda nos dois perfis.
 */
abstract class PermissoesDoPainelBase extends BaseDePainel {

	/** Serviço com URL de IP literal interna: o teste recusa antes de qualquer conexão (nenhum DNS, nenhuma rede). */
	private static final String URL_DO_SERVICO = "http://10.0.0.5/hook";

	private long agenteAlvo;
	private long agenteDescartavel;
	private long servicoAlvo;
	private long servicoDescartavel;

	@BeforeEach
	void semear() {
		agenteAlvo = agente("Alvo");
		agenteDescartavel = agente("Descartavel");
		servicoAlvo = servico("Alvo", URL_DO_SERVICO, "{}", 1, 0);
		servicoDescartavel = servico("Descartavel", URL_DO_SERVICO, "{}", 1, 0);
	}

	/** funcao e nivel exigidos ("livre" sem função); sucesso é o status esperado de quem pode. */
	record Rota(String metodo, String url, String corpo, String funcao, String nivel, int sucesso) {

		@Override
		public String toString() {
			return metodo + " " + url + " [" + funcao + "/" + nivel + "]";
		}
	}

	static List<Rota> todas() {
		var agente = "{\"nome\": \"Novo\", \"system_prompt\": \"p\"}";
		var agenteAlvo = "{\"nome\": \"Alvo\", \"system_prompt\": \"p2\"}";
		var servico = "{\"nome\": \"Novo\", \"webhook_url\": \"" + URL_DO_SERVICO + "\"}";
		var servicoAlvo = "{\"nome\": \"Alvo\", \"webhook_url\": \"" + URL_DO_SERVICO + "\"}";
		return List.of(
				new Rota("GET", "/api/status", null, "livre", "livre", 200),
				new Rota("GET", "/api/opcoes", null, "livre", "livre", 200),
				new Rota("GET", "/api/agentes", null, "agentes", "ver", 200),
				new Rota("GET", "/api/agentes/{a}", null, "agentes", "ver", 200),
				new Rota("POST", "/api/agentes", agente, "agentes", "editar", 201),
				new Rota("PUT", "/api/agentes/{a}", agenteAlvo, "agentes", "editar", 200),
				new Rota("DELETE", "/api/agentes/{ad}", null, "agentes", "editar", 204),
				new Rota("POST", "/api/agentes/{a}/duplicar", null, "agentes", "editar", 201),
				new Rota("GET", "/api/agentes/{a}/conversas", null, "conversas", "ver", 200),
				new Rota("GET", "/api/servicos", null, "servicos", "ver", 200),
				new Rota("GET", "/api/servicos/{s}", null, "servicos", "ver", 200),
				new Rota("POST", "/api/servicos", servico, "servicos", "editar", 201),
				new Rota("PUT", "/api/servicos/{s}", servicoAlvo, "servicos", "editar", 200),
				new Rota("DELETE", "/api/servicos/{sd}", null, "servicos", "editar", 204),
				new Rota("POST", "/api/servicos/{s}/testar", null, "servicos", "editar", 200),
				new Rota("POST", "/api/servicos/testar", "{\"webhook_url\": \"http://127.0.0.1:1/x\"}", "servicos", "editar",
						200));
	}

	static Stream<Arguments> rotas() {
		return todas().stream().map(r -> Arguments.of(r));
	}

	static Stream<Arguments> rotasComFuncao() {
		return todas().stream().filter(r -> !r.funcao().equals("livre")).map(r -> Arguments.of(r));
	}

	private MvcResult chamar(Rota rota, String token) {
		String url = rota.url().replace("{a}", "" + agenteAlvo).replace("{ad}", "" + agenteDescartavel)
			.replace("{s}", "" + servicoAlvo).replace("{sd}", "" + servicoDescartavel);
		return enviar(rota.metodo(), url, token, rota.corpo() == null ? null : rota.corpo().getBytes(java.nio.charset.StandardCharsets.UTF_8),
				rota.corpo() == null ? null : "application/json", null);
	}

	/** O que a rota exige do usuário comum neste perfil: no ATENDIMENTO, agentes e serviços nunca. */
	private boolean usuarioComumPode(Rota rota, String nivelDoUsuario) {
		if (rota.funcao().equals("livre")) {
			return true;
		}
		if (atendimento() && (rota.funcao().equals("agentes") || rota.funcao().equals("servicos"))) {
			return false;
		}
		return rota.nivel().equals("ver") || nivelDoUsuario.equals("editar");
	}

	// --- sem sessão ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca05_13_sem_token_da_401_token_ausente_e_nada_muda(Rota rota) {
		String antes = contarAgentes() + "/" + contarServicos();
		espera(chamar(rota, null), 401, AUSENTE);
		assertThat(contarAgentes() + "/" + contarServicos()).isEqualTo(antes);
		assertThat(auditoriaTodas()).as("sem sessão não grava auditoria").isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca05_13_token_ruim_expirado_ou_de_outro_segredo_da_401_invalido(Rota rota) {
		String expirado = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofSeconds(-10))), SEGREDO);
		String outroSegredo = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(Duration.ofHours(1))),
				"outro-segredo-qualquer-com-mais-de-32-bytes");
		for (String token : new String[] { "lixo", "a.b.c", expirado, outroSegredo }) {
			espera(chamar(rota, token), 401, INVALIDO);
		}
		assertThat(auditoriaTodas()).isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca05_13_usuario_inativo_da_401_mesmo_com_editar(Rota rota) {
		long inativo = criarUsuario("inativo", Map.of("agentes", "editar", "servicos", "editar", "conversas", "editar"), 1, 0, 0);
		assertThat(status(chamar(rota, tokenDoUsuario(inativo)))).isEqualTo(401);
	}

	// --- usuário sem a função ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotasComFuncao")
	void ca05_13_usuario_sem_a_funcao_da_403_com_o_nome_da_funcao_e_nada_muda(Rota rota) {
		String semNada = usuario("sem-nada");
		String outra = usuario("so-logs", Map.of("logs", "ver"));
		String antes = contarAgentes() + "/" + contarServicos();
		for (String token : new String[] { semNada, outra }) {
			espera(chamar(rota, token), 403, rota.funcao());
		}
		assertThat(contarAgentes() + "/" + contarServicos()).isEqualTo(antes);
	}

	@Test
	void ca05_13_as_rotas_livres_aceitam_usuario_sem_nenhuma_permissao() {
		String semNada = usuario("sem-nada");
		for (Rota rota : todas()) {
			if (rota.funcao().equals("livre")) {
				assertThat(status(chamar(rota, semNada))).as(rota.toString()).isEqualTo(200);
			}
		}
		assertThat(status(obter("/api/docs", semNada))).isIn(200, 404);
	}

	// --- ver e editar ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca05_13_so_ver_le_mas_as_escritas_dao_403_com_a_funcao(Rota rota) {
		String ver = usuario("so-ver", Map.of("agentes", "ver", "servicos", "ver", "conversas", "ver"));
		var r = chamar(rota, ver);
		if (usuarioComumPode(rota, "ver")) {
			assertThat(status(r)).as(texto(r)).isEqualTo(rota.sucesso());
		}
		else {
			espera(r, 403, rota.funcao());
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca05_13_editar_passa_em_tudo_menos_no_atendimento_onde_agentes_e_servicos_sao_so_do_dono(Rota rota) {
		String editor = usuario("editor", Map.of("agentes", "editar", "servicos", "editar", "conversas", "editar"));
		var r = chamar(rota, editor);
		if (usuarioComumPode(rota, "editar")) {
			assertThat(status(r)).as(texto(r)).isEqualTo(rota.sucesso());
		}
		else {
			espera(r, 403, rota.funcao());
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca05_13_o_dono_passa_em_todas_nos_dois_perfis(Rota rota) {
		var r = chamar(rota, tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(rota.sucesso());
	}

	@Test
	void ca05_13_conversas_ver_basta_para_as_conversas_do_agente_e_agentes_editar_nao_substitui() {
		var rota = todas().stream().filter(r -> r.url().endsWith("/conversas")).findFirst().orElseThrow();
		assertThat(status(chamar(rota, usuario("so-conversas", Map.of("conversas", "ver"))))).isEqualTo(200);
		espera(chamar(rota, usuario("so-agentes", Map.of("agentes", "editar"))), 403, "conversas");
	}

	@Test
	void ca05_13_a_lista_de_rotas_cobre_as_16_rotas_novas_menos_integracao() {
		assertThat(todas()).hasSize(16);
		var vistas = new ArrayList<String>();
		todas().forEach(r -> vistas.add(r.metodo() + " " + r.url().replaceAll("\\{[a-z]+}", "{id}")));
		assertThat(vistas).doesNotHaveDuplicates();
	}
}
