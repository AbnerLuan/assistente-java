package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import tools.jackson.databind.JsonNode;

/**
 * Spec 11c, o oraculo do Python novo (commit 2615734) nos executores das 16 ferramentas novas, em 570 entradas de {@code novas} do
 * {@code casos-python.json} (tipos do Python, bordas de UTF-16, milhar, sinal, ids, {@code limpar}, datas e lembretes contra o relogio fixo
 * 2026-10-12T15:00:00Z) e em 44 respostas de {@code respostas_11c} (corte por item inteiro, resumo e catalogo, D10 e D11). Ninguem escreve a
 * mao o que o Python devolveria: o gerador roda o Python com a Central de mentira em memoria.
 */
@Timeout(600)
class CentralOraculo11cTest extends BaseDaCentral11c {

	@BeforeEach
	void relogioDoOraculo() {
		relogio.definir(Instant.parse("2026-10-12T15:00:00Z"));
	}

	static Stream<Arguments> novas() {
		return CasosDoPython.casos("novas");
	}

	// port: test_spec46_gastos_fixos.py, test_spec47_edicoes_central.py, test_spec48_investimentos_central.py (o corpo, o caminho, a query e a mensagem de cada entrada)
	@ParameterizedTest(name = "{0}")
	@MethodSource("novas")
	void ca11c_9_executor_bate_com_o_python_no_corpo_no_caminho_na_query_e_na_mensagem(String rotulo, JsonNode caso) throws Exception {
		String nome = caso.get("ferramenta").asString();
		var args = CasosDoPython.argumentos(caso.get("args"));
		boolean leitura = "GET".equals(caso.get("metodo").asString(null));
		if (!caso.get("erro").isNull()) {
			central.regra(p -> Resp.json(200, "{}"));
			Exception e = recusa(nome, args);
			assertThat(e.getMessage()).isEqualTo(caso.get("erro").asString());
			assertThat(central.pedidos()).as("recusa local: nenhum pedido").isEmpty();
			return;
		}
		central.regra(p -> leitura ? Resp.json(200, "{}") : escrita(p, "d"));
		rodar(nome, args);
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo(caso.get("metodo").asString());
		String esperadoAlvo = PREFIXO + caso.get("caminho").asString() + (caso.get("query").asString().isEmpty() ? "" : "?" + caso.get("query").asString());
		assertThat(p.alvo()).isEqualTo(esperadoAlvo);
		if (caso.get("corpo_json").isNull()) {
			assertThat(p.corpo()).isEmpty();
		}
		else {
			assertThat(p.texto()).isEqualTo(caso.get("corpo_json").asString());
		}
		if (leitura) {
			assertThat(rodar(nome, args)).isEqualTo(caso.get("saida").asString());
		}
	}

	static Stream<Arguments> respostas() {
		return CasosDoPython.casos("respostas_11c");
	}

	// port: test_spec47_edicoes_central.py::test_v1_lista_longa_corta_por_item_sem_truncar_id, test_qa_spec48.py::test_ca48_2_lista_enorme_nunca_trunca_id_nem_item,
	// test_spec46_gastos_fixos.py::test_ca46_1_consulta_com_competencia_devolve_texto_e_dados, test_spec48_investimentos_central.py::test_d1_catalogo_cita_ativos_e_lista_os_que_a_central_devolve
	@ParameterizedTest(name = "{0}")
	@MethodSource("respostas")
	void ca11c_15_resposta_bate_com_o_python_no_corte_por_item_no_resumo_e_no_catalogo(String rotulo, JsonNode caso) throws Exception {
		String nome = caso.get("ferramenta").asString();
		var args = CasosDoPython.argumentos(caso.get("args"));
		central.regra(p -> Resp.jsonCru(200, caso.get("corpo_raw").asString().getBytes(StandardCharsets.UTF_8)));
		if (!caso.get("erro").isNull()) {
			assertThat(recusa(nome, args).getMessage()).isEqualTo(caso.get("erro").asString());
			return;
		}
		String saida = rodar(nome, args);
		assertThat(saida).isEqualTo(caso.get("saida").asString());
		assertThat(saida.codePoints().noneMatch(c -> c >= 0xD800 && c <= 0xDFFF)).as("nenhum surrogate solto: o corte nao parte um emoji").isTrue();
	}

	@Test
	void ca11c_15_o_oraculo_cobre_o_corte_de_5000_itens_com_a_nota_no_formato_do_d10() {
		boolean achou = false;
		for (JsonNode c : OraculoDeCasos.secao("respostas_11c")) {
			String saida = c.path("saida").asString("");
			if (saida.endsWith(" itens não mostrados: refine a busca)")) {
				achou = true;
			}
		}
		assertThat(achou).isTrue();
	}
}
