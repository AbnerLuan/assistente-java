package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import tools.jackson.databind.JsonNode;

/**
 * Contrato da P4 (spec P, D19, CAP.24): as quatro rotas da equipe da clínica estão só no contrato do ATENDIMENTO (e não no do PESSOAL nem no da Central), classificadas no arquivo do
 * isolamento, sem imitar o FastAPI, com os status que a spec promete e o catálogo as liga à função {@code cliente_equipe}.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class ContratoDaEquipeDaClinicaTest extends BaseDoPainelDoCliente {

	private static final List<String> ROTAS = List.of("GET /api/cliente/usuarios", "POST /api/cliente/usuarios", "PUT /api/cliente/usuarios/{id}",
			"POST /api/cliente/usuarios/{id}/senha", "POST /api/cliente/usuarios/{id}/convite", "DELETE /api/cliente/usuarios/{id}/convite");

	private static JsonNode json(String caminho) throws Exception {
		return JSON.readTree(Files.readString(Path.of(caminho)));
	}

	@Test
	void d19_as_rotas_da_p4_estao_so_no_contrato_do_atendimento_com_os_status_prometidos() throws Exception {
		var paths = json("docs/contrato/openapi-atendimento.json").get("paths");
		for (String rota : ROTAS) {
			String metodo = rota.substring(0, rota.indexOf(' ')).toLowerCase();
			String caminho = rota.substring(rota.indexOf(' ') + 1);
			assertThat(paths.get(caminho).has(metodo)).as(rota).isTrue();
			assertThat(paths.get(caminho).get(metodo).toString()).as(rota).doesNotContain("x-compat");
			assertThat(json("docs/contrato/openapi-pessoal.json").get("paths").has(caminho)).as("PESSOAL: " + rota).isFalse();
		}
		var post = paths.get("/api/cliente/usuarios").get("post").get("responses");
		for (String status : List.of("201", "403", "404", "409", "422", "429", "503")) {
			assertThat(post.has(status)).as("POST usuarios " + status).isTrue();
		}
		for (String metodo : List.of("post", "delete")) {
			var convite = paths.get("/api/cliente/usuarios/{id}/convite").get(metodo).get("responses");
			for (String status : List.of("200", "403", "404")) {
				assertThat(convite.has(status)).as(metodo + " convite " + status).isTrue();
			}
		}
		var aceitar = paths.get("/api/conta/convite/aceitar").get("post").get("responses");
		for (String status : List.of("200", "404", "410", "422")) {
			assertThat(aceitar.has(status)).as("aceitar convite " + status).isTrue();
		}
		assertThat(json("docs/contrato/openapi-pessoal.json").get("paths").has("/api/conta/convite/aceitar")).isFalse();
		var put = paths.get("/api/cliente/usuarios/{id}").get("put").get("responses");
		for (String status : List.of("200", "403", "404", "409", "422")) {
			assertThat(put.has(status)).as("PUT usuarios " + status).isTrue();
		}
		var senha = paths.get("/api/cliente/usuarios/{id}/senha").get("post").get("responses");
		for (String status : List.of("200", "404", "409")) {
			assertThat(senha.has(status)).as("POST senha " + status).isTrue();
		}
		assertThat(Files.readString(Path.of("docs/contrato/integracao-openapi.json"))).doesNotContain("/api/cliente");
		assertThat(json("docs/contrato/openapi-pessoal.json").toString()).doesNotContain("cliente_equipe");
	}

	@Test
	void d19_as_rotas_estao_classificadas_no_arquivo_do_isolamento() throws Exception {
		var tudo = json("src/test/resources/isolamento/rotas-entre-clientes.json");
		for (String rota : ROTAS) {
			assertThat(tudo.get("atendimento").has(rota)).as(rota).isTrue();
		}
		assertThat(tudo.get("pessoal").toString()).doesNotContain("/api/cliente/usuarios");
	}

	@Test
	void d19_o_catalogo_liga_cada_rota_a_cliente_equipe_no_nivel_certo() {
		assertThat(CatalogoDePermissoes.exigencia("GET", "/api/cliente/usuarios")).containsExactly("cliente_equipe", "ver");
		for (String[] rota : new String[][]{{"POST", "/api/cliente/usuarios"}, {"PUT", "/api/cliente/usuarios/{id}"},
				{"POST", "/api/cliente/usuarios/{id}/senha"}, {"POST", "/api/cliente/usuarios/{id}/convite"},
				{"DELETE", "/api/cliente/usuarios/{id}/convite"}}) {
			assertThat(CatalogoDePermissoes.exigencia(rota[0], rota[1])).as(rota[0] + " " + rota[1]).containsExactly("cliente_equipe", "editar");
		}
	}

	@Test
	void d19_o_corpo_real_do_convite_e_da_lista_tem_as_chaves_documentadas() {
		String token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b",
				Map.of("cliente_equipe", "editar", "atendimento_indicadores", "ver", "atendimento_conversas", "editar", "atendimento_envio", "editar",
						"atendimento_fila", "ver",
						"atendimento_bloqueios", "ver", "agenda", "editar"));
		var convite = pedirFora("POST", "/api/cliente/usuarios", token, "{\"nome\":\"Rita\",\"email\":\"rita@clinica-b.example.com\",\"perfil\":\"recepcao\"}");
		assertThat(status(convite)).as(texto(convite)).isEqualTo(201);
		var chaves = new java.util.ArrayList<String>();
		corpo(convite).propertyNames().forEach(chaves::add);
		assertThat(chaves).containsExactly("email", "enviado");
		var lista = corpo(obterFora("/api/cliente/usuarios", token));
		assertThat(lista.isArray()).isTrue();
		var itens = new java.util.ArrayList<String>();
		lista.get(0).propertyNames().forEach(itens::add);
		assertThat(itens).containsExactly("id", "nome", "login", "perfil", "ativo", "ultimo_login_em", "convite_pendente", "convite_expira_em",
				"pode_desativar");
		var erro = pedirFora("POST", "/api/cliente/usuarios", token, "{}");
		assertThat(status(erro)).isEqualTo(422);
		assertThat(corpo(erro).get("detail").isArray()).as("422 no formato do Pydantic").isTrue();
	}
}
