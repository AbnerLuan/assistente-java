package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;

/**
 * CA15.1, CA15.2, CA15.10 e CA15.11 (spec 15): periodo, validacao (422 do periodo, 422 do pydantic, 404, 500), periodo anterior, datas
 * malformadas no banco e viradas no fuso do Clock. Ordem do FastAPI (D9): o periodo (422 com texto) vem antes do 404 do numero.
 * Portes de test_spec14_indicadores.py (test_ca14_5_*, test_ca14_4_numero_inexistente_404, test_criado_em_nulo_ou_malformado...).
 */
class PeriodoEValidacaoTest extends BaseDosIndicadores {

	private static String periodoDe(JsonNode d) {
		return d.path("periodo").toString();
	}

	// port: test_spec14_indicadores.py::test_ca14_5_padrao_ultimos_7_dias_e_anterior
	@Test
	void ca15_1_periodo_padrao_e_anterior() {
		var d = ok(IND);
		assertThat(periodoDe(d)).isEqualTo("{\"desde\":\"2026-10-10\",\"ate\":\"2026-10-16\",\"dias\":7}");
		assertThat(d.path("anterior").path("desde").asString()).isEqualTo("2026-10-03");
		assertThat(d.path("anterior").path("ate").asString()).isEqualTo("2026-10-09");
		assertThat(d.path("sem_resposta_min").asInt()).isEqualTo(15);
		assertThat(d.path("numero_id").isNull()).isTrue();
	}

	@Test
	void ca15_1_so_desde_no_futuro_so_ate_espacos_vazio_e_formas_do_python() {
		assertThat(periodoDe(ok(IND, "desde", "2026-10-20"))).isEqualTo("{\"desde\":\"2026-10-20\",\"ate\":\"2026-10-20\",\"dias\":1}");
		assertThat(periodoDe(ok(IND, "ate", "2026-10-16"))).isEqualTo("{\"desde\":\"2026-10-10\",\"ate\":\"2026-10-16\",\"dias\":7}");
		assertThat(periodoDe(ok(IND, "desde", " 2026-10-12 ", "ate", "2026-10-12"))).contains("\"desde\":\"2026-10-12\"");
		assertThat(periodoDe(ok(IND, "desde", "", "ate", "   "))).isEqualTo("{\"desde\":\"2026-10-10\",\"ate\":\"2026-10-16\",\"dias\":7}");
		assertThat(periodoDe(ok(IND, "desde", "20261012", "ate", "2026-W42-1"))).isEqualTo(
				"{\"desde\":\"2026-10-12\",\"ate\":\"2026-10-12\",\"dias\":1}");
	}

	static Stream<Arguments> invalidos() {
		var l = new java.util.ArrayList<Arguments>();
		for (String[] c : new String[][] { { "2026-13-01", "2026-10-16", "desde deve ser uma data AAAA-MM-DD" },
				{ "2026-02-30", "2026-03-01", "desde deve ser uma data AAAA-MM-DD" },
				{ "16/10/2026", "2026-10-16", "desde deve ser uma data AAAA-MM-DD" },
				{ "2026-10-16T00:00:00", "2026-10-16", "desde deve ser uma data AAAA-MM-DD" },
				{ "2026-10-16; DROP TABLE mensagem", "2026-10-16", "desde deve ser uma data AAAA-MM-DD" },
				{ "\u0662\u0660\u0662\u0666-\u0661\u0660-\u0661\u0666", "2026-10-16", "desde deve ser uma data AAAA-MM-DD" },
				{ "2026-10-16", "amanhã", "ate deve ser uma data AAAA-MM-DD" },
				{ "lixo", "amanhã", "desde deve ser uma data AAAA-MM-DD" },
				{ "2026-10-17", "2026-10-16", "desde deve ser igual ou anterior a ate" },
				{ "2026-07-18", "2026-10-16", "o período tem no máximo 90 dias" } }) {
			for (String rota : new String[] { IND, CSV, "so_saude" }) {
				l.add(Arguments.of(rota, c[0], c[1], c[2]));
			}
		}
		return l.stream();
	}

