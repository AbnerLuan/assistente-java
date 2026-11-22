package br.com.confirmia.assistente.atendimento.sugestoes;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA15.18 (spec 15): POST /api/atendimento/sugestoes/{pedido_id}/avaliacao. Portes de test_spec05_endpoint_sombra.py::test_avaliacao,
 * test_qa_spec05_sombra.py::test_qa_avaliacao_bordas e test_qa_avaliar_pedido_em_aberto_e_404 e
 * test_qa_spec05_volta1.py::test_qa_v1_servidor_aceita_nota_no_limite_com_nel_e_recusa_com_x1c. O texto cru da resposta vem do oraculo
 * (fixtures avaliacao-1.json e avaliacao-2.json).
 */
class AvaliacaoDaSugestaoTest extends BaseDasSugestoes {

	private static final String FAMILIA = "👩‍👩‍👧";
	private static final String EMOJI = "😀";

	private Resp avaliar(long pedido, String corpo) {
		return post(SUG + "/" + pedido + "/avaliacao", corpo);
	}

	private static String corpo(String avaliacao, String nota) {
		return "{\"avaliacao\":\"" + avaliacao + "\",\"nota\":" + JSON.writeValueAsString(nota) + "}";
	}

	// port: test_spec05_endpoint_sombra.py::test_avaliacao
	@Test
	void ca15_18_grava_com_nota_aparada_e_troca_para_ruim_com_nota_vazia_virando_null_texto_cru_do_python() {
		var s = semearSugestoes();
		var r = avaliar(id(s, "P1"), corpo("aceitavel", "  faltou perguntar o CEP 📮  "));
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo(comIds(recurso("avaliacao-1.json"), s));
		assertThat(jdbc.sql("SELECT avaliacao_nota FROM atendimento_pedido WHERE id = ?").param(id(s, "P1")).query(String.class).single())
			.isEqualTo("faltou perguntar o CEP 📮");
		var r2 = avaliar(id(s, "P2"), corpo("ruim", " "));
		assertThat(r2.status()).isEqualTo(200);
		assertThat(r2.corpo()).isEqualTo(comIds(recurso("avaliacao-2.json"), s));
		var troca = avaliar(id(s, "P1"), corpo("ruim", " "));
		assertThat(troca.json().path("avaliacao").asString()).isEqualTo("ruim");
		assertThat(troca.json().path("avaliacao_nota").isNull()).isTrue();
		assertThat(jdbc.sql("SELECT avaliacao_nota FROM atendimento_pedido WHERE id = ?").param(id(s, "P1")).query(String.class).optional())
			.isEmpty();
	}

	@Test
	void ca15_18_sem_nota_ou_nota_nula_grava_null_e_so_mexe_nas_duas_colunas() {
		var s = semearSugestoes();
		var antes = jdbc.sql("SELECT * FROM atendimento_pedido WHERE id = ?").param(id(s, "P1")).query().listOfRows().getFirst();
		assertThat(avaliar(id(s, "P1"), "{\"avaliacao\":\"boa\"}").status()).isEqualTo(200);
		assertThat(avaliar(id(s, "P1"), "{\"avaliacao\":\"boa\",\"nota\":null}").status()).isEqualTo(200);
		var depois = jdbc.sql("SELECT * FROM atendimento_pedido WHERE id = ?").param(id(s, "P1")).query().listOfRows().getFirst();
		for (var e : antes.entrySet()) {
			if (!e.getKey().equals("avaliacao") && !e.getKey().equals("avaliacao_nota")) {
				assertThat(depois.get(e.getKey())).as(e.getKey()).isEqualTo(e.getValue());
			}
		}
		assertThat(depois.get("avaliacao")).isEqualTo("boa");
		assertThat(depois.get("avaliacao_nota")).isNull();
	}

	// port: test_qa_spec05_sombra.py::test_qa_avaliacao_bordas e test_qa_spec05_volta1.py::test_qa_v1_servidor_aceita_nota_no_limite...
	@ParameterizedTest
	@ValueSource(ints = { 1000 })
	void ca15_18_notas_no_limite_de_1000_pontos_de_codigo_passam(int n) {
		var s = semearSugestoes();
		long p = id(s, "P1");
		assertThat(avaliar(p, corpo("boa", "x".repeat(n))).status()).isEqualTo(200);
		var emoji = avaliar(p, corpo("ruim", EMOJI.repeat(n)));
		assertThat(emoji.status()).isEqualTo(200);
		assertThat(emoji.json().path("avaliacao_nota").asString()).isEqualTo(EMOJI.repeat(n));
		assertThat(avaliar(p, corpo("boa", FAMILIA.repeat(200))).status()).isEqualTo(200);
		var nel = avaliar(p, corpo("boa", EMOJI.repeat(n) + "\u0085"));
		assertThat(nel.status()).as("U+0085 e aparado").isEqualTo(200);
		assertThat(nel.json().path("avaliacao_nota").asString()).isEqualTo(EMOJI.repeat(n));
	}

