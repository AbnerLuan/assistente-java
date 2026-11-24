package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.atendimento.painel.infra.ConsultaDoPainel;
import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * CA14.20 no PESSOAL (garantia 8): toda rota do recorte da 14 da 404 {@code {"detail": "Not Found"}} ANTES do token e da permissao,
 * sem token, com o master e com a funcao gravada no banco (test_ca25_2_pessoal_404_nas_duas_rotas_e_fora_do_catalogo,
 * test_ca25_2_pessoal_funcao_gravada_no_banco_nao_vale). O 404 do PESSOAL nao grava auditoria (CA14.21).
 */
class PessoalSemRotasDoAtendimentoTest extends TesteBase {

	static List<String[]> rotas() {
		return List.of(new String[]{"GET", "/conversas"}, new String[]{"GET", "/conversas/1"}, new String[]{"GET", "/conversas/1/mensagens"},
				new String[]{"GET", "/conversas/1/mensagens/1/imagem"}, new String[]{"POST", "/conversas/1/estado"},
				new String[]{"POST", "/conversas/1/mensagens"}, new String[]{"GET", "/numeros/1/config"},
				new String[]{"PUT", "/numeros/1/config"}, new String[]{"GET", "/comandos"}, new String[]{"GET", "/modos"},
				new String[]{"GET", "/numeros/resumo"}, new String[]{"GET", "/numeros/1/custos"}, new String[]{"GET", "/numeros/1/grupos"},
				new String[]{"GET", "/aguardando"}, new String[]{"GET", "/numeros/1/bloqueios"},
				new String[]{"POST", "/numeros/1/bloqueios"}, new String[]{"DELETE", "/numeros/1/bloqueios/5542999990001"},
				new String[]{"DELETE", "/contatos/1/5542999990001"});
	}

	static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> argumentos() {
		return rotas().stream().map(r -> org.junit.jupiter.params.provider.Arguments.of(r[0], r[1]));
	}

	private MvcResult chamarRota(String metodo, String rota, String token) {
		var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), java.net.URI.create("/api/atendimento" + rota));
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		if (!metodo.equals("GET") && !metodo.equals("DELETE")) {
			b.contentType(MediaType.APPLICATION_JSON).content("{}".getBytes(StandardCharsets.UTF_8));
		}
		return chamar(b);
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("argumentos")
	void ca14_20_pessoal_404_not_found_sem_token_com_master_e_com_funcao_gravada(String metodo, String rota) {
		long u = criarUsuario("gravada", Map.of("atendimento_conversas", "editar", "atendimento_config", "editar",
				"atendimento_envio", "editar", "atendimento_fila", "editar", "atendimento_bloqueios", "editar", "atendimento_exclusao",
				"editar"));
		for (String token : new String[]{null, tokenDoDono(), tokenDoUsuario(u), "lixo"}) {
			var r = chamarRota(metodo, rota, token);
			assertThat(status(r)).as(String.valueOf(token)).isEqualTo(404);
			assertThat(texto(r)).isEqualTo("{\"detail\":\"Not Found\"}");
		}
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria WHERE rota LIKE '/api/atendimento%'").query(Integer.class).single())
				.as("o 404 do PESSOAL nao grava").isZero();
	}

	@org.junit.jupiter.api.Test
	void ca14_20_pessoal_nao_tem_bean_do_painel_do_atendimento() {
		for (String nome : List.of("ConversasDoAtendimentoController", "ConfigDoNumeroController", "FilaController", "BloqueiosController",
				"EnvioPeloPainel", "ImagemDaMensagem", "GravacaoDaConfig", "ResumoDosNumeros", "ConsultaDoPainel")) {
			assertThat(contexto.getBeanNamesForType(tipo(nome))).as(nome).isEmpty();
		}
	}

	@org.springframework.beans.factory.annotation.Autowired
	org.springframework.context.ApplicationContext contexto;

	private static Class<?> tipo(String simples) {
		try {
			return Class.forName("br.com.confirmia.assistente.atendimento.painel." + simples);
		}
		catch (ClassNotFoundException e) {
			try {
				// A leitura do painel mora em painel/infra desde a F1b (D6)
				return Class.forName("br.com.confirmia.assistente.atendimento.painel.infra." + simples);
			}
			catch (ClassNotFoundException semInfra) {
				throw new AssertionError("classe esperada pela spec 14 nao existe: " + simples, e);
			}
		}
	}
}
