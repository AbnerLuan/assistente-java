package br.com.confirmia.assistente.equipe.leads;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * QA da spec LD (LD2): ataques à rota pública {@code POST /api/site/lead}. Corpo malformado e de tipo errado, texto estranho (unicode, RTL, controle, surrogate solto), WhatsApp em
 * formas limite, campanha hostil, tamanho do corpo, envios simultâneos, IP forjado e as bordas de 24 h. Números inventados 5542900000001 em diante; carteiro falso; sem rede.
 */
class LeadsDoSiteQuebraQaTest extends BaseDosLeads {

	/** Um corpo com o nome (já em JSON cru) e o resto válido. */
	private static String comNomeCru(String nomeJson) {
		return "{\"nome\":" + nomeJson + ",\"whatsapp\":\"" + NUMERO
				+ "\",\"nicho\":\"estetica\",\"pagina\":\"/estetica/\",\"politica_versao\":\"4\",\"site\":\"\"}";
	}

	private static String comCampanhaCrua(String campanhaJson) {
		return "{\"nome\":\"Ana Teste\",\"whatsapp\":\"" + NUMERO + "\",\"nicho\":\"estetica\",\"pagina\":\"/estetica/\",\"campanha\":" + campanhaJson
				+ ",\"politica_versao\":\"4\",\"site\":\"\"}";
	}

	private String nomeGravado() {
		return (String) leads().getFirst().get("nome");
	}

	private static String numeroDe(int i) {
		return "42 99000-" + String.format("%04d", i);
	}

	// ---------- corpo malformado, nao JSON, tipo errado ----------

	@ParameterizedTest
	@ValueSource(strings = {"", "{", "{\"nome\":", "null", "123", "\"texto\"", "true", "[]", "[{}]", "{}", "{'nome':'x'}", "\u0000\u0001"})
	void ca_ld2_corpo_malformado_ou_que_nao_e_objeto_da_4xx_sem_gravar(String corpo) {
		var r = enviarLead(corpo);
		assertThat(status(r)).as(texto(r)).isBetween(400, 499);
		assertThat(totalDeLeads()).isZero();
	}

	@Test
	void ca_ld2_corpo_valido_mas_sem_content_type_json_ou_como_texto_nao_grava_e_nao_da_500() {
		var semTipo = MockMvcRequestBuilders.post(ROTA).content(lead().getBytes(StandardCharsets.UTF_8)).with(r -> {
			r.setRemoteAddr("203.0.113.7");
			return r;
		});
		var comoTexto = MockMvcRequestBuilders.post(ROTA).contentType(MediaType.TEXT_PLAIN).content(lead().getBytes(StandardCharsets.UTF_8)).with(r -> {
			r.setRemoteAddr("203.0.113.8");
			return r;
		});
		var comoForm = MockMvcRequestBuilders.post(ROTA).contentType(MediaType.APPLICATION_FORM_URLENCODED).param("nome", "Ana Teste")
				.param("whatsapp", NUMERO).with(r -> {
					r.setRemoteAddr("203.0.113.9");
					return r;
				});
		for (var pedido : List.of(semTipo, comoTexto, comoForm)) {
			var r = ForaDoContexto.chamar(() -> chamar(pedido));
			assertThat(status(r)).as(texto(r)).isBetween(400, 499);
		}
		assertThat(totalDeLeads()).isZero();
	}

