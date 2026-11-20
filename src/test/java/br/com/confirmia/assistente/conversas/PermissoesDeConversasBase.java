package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.charset.StandardCharsets;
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
 * CA06.17 (permissões): cada uma das 17 rotas de conversas e as de custos e admins segue o catálogo. Leituras de conversas
 * pedem {@code conversas} ver e escritas {@code conversas} editar; {@code custos} é ver; {@code admins_whatsapp} é ver ou
 * editar; no ATENDIMENTO, {@code custos} e {@code admins_whatsapp} são só do dono (403 com o nome da função para usuário,
 * mesmo com a linha gravada, D13) e o usuário com {@code conversas} editar recebe 403 {@code master} em
 * {@code POST /api/conversas} e {@code PUT /api/conversas/{id}/destino}. Sem token dá 401. Roda nos dois perfis.
 */
abstract class PermissoesDeConversasBase extends BaseDeConversas {

	private static final String NOVO_ADMIN = "5521977770000";

	private long alvo;
	private long descartavel;
	private long fato;

	@BeforeEach
	void semear() {
		destino();
		alvo = novaConversa(JID_A);
		descartavel = novaConversa(JID_B);
		fato = fato(alvo, "fato", "manual");
		sql("INSERT INTO admin (jid, criado_em) VALUES (?, '2026-10-01T09:00:00')", NOVO_ADMIN + "@s.whatsapp.net");
	}

	record Rota(String metodo, String url, String corpo, String funcao, String nivel, int sucesso) {

		@Override
		public String toString() {
			return metodo + " " + url + " [" + funcao + "/" + nivel + "]";
		}
	}

	static List<Rota> todas() {
		var r = new ArrayList<Rota>();
		r.add(new Rota("GET", "/api/conversas", null, "conversas", "ver", 200));
		r.add(new Rota("GET", "/api/conversas/{c}", null, "conversas", "ver", 200));
		r.add(new Rota("POST", "/api/conversas", "cadastro", "conversas", "editar", 201));
		r.add(new Rota("PUT", "/api/conversas/{c}", "{\"apelido\": \"Novo\"}", "conversas", "editar", 200));
		r.add(new Rota("DELETE", "/api/conversas/{cd}", null, "conversas", "editar", 204));
		r.add(new Rota("PUT", "/api/conversas/{c}/destino", "destino", "conversas", "editar", 200));
		r.add(new Rota("POST", "/api/conversas/{c}/limpar", null, "conversas", "editar", 200));
		r.add(new Rota("GET", "/api/conversas/{c}/mensagens", null, "conversas", "ver", 200));
		r.add(new Rota("GET", "/api/conversas/{c}/fatos", null, "conversas", "ver", 200));
		r.add(new Rota("POST", "/api/conversas/{c}/fatos", "{\"texto\": \"novo\"}", "conversas", "editar", 201));
		r.add(new Rota("DELETE", "/api/conversas/{c}/fatos/{f}", null, "conversas", "editar", 204));
		r.add(new Rota("GET", "/api/conversas/{c}/perfil", null, "conversas", "ver", 200));
		r.add(new Rota("PUT", "/api/conversas/{c}/perfil", "{\"conteudo_md\": \"p\"}", "conversas", "editar", 200));
		r.add(new Rota("GET", "/api/conversas/{c}/resumo", null, "conversas", "ver", 200));
		r.add(new Rota("PUT", "/api/conversas/{c}/resumo", "{\"resumo\": \"r\"}", "conversas", "editar", 200));
		r.add(new Rota("DELETE", "/api/conversas/{c}/resumo", null, "conversas", "editar", 204));
		r.add(new Rota("GET", "/api/conversas/{c}/custos", null, "conversas", "ver", 200));
		r.add(new Rota("GET", "/api/custos", null, "custos", "ver", 200));
		r.add(new Rota("GET", "/api/admins", null, "admins_whatsapp", "ver", 200));
		r.add(new Rota("POST", "/api/admins", "{\"jid\": \"5521977771111\"}", "admins_whatsapp", "editar", 201));
		r.add(new Rota("DELETE", "/api/admins/" + NOVO_ADMIN, null, "admins_whatsapp", "editar", 204));
		return r;
	}

	static Stream<Arguments> rotas() {
		return todas().stream().map(Arguments::of);
	}

	private String corpoDe(Rota rota) {
		if (rota.corpo() == null) {
			return null;
		}
		return switch (rota.corpo()) {
			case "cadastro" -> paraJson(corpoDeConversa("5511900000099@s.whatsapp.net"));
			case "destino" -> paraJson(corpoDeDestino());
			default -> rota.corpo();
		};
	}

