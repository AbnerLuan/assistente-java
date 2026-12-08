package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.JsonNode;

/**
 * QA adversarial do contrato (spec P, D19, CAP.24, CAP.25): as rotas novas estão só no contrato do ATENDIMENTO, e não no do PESSOAL nem no da Central; o corpo real do painel e do Início
 * tem exatamente as chaves do golden; as duas rotas estão classificadas no arquivo do isolamento; nenhuma rota nova imita o FastAPI ({@code x-compat}); o 404 da chave desligada está no contrato.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class ContratoDoPainelQaTest extends BaseDoPainelDoCliente {

	private static JsonNode json(String caminho) throws Exception {
		return JSON.readTree(Files.readString(Path.of(caminho)));
	}

	private static List<String> chaves(JsonNode no) {
		var chaves = new ArrayList<String>();
		no.propertyNames().forEach(chaves::add);
		return chaves;
	}

	private String tokenDeB;

	@BeforeEach
	void cenario() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoesDoCliente());
	}

	@Test
	void d19_as_rotas_novas_so_estao_no_contrato_do_atendimento() throws Exception {
		var atendimento = json("docs/contrato/openapi-atendimento.json").get("paths");
		for (String rota : new String[]{"/api/cliente/painel", "/api/cliente/inicio"}) {
			assertThat(atendimento.has(rota)).as(rota).isTrue();
			assertThat(atendimento.get(rota).has("get")).isTrue();
			assertThat(chaves(atendimento.get(rota))).as("só GET").doesNotContain("post", "put", "delete", "patch");
			assertThat(atendimento.get(rota).toString()).as("rota nova não é imitação do FastAPI").doesNotContain("x-compat");
			assertThat(json("docs/contrato/openapi-pessoal.json").get("paths").has(rota)).as("PESSOAL: " + rota).isFalse();
		}
		assertThat(Files.readString(Path.of("docs/contrato/integracao-openapi.json"))).doesNotContain("/api/cliente");
		assertThat(atendimento.get("/api/cliente/inicio").get("get").get("responses").has("404")).as("chave desligada").isTrue();
	}

	@Test
	void d19_o_corpo_real_tem_exatamente_as_chaves_do_golden() throws Exception {
		var golden = json("src/test/resources/golden/atendimento/get-api-cliente-painel.json").get("corpo");
		// O golden é o painel da operação; no modo cliente vem também o limite de números de WhatsApp (spec O, O7), que na operação nem aparece
		var doCliente = new java.util.ArrayList<>(chaves(golden));
		doCliente.add("numeros_limite");
		// U5 lote 2 (U4): e a resposta da IA por número (também só no modo cliente)
		doCliente.add("ia_por_numero");
		// spec X lote 2: e as etapas da ativação (só no modo cliente e enquanto a IA não responde)
		doCliente.add("ativacao");
		assertThat(chaves(corpo(painelComo(tokenDeB)))).isEqualTo(doCliente);
		var goldenInicio = json("src/test/resources/golden/atendimento/get-api-cliente-inicio.json").get("corpo");
		assertThat(chaves(corpo(obterFora("/api/cliente/inicio", tokenDeB)))).isEqualTo(chaves(goldenInicio));
		assertThat(chaves(corpo(obterFora("/api/cliente/inicio", tokenDeB)).get("anterior"))).isEqualTo(chaves(goldenInicio.get("anterior")));
	}

	@Test
	void cap25_as_duas_rotas_estao_classificadas_no_arquivo_do_isolamento() throws Exception {
		var atendimento = json("src/test/resources/isolamento/rotas-entre-clientes.json").get("atendimento");
		assertThat(atendimento.has("GET /api/cliente/painel")).isTrue();
		assertThat(atendimento.has("GET /api/cliente/inicio")).isTrue();
		var pessoal = json("src/test/resources/isolamento/rotas-entre-clientes.json").get("pessoal");
		assertThat(pessoal.toString()).doesNotContain("/api/cliente/");
	}

	@Test
	void d19_o_catalogo_tem_o_inicio_em_indicadores_e_o_painel_livre_e_o_eu_nao_muda() {
		var catalogo = br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes.class;
		assertThat(br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes.exigencia("GET", "/api/cliente/inicio"))
				.containsExactly("atendimento_indicadores", "ver");
		assertThat(br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes.exigencia("GET", "/api/cliente/painel")[0]).isEqualTo("livre");
		assertThat(catalogo).isNotNull();
		var eu = corpo(obterFora("/api/eu", tokenDeB));
		assertThat(chaves(eu)).containsExactly("tipo", "id", "login", "nome", "trocar_senha", "perfil", "permissoes");
	}
}
