package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.JsonNode;

/**
 * CA04.11, CA04.4 do catálogo e portes de test_spec13_permissoes.py, por HTTP: o catálogo do Java é conferido contra o
 * JSON extraído do permissoes.py (src/test/resources/catalogo-python.json) pelo que dá para observar de fora: a grade do
 * {@code /api/eu} do dono, a validação da grade no cadastro (funções, perfis, níveis) e o 403/não-403 de cada rota do
 * catálogo que o Java já tem. As rotas do catálogo ainda não portadas só ficam provadas por um teste unitário do
 * {@code Permissoes} (tipo que a spec deixa livre).
 */
abstract class CatalogoDePermissoesBase extends BaseDeSessao {

	/** As rotas de função que o Java já tem (spec 02 e spec 01), com o método e o modelo do Python. */
	private static final Set<String> PORTADAS = Set.of("GET /api/numeros", "GET /api/numeros/{id}/status",
			"POST /api/numeros", "PATCH /api/numeros/{id}", "POST /api/numeros/{id}/sincronizar-webhook",
			"POST /api/numeros/{id}/desconectar", "DELETE /api/numeros/{id}", "GET /api/logs", "GET /api/logs/origens");

	private static final JsonNode CAT = EuTest.catalogo();

	private record Rota(String funcao, String nivelDaRota, String metodo, String caminho) {
	}

	private List<Rota> rotasDeFuncao(boolean soDoPerfil) {
		var saida = new ArrayList<Rota>();
		for (JsonNode f : CAT.get("funcoes")) {
			boolean doPerfil = false;
			for (JsonNode p : f.get("perfis")) {
				doPerfil |= p.asString().equals(perfil());
			}
			if (soDoPerfil && !doPerfil) {
				continue;
			}
			for (String nivel : new String[] { "ver", "editar" }) {
				for (JsonNode par : f.get(nivel)) {
					saida.add(new Rota(f.get("funcao").asString(), nivel, par.get(0).asString(), par.get(1).asString()));
				}
			}
		}
		return saida;
	}

	private static List<String> niveisDe(String funcao) {
		for (JsonNode f : CAT.get("funcoes")) {
			if (f.get("funcao").asString().equals(funcao)) {
				var l = new ArrayList<String>();
				f.get("niveis").forEach(n -> l.add(n.asString()));
				return l;
			}
		}
		throw new AssertionError("função fora do catálogo: " + funcao);
	}

	private static String url(String caminho) {
		return caminho.replace("{id}", "999999").replace("{jid}", "5500000000001@s.whatsapp.net");
	}

	private MvcResult pedir(String metodo, String caminho, String token) {
		return metodo.equals("GET") || metodo.equals("DELETE") ? semCorpo(metodo, url(caminho), token)
				: json(metodo, url(caminho), token, "{}");
	}

	private Map<String, String> gradeTotal(String nivel) {
		var g = new LinkedHashMap<String, String>();
		for (JsonNode f : CAT.get("catalogo_do_perfil").get(perfil())) {
			var niveis = new ArrayList<String>();
			f.get("niveis").forEach(n -> niveis.add(n.asString()));
			if (niveis.contains(nivel)) {
				g.put(f.get("funcao").asString(), nivel);
			}
			else if (nivel.equals("editar") && !niveis.isEmpty()) {
				g.put(f.get("funcao").asString(), niveis.get(niveis.size() - 1));
			}
		}
		return g;
	}

	// --- o catálogo em si ---

	@Test
	void ca04_11_grade_do_dono_no_eu_e_igual_a_do_python() {
		var eu = corpo(obter("/api/eu", tokenDoDonoComIat()));
		assertThat(eu.get("funcoes")).isEqualTo(CAT.get("catalogo_do_perfil").get(perfil()));
		assertThat(eu.get("permissoes")).isEqualTo(CAT.get("do_master").get(perfil()));
	}

	@Test
	void ca04_11_cada_funcao_do_perfil_aceita_exatamente_os_niveis_do_catalogo() {
		// níveis = ver só se há rota de ver, editar só se há rota de editar (Funcao.niveis do Python)
		long id = criarUsuario("alvo", Map.of());
		for (JsonNode f : CAT.get("catalogo_do_perfil").get(perfil())) {
			String funcao = f.get("funcao").asString();
			var permitidos = niveisDe(funcao);
			for (String nivel : new String[] { "ver", "editar" }) {
				var r = json("PUT", "/api/usuarios/" + id, tokenDoDono(), mapa("permissoes", mapa(funcao, nivel)));
				assertThat(status(r)).as(funcao + "/" + nivel).isEqualTo(permitidos.contains(nivel) ? 200 : 422);
			}
			assertThat(status(json("PUT", "/api/usuarios/" + id, tokenDoDono(), mapa("permissoes", mapa(funcao, "nenhum")))))
				.isEqualTo(200);
		}
	}

