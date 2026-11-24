package br.com.confirmia.assistente.base.texto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * D9 da spec 05: as listas das mensagens 422 {@code Ferramentas desconhecidas: [...]} e 409 {@code Ainda é destino de:
 * [...]} levam o {@code repr} de lista de {@code str} do Python. O formatador é o {@code PythonTexto.reprDaLista} que a
 * spec 04 já criou no núcleo: estes testes o fixam com aspas, barra invertida e não ASCII (passam desde já; a spec 05
 * apenas passa a depender dele).
 */
class ReprDePythonTest {

	private static String repr(String... itens) {
		return PythonTexto.reprDaLista(List.of(itens));
	}

	@Test
	void d9_lista_vazia_e_lista_simples() {
		assertThat(repr()).isEqualTo("[]");
		assertThat(repr("a")).isEqualTo("['a']");
		assertThat(repr("web_search", "lembretes")).isEqualTo("['web_search', 'lembretes']");
	}

	@Test
	void d9_aspas_simples_dentro_trocam_para_aspas_duplas() {
		assertThat(repr("it's")).isEqualTo("[\"it's\"]");
		assertThat(repr("it's", "ok")).isEqualTo("[\"it's\", 'ok']");
	}

	@Test
	void d9_aspas_duplas_dentro_ficam_como_estao() {
		assertThat(repr("diz \"oi\"")).isEqualTo("['diz \"oi\"']");
	}

	@Test
	void d9_aspas_simples_e_duplas_juntas_escapam_a_simples() {
		assertThat(repr("a'b\"c")).isEqualTo("['a\\'b\"c']");
	}

	@Test
	void d9_barra_invertida_e_dobrada() {
		assertThat(repr("a\\b")).isEqualTo("['a\\\\b']");
		assertThat(repr("\\")).isEqualTo("['\\\\']");
	}

	@Test
	void d9_nao_ascii_imprimivel_fica_como_esta() {
		assertThat(repr("ação", "日本語", "שלום", "🎉")).isEqualTo("['ação', '日本語', 'שלום', '🎉']");
	}

	@Test
	void d9_controle_e_nao_imprimivel_viram_escape() {
		assertThat(repr("a\nb")).isEqualTo("['a\\nb']");
		assertThat(repr("a\tb\rc")).isEqualTo("['a\\tb\\rc']");
		assertThat(repr("\u0000")).isEqualTo("['\\x00']");
		assertThat(repr("\u007f")).isEqualTo("['\\x7f']");
		assertThat(repr(" ")).isEqualTo("['\\xa0']");
		assertThat(repr("​")).isEqualTo("['\\u200b']");
		assertThat(repr(" ")).isEqualTo("['\\u2028']");
	}

	@Test
	void d9_jid_de_grupo_e_de_individual_ficam_limpos() {
		assertThat(repr("5500000000001@s.whatsapp.net", "120363000000000001@g.us"))
				.isEqualTo("['5500000000001@s.whatsapp.net', '120363000000000001@g.us']");
	}
}
