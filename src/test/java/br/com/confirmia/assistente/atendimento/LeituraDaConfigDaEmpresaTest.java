package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.atendimento.EscolhaDoProvedor.ErroConfiguracao;
import tools.jackson.databind.JsonNode;

/**
 * CA13.1 e CA13.2 em unidade: {@code ler_url} (endpoint.py:48-91), o {@code ler_config} do gateway (gateway.py:135-196) e a ordem da D3,
 * contra o que o Python devolve (oraculo-13a.json: 49 URLs e 37 configurações inválidas). A mensagem nunca leva o valor lido.
 */
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class LeituraDaConfigDaEmpresaTest {

	private static final String MARCA = Oraculo13a.MARCA;
	private static final String MSG_URL = "ATENDIMENTO_LLM_URL precisa começar com https:// ou http:// e ter o endereço do endpoint da empresa "
			+ "(ou ficar vazia, com o endpoint desligado)";

	static Stream<Arguments> urls() {
		return Oraculo13a.linhas("ler_url").stream().map(l -> Arguments.of(Oraculo13a.texto(l.get(0)), l.get(1)));
	}

	// port: test_spec17_integracao.py::test_ler_url_*, test_ca17_*ler_url (a base sem a barra final, a recusa do host, do @, da porta, do ? e do #)
	@ParameterizedTest(name = "ca13_1_ler_url #{index}")
	@MethodSource("urls")
	void ca13_1_ler_url_igual_ao_python_para_cada_entrada(String entrada, JsonNode esperado) {
		if (esperado.has("ok")) {
			assertThat(LeituraDaConfigDaEmpresa.lerUrl(entrada)).isEqualTo(esperado.get("ok").asString());
		}
		else {
			assertThatThrownBy(() -> LeituraDaConfigDaEmpresa.lerUrl(entrada)).isInstanceOf(ErroConfiguracao.class)
					.hasMessage(esperado.get("erro").asString());
		}
	}

	@ParameterizedTest(name = "ca13_1_sem_o_valor #{index}")
	@MethodSource("urls")
	void ca13_1_a_mensagem_nunca_leva_o_valor_lido_nem_a_credencial(String entrada, JsonNode esperado) {
		if (esperado.has("erro") && entrada != null) {
			assertThatThrownBy(() -> LeituraDaConfigDaEmpresa.lerUrl(entrada)).satisfies(e -> {
				assertThat(e.getMessage()).doesNotContain(MARCA);
				for (String pedaco : entrada.strip().split("[/@:?#]+")) {
					if (pedaco.length() >= 6) {
						assertThat(e.getMessage()).as("pedaço da URL na mensagem").doesNotContain(pedaco);
					}
				}
			});
		}
	}

	@Test
	void ca13_1_vazia_ou_so_espaco_nao_configura_e_o_host_e_um_traco() {
		assertThat(LeituraDaConfigDaEmpresa.lerUrl("   ")).isEmpty();
		assertThat(LeituraDaConfigDaEmpresa.lerUrl(null)).isEmpty();
		assertThat(LeituraDaConfigDaEmpresa.host("")).isEqualTo("-");
	}

	@Test
	void ca13_1_barra_final_tirada_e_credencial_codificada_aceita() {
		assertThat(LeituraDaConfigDaEmpresa.lerUrl("https://ia.empresa.invalid/base///")).isEqualTo("https://ia.empresa.invalid/base");
		for (String cod : List.of("%40", "%2F", "%3F", "%23")) {
			assertThat(LeituraDaConfigDaEmpresa.lerUrl("https://u" + cod + ":p" + cod + "@ia.invalid/b"))
					.isEqualTo("https://u" + cod + ":p" + cod + "@ia.invalid/b");
		}
	}

	@Test
	void ca13_1_mensagem_de_url_sem_esquema_e_a_do_python() {
		assertThatThrownBy(() -> LeituraDaConfigDaEmpresa.lerUrl("ftp://x.invalid")).hasMessage(MSG_URL);
	}

	// --- ler_config ---

	@SuppressWarnings("unchecked")
	private static Map<String, String> ambiente(JsonNode no) {
		var m = new LinkedHashMap<String, String>();
		no.properties().forEach(e -> m.put(e.getKey(), e.getValue().asString()));
		return m;
	}

	static Stream<Arguments> invalidas() {
		var l = new java.util.ArrayList<Arguments>();
		Oraculo13a.secao("ler_config_invalidas").properties().forEach(e -> l.add(Arguments.of(e.getKey(), e.getValue())));
		return l.stream();
	}

	// port: test_spec28_gateway.py::test_ca28_2_configuracao_incoerente_derruba_sem_valor_na_mensagem
	@ParameterizedTest(name = "ca13_2_{0}")
	@MethodSource("invalidas")
	void ca13_2_configuracao_incoerente_derruba_com_o_texto_do_python_sem_o_valor(String nome, JsonNode caso) {
		var amb = ambiente(caso.get("ambiente"));
		assertThatThrownBy(() -> LeituraDaConfigDaEmpresa.ler(amb)).isInstanceOf(ErroConfiguracao.class)
				.hasMessage(caso.get("erro").asString()).satisfies(e -> {
					assertThat(e.getMessage()).contains("ATENDIMENTO_").doesNotContain(MARCA).doesNotContain("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=");
				});
	}

	static Stream<Arguments> validas() {
		var l = new java.util.ArrayList<Arguments>();
		Oraculo13a.secao("ler_config_validas").properties().forEach(e -> l.add(Arguments.of(e.getKey(), e.getValue())));
		return l.stream();
	}

	// port: test_spec28_gateway.py::test_ca28_2_configuracoes_validas
	@ParameterizedTest(name = "ca13_2_valida_{0}")
	@MethodSource("validas")
	void ca13_2_configuracoes_validas_igual_ao_python(String nome, JsonNode caso) {
		var cfg = LeituraDaConfigDaEmpresa.ler(ambiente(caso.get("ambiente")));
		var ok = caso.get("ok");
		assertThat(cfg.modo()).isEqualTo(ok.get("modo").asString());
		assertThat(cfg.gatewayUrl()).isEqualTo(ok.get("url").asString());
		assertThat(cfg.clientId()).isEqualTo(ok.get("client_id").asString());
		assertThat(cfg.clientSecret()).isEqualTo(ok.get("client_secret").asString());
		assertThat(java.util.HexFormat.of().formatHex(cfg.chave())).isEqualTo(ok.get("chave_hex").asString());
		assertThat(cfg.retornoToken()).isEqualTo(ok.get("retorno_token").asString());
		assertThat(cfg.urlPublica()).isEqualTo(ok.get("url_publica").asString());
	}

	@Test
	void ca13_2_o_sincrono_continua_com_a_url_do_v1_e_o_gateway_o_recusa() {
		var cfg = LeituraDaConfigDaEmpresa.ler(Map.of("ATENDIMENTO_LLM_URL", " https://ia.invalid/b/ "));
		assertThat(cfg.modo()).isEqualTo("sincrono");
		assertThat(cfg.urlLlm()).isEqualTo("https://ia.invalid/b");
		assertThat(cfg.gateway()).isFalse();
	}

	// port: test_spec28_gateway.py::test_ca28_23_concorrencia_pela_faixa_do_modo (a leitura passa a ser chamada daqui, D3)
	@Test
	void ca13_2_a_concorrencia_vem_da_faixa_do_modo() {
		assertThat(LeituraDaConfigDaEmpresa.ler(Map.of()).concorrencia()).isEqualTo(10);
		assertThat(LeituraDaConfigDaEmpresa.ler(Map.of("ATENDIMENTO_LLM_CONCORRENCIA", "50")).concorrencia()).isEqualTo(50);
		var gw = new LinkedHashMap<String, String>();
		Oraculo13a.secao("ler_config_validas").get("barras").get("ambiente").properties().forEach(e -> gw.put(e.getKey(), e.getValue().asString()));
		assertThat(LeituraDaConfigDaEmpresa.ler(gw).concorrencia()).isEqualTo(100);
		gw.put("ATENDIMENTO_LLM_CONCORRENCIA", "500");
		assertThat(LeituraDaConfigDaEmpresa.ler(gw).concorrencia()).isEqualTo(500);
		gw.put("ATENDIMENTO_LLM_CONCORRENCIA", "501");
		assertThatThrownBy(() -> LeituraDaConfigDaEmpresa.ler(gw))
				.hasMessage("ATENDIMENTO_LLM_CONCORRENCIA precisa ser um número de 1 a 500 com ATENDIMENTO_LLM_MODO=gateway");
		assertThatThrownBy(() -> LeituraDaConfigDaEmpresa.ler(Map.of("ATENDIMENTO_LLM_CONCORRENCIA", "51")))
				.hasMessage("ATENDIMENTO_LLM_CONCORRENCIA precisa ser um número de 1 a 50");
	}

	@Test
	void ca13_2_com_dois_erros_sai_o_primeiro_na_ordem_da_d3() {
		var amb = new LinkedHashMap<String, String>();
		amb.put("ATENDIMENTO_LLM_MODO", "xyz");
		amb.put("ATENDIMENTO_LLM_CONCORRENCIA", "999");
		amb.put("ATENDIMENTO_LLM_URL", "ftp://x");
		assertThatThrownBy(() -> LeituraDaConfigDaEmpresa.ler(amb)).hasMessage(MSG_URL);
		amb.remove("ATENDIMENTO_LLM_URL");
		assertThatThrownBy(() -> LeituraDaConfigDaEmpresa.ler(amb)).hasMessage("ATENDIMENTO_LLM_CONCORRENCIA precisa ser um número de 1 a 50");
		amb.remove("ATENDIMENTO_LLM_CONCORRENCIA");
		assertThatThrownBy(() -> LeituraDaConfigDaEmpresa.ler(amb))
				.hasMessage("ATENDIMENTO_LLM_MODO precisa ser sincrono ou gateway (ou ficar vazia, que é sincrono)");
	}

	@Test
	void ca13_2_o_cabecalho_de_autenticacao_tem_padrao_e_tira_espacos() {
		var cfg = LeituraDaConfigDaEmpresa.ler(Map.of("ATENDIMENTO_LLM_AUTH_VALOR", "  tok-1234  "));
		assertThat(cfg.authCabecalho()).isEqualTo("Authorization");
		assertThat(cfg.authValor()).isEqualTo("tok-1234");
		var outro = LeituraDaConfigDaEmpresa.ler(Map.of("ATENDIMENTO_LLM_AUTH_CABECALHO", " X-Api-Key ", "ATENDIMENTO_LLM_AUTH_VALOR", "   "));
		assertThat(outro.authCabecalho()).isEqualTo("X-Api-Key");
		assertThat(outro.authValor()).isEmpty();
	}

	@Test
	void ca13_21_o_to_string_da_config_nao_tem_segredo() {
		var amb = new LinkedHashMap<String, String>();
		Oraculo13a.secao("ler_config_validas").get("barras").get("ambiente").properties().forEach(e -> amb.put(e.getKey(), e.getValue().asString()));
		amb.put("ATENDIMENTO_LLM_AUTH_VALOR", "");
		var cfg = LeituraDaConfigDaEmpresa.ler(amb);
		String s = cfg.toString();
		assertThat(s).doesNotContain(amb.get("ATENDIMENTO_GATEWAY_CLIENT_SECRET")).doesNotContain(amb.get("ATENDIMENTO_GATEWAY_CLIENT_ID"))
				.doesNotContain(amb.get("ATENDIMENTO_GATEWAY_CHAVE")).doesNotContain(amb.get("ATENDIMENTO_GATEWAY_RETORNO_TOKEN"));
		var sinc = LeituraDaConfigDaEmpresa
				.ler(Map.of("ATENDIMENTO_LLM_URL", "https://usuario:senhaSECRETA@ia.invalid/b", "ATENDIMENTO_LLM_AUTH_VALOR", "tok-SECRETO-9"));
		assertThat(sinc.toString()).doesNotContain("senhaSECRETA").doesNotContain("tok-SECRETO-9").doesNotContain("usuario");
	}

	// port: test_qa_spec28_ataques.py::test_ca28_2_* (o PESSOAL nunca lê as variáveis: ver CA13.23 em SubidaDaEmpresaTest)
	@Test
	void ca13_2_o_ambiente_do_processo_so_com_nomes_desconhecidos_do_prefixo_tambem_conta_no_sincrono() {
		assertThatThrownBy(() -> LeituraDaConfigDaEmpresa.ler(Map.of("ATENDIMENTO_GATEWAY_NOME_QUALQUER", MARCA)))
				.hasMessage("ATENDIMENTO_GATEWAY_NOME_QUALQUER só vale(m) com ATENDIMENTO_LLM_MODO=gateway: apague ou ligue o modo gateway");
		assertThat(LeituraDaConfigDaEmpresa.ler(Map.of("ATENDIMENTO_GATEWAY_NOME_QUALQUER", "   ")).modo()).isEqualTo("sincrono");
	}
}
