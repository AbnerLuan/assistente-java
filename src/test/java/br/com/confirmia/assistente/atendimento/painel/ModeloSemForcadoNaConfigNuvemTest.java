package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import br.com.confirmia.assistente.painel.AnthropicFalsa;
import br.com.confirmia.assistente.painel.ClienteAnthropicModelos;

/** CAF3.1 com a nuvem ativa: a lista vem da Models API (falsa) e mesmo assim os modelos sem ferramenta forçada dão 422. */
@TestPropertySource(properties = {"assistente.atendimento.provedor=nuvem"})
class ModeloSemForcadoNaConfigNuvemTest extends BaseDoPainelDoAtendimento {

	@Override
	protected boolean anthropicPermitida() {
		return true;
	}

	private final AnthropicFalsa falsa = AnthropicFalsa.compartilhada();

	@Autowired
	ClienteAnthropicModelos clienteDeModelos;

	private Object urlOriginal;

	@BeforeEach
	void apontar() {
		ReflectionTestUtils.setField(clienteDeModelos, "cache", null);
		urlOriginal = ReflectionTestUtils.getField(clienteDeModelos, "url");
		ReflectionTestUtils.setField(clienteDeModelos, "url", falsa.url());
	}

	@AfterEach
	void restaurar() {
		ReflectionTestUtils.setField(clienteDeModelos, "cache", null);
		falsa.modelos();
		ReflectionTestUtils.setField(clienteDeModelos, "url", urlOriginal);
	}

	@Test
	void caf3_1_modelo_da_api_sem_forcado_da_422_e_o_aceito_grava() {
		falsa.modelos(new AnthropicFalsa.Modelo("claude-opus-5-5-20260101", "Opus 5.5"), new AnthropicFalsa.Modelo("claude-mythos-5-2", "Mythos"),
				new AnthropicFalsa.Modelo("claude-opus-5", "Opus 5"));
		for (String id : new String[]{"claude-opus-5-5-20260101", "claude-mythos-5-2"}) {
			var r = put("/numeros/" + numA + "/config", "{\"ia_modelo\":\"" + id + "\"}");
			assertThat(r.status()).as(id).isEqualTo(422);
			assertThat(r.detail()).isEqualTo("modelo de IA desconhecido: escolha um da lista");
		}
		assertThat(put("/numeros/" + numA + "/config", "{\"ia_modelo\":\"claude-opus-5\"}").status()).isEqualTo(200);
		assertThat(falsa.estranhas()).isEmpty();
	}
}
