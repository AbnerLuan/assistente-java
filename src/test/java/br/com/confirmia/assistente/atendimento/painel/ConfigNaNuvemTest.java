package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.painel.AnthropicFalsa;

/**
 * CA14.11 e CA14.24 com o provedor NUVEM ({@code assistente.atendimento.provedor=nuvem}, chave sintetica da falsa): o
 * {@code ia_modelo} confere a lista pelo {@code ClienteAnthropicModelos} da 05 ({@code GET /v1/models}, reserva em falha). Nenhum
 * {@code POST /v1/messages}. Portado de test_spec12_nuvem.py (campos ia_*).
 */
@TestPropertySource(properties = { "assistente.atendimento.provedor=nuvem" })
class ConfigNaNuvemTest extends BaseDoPainelDoAtendimento {

	@Override
	protected boolean anthropicPermitida() {
		return true; // o GET /v1/models e esperado; o POST /v1/messages nao (conferido abaixo)
	}

	private final AnthropicFalsa modelos = AnthropicFalsa.compartilhada();

	@Test
	void ca14_11_modelo_vem_da_lista_da_anthropic_e_fora_dela_da_422() {
		modelos.modelos(new AnthropicFalsa.Modelo("claude-novo-9", "Novo 9"));
		assertThat(put("/numeros/" + numA + "/config", "{\"ia_modelo\":\"claude-novo-9\"}").status()).isEqualTo(200);
		var r = put("/numeros/" + numA + "/config", "{\"ia_modelo\":\"claude-velho\"}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("modelo de IA desconhecido: escolha um da lista");
		assertThat(modelos.pedidos()).allMatch(p -> p.metodo().equals("GET") && p.caminho().startsWith("/v1/models"));
		assertThat(modelos.estranhas()).as("zero POST /v1/messages").isEmpty();
	}

	@Test
	void ca14_11_anthropic_em_falha_cai_na_lista_de_reserva() {
		modelos.falhar("500");
		assertThat(put("/numeros/" + numA + "/config", "{\"ia_modelo\":\"claude-sonnet-5\"}").status()).isEqualTo(200);
		assertThat(modelos.estranhas()).isEmpty();
	}

	@Test
	void ca14_11_modo_real_na_nuvem_sem_chave_da_422_ia_na_nuvem_nao_configurada() {
		empresa.configurado = false; // sem chave da Anthropic no servidor
		var r = put("/numeros/" + numA + "/config", "{\"modo\":\"sombra\"}");
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.detail()).isEqualTo("IA na nuvem não configurada no servidor");
	}

	@Test
	void ca14_9_get_na_nuvem_diz_provedor_nuvem() {
		assertThat(get("/numeros/" + numA + "/config").json().get("provedor").asString()).isEqualTo("nuvem");
	}

	@Test
	void ca14_24_a_chave_da_anthropic_so_aparece_no_x_api_key_do_get_de_modelos() {
		put("/numeros/" + numA + "/config", "{\"ia_modelo\":\"claude-sonnet-5\"}");
		for (var p : modelos.pedidos()) {
			assertThat(p.caminho()).startsWith("/v1/models");
		}
		assertThat(log.tudo()).doesNotContain(AnthropicFalsa.CHAVE);
	}
}
