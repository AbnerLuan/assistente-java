package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA14.22 (formato cru, D8), CA14.23 (herdados, D16) e CA14.24 (trava, D5): o texto cru do corpo, compacto, UTF-8 sem escape, reais pelo
 * repr do Python; 413 acima de 1 MiB, 400 para UTF-8 invalido antes do token, string_unicode e nenhum input no 422; zero POST
 * /v1/messages e nada fora do loopback.
 */
class FormatoCruEHerdadosTest extends BaseDoPainelDoAtendimento {

	// --- CA14.22 ---

	@Test
	void ca14_22_detalhe_em_texto_cru_compacto_utf8_na_ordem_da_d8() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "Zé Ñandu");
		var r = get("/conversas/" + c);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("{\"conversa_id\":" + c + ",\"numero_id\":" + numA + ",\"numero_apelido\":\"João - Vendas\","
				+ "\"jid\":\"" + CLI + "\",\"nome\":\"Zé Ñandu\",\"estado\":\"ia\",\"ultimo_cliente_em\":null,\"ultimo_humano_em\":null,"
				+ "\"aguardando_humano_desde\":null,\"ultima_mensagem_em\":null,\"bloqueado\":false,\"ia_desligada\":false,\"ultima_mensagem\":null,"
				+ "\"motivo_transferencia\":null,\"pedidos\":[],\"mensagens\":[],\"mensagens_anteriores\":false,\"eventos\":[],\"nao_lida\":false}");
		assertThat(r.bytes()).isEqualTo(r.corpo().getBytes(StandardCharsets.UTF_8));
		assertThat(r.corpo()).doesNotContain("\\u00");
	}

	@Test
	void ca14_22_pedido_com_json_gravado_sai_com_o_float_do_python_1_5e_07() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		semearPedido(c, "p1", "real", "2026-10-12T09:00:00", "2026-10-12T09:00:01", null, null);
		jdbc.sql("UPDATE atendimento_pedido SET mensagens_json = '[{\"texto\": \"olá\", \"n\": 1.5e-07}]' WHERE pedido_id = 'p1'").update();
		var r = get("/conversas/" + c);
		assertThat(r.corpo()).contains("\"mensagens\":[{\"texto\":\"olá\",\"n\":1.5e-07}]");
	}

	@Test
	void ca14_22_evento_com_dados_json_relido_e_reescrito_compacto() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		semearEvento(c, "estado", "ia", "humano", "painel", "{\"a\": 1.0, \"b\": [1, 2], \"c\": \"é\"}", "2026-10-12T09:00:00");
		assertThat(get("/conversas/" + c).corpo()).contains("\"dados\":{\"a\":1.0,\"b\":[1,2],\"c\":\"é\"}");
	}

	@Test
	void ca14_22_config_em_texto_cru_limite_1_0_e_ordem_das_colunas() {
		config(numA, "limite_diario_usd", 1.0);
		var r = get("/numeros/" + numA + "/config");
		assertThat(r.corpo()).startsWith("{\"numero_id\":" + numA + ",\"modo\":\"desligado\",\"agente_id\":null,\"limite_diario_usd\":1.0,")
				.contains(",\"papel\":\"atendimento\",\"comandos_autorizados\":[],\"provedor\":\"empresa\",\"provedor_configurado\":true,"
						+ "\"endpoint_configurado\":true,\"gateway_ativo\":false,\"ia_editavel_aqui\":true}");
	}

	@Test
	void ca14_22_custos_0_0_e_apagar_titular_nas_duas_ordens() {
		assertThat(get("/numeros/" + numA + "/custos").corpo()).contains("\"hoje\":0.0,\"ultimos_30_dias\":0.0");
		assertThat(delete("/contatos/" + numA + "/" + CLI_TEL).corpo())
				.isEqualTo("{\"conversas\":0,\"mensagens\":0,\"pedidos\":0,\"eventos\":0,\"uso_anonimizado\":0,\"assistente_fios\":0}");
		conversaDoAtendimento(numA, CLI, "ia", "A");
		assertThat(delete("/contatos/" + numA + "/" + CLI_TEL).corpo())
				.isEqualTo("{\"conversas\":1,\"assistente_fios\":0,\"mensagens\":0,\"pedidos\":0,\"eventos\":0,\"uso_anonimizado\":0}");
	}

	@Test
	void ca14_22_a_imagem_sai_com_os_quatro_cabecalhos_e_content_type_sem_charset() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		long m = mensagem(c, "user", "[imagem] f", "2026-10-12T09:00:00", "WA1");
		evo.midia(PNG);
		var r = get("/conversas/" + c + "/mensagens/" + m + "/imagem");
		assertThat(r.cabecalho("Content-Type")).isEqualTo("image/png");
		assertThat(r.cabecalho("Cache-Control")).isEqualTo("no-store");
		assertThat(r.cabecalho("X-Content-Type-Options")).isEqualTo("nosniff");
		assertThat(r.cabecalho("Content-Disposition")).isEqualTo("inline");
	}

	// --- CA14.23: nas rotas com corpo ---

	static List<String[]> comCorpo() {
		return List.of(new String[]{"POST", "/conversas/{c}/estado"}, new String[]{"POST", "/conversas/{c}/mensagens"},
				new String[]{"PUT", "/numeros/{n}/config"}, new String[]{"POST", "/numeros/{n}/bloqueios"});
	}

	static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> rotasComCorpo() {
		return comCorpo().stream().map(r -> org.junit.jupiter.params.provider.Arguments.of(r[0], r[1]));
	}

	private String url(String modelo) {
		long c = conversaId(numA, CLI) != null ? conversaId(numA, CLI) : conversaDoAtendimento(numA, CLI, "ia", "A");
		return API + modelo.replace("{c}", "" + c).replace("{n}", "" + numA);
	}

	@ParameterizedTest(name = "{0} {1}")
	@org.junit.jupiter.params.provider.MethodSource("rotasComCorpo")
	void ca14_23_corpo_acima_de_1_mib_da_413(String metodo, String modelo) {
		var enorme = ("{\"x\":\"" + "a".repeat(1024 * 1024 + 10) + "\"}").getBytes(StandardCharsets.UTF_8);
		assertThat(http(metodo, url(modelo), tokenDoDono, enorme).status()).isEqualTo(413);
	}

	@ParameterizedTest(name = "{0} {1}")
	@org.junit.jupiter.params.provider.MethodSource("rotasComCorpo")
	void ca14_23_utf8_invalido_da_400_so_com_token_valido_e_401_sem_ele(String metodo, String modelo) {
		byte[] ruim = new byte[]{'{', '"', 'a', '"', ':', '"', (byte) 0xff, (byte) 0xfe, '"', '}'};
		// FI-1, regra 4: o token vem antes do corpo
		assertThat(http(metodo, url(modelo), null, ruim).status()).isEqualTo(401);
		assertThat(http(metodo, url(modelo), "lixo", ruim).status()).isEqualTo(401);
		assertThat(http(metodo, url(modelo), tokenDoDono, ruim).status()).isEqualTo(400);
	}

	@ParameterizedTest(name = "{0} {1}")
	@org.junit.jupiter.params.provider.MethodSource("rotasComCorpo")
	void ca14_23_422_nunca_ecoa_o_input(String metodo, String modelo) {
		var r = http(metodo, url(modelo), tokenDoDono,
				"{\"estado\":\"SEGREDO-ECO\",\"chave\":1,\"texto\":\"SEGREDO-ECO\",\"agrupamento_s\":\"SEGREDO-ECO\",\"jid\":5}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.corpo()).doesNotContain("SEGREDO-ECO").doesNotContain("\"input\"");
		for (var e : r.json().get("detail")) {
			assertThat(chaves(e)).containsExactlyInAnyOrder("loc", "msg");
		}
	}

	@Test
	void ca14_23_surrogate_solto_escapado_no_json_da_string_unicode() {
		var r = post("/numeros/" + numA + "/bloqueios", "{\"jid\":\"5542999990001\",\"motivo\":\"a\\ud83db\"}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.tipos422()).containsExactly("string_unicode");
		assertThat(contar("bloqueio_contato", "")).isZero();
	}

	// --- CA14.24 ---

	@Test
	void ca14_24_so_a_evolution_falsa_recebe_pedidos_e_nada_vaza_a_chave_nem_o_token() {
		long c = conversaDoAtendimento(numA, CLI, "ia", "A");
		long m = mensagem(c, "user", "[imagem] f", "2026-10-12T09:00:00", "WA1");
		evo.midia(JPEG);
		evo.corpoDosGrupos("[]");
		enviarMensagem(c, CH1, "oi");
		get("/conversas/" + c + "/mensagens/" + m + "/imagem");
		get("/numeros/" + numA + "/grupos");
		put("/numeros/" + numA + "/config", "{\"ia_modelo\":\"claude-sonnet-5\"}");
		var rotas = evo.pedidos().stream().map(p -> EvolutionFalsa.rota(p.metodo(), p.caminho())).distinct().toList();
		assertThat(rotas).isSubsetOf("sendtext", "midia", "grupos");
		assertThat(evo.estranhas()).isEmpty();
		assertThat(evo.semChave()).isEmpty();
		assertThat(PonteDasFalsas.anthropicPedidos()).as("empresa: nenhum pedido a Anthropic, nem /v1/models").isZero();
		assertThat(log.tudo()).doesNotContain(EvolutionFalsa.CHAVE).doesNotContain(PonteDasFalsas.anthropicChave());
		for (var p : evo.pedidos()) {
			assertThat(p.corpo() == null ? "" : p.corpo()).doesNotContain(PonteDasFalsas.anthropicChave());
		}
	}
}
