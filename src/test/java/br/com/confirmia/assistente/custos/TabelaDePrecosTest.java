package br.com.confirmia.assistente.custos;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CA10.12 (D9, custos.py:1-93): a tabela de preços literal, o prefixo mais longo, o modelo desconhecido, as contagens do
 * usage e o custo na mesma ordem de operações do Python, comparado bit a bit com o float calculado pelo Python.
 */
class TabelaDePrecosTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static JsonNode usage(String json) {
		return JSON.readTree(json);
	}

	private static boolean mesmoDouble(double a, String literalDoPython) {
		return Double.doubleToLongBits(a) == Double.doubleToLongBits(Double.parseDouble(literalDoPython));
	}

	@Test
	void ca10_12_a_tabela_tem_as_14_linhas_e_os_valores_de_custos_py() {
		Map<String, TabelaDePrecos.Preco> p = TabelaDePrecos.PRECOS;
		assertThat(p).hasSize(14);
		var esperado = List.of(new Object[] { "claude-fable-5-1", 10.0, 12.5, 0.25, 50.0 },
				new Object[] { "claude-fable-5", 10.0, 12.5, 1.0, 50.0 }, new Object[] { "claude-opus-5-5", 4.0, 5.0, 0.20, 20.0 },
				new Object[] { "claude-opus-5", 5.0, 6.25, 0.50, 25.0 }, new Object[] { "claude-opus-4-8", 5.0, 6.25, 0.50, 25.0 },
				new Object[] { "claude-opus-4-7", 5.0, 6.25, 0.50, 25.0 }, new Object[] { "claude-opus-4-6", 5.0, 6.25, 0.50, 25.0 },
				new Object[] { "claude-opus-4-5", 5.0, 6.25, 0.50, 25.0 }, new Object[] { "claude-sonnet-5-5", 2.0, 2.5, 0.10, 10.0 },
				new Object[] { "claude-sonnet-5", 2.0, 2.5, 0.20, 10.0 }, new Object[] { "claude-sonnet-4-6", 3.0, 3.75, 0.30, 15.0 },
				new Object[] { "claude-sonnet-4-5", 3.0, 3.75, 0.30, 15.0 }, new Object[] { "claude-haiku-5-5", 0.10, 0.125, 0.01, 0.50 },
				new Object[] { "claude-haiku-4-5", 1.0, 1.25, 0.10, 5.0 });
		for (var e : esperado) {
			var linha = p.get((String) e[0]);
			assertThat(linha).as((String) e[0]).isNotNull();
			assertThat(linha.entrada()).as(e[0] + " entrada").isEqualTo((double) e[1]);
			assertThat(linha.cacheGravado()).as(e[0] + " cache gravado").isEqualTo((double) e[2]);
			assertThat(linha.cacheLido()).as(e[0] + " cache lido").isEqualTo((double) e[3]);
			assertThat(linha.saida()).as(e[0] + " saída").isEqualTo((double) e[4]);
		}
		assertThat(TabelaDePrecos.PRECO_BUSCA_WEB).isEqualTo(0.01);
	}

	// port: test_prefixo_mais_longo_vence
	@ParameterizedTest
	@CsvSource({ "claude-opus-5-5-20260101,4.0,5.0,0.2,20.0", "claude-opus-5-5,4.0,5.0,0.2,20.0", "claude-opus-5,5.0,6.25,0.5,25.0",
			"claude-opus-5-20260101,5.0,6.25,0.5,25.0", "claude-haiku-4-5-20251001,1.0,1.25,0.1,5.0",
			"claude-sonnet-5-5-x,2.0,2.5,0.1,10.0", "claude-sonnet-5-20260101,2.0,2.5,0.2,10.0",
			"claude-fable-5-1-preview,10.0,12.5,0.25,50.0", "claude-fable-5-2,10.0,12.5,1.0,50.0" })
	void ca10_12_prefixo_mais_longo_vence_e_o_sufixo_de_data_casa(String modelo, double e, double cg, double cl, double s) {
		var p = new TabelaDePrecos().precoDoModelo(modelo);
		assertThat(p.entrada()).isEqualTo(e);
		assertThat(p.cacheGravado()).isEqualTo(cg);
		assertThat(p.cacheLido()).isEqualTo(cl);
		assertThat(p.saida()).isEqualTo(s);
	}

	// port: test_modelo_desconhecido_usa_o_mais_caro
	@ParameterizedTest
	@ValueSource(strings = { "modelo-falso", "claude-opus-50", "claude-opus-5x", "claude-sonnet-", "", "CLAUDE-OPUS-5", "xclaude-opus-5",
			"claude-haiku-4-6" })
	void ca10_12_modelo_desconhecido_ou_que_so_parece_usa_o_maximo_de_cada_coluna(String modelo) {
		var p = new TabelaDePrecos().precoDoModelo(modelo);
		assertThat(p.entrada()).isEqualTo(10.0);
		assertThat(p.cacheGravado()).isEqualTo(12.5);
		assertThat(p.cacheLido()).isEqualTo(1.0);
		assertThat(p.saida()).isEqualTo(50.0);
	}

	// port: test_custo_por_coluna_bate_com_a_tabela / test_busca_web_10_por_mil + CA10.12 (float do Python, bit a bit)
	@ParameterizedTest
	@CsvSource({ "claude-sonnet-5,1000,2000,3000,500,2,0.0349", "claude-opus-5-5,123,456,789,1011,0,0.0247482",
			"claude-haiku-4-5,1,1,1,1,0,7.35e-06", "claude-haiku-5-5,333,777,1234,4321,5,0.052355820000000004",
			"claude-fable-5-1,12345,67890,13579,24680,1,1.55416", "claude-opus-4-5,7,13,17,19,3,0.030622749999999997",
			"claude-sonnet-4-5,999999,1,2,3,0,3.0000497999999998", "modelo-desconhecido-xyz,1000,2000,3000,500,2,0.0945",
			"claude-sonnet-5,10,0,0,5,0,7e-05", "claude-fable-5,1,2,3,4,7,0.0702495", "claude-sonnet-5-5,101,202,303,404,1,0.0150197",
			"claude-opus-4-8,1000000,1000000,1000000,1000000,0,36.75", "claude-sonnet-4-6,3,3,3,3,3,0.03006615",
			"claude-haiku-4-5,1234567,0,0,0,9,1.324567" })
	void ca10_12_custo_usd_bit_a_bit_igual_ao_do_python(String modelo, long entrada, long cacheLido, long cacheGravado, long saida,
			long buscas, String literalDoPython) {
		String json = "{\"input_tokens\":" + entrada + ",\"cache_read_input_tokens\":" + cacheLido
				+ ",\"cache_creation_input_tokens\":" + cacheGravado + ",\"output_tokens\":" + saida
				+ ",\"server_tool_use\":{\"web_search_requests\":" + buscas + "}}";
		double custo = new TabelaDePrecos().custoUsd(modelo, usage(json));
		assertThat(mesmoDouble(custo, literalDoPython)).as(modelo + ": Java " + custo + " contra Python " + literalDoPython).isTrue();
	}

	@Test
	void ca10_12_usage_vazio_ou_ausente_custa_zero() {
		var t = new TabelaDePrecos();
		assertThat(t.custoUsd("claude-sonnet-5", usage("{}"))).isEqualTo(0.0);
		assertThat(t.custoUsd("claude-sonnet-5", null)).isEqualTo(0.0);
	}

	@Test
	void ca10_12_busca_web_custa_10_dolares_por_mil() {
		var t = new TabelaDePrecos();
		double c = t.custoUsd("claude-sonnet-5", usage("{\"server_tool_use\":{\"web_search_requests\":3}}"));
		assertThat(mesmoDouble(c, "0.03")).as("" + c).isTrue();
	}

	// port: test_modelo_desconhecido_avisa_uma_vez_so
	@Test
	void ca10_12_modelo_desconhecido_avisa_uma_vez_so_por_modelo_com_o_repr_do_python() {
		var log = new br.com.confirmia.assistente.canal.LogDeTeste();
		try {
			var t = new TabelaDePrecos();
			String modelo = "modelo-novo-" + System.nanoTime();
			t.precoDoModelo(modelo);
			t.precoDoModelo(modelo);
			t.custoUsd(modelo, usage("{\"input_tokens\":1}"));
			t.precoDoModelo("outro-" + modelo);
			String aviso = "Modelo '" + modelo + "' sem preço na tabela: custo calculado pelo preço mais caro";
			assertThat(log.quantos("WARNING", aviso)).isEqualTo(1);
			assertThat(log.quantos("WARNING", "sem preço na tabela")).isEqualTo(2);
			t.precoDoModelo("claude-opus-5");
			assertThat(log.quantos("WARNING", "sem preço na tabela")).isEqualTo(2);
		}
		finally {
			log.close();
		}
	}

	@Test
	void ca10_12_o_repr_do_modelo_com_aspa_simples_usa_aspas_duplas_como_o_python() {
		var log = new br.com.confirmia.assistente.canal.LogDeTeste();
		try {
			String modelo = "it's-" + System.nanoTime();
			new TabelaDePrecos().precoDoModelo(modelo);
			assertThat(log.tem("WARNING", "Modelo \"" + modelo + "\" sem preço na tabela: custo calculado pelo preço mais caro")).isTrue();
		}
		finally {
			log.close();
		}
	}
}