	@Test
	void ca04_11_funcoes_de_outro_perfil_da_422_e_so_as_do_perfil_existem() {
		// port: test_ca13_3_no_pessoal_funcao_do_atendimento_da_422 e a recíproca
		long id = criarUsuario("alvo", Map.of());
		var doPerfil = new java.util.HashSet<String>();
		CAT.get("catalogo_do_perfil").get(perfil()).forEach(f -> doPerfil.add(f.get("funcao").asString()));
		for (JsonNode f : CAT.get("funcoes")) {
			String funcao = f.get("funcao").asString();
			if (!doPerfil.contains(funcao)) {
				var r = json("PUT", "/api/usuarios/" + id, tokenDoDono(), mapa("permissoes", mapa(funcao, "ver")));
				assertThat(status(r)).as(funcao).isEqualTo(422);
			}
		}
		assertThat(contar("SELECT count(*) FROM painel_permissao")).isZero();
		assertThat(doPerfil).isEqualTo(new java.util.HashSet<>(
				stream(CAT.get("catalogo_do_perfil").get(perfil())).stream().map(f -> f.get("funcao").asString()).toList()));
	}

	private static List<JsonNode> stream(JsonNode n) {
		var l = new ArrayList<JsonNode>();
		n.forEach(l::add);
		return l;
	}

	@Test
	void ca04_11_linha_de_outro_perfil_gravada_a_mao_nunca_vale() {
		// port: test_ca13_3_no_atendimento_funcao_do_pessoal_nunca_vale_mesmo_gravada_no_banco
		var tudo = new LinkedHashMap<String, String>();
		for (JsonNode f : CAT.get("funcoes")) {
			var n = niveisDe(f.get("funcao").asString());
			if (!n.isEmpty()) {
				tudo.put(f.get("funcao").asString(), n.get(n.size() - 1));
			}
		}
		long id = criarUsuario("alvo", tudo);
		var eu = corpo(obter("/api/eu", tokenDoUsuarioComIat(id, 1)));
		assertThat(eu.get("permissoes")).isEqualTo(CAT.get("do_master").get(perfil()));
		for (Rota r : rotasDeFuncao(false)) {
			boolean doPerfil = stream(CAT.get("catalogo_do_perfil").get(perfil())).stream()
				.anyMatch(f -> f.get("funcao").asString().equals(r.funcao()));
			if (!doPerfil && PORTADAS.contains(r.metodo() + " " + r.caminho())) {
				assertThat(status(pedir(r.metodo(), r.caminho(), tokenDoUsuarioComIat(id, 1)))).isEqualTo(403);
			}
		}
	}

	// --- toda rota portada de toda função, nos níveis nenhum/ver/editar ---

	@Test
	void ca04_11_toda_rota_de_funcao_portada_nos_tres_niveis() {
		// port: test_ca13_2_*_toda_rota_de_toda_funcao
		int conferidas = 0;
		for (Rota r : rotasDeFuncao(true)) {
			if (!PORTADAS.contains(r.metodo() + " " + r.caminho())) {
				continue;
			}
			for (String nivelUsuario : new String[] { "nenhum", "ver", "editar" }) {
				if (!nivelUsuario.equals("nenhum") && !niveisDe(r.funcao()).contains(nivelUsuario)) {
					continue;
				}
				Map<String, String> concedidas = new LinkedHashMap<>();
				if (nivelUsuario.equals("nenhum")) {
					gradeTotal("editar").forEach((f, n) -> {
						if (!f.equals(r.funcao())) {
							concedidas.put(f, n);
						}
					});
				}
				else {
					concedidas.put(r.funcao(), nivelUsuario);
				}
				String login = "u" + (conferidas++);
				long id = criarUsuario(login, concedidas);
				var resp = pedir(r.metodo(), r.caminho(), tokenDoUsuarioComIat(id, 1));
				boolean recusa = nivelUsuario.equals("nenhum") || (nivelUsuario.equals("ver") && r.nivelDaRota().equals("editar"));
				String rotulo = nivelUsuario + " " + r.metodo() + " " + r.caminho();
				if (recusa) {
					assertThat(status(resp)).as(rotulo).isEqualTo(403);
					assertThat(corpo(resp).toString()).as(rotulo).isEqualTo("{\"detail\":\"" + r.funcao() + "\"}");
				}
				else {
					assertThat(status(resp)).as(rotulo).isNotIn(401, 403);
				}
			}
		}
		assertThat(conferidas).isGreaterThanOrEqualTo(20);
	}

	@Test
	void ca04_11_dono_nunca_recebe_403_em_rota_de_funcao() {
		// port: test_ca13_10_master_nunca_recebe_403_em_rota_de_funcao
		for (Rota r : rotasDeFuncao(true)) {
			if (PORTADAS.contains(r.metodo() + " " + r.caminho())) {
				assertThat(status(pedir(r.metodo(), r.caminho(), tokenDoDonoComIat()))).as(r.metodo() + r.caminho())
					.isNotIn(401, 403);
			}
		}
	}

