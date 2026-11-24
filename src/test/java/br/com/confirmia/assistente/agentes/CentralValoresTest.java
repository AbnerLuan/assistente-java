package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;

/**
 * CA11a.10 (D8): os valores decimais (_decimal, _separar, _canonico) saem com os MESMOS textos e mensagens do Python 3.13. Os
 * casos vêm da tabela gerada no Python (156 valores: os de test_decimal_normaliza, test_decimal_v2_*, test_v3_decimal_*,
 * test_v3_canonico_* e test_v4_canonico_*, mais unicode, limites e reais difíceis); a saída esperada é o
 * {@code _canonico(_decimal(v))} e o erro é a mensagem exata, sem rede. Mais os casos nomeados da spec.
 */
@Timeout(300)
class CentralValoresTest extends BaseDaCentral {

	static Stream<Arguments> valores() {
		return CasosDoPython.casos("valores").filter(a -> {
			// o _escrever omite nulo e texto so de espaco antes do _decimal (esses casos estao em CentralEscritasTest)
			JsonNode caso = (JsonNode) a.get()[1];
			JsonNode e = caso.get("entrada");
			return !(e.get("t").asString().equals("str") && e.get("v").asString().strip().isEmpty());
		});
	}

	// port: test_decimal_recusa_booleano, test_decimal_normaliza, test_decimal_v2_casos_validos, test_decimal_v2_ambiguos_viram_erro, test_decimal_v2_float_nao_finito_vira_erro,
	// test_decimal_v2_texto_que_nao_e_numero_vira_erro, test_decimal_v2_negativo_e_recusado, test_decimal_v2_notacao_cientifica,
	// test_v3_decimal_zero_recusado, test_v3_decimal_espacos, test_v3_decimal_separador_na_ponta_nao_sai_cru, test_v3_canonico_*, test_v4_canonico_texto
	@ParameterizedTest(name = "{0}")
	@MethodSource("valores")
	void ca11a_10_valor_pelo_central_lancar_bate_com_o_python(String rotulo, JsonNode caso) {
		Object entrada = CasosDoPython.valor(caso.get("entrada"));
		var a = new LinkedHashMap<String, Object>();
		a.put("tipo", "DESPESA");
		a.put("valor", entrada);
		if (!caso.get("erro").isNull()) {
			Exception e = falha("central_lancar", a);
			assertThat(e.getMessage()).isEqualTo(caso.get("erro").asString());
			assertThat(ehIncerto(e)).isFalse();
			semPedidos();
			return;
		}
		try {
			exec("central_lancar", a);
		}
		catch (Exception erro) {
			throw new AssertionError("o Python aceitou e o Java recusou: " + erro.getMessage(), erro);
		}
		assertThat(central.pedidos()).hasSize(1);
		assertThat(primeiroPedido().json().get("valor").asString()).isEqualTo(caso.get("saida").asString());
	}

	// port: test_valores_normalizados_chegam_no_corpo
	@Test
	void ca11a_10_valores_normalizados_chegam_no_corpo_das_tres_ferramentas() throws Exception {
		exec("central_lancar", entrada("tipo", "DESPESA", "valor", "R$ 1.234,56", "descricao", "  ", "obs", null));
		exec("central_peso", entrada("pesoKg", "82,4", "cinturaCm", "92,5"));
		exec("central_treino", entrada("modalidade", "Corrida", "distanciaKm", "5,2", "duracaoMin", 28));
		assertThat(pedido(0).texto()).isEqualTo("{\"tipo\":\"DESPESA\",\"valor\":\"1234.56\"}");
		assertThat(pedido(1).texto()).isEqualTo("{\"pesoKg\":\"82.4\",\"cinturaCm\":\"92.5\"}");
		assertThat(pedido(2).texto()).isEqualTo("{\"modalidade\":\"Corrida\",\"distanciaKm\":\"5.2\",\"duracaoMin\":28}");
	}

	// CA11a.10 nomeados na spec
	@Test
	void ca11a_10_os_casos_nomeados_da_spec() throws Exception {
		var esperado = new LinkedHashMap<Object, String>();
		esperado.put("1.234,56", "1234.56");
		esperado.put("1,5", "1.5");
		esperado.put("1.234.567", "1234567");
		esperado.put(0.1 + 0.2, "0.3");
		esperado.put(1e-07, "0.0000001");
		esperado.put(BigInteger.TEN.pow(39), "1" + "0".repeat(39));
		for (var e : esperado.entrySet()) {
			central.zerar();
			exec("central_lancar", entrada("tipo", "DESPESA", "valor", e.getKey()));
			assertThat(primeiroPedido().json().get("valor").asString()).as(String.valueOf(e.getKey())).isEqualTo(e.getValue());
		}
		for (String ambiguo : new String[]{"1.500", "1,500"}) {
			assertThat(falha("central_lancar", entrada("valor", ambiguo)).getMessage()).startsWith("Valor ambíguo: '" + ambiguo + "' pode ter");
		}
		for (Object recusado : new Object[]{"1e3", true, Double.NaN, "-5", "0,00", "abc", "45."}) {
			falha("central_lancar", entrada("valor", recusado));
		}
		semPedidosDepoisDeRecusas();
	}