	@Test
	void ca_ld2_metodo_errado_nao_vaza_nem_da_500() {
		for (String metodo : new String[]{"GET", "PUT", "DELETE", "PATCH"}) {
			var r = enviar(metodo, ROTA, null, lead());
			assertThat(status(r)).as(metodo).isIn(401, 403, 404, 405);
		}
		assertThat(totalDeLeads()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"\"nome\":123", "\"nome\":null", "\"nome\":[\"Ana\"]", "\"nome\":{\"a\":1}", "\"nome\":true", "\"whatsapp\":5542900000001",
			"\"whatsapp\":null", "\"whatsapp\":[\"42 90000-0001\"]", "\"nicho\":[\"estetica\"]", "\"nicho\":null", "\"nicho\":1", "\"volume\":20",
			"\"volume\":[\"ate_20\"]", "\"volume\":true", "\"pagina\":1", "\"pagina\":null", "\"pagina\":[\"/\"]", "\"campanha\":\"utm\"", "\"campanha\":[]",
			"\"campanha\":5", "\"politica_versao\":4", "\"politica_versao\":null"})
	void ca_ld2_campo_com_tipo_errado_da_422_e_nao_grava(String campoComTipoErrado) {
		String campo = campoComTipoErrado.substring(1, campoComTipoErrado.indexOf('"', 1));
		var corpo = new LinkedHashMap<String, String>();
		corpo.put("nome", "\"Ana Teste\"");
		corpo.put("whatsapp", "\"" + NUMERO + "\"");
		corpo.put("nicho", "\"estetica\"");
		corpo.put("volume", "\"20_50\"");
		corpo.put("pagina", "\"/estetica/\"");
		corpo.put("politica_versao", "\"4\"");
		corpo.put("campanha", "{}");
		corpo.put(campo, campoComTipoErrado.substring(campoComTipoErrado.indexOf(':') + 1));
		var json = new StringBuilder("{");
		corpo.forEach((k, v) -> json.append(json.length() > 1 ? "," : "").append('"').append(k).append("\":").append(v));
		json.append('}');
		var r = enviarLead(json.toString());
		assertThat(status(r)).as(campoComTipoErrado + " -> " + texto(r)).isEqualTo(422);
		assertThat(totalDeLeads()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"5", "true", "false", "[]", "{}", "\"x\"", "\"\\u200b\"", "\"0\""})
	void ca_ld2_isca_com_qualquer_valor_que_nao_seja_vazio_ou_nulo_responde_202_e_nao_grava(String isca) {
		String base = lead("site", null);
		var r = enviarLead(base.substring(0, base.length() - 1) + ",\"site\":" + isca + "}");
		assertThat(status(r)).as(texto(r)).isEqualTo(202);
		assertThat(corpo(r).get("ok").asBoolean()).isTrue();
		assertThat(totalDeLeads()).isZero();
	}

	@Test
	void ca_ld2_a_resposta_e_a_mesma_para_isca_limite_repetido_e_gravado() {
		var gravado = texto(enviarLead(lead()));
		var repetido = texto(enviarLead(lead()));
		var isca = texto(enviarLead(lead("site", "bot")));
		assertThat(gravado).isEqualTo("{\"ok\":true}").isEqualTo(repetido).isEqualTo(isca);
	}

	// ---------- nome ----------

	@Test
	void ca_ld3_nome_com_unicode_acento_cjk_rtl_e_emoji_e_gravado_exatamente_como_veio() {
		String[] nomes = {"José Ângela Müller", "李雷", "مرحبا بك", "דוד כהן", "Ana 😀", "😀😀", "Ana\u200f", "Zoë"};
		int i = 1;
		for (String nome : nomes) {
			var r = postDeIp(ROTA, lead("nome", nome, "whatsapp", numeroDe(i)), "203.0.113." + (100 + i));
			assertThat(status(r)).as(nome + " -> " + texto(r)).isEqualTo(202);
			i++;
		}
		assertThat(leads()).extracting(l -> l.get("nome")).containsExactly((Object[]) nomes);
	}

	@Test
	void ca_ld3_o_limite_de_60_conta_caracteres_e_nao_unidades_utf16() {
		var sessenta = "😀".repeat(60);
		var r60 = enviarLead(lead("nome", sessenta));
		assertThat(status(r60)).as("60 emojis = 60 caracteres: " + texto(r60)).isEqualTo(202);
		assertThat(nomeGravado()).isEqualTo(sessenta);
		var r61 = postDeIp(ROTA, lead("nome", "😀".repeat(61), "whatsapp", numeroDe(2)), "203.0.113.2");
		assertThat(status(r61)).isEqualTo(422);
		assertThat(status(postDeIp(ROTA, lead("nome", "é".repeat(61), "whatsapp", numeroDe(3)), "203.0.113.3"))).isEqualTo(422);
		assertThat(status(postDeIp(ROTA, lead("nome", "é".repeat(60), "whatsapp", numeroDe(4)), "203.0.113.4"))).isEqualTo(202);
		assertThat(totalDeLeads()).isEqualTo(2);
	}

