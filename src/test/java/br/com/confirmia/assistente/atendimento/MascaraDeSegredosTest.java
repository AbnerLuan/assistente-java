package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;

/**
 * D12 e CA13.21: a máscara de segredos é um algoritmo ({@code endpoint._mascarar}, endpoint.py:188-203), conferida byte a byte contra
 * a tabela que o Python gera (664 casos: segredo de 3 e de 4+, pedaço no começo e no fim, sobreposição, unicode e surrogate), e o
 * {@code sem_segredo} do endpoint com a credencial embutida na URL.
 */
class MascaraDeSegredosTest {

	static Stream<Arguments> tabela() {
		var l = new ArrayList<Arguments>();
		for (JsonNode c : Oraculo13a.linhas("mascara")) {
			l.add(Arguments.of(c.get(0).asString(), c.get(1).asString(), c.get(2).asString()));
		}
		return l.stream();
	}

	// port: test_spec17_integracao.py::test_sem_segredo_* (mascara por pedaço), test_qa_spec28_ataques.py::test_ca28_18_* (sem_segredo em pedaço)
	@ParameterizedTest(name = "ca13_21_mascarar #{index}")
	@MethodSource("tabela")
	void ca13_21_mascarar_igual_ao_python_byte_a_byte(String texto, String segredo, String esperado) {
		assertThat(MascaraDeSegredos.mascarar(texto, segredo)).isEqualTo(esperado);
	}

	@Test
	void ca13_21_segredo_de_3_pontos_so_e_trocado_inteiro() {
		assertThat(MascaraDeSegredos.mascarar("ab abc ab", "abc")).isEqualTo("ab [credencial] ab");
		assertThat(MascaraDeSegredos.mascarar("ab bc", "abc")).isEqualTo("ab bc");
	}

	@Test
	void ca13_21_segredo_de_4_ou_mais_e_trocado_tambem_por_pedaco_de_4() {
		assertThat(MascaraDeSegredos.mascarar("x tok-s y", "tok-sintetico")).isEqualTo("x [credencial] y");
		assertThat(MascaraDeSegredos.mascarar("x tok y", "tok-sintetico")).isEqualTo("x tok y");
	}

	@Test
	void ca13_21_conta_pontos_de_codigo_e_nao_char_utf16() {
		String s = "éñ€😀ab";
		// 4 pontos de código seguidos (e ñ € emoji): um emoji vale UM, não dois
		assertThat(MascaraDeSegredos.mascarar("x éñ€😀 y", s)).isEqualTo("x [credencial] y");
		assertThat(MascaraDeSegredos.mascarar("x €😀 y", s)).isEqualTo("x €😀 y");
	}

	@Test
	void ca13_21_surrogate_solto_no_texto_nao_derruba_e_conta_como_um() {
		assertThat(MascaraDeSegredos.mascarar("a\uD83Db abcd", "abcd")).isEqualTo("a\uD83Db [credencial]");
	}

	@Test
	void ca13_21_os_segredos_sao_aplicados_do_mais_longo_para_o_mais_curto() {
		// "tok-sintetico" cobre o pedaço "-sint" do outro: aplicado antes, o mais curto não pica o que sobra
		String saida = MascaraDeSegredos.semSegredo("tok-sintetico-1234 e ico-1234", List.of("tok-sintetico-1234", "1234"));
		assertThat(saida).isEqualTo("[credencial] e [credencial]");
	}

	// port: test_spec17_integracao.py::test_ler_url_credencial_*, test_qa_spec28_ataques.py::test_ca28_18_* (segredos da URL)
	@Test
	void ca13_21_os_segredos_do_endpoint_e_o_host_igual_ao_python() {
		for (JsonNode c : Oraculo13a.linhas("segredos_url")) {
			String url = c.get("url").asString();
			String auth = c.get("auth").asString();
			assertThat(LeituraDaConfigDaEmpresa.host(url)).as(url).isEqualTo(c.get("host").asString());
			var esperados = new ArrayList<String>();
			c.get("segredos").forEach(n -> esperados.add(n.asString()));
			var obtidos = MascaraDeSegredos.segredosDoEndpoint(url, auth);
			assertThat(obtidos).as(url + " / " + auth).containsExactlyInAnyOrderElementsOf(esperados);
			assertThat(obtidos.stream().map(MascaraDeSegredosTest::pontos).toList()).as("do mais longo para o mais curto")
					.isSortedAccordingTo(Comparator.reverseOrder());
		}
	}

	private static int pontos(String s) {
		return s.codePointCount(0, s.length());
	}

	@Test
	void ca13_21_sem_segredo_do_endpoint_igual_ao_python() {
		for (JsonNode c : Oraculo13a.linhas("sem_segredo_endpoint")) {
			var segredos = MascaraDeSegredos.segredosDoEndpoint(c.get("url").asString(), c.get("auth").asString());
			assertThat(MascaraDeSegredos.semSegredo(c.get("texto").asString(), segredos)).isEqualTo(c.get("saida").asString());
		}
	}

	// port: test_spec28_gateway.py::test_ca28_18_sem_segredo_inteiro_e_em_pedaco
	@Test
	void ca13_18_sem_segredo_inteiro_so_troca_o_segredo_inteiro() {
		var segredos = List.of("tok-sintetico-1234");
		assertThat(MascaraDeSegredos.semSegredoInteiro("Vou te atender com sintetico-12", segredos)).isEqualTo("Vou te atender com sintetico-12");
		assertThat(MascaraDeSegredos.semSegredoInteiro("eco tok-sintetico-1234 fim", segredos)).isEqualTo("eco [credencial] fim");
		assertThat(MascaraDeSegredos.semSegredo("Vou te atender com sintetico-12", segredos)).isEqualTo("Vou te atender com [credencial]");
	}

	@Test
	void ca13_21_texto_e_segredo_vazios_nunca_derrubam() {
		assertThat(MascaraDeSegredos.mascarar("", "abcd")).isEmpty();
		assertThat(MascaraDeSegredos.semSegredo("texto", List.of())).isEqualTo("texto");
		assertThat(MascaraDeSegredos.MASCARA).isEqualTo("[credencial]");
	}
}
