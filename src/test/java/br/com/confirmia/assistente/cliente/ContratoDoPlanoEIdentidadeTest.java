package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import tools.jackson.databind.JsonNode;

/**
 * Contrato da P3 (spec P, D19): as quatro rotas estão só no contrato do ATENDIMENTO (e não no do PESSOAL nem no da Central), classificadas no arquivo do isolamento, sem imitar o FastAPI,
 * com os status que a spec promete; o catálogo as tem como de qualquer usuário (a escrita confere o responsável no código).
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class ContratoDoPlanoEIdentidadeTest extends BaseDoPainelDoCliente {

	private static JsonNode json(String caminho) throws Exception {
		return JSON.readTree(Files.readString(Path.of(caminho)));
	}

	@Test
	void d19_as_rotas_da_p3_estao_so_no_contrato_do_atendimento_com_os_status_prometidos() throws Exception {
		var paths = json("docs/contrato/openapi-atendimento.json").get("paths");
		assertThat(paths.get("/api/cliente/uso").get("get").get("responses").has("404")).isTrue();
		assertThat(paths.get("/api/cliente/identidade").has("get")).isTrue();
		var put = paths.get("/api/cliente/identidade").get("put").get("responses");
		for (String status : List.of("200", "403", "404", "413", "415", "422")) {
			assertThat(put.has(status)).as("PUT identidade " + status).isTrue();
		}
		var logo = paths.get("/api/cliente/identidade/logo").get("get").get("responses");
		assertThat(logo.get("200").get("content").propertyNames()).containsExactlyInAnyOrder("image/png", "image/jpeg", "image/webp");
		assertThat(logo.has("304")).isTrue();
		assertThat(logo.has("404")).isTrue();
		for (String rota : List.of("/api/cliente/uso", "/api/cliente/identidade", "/api/cliente/identidade/logo")) {
			assertThat(paths.get(rota).toString()).as(rota).doesNotContain("x-compat");
			assertThat(json("docs/contrato/openapi-pessoal.json").get("paths").has(rota)).as("PESSOAL: " + rota).isFalse();
		}
		assertThat(Files.readString(Path.of("docs/contrato/integracao-openapi.json"))).doesNotContain("/api/cliente");
	}

	@Test
	void d19_as_quatro_rotas_estao_classificadas_no_arquivo_do_isolamento() throws Exception {
		var atendimento = json("src/test/resources/isolamento/rotas-entre-clientes.json").get("atendimento");
		for (String rota : List.of("GET /api/cliente/uso", "GET /api/cliente/identidade", "PUT /api/cliente/identidade", "GET /api/cliente/identidade/logo")) {
			assertThat(atendimento.has(rota)).as(rota).isTrue();
		}
		assertThat(json("src/test/resources/isolamento/rotas-entre-clientes.json").get("pessoal").toString()).doesNotContain("/api/cliente/");
	}

	@Test
	void d19_o_catalogo_as_tem_livres_e_nenhuma_funcao_nova_aparece() {
		for (String[] rota : new String[][]{{"GET", "/api/cliente/uso"}, {"GET", "/api/cliente/identidade"}, {"PUT", "/api/cliente/identidade"},
				{"GET", "/api/cliente/identidade/logo"}}) {
			assertThat(CatalogoDePermissoes.exigencia(rota[0], rota[1])[0]).as(rota[0] + " " + rota[1]).isEqualTo("livre");
		}
		assertThat(CatalogoDePermissoes.funcoesDoPerfil("ATENDIMENTO")).doesNotContain("plano", "identidade", "uso");
	}

	@Test
	void d19_o_corpo_real_do_uso_e_da_identidade_tem_as_chaves_documentadas() {
		String token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", java.util.Map.of("atendimento_exclusao", "editar"));
		var uso = new java.util.ArrayList<String>();
		corpo(obterFora("/api/cliente/uso", token)).propertyNames().forEach(uso::add);
		assertThat(uso).containsExactly("mes", "respostas_da_ia", "franquia", "situacao");
		var identidade = new java.util.ArrayList<String>();
		corpo(obterFora("/api/cliente/identidade", token)).propertyNames().forEach(identidade::add);
		assertThat(identidade).containsExactly("nome", "nome_exibicao", "tem_logo", "tema");
	}

	/** CAT.8 (spec T): o contrato descreve o tema (as três paletas) no corpo do PUT e na leitura; o nome só deixa de ser obrigatório no corpo que traz só o tema. */
	@Test
	void cat8_o_contrato_descreve_o_tema_na_leitura_e_no_corpo_do_put() throws Exception {
		var contrato = json("docs/contrato/openapi-atendimento.json");
		var corpo = contrato.get("components").get("schemas").get("IdentidadeIn");
		var tema = corpo.get("properties").get("tema");
		var valores = new java.util.ArrayList<String>();
		tema.get("enum").forEach(v -> valores.add(v.asString()));
		assertThat(valores).containsExactly("deu-retorno", "deu-retorno-escuro", "otimiza");
		assertThat(corpo.get("additionalProperties").asBoolean()).isFalse();
		assertThat(contrato.get("paths").get("/api/cliente/identidade").get("get").get("description").asString()).contains("tema");
		assertThat(contrato.get("paths").get("/api/cliente/identidade").get("put").get("description").asString()).contains("tema");
		assertThat(valores).as("o contrato e o código têm as mesmas três paletas").containsExactlyElementsOf(IdentidadeDoCliente.TEMAS);
	}
}