	@Test
	void ca_ld3_nome_de_2_caracteres_passa_e_de_1_ou_so_espacos_falha_e_o_strip_vale() {
		assertThat(status(postDeIp(ROTA, lead("nome", "Li", "whatsapp", numeroDe(1)), "203.0.113.1"))).isEqualTo(202);
		assertThat(status(postDeIp(ROTA, lead("nome", "😀", "whatsapp", numeroDe(2)), "203.0.113.2"))).as("1 emoji = 1 caractere").isEqualTo(422);
		assertThat(status(postDeIp(ROTA, lead("nome", "   ", "whatsapp", numeroDe(3)), "203.0.113.3"))).isEqualTo(422);
		assertThat(status(postDeIp(ROTA, lead("nome", " A ", "whatsapp", numeroDe(4)), "203.0.113.4"))).as("depois do strip tem 1").isEqualTo(422);
		assertThat(status(postDeIp(ROTA, lead("nome", "  Ana  ", "whatsapp", numeroDe(5)), "203.0.113.5"))).isEqualTo(202);
		assertThat(leads().getLast().get("nome")).isEqualTo("Ana");
	}

	@ParameterizedTest
	@ValueSource(strings = {"Ana <b>", "<script>alert(1)</script>", "<", "HTTP://x.com", "Http", "HTTPS://EVIL.COM/x", "ana http", "WWW.exemplo.com", "Www.x",
			"meu site www.x.com", "click hTTp"})
	void ca_ld3_nome_com_link_ou_menor_que_da_422_em_qualquer_caixa(String nome) {
		var r = enviarLead(lead("nome", nome));
		assertThat(status(r)).as(nome).isEqualTo(422);
		assertThat(corpo(r).get("detail").get(0).get("loc").toString()).contains("nome");
		assertThat(totalDeLeads()).isZero();
	}

	@Test
	void ca_ld3_nome_com_e_comercial_aspas_e_apostrofo_passa_e_vai_escapado_no_email() {
		var r = enviarLead(lead("nome", "O'Brien & \"Filhos\" >"));
		assertThat(status(r)).isEqualTo(202);
		var html = carteiro.ultimo().html();
		assertThat(html).doesNotContain("& \"Filhos\" >").contains("&amp;");
	}

	@Test
	void ca_ld3_nome_com_quebra_de_linha_nao_injeta_cabecalho_no_email() {
		var r = enviarLead(lead("nome", "Ana\r\nBcc: invasor@example.com"));
		assertThat(status(r)).isIn(202, 422);
		if (carteiro.enviados().size() == 1) {
			var email = carteiro.ultimo();
			assertThat(email.assunto()).doesNotContain("\r").doesNotContain("\n");
			assertThat(email.para()).isEqualTo("equipe@exemplo.test");
		}
	}

	@Test
	void ca_ld3_nome_com_caractere_nulo_nao_derruba_a_rota_com_500() {
		// \u0000 não cabe em text do PostgreSQL: a rota tem de recusar (422) ou tratar, nunca estourar na gravação
		var r = enviarLead(comNomeCru("\"Ana\\u0000Teste\""));
		assertThat(status(r)).as(texto(r)).isIn(202, 422);
		if (status(r) == 202) {
			assertThat(nomeGravado()).doesNotContain("\u0000");
		}
	}

	@Test
	void ca_ld3_nome_com_surrogate_solto_nao_derruba_a_rota_com_500() {
		var r = enviarLead(comNomeCru("\"Ana\\ud800Teste\""));
		assertThat(status(r)).as(texto(r)).isIn(202, 422);
	}

	@Test
	void ca_ld3_nome_com_chave_json_duplicada_vale_o_ultimo_e_nao_da_500() {
		var r = enviarLead("{\"nome\":\"Ana Teste\",\"nome\":\"Bia Teste\",\"whatsapp\":\"" + NUMERO
				+ "\",\"nicho\":\"estetica\",\"pagina\":\"/\",\"politica_versao\":\"4\"}");
		assertThat(status(r)).isIn(202, 422);
	}

	// ---------- whatsapp ----------

	private String gravarEPegarNumero(String entrada) {
		var r = enviarLead(lead("whatsapp", entrada));
		assertThat(status(r)).as(entrada + " -> " + texto(r)).isEqualTo(202);
		return (String) leads().getLast().get("whatsapp");
	}

