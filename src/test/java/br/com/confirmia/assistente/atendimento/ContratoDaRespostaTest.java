package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.canal.LogDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CA12.23 (unidade, sem Spring): ContratoDaResposta.validar contra o oráculo gerado pelo endpoint.validar do Python
 * (oraculo-12b.json, seção validar): cada recusa dá o erro e o detalhe literais, cada aceite dá o mesmo Resultado.
 */
class ContratoDaRespostaTest {

	static Stream<JsonNode> casos() {
		return Oraculo12b.linhas("validar").stream();
	}

	private static void conferir(Resultado r, JsonNode esperado) {
		assertThat(r.acao()).isEqualTo(texto(esperado, "acao"));
		assertThat(r.erro()).isEqualTo(texto(esperado, "erro"));
		assertThat(r.motivo()).isEqualTo(texto(esperado, "motivo"));
		assertThat(r.mensagemCliente()).isEqualTo(texto(esperado, "mensagem_cliente"));
		assertThat(r.detalhe()).isEqualTo(texto(esperado, "detalhe"));
		assertThat(r.silenciosa()).isFalse();
		List<String> mensagens = esperado.get("mensagens").isNull() ? null
				: Oraculo12b.JSON.convertValue(esperado.get("mensagens"), new tools.jackson.core.type.TypeReference<List<String>>() {
				});
		assertThat(r.mensagens()).isEqualTo(mensagens);
	}

	private static String texto(JsonNode no, String campo) {
		return no.get(campo).isNull() ? null : no.get(campo).asString();
	}

	// port: test_qa_spec05_endpoint.py::test_qa_validar_fora_do_contrato, test_qa_validar_json_invalido, test_qa_validar_pedido_id_diferente,
	// test_qa_validar_bordas_aceitas, test_qa_validar_utf8_com_bom_e_unicode, test_qa_validar_tolerancia_do_motivo,
	// test_qa_validar_tolerancia_da_mensagem_cliente, test_qa_validar_surrogate_no_motivo_e_na_mensagem_cliente_nao_quebra
	// port: test_spec05_endpoint_sombra.py::test_tolerancias_campos_a_mais_motivo_e_mensagem_cliente
	@ParameterizedTest(name = "{0}")
	@MethodSource("nomes")
	void ca12_23_validar_igual_ao_python(String nome) {
		JsonNode caso = casos().filter(c -> c.get("nome").asString().equals(nome)).findFirst().orElseThrow();
		try (var log = new LogDeTeste()) {
			Resultado r = ContratoDaResposta.validar(caso.get("corpo").asString().getBytes(StandardCharsets.UTF_8),
					caso.get("pedido_id").asString());
			conferir(r, caso.get("resultado"));
			var esperados = caso.get("logs");
			assertThat(log.linhas().stream().filter(l -> l.startsWith("WARNING")).toList()).hasSize(esperados.size());
			for (JsonNode l : esperados) {
				assertThat(log.tem("WARNING", l.asString().substring("WARNING ".length()))).as(l.asString()).isTrue();
			}
		}
	}

	static Stream<String> nomes() {
		return casos().map(c -> c.get("nome").asString());
	}

	// port: test_qa_spec05_endpoint.py::test_validar_aceita_corpo_como_dict (a decisão da IA na nuvem)
	@Test
	void ca12_23_validar_com_o_corpo_ja_como_objeto() {
		for (JsonNode caso : Oraculo12b.linhas("validar_objeto")) {
			@SuppressWarnings("unchecked")
			var corpo = (Map<String, Object>) Oraculo12b.objeto(caso.get("corpo"));
			var com = new java.util.LinkedHashMap<>(corpo);
			com.put("pedido_id", "pid-12b-0001");
			conferir(ContratoDaResposta.validar(com, "pid-12b-0001"), caso.get("resultado"));
		}
	}

	@Test
	void ca12_23_as_constantes_sao_as_do_python() {
		var c = Oraculo12b.secao("constantes");
		assertThat(ContratoDaResposta.ACOES).containsExactly("responder", "nao_responder", "transferir");
		assertThat(ContratoDaResposta.MAX_MENSAGENS).isEqualTo(c.get("MAX_MENSAGENS").asInt());
		assertThat(ContratoDaResposta.LIMITE_TEXTO).isEqualTo(c.get("LIMITE_TEXTO").asInt());
		assertThat(ContratoDaResposta.LIMITE_MOTIVO).isEqualTo(c.get("LIMITE_MOTIVO").asInt());
		assertThat(ContratoDaResposta.SEM_MOTIVO).isEqualTo(c.get("SEM_MOTIVO").asString());
		assertThat(ContratoDaResposta.PRAZO_TOTAL.toSeconds()).isEqualTo(c.get("PRAZO_TOTAL_S").asInt());
	}

	@Test
	void ca12_23_texto_gravavel_recusa_surrogate_solto() {
		assertThat(ContratoDaResposta.textoGravavel("ok 😀")).isTrue();
		assertThat(ContratoDaResposta.textoGravavel("a\ud800b")).isFalse();
		assertThat(ContratoDaResposta.motivo("a\ud800b")).isEqualTo("(sem motivo)");
		assertThat(ContratoDaResposta.motivo(null)).isEqualTo("(sem motivo)");
		assertThat(ContratoDaResposta.motivo(7)).isEqualTo("(sem motivo)");
	}

	@Test
	void ca12_23_o_resultado_de_erro_e_silenciosa_tem_os_campos_certos() {
		var r = Resultado.comErro("interno");
		assertThat(r.erro()).isEqualTo("interno");
		assertThat(r.acao()).isNull();
		assertThat(r.comHttp(503).httpStatus()).isEqualTo(503);
		assertThat(r.comDuracao(12).duracaoMs()).isEqualTo(12);
		var s = Resultado.silenciosa("sem cadastro");
		assertThat(s.silenciosa()).isTrue();
		assertThat(s.motivo()).isEqualTo("sem cadastro");
	}
}
