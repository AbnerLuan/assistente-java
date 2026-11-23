package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;

/**
 * CA16.3 (normalizacao e previa), CA16.4 (criacao: validacao e ordem) e CA16.5 (idempotencia pela chave e um lote ativo por numero,
 * inclusive com threads reais). Portados de test_spec26_envio_massa.py (CA26.3, CA26.4). Nada sai pela Evolution: criar e prever nunca
 * falam com ela (a falsa registra zero pedidos).
 */
class PreviaECriacaoTest extends BaseDoEnvioEmMassa {

	private List<String> lista(JsonNode n) {
		var l = new ArrayList<String>();
		n.forEach(x -> l.add(x.asString()));
		return l;
	}

	private void semEfeitosNoWhatsapp() {
		assertThat(evo.chamadas("sendtext")).isEmpty();
		assertThat(evo.chamadas("numeros")).isEmpty();
	}

	// --- CA16.3 ---

	@Test
	void ca16_3_normalizar_repetidos_depois_de_normalizar_entram_uma_vez_na_ordem() { // port: test_ca26_3_repetidos_depois_de_normalizar_...
		var r = envio.normalizar(List.of("11987654321", "(11) 98765-4321", tel(1), "5511987654321", tel(1), "11 99999-0000"));
		assertThat(r.validos()).containsExactly("5511987654321", tel(1), "5511999990000");
		assertThat(r.duplicados()).containsExactly("5511987654321", "5511987654321", tel(1));
	}

	@Test
	void ca16_3_normalizar_valores_estranhos_nao_quebram_e_o_valor_e_cortado_em_40_pontos_de_codigo() {
		String longo = "9".repeat(500);
		String emojis = EMOJI.repeat(60);
		var r = envio.normalizar(java.util.Arrays.asList(null, 5, List.of("x"), Map.of("a", 1), longo, true, emojis));
		assertThat(r.validos()).isEmpty();
		assertThat(r.invalidos()).allSatisfy(i -> assertThat(i.valor().codePointCount(0, i.valor().length())).isLessThanOrEqualTo(40));
		var cortado = r.invalidos().getLast().valor();
		assertThat(cortado).isEqualTo(EMOJI.repeat(40));
		assertThat(envio.normalizar(List.of())).satisfies(n -> {
			assertThat(n.validos()).isEmpty();
			assertThat(n.invalidos()).isEmpty();
			assertThat(n.duplicados()).isEmpty();
			assertThat(n.doBot()).isEmpty();
		});
	}

	@Test
	void ca16_3_normalizar_branco_e_ignorado_em_silencio_inclusive_espaco_unicode() { // D11 (strip do Python)
		var r = envio.normalizar(List.of("", "   ", "\u3000", "\u00a0\u2003", "\n\t", "\u001f"));
		assertThat(r.validos()).isEmpty();
		assertThat(r.invalidos()).isEmpty();
	}

	@Test
	void ca16_3_numeros_do_bot_ficam_fora_com_e_sem_o_nono_digito() { // port: test_ca26_3_numeros_do_bot_ficam_fora_...
		jdbc.sql("UPDATE numero SET telefone = '553187654321' WHERE id = ?").param(numA).update();
		var r = envio.normalizar(List.of("31 98765-4321", tel(1)));
		assertThat(r.doBot()).containsExactly("5531987654321");
		assertThat(r.validos()).containsExactly(tel(1));
		assertThat(r.invalidos()).isEmpty();
	}

	@Test
	void ca16_3_telefone_de_qualquer_numero_do_bot_conta_e_vai_uma_vez_ao_do_bot() {
		jdbc.sql("UPDATE numero SET telefone = '553187654321' WHERE id = ?").param(numB).update();
		var r = envio.normalizar(List.of("31 98765-4321", "5531987654321", "(31) 98765-4321"));
		assertThat(r.doBot()).containsExactly("5531987654321");
		assertThat(r.duplicados()).isEmpty();
	}