	@Test
	void ca_ld2_ddd_55_com_prefixo_55_nao_se_confunde() {
		assertThat(gravarEPegarNumero("5555999999999")).isEqualTo("5555999999999");
		semearComoDono("DELETE FROM equipe.lead");
		assertThat(gravarEPegarNumero("55 99999-9999")).as("11 digitos comecando em 55 e o DDD 55").isEqualTo("5555999999999");
		semearComoDono("DELETE FROM equipe.lead");
		assertThat(gravarEPegarNumero("+55 (55) 99999-9999")).isEqualTo("5555999999999");
		semearComoDono("DELETE FROM equipe.lead");
		assertThat(gravarEPegarNumero("55 3999-9999")).as("10 digitos: DDD 55, fixo de 8 digitos").isEqualTo("555539999999");
	}

	@Test
	void ca_ld2_oito_e_nove_digitos_depois_do_ddd() {
		assertThat(gravarEPegarNumero("42 3000-0001")).isEqualTo("554230000001");
		semearComoDono("DELETE FROM equipe.lead");
		assertThat(gravarEPegarNumero("+55 42 3000-0001")).isEqualTo("554230000001");
		semearComoDono("DELETE FROM equipe.lead");
		assertThat(gravarEPegarNumero("5542900000001")).isEqualTo(NORMALIZADO);
	}

