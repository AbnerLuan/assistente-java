package br.com.confirmia.assistente.central;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.central.GravacaoNaCentral.Gravado;
import tools.jackson.databind.JsonNode;

/**
 * Spec 11c, CA11c.8 (D7): o {@code ResultadoDeEscrita.de(Gravado, vazio)} contra o oraculo do Python ({@code _resultado_de_escrita}: 216
 * combinacoes de descricao, replay, 409 chave_reutilizada e texto vazio da ferramenta). "Nada mudou" vem primeiro, com {@code \W} Unicode.
 */
class ResultadoDeEscritaTest {

	static Stream<Arguments> casos() {
		return OraculoDaCentral.casos("resultado",
				c -> "'" + c.get("descricao").asString() + "' replay=" + c.get("replay").asBoolean() + " 409=" + c.get("reutilizada").asBoolean());
	}

	// port: test_qa_spec47.py::test_ca47_6_nada_mudou_com_espaco_antes_nao_diz_que_gravou, test_spec47_edicoes_central.py::test_v1_nada_mudou_tolerante_e_vale_em_replay,
	// test_qa_spec48.py::test_ca48_8_a_palavra_nada_mudou_no_meio_nao_esconde_a_chave, test_qa_spec48.py::test_ca48_8_200_sem_descricao_usa_texto_padrao
	@ParameterizedTest(name = "{0}")
	@MethodSource("casos")
	void ca11c_8_resultado_bate_com_o_python(String rotulo, JsonNode caso) {
		var g = new Gravado(caso.get("descricao").asString(), "K:1", caso.get("replay").asBoolean(), caso.get("reutilizada").asBoolean(), null);
		assertThat(ResultadoDeEscrita.de(g, caso.get("vazio").asString())).as(rotulo).isEqualTo(caso.get("saida").asString());
	}

	@Test
	void ca11c_8_os_tres_textos_e_o_vazio_do_409() {
		assertThat(ResultadoDeEscrita.de(new Gravado("D", "K:1", false, false, null), "x"))
				.isEqualTo("Feito na Central: D. Chave (para central_desfazer): K:1");
		assertThat(ResultadoDeEscrita.de(new Gravado("D", "K:1", true, false, null), "x"))
				.isEqualTo("Já estava feito na Central (repetição desta mesma mensagem): D. Chave: K:1. Não repita.");
		assertThat(ResultadoDeEscrita.de(new Gravado("D", "K:1", true, true, null), "x"))
				.isEqualTo("Já estava feito na Central (esta mensagem já tinha sido processada): D. Chave: K:1. Não repita.");
		assertThat(ResultadoDeEscrita.de(new Gravado("", "K:1", true, true, null), "conta fixa atualizada"))
				.isEqualTo("Já estava feito na Central (esta mensagem já tinha sido processada): a operação original desta mensagem. Chave: K:1. Não repita.");
		assertThat(ResultadoDeEscrita.de(new Gravado("", "K:1", false, false, null), "conta fixa atualizada"))
				.isEqualTo("Feito na Central: conta fixa atualizada. Chave (para central_desfazer): K:1");
	}
}