	@Test
	void ca15_18_notas_acima_de_1000_e_x1c_nao_aparado_dao_422_string_too_long() {
		var s = semearSugestoes();
		long p = id(s, "P1");
		for (String nota : List.of("x".repeat(1001), FAMILIA.repeat(201), EMOJI.repeat(1000) + "\u001c")) {
			var r = avaliar(p, corpo("boa", nota));
			assertThat(r.status()).isEqualTo(422);
			assertThat(r.tipos422()).containsExactly("string_too_long");
			assertThat(r.json().path("detail").get(0).path("loc").toString()).isEqualTo("[\"body\",\"nota\"]");
		}
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_pedido WHERE avaliacao IS NOT NULL").query(Long.class).single()).isZero();
	}

	// port: test_qa_spec05_sombra.py::test_qa_avaliacao_bordas (422 do corpo)
	@ParameterizedTest
	@ValueSource(strings = { "{\"avaliacao\":\"otima\"}", "{\"avaliacao\":\"BOA\"}", "{}", "{\"avaliacao\":null}",
			"{\"avaliacao\":\"boa\",\"extra\":1}", "nao json", "[]", "\"boa\"", "{\"avaliacao\":\"boa\",\"nota\":7}", "{\"avaliacao\":1}" })
	void ca15_18_corpo_invalido_da_422_e_nada_e_gravado(String corpo) {
		var s = semearSugestoes();
		var r = avaliar(id(s, "P1"), corpo);
		assertThat(r.status()).as(corpo).isEqualTo(422);
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_pedido WHERE avaliacao IS NOT NULL").query(Long.class).single()).isZero();
	}

	@Test
	void ca15_18_literal_fora_do_enum_diz_as_opcoes_e_campo_a_mais_da_extra_forbidden() {
		var s = semearSugestoes();
		var a = avaliar(id(s, "P1"), "{\"avaliacao\":\"otima\"}");
		assertThat(a.tipos422()).containsExactly("literal_error");
		assertThat(a.msgs422()).containsExactly("Input should be 'boa', 'aceitavel' or 'ruim'");
		var b = avaliar(id(s, "P1"), "{\"avaliacao\":\"boa\",\"extra\":1}");
		assertThat(b.tipos422()).containsExactly("extra_forbidden");
		assertThat(avaliar(id(s, "P1"), "{}").tipos422()).containsExactly("missing");
	}

	@Test
	void ca15_18_corpo_acima_de_1_mib_e_utf8_invalido_seguem_o_comportamento_das_specs_anteriores() {
		var s = semearSugestoes();
		String grande = "{\"avaliacao\":\"boa\",\"nota\":\"" + "x".repeat(1024 * 1024 + 10) + "\"}";
		assertThat(avaliar(id(s, "P1"), grande).status()).isEqualTo(413).as("teto de 1 MiB herdado das specs 02-06");
		var r = http("POST", API + SUG + "/" + id(s, "P1") + "/avaliacao", tokenDoDono, new byte[] { '{', (byte) 0xff, '}' });
		assertThat(r.status()).isEqualTo(400);
	}

