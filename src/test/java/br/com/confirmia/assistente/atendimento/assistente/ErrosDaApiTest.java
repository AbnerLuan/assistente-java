package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.NoSuchElementException;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agentes.PonteDaAssistente;

/**
 * CA17.10 (erros da API, at.py:648-655 e :716-726). Para cada caso: 200 com a resposta legível, gravada como linha assistant, e o
 * ERROR "falha na análise (tipo)" sem a pergunta e sem a mensagem da exceção. O prazo total e o da etapa estão em
 * PrazoTotalCurtoTest, PrazoDaEtapaTest e PrazoDoLacoTest (propriedades só do profile test, D3).
 */
class ErrosDaApiTest extends BaseDaAssistente {

	private static final String FALHA = "Não consegui terminar a análise: ";

	private void confere(String pergunta, String esperado, String tipoNoLog) {
		var r = perguntarOk(pergunta);
		assertThat(r.path("resposta").asString()).isEqualTo(FALHA + esperado);
		assertThat(linhas().stream().map(m -> m.get("papel"))).containsExactly("user", "assistant");
		assertThat(linhas().get(1).get("texto")).isEqualTo(r.path("resposta").asString());
		assertThat(logs.tem("ERROR", "falha na análise (" + tipoNoLog + ")")).as(logs.tudo()).isTrue();
		assertThat(logs.tudo()).doesNotContain(pergunta).doesNotContain("corpo-de-erro-da-falsa-9d2f4a");
	}

	// port: test_spec42_assistente.py::test_ca42_8_erro_da_api_vira_resposta_legivel_gravada_e_200[500]
	@Test
	void ca17_10_500_duas_vezes_vira_http_500() {
		roteiro(PonteDaAssistente.erro(500), PonteDaAssistente.erro(500));
		confere("pergunta-que-nao-vai-ao-log", "a API da Anthropic respondeu com erro (HTTP 500).", "InternalServerError");
		assertThat(chamadas()).hasSize(2);
	}

	// port: test_spec42_assistente.py::test_ca42_8_erro_da_api_vira_resposta_legivel_gravada_e_200[529]
	@Test
	void ca17_10_529_vira_http_529() {
		roteiro(PonteDaAssistente.erro(529), PonteDaAssistente.erro(529));
		confere("pergunta-que-nao-vai-ao-log", "a API da Anthropic respondeu com erro (HTTP 529).", "InternalServerError");
	}

	// port: test_spec42_assistente.py::test_ca42_8_erro_da_api_vira_resposta_legivel_gravada_e_200[401]
	@Test
	void ca17_10_401_vira_http_401_sem_retentativa() {
		roteiro(PonteDaAssistente.erro(401));
		confere("pergunta-que-nao-vai-ao-log", "a API da Anthropic respondeu com erro (HTTP 401).", "AuthenticationError");
		assertThat(chamadas()).hasSize(1);
	}

	// port: test_spec42_assistente.py::test_ca42_8_erro_da_api_vira_resposta_legivel_gravada_e_200[APIConnectionError]
	@Test
	void ca17_10_conexao_fechada_sem_resposta_vira_nao_consegui_falar() {
		roteiro(PonteDaAssistente.derrubar(), PonteDaAssistente.derrubar());
		confere("pergunta-que-nao-vai-ao-log", "não consegui falar com a API da Anthropic.", "APIConnectionError");
	}

	// port: test_spec42_assistente.py::test_ca42_8_erro_da_api_vira_resposta_legivel_gravada_e_200[ValueError] e [KeyError]
	@Test
	void ca17_10_falha_interna_injetada_vira_erro_interno_sem_a_mensagem_da_excecao() {
		laco.falharNaProximaParaTeste(new IllegalArgumentException("valor-secreto-interno"));
		var r = perguntarOk("pergunta-que-nao-vai-ao-log");
		assertThat(r.path("resposta").asString()).isEqualTo(FALHA + "ocorreu um erro interno.");
		assertThat(logs.tem("ERROR", "falha na análise (IllegalArgumentException)")).isTrue();
		assertThat(logs.tudo()).doesNotContain("valor-secreto-interno").doesNotContain("pergunta-que-nao-vai-ao-log");
		laco.falharNaProximaParaTeste(new NoSuchElementException("k"));
		assertThat(perguntarOk("outra").path("resposta").asString()).isEqualTo(FALHA + "ocorreu um erro interno.");
		assertThat(chamadas()).as("a falha interna acontece antes de qualquer pedido").isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_8_erro_depois_de_uma_ferramenta_guarda_as_fontes_ja_consultadas
	@Test
	void ca17_10_erro_depois_de_uma_ferramenta_guarda_a_fonte() {
		roteiro(PonteDaAssistente.ferramenta("estado_numeros", Map.of()), PonteDaAssistente.erroSemRetentativa(500));
		var r = perguntarOk("oi");
		assertThat(r.path("resposta").asString()).startsWith(FALHA).endsWith("\n\nFontes: estado_numeros");
		assertThat(campo(r.path("fontes"), "ferramenta")).containsExactly("estado_numeros");
	}

	// port: test_spec42_assistente.py::test_ca42_6_erro_da_api_com_segredo_na_mensagem_nao_vai_ao_log_nem_a_resposta
	@Test
	void ca17_10_corpo_de_erro_com_segredo_e_pergunta_nao_aparece_nem_no_log_nem_na_resposta() {
		String segredo = "gwsec-Zk3Vb6Nw1Hy8Jd5F";
		String corpo = "{\"type\":\"error\",\"error\":{\"type\":\"api_error\",\"message\":\"falhou com " + segredo + " e a pergunta SEGREDO-NO-PROMPT\"}}";
		roteiro(PonteDaAssistente.erroComCorpo(500, corpo), PonteDaAssistente.erroComCorpo(500, corpo));
		var r = perguntarOk("pergunta com SEGREDO-NO-PROMPT");
		assertThat(r.path("resposta").asString()).startsWith(FALHA);
		assertThat(logs.tudo()).doesNotContain("SEGREDO-NO-PROMPT").doesNotContain(segredo);
		assertThat(r.toString()).doesNotContain("SEGREDO-NO-PROMPT").doesNotContain(segredo);
		assertThat(linhas().toString()).doesNotContain(segredo);
	}
}
