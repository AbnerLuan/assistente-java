package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.seguranca.Permissoes;
import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * CA17.1 no PESSOAL (garantia 8), portes de test_ca42_1_pessoal_nao_tem_rota_nem_funcao e
 * test_ca42_1_funcao_do_atendimento_gravada_no_pessoal_nao_vale: as quatro rotas dão 404 {"detail": "Not Found"} com e sem token,
 * inclusive para o master e para quem tem a função gravada no banco (o 404 vem ANTES do token e da permissão); a função não está
 * no catálogo do perfil; nenhum bean da assistente existe (todo bean com @NoPerfilAtendimento). Sem pedido à Anthropic falsa.
 */
class PessoalSemRotasDaAssistenteTest extends TesteBase {

	@Autowired
	private ApplicationContext contexto;
	@Autowired
	private Permissoes permissoes;

	static List<String[]> rotas() {
		return List.of(new String[]{"GET", "/assistente"}, new String[]{"GET", "/assistente/fios"},
				new String[]{"GET", "/assistente/fios/x"}, new String[]{"POST", "/assistente/perguntar"});
	}

	@ParameterizedTest(name = "{0} {1}")
	@MethodSource("rotas")
	void ca17_1_pessoal_404_not_found_sem_token_com_master_e_com_funcao_gravada(String metodo, String rota) {
		long u = criarUsuario("intruso", Map.of("atendimento_assistente", "ver"));
		for (String token : new String[]{null, tokenDoDono(), tokenDoUsuario(u), "lixo"}) {
			var b = MockMvcRequestBuilders.request(HttpMethod.valueOf(metodo), java.net.URI.create("/api/atendimento" + rota));
			if (token != null) {
				b.header("Authorization", "Bearer " + token);
			}
			if (metodo.equals("POST")) {
				b.contentType(MediaType.APPLICATION_JSON).content("{\"pergunta\":\"oi\"}".getBytes(StandardCharsets.UTF_8));
			}
			var r = chamar(b);
			assertThat(status(r)).as(metodo + " " + rota + " " + token).isEqualTo(404);
			assertThat(texto(r)).isEqualTo("{\"detail\":\"Not Found\"}");
		}
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria WHERE rota LIKE '/api/atendimento%'").query(Integer.class).single())
				.as("o 404 do PESSOAL não grava").isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM assistente_tecnica_mensagem").query(Integer.class).single()).isZero();
	}

	@Test
	void ca17_1_a_funcao_nao_esta_no_catalogo_do_pessoal_e_gravada_no_banco_nao_entra_no_efetivas() {
		assertThat(CatalogoDePermissoes.funcoesDoPerfil("PESSOAL")).doesNotContain("atendimento_assistente");
		assertThat(CatalogoDePermissoes.catalogoDoPerfil("PESSOAL")).noneMatch(f -> "atendimento_assistente".equals(f.get("funcao")));
		assertThat(CatalogoDePermissoes.FUNCOES.get("atendimento_assistente").perfis()).containsExactly("ATENDIMENTO");
		long u = criarUsuario("intruso", Map.of("atendimento_assistente", "ver"));
		assertThat(permissoes.efetivas(u)).doesNotContainKey("atendimento_assistente");
	}

	@Test
	void ca17_1_pessoal_nao_tem_bean_da_assistente() {
		for (String nome : List.of("AssistenteController", "AssistenteTecnica", "LacoDaAssistente", "FerramentasDaAssistente",
				"MascaraDaAssistente", "PromptDaAssistente", "HistoricoDaAssistente", "ConfigDaAssistenteDoAmbiente")) {
			assertThat(contexto.getBeanNamesForType(tipo(nome))).as(nome).isEmpty();
		}
	}

	private static Class<?> tipo(String simples) {
		try {
			return Class.forName("br.com.confirmia.assistente.atendimento.assistente." + simples);
		}
		catch (ClassNotFoundException e) {
			throw new AssertionError("classe esperada pela spec 17 não existe: " + simples, e);
		}
	}
}