	@ParameterizedTest
	@ValueSource(strings = {"429000001", "429000000011", "42900000000111", "554290000000111", "0", "+", "abc", "(42) abc-defg",
			"４２９００００００１１", "٤٢٩٠٠٠٠٠٠١", "55", "5542", "00 42 90000-0001 99"})
	void ca_ld2_numero_com_tamanho_ou_digitos_impossiveis_da_422_no_loc_whatsapp(String entrada) {
		var r = enviarLead(lead("whatsapp", entrada));
		assertThat(status(r)).as(entrada + " -> " + texto(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").get(0).get("loc").toString()).contains("whatsapp");
		assertThat(totalDeLeads()).isZero();
	}

	@Test
	void ca_ld2_numero_estrangeiro_com_codigo_de_pais_diferente_de_55_e_recusado() {
		// Reino Unido: 44 + 10 digitos = 12 digitos que nao comecam com 55
		assertThat(status(enviarLead(lead("whatsapp", "+44 7911 123456")))).isEqualTo(422);
		// Argentina: 54 9 11 ... = 13 digitos que nao comecam com 55
		assertThat(status(enviarLead(lead("whatsapp", "+54 9 11 1234-5678")))).isEqualTo(422);
		// Portugal: 351 + 9 digitos = 12 digitos
		assertThat(status(enviarLead(lead("whatsapp", "+351 912 345 678")))).isEqualTo(422);
		assertThat(totalDeLeads()).isZero();
	}

	@Test
	void ca_ld2_numero_dos_estados_unidos_nao_vira_um_celular_brasileiro_do_ddd_14() {
		// +1 415 555 2671 tem 11 digitos "14155552671": o DDD 14 existe, mas o celular brasileiro de 9 digitos comeca em 9
		var r = enviarLead(lead("whatsapp", "+1 415 555 2671"));
		assertThat(status(r)).as("um numero dos EUA virou o lead " + leads()).isEqualTo(422);
	}

	@Test
	void ca_ld2_numero_com_letras_e_espacos_no_meio_so_perde_o_que_nao_e_digito() {
		assertThat(gravarEPegarNumero("  42   90000   0001  ")).isEqualTo(NORMALIZADO);
		semearComoDono("DELETE FROM equipe.lead");
		assertThat(gravarEPegarNumero("tel: 42-90000.0001 (zap)")).isEqualTo(NORMALIZADO);
	}

	@Test
	void ca_ld2_whatsapp_com_mais_de_40_caracteres_da_422_e_o_corpo_nao_vira_dos() {
		var r = enviarLead(lead("whatsapp", "4".repeat(41)));
		assertThat(status(r)).isEqualTo(422);
	}

	// ---------- campanha ----------

	@Test
	void ca_ld1_campanha_com_chaves_extras_e_aninhada_guarda_so_as_permitidas() {
		var r = enviarLead(comCampanhaCrua("{\"utm_source\":\"ig\",\"utm_medium\":{\"a\":\"b\"},\"utm_campaign\":[\"x\"],\"utm_content\":5,\"utm_term\":null,"
				+ "\"fonte\":true,\"xyz\":\"y\",\"__proto__\":{\"a\":1},\"campanha\":{\"utm_source\":\"outra\"},\"UTM_SOURCE\":\"MAIUSCULA\"}"));
		assertThat(status(r)).as(texto(r)).isEqualTo(202);
		var campanha = JSON.readTree((String) leads().getFirst().get("campanha").toString());
		assertThat(campanha.propertyNames()).containsExactly("utm_source");
		assertThat(campanha.get("utm_source").asString()).isEqualTo("ig");
	}

	@Test
	void ca_ld1_fbclid_e_gclid_juntos_viram_so_a_fonte_meta_e_nunca_sao_guardados() {
		var r = enviarLead(comCampanhaCrua("{\"fbclid\":\"IwAR-falso\",\"gclid\":\"Cj0-falso\",\"utm_source\":\"ig\"}"));
		assertThat(status(r)).isEqualTo(202);
		var texto = leads().getFirst().get("campanha").toString();
		assertThat(texto).doesNotContain("fbclid").doesNotContain("gclid").doesNotContain("falso");
		assertThat(JSON.readTree(texto).get("fonte").asString()).isIn("meta", "google");
		assertThat(JSON.readTree(texto).get("utm_source").asString()).isEqualTo("ig");
	}

	@Test
	void ca_ld1_fbclid_nao_sobrescreve_uma_fonte_informada() {
		enviarLead(comCampanhaCrua("{\"fonte\":\"newsletter\",\"fbclid\":\"x\",\"gclid\":\"y\"}"));
		assertThat(JSON.readTree(leads().getFirst().get("campanha").toString()).get("fonte").asString()).isEqualTo("newsletter");
	}

	@Test
	void ca_ld1_valor_de_campanha_de_100_fica_e_de_101_e_cortado_sem_quebrar_emoji() {
		enviarLead(comCampanhaCrua(
				"{\"utm_source\":\"" + "a".repeat(100) + "\",\"utm_medium\":\"" + "b".repeat(101) + "\",\"utm_term\":\"" + "😀".repeat(150) + "\"}"));
		var campanha = JSON.readTree(leads().getFirst().get("campanha").toString());
		assertThat(campanha.get("utm_source").asString()).hasSize(100);
		assertThat(campanha.get("utm_medium").asString()).hasSize(100);
		String termo = campanha.get("utm_term").asString();
		assertThat(termo.codePointCount(0, termo.length())).isEqualTo(100);
		assertThat(termo).doesNotContain("\ufffd");
	}

	@Test
	void ca_ld1_campanha_com_caractere_nulo_no_valor_nao_derruba_a_rota_com_500() {
		// \u0000 não cabe em jsonb do PostgreSQL
		var r = enviarLead(comCampanhaCrua("{\"utm_source\":\"a\\u0000b\"}"));
		assertThat(status(r)).as(texto(r)).isIn(202, 422);
		if (status(r) == 202) {
			assertThat(totalDeLeads()).isEqualTo(1);
		}
	}

	@Test
	void ca_ld1_campanha_com_surrogate_solto_nao_derruba_a_rota_com_500() {
		var r = enviarLead(comCampanhaCrua("{\"utm_source\":\"a\\ud800b\"}"));
		assertThat(status(r)).as(texto(r)).isIn(202, 422);
	}

	@Test
	void ca_ld1_campanha_vazia_nula_ou_so_com_espacos_grava_o_lead_com_objeto_vazio() {
		for (String campanha : new String[]{"{}", "null", "{\"utm_source\":\"   \",\"fonte\":\"\"}"}) {
			semearComoDono("DELETE FROM equipe.lead");
			var r = enviarLead(comCampanhaCrua(campanha));
			assertThat(status(r)).as(campanha + " -> " + texto(r)).isEqualTo(202);
			assertThat(leads().getFirst().get("campanha").toString()).isEqualTo("{}");
			// o mesmo numero de novo no mesmo dia, mesmo IP: segue dentro dos limites do teste
		}
	}

	// ---------- pagina e versao ----------

	@ParameterizedTest
	@ValueSource(strings = {"estetica/", "", " ", "/ com espaço", "/é", "/a?x=1", "/a#b", "/a b", "http://x.com/"})
	void ca_ld2_pagina_fora_do_padrao_da_422(String pagina) {
		var r = enviarLead(lead("pagina", pagina));
		assertThat(status(r)).as("[" + pagina + "] -> " + texto(r)).isEqualTo(422);
	}

	@Test
	void ca_ld2_pagina_de_100_passa_e_de_101_nao() {
		assertThat(status(enviarLead(lead("pagina", "/" + "a".repeat(99))))).isEqualTo(202);
		assertThat(status(postDeIp(ROTA, lead("pagina", "/" + "a".repeat(100), "whatsapp", numeroDe(2)), "203.0.113.2"))).isEqualTo(422);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "4 5", "v4;", "ü", "xxxxxxxxxxxxxxxxxxxxx"})
	void ca_ld2_versao_da_politica_fora_do_padrao_da_422(String versao) {
		assertThat(status(enviarLead(lead("politica_versao", versao)))).as("[" + versao + "]").isEqualTo(422);
	}

	// ---------- tamanho do corpo ----------

	private static String corpoCom(int enchimento) {
		return lead("campanha", Map.of("enchimento", "x".repeat(enchimento)));
	}

	private static String corpoComTamanho(int bytes) {
		int vazio = corpoCom(0).getBytes(StandardCharsets.UTF_8).length;
		return corpoCom(bytes - vazio);
	}

	@Test
	void ca_ld7_corpo_de_exatamente_4096_bytes_passa_e_de_4097_e_recusado_com_413() {
		String exato = corpoComTamanho(4096);
		assertThat(exato.getBytes(StandardCharsets.UTF_8)).hasSize(4096);
		var ok = enviarLead(exato);
		assertThat(status(ok)).as(texto(ok)).isEqualTo(202);
		assertThat(totalDeLeads()).isEqualTo(1);

		String passou = corpoComTamanho(4097);
		assertThat(passou.getBytes(StandardCharsets.UTF_8)).hasSize(4097);
		var r = postDeIp(ROTA, passou.replace(NUMERO, "42 90000-0002"), "203.0.113.2");
		assertThat(status(r)).isEqualTo(413);
		assertThat(totalDeLeads()).isEqualTo(1);
	}

	@Test
	void ca_ld7_o_teto_conta_bytes_e_nao_caracteres() {
		// 3000 caracteres 'é' são 6000 bytes: tem de ser recusado mesmo com menos de 4096 caracteres
		var corpo = lead("campanha", Map.of("utm_content", "é".repeat(3000)));
		assertThat(corpo.length()).isLessThan(4096);
		assertThat(corpo.getBytes(StandardCharsets.UTF_8).length).isGreaterThan(4096);
		assertThat(status(enviarLead(corpo))).isEqualTo(413);
		assertThat(totalDeLeads()).isZero();
	}

	@Test
	void ca_ld7_corpo_enorme_de_2_mib_e_recusado_sem_gravar_nem_estourar() {
		var corpo = lead("campanha", Map.of("utm_content", "y".repeat(2 * 1024 * 1024)));
		var r = enviarLead(corpo);
		assertThat(status(r)).isBetween(400, 499);
		assertThat(totalDeLeads()).isZero();
	}

	@Test
	void ca_ld7_corpo_grande_demais_nao_consome_limite_nem_manda_email() {
		enviarLead(lead("campanha", Map.of("utm_content", "y".repeat(5000))));
		assertThat(carteiro.enviados()).isEmpty();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE tipo LIKE 'lead%'")).isZero();
	}

	// ---------- limites, IP forjado ----------

	private MvcResult postComCabecalhos(String corpo, String ipReal, Map<String, String> cabecalhos) {
		var pedido = MockMvcRequestBuilders.post(ROTA).contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(StandardCharsets.UTF_8)).with(r -> {
			r.setRemoteAddr(ipReal);
			return r;
		});
		cabecalhos.forEach(pedido::header);
		return ForaDoContexto.chamar(() -> chamar(pedido));
	}

