package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * CA15.22 / D7 (spec 15): os caracteres de controle no texto das respostas saem em hexa minusculo (\u001f, \u000e), como o json.dumps do
 * Python; DEL, U+2028 e emoji saem crus (ensure_ascii=False). O Jackson 3 escreve maiusculo por padrao: a 15 desliga o
 * WRITE_HEX_UPPER_CASE no mapper das respostas.
 */
class HexaMinusculoNoTextoCruTest extends BaseDosIndicadores {

	@Test
	void ca15_22_controle_em_hexa_minusculo_na_lista_de_sugestoes() {
		long c = conv(numA, J1, "2026-10-01T08:00:00", "ia", "Zo\u000e\u001f\u000b");
		ped(c, "2026-10-16T13:00:00").sombra().mensagens("[\"a\\u001fb\\u000ec\"]").salvar();
		String corpo = get("/sugestoes").corpo();
		assertThat(corpo).contains("\\u000e").contains("\\u001f").contains("\\u000b");
		assertThat(corpo).doesNotContain("\\u000E").doesNotContain("\\u001F").doesNotContain("\\u000B");
		assertThat(corpo).contains("a\\u001fb\\u000ec");
	}

	@Test
	void ca15_22_escapes_curtos_e_caracteres_crus_como_no_json_dumps() {
		long c = conv(numA, J1, "2026-10-01T08:00:00", "ia", "t\tn\nr\rb\bf\f\"q\"\\ \u007f \u2028 \uD83D\uDE00 ç");
		ped(c, "2026-10-16T13:00:00").sombra().salvar();
		String corpo = get("/sugestoes").corpo();
		assertThat(corpo).contains("\"nome_cliente\":\"t\\tn\\nr\\rb\\bf\\f\\\"q\\\"\\\\ \u007f \u2028 \uD83D\uDE00 ç\"");
	}

	@Test
	void ca15_22_controle_na_avaliacao_e_nos_indicadores() {
		long c = conv(numA, J1);
		long p = ped(c, "2026-10-16T13:00:00").sombra().salvar();
		var r = post("/sugestoes/" + p + "/avaliacao", "{\"avaliacao\":\"boa\",\"nota\":\"a\\u001fb\\u000e\"}");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).contains("a\\u001fb\\u000e\"");
		jdbc.sql("UPDATE numero SET apelido = ? WHERE id = ?").params("Ap\u001f\u000e", numA).update();
		assertThat(obter(IND, "desde", "2026-10-16", "ate", "2026-10-16").corpo()).contains("Ap\\u001f\\u000e").doesNotContain("\\u001F");
	}
}