	private MvcResult chamar(Rota rota, String token) {
		String url = rota.url().replace("{cd}", "" + descartavel).replace("{c}", "" + alvo).replace("{f}", "" + fato);
		String corpo = corpoDe(rota);
		return enviar(rota.metodo(), url, token, corpo == null ? null : corpo.getBytes(StandardCharsets.UTF_8),
				corpo == null ? null : "application/json", null);
	}

	private String estado() {
		return contarConversas() + "/" + contar("SELECT count(*) FROM fato") + "/" + contar("SELECT count(*) FROM admin") + "/"
				+ conversaNoBanco(alvo) + "/" + contar("SELECT count(*) FROM perfil");
	}

	/** O 403 que o usuário comum recebe, ou null se a rota passa para ele neste perfil. */
	private String barradoPara(Rota rota, String nivelDoUsuario) {
		boolean soDoDono = atendimento() && (rota.funcao().equals("custos") || rota.funcao().equals("admins_whatsapp"));
		if (soDoDono) {
			return rota.funcao();
		}
		if (rota.nivel().equals("editar") && !nivelDoUsuario.equals("editar")) {
			return rota.funcao();
		}
		if (atendimento() && rota.funcao().equals("conversas") && ((rota.metodo().equals("POST") && rota.url().equals("/api/conversas"))
				|| rota.url().endsWith("/destino"))) {
			return "master";
		}
		return null;
	}

	private Map<String, String> concedeTudo(String nivel) {
		return Map.of("conversas", nivel, "custos", "ver", "admins_whatsapp", nivel);
	}

