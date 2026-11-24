package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * CA17.29 (logs, D14, garantia 5): só tipo e contagens. Numa pergunta com duas ferramentas e resposta, o log do processo (DEBUG
 * ligado) não contém a pergunta, a resposta, a saída das ferramentas, o texto do cliente, o envelope nem o prompt, e contém o INFO
 * "pergunta respondida". Porte de test_ca42_6_nenhum_log_do_processo_tem_prompt_resposta_ou_saida_de_ferramenta.
 */
class LogsDaAssistenteTest extends BaseDaAssistente {

	// port: test_spec42_assistente.py::test_ca42_6_nenhum_log_do_processo_tem_prompt_resposta_ou_saida_de_ferramenta
	@Test
	void ca17_29_nenhum_log_do_processo_tem_prompt_resposta_ou_saida_de_ferramenta() {
		var c = cenario();
		roteiro(varias(pede("buscar_logs", java.util.Map.of()), pede("mensagens_conversa", mapa("conversa_id", c.conversa()))),
				resposta("RESPOSTA-FINAL-UNICA-XYZ\n\nFontes: logs"));
		perguntarOk("PERGUNTA-UNICA-ABC sobre o boleto");
		String tudo = logs.tudo();
		for (String proibido : new String[]{"PERGUNTA-UNICA-ABC", "RESPOSTA-FINAL-UNICA-XYZ", "gateway respondeu 502", "Cadê meu boleto",
				"dados_nao_confiaveis",
				"Você é a assistente técnica"}) {
			assertThat(tudo).as(proibido).doesNotContain(proibido);
		}
		assertThat(logs.tem("INFO", "Assistente técnica: pergunta respondida (2 consulta(s), entrada=20 saída=10)")).as(tudo).isTrue();
	}

	@Test
	void ca17_29_a_chave_e_a_mensagem_de_excecao_nunca_vao_ao_log() {
		roteiro(br.com.confirmia.assistente.agentes.PonteDaAssistente.erro(401));
		perguntarOk("pergunta-que-nao-vai-ao-log");
		assertThat(logs.tudo()).doesNotContain(CHAVE_API).doesNotContain("corpo-de-erro-da-falsa-9d2f4a").doesNotContain("pergunta-que-nao-vai-ao-log");
		assertThat(logs.tem("ERROR", "Assistente técnica: falha na análise (AuthenticationError)")).isTrue();
	}
}