	private void semPedidosDepoisDeRecusas() {
		// o ultimo pedido e o do loop de aceitos; as recusas nao somaram nenhum
		assertThat(central.pedidos()).hasSize(1);
	}

	// port: test_decimal_v2_erro_ambiguo_chega_ao_claude_sem_rede, test_v3_decimal_zero_pelo_loop_sem_rede
	@Test
	void ca11a_10_o_erro_de_valor_chega_ao_modelo_pelo_laco_sem_rede() {
		var res = rodarPelaConversa(DONO, mid("AMB"), chamada("central_lancar", com(args("central_lancar"), "valor", "1.500")),
				chamada("central_lancar", com(args("central_lancar"), "valor", "0,00")));
		assertThat(ehErro(res.get(0))).isTrue();
		assertThat(conteudo(res.get(0))).isEqualTo("Erro: Valor ambíguo: '1.500' pode ter separador de milhar ou decimal. Mande como número (1500 ou 1.5) "
				+ "ou com duas casas e sem separador de milhar ('1500.00').");
		assertThat(ehErro(res.get(1))).isTrue();
		assertThat(conteudo(res.get(1))).isEqualTo("Erro: Valor '0,00' inválido: o valor deve ser positivo; use tipo DESPESA/RECEITA.");
		semPedidos();
	}

	// port: test_decimal_float_minusculo_nao_vira_zero
	@Test
	void ca11a_10_real_minusculo_nao_vira_zero() throws Exception {
		exec("central_lancar", entrada("tipo", "DESPESA", "valor", 0.0000001));
		assertThat(primeiroPedido().json().get("valor").asString()).isNotEqualTo("0");
	}

	// port: test_v3_canonico_inteiro_enorme_chega_inteiro
	@Test
	void ca11a_10_inteiro_enorme_chega_inteiro_sem_aritmetica() throws Exception {
		var grande = BigInteger.TEN.pow(30).add(BigInteger.ONE);
		exec("central_lancar", entrada("tipo", "DESPESA", "valor", grande));
		assertThat(primeiroPedido().json().get("valor").asString()).isEqualTo(grande.toString());
		central.zerar();
		var gigante = BigInteger.TEN.pow(4000).add(BigInteger.ONE);
		exec("central_lancar", entrada("tipo", "DESPESA", "valor", gigante));
		assertThat(primeiroPedido().json().get("valor").asString()).hasSize(4001);
	}

	@Test
	void ca11a_10_os_quatro_campos_decimais_passam_pelo_mesmo_decimal() {
		assertThat(falha("central_peso", entrada("pesoKg", "-1")).getMessage())
				.isEqualTo("Valor '-1' inválido: o valor deve ser positivo; use tipo DESPESA/RECEITA.");
		assertThat(falha("central_peso", entrada("cinturaCm", "abc")).getMessage()).startsWith("Valor 'abc' não é um número.");
		assertThat(falha("central_treino", entrada("distanciaKm", "1.500")).getMessage()).startsWith("Valor ambíguo: '1.500'");
		assertThat(falha("central_lancar", entrada("valor", "1e3")).getMessage())
				.isEqualTo("Valor '1e3' em notação científica: mande o valor por extenso, ex.: 1500.00.");
		semPedidos();
	}

	@Test
	void ca11a_10_outros_campos_numericos_nao_passam_pelo_decimal_e_vao_como_o_modelo_mandou() throws Exception {
		exec("central_estudo", entrada("assunto", "x", "minutos", "1.500"));
		exec("central_treino", entrada("modalidade", "Corrida", "duracaoMin", "1,5", "kcalGastas", -5));
		assertThat(pedido(0).texto()).isEqualTo("{\"assunto\":\"x\",\"minutos\":\"1.500\"}");
		assertThat(pedido(1).texto()).isEqualTo("{\"modalidade\":\"Corrida\",\"duracaoMin\":\"1,5\",\"kcalGastas\":-5}");
	}

	static Map<String, Object> unico(String k, Object v) {
		var m = new LinkedHashMap<String, Object>();
		m.put(k, v);
		return m;
	}
}