	// port: test_qa_spec05_sombra.py::test_qa_avaliar_pedido_em_aberto_e_404 e test_qa_avaliacao_bordas (ids inexistentes)
	@Test
	void ca15_18_404_para_id_inexistente_pedido_em_aberto_e_pedido_real() {
		var s = semearSugestoes();
		for (long id : new long[] { 999999L, id(s, "P5"), id(s, "P6") }) {
			var r = avaliar(id, "{\"avaliacao\":\"boa\"}");
			assertThat(r.status()).as(String.valueOf(id)).isEqualTo(404);
			assertThat(r.corpo()).isEqualTo("{\"detail\":\"Sugestão não encontrada\"}");
		}
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_pedido WHERE avaliacao IS NOT NULL").query(Long.class).single()).isZero();
		assertThat(get(SUG).json().size()).isEqualTo(4);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "-1", "abc", "1.5", "9223372036854775808" })
	void ca15_18_ids_invalidos_dao_422_e_o_corpo_invalido_vem_antes_do_404(String id) {
		var r = post(SUG + "/" + id + "/avaliacao", "{\"avaliacao\":\"boa\"}");
		assertThat(r.status()).as(id).isEqualTo(422);
		assertThat(r.tipos422().getFirst()).isIn("int_parsing", "greater_than_equal", "less_than_equal");
		assertThat(post(SUG + "/999999/avaliacao", "{\"avaliacao\":\"otima\"}").status()).isEqualTo(422);
		assertThat(post(SUG + "/999999/avaliacao", "{\"avaliacao\":\"boa\"}").status()).isEqualTo(404);
	}

	@Test
	void ca15_18_sem_token_ou_token_de_outro_segredo_da_401_e_nao_grava() {
		var s = semearSugestoes();
		String url = API + SUG + "/" + id(s, "P1") + "/avaliacao";
		assertThat(http("POST", url, null, "{\"avaliacao\":\"boa\"}").status()).isEqualTo(401);
		assertThat(http("POST", url, "x.y.z", "{\"avaliacao\":\"boa\"}").status()).isEqualTo(401);
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_pedido WHERE avaliacao IS NOT NULL").query(Long.class).single()).isZero();
		assertThat(auditoriaDoAtendimento()).as("sem token nao grava auditoria").isEmpty();
	}

	// Auditoria (D13): cada POST com token grava uma linha, com o status real; as leituras nao gravam.
	@Test
	void ca15_18_auditoria_grava_post_modelo_da_rota_alvo_pedido_id_e_o_status_real_inclusive_404_e_422() {
		var s = semearSugestoes();
		long p1 = id(s, "P1");
		get(SUG);
		get(SUG + "/resumo");
		assertThat(auditoriaDoAtendimento()).isEmpty();
		assertThat(avaliar(p1, "{\"avaliacao\":\"boa\"}").status()).isEqualTo(200);
		assertThat(avaliar(999999, "{\"avaliacao\":\"boa\"}").status()).isEqualTo(404);
		assertThat(avaliar(p1, "{\"avaliacao\":\"otima\"}").status()).isEqualTo(422);
		var l = auditoriaDoAtendimento();
		assertThat(l).hasSize(3);
		for (Map<String, Object> linha : l) {
			assertThat(linha.get("metodo")).isEqualTo("POST");
			assertThat(linha.get("rota")).isEqualTo("/api/atendimento/sugestoes/{pedido_id}/avaliacao");
			assertThat(linha.get("login")).isEqualTo("master");
		}
		assertThat(l.get(0).get("alvo")).isEqualTo("{\"pedido_id\": " + p1 + "}");
		assertThat(l.get(0).get("status")).isEqualTo(200);
		assertThat(l.get(1).get("alvo")).isEqualTo("{\"pedido_id\": 999999}");
		assertThat(l.get(1).get("status")).isEqualTo(404);
		assertThat(l.get(2).get("status")).isEqualTo(422);
		for (var linha : l) {
			assertThat(String.valueOf(linha.get("alvo"))).doesNotContain("faltou").doesNotContain("@s.whatsapp.net").doesNotContain("5542999990001");
		}
	}

	@Test
	void ca15_18_avaliacao_nao_chama_ninguem_e_nao_manda_nada_ao_whatsapp() {
		var s = semearSugestoes();
		avaliar(id(s, "P1"), "{\"avaliacao\":\"boa\"}");
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca15_18_nota_com_unicode_e_aparada_pelo_strip_do_pydantic_u0085_sai_e_u001c_fica() {
		var s = semearSugestoes();
		long p = id(s, "P1");
		var r = avaliar(p, corpo("boa", "\u0085 olá שלום 😀 \u0085"));
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().path("avaliacao_nota").asString()).isEqualTo("olá שלום 😀");
		var fica = avaliar(p, corpo("boa", "\u001cx\u001c"));
		assertThat(fica.status()).isEqualTo(200);
		assertThat(fica.json().path("avaliacao_nota").asString()).isEqualTo("\u001cx\u001c");
		// os caracteres de controle saem em hexa minusculo no texto cru (D7), como o json.dumps do Python
		assertThat(new String(fica.bytes(), StandardCharsets.UTF_8)).contains("\\u001cx\\u001c");
	}
}
