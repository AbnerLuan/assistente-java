package br.com.confirmia.assistente.base.banco.migracao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.banco.migracao.ConversaoDeValor.ForaDoTipo;

/** Spec F1a, CAF1a.4 e CAF1a.5 sem banco: as conversões de data, JSON, boolean e número do migrador. */
class ConversaoDeValorTest {

	private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

	@ParameterizedTest(name = "{0} -> {1}")
	@CsvSource(delimiter = '|', value = {
			// sem deslocamento: o fuso do parâmetro (UTC-3)
			"2026-11-24T10:00:00 | 2026-11-24T13:00:00Z", "2026-11-24T10:00 | 2026-11-24T13:00:00Z", "2026-11-24 10:00:00 | 2026-11-24T13:00:00Z",
			"2026-11-24T10:00:00.5 | 2026-11-24T13:00:00.500Z", "2026-11-24T10:00:00.123456 | 2026-11-24T13:00:00.123456Z",
			// com deslocamento: o deslocamento manda
			"2026-11-24T10:00:00+00:00 | 2026-11-24T10:00:00Z", "2026-11-24T10:00:00.250+00:00 | 2026-11-24T10:00:00.250Z",
			"2026-11-24 10:00:00-03:00 | 2026-11-24T13:00:00Z", "2026-11-24T10:00:00Z | 2026-11-24T10:00:00Z",
			"2026-11-24T10:00:00+0530 | 2026-11-24T04:30:00Z",
			// o PostgreSQL guarda microssegundos: o que passa disso é truncado de forma explícita (a conferência calcula igual dos dois lados)
			"2026-11-24T10:00:00.1234567 | 2026-11-24T13:00:00.123456Z"})
	void caf1a_4_datas_nas_formas_do_sqlite(String texto, String esperado) throws Exception {
		assertThat(ConversaoDeValor.converter(TipoDaColuna.INSTANTE, texto.strip(), SAO_PAULO)).isEqualTo(Instant.parse(esperado.strip()));
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "ontem", "2026-11-24", "2026-13-01T10:00:00", "2026-02-29T10:00:00", "2026-11-24T24:00:00", "2026-11-24T10:60:00",
			"2026-11-24T10:00:00+25:00", "24/11/2026 10:00:00", "2026-11-24T10:00:00 ", "2026-11-24T10:00:00.", "20261124T100000"})
	void caf1a_5_data_fora_do_formato_ou_do_calendario_falha(String texto) {
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.INSTANTE, texto, SAO_PAULO)).isInstanceOf(ForaDoTipo.class);
	}

	@Test
	void caf1a_5_a_razao_do_erro_nunca_cita_o_valor() {
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.INSTANTE, "SEGREDO-123", SAO_PAULO)).hasMessageNotContaining("SEGREDO");
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.JSONB, "{\"a\": SEGREDO-123", SAO_PAULO)).hasMessageNotContaining("SEGREDO");
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.BOOLEANO, 12345L, SAO_PAULO)).hasMessageNotContaining("12345");
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.INTEIRO, "SEGREDO-123", SAO_PAULO)).hasMessageNotContaining("SEGREDO");
	}

	@Test
	void caf1a_4_nulo_vira_nulo_em_todos_os_tipos() throws Exception {
		for (TipoDaColuna tipo : TipoDaColuna.values()) {
			assertThat(ConversaoDeValor.converter(tipo, null, SAO_PAULO)).isNull();
		}
	}

	@Test
	void caf1a_4_boolean_so_aceita_0_e_1() throws Exception {
		assertThat(ConversaoDeValor.converter(TipoDaColuna.BOOLEANO, 0, SAO_PAULO)).isEqualTo(false);
		assertThat(ConversaoDeValor.converter(TipoDaColuna.BOOLEANO, 1L, SAO_PAULO)).isEqualTo(true);
		for (Object ruim : new Object[]{2L, -1, "1", "true", 1.0}) {
			assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.BOOLEANO, ruim, SAO_PAULO)).isInstanceOf(ForaDoTipo.class);
		}
	}

	@Test
	void caf1a_4_inteiro_e_real() throws Exception {
		assertThat(ConversaoDeValor.converter(TipoDaColuna.INTEIRO, 7, SAO_PAULO)).isEqualTo(7L);
		assertThat(ConversaoDeValor.converter(TipoDaColuna.INTEIRO, Long.MAX_VALUE, SAO_PAULO)).isEqualTo(Long.MAX_VALUE);
		assertThat(ConversaoDeValor.converter(TipoDaColuna.REAL, 0L, SAO_PAULO)).isEqualTo(0.0);
		assertThat(ConversaoDeValor.converter(TipoDaColuna.REAL, 1.5, SAO_PAULO)).isEqualTo(1.5);
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.INTEIRO, 1.5, SAO_PAULO)).isInstanceOf(ForaDoTipo.class);
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.INTEIRO, new byte[]{1}, SAO_PAULO)).isInstanceOf(ForaDoTipo.class);
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.REAL, "1.5", SAO_PAULO)).isInstanceOf(ForaDoTipo.class);
	}

	@Test
	void caf1a_4_texto_com_unicode_passa_e_com_nul_ou_surrogate_solto_falha() throws Exception {
		assertThat(ConversaoDeValor.converter(TipoDaColuna.TEXTO, "Olá 😀 日本語", SAO_PAULO)).isEqualTo("Olá 😀 日本語");
		assertThat(ConversaoDeValor.converter(TipoDaColuna.TEXTO, "", SAO_PAULO)).isEqualTo("");
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.TEXTO, "a" + (char) 0 + "b", SAO_PAULO)).isInstanceOf(ForaDoTipo.class);
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.TEXTO, "a" + Character.toString(0xD83D).charAt(0), SAO_PAULO))
				.isInstanceOf(ForaDoTipo.class);
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.TEXTO, new byte[]{65}, SAO_PAULO)).isInstanceOf(ForaDoTipo.class);
	}

	@Test
	void caf1a_4_json_valido_vira_forma_canonica_igual_para_a_mesma_informacao() throws Exception {
		var a = (ConversaoDeValor.Json) ConversaoDeValor.converter(TipoDaColuna.JSONB, "{\"b\": 1.50, \"a\": [1, 2, {\"c\": null}], \"u\": \"\\u00e7\"}",
				SAO_PAULO);
		var b = (ConversaoDeValor.Json) ConversaoDeValor.converter(TipoDaColuna.JSONB, "{\"u\":\"ç\",\"a\":[1,2,{\"c\":null}],\"b\":1.5}", SAO_PAULO);
		assertThat(a.canonico()).isEqualTo(b.canonico());
		// o que muda de informação muda a forma
		var c = (ConversaoDeValor.Json) ConversaoDeValor.converter(TipoDaColuna.JSONB, "{\"u\":\"ç\",\"a\":[2,1,{\"c\":null}],\"b\":1.5}", SAO_PAULO);
		assertThat(c.canonico()).isNotEqualTo(a.canonico());
		// o texto que vai ao jsonb é o original
		assertThat(a.texto()).contains("1.50");
		// o que o jsonb devolve (números normalizados, chaves em outra ordem) cai na mesma forma
		assertThat(ConversaoDeValor.canonicoDoJson("{\"a\": [1, 2, {\"c\": null}], \"b\": 1.50, \"u\": \"ç\"}")).isEqualTo(a.canonico());
		assertThat(ConversaoDeValor.canonicoDoJson("{\"n\": 100}")).isEqualTo(ConversaoDeValor.canonicoDoJson("{\"n\": 1e2}"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "  ", "{", "{\"a\": }", "[1, 2", "{} {}", "[] lixo", "NaN", "{\"a\": NaN}", "{\"a\": Infinity}", "{'a': 1}",
			"{\"a\": \"\\u0000\"}",
			"{\"\\u0000\": 1}", "[\"x\\u0000\"]"})
	void caf1a_5_json_quebrado_ou_que_o_jsonb_nao_grava_falha(String texto) {
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.JSONB, texto, SAO_PAULO)).isInstanceOf(ForaDoTipo.class);
	}

	@Test
	void caf1a_4_json_escalar_e_aceito_como_o_jsonb_aceita() throws Exception {
		for (String texto : new String[]{"1", "\"texto\"", "true", "null", "[]", "{}"}) {
			assertThat(ConversaoDeValor.converter(TipoDaColuna.JSONB, texto, SAO_PAULO)).isInstanceOf(ConversaoDeValor.Json.class);
		}
	}

	/** F1c, D4: a coluna json guarda o texto e aceita o escape de NUL; o jsonb não. */
	@Test
	void caff1c_json_guarda_o_texto_e_aceita_o_escape_de_nul_que_o_jsonb_recusa() throws Exception {
		String comNul = "{\"a\": \"x\\u0000y\",  \"b\": 1}";
		var json = (ConversaoDeValor.Json) ConversaoDeValor.converter(TipoDaColuna.JSON, comNul, SAO_PAULO);
		assertThat(json.texto()).isEqualTo(comNul);
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.JSONB, comNul, SAO_PAULO)).isInstanceOf(ForaDoTipo.class);
		// o resto da validação vale nos dois: quebrado, vazio, NaN
		for (String ruim : new String[]{"", "{", "[] lixo", "{\"a\": NaN}"}) {
			assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.JSON, ruim, SAO_PAULO)).isInstanceOf(ForaDoTipo.class);
		}
	}

	/** F1c, D5: conversa.limite_avisado_em guarda só o dia, como foi escrito. */
	@ParameterizedTest
	@CsvSource({"2026-11-24,2026-11-24", "2026-11-24T23:59:59,2026-11-24", "2026-11-24 00:00:00,2026-11-24", "2026-02-28T10:00:00+00:00,2026-02-28"})
	void caff1c_data_so_com_o_dia(String texto, String esperado) throws Exception {
		assertThat(ConversaoDeValor.converter(TipoDaColuna.DATA, texto, SAO_PAULO)).isEqualTo(esperado);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "ontem", "2026-02-30", "2026-13-01", "24/11/2026", "20261124"})
	void caff1c_data_so_com_o_dia_invalida_falha_sem_o_conteudo(String texto) {
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.DATA, texto, SAO_PAULO)).isInstanceOf(ForaDoTipo.class)
				.hasMessageNotContaining("ontem");
		assertThatThrownBy(() -> ConversaoDeValor.converter(TipoDaColuna.DATA, 20261124L, SAO_PAULO)).isInstanceOf(ForaDoTipo.class);
	}
}
