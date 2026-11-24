package br.com.confirmia.assistente.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;

/**
 * Spec 11c, CA11c.9 (D8): os validadores comuns do {@code central/ValidadoresDaCentral}, um a um, contra o oraculo do Python
 * ({@code validadores} do casos-python.json: 1010 entradas com tipos do Python, bordas de UTF-16, milhar, sinal, ids e {@code limpar}).
 * Mensagens exatas, inclusive o {@code repr}. Unitario: sem Spring, sem rede. O "hoje" do oraculo e 2026-10-12.
 */
class ValidadoresDaCentralTest {

	static final LocalDate HOJE = LocalDate.of(2026, 10, 12);

	static Stream<Arguments> casos() {
		return OraculoDaCentral.casos("validadores", c -> c.get("fn").asString() + " " + c.get("args").toString());
	}

	private static String canon(Object r) {
		if (r == null) {
			return null;
		}
		if (r instanceof List<?> l) {
			return OraculoDaCentral.JSON.writeValueAsString(l);
		}
		return String.valueOf(r);
	}

	@SuppressWarnings("unchecked")
	private static Object chamar(String fn, List<JsonNode> a) {
		return switch (fn) {
			case "conta" -> ValidadoresDaCentral.conta(a.get(0));
			case "escopo" -> ValidadoresDaCentral.escopo(a.get(0));
			case "valorDaConta" -> ValidadoresDaCentral.valorDaConta(a.get(0), a.get(1).asString());
			case "idDoItem" -> ValidadoresDaCentral.idDoItem(a.get(0), a.get(1).asString(), a.get(2).asString());
			case "textoLivre" -> ValidadoresDaCentral.textoLivre(a.get(0).asString(), a.get(1), a.get(2).asInt(), a.get(3).asBoolean());
			case "booleano" -> ValidadoresDaCentral.booleano(a.get(0).asString(), a.get(1));
			case "camposAceitos" -> {
				ValidadoresDaCentral.camposAceitos(mapa(a.get(0)), new LinkedHashSet<>(OraculoDaCentral.textos(a.get(1))));
				yield null;
			}
			case "limpar" -> ValidadoresDaCentral.limpar(a.get(0), OraculoDaCentral.textos(a.get(1)), mapa(a.get(2)));
			case "ativo" -> ValidadoresDaCentral.ativo(a.get(0));
			case "sinal" -> ValidadoresDaCentral.sinal(a.get(0));
			case "grandeza" -> ValidadoresDaCentral.grandeza(a.get(0).asString(), a.get(1), a.get(2).asBoolean());
			case "dataNaoFutura" -> ValidadoresDaCentral.dataNaoFutura(a.get(0), HOJE);
			case "dataOuHoje" -> ValidadoresDaCentral.dataOuHoje(a.get(0), HOJE);
			case "subtipo" -> ValidadoresDaCentral.subtipo(a.get(0));
			case "informado" -> ValidadoresDaCentral.informado(a.get(0));
			default -> throw new IllegalArgumentException(fn);
		};
	}

	private static Map<String, JsonNode> mapa(JsonNode objeto) {
		var m = new LinkedHashMap<String, JsonNode>();
		objeto.properties().forEach(e -> m.put(e.getKey(), e.getValue()));
		return m;
	}

	// port: test_spec46_gastos_fixos.py::test_conta_com_controle_ou_surrogate_solto_e_recusada_localmente, test_qa_spec46.py::test_ca46_3_conta_invalida_nao_chama_a_central,
	// test_qa_spec47.py::test_d5b_limite_exato_passa_e_um_a_mais_recusa, test_qa_spec48.py::test_ca48_1_ativo_limites_e_unicode (os validadores, um a um)
	@ParameterizedTest(name = "{0}")
	@MethodSource("casos")
	void ca11c_9_validador_bate_com_o_python(String rotulo, JsonNode caso) {
		var a = new ArrayList<JsonNode>();
		caso.get("args").forEach(t -> a.add(OraculoDaCentral.no(t)));
		String fn = caso.get("fn").asString();
		if (!caso.get("erro").isNull()) {
			assertThatThrownBy(() -> chamar(fn, a)).as(rotulo).isInstanceOf(ErroCentral.class).hasMessage(caso.get("erro").asString());
			return;
		}
		Object r = chamar(fn, a);
		assertThat(canon(r)).as(rotulo).isEqualTo(caso.get("saida").isNull() ? null : caso.get("saida").asString());
	}

