package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CAT.1 a CAT.6 (spec T): o tema do painel do cliente na identidade ({@code GET/PUT /api/cliente/identidade}). Três paletas prontas, padrão {@code deu-retorno}; só o responsável troca;
 * qualquer usuário do cliente lê; fora da lista é 422; o corpo só com {@code tema} não mexe no nome nem no logo; um cliente não vê o tema do outro. Sem rede, dados sintéticos.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class TemaDoClienteTest extends BaseDoPainelDoCliente {

	private static final String ROTA = "/api/cliente/identidade";

	private String responsavelDeB;
	private String editorDeB;

	@BeforeEach
	void semear() {
		responsavelDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of("atendimento_exclusao", "editar", "atendimento_indicadores", "ver"));
		editorDeB = usuarioDoCliente(2, 291, "rita.b", Map.of("cliente_config", "editar", "atendimento_indicadores", "ver", "atendimento_conversas", "editar"));
		criarCliente(3, "Clinica Sintetica C", "ativo");
	}

	private MvcResult gravar(String token, String corpo) {
		return pedirFora("PUT", ROTA, token, corpo);
	}

	private static String linhas(String consulta) {
		return comoSuperusuario(consulta);
	}

	private String temaLido(String token) {
		var lido = obterFora(ROTA, token);
		assertThat(status(lido)).isEqualTo(200);
		return corpo(lido).get("tema").asString();
	}

	@Test
	void cat1_sem_escolha_gravada_o_tema_e_deu_retorno_para_todo_usuario_do_cliente() {
		String semFuncao = usuarioDoCliente(2, 292, "nada.b", Map.of());
		for (String token : List.of(responsavelDeB, editorDeB, semFuncao)) {
			assertThat(temaLido(token)).isEqualTo("deu-retorno");
		}
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente")).as("ler não grava").isEqualTo("0");
	}

	@Test
	void cat2_o_responsavel_grava_cada_um_dos_tres_e_todo_usuario_do_cliente_le() {
		String semFuncao = usuarioDoCliente(2, 292, "nada.b", Map.of());
		for (String tema : List.of("deu-retorno-escuro", "otimiza", "deu-retorno")) {
			var r = gravar(responsavelDeB, "{\"tema\":\"" + tema + "\"}");
			assertThat(status(r)).as(tema).isEqualTo(200);
			assertThat(corpo(r).get("tema").asString()).isEqualTo(tema);
			for (String token : List.of(responsavelDeB, editorDeB, semFuncao)) {
				assertThat(temaLido(token)).isEqualTo(tema);
			}
			assertThat(linhas("SELECT tema FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo(tema);
		}
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente WHERE tenant_id = 2")).as("uma linha por cliente").isEqualTo("1");
	}

	@Test
	void cat3_fora_da_lista_vazio_nulo_de_outro_tipo_ou_com_maiusculas_da_422_e_nada_muda() {
		gravar(responsavelDeB, "{\"tema\":\"otimiza\"}");
		for (String ruim : List.of("\"azul\"", "\"\"", "null", "1", "true", "[\"otimiza\"]", "{\"a\":1}", "\"Otimiza\"", "\"DEU-RETORNO\"", "\"deu-retorno \"",
				"\"escuro\"")) {
			var r = gravar(responsavelDeB, "{\"tema\":" + ruim + "}");
			assertThat(status(r)).as(ruim).isEqualTo(422);
			var r2 = gravar(responsavelDeB, "{\"nome_exibicao\":\"Clinica X\",\"tema\":" + ruim + "}");
			assertThat(status(r2)).as("com nome: " + ruim).isEqualTo(422);
		}
		assertThat(linhas("SELECT tema FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo("otimiza");
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente WHERE nome_exibicao IS NOT NULL")).as("o nome do corpo recusado não é gravado")
				.isEqualTo("0");
	}

	@Test
	void cat3_o_422_aponta_o_campo_tema() {
		var r = gravar(responsavelDeB, "{\"tema\":\"azul\"}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").get(0).get("loc").toString()).contains("tema");
	}

	@Test
	void cat4_quem_nao_e_o_responsavel_recebe_403_nada_muda_e_a_leitura_segue_permitida() {
		gravar(responsavelDeB, "{\"tema\":\"deu-retorno-escuro\"}");
		var r = gravar(editorDeB, "{\"tema\":\"otimiza\"}");
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("responsavel");
		String semFuncao = usuarioDoCliente(2, 292, "nada.b", Map.of());
		assertThat(status(gravar(semFuncao, "{\"tema\":\"otimiza\"}"))).isEqualTo(403);
		assertThat(status(gravar(editorDeB, "{\"nome_exibicao\":\"X\",\"tema\":\"otimiza\"}"))).isEqualTo(403);
		assertThat(status(gravar(null, "{\"tema\":\"otimiza\"}"))).isEqualTo(401);
		assertThat(status(gravar(editorDeB, "{\"tema\":\"azul\"}"))).as("a permissão vem antes da validação").isEqualTo(403);
		assertThat(linhas("SELECT tema FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo("deu-retorno-escuro");
		assertThat(temaLido(editorDeB)).isEqualTo("deu-retorno-escuro");
	}

	@Test
	void cat5_o_corpo_so_com_tema_mantem_o_nome_e_o_logo() {
		byte[] png = ImagensDeTeste.png(30, 30);
		assertThat(status(gravar(responsavelDeB, "{\"nome_exibicao\":\"Clinica Aurora\",\"logo_base64\":\"" + ImagensDeTeste.base64(png) + "\"}")))
				.isEqualTo(200);
		var r = gravar(responsavelDeB, "{\"tema\":\"otimiza\"}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("nome_exibicao").asString()).isEqualTo("Clinica Aurora");
		assertThat(corpo(r).get("tem_logo").asBoolean()).isTrue();
		assertThat(corpo(r).get("tema").asString()).isEqualTo("otimiza");
		assertThat(linhas("SELECT nome_exibicao || '/' || (logo IS NOT NULL) FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo("Clinica Aurora/true");
	}

	@Test
	void cat5_corpo_sem_tema_e_sem_nome_segue_422_e_gravar_nome_ou_logo_mantem_o_tema() {
		assertThat(status(gravar(responsavelDeB, "{}"))).isEqualTo(422);
		assertThat(status(gravar(responsavelDeB, "{\"logo_base64\":null}"))).as("só o logo, sem nome nem tema: o contrato da P3 exige o nome").isEqualTo(422);
		gravar(responsavelDeB, "{\"tema\":\"deu-retorno-escuro\"}");
		assertThat(status(gravar(responsavelDeB, "{\"nome_exibicao\":\"Clinica Aurora\"}"))).isEqualTo(200);
		assertThat(temaLido(responsavelDeB)).isEqualTo("deu-retorno-escuro");
		assertThat(status(gravar(responsavelDeB, "{\"nome_exibicao\":null,\"logo_base64\":null}"))).isEqualTo(200);
		assertThat(temaLido(responsavelDeB)).isEqualTo("deu-retorno-escuro");
		assertThat(
				status(gravar(responsavelDeB, "{\"nome_exibicao\":\"Outro\",\"logo_base64\":\"" + ImagensDeTeste.base64(ImagensDeTeste.png(10, 10)) + "\"}")))
				.isEqualTo(200);
		assertThat(temaLido(responsavelDeB)).isEqualTo("deu-retorno-escuro");
	}

	@Test
	void cat5_nome_e_tema_juntos_gravam_os_dois() {
		var r = gravar(responsavelDeB, "{\"nome_exibicao\":\"Clinica Aurora\",\"tema\":\"otimiza\"}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("nome_exibicao").asString()).isEqualTo("Clinica Aurora");
		assertThat(corpo(r).get("tema").asString()).isEqualTo("otimiza");
		var tiraLogoETrocaTema = gravar(responsavelDeB, "{\"nome_exibicao\":null,\"logo_base64\":null,\"tema\":\"deu-retorno-escuro\"}");
		assertThat(status(tiraLogoETrocaTema)).isEqualTo(200);
		assertThat(corpo(tiraLogoETrocaTema).get("tema").asString()).isEqualTo("deu-retorno-escuro");
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente WHERE nome_exibicao IS NULL")).isEqualTo("1");
	}

	@Test
	void cat6_o_tema_de_um_cliente_nunca_vale_para_outro() {
		String responsavelDeC = usuarioDoCliente(3, 390, "carla.c", Map.of("atendimento_exclusao", "editar"));
		assertThat(status(gravar(responsavelDeB, "{\"tema\":\"deu-retorno-escuro\"}"))).isEqualTo(200);
		assertThat(temaLido(responsavelDeC)).as("C segue no padrão").isEqualTo("deu-retorno");
		assertThat(status(gravar(responsavelDeC, "{\"tema\":\"otimiza\"}"))).isEqualTo(200);
		assertThat(temaLido(responsavelDeB)).as("B segue no dele").isEqualTo("deu-retorno-escuro");
		assertThat(temaLido(editorDeB)).isEqualTo("deu-retorno-escuro");
		assertThat(temaLido(responsavelDeC)).isEqualTo("otimiza");
		assertThat(linhas("SELECT string_agg(tenant_id || '=' || tema, ',' ORDER BY tenant_id) FROM painel_do_cliente"))
				.isEqualTo("2=deu-retorno-escuro,3=otimiza");
	}

	@Test
	void d3_o_cliente_da_instalacao_segue_com_404() {
		String deA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", Map.of("atendimento_exclusao", "editar", "atendimento_indicadores", "ver"));
		assertThat(status(obterFora(ROTA, deA))).isEqualTo(404);
		assertThat(status(gravar(deA, "{\"tema\":\"otimiza\"}"))).isEqualTo(404);
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}
}