	@Test
	void ca_ld6_x_forwarded_for_forjado_nao_escapa_do_limite_por_ip() {
		for (int i = 1; i <= 8; i++) {
			var r = postComCabecalhos(lead("whatsapp", numeroDe(i)), "203.0.113.55",
					Map.of("X-Forwarded-For", "198.51.100." + i, "X-Real-IP", "198.51.100." + (100 + i), "Forwarded", "for=198.51.100." + (200 + i)));
			assertThat(status(r)).isEqualTo(202);
		}
		assertThat(totalDeLeads()).as("o IP real e o do proxy: so 5 por hora").isEqualTo(5);
	}

	@Test
	void ca_ld6_x_forwarded_for_com_o_ip_de_outro_nao_bloqueia_quem_e_de_outro_ip() {
		for (int i = 1; i <= 5; i++) {
			postDeIp(ROTA, lead("whatsapp", numeroDe(i)), "203.0.113.60");
		}
		var r = postComCabecalhos(lead("whatsapp", numeroDe(6)), "203.0.113.61", Map.of("X-Forwarded-For", "203.0.113.60"));
		assertThat(status(r)).isEqualTo(202);
		assertThat(totalDeLeads()).as("o limite e do IP real, nao do cabecalho").isEqualTo(6);
	}

	@Test
	void ca_ld6_o_limite_por_ip_conta_so_envios_validos_e_um_422_nao_gasta_a_cota() {
		for (int i = 0; i < 10; i++) {
			assertThat(status(postDeIp(ROTA, lead("nome", "x"), "203.0.113.70"))).isEqualTo(422);
		}
		assertThat(status(postDeIp(ROTA, lead(), "203.0.113.70"))).isEqualTo(202);
		assertThat(totalDeLeads()).isEqualTo(1);
	}

