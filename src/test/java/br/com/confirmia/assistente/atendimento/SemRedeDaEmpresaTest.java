package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;

import br.com.confirmia.assistente.TesteDeIntegracao;

/** CA13.20: o profile test recusa ATENDIMENTO_LLM_URL e ATENDIMENTO_GATEWAY_URL fora do loopback (ambiente do processo e propriedades). */
class SemRedeDaEmpresaTest extends TesteDeIntegracao {

	@Autowired
	private Environment env;

	@Test
	void ca13_20_as_urls_da_empresa_estao_vazias_ou_no_loopback_nos_testes() {
		for (String var : new String[] { "ATENDIMENTO_LLM_URL", "ATENDIMENTO_GATEWAY_URL" }) {
			String v = System.getenv(var);
			if (v != null && !v.isBlank()) {
				assertThat(URI.create(v).getHost()).as(var).isIn("127.0.0.1", "localhost");
			}
		}
		for (String chave : new String[] { "assistente.atendimento.gateway-url", "assistente.atendimento.llm-url" }) {
			String v = env.getProperty(chave, "");
			if (!v.isBlank()) {
				assertThat(URI.create(v).getHost()).as(chave).isIn("127.0.0.1", "localhost");
			}
		}
	}
}