	@Test
	void ca16_3_bot_com_12_digitos_e_entrada_com_13_e_o_inverso() { // port: test_ca26_3_bot_com_12_digitos_e_entrada_com_13_e_o_inverso
		jdbc.sql("UPDATE numero SET telefone = '553127654321' WHERE id = ?").param(numA).update();
		assertThat(envio.normalizar(List.of("31 9 2765-4321")).doBot()).containsExactly("5531927654321");
		assertThat(envio.normalizar(List.of("553127654321")).doBot()).containsExactly("553127654321");
		jdbc.sql("UPDATE numero SET telefone = '5531927654321' WHERE id = ?").param(numA).update();
		var r = envio.normalizar(List.of("553127654321"));
		assertThat(r.doBot()).containsExactly("553127654321");
		assertThat(r.validos()).isEmpty();
		assertThat(envio.normalizar(List.of("5531927654321")).doBot()).containsExactly("5531927654321");
	}

	@Test
	void ca16_3_bot_so_com_o_telefone_dele_cria_sem_destinatarios_422() { // port: test_ca26_3_bot_so_com_o_telefone_dele_...
		jdbc.sql("UPDATE numero SET telefone = '553187654321' WHERE id = ?").param(numA).update();
		Resp r = criar("numeros", List.of("31 98765-4321"));
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("sem_destinatarios");
		assertThat(quantosLotes()).isZero();
	}

	@Test
	void ca16_3_previa_devolve_o_formato_da_d12_e_nao_grava_nada() { // port: test_ca26_3_previa_devolve_o_resultado_e_a_duracao_e_nao_grava
		var antes = new ArrayList<Object>();
		for (String t : List.of("atendimento_envio_lote", "atendimento_envio_item", "conversa", "mensagem", "atendimento_evento",
				"painel_auditoria")) {
			antes.add(tabela(t));
		}
		jdbc.sql("UPDATE numero SET telefone = ? WHERE id = ?").params(tel(77), numB).update();
		Resp r = previa("numeros", List.of(tel(1), tel(1), "abc", tel(77), "11 98765-4321"), "intervalo_min_s", 40, "intervalo_max_s", 60);
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		assertThat(chaves(r.json())).containsExactly("validos", "invalidos", "duplicados", "do_bot", "duracao_estimada_s");
		assertThat(lista(r.json().path("validos"))).containsExactly(tel(1), "5511987654321");
		assertThat(lista(r.json().path("duplicados"))).containsExactly(tel(1));
		assertThat(lista(r.json().path("do_bot"))).containsExactly(tel(77));
		assertThat(r.json().path("invalidos").get(0).path("valor").asString()).isEqualTo("abc");
		assertThat(r.json().path("invalidos").get(0).path("motivo").asString()).isEqualTo("sem_digitos");
		assertThat(r.json().path("duracao_estimada_s").asLong()).isEqualTo(100);
		var depois = new ArrayList<Object>();
		for (String t : List.of("atendimento_envio_lote", "atendimento_envio_item", "conversa", "mensagem", "atendimento_evento",
				"painel_auditoria")) {
			depois.add(tabela(t));
		}
		// a unica linha nova que a previa pode deixar e a auditoria (D14: toda escrita grava painel_auditoria)
		assertThat(depois.subList(0, 5)).isEqualTo(antes.subList(0, 5));
		semEfeitosNoWhatsapp();
	}