	@Test
	void ca_ld6_a_isca_nao_gasta_a_cota_do_ip_nem_do_dia() {
		for (int i = 0; i < 10; i++) {
			postDeIp(ROTA, lead("site", "bot", "whatsapp", numeroDe(i + 1)), "203.0.113.71");
		}
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE tipo LIKE 'lead%'")).isZero();
	}

	// ---------- concorrencia ----------

	private List<Integer> dispararJuntos(List<Runnable> chamadas) throws Exception {
		var executor = Executors.newFixedThreadPool(chamadas.size());
		var largada = new CountDownLatch(1);
		var futuros = new ArrayList<Future<Integer>>();
		for (Runnable chamada : chamadas) {
			futuros.add(executor.submit(() -> {
				largada.await();
				chamada.run();
				return 0;
			}));
		}
		largada.countDown();
		var saida = new ArrayList<Integer>();
		for (var f : futuros) {
			saida.add(f.get());
		}
		executor.shutdown();
		return saida;
	}

	@Test
	void ca_ld5_tres_envios_simultaneos_do_mesmo_numero_criam_uma_linha_so() throws Exception {
		var chamadas = new ArrayList<Runnable>();
		for (int i = 0; i < 3; i++) {
			String ip = "203.0.113." + (80 + i);
			chamadas.add(() -> assertThat(status(postDeIp(ROTA, lead(), ip))).isEqualTo(202));
		}
		dispararJuntos(chamadas);
		assertThat(totalDeLeads()).as("duas linhas para o mesmo numero").isEqualTo(1);
		assertThat(leads().getFirst()).containsEntry("envios", 3);
		assertThat(carteiro.enviados()).as("um unico aviso de lead novo").hasSize(1);
	}

	@Test
	void ca_ld5_dez_envios_simultaneos_do_mesmo_numero_por_ips_diferentes_nunca_passam_de_uma_linha_e_de_3_envios() throws Exception {
		var chamadas = new ArrayList<Runnable>();
		for (int i = 0; i < 10; i++) {
			String ip = "203.0.113." + (90 + i);
			chamadas.add(() -> postDeIp(ROTA, lead(), ip));
		}
		dispararJuntos(chamadas);
		assertThat(totalDeLeads()).isEqualTo(1);
		assertThat((Integer) leads().getFirst().get("envios")).as("o limite de 3 por dia por numero vale tambem sob corrida").isLessThanOrEqualTo(3);
		assertThat(carteiro.enviados()).hasSize(1);
	}