	// port: test_spec14_indicadores.py::test_ca14_5_periodo_invalido_422 e test_ca14_5_so_saude_tambem_valida
	@ParameterizedTest(name = "{0} desde={1} ate={2}")
	@MethodSource("invalidos")
	void ca15_1_periodo_invalido_da_422_com_o_texto_nos_indicadores_no_csv_e_no_so_saude(String rota, String desde, String ate, String texto) {
		var r = "so_saude".equals(rota) ? indResp(desde, ate, "so_saude", "true") : obter(rota, "desde", desde, "ate", ate);
		assertThat(r.status()).as(r.corpo()).isEqualTo(422);
		assertThat(r.corpo()).isEqualTo("{\"detail\":\"" + texto + "\"}");
	}

	@Test
	void ca15_1_periodo_de_90_dias_passa() {
		assertThat(periodoDe(ind("2026-07-19", "2026-10-16"))).isEqualTo("{\"desde\":\"2026-07-19\",\"ate\":\"2026-10-16\",\"dias\":90}");
	}

	@Test
	void ca15_1_nulo_na_query_da_400_ou_422_nunca_200_nem_500() {
		// o %00: se o firewall estrito barrar com 400, a divergencia e registrada como a D11 da spec 06 (sem afrouxar o firewall)
		var r = get("/indicadores?desde=%00&ate=2026-10-16");
		assertThat(r.status()).isIn(400, 422);
		if (r.status() == 422) {
			assertThat(r.corpo()).isEqualTo("{\"detail\":\"desde deve ser uma data AAAA-MM-DD\"}");
		}
	}

