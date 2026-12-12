package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.JsonNode;

/**
 * Spec X lote 3, CAX11.6 e CAX13.2: com as chaves globais da retomada e do próximo passo desligadas, a configuração do cliente traz {@code retomada: null} (a aba some) e os
 * indicadores trazem {@code retomadas} e {@code avaliacoes} nulos (os cartões somem). Nenhum dado real.
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.relatorios.ativo=true", "assistente.retomada.ativo=false",
		"assistente.proximo-passo.ativo=false"})
class EstadoDaIaComFuncoesDesligadasTest extends BaseDoPainelDoCliente {

	private static final long NUMERO = 201;
	private String token;

	@BeforeEach
	void cenario() {
		var funcoes = new LinkedHashMap<>(funcoesDoCliente());
		funcoes.put("cliente_config", "editar");
		funcoes.put("cliente_relatorio", "ver");
		token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoes);
		numeroDoCliente(2, NUMERO, "atend-b1", "conectado");
	}

	private JsonNode json(String url) {
		var r = obterFora(url, token);
		assertThat(status(r)).as(url + " " + texto(r)).isEqualTo(200);
		return corpo(r);
	}

	@Test
	void cax11_6_com_a_chave_da_retomada_desligada_a_configuracao_traz_retomada_nula() {
		var config = json("/api/cliente/atendimento/" + NUMERO);
		assertThat(config.has("retomada")).isTrue();
		assertThat(config.get("retomada").isNull()).isTrue();
	}

	@Test
	void cax13_2_com_as_funcoes_desligadas_os_indicadores_trazem_os_blocos_nulos() {
		var ind = json("/api/cliente/indicadores?desde=2026-10-09&ate=2026-10-15");
		assertThat(ind.get("retomadas").isNull()).isTrue();
		assertThat(ind.get("avaliacoes").isNull()).isTrue();
	}
}