	@Test
	void ca_ld6_doze_envios_simultaneos_do_mesmo_ip_com_numeros_diferentes_nao_passam_de_5_linhas() throws Exception {
		var chamadas = new ArrayList<Runnable>();
		for (int i = 1; i <= 12; i++) {
			String corpo = lead("whatsapp", numeroDe(i));
			chamadas.add(() -> postDeIp(ROTA, corpo, "203.0.113.120"));
		}
		dispararJuntos(chamadas);
		assertThat(totalDeLeads()).as("o limite por IP vale sob corrida").isLessThanOrEqualTo(5);
	}

	@Test
	void ca_ld5_envios_simultaneos_de_numeros_diferentes_gravam_todos_sem_travar() throws Exception {
		var chamadas = new ArrayList<Runnable>();
		for (int i = 1; i <= 5; i++) {
			String corpo = lead("whatsapp", numeroDe(i));
			String ip = "203.0.113." + (130 + i);
			chamadas.add(() -> assertThat(status(postDeIp(ROTA, corpo, ip))).isEqualTo(202));
		}
		dispararJuntos(chamadas);
		assertThat(totalDeLeads()).isEqualTo(5);
		assertThat(carteiro.enviados()).hasSize(5);
	}

	// ---------- D9: bordas de 24 h e idempotencia ----------

	@Test
	void ca_ld5_com_o_anterior_perdido_a_borda_de_24h_exatas_cria_novo_e_um_segundo_antes_atualiza() {
		enviarLead(lead());
		semearComoDono("UPDATE equipe.lead SET status = 'perdido', motivo_perda = 'preco'");
		relogio.avancar(Duration.ofHours(24).minusSeconds(1));
		enviarLead(lead());
		assertThat(totalDeLeads()).as("23h59m59s: o mesmo lead").isEqualTo(1);
		// a atualizacao renovou atualizado_em: mais 24 h exatas
		relogio.avancar(Duration.ofHours(24));
		postDeIp(ROTA, lead(), "203.0.113.2");
		assertThat(totalDeLeads()).as("24h exatas depois da ultima atualizacao com o anterior perdido: lead novo").isEqualTo(2);
		assertThat(leads().getLast()).containsEntry("status", "novo").containsEntry("envios", 1);
	}

	@Test
	void ca_ld5_reenvio_com_dados_novos_atualiza_nome_e_nicho_mas_nao_apaga_volume_nem_campanha() {
		enviarLead(lead("nome", "Ana Teste", "nicho", "estetica", "volume", "mais_50", "campanha", Map.of("fonte", "meta")));
		postDeIp(ROTA, lead("nome", "Ana Maria", "nicho", "marcenaria", "volume", null, "campanha", null), "203.0.113.2");
		var linha = leads().getFirst();
		assertThat(totalDeLeads()).isEqualTo(1);
		assertThat(linha).containsEntry("nome", "Ana Maria").containsEntry("nicho", "marcenaria").containsEntry("volume", "mais_50").containsEntry("envios", 2);
		assertThat(linha.get("campanha").toString()).contains("meta");
	}

	@Test
	void ca_ld5_o_mesmo_numero_em_formas_diferentes_e_o_mesmo_lead() {
		String[] formas = {"(42) 90000-0001", "42900000001", "+55 42 90000-0001", "5542900000001"};
		int i = 0;
		for (String forma : formas) {
			assertThat(status(postDeIp(ROTA, lead("whatsapp", forma), "203.0.113." + (10 + i++)))).isEqualTo(202);
		}
		assertThat(totalDeLeads()).isEqualTo(1);
		assertThat(leads().getFirst()).containsEntry("envios", 3);
	}

	@Test
	void ca_ld5_reenvio_nao_reabre_um_lead_em_contato_e_o_reenvio_nao_perde_o_status_nem_a_nota() {
		enviarLead(lead());
		semearComoDono("UPDATE equipe.lead SET status = 'em_contato', nota = 'ligar amanhã', primeiro_contato_em = now()");
		postDeIp(ROTA, lead(), "203.0.113.2");
		assertThat(leads().getFirst()).containsEntry("status", "em_contato").containsEntry("nota", "ligar amanhã").containsEntry("envios", 2);
		assertThat(leads().getFirst().get("primeiro_contato_em")).isNotNull();
	}
}