	@Test
	void ca15_1_422_do_pydantic_para_41_caracteres_em_desde_e_em_ate() {
		for (String campo : List.of("desde", "ate")) {
			var r = obter(IND, campo, "9".repeat(41));
			assertThat(r.status()).isEqualTo(422);
			var e = r.json().path("detail").get(0);
			assertThat(e.path("loc").toString()).isEqualTo("[\"query\",\"" + campo + "\"]");
			assertThat(e.path("msg").asString()).isEqualTo("String should have at most 40 characters");
			assertThat(e.path("type").asString()).isEqualTo("string_too_long");
			assertThat(obter(CSV, campo, "9".repeat(41)).status()).isEqualTo(422);
		}
		assertThat(obter(IND, "desde", "9".repeat(40)).status()).isEqualTo(422);
		assertThat(obter(IND, "desde", "9".repeat(40)).corpo()).isEqualTo("{\"detail\":\"desde deve ser uma data AAAA-MM-DD\"}");
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "abc", "1.5", "-1", "" })
	void ca15_1_numero_id_invalido_da_422_do_pydantic(String valor) {
		for (String rota : List.of(IND, CSV, SR)) {
			var r = obter(rota, "numero_id", valor);
			assertThat(r.status()).as(rota + " " + valor).isEqualTo(422);
			assertThat(r.tipos422().getFirst()).isIn("int_parsing", "greater_than_equal");
		}
	}

	@Test
	void ca15_1_so_saude_invalido_da_bool_parsing_e_os_bools_do_parser_lax() {
		var r = obter(IND, "so_saude", "talvez");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.tipos422()).containsExactly("bool_parsing");
		for (String v : List.of("true", "1", "yes", "on", "t", "y", "True")) {
			assertThat(ok(IND, "so_saude", v).propertyNames()).containsExactly("saude", "sombra");
		}
		for (String v : List.of("false", "0", "no", "off")) {
			assertThat(ok(IND, "so_saude", v).has("volume")).isTrue();
		}
	}

	// port: test_spec14_indicadores.py::test_ca14_4_numero_inexistente_404
	@Test
	void ca15_1_numero_inexistente_da_404_nas_tres_rotas_e_o_periodo_invalido_vem_antes() {
		for (String rota : List.of(IND, SR, CSV)) {
			var r = obter(rota, "numero_id", "999999");
			assertThat(r.status()).as(rota).isEqualTo(404);
			assertThat(r.corpo()).isEqualTo("{\"detail\":\"Número não encontrado\"}");
		}
		var antes = obter(IND, "desde", "2026-10-17", "ate", "2026-10-16", "numero_id", "999999");
		assertThat(antes.status()).isEqualTo(422);
		assertThat(antes.detail()).isEqualTo("desde deve ser igual ou anterior a ate");
		assertThat(obter(CSV, "desde", "x", "numero_id", "999999").status()).isEqualTo(422);
	}

	private void conferir500(String rota, String... pares) {
		var r = obter(rota, pares);
		assertThat(r.status()).as(String.join(",", pares)).isEqualTo(500);
		assertThat(r.corpo()).isEqualTo("Internal Server Error");
		assertThat(r.cabecalho("Content-Type")).startsWith("text/plain");
	}

	@Test
	void ca15_1_extremos_do_calendario_dao_500_como_o_python() {
		conferir500(IND, "ate", "0001-01-03");
		conferir500(IND, "desde", "0001-01-01", "ate", "0001-01-01");
		conferir500(IND, "desde", "9999-12-31", "ate", "9999-12-31");
		conferir500(IND, "desde", "9999-12-01", "ate", "9999-12-01");
		conferir500(CSV, "desde", "9999-12-31", "ate", "9999-12-31");
		conferir500(CSV, "desde", "9999-12-01", "ate", "9999-12-01");
		assertThat(obter(IND, "desde", "9999-11-30", "ate", "9999-11-30").status()).as("o Calculo faz _limites(ate + 30), que soma mais 1 dia: 9999-11-30 e o ultimo que cabe").isEqualTo(200);
	}

	@Test
	void ca15_1_so_saude_nos_extremos_30_de_dezembro_passa_e_31_estoura() {
		assertThat(obter(IND, "desde", "9999-12-01", "ate", "9999-12-30", "so_saude", "true").status()).isEqualTo(200);
		conferir500(IND, "desde", "9999-12-01", "ate", "9999-12-31", "so_saude", "true");
	}

	// --- CA15.2 ---

	@Test
	void ca15_2_anterior_de_mesmo_tamanho_e_na_vespera_nos_exemplos_da_spec() {
		var casos = List.of(new String[] { "2026-10-16", "2026-10-16", "2026-10-15", "2026-10-15" },
				new String[] { "2026-03-01", "2026-03-31", "2026-01-29", "2026-02-28" },
				new String[] { "2026-07-19", "2026-10-16", "2026-04-20", "2026-07-18" });
		for (var c : casos) {
			var a = ind(c[0], c[1]).path("anterior");
			assertThat(a.path("desde").asString()).isEqualTo(c[2]);
			assertThat(a.path("ate").asString()).isEqualTo(c[3]);
			assertThat(a.propertyNames()).containsExactly("desde", "ate", "volume", "ia", "tempos", "transferencias", "fora_do_horario");
		}
	}

	@Test
	void ca15_2_sem_pedido_real_no_anterior_a_ia_fica_desligada() {
		var ia = ind("2026-10-12", "2026-10-14").path("anterior").path("ia");
		assertThat(ia.toString()).isEqualTo("{\"ligada\":false,\"conversas\":0,\"resolvidas\":0,\"taxa\":null}");
	}

	// --- CA15.10 ---

	// port: test_spec14_indicadores.py::test_criado_em_nulo_ou_malformado_e_ignorado_sem_500
	@ParameterizedTest
	@ValueSource(strings = { "", "lixo", "2026-10-12Tquebrado", "2026-10-12 25:00:00", "2026-10-1" })
	void ca15_10_data_malformada_no_banco_e_ignorada_sem_500_nas_tres_rotas(String ruim) {
		long c = conv(numA, J1, ruim);
		msg(c, "user", "2026-10-12T09:00:00");
		msg(c, "user", ruim);
		msg(c, "assistant", "2026-10-12T09:00:10");
		evento(c, ruim, "ia");
		ped(c, ruim, null);
		long c2 = conv(numA, J2, "2026-10-12T08:00:00", "humano", "Cliente", "aguardando_humano_desde", ruim);
		msg(c2, "user", ruim);
		assertThat(obter(IND, "desde", "2026-10-12", "ate", "2026-10-12").status()).isEqualTo(200);
		assertThat(obter(SR).status()).isEqualTo(200);
		assertThat(csv("2026-10-12", "2026-10-12").status()).isEqualTo(200);
		var d = ind("2026-10-12", "2026-10-12");
		assertThat(d.path("volume").path("mensagens_recebidas").asInt()).isEqualTo(1);
		assertThat(d.path("tempos").path("primeira_resposta").path("amostras").asInt()).isEqualTo(1);
	}

	@Test
	void ca15_10_datas_nulas_no_banco_tambem_sao_ignoradas() {
		long c = conv(numA, J1, "2026-10-12x");
		msg(c, "user", "2026-10-12T09:00:00");
		// conversa.criada_em e NOT NULL no schema: so o aguardando_humano_desde pode ser nulo
		long c2 = conv(numA, J2, "2026-10-12T08:00:00", "humano", "Cliente", "aguardando_humano_desde", null);
		msg(c2, "user", "2026-10-12T09:00:00");
		assertThat(obter(IND, "desde", "2026-10-12", "ate", "2026-10-12").status()).isEqualTo(200);
		assertThat(obter(SR).status()).isEqualTo(200);
		assertThat(csv("2026-10-12", "2026-10-12").status()).isEqualTo(200);
	}

	@Test
	void ca15_10_hora_com_fuso_conta_como_09h_local_sem_converter() {
		long c = conv(numA, J1, "2026-10-12T08:00:00");
		msg(c, "user", "2026-10-12T09:00:00+03:00");
		msg(c, "assistant", "2026-10-12T09:01:00+03:00");
		var d = ind("2026-10-12", "2026-10-12");
		assertThat(d.path("tempos").path("primeira_resposta").toString()).isEqualTo(tempo(60.0, 60.0, 1));
	}

	// --- CA15.11: viradas no fuso do Clock (D4) ---

	@Test
	void ca15_11_virada_do_dia_pelo_fuso_do_clock_e_nao_pelo_utc() {
		relogio.definir(Instant.parse("2026-11-01T02:30:00Z"));
		var padrao = ok(IND);
		assertThat(periodoDe(padrao)).isEqualTo("{\"desde\":\"2026-10-25\",\"ate\":\"2026-10-31\",\"dias\":7}");
		assertThat(get("/numeros/" + numA + "/custos").json().path("desde").asString()).isEqualTo("2026-10-02");
		long c = conv(numA, J1, "2026-10-31T08:00:00");
		msg(c, "user", "2026-10-31T23:30:00");
		var d = ind("2026-10-31", "2026-10-31");
		assertThat(d.path("mapa_hora").get(5).get(23).asInt()).isEqualTo(1);
		assertThat(d.path("por_dia").get(0).path("conversas").asInt()).isEqualTo(1);
	}

	@Test
	void ca15_11_hoje_do_modo_atual_e_a_data_do_clock_nao_a_do_utc() {
		relogio.definir(Instant.parse("2026-11-01T02:30:00Z"));
		cfg(numA, "modo", "ia_primeiro");
		long c = conv(numA, J1, "2026-10-12T08:00:00");
		msg(c, "user", "2026-11-01T09:00:00");
		msg(c, "assistant", "2026-11-01T09:00:10");
		// hoje (no fuso do Clock) e 31/10: o periodo so de 01/11 nao conta a IA ligada hoje
		var ia = ind("2026-11-01", "2026-11-01").path("ia");
		assertThat(ia.path("ligada").asBoolean()).isFalse();
		assertThat(ia.path("conversas").asInt()).isZero();
		// e o periodo que inclui 31/10 conta
		long c2 = conv(numA, J2, "2026-10-12T08:00:00");
		msg(c2, "user", "2026-10-31T09:00:00");
		msg(c2, "assistant", "2026-10-31T09:00:10");
		var ia2 = ind("2026-10-31", "2026-10-31").path("ia");
		assertThat(ia2.path("ligada").asBoolean()).isTrue();
		assertThat(ia2.path("resolvidas").asInt()).isEqualTo(1);
	}

	@Test
	void ca15_11_virada_do_mes_e_do_ano_e_bissexto() {
		assertThat(periodoDe(ind("2026-12-29", "2027-01-04"))).isEqualTo("{\"desde\":\"2026-12-29\",\"ate\":\"2027-01-04\",\"dias\":7}");
		var a = ind("2026-12-29", "2027-01-04").path("anterior");
		assertThat(a.path("desde").asString()).isEqualTo("2026-12-22");
		assertThat(a.path("ate").asString()).isEqualTo("2026-12-28");
		assertThat(periodoDe(ind("2028-02-28", "2028-03-01"))).isEqualTo("{\"desde\":\"2028-02-28\",\"ate\":\"2028-03-01\",\"dias\":3}");
		long c = conv(numA, J1, "2026-10-12T08:00:00");
		msg(c, "user", "2026-10-31T23:50:00");
		msg(c, "assistant", "2026-11-01T00:10:00");
		var d = ind("2026-10-31", "2026-10-31");
		assertThat(d.path("tempos").path("primeira_resposta").toString()).isEqualTo(tempo(1200.0, 1200.0, 1));
		assertThat(ind("2026-11-01", "2026-11-01").path("tempos").path("rodadas").asInt()).isZero();
	}

	@Test
	void ca15_11_clock_em_utc_leva_o_hoje_para_o_dia_do_utc() {
		relogio.definirZona(ZoneId.of("UTC"));
		relogio.definir(Instant.parse("2026-11-01T02:30:00Z"));
		assertThat(periodoDe(ok(IND))).isEqualTo("{\"desde\":\"2026-10-26\",\"ate\":\"2026-11-01\",\"dias\":7}");
	}

	// Horario de verao antigo (D4): o instante e o do fold=0 do Python (oraculo: naive.astimezone()).
	@Test
	void ca15_11_horario_de_verao_antigo_no_buraco_usa_o_deslocamento_anterior() {
		// 2018-11-04 (domingo) 00:30 nao existe em Sao Paulo (o relogio pulou de 00:00 para 01:00): fold=0 = -03:00 => 03:30Z => 01:30 (-02:00)
		cfg(numA, "fuso", "America/Sao_Paulo", "horario_json", "{\"dom\":[[\"01:00\",\"02:00\"]]}");
		long c = conv(numA, J1, "2018-10-01T08:00:00");
		msg(c, "user", "2018-11-04T00:30:00");
		msg(c, "assistant", "2018-11-04T00:31:00");
		var f = ind("2018-11-04", "2018-11-04").path("fora_do_horario");
		assertThat(f.toString()).isEqualTo("{\"rodadas\":0,\"respondidas\":0}");
	}

	@Test
	void ca15_11_horario_de_verao_antigo_na_sobreposicao_fica_com_o_primeiro_deslocamento() {
		// 2019-02-16 (sabado) 23:30 ocorre duas vezes; fold=0 = a primeira (-02:00) => 01:30Z => 22:30 em Etc/GMT+3
		cfg(numA, "fuso", "Etc/GMT+3", "horario_json", "{\"sab\":[[\"22:00\",\"23:00\"]]}");
		long c = conv(numA, J1, "2019-02-01T08:00:00");
		msg(c, "user", "2019-02-16T23:30:00");
		msg(c, "assistant", "2019-02-16T23:31:00");
		var f = ind("2019-02-16", "2019-02-16").path("fora_do_horario");
		assertThat(f.toString()).isEqualTo("{\"rodadas\":0,\"respondidas\":0}");
	}
}
