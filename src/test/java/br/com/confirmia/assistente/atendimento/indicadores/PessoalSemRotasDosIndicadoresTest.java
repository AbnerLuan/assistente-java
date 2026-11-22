package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.nucleo.TesteBase;

/**
 * CA15.21 no PESSOAL (garantia 8, D9 passo 1): as 7 rotas da 15 nao existem, 404 {"detail": "Not Found"} ANTES do token e da permissao
 * (sem token, com o dono, com a funcao gravada no banco e com token ruim), sem gravar auditoria. Porte de
 * test_spec05_endpoint_sombra.py::test_rotas_novas_404_no_pessoal e test_spec14_indicadores.py::test_ca14_8_no_pessoal_as_rotas_nao_existem.
 */
class PessoalSemRotasDosIndicadoresTest extends TesteBase {

	static Stream<Arguments> rotas() {
		return Stream.of(Arguments.of("GET", "/indicadores"), Arguments.of("GET", "/indicadores?so_saude=true"),
				Arguments.of("GET", "/indicadores/sem-resposta"), Arguments.of("GET", "/indicadores.csv"), Arguments.of("GET", "/sugestoes"),
				Arguments.of("GET", "/sugestoes/resumo"), Arguments.of("POST", "/sugestoes/1/avaliacao"),
				Arguments.of("GET", "/numeros/1/custos"));
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("rotas")
	void ca15_21_pessoal_404_not_found_sem_token_com_dono_com_funcao_gravada_e_com_token_ruim(String metodo, String rota) {
		long gravada = criarUsuario("gravada-15", Map.of("atendimento_indicadores", "ver", "atendimento_sombra", "editar", "atendimento_config", "ver"));
		for (String token : new String[] { null, tokenDoDono(), tokenDoUsuario(gravada), "lixo" }) {
			var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), java.net.URI.create("/api/atendimento" + rota));
			if (token != null) {
				b.header("Authorization", "Bearer " + token);
			}
			if (metodo.equals("POST")) {
				b.contentType(MediaType.APPLICATION_JSON).content("{\"avaliacao\":\"boa\"}".getBytes(StandardCharsets.UTF_8));
			}
			var r = chamar(b);
			assertThat(status(r)).as(String.valueOf(token)).isEqualTo(404);
			assertThat(texto(r)).isEqualTo("{\"detail\":\"Not Found\"}");
		}
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria WHERE rota LIKE '/api/atendimento%'").query(Integer.class).single()).isZero();
	}

	@org.junit.jupiter.api.Test
	void ca15_21_pessoal_nao_tem_bean_das_rotas_da_15() {
		for (String nome : List.of("indicadores.IndicadoresController", "sugestoes.SugestoesController", "CustosDoNumeroController")) {
			assertThat(contexto.getBeanNamesForType(tipo(nome))).as(nome).isEmpty();
		}
	}

	@org.springframework.beans.factory.annotation.Autowired
	org.springframework.context.ApplicationContext contexto;

	private static Class<?> tipo(String simples) {
		try {
			return Class.forName("br.com.confirmia.assistente.atendimento." + simples);
		}
		catch (ClassNotFoundException e) {
			throw new AssertionError("a classe " + simples + " tem de existir no pacote atendimento (spec 15)", e);
		}
	}
}