	// --- sem sessão ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca06_17_sem_token_da_401_token_ausente_e_nada_muda(Rota rota) {
		String antes = estado();
		espera(chamar(rota, null), 401, AUSENTE);
		assertThat(estado()).isEqualTo(antes);
		assertThat(auditoriaTodas()).as("sem sessão não grava auditoria").isEmpty();
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca06_17_token_ruim_expirado_ou_de_outro_segredo_da_401_invalido(Rota rota) {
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
	void ca06_17_usuario_inativo_da_401_mesmo_com_editar_em_tudo(Rota rota) {
		long inativo = criarUsuario("inativo", concedeTudo("editar"), 1, 0, 0);
		assertThat(status(chamar(rota, tokenDoUsuario(inativo)))).isEqualTo(401);
	}

	// --- sem a função ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca06_17_usuario_sem_a_funcao_da_403_com_o_nome_da_funcao_e_nada_muda(Rota rota) {
		String semNada = usuario("sem-nada");
		String outra = usuario("so-logs", Map.of("logs", "ver"));
		String antes = estado();
		for (String token : new String[] { semNada, outra }) {
			espera(chamar(rota, token), 403, rota.funcao());
		}
		assertThat(estado()).isEqualTo(antes);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca06_17_so_a_funcao_de_outra_rota_nao_serve_conversas_nao_da_custos_nem_admins(Rota rota) {
		String usuario = usuario("so-uma", Map.of(rota.funcao().equals("conversas") ? "custos" : "conversas", "editar"));
		espera(chamar(rota, usuario), 403, rota.funcao());
	}

	// --- ver e editar ---

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca06_17_so_ver_le_mas_as_escritas_dao_403_com_a_funcao(Rota rota) {
		String ver = usuario("so-ver", concedeTudo("ver"));
		var r = chamar(rota, ver);
		String barrado = barradoPara(rota, "ver");
		if (barrado == null) {
			assertThat(status(r)).as(texto(r)).isEqualTo(rota.sucesso());
		}
		else {
			espera(r, 403, barrado);
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca06_17_editar_passa_em_tudo_menos_no_atendimento_onde_custos_admins_cadastro_e_destino_sao_so_do_dono(Rota rota) {
		String editor = usuario("editor", concedeTudo("editar"));
		var r = chamar(rota, editor);
		String barrado = barradoPara(rota, "editar");
		if (barrado == null) {
			assertThat(status(r)).as(texto(r)).isEqualTo(rota.sucesso());
		}
		else {
			espera(r, 403, barrado);
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca06_17_o_dono_passa_em_todas_nos_dois_perfis(Rota rota) {
		var r = chamar(rota, tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(rota.sucesso());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("rotas")
	void ca06_17_o_403_vem_antes_do_404_e_do_422_do_recurso(Rota rota) {
		assumeTrue(rota.url().contains("{c}") || rota.url().contains("{cd}"), "só as rotas com {id} de conversa");
		String url = rota.url().replace("{cd}", "987654").replace("{c}", "987654").replace("{f}", "1");
		String corpo = rota.corpo() == null ? null : "{}";
		var r = enviar(rota.metodo(), url, usuario("sem-nada"), corpo == null ? null : corpo.getBytes(StandardCharsets.UTF_8),
				corpo == null ? null : "application/json", null);
		espera(r, 403, "conversas");
	}

	// --- casos pontuais ---

	@Test
	void ca06_17_admins_ver_nao_escreve_e_admins_editar_le_e_escreve_no_pessoal() {
		assumeTrue(!atendimento(), "só no PESSOAL");
		String ver = usuario("admin-ver", Map.of("admins_whatsapp", "ver"));
		assertThat(status(obter("/api/admins", ver))).isEqualTo(200);
		espera(json("POST", "/api/admins", ver, "{\"jid\": \"5521977771111\"}"), 403, "admins_whatsapp");
		espera(apagar("/api/admins/" + NOVO_ADMIN, ver), 403, "admins_whatsapp");
		String editar = usuario("admin-editar", Map.of("admins_whatsapp", "editar"));
		assertThat(status(obter("/api/admins", editar))).isEqualTo(200);
		assertThat(status(json("POST", "/api/admins", editar, "{\"jid\": \"5521977771111\"}"))).isEqualTo(201);
	}

	@Test
	void ca06_17_custos_ver_basta_para_o_relatorio_geral_e_conversas_ver_nao_substitui_no_pessoal() {
		assumeTrue(!atendimento(), "só no PESSOAL");
		assertThat(status(obter("/api/custos", usuario("so-custos", Map.of("custos", "ver"))))).isEqualTo(200);
		espera(obter("/api/custos", usuario("custos-editar", Map.of("custos", "editar"))), 403, "custos"); // custos só tem ver
		espera(obter("/api/custos", usuario("so-conversas", Map.of("conversas", "editar"))), 403, "custos");
		// o custo da conversa é de conversas ver, não de custos
		assertThat(status(obter("/api/conversas/" + alvo + "/custos", usuario("so-conv", Map.of("conversas", "ver")))))
			.isEqualTo(200);
		espera(obter("/api/conversas/" + alvo + "/custos", usuario("so-custos2", Map.of("custos", "ver"))), 403, "conversas");
	}

	@Test
	void ca06_17_no_atendimento_custos_e_admins_dao_403_para_usuario_mesmo_com_a_linha_gravada_e_o_dono_passa() {
		assumeTrue(atendimento(), "só no ATENDIMENTO");
		String u = usuario("com-linhas", Map.of("custos", "ver", "admins_whatsapp", "editar", "conversas", "editar"));
		espera(obter("/api/custos", u), 403, "custos");
		espera(obter("/api/admins", u), 403, "admins_whatsapp");
		espera(json("POST", "/api/admins", u, "{\"jid\": \"5521977771111\"}"), 403, "admins_whatsapp");
		assertThat(status(obter("/api/custos", tokenDoDono()))).isEqualTo(200);
		assertThat(status(obter("/api/admins", tokenDoDono()))).isEqualTo(200);
	}

	@Test
	void ca06_17_no_atendimento_o_usuario_com_editar_recebe_master_e_a_contagem_de_conversas_nao_muda() {
		assumeTrue(atendimento(), "só no ATENDIMENTO");
		String u = usuario("editor", Map.of("conversas", "editar"));
		long antes = contarConversas();
		espera(post("/api/conversas", u, corpoDeConversa("5511900000099@s.whatsapp.net")), 403, "master");
		espera(put("/api/conversas/" + alvo + "/destino", u, corpoDeDestino()), 403, "master");
		assertThat(contarConversas()).isEqualTo(antes);
		// as outras escritas de conversas o usuário alcança
		assertThat(status(put("/api/conversas/" + alvo, u, mapa("apelido", "X")))).isEqualTo(200);
	}

	@Test
	void ca06_17_no_pessoal_o_mesmo_usuario_com_editar_passa_no_cadastro_e_no_destino() {
		assumeTrue(!atendimento(), "só no PESSOAL");
		String u = usuario("editor", Map.of("conversas", "editar"));
		assertThat(status(post("/api/conversas", u, corpoDeConversa("5511900000099@s.whatsapp.net")))).isEqualTo(201);
		assertThat(status(put("/api/conversas/" + alvo + "/destino", u, corpoDeDestino()))).isEqualTo(200);
	}

	// --- auditoria ---

	@Test
	void ca06_17_toda_escrita_grava_uma_linha_com_o_status_real_o_alvo_e_quem_fez_e_a_leitura_nao() {
		String dono = tokenDoDono();
		leitura("/api/conversas");
		leitura("/api/custos");
		leitura("/api/admins");
		put("/api/conversas/" + alvo, dono, mapa("apelido", "A"));
		post("/api/conversas/" + alvo + "/fatos", dono, mapa("texto", "x"));
		apagar("/api/conversas/" + alvo + "/fatos/" + fato, dono);
		semCorpo("POST", "/api/conversas/" + alvo + "/limpar", dono);
		put("/api/conversas/" + alvo + "/perfil", dono, mapa("conteudo_md", "p"));
		put("/api/conversas/" + alvo + "/resumo", dono, mapa("resumo", "r"));
		apagar("/api/conversas/" + alvo + "/resumo", dono);
		apagar("/api/conversas/" + descartavel, dono);
		apagar("/api/conversas/" + descartavel, dono); // 404
		put("/api/conversas/" + alvo, dono, mapa("autorizada", null)); // 422
		var l = auditoriaTodas();
		assertThat(l).extracting(m -> m.get("metodo") + " " + m.get("rota") + " " + m.get("status")).containsExactly(
				"PUT /api/conversas/{id} 200", "POST /api/conversas/{id}/fatos 201",
				"DELETE /api/conversas/{id}/fatos/{fato_id} 204", "POST /api/conversas/{id}/limpar 200",
				"PUT /api/conversas/{id}/perfil 200", "PUT /api/conversas/{id}/resumo 200",
				"DELETE /api/conversas/{id}/resumo 204", "DELETE /api/conversas/{id} 204", "DELETE /api/conversas/{id} 404",
				"PUT /api/conversas/{id} 422");
		assertThat(l.get(0).get("alvo")).isEqualTo("{\"id\": " + alvo + "}");
		assertThat(l.get(2).get("alvo")).isEqualTo("{\"id\": " + alvo + ", \"fato_id\": " + fato + "}");
		assertThat(l).allSatisfy(m -> assertThat(m.get("login")).isEqualTo("master"));
		assertThat(l).allSatisfy(m -> assertThat(m.get("criado_em")).isEqualTo(agoraLocal()));
	}

	@Test
	void ca06_17_o_usuario_com_editar_audita_o_proprio_id_e_login_e_o_403_tambem_e_auditado() {
		long editor = criarUsuario("ana", Map.of("conversas", "editar"));
		long soVer = criarUsuario("so-ver", Map.of("conversas", "ver"));
		put("/api/conversas/" + alvo, tokenDoUsuario(editor), mapa("apelido", "X"));
		put("/api/conversas/" + alvo, tokenDoUsuario(soVer), mapa("apelido", "Y")); // 403
		var l = auditoriaTodas();
		assertThat(l).hasSize(2);
		assertThat(l.get(0)).containsEntry("usuario_id", editor).containsEntry("login", "ana").containsEntry("status", 200L);
		assertThat(l.get(1)).containsEntry("usuario_id", soVer).containsEntry("login", "so-ver").containsEntry("status", 403L);
		assertThat(conversaNoBanco(alvo)).doesNotContainEntry("apelido", "Y");
	}

	@Test
	void ca06_17_a_auditoria_nunca_leva_o_corpo_nem_o_texto_do_resumo_ou_do_perfil() {
		String dono = tokenDoDono();
		assertThat(status(put("/api/conversas/" + alvo + "/resumo", dono, mapa("resumo", "TEXTO-SECRETO-DO-RESUMO")))).isEqualTo(200);
		assertThat(status(put("/api/conversas/" + alvo + "/perfil", dono, mapa("conteudo_md", "TEXTO-SECRETO-DO-PERFIL")))).isEqualTo(200);
		assertThat(status(post("/api/conversas/" + alvo + "/fatos", dono, mapa("texto", "TEXTO-SECRETO-DO-FATO")))).isEqualTo(201);
		assertThat(contar("SELECT count(*) FROM painel_auditoria")).isEqualTo(3);
		String auditoria = jdbcTexto("SELECT * FROM painel_auditoria");
		assertThat(auditoria).doesNotContain("SECRETO");
	}

	private String jdbcTexto(String sql) {
		return jdbc.sql(sql).query().listOfRows().toString();
	}
}
