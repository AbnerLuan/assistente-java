package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAP.18 (spec P, P3, D15): {@code GET/PUT /api/cliente/identidade} e {@code GET /api/cliente/identidade/logo}. O logo é conferido pelos bytes (PNG, JPEG, WebP; nunca SVG), tem teto de
 * 256 KiB e de 1024 por 1024, só o responsável troca, e é servido com tipo certo, {@code nosniff} e ETag só para o próprio cliente. O nome de exibição é validado. Sem rede, dados sintéticos.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class IdentidadeDoClienteTest extends BaseDoPainelDoCliente {

	private static final String ROTA = "/api/cliente/identidade";
	private static final String LOGO = "/api/cliente/identidade/logo";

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

	private MvcResult gravarLogo(String token, byte[] imagem) {
		return gravar(token, "{\"nome_exibicao\":null,\"logo_base64\":\"" + ImagensDeTeste.base64(imagem) + "\"}");
	}

	private static String linhas(String consulta) {
		return comoSuperusuario(consulta);
	}

	// --- logo: o que entra ---

	@Test
	void cap18_png_valido_e_gravado_e_devolvido_com_os_mesmos_bytes_nosniff_e_etag() throws Exception {
		byte[] png = ImagensDeTeste.png(200, 100);
		var r = gravarLogo(responsavelDeB, png);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("tem_logo").asBoolean()).isTrue();
		var logo = obterFora(LOGO, editorDeB);
		assertThat(status(logo)).isEqualTo(200);
		assertThat(logo.getResponse().getContentAsByteArray()).isEqualTo(png);
		var h = logo.getResponse();
		assertThat(h.getContentType()).isEqualTo("image/png");
		assertThat(h.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
		assertThat(h.getHeader("Content-Disposition")).startsWith("inline").doesNotContain("attachment;filename=").contains("logo.png");
		assertThat(h.getHeader("ETag")).matches("\"[0-9a-f]{64}\"");
		assertThat(h.getHeader("Cache-Control")).contains("private").doesNotContain("public");
		assertThat(h.getHeader("Vary")).contains("Authorization");
	}

	@Test
	void cap18_jpeg_e_webp_validos_sao_aceitos_cada_um_com_o_seu_tipo() throws Exception {
		byte[] jpeg = ImagensDeTeste.jpeg(64, 64);
		assertThat(status(gravarLogo(responsavelDeB, jpeg))).isEqualTo(200);
		assertThat(obterFora(LOGO, responsavelDeB).getResponse().getContentType()).isEqualTo("image/jpeg");
		byte[] webp = ImagensDeTeste.webpComPerda(120, 60);
		assertThat(status(gravarLogo(responsavelDeB, webp))).isEqualTo(200);
		var r = obterFora(LOGO, responsavelDeB);
		assertThat(r.getResponse().getContentType()).isEqualTo("image/webp");
		assertThat(r.getResponse().getContentAsByteArray()).isEqualTo(webp);
		assertThat(r.getResponse().getHeader("Content-Disposition")).contains("logo.webp");
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente WHERE tenant_id = 2")).as("uma linha por cliente").isEqualTo("1");
	}

	@Test
	void cap18_svg_html_disfarcado_de_png_e_gif_sao_recusados_com_415_e_nada_e_gravado() {
		var recusados = List.of("<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\"/>", "<html><script>alert(1)</script></html>",
				"<?xml version=\"1.0\"?><svg/>", "GIF89a\u0001\u0000\u0001\u0000", "%PDF-1.4 sintetico", "MZ\u0090\u0000");
		for (String conteudo : recusados) {
			var r = gravar(responsavelDeB, "{\"nome_exibicao\":null,\"logo_base64\":\"" + ImagensDeTeste.base64(conteudo) + "\"}");
			assertThat(status(r)).as(conteudo).isEqualTo(415);
		}
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void cap18_o_tipo_vem_dos_bytes_e_nao_do_nome_nem_do_que_o_cliente_diz() {
		// o corpo não tem campo de tipo nem de nome de arquivo: um campo a mais é 422, e o HTML com "image/png" no texto continua 415
		var r = gravar(responsavelDeB, "{\"nome_exibicao\":null,\"logo_base64\":\"" + ImagensDeTeste.base64("<html>image/png logo.png</html>")
				+ "\",\"tipo\":\"image/png\"}");
		assertThat(status(r)).isIn(415, 422);
		var r2 = gravar(responsavelDeB,
				"{\"nome_exibicao\":null,\"logo_base64\":\"" + ImagensDeTeste.base64(ImagensDeTeste.png(10, 10)) + "\",\"tipo\":\"image/svg+xml\"}");
		assertThat(status(r2)).isEqualTo(422);
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void cap18_o_teto_e_de_256_kib_inclusive_e_acima_dele_413() {
		byte[] noTeto = ImagensDeTeste.ateOTamanho(ImagensDeTeste.png(10, 10), 256 * 1024);
		assertThat(status(gravarLogo(responsavelDeB, noTeto))).isEqualTo(200);
		byte[] acima = ImagensDeTeste.ateOTamanho(ImagensDeTeste.png(10, 10), 256 * 1024 + 1);
		assertThat(status(gravarLogo(responsavelDeB, acima))).isEqualTo(413);
		assertThat(linhas("SELECT octet_length(logo) FROM painel_do_cliente WHERE tenant_id = 2")).as("o logo anterior segue")
				.isEqualTo(String.valueOf(256 * 1024));
	}

	@Test
	void cap18_corpo_enorme_da_413_sem_ler_tudo_e_texto_base64_acima_do_teto_tambem() {
		byte[] enorme = ImagensDeTeste.ateOTamanho(ImagensDeTeste.png(10, 10), 2 * 1024 * 1024);
		assertThat(status(gravarLogo(responsavelDeB, enorme))).isEqualTo(413);
		// base64 de 300 KiB: acima do teto do logo e abaixo do teto do corpo (1 MiB): recusa pelo tamanho antes de decodificar
		byte[] grande = ImagensDeTeste.ateOTamanho(ImagensDeTeste.png(10, 10), 300 * 1024);
		assertThat(status(gravarLogo(responsavelDeB, grande))).isEqualTo(413);
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void cap18_imagem_maior_que_1024_por_1024_da_422_e_1024_por_1024_passa() {
		assertThat(status(gravarLogo(responsavelDeB, ImagensDeTeste.png(1025, 10)))).isEqualTo(422);
		assertThat(status(gravarLogo(responsavelDeB, ImagensDeTeste.png(10, 1025)))).isEqualTo(422);
		assertThat(status(gravarLogo(responsavelDeB, ImagensDeTeste.jpeg(1025, 1025)))).isEqualTo(422);
		assertThat(status(gravarLogo(responsavelDeB, ImagensDeTeste.webpSemPerda(1025, 1)))).isEqualTo(422);
		assertThat(status(gravarLogo(responsavelDeB, ImagensDeTeste.webpEstendido(5000, 5000)))).isEqualTo(422);
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
		assertThat(status(gravarLogo(responsavelDeB, ImagensDeTeste.png(1024, 1024)))).isEqualTo(200);
	}

	@Test
	void cap18_cabecalho_truncado_e_base64_invalido_dao_422() {
		var soAssinatura = new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
		assertThat(status(gravarLogo(responsavelDeB, soAssinatura))).isEqualTo(422);
		for (String ruim : List.of("nao e base64!", "iVBOR$$$", "data:image/png;base64,iVBORw0KGgo=", "iVBORw0KGgo", "", " ")) {
			var r = gravar(responsavelDeB, "{\"nome_exibicao\":null,\"logo_base64\":\"" + ruim + "\"}");
			assertThat(status(r)).as("[" + ruim + "]").isEqualTo(422);
		}
		assertThat(status(gravar(responsavelDeB, "{\"nome_exibicao\":null,\"logo_base64\":123}"))).isEqualTo(422);
		assertThat(status(gravar(responsavelDeB, "{\"nome_exibicao\":null,\"logo_base64\":[\"x\"]}"))).isEqualTo(422);
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void cap18_logo_null_tira_o_logo_e_logo_ausente_mantem() {
		gravarLogo(responsavelDeB, ImagensDeTeste.png(30, 30));
		assertThat(status(gravar(responsavelDeB, "{\"nome_exibicao\":\"Clinica Aurora\"}"))).isEqualTo(200);
		assertThat(status(obterFora(LOGO, editorDeB))).as("sem a chave, o logo fica").isEqualTo(200);
		var r = gravar(responsavelDeB, "{\"nome_exibicao\":\"Clinica Aurora\",\"logo_base64\":null}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("tem_logo").asBoolean()).isFalse();
		assertThat(status(obterFora(LOGO, editorDeB))).isEqualTo(404);
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente WHERE logo IS NOT NULL OR logo_tipo IS NOT NULL OR logo_sha256 IS NOT NULL")).isEqualTo("0");
	}

	@Test
	void cap18_sem_logo_o_get_do_logo_da_404() {
		assertThat(status(obterFora(LOGO, responsavelDeB))).isEqualTo(404);
	}

	@Test
	void cap18_if_none_match_com_o_etag_atual_da_304_sem_corpo_e_com_o_antigo_devolve_o_novo() throws Exception {
		gravarLogo(responsavelDeB, ImagensDeTeste.png(30, 30));
		String etag = obterFora(LOGO, responsavelDeB).getResponse().getHeader("ETag");
		var r = chamarComEtag(etag);
		assertThat(status(r)).isEqualTo(304);
		assertThat(r.getResponse().getContentAsByteArray()).isEmpty();
		assertThat(r.getResponse().getHeader("ETag")).isEqualTo(etag);
		byte[] novo = ImagensDeTeste.png(31, 31);
		gravarLogo(responsavelDeB, novo);
		var depois = chamarComEtag(etag);
		assertThat(status(depois)).isEqualTo(200);
		assertThat(depois.getResponse().getContentAsByteArray()).isEqualTo(novo);
	}

	private MvcResult chamarComEtag(String etag) {
		return br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(() -> mvc.perform(
				org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(LOGO).header("Authorization", "Bearer " + responsavelDeB)
						.header("If-None-Match", etag))
				.andReturn());
	}

	// --- quem pode ---

	@Test
	void cap18_quem_nao_e_o_responsavel_recebe_403_e_nada_muda() {
		gravarLogo(responsavelDeB, ImagensDeTeste.png(20, 20));
		var antes = linhas("SELECT logo_sha256 FROM painel_do_cliente WHERE tenant_id = 2");
		var r = gravarLogo(editorDeB, ImagensDeTeste.png(21, 21));
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("responsavel");
		assertThat(status(gravar(editorDeB, "{\"nome_exibicao\":\"Invasor\"}"))).isEqualTo(403);
		String semFuncao = usuarioDoCliente(2, 292, "nada.b", Map.of());
		assertThat(status(gravar(semFuncao, "{\"nome_exibicao\":\"Invasor\"}"))).isEqualTo(403);
		assertThat(status(gravar(null, "{\"nome_exibicao\":\"Invasor\"}"))).isEqualTo(401);
		assertThat(linhas("SELECT logo_sha256 FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo(antes);
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente WHERE nome_exibicao IS NOT NULL")).isEqualTo("0");
	}

	@Test
	void cap18_a_validacao_do_corpo_vem_depois_da_permissao_quem_nao_pode_nem_ve_o_422() {
		assertThat(status(gravar(editorDeB, "{}"))).isEqualTo(403);
		assertThat(status(gravar(editorDeB, "{\"nome_exibicao\":1,\"extra\":true}"))).isEqualTo(403);
	}

	@Test
	void d15_qualquer_usuario_do_cliente_le_o_nome_e_o_logo() {
		gravar(responsavelDeB, "{\"nome_exibicao\":\"Clinica Aurora\"}");
		gravarLogo(responsavelDeB, ImagensDeTeste.png(20, 20));
		String semFuncao = usuarioDoCliente(2, 292, "nada.b", Map.of());
		for (String token : List.of(editorDeB, semFuncao)) {
			var lido = obterFora(ROTA, token);
			assertThat(status(lido)).isEqualTo(200);
			assertThat(corpo(lido).get("nome").asString()).isEqualTo("Clinica Sintetica B");
			assertThat(corpo(lido).get("tem_logo").asBoolean()).isTrue();
			assertThat(status(obterFora(LOGO, token))).isEqualTo(200);
		}
		assertThat(status(obterFora(ROTA, null))).isEqualTo(401);
		assertThat(status(obterFora(LOGO, null))).isEqualTo(401);
	}

	// --- onde existe ---

	@Test
	void d3_o_cliente_da_instalacao_recebe_404_nas_tres_rotas_e_nada_e_gravado() {
		String deA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", Map.of("atendimento_exclusao", "editar", "atendimento_indicadores", "ver"));
		assertThat(status(obterFora(ROTA, deA))).isEqualTo(404);
		assertThat(status(obterFora(LOGO, deA))).isEqualTo(404);
		assertThat(status(gravar(deA, "{\"nome_exibicao\":\"X\"}"))).isEqualTo(404);
		assertThat(status(gravarLogo(deA, ImagensDeTeste.png(10, 10)))).isEqualTo(404);
		String deAsemFuncao = usuarioDoCliente(1, 191, "ana2.a", Map.of());
		assertThat(status(gravar(deAsemFuncao, "{\"nome_exibicao\":\"X\"}"))).as("404 e não 403").isEqualTo(404);
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	// --- isolamento entre clientes ---

	@Test
	void cap18_o_logo_de_um_cliente_nunca_e_servido_para_outro() throws Exception {
		String responsavelDeC = usuarioDoCliente(3, 390, "carla.c", Map.of("atendimento_exclusao", "editar"));
		byte[] deB = ImagensDeTeste.png(50, 40);
		assertThat(status(gravarLogo(responsavelDeB, deB))).isEqualTo(200);
		assertThat(status(obterFora(LOGO, responsavelDeC))).as("C não tem logo: nunca o de B").isEqualTo(404);
		assertThat(corpo(obterFora(ROTA, responsavelDeC)).get("tem_logo").asBoolean()).isFalse();
		byte[] deC = ImagensDeTeste.jpeg(40, 50);
		assertThat(status(gravarLogo(responsavelDeC, deC))).isEqualTo(200);
		assertThat(obterFora(LOGO, responsavelDeC).getResponse().getContentAsByteArray()).isEqualTo(deC);
		assertThat(obterFora(LOGO, responsavelDeB).getResponse().getContentAsByteArray()).as("B continua com o seu").isEqualTo(deB);
		assertThat(obterFora(LOGO, editorDeB).getResponse().getContentAsByteArray()).isEqualTo(deB);
		// o ETag de B não faz C receber 304 do logo de C
		String etagDeB = obterFora(LOGO, responsavelDeB).getResponse().getHeader("ETag");
		var deCcomEtagDeB = br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(() -> mvc.perform(
				org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(LOGO).header("Authorization", "Bearer " + responsavelDeC)
						.header("If-None-Match", etagDeB))
				.andReturn());
		assertThat(status(deCcomEtagDeB)).isEqualTo(200);
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente WHERE tenant_id IN (2, 3) AND logo IS NOT NULL")).isEqualTo("2");
	}

	@Test
	void cap18_o_nome_de_um_cliente_nao_aparece_no_painel_de_outro() {
		String responsavelDeC = usuarioDoCliente(3, 390, "carla.c", Map.of("atendimento_exclusao", "editar", "atendimento_indicadores", "ver"));
		gravar(responsavelDeB, "{\"nome_exibicao\":\"Clinica Aurora de B\"}");
		var painelDeC = corpo(painelComo(responsavelDeC)).get("cliente");
		assertThat(painelDeC.get("nome_exibicao").isNull()).isTrue();
		assertThat(painelDeC.get("tem_logo").asBoolean()).isFalse();
		assertThat(painelDeC.get("nome").asString()).isEqualTo("Clinica Sintetica C");
	}

	// --- o painel mostra ---

	@Test
	void d15_o_painel_traz_o_nome_de_exibicao_e_se_ha_logo() {
		var antes = corpo(painelComo(editorDeB)).get("cliente");
		assertThat(antes.get("nome_exibicao").isNull()).isTrue();
		assertThat(antes.get("tem_logo").asBoolean()).isFalse();
		gravar(responsavelDeB, "{\"nome_exibicao\":\"Clinica Aurora\",\"logo_base64\":\"" + ImagensDeTeste.base64(ImagensDeTeste.png(20, 20)) + "\"}");
		var depois = corpo(painelComo(editorDeB)).get("cliente");
		assertThat(depois.get("nome").asString()).isEqualTo("Clinica Sintetica B");
		assertThat(depois.get("nome_exibicao").asString()).isEqualTo("Clinica Aurora");
		assertThat(depois.get("tem_logo").asBoolean()).isTrue();
	}

	// --- nome de exibição ---

	@Test
	void d15_nome_valido_e_aparado_com_acento_e_emoji_e_vazio_volta_ao_nome_do_cliente() {
		var r = gravar(responsavelDeB, "{\"nome_exibicao\":\"  Clínica Aurora 🌿  \"}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("nome_exibicao").asString()).isEqualTo("Clínica Aurora 🌿");
		for (String vazio : List.of("{\"nome_exibicao\":\"\"}", "{\"nome_exibicao\":\"   \"}", "{\"nome_exibicao\":null}")) {
			assertThat(status(gravar(responsavelDeB, "{\"nome_exibicao\":\"Outro\"}"))).isEqualTo(200);
			var limpo = gravar(responsavelDeB, vazio);
			assertThat(status(limpo)).as(vazio).isEqualTo(200);
			assertThat(corpo(limpo).get("nome_exibicao").isNull()).as(vazio).isTrue();
		}
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente WHERE nome_exibicao IS NOT NULL")).isEqualTo("0");
	}

	@Test
	void d15_nome_com_60_caracteres_passa_e_com_61_da_422() {
		assertThat(status(gravar(responsavelDeB, "{\"nome_exibicao\":\"" + "a".repeat(60) + "\"}"))).isEqualTo(200);
		assertThat(status(gravar(responsavelDeB, "{\"nome_exibicao\":\"" + "a".repeat(61) + "\"}"))).isEqualTo(422);
		// 60 emojis (pontos de código, não unidades UTF-16)
		assertThat(status(gravar(responsavelDeB, "{\"nome_exibicao\":\"" + "🌿".repeat(60) + "\"}"))).isEqualTo(200);
		assertThat(status(gravar(responsavelDeB, "{\"nome_exibicao\":\"" + "🌿".repeat(61) + "\"}"))).isEqualTo(422);
		assertThat(linhas("SELECT nome_exibicao FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo("🌿".repeat(60));
	}

	@Test
	void d15_nome_com_nul_controle_quebra_de_linha_ou_direcao_de_texto_da_422() {
		for (String ruim : List.of("a\\u0000b", "a\\nb", "a\\tb", "a\\u0007b", "a\\u001bb", "a\\u0085b", "a\\u2028b", "a\\u2029b", "a\\u202eb", "a\\u2066b",
				"a\\u200fb",
				"a\\u007fb", "a\\u0001", "a\\u200bb", "a\\u2060b", "a\\ufeffb", "a\\u200db", "a\\u00adb")) {
			var r = gravar(responsavelDeB, "{\"nome_exibicao\":\"" + ruim + "\"}");
			assertThat(status(r)).as(ruim).isEqualTo(422);
		}
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void d15_corpo_invalido_da_422_e_nunca_grava() {
		for (String corpo : List.of("{}", "{\"logo_base64\":null}", "{\"nome_exibicao\":1}", "{\"nome_exibicao\":true}", "{\"nome_exibicao\":[\"a\"]}",
				"{\"nome_exibicao\":\"a\",\"extra\":1}", "[]", "\"x\"", "null", "{", "", "nao e json", "{\"nome_exibicao\":{\"a\":1}}")) {
			int s = status(gravar(responsavelDeB, corpo));
			assertThat(s).as("[" + corpo + "]").isBetween(400, 499);
		}
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void d15_a_resposta_do_put_e_a_do_get() {
		var put = gravar(responsavelDeB, "{\"nome_exibicao\":\"Clinica Aurora\"}");
		assertThat(corpo(put)).isEqualTo(corpo(obterFora(ROTA, responsavelDeB)));
		var chaves = new java.util.ArrayList<String>();
		corpo(put).propertyNames().forEach(chaves::add);
		assertThat(chaves).containsExactly("nome", "nome_exibicao", "tem_logo", "tema");
	}

	// --- equipe ("ver como") ---

	@Test
	void d18_a_equipe_em_acesso_editar_troca_a_identidade_e_em_acesso_ver_so_le() {
		gravarLogo(responsavelDeB, ImagensDeTeste.png(20, 20));
		String ver = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null));
		assertThat(status(obterFora(ROTA, ver))).isEqualTo(200);
		assertThat(status(obterFora(LOGO, ver))).isEqualTo(200);
		var recusada = gravar(ver, "{\"nome_exibicao\":\"Equipe\"}");
		assertThat(status(recusada)).isEqualTo(403);
		String editar = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "ajustar o logo a pedido"));
		assertThat(status(gravar(editar, "{\"nome_exibicao\":\"Equipe\"}"))).isEqualTo(200);
		assertThat(linhas("SELECT nome_exibicao FROM painel_do_cliente WHERE tenant_id = 2")).isEqualTo("Equipe");
	}

	// --- banco ---

	@Test
	void d15_o_banco_recusa_svg_logo_incompleto_e_acima_do_teto() {
		var banco = PostgresDeTeste.compartilhado();
		org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> banco.semearComoDono(2,
				"INSERT INTO painel_do_cliente (logo, logo_tipo, logo_sha256) VALUES ('\\x3c737667'::bytea, 'image/svg+xml', repeat('a', 64))"));
		org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> banco.semearComoDono(2,
				"INSERT INTO painel_do_cliente (logo, logo_tipo) VALUES ('\\x89504e47'::bytea, 'image/png')"));
		org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> banco.semearComoDono(2,
				"INSERT INTO painel_do_cliente (nome_exibicao) VALUES (repeat('a', 61))"));
		org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> banco.semearComoDono(2,
				"INSERT INTO painel_do_cliente (logo, logo_tipo, logo_sha256) VALUES (decode(repeat('00', 262145), 'hex'), 'image/png', repeat('a', 64))"));
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void c2_cliente_pendente_le_mas_nao_grava_o_nome_nem_o_logo() {
		criarCliente(4, "Clinica Pendente", "pendente");
		String pendente = usuarioDoCliente(4, 490, "pat.p", Map.of("atendimento_exclusao", "editar"));
		assertThat(status(obterFora(ROTA, pendente))).isEqualTo(200);
		assertThat(status(obterFora("/api/cliente/uso", pendente))).isEqualTo(200);
		var r = gravar(pendente, "{\"nome_exibicao\":\"Invasor\"}");
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("cliente_pendente");
		assertThat(status(gravarLogo(pendente, ImagensDeTeste.png(10, 10)))).isEqualTo(403);
		assertThat(linhas("SELECT count(*) FROM painel_do_cliente WHERE tenant_id = 4")).isEqualTo("0");
	}

	@Test
	void d19_o_422_das_rotas_da_p3_e_da_p2_tem_o_formato_de_detalhe_do_pydantic() {
		assertThat(corpo(gravar(responsavelDeB, "{}")).get("detail").toString())
				.isEqualTo("[{\"loc\":[\"body\",\"nome_exibicao\"],\"msg\":\"Field required\"}]");
		var longo = gravar(responsavelDeB, "{\"nome_exibicao\":\"" + "a".repeat(61) + "\"}");
		assertThat(corpo(longo).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"nome_exibicao\"]");
		assertThat(corpo(longo).get("detail").get(0).get("msg").asString()).startsWith("String should have at most");
		var extra = gravar(responsavelDeB, "{\"nome_exibicao\":null,\"x\":1}");
		assertThat(corpo(extra).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"x\"]");
		// P2: o PUT do número e os primeiros passos
		numeroDoCliente(2, 201, "atend-c2-1", "conectado");
		String editor = usuarioDoCliente(2, 293, "cfg.b", Map.of("cliente_config", "editar"));
		var p2 = pedirFora("PUT", "/api/cliente/atendimento/201", editor, "{\"como_responde\":\"sombra\"}");
		assertThat(status(p2)).isEqualTo(422);
		var d = corpo(p2).get("detail").get(0);
		assertThat(d.get("loc").toString()).isEqualTo("[\"body\",\"como_responde\"]");
		assertThat(d.get("msg").asString()).isNotBlank();
		var passos = pedirFora("POST", "/api/cliente/primeiros-passos", editor, "{}");
		assertThat(corpo(passos).get("detail").toString()).isEqualTo("[{\"loc\":[\"body\",\"acao\"],\"msg\":\"Field required\"}]");
	}
}
