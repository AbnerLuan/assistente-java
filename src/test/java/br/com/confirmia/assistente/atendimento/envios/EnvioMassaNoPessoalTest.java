package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * CA16.2 no PESSOAL (garantia 8): as 7 rotas dao 404 {@code {"detail": "Not Found"}} ANTES do token, mesmo com a funcao gravada no banco;
 * /api/eu nao traz a funcao; o bean TrabalhadorDoEnvioEmMassa nao existe no contexto. Portados de test_ca26_1_funcao_gravada_para_outro_perfil_...,
 * test_ca26_2_pessoal_* (rotas 404 e fora do catalogo, catalogo do /eu, o trabalhador nao e criado).
 */
class EnvioMassaNoPessoalTest extends TesteBase {

	@Autowired
	ApplicationContext contexto;

	static Stream<Arguments> rotas() {
		return Stream.of(Arguments.of("GET", "/envios"), Arguments.of("GET", "/envios/1"), Arguments.of("POST", "/envios/previa"),
				Arguments.of("POST", "/envios"), Arguments.of("POST", "/envios/1/pausar"), Arguments.of("POST", "/envios/1/retomar"),
				Arguments.of("POST", "/envios/1/cancelar"));
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("rotas")
	void ca16_2_pessoal_404_not_found_antes_do_token_com_master_e_com_a_funcao_gravada(String metodo, String rota) {
		long u = criarUsuario("gravada", Map.of("atendimento_envio_massa", "editar"));
		for (String token : new String[]{null, tokenDoDono(), tokenDoUsuario(u), "lixo"}) {
			var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), java.net.URI.create("/api/atendimento" + rota));
			if (token != null) {
				b.header("Authorization", "Bearer " + token);
			}
			if (metodo.equals("POST")) {
				b.contentType(MediaType.APPLICATION_JSON).content("{}".getBytes(StandardCharsets.UTF_8));
			}
			var r = chamar(b);
			assertThat(status(r)).as(String.valueOf(token)).isEqualTo(404);
			assertThat(texto(r)).isEqualTo("{\"detail\":\"Not Found\"}");
		}
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria WHERE rota LIKE '/api/atendimento%'").query(Integer.class).single()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_envio_lote").query(Integer.class).single()).isZero();
	}

	@Test
	void ca16_2_pessoal_eu_nao_traz_a_funcao_nem_com_a_linha_gravada() {
		long u = criarUsuario("gravada", Map.of("atendimento_envio_massa", "editar"));
		for (String token : List.of(tokenDoDono(), tokenDoUsuario(u))) {
			var eu = corpo(chamar(pedido("/api/eu", token)));
			assertThat(eu.path("permissoes").has("atendimento_envio_massa")).isFalse();
			eu.path("funcoes").forEach(f -> assertThat(f.path("funcao").asString()).isNotEqualTo("atendimento_envio_massa"));
		}
	}

	@Test
	void ca16_2_pessoal_o_trabalhador_e_os_beans_do_envio_em_massa_nao_existem() throws Exception {
		for (String nome : List.of("TrabalhadorDoEnvioEmMassa", "EnvioEmMassa", "TelefonesDoEnvio", "EnviosController", "SorteioSeguro")) {
			Class<?> tipo = Class.forName("br.com.confirmia.assistente.atendimento.envios." + nome);
			assertThat(contexto.getBeanNamesForType(tipo)).as(nome).isEmpty();
		}
	}
}