	@Test
	void ca16_3_previa_padroes_e_a_ordem_das_recusas() { // port: test_ca26_3_previa_padroes_e_recusas
		Resp r = previa();
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().path("duracao_estimada_s").asLong()).isEqualTo(115);
		r = previa("numero_id", 999999);
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.detail()).isEqualTo("numero_nao_encontrado");
		numeroEstado(numA, "desconectado");
		r = previa();
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("numero_indisponivel");
		r = previa("numero_id", numB, "intervalo_min_s", 5, "intervalo_max_s", 60);
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("intervalo_invalido");
		// intervalo_invalido vem antes de numero_nao_encontrado e de numero_indisponivel
		assertThat(previa("numero_id", 999999, "intervalo_min_s", 5, "intervalo_max_s", 60).detail()).isEqualTo("intervalo_invalido");
		assertThat(previa("intervalo_min_s", 5, "intervalo_max_s", 60).detail()).isEqualTo("intervalo_invalido");
		// a janela nao e validada na previa
		assertThat(previa("numero_id", numB, "janela_inicio", "00:00").status()).isEqualTo(422); // campo extra do pydantic, nao a janela
	}

	static List<String> corposMalformadosDaPrevia() {
		return List.of("[]", "\"x\"", "null", "{}", "{\"numero_id\":1}", "{\"numeros\":[]}", "{\"numero_id\":\"a\",\"numeros\":[]}",
				"{\"numero_id\":1,\"numeros\":\"11987654321\"}", "{\"numero_id\":1,\"numeros\":[1,2]}",
				"{\"numero_id\":1,\"numeros\":[],\"extra\":1}", "{\"numero_id\":1,\"numeros\":[\"" + "9".repeat(41) + "\"]}",
				"{\"numero_id\":1,\"numeros\":[" + "\"1\",".repeat(2000) + "\"1\"]}", "{nao json", "");
	}

	@ParameterizedTest
	@MethodSource("corposMalformadosDaPrevia")
	void ca16_3_previa_corpo_malformado_ou_grande_demais_422_sem_eco(String corpo) { // port: test_ca26_3_previa_corpo_malformado_...
		Resp r = post(URL + "/previa", corpo);
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.corpo()).doesNotContain("\"input\"");
		assertThat(quantosLotes()).isZero();
	}

	@Test
	void ca16_3_previa_com_2000_valores_de_40_caracteres_passa() { // port: test_ca26_3_previa_com_2000_valores_de_40_caracteres_passa
		var valores = new ArrayList<String>();
		for (int i = 0; i < 2000; i++) {
			valores.add("9".repeat(40));
		}
		Resp r = previa("numeros", valores);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().path("invalidos")).hasSize(2000);
		assertThat(r.json().path("validos")).isEmpty();
		valores.add("9");
		assertThat(previa("numeros", valores).status()).isEqualTo(422);
		assertThat(previa("numeros", List.of("9".repeat(41))).status()).isEqualTo(422);
	}

	@Test
	void ca16_3_previa_com_unicode_controle_e_surrogate_nao_da_500() { // port: test_ca26_3_previa_com_unicode_controle_e_surrogate_...
		var valores = List.of(EMOJI.repeat(2), "\u0000\u0001", "\u202e11987654321", "11\u200b987654321", "\n", "e".repeat(30));
		Resp r = previa("numeros", valores);
		assertThat(r.status()).isIn(200, 422);
		if (r.status() == 200) {
			assertThat(lista(r.json().path("validos"))).isSubsetOf("5511987654321");
		}
		// surrogate solto, escapado no JSON: 422 string_unicode, nunca 500 (D16 da 14)
		Resp s = post(URL + "/previa", "{\"numero_id\":" + numA + ",\"numeros\":[\"par\\ud83dsolto\"]}");
		assertThat(s.status()).isEqualTo(422);
		assertThat(s.tipos422()).contains("string_unicode");
		assertThat(s.corpo()).doesNotContain("solto");
	}

	// --- CA16.4 ---

	@Test
	void ca16_4_cria_com_os_validos_na_ordem_e_estado_inicial() { // port: test_ca26_4_cria_com_os_validos_na_ordem_e_estado_inicial
		Resp r = criar("nome", "  Black Friday  ", "numeros", List.of(tel(3), tel(1), tel(3), "abc", tel(2)));
		assertThat(r.status()).as(r.corpo()).isEqualTo(201);
		JsonNode j = r.json();
		assertThat(j.path("nome").asString()).isEqualTo("Black Friday");
		assertThat(j.path("estado").asString()).isEqualTo("em_andamento");
		assertThat(j.path("total").asInt()).isEqualTo(3);
		assertThat(j.path("contagens").path("pendente").asInt()).isEqualTo(3);
		assertThat(j.path("texto").asString()).isEqualTo(TEXTO);
		assertThat(j.path("itens")).as("limite=1: so o primeiro item").hasSize(1);
		assertThat(j.path("proxima_pagina").asInt()).isZero();
		long id = j.path("id").asLong();
		assertThat(itens(id)).extracting(i -> i.get("telefone")).containsExactly(tel(3), tel(1), tel(2));
		assertThat(itens(id)).extracting(i -> l(i.get("ordem"))).containsExactly(0L, 1L, 2L);
		var lote = lote(id);
		assertThat(l(lote.get("falhas_seguidas"))).isZero();
		assertThat(lote.get("encerrado_em")).isNull();
		assertThat(lote.get("proximo_envio_em")).as("agora + randint(0, min) com o sorteio zero").isEqualTo(agoraMais(0));
		assertThat(sorteio.chamadas).extracting(SorteioDeTeste.Chamada::a, SorteioDeTeste.Chamada::b)
			.containsExactly(org.assertj.core.groups.Tuple.tuple(0, 30));
		assertThat(log.tem("INFO", "Envio em massa: lote " + id + " criado com 3 destinatário(s) no número " + numA)).isTrue();
		semEfeitosNoWhatsapp();
	}

	@Test
	void ca16_4_resposta_no_formato_cru_da_d12() {
		Resp r = criar("nome", "Zé Ñandu");
		assertThat(chaves(r.json())).containsExactly("id", "numero_id", "numero_apelido", "nome", "estado", "pausa_motivo", "proximo_envio_em",
				"intervalo_min_s", "intervalo_max_s", "janela_inicio", "janela_fim", "falhas_seguidas", "login", "criado_em", "encerrado_em",
				"total", "contagens", "texto", "itens", "proxima_pagina");
		assertThat(chaves(r.json().path("itens").get(0))).containsExactly("ordem", "telefone", "estado", "motivo", "tentativas", "conversa_id",
				"enviado_em");
		assertThat(r.corpo()).contains("\"nome\":\"Zé Ñandu\"").doesNotContain("\\u00e9").doesNotContain(": ");
		assertThat(r.json().path("login").asString()).isEqualTo("master");
	}

	@Test
	void ca16_4_texto_e_normalizado_pelo_validar_texto_da_14() { // port: test_ca26_4_texto_e_normalizado_pelo_validar_texto_da_25
		Resp r = criar("texto", "   oi   ");
		assertThat(r.status()).isEqualTo(201);
		assertThat(lote(r.json().path("id").asLong()).get("texto")).isEqualTo("oi");
	}

	static List<String> textosInvalidos() {
		return List.of("", "    ", "\n\t ", "a".repeat(10001), "ok\u0000ok", "ok\u0007");
	}

	@ParameterizedTest
	@MethodSource("textosInvalidos")
	void ca16_4_texto_invalido_422_texto_invalido(String texto) { // port: test_ca26_4_texto_invalido_422
		Resp r = criar("texto", texto);
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("texto_invalido");
		assertThat(quantosLotes()).isZero();
	}

	@Test
	void ca16_4_texto_com_surrogate_escapado_da_422_string_unicode_sem_500() {
		String corpo = json(corpo()).replace(json(TEXTO), "\"par\\ud83dsolto\"");
		Resp r = post(URL, corpo);
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.tipos422()).contains("string_unicode");
		assertThat(r.corpo()).doesNotContain("solto");
	}

	@Test
	void ca16_4_texto_no_limite_unicode_e_quebras_de_linha_ok() { // port: test_ca26_4_texto_no_limite_unicode_e_quebras_de_linha_ok
		for (String texto : List.of("a".repeat(10000), "😀 çãõ مرحبا 你好\nlinha 2\n\tcom tab", FAMILIA.repeat(100))) {
			Resp r = criar("texto", texto);
			assertThat(r.status()).as(r.corpo().substring(0, Math.min(200, r.corpo().length()))).isEqualTo(201);
			assertThat(lote(r.json().path("id").asLong()).get("texto")).isEqualTo(texto.strip());
			acao(r.json().path("id").asLong(), "cancelar");
		}
	}

	@Test
	void ca16_4_texto_gigante_no_corpo_422_sem_ecoar() { // port: test_ca26_4_texto_gigante_no_corpo_422_sem_ecoar
		Resp r = criar("texto", "MARCA26GIGANTE".repeat(2000));
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.corpo()).doesNotContain("MARCA26GIGANTE");
	}

	@Test
	void ca16_4_500_validos_passa_e_501_recusa() { // port: test_ca26_4_500_validos_passa_e_501_recusa
		var quinhentos = new ArrayList<String>();
		for (int n = 0; n < 500; n++) {
			quinhentos.add(String.format("55119%08d", n));
		}
		Resp r = criar("numeros", quinhentos);
		assertThat(r.status()).isEqualTo(201);
		assertThat(r.json().path("total").asInt()).isEqualTo(500);
		acao(r.json().path("id").asLong(), "cancelar");
		var mais = new ArrayList<>(quinhentos);
		mais.add("55119" + "99999999");
		r = criar("numeros", mais);
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("muitos_destinatarios");
		var comRepetidos = new ArrayList<>(quinhentos);
		comRepetidos.add(quinhentos.get(0));
		comRepetidos.add("abc");
		r = criar("numeros", comRepetidos);
		assertThat(r.status()).isEqualTo(201);
		assertThat(r.json().path("total").asInt()).isEqualTo(500);
	}

	@Test
	void ca16_4_sem_validos_422() { // port: test_ca26_4_sem_validos_422
		for (List<String> numeros : List.<List<String>>of(List.of(), List.of("abc", "123"), List.of(""), List.of("  "))) {
			Resp r = criar("numeros", numeros);
			assertThat(r.status()).as(numeros.toString()).isEqualTo(422);
			assertThat(r.detail()).isEqualTo("sem_destinatarios");
		}
		assertThat(quantosLotes()).isZero();
	}

	@Test
	void ca16_4_2001_valores_ou_valor_de_41_caracteres_422() { // port: test_ca26_4_2001_valores_ou_valor_de_41_caracteres_422
		var muitos = new ArrayList<String>();
		for (int i = 0; i < 2001; i++) {
			muitos.add(tel(1));
		}
		assertThat(criar("numeros", muitos).status()).isEqualTo(422);
		assertThat(criar("numeros", List.of("1".repeat(41))).status()).isEqualTo(422);
		muitos.remove(0);
		assertThat(criar("numeros", muitos).status()).isEqualTo(201);
	}

	static List<Object[]> intervalosPelaRota() {
		return List.of(new Object[] { 30, 200, true }, new Object[] { 30, 40, true }, new Object[] { 30, 39, false },
				new Object[] { 29, 200, false }, new Object[] { 30, 3600, true }, new Object[] { 30, 3601, false },
				new Object[] { 3590, 3600, true }, new Object[] { 3591, 3600, false }, new Object[] { 100, 100, false },
				new Object[] { 200, 30, false }, new Object[] { 0, 100, false }, new Object[] { -30, 100, false });
	}

	@Test
	void ca16_4_intervalo_pela_rota() { // port: test_ca26_4_intervalo
		for (Object[] c : intervalosPelaRota()) {
			Resp r = criar("intervalo_min_s", c[0], "intervalo_max_s", c[1]);
			assertThat(r.status()).as(c[0] + "/" + c[1] + " " + r.corpo()).isEqualTo((boolean) c[2] ? 201 : 422);
			if (!(boolean) c[2]) {
				assertThat(r.detail()).isEqualTo("intervalo_invalido");
			}
			else {
				acao(r.json().path("id").asLong(), "cancelar");
			}
		}
	}

	@Test
	void ca16_4_intervalo_com_tipo_errado_422_int_type() { // port: test_ca26_4_intervalo_com_tipo_errado_422
		for (Object ruim : new Object[] { "30", 30.0, 30.5, true, List.of(30), Map.of("a", 1) }) {
			for (String campo : List.of("intervalo_min_s", "intervalo_max_s")) {
				Resp r = criar(campo, ruim);
				assertThat(r.status()).as(campo + "=" + ruim).isEqualTo(422);
				assertThat(r.corpo()).doesNotContain("\"input\"");
			}
		}
		assertThat(criar("intervalo_min_s", null).status()).isEqualTo(422);
		assertThat(criar("intervalo_min_s", "30").tipos422()).containsExactly("int_type");
	}

	@Test
	void ca16_4_janela_pela_rota_e_texto_comprido() { // port: test_ca26_4_janela, test_ca26_4_janela_com_texto_comprido_422
		assertThat(criar("janela_inicio", "05:59").detail()).isEqualTo("janela_invalida");
		assertThat(criar("janela_fim", "22:01").detail()).isEqualTo("janela_invalida");
		assertThat(criar("janela_fim", "08:59").detail()).isEqualTo("janela_invalida");
		assertThat(criar("janela_inicio", "").detail()).isEqualTo("janela_invalida");
		Resp longa = criar("janela_inicio", "08:00:00");
		assertThat(longa.status()).isEqualTo(422);
		assertThat(longa.tipos422()).containsExactly("string_too_long");
		Resp ok = criar("janela_inicio", "06:00", "janela_fim", "22:00");
		assertThat(ok.status()).isEqualTo(201);
	}

	@Test
	void ca16_4_aceite_obrigatorio_e_estrito() { // port: test_ca26_4_aceite_obrigatorio_e_estrito
		assertThat(criar("aceite", false).detail()).isEqualTo("aceite_obrigatorio");
		for (Object ruim : new Object[] { "true", 1, "sim", List.of(), 0 }) {
			Resp r = criar("aceite", ruim);
			assertThat(r.status()).as(String.valueOf(ruim)).isEqualTo(422);
			assertThat(r.tipos422()).containsExactly("bool_type");
			assertThat(r.corpo()).doesNotContain("MARCA26ACEITE").doesNotContain("\"input\"");
		}
		assertThat(criar("aceite", null).tipos422()).containsExactly("bool_type");
		var sem = corpo();
		sem.remove("aceite");
		assertThat(post(URL, json(sem)).status()).isEqualTo(422);
		assertThat(quantosLotes()).isZero();
	}

	@Test
	void ca16_4_ordem_chave_antes_do_texto_depois_aceite_intervalo_e_janela() { // D13 (envio_massa.py:190-215)
		assertThat(criar("chave", "abc", "texto", "").detail()).isEqualTo("chave_invalida");
		assertThat(criar("texto", "", "aceite", false).detail()).isEqualTo("texto_invalido");
		assertThat(criar("aceite", false, "intervalo_min_s", 1).detail()).isEqualTo("aceite_obrigatorio");
		assertThat(criar("intervalo_min_s", 1, "janela_inicio", "00:00").detail()).isEqualTo("intervalo_invalido");
		// a chave que ja existe vem antes da lista e do numero
		String chave = chaveNova();
		assertThat(criar("chave", chave).status()).isEqualTo(201);
		numeroEstado(numA, "desconectado");
		assertThat(criar("chave", chave, "numeros", List.of("abc")).status()).as("chave existente antes da lista e do numero").isEqualTo(200);
	}

	@Test
	void ca16_4_numero_precisa_estar_ativo_e_conectado() { // port: test_ca26_4_numero_precisa_estar_ativo_e_conectado
		for (String status : List.of("desconectado", "conectando", "desconhecido")) {
			numeroEstado(numA, status);
			Resp r = criar();
			assertThat(r.status()).as(status).isEqualTo(409);
			assertThat(r.detail()).isEqualTo("numero_indisponivel");
		}
		jdbc.sql("UPDATE numero SET status = 'conectado', ativo = 0 WHERE id = ?").param(numA).update();
		assertThat(criar().status()).isEqualTo(409);
		Resp r = criar("numero_id", 999999);
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.detail()).isEqualTo("numero_nao_encontrado");
		assertThat(criar("numero_id", 0).status()).isEqualTo(422);
		assertThat(criar("numero_id", -1).status()).isEqualTo(422);
		assertThat(criar("numero_id", "9223372036854775808").status()).isEqualTo(422);
		assertThat(criar("numero_id", 9223372036854775807L).status()).isEqualTo(404);
		assertThat(quantosLotes()).isZero();
	}

	@Test
	void ca16_4_nome_longo_e_cortado_branco_vira_nulo_e_surrogate_nao_da_500() { // port: test_ca26_4_nome_longo_...
		long a = novoLote("nome", "n".repeat(200));
		assertThat(s(lote(a).get("nome"))).hasSize(100);
		acao(a, "cancelar");
		long b = novoLote("nome", "   ");
		assertThat(lote(b).get("nome")).isNull();
		acao(b, "cancelar");
		long c = novoLote("nome", "x" + EMOJI.repeat(120));
		assertThat(s(lote(c).get("nome")).codePointCount(0, s(lote(c).get("nome")).length())).isEqualTo(100);
		acao(c, "cancelar");
		Resp r = post(URL, json(corpo()).replace("\"nome\":null", "\"nome\":\"x\\ud83dy\""));
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.tipos422()).contains("string_unicode");
		assertThat(criar("nome", "n".repeat(201)).status()).isEqualTo(422);
	}

	@Test
	void ca16_4_campos_extras_e_corpo_malformado_422_e_nada_gravado() { // port: test_ca26_4_campos_extras_e_corpo_malformado_422
		var extra = corpo();
		extra.put("extra", 1);
		Resp r = post(URL, json(extra));
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.tipos422()).containsExactly("extra_forbidden");
		for (String malformado : List.of("[]", "\"x\"", "null", "{}", "{nao json", "")) {
			assertThat(post(URL, malformado).status()).as(malformado).isEqualTo(422);
		}
		assertThat(quantosLotes()).isZero();
		assertThat(contar("atendimento_envio_item", "")).isZero();
	}

	static List<String> chavesInvalidas() {
		return List.of("", "abc", "x".repeat(200), "11111111-1111-1111-8111-111111111111", "11111111-1111-4111-8111-11111111111",
				"'; DROP TABLE numero; --");
	}

	@ParameterizedTest
	@MethodSource("chavesInvalidas")
	void ca16_4_chave_que_nao_e_uuid_v4_422_chave_invalida(String chave) { // port: test_ca26_4_chave_que_nao_e_uuid_v4_422
		Resp r = criar("chave", chave);
		assertThat(r.status()).isEqualTo(422);
		if (chave.length() <= 128) {
			assertThat(r.detail()).isEqualTo("chave_invalida");
		}
		assertThat(quantosLotes()).isZero();
		assertThat(contar("numero", "")).as("a tabela numero continua la").isGreaterThan(0);
	}

	@Test
	void ca16_4_chave_que_nao_e_texto_422() {
		assertThat(criar("chave", 5).status()).isEqualTo(422);
		assertThat(criar("chave", null).status()).isEqualTo(422);
	}

	// --- CA16.5 ---

	@Test
	void ca16_5_mesma_chave_um_lote_so_e_200_na_repeticao() { // port: test_ca26_4_mesma_chave_um_lote_so_e_200_na_repeticao
		String chave = chaveNova();
		Resp r1 = criar("chave", chave);
		Resp r2 = criar("chave", chave);
		assertThat(r1.status()).isEqualTo(201);
		assertThat(r2.status()).isEqualTo(200);
		assertThat(r2.json().path("id").asLong()).isEqualTo(r1.json().path("id").asLong());
		assertThat(quantosLotes()).isEqualTo(1);
		assertThat(contar("atendimento_envio_item", "")).isEqualTo(3);
	}

	@Test
	void ca16_5_mesma_chave_depois_de_encerrar_e_com_o_numero_desconectado_devolve_o_mesmo_lote() {
		String chave = chaveNova();
		long id = criar("chave", chave).json().path("id").asLong(); // port: test_ca26_4_mesma_chave_depois_de_encerrar_...
		acao(id, "cancelar");
		numeroEstado(numA, "desconectado");
		Resp r = criar("chave", chave);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().path("id").asLong()).isEqualTo(id);
		assertThat(r.json().path("estado").asString()).isEqualTo("cancelado");
		assertThat(quantosLotes()).isEqualTo(1);
	}

	@Test
	void ca16_5_chave_reaproveitada_com_outro_texto_ou_numero_409() { // port: test_ca26_4_chave_reaproveitada_com_outro_texto_ou_numero_409
		String chave = chaveNova();
		assertThat(criar("chave", chave).status()).isEqualTo(201);
		Resp r = criar("chave", chave, "texto", "outro texto");
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("chave_reutilizada");
		r = criar("chave", chave, "numero_id", numB);
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("chave_reutilizada");
		assertThat(quantosLotes()).isEqualTo(1);
	}

	@Test
	void ca16_5_chave_em_maiusculas_vira_a_mesma_chave() { // port: test_ca26_4_chave_em_maiusculas_vira_a_mesma_chave
		String chave = chaveNova().replace("-1111-4111-8111-", "-AAAA-4BBB-8CCC-").toLowerCase();
		Resp r1 = criar("chave", chave.toUpperCase());
		Resp r2 = criar("chave", chave);
		assertThat(r1.status()).isEqualTo(201);
		assertThat(r2.status()).isEqualTo(200);
		assertThat(r2.json().path("id").asLong()).isEqualTo(r1.json().path("id").asLong());
		assertThat(lote(r1.json().path("id").asLong()).get("chave")).isEqualTo(chave);
	}

	@Test
	void ca16_5_um_lote_ativo_por_numero_e_liberado_ao_encerrar() { // port: test_ca26_4_um_lote_ativo_por_numero_e_liberado_ao_encerrar
		long primeiro = novoLote();
		Resp r = criar();
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("lote_ativo_no_numero");
		acao(primeiro, "pausar");
		assertThat(criar().status()).as("pausado tambem conta como ativo").isEqualTo(409);
		assertThat(criar("numero_id", numB).status()).as("outro numero nao e afetado").isEqualTo(201);
		acao(primeiro, "cancelar");
		assertThat(criar().status()).isEqualTo(201);
		assertThat(quantosLotes()).isEqualTo(3);
	}

	@Test
	void ca16_5_depois_de_concluido_o_numero_fica_livre() {
		novoLote("numeros", List.of(tel(1)));
		ciclo();
		assertThat(criar().status()).isEqualTo(201);
	}

	@Test
	void ca16_5_dez_threads_com_a_mesma_chave_dao_um_201_e_nove_200_e_um_lote_so() { // port: test_ca26_4_duplo_clique_concorrente_...
		String chave = chaveNova();
		var tarefas = new ArrayList<Callable<Resp>>();
		for (int i = 0; i < 10; i++) {
			tarefas.add(() -> criar("chave", chave));
		}
		var respostas = emParalelo(tarefas);
		assertThat(respostas.stream().map(Resp::status).sorted().toList()).containsExactly(200, 200, 200, 200, 200, 200, 200, 200, 200, 201);
		assertThat(respostas.stream().map(r -> r.json().path("id").asLong()).distinct().count()).isEqualTo(1);
		assertThat(quantosLotes()).isEqualTo(1);
		assertThat(contar("atendimento_envio_item", "")).isEqualTo(3);
	}

	@Test
	void ca16_5_dez_chaves_diferentes_no_mesmo_numero_dao_um_201_e_nove_409() { // port: test_ca26_4_duas_chaves_diferentes_no_mesmo_numero_...
		var tarefas = new ArrayList<Callable<Resp>>();
		for (int i = 0; i < 10; i++) {
			tarefas.add(() -> criar());
		}
		var respostas = emParalelo(tarefas);
		assertThat(respostas.stream().map(Resp::status).sorted().toList()).containsExactly(201, 409, 409, 409, 409, 409, 409, 409, 409, 409);
		assertThat(respostas.stream().filter(r -> r.status() == 409).map(Resp::detail).distinct().toList()).containsExactly("lote_ativo_no_numero");
		assertThat(quantosLotes()).isEqualTo(1);
		semEfeitosNoWhatsapp();
	}

	@Test
	void ca16_5_em_todo_erro_nenhum_lote_nem_item_e_gravado() {
		criar("texto", "");
		criar("aceite", false);
		criar("intervalo_min_s", 1);
		criar("janela_inicio", "01:00");
		criar("numeros", List.of());
		criar("numero_id", 999999);
		assertThat(quantosLotes()).isZero();
		assertThat(contar("atendimento_envio_item", "")).isZero();
		assertThat(contar("conversa", "numero_id IN (?, ?)", numA, numB)).isZero();
	}
}