	@Test
	void ca04_11_nivel_invalido_gravado_a_mao_nao_vale() {
		// port: test_ca13_2_nivel_invalido_gravado_a_mao_nao_vale
		long id = criarUsuario("alvo", Map.of("custos", "editar", "logs", "editar", "funcao_que_nao_existe", "editar"));
		var r = obter("/api/logs", tokenDoUsuarioComIat(id, 1));
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(obter("/api/eu", tokenDoUsuarioComIat(id, 1))).get("permissoes").size()).isZero();
	}

	// --- só o dono e livres ---

	@Test
	void ca04_11_rotas_so_do_dono_dao_403_master_para_usuario_com_tudo_em_editar() {
		// port: test_ca13_4_usuario_com_tudo_em_editar_recebe_403_nas_rotas_do_master
		long id = criarUsuario("alvo", gradeTotal("editar"));
		for (JsonNode par : CAT.get("so_master")) {
			String metodo = par.get(0).asString();
			String caminho = par.get(1).asString();
			if (caminho.equals("/api/auth/passe")) {
				continue; // fora do recorte (spec 09)
			}
			var r = pedir(metodo, caminho, tokenDoUsuarioComIat(id, 1));
			assertThat(status(r)).as(metodo + " " + caminho).isEqualTo(403);
			assertThat(corpo(r).toString()).isEqualTo("{\"detail\":\"master\"}");
		}
	}

	@Test
	void ca04_11_dono_alcanca_as_rotas_so_do_dono() {
		// port: test_ca13_4_master_alcanca_as_rotas_do_master
		for (JsonNode par : CAT.get("so_master")) {
			String caminho = par.get(1).asString();
			if (caminho.equals("/api/auth/passe")) {
				continue;
			}
			var r = pedir(par.get(0).asString(), caminho, tokenDoDonoComIat());
			assertThat(status(r)).as(par.toString()).isNotIn(401, 403, 405);
			if (caminho.contains("{id}")) {
				// id inexistente: o 404 é o do Python ("Usuário não encontrado"), não o de rota ausente
				assertThat(status(r)).as(par.toString()).isEqualTo(404);
				assertThat(detalhe(r)).as(par.toString()).isEqualTo("Usuário não encontrado");
			}
			else {
				assertThat(status(r)).as(par.toString()).isNotEqualTo(404);
			}
		}
	}

	@Test
	void ca04_11_rotas_livres_portadas_valem_para_usuario_sem_nenhuma_funcao() {
		// port: test_livres_para_usuario_sem_nenhuma_funcao (eu, senha, renovar; status/opcoes/docs não estão portadas)
		long id = criarUsuario("alvo", Map.of());
		for (JsonNode par : CAT.get("livres")) {
			String caminho = par.get(1).asString();
			if (!Set.of("/api/eu", "/api/auth/senha", "/api/auth/renovar").contains(caminho)) {
				continue;
			}
			var r = pedir(par.get(0).asString(), caminho, tokenDoUsuarioComIat(id, 1));
			assertThat(status(r)).as(par.toString()).isNotIn(401, 403, 404, 405);
		}
	}

	@Test
	void ca04_11_com_trocar_senha_todo_o_resto_das_rotas_portadas_da_403_trocar_senha() {
		// port: test_ca13_6_com_trocar_senha_todo_o_resto_da_403_trocar_senha
		long id = criarUsuario("alvo", gradeTotal("editar"), 1, 1, 1);
		var durante = new java.util.HashSet<String>();
		CAT.get("durante_troca_de_senha").forEach(p -> durante.add(p.get(0).asString() + " " + p.get(1).asString()));
		var todas = new ArrayList<String[]>();
		for (Rota r : rotasDeFuncao(false)) {
			if (PORTADAS.contains(r.metodo() + " " + r.caminho())) {
				todas.add(new String[] { r.metodo(), r.caminho() });
			}
		}
		for (String chave : new String[] { "so_master", "livres" }) {
			CAT.get(chave).forEach(p -> todas.add(new String[] { p.get(0).asString(), p.get(1).asString() }));
		}
		int conferidas = 0;
		for (String[] rota : todas) {
			if (durante.contains(rota[0] + " " + rota[1])
					|| !(rota[1].startsWith("/api/numeros") || rota[1].startsWith("/api/logs")
							|| rota[1].startsWith("/api/usuarios") || rota[1].equals("/api/auditoria")
							|| rota[1].equals("/api/auth/renovar"))) {
				continue;
			}
			var r = pedir(rota[0], rota[1], tokenDoUsuarioComIat(id, 1));
			assertThat(status(r)).as(rota[0] + " " + rota[1]).isEqualTo(403);
			assertThat(corpo(r).toString()).isEqualTo("{\"detail\":\"trocar_senha\"}");
			conferidas++;
		}
		assertThat(conferidas).isGreaterThanOrEqualTo(14);
		assertThat(durante).containsExactlyInAnyOrder("GET /api/eu", "POST /api/auth/senha");
	}

	@Test
	void ca04_11_a_permissao_vale_no_pedido_seguinte_lida_do_banco() {
		long id = criarUsuario("alvo", Map.of("logs", "ver"));
		assertThat(status(obter("/api/logs", tokenDoUsuarioComIat(id, 1)))).isEqualTo(200);
		jdbc.sql("DELETE FROM painel_permissao WHERE usuario_id = ?").param(id).update();
		assertThat(status(obter("/api/logs", tokenDoUsuarioComIat(id, 1)))).isEqualTo(403);
	}
}
