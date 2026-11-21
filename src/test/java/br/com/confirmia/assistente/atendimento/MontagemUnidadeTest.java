package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.nucleo.RelogioDeTeste;
import tools.jackson.databind.JsonNode;

/** CA12.22 (unidade): telefoneParaEmpresa, comOffset e tipoETexto contra o Python (oraculo-12b.json). */
class MontagemUnidadeTest {

	static Stream<JsonNode> telefones() {
		return Oraculo12b.linhas("telefone_para_empresa").stream();
	}

	// port: test_nono_digito_empresa.py::test_telefone_para_empresa_*
	@ParameterizedTest
	@MethodSource("telefones")
	void ca12_22_telefone_para_empresa_igual_ao_python(JsonNode linha) {
		Object entrada = linha.get(0).isNull() ? null : Oraculo12b.objeto(linha.get(0));
		assertThat(MontagemDoPedido.telefoneParaEmpresa(entrada)).isEqualTo(linha.get(1).asString());
	}

	// port: test_nono_digito_empresa.py::test_celular_de_12_digitos_ganha_o_nono_digito, test_fixo_e_estrangeiro_ficam_como_estao
	@Test
	void ca12_22_celular_de_12_digitos_ganha_o_nono_fixo_13_digitos_estrangeiro_e_ddd_com_zero_ficam() {
		assertThat(MontagemDoPedido.telefoneParaEmpresa("554299998888")).isEqualTo("5542999998888");
		assertThat(MontagemDoPedido.telefoneParaEmpresa("554232221111")).isEqualTo("554232221111");
		assertThat(MontagemDoPedido.telefoneParaEmpresa("5542999998888")).isEqualTo("5542999998888");
		assertThat(MontagemDoPedido.telefoneParaEmpresa("351912345678")).isEqualTo("351912345678");
		assertThat(MontagemDoPedido.telefoneParaEmpresa("550199998888")).isEqualTo("550199998888");
		assertThat(MontagemDoPedido.telefoneParaEmpresa(null)).isEmpty();
	}

	static Stream<JsonNode> offsets() {
		return Oraculo12b.linhas("com_offset").stream();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_3_request_segue_o_contrato (enviada_em com offset)
	@ParameterizedTest
	@MethodSource("offsets")
	void ca12_22_com_offset_poe_a_hora_local_no_fuso_do_clock(JsonNode linha) {
		assertThat(MontagemDoPedido.comOffset(linha.get(0).asString(), RelogioDeTeste.ZONA)).isEqualTo(linha.get(1).asString());
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "ontem", "2026-13-01T00:00:00", "2026-10-12T25:00:00", "10:00:00" })
	void ca12_22_com_offset_recusa_o_que_o_fromisoformat_recusa(String momento) {
		assertThatThrownBy(() -> MontagemDoPedido.comOffset(momento, RelogioDeTeste.ZONA)).isInstanceOf(RuntimeException.class);
	}

	static Stream<JsonNode> tipos() {
		return Oraculo12b.linhas("tipo_e_texto").stream();
	}

	@ParameterizedTest
	@MethodSource("tipos")
	void ca12_22_tipo_e_texto_igual_ao_python(JsonNode linha) {
		var r = MontagemDoPedido.tipoETexto(Map.of("papel", linha.get(0).asString(), "conteudo", linha.get(1).asString()));
		assertThat(List.of(r.tipo(), r.texto())).isEqualTo(List.of(linha.get(2).get(0).asString(), linha.get(2).get(1).asString()));
	}
}
