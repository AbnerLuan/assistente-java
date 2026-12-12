package br.com.confirmia.assistente.atendimento.camadas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

import br.com.confirmia.assistente.base.teste.BaseDaConta;
import br.com.confirmia.assistente.painel.AnthropicFalsa;
import br.com.confirmia.assistente.painel.ClienteAnthropicModelos;

/**
 * CAX16.10 (spec X lote 4, DXL4.17): com a nuvem ativa a Models API (falsa) traz outros modelos além dos três da lista da tela; a lista não os mostra, mas publicar um deles
 * (válido para a API, com ferramenta forçada) segue aceito, e um que a API não conhece segue recusado.
 */
@TestPropertySource(properties = {"assistente.modelo-de-nicho.ativo=true", "assistente.atendimento.provedor=nuvem"})
@Timeout(300)
class ModeloForaDaListaDosAjustesQaTest extends BaseDaConta {

	private static final String AJUSTES = "/api/equipe/ia/ajustes-padrao";
	private final AnthropicFalsa falsa = AnthropicFalsa.compartilhada();

	@Autowired
	private ClienteAnthropicModelos clienteDeModelos;
	private Object urlOriginal;

	@DynamicPropertySource
	static void anthropic(DynamicPropertyRegistry registro) {
		registro.add("assistente.anthropic.url", () -> AnthropicFalsa.compartilhada().url());
		registro.add("assistente.anthropic-api-key", () -> AnthropicFalsa.CHAVE);
	}

	@BeforeEach
	void apontar() {
		ReflectionTestUtils.setField(clienteDeModelos, "cache", null);
		urlOriginal = ReflectionTestUtils.getField(clienteDeModelos, "url");
		ReflectionTestUtils.setField(clienteDeModelos, "url", falsa.url());
		falsa.modelos(new AnthropicFalsa.Modelo("claude-sonnet-5", "Claude Sonnet 5"), new AnthropicFalsa.Modelo("claude-opus-5", "Claude Opus 5"),
				new AnthropicFalsa.Modelo("claude-haiku-4-5", "Claude Haiku 4.5"), new AnthropicFalsa.Modelo("claude-sonnet-4-6", "Claude Sonnet 4.6"));
	}

	@AfterEach
	void restaurar() {
		ReflectionTestUtils.setField(clienteDeModelos, "cache", null);
		falsa.modelos();
		ReflectionTestUtils.setField(clienteDeModelos, "url", urlOriginal);
	}

	@Test
	void cax16_10_modelo_valido_fora_da_lista_nao_aparece_mas_publicar_segue_aceito() {
		var ids = new ArrayList<String>();
		corpo(obter(AJUSTES, tokenDaEquipe())).path("modelos").forEach(m -> ids.add(m.path("id").asString()));
		assertThat(ids).containsExactlyInAnyOrder("claude-sonnet-5", "claude-opus-5", "claude-haiku-4-5");

		var aceito = enviar("PUT", AJUSTES, tokenDaEquipe(), json("ajustes", Map.of("ia_modelo", "claude-sonnet-4-6"), "motivo", "modelo fora da lista"));
		assertThat(status(aceito)).as(texto(aceito)).isEqualTo(200);
		// publicado, ele passa a ser o padrão em vigor e volta à lista para o campo nunca ficar sem a opção escolhida
		var depois = new ArrayList<String>();
		corpo(obter(AJUSTES, tokenDaEquipe())).path("modelos").forEach(m -> depois.add(m.path("id").asString()));
		assertThat(depois).contains("claude-sonnet-4-6");

		var recusado = enviar("PUT", AJUSTES, tokenDaEquipe(), json("ajustes", Map.of("ia_modelo", "claude-que-a-api-nao-conhece"), "motivo", "desconhecido"));
		assertThat(status(recusado)).isEqualTo(422);
	}
}