	@Test
	void ca11c_9_a_tabela_do_oraculo_cobre_todos_os_validadores_do_d8() {
		var fns = new LinkedHashSet<String>();
		OraculoDaCentral.secao("validadores").forEach(c -> fns.add(c.get("fn").asString()));
		assertThat(fns).containsExactlyInAnyOrder("conta", "escopo", "valorDaConta", "idDoItem", "textoLivre", "booleano", "camposAceitos",
				"limpar", "ativo", "sinal", "grandeza", "dataNaoFutura", "dataOuHoje", "subtipo", "informado");
		assertThat(OraculoDaCentral.secao("validadores").size()).isGreaterThan(900);
	}

	@Test
	void ca11c_9_as_constantes_do_d8_sao_as_do_python() {
		assertThat(ValidadoresDaCentral.LIMITE_CONTA).isEqualTo(100);
		assertThat(ValidadoresDaCentral.LIMITE_DESCRICAO).isEqualTo(200);
		assertThat(ValidadoresDaCentral.LIMITE_LOJA).isEqualTo(80);
		assertThat(ValidadoresDaCentral.LIMITE_CATEGORIA_CONTA).isEqualTo(80);
		assertThat(ValidadoresDaCentral.LIMITE_NOME_CONTA).isEqualTo(100);
		assertThat(ValidadoresDaCentral.LIMITE_TEXTO_CURTO).isEqualTo(100);
		assertThat(ValidadoresDaCentral.LIMITE_OBSERVACAO).isEqualTo(1000);
		assertThat(ValidadoresDaCentral.LIMITE_ATIVO).isEqualTo(120);
		assertThat(ValidadoresDaCentral.LIMITE_SUBTIPO).isEqualTo(40);
		assertThat(ValidadoresDaCentral.LIMITE_MOVIMENTACOES).isEqualTo(50);
		assertThat(ValidadoresDaCentral.ESCOPOS_CONTA).containsExactly("MES", "DAQUI_EM_DIANTE");
		assertThat(ValidadoresDaCentral.LIMPAR_LANC).containsExactly("obs", "formaPagamento");
		assertThat(ValidadoresDaCentral.LIMPAR_PEND).containsExactly("observacao", "prazo", "lembrarEm");
		assertThat(ValidadoresDaCentral.LIMPAR_MOV).containsExactly("obs", "taxas");
		assertThat(ValidadoresDaCentral.TIPOS_MOVIMENTACAO).containsExactly("COMPRA", "VENDA", "PROVENTO", "APLICACAO", "RESGATE");
		assertThat(ValidadoresDaCentral.TIPOS_DA_CONSULTA).containsExactly("COMPRA", "VENDA", "PROVENTO", "APLICACAO", "RESGATE", "APORTE", "RETIRADA",
				"EVENTO");
		assertThat(ValidadoresDaCentral.SUBTIPOS_PROVENTO).containsExactly("DIVIDENDO", "JCP", "RENDIMENTO_FII", "JUROS_CUPOM", "REEMBOLSO",
				"ALUGUEL_ACOES");
		assertThat(ValidadoresDaCentral.CASAS_DA_GRANDEZA).containsEntry("quantidade", 8).containsEntry("precoUnitario", 6).containsEntry("valor", 2)
				.containsEntry("taxas", 2);
	}
}
