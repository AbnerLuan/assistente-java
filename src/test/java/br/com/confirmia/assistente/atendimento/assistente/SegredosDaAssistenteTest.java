package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.atendimento.AmbienteDeTeste;
import br.com.confirmia.assistente.atendimento.BaseDoGateway;
import br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros;
import tools.jackson.databind.JsonNode;

/**
 * CA17.23 (garantia 5, D7): segredos nunca chegam ao modelo, ao banco, à resposta nem ao log. O cenário {@code plantar} do Python
 * (test_spec42_assistente.py:706-735): WEBHOOK_SECRET, o token do webhook de atend-a, os quatro segredos do gateway,
 * ATENDIMENTO_LLM_AUTH_VALOR, a chave da Anthropic e um Bearer livre, plantados no log, no pedido, na mensagem do cliente e na
 * config. O ambiente do processo é o AmbienteDeTeste (teste.ambiente.*), com valores sintéticos. A ordem da máscara (D7): tokens de
 * webhook de todos os números lidos agora, MascaraDoRegistro, ClienteDoGateway.semSegredo, ClienteDoEndpoint.semSegredo.
 */
class SegredosDaAssistenteTest extends BaseDaAssistente {

	static final String SEG_WEBHOOK = "segredo-webhook-sintetico-dos-testes-0123456789";
	static final String SEG_GW_CLIENT = "gwcid-Q8x2Lm9Zp4Rt7";
	static final String SEG_GW_SECRET = "gwsec-Zk3Vb6Nw1Hy8Jd5F";
	static final String SEG_GW_CHAVE = "bM1mSONQwVwipUcjEXnazMsMU1GOq5i8rVnt0JHERyQ=";
	static final String SEG_GW_RETORNO = "Rtk-Hx5Gm2Zq9Wd4Lb7Nv1ScPf3Yj8Ae6Ku";
	static final String SEG_LLM = "Xv4Qm8Lt2Zk6Wd9Rb3Hn7Pc1";
	static final String BEARER_LIVRE = "Jh6Fs1Nw8Kx3Gd5Tq9Vb2Mz4";

	@DynamicPropertySource
	static void segredosDoAmbiente(DynamicPropertyRegistry r) {
		// O gateway só aceita as quatro variáveis no modo gateway (como o Python): o modo vem do BaseDoGateway, com os segredos desta classe
		BaseDoGateway.gateway(r, "ATENDIMENTO_GATEWAY_CLIENT_ID=" + SEG_GW_CLIENT, "ATENDIMENTO_GATEWAY_CLIENT_SECRET=" + SEG_GW_SECRET,
				"ATENDIMENTO_GATEWAY_CHAVE=" + SEG_GW_CHAVE, "ATENDIMENTO_GATEWAY_RETORNO_TOKEN=" + SEG_GW_RETORNO);
		var p = "teste.ambiente.";
		r.add(p + "WEBHOOK_SECRET", () -> SEG_WEBHOOK);
		r.add(p + "ANTHROPIC_API_KEY", () -> CHAVE_API);
	}

	@Autowired
	private WebhookDosNumeros webhooks;
	@Autowired
	private ConfigurableEnvironment ambienteDoSpring;

	/**
	 * O ATENDIMENTO_LLM_AUTH_VALOR entra no "processo" depois da subida: com ele na subida o modo gateway recusa subir (o Python também: o
	 * gateway não usa o .env do endpoint). A máscara lê o ambiente a cada chamada, como o Python lê o os.environ.
	 */
	@BeforeEach
	void plantarOAuthDoEndpoint() {
		ambienteDoSpring.getPropertySources().addFirst(new MapPropertySource("llm-auth-17", Map.of(AmbienteDeTeste.PREFIXO + "ATENDIMENTO_LLM_AUTH_VALOR", SEG_LLM)));
	}

	@AfterEach
	void tirarOAuthDoEndpoint() {
		ambienteDoSpring.getPropertySources().remove("llm-auth-17");
	}

	private List<String> segredos() {
		return List.of(SEG_WEBHOOK, webhooks.token("atend-a"), SEG_GW_CLIENT, SEG_GW_SECRET, SEG_GW_CHAVE, SEG_GW_RETORNO, SEG_LLM, CHAVE_API,
				BEARER_LIVRE);
	}

	private static List<String> varre(String texto, List<String> segredos) {
		var achados = new ArrayList<String>();
		for (String s : segredos) {
			if (texto.contains(s)) {
				achados.add(s);
			}
		}
		return achados;
	}

	private record Plantado(long conversa, String junto) {
	}

	private Plantado plantar() {
		var s = segredos();
		String junto = String.join(" | ", s.subList(0, s.size() - 1)) + " | Authorization: Bearer " + BEARER_LIVRE;
		long c = semearConversa(numA, CLI, "Cliente", "ia");
		long m = mensagem(c, "user", "meu código é " + s.get(1) + " e " + s.get(6), agoraMenos(30, false), null);
		logServidor(20, "ERROR", "assistente.gateway", "falha: " + junto, "Traceback ... " + junto);
		pedido(c, 10, 1, "ultima_msg_cliente_id", m, "erro", "HTTP 401 com " + junto, "motivo", junto);
		jdbc.sql("INSERT OR IGNORE INTO atendimento_config (numero_id, atualizado_em) VALUES (?, '2026-10-01T00:00:00')").param(numA).update();
		jdbc.sql("UPDATE atendimento_config SET mensagem_transferencia = ? WHERE numero_id = ?").params(junto, numA).update();
		return new Plantado(c, junto);
	}

	// port: test_spec42_assistente.py::test_ca42_6_segredos_nao_chegam_ao_modelo_ao_banco_nem_a_resposta
	@Test
	void ca17_23_segredos_nao_chegam_ao_modelo_ao_banco_nem_a_resposta_nem_ao_log() {
		var s = segredos();
		var p = plantar();
		roteiro(varias(pede("buscar_logs", mapa("nivel", "ERROR")), pede("pedidos_recentes", Map.of()), pede("config_numero", mapa("numero_id", numA)),
				pede("mensagens_conversa", mapa("conversa_id", p.conversa())), pede("situacao_integracao", Map.of()), pede("estado_numeros", Map.of())),
				resposta("O que vi: " + p.junto() + "\n\nFontes: logs"));
		var r = perguntarOk("o que houve? minha chave e " + CHAVE_API + " e " + SEG_WEBHOOK);
		String enviado = String.join("\n", br.com.confirmia.assistente.agentes.PonteDaAssistente.corpos());
		assertThat(varre(enviado, s)).as("corpo dos pedidos à Anthropic").isEmpty();
		assertThat(saida(chamada(1), 0).toString()).contains("***");
		assertThat(varre(r.toString(), s)).as("resposta").isEmpty();
		assertThat(varre(linhas().toString(), s)).as("banco").isEmpty();
		var fio = ok(get(R_FIOS + "/" + r.path("fio_id").asString()));
		assertThat(varre(fio.toString(), s)).as("GET do fio").isEmpty();
		assertThat(varre(logs.tudo(), s)).as("log do processo").isEmpty();
		// o x-api-key do cabeçalho é a única presença permitida da chave da Anthropic
		assertThat(br.com.confirmia.assistente.agentes.PonteDaAssistente.cabecalhos().get(0).get("x-api-key")).isEqualTo(CHAVE_API);
	}

	// port: test_spec42_assistente.py::test_ca42_6_segredo_em_cada_ferramenta_isolada
	@Test
	void ca17_23_segredo_em_cada_ferramenta_isolada() {
		var s = segredos();
		var p = plantar();
		for (var par : List.<Object[]>of(new Object[] { "buscar_logs", Map.of() }, new Object[] { "pedidos_recentes", Map.of() },
				new Object[] { "config_numero", mapa("numero_id", numA) }, new Object[] { "mensagens_conversa", mapa("conversa_id", p.conversa()) },
				new Object[] { "situacao_integracao", Map.of() }, new Object[] { "estado_numeros", Map.of() })) {
			var r = ferramentas.executar((String) par[0], par[1]);
			assertThat(varre(r.texto(), s)).as((String) par[0]).isEmpty();
		}
	}

	// port: test_spec42_assistente.py::test_ca42_6_argumentos_da_ferramenta_com_segredo_saem_mascarados_das_fontes
	@Test
	void ca17_23_argumentos_da_ferramenta_com_segredo_saem_mascarados_das_fontes_valores_e_chaves() {
		var s = segredos();
		roteiro(varias(pede("buscar_logs", mapa("busca", SEG_GW_SECRET, "origem", SEG_LLM)), pede("estado_numeros", mapa(SEG_GW_RETORNO, 1))));
		var r = perguntarOk("oi");
		assertThat(varre(r.path("fontes").toString(), s)).isEmpty();
		assertThat(varre(linhas().toString(), s)).isEmpty();
		assertThat(r.path("fontes").toString()).contains("***");
		assertThat(varre(r.path("resposta").asString(), s)).as("o rótulo das fontes na resposta").isEmpty();
		assertThat(varre(String.join("\n", br.com.confirmia.assistente.agentes.PonteDaAssistente.corpos()), s)).isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_6_segredo_na_pergunta_e_gravado_mascarado
	@Test
	void ca17_23_segredo_na_pergunta_e_gravado_mascarado_inclusive_authorization_e_apikey() {
		var s = segredos();
		perguntarOk("use " + SEG_WEBHOOK + " e Authorization: Bearer " + BEARER_LIVRE + " e apikey=" + CHAVE_API);
		String primeira = (String) linhas().get(0).get("texto");
		assertThat(varre(primeira, s)).isEmpty();
		assertThat(primeira).contains("***").contains("Authorization: ***").contains("apikey=***");
		assertThat(varre(chamada(0).path("messages").toString(), s)).isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_6_resposta_do_modelo_com_segredo_e_mascarada_antes_de_gravar
	@Test
	void ca17_23_resposta_do_modelo_com_segredo_e_mascarada_antes_de_gravar() {
		var s = segredos();
		roteiro(resposta("Token: " + SEG_GW_RETORNO + ", webhook " + webhooks.token("atend-a") + ".\nFontes: x"));
		var r = perguntarOk("oi");
		assertThat(varre(r.path("resposta").asString(), s)).isEmpty();
		assertThat(r.path("resposta").asString()).contains("***");
		assertThat(varre((String) linhas().get(1).get("texto"), s)).isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_6_token_de_webhook_de_numero_recem_criado_tambem_e_mascarado
	@Test
	void ca17_23_o_token_de_um_numero_criado_depois_da_subida_tambem_e_mascarado() {
		long novo = semearNumero("atend-novissimo", "Novo", 0, 1, "conectado", "5542933330000", null);
		String token = webhooks.token("atend-novissimo");
		logServidor(1, "ERROR", "assistente.numeros", "falha no webhook com " + token);
		var r = ferramentas.executar("buscar_logs", Map.of());
		assertThat(r.texto()).doesNotContain(token).contains("***");
		assertThat(novo).isPositive();
	}

	@Test
	void ca17_23_pedaco_de_4_ou_mais_caracteres_de_um_segredo_do_gateway_vira_credencial() {
		String pedaco = SEG_GW_SECRET.substring(3, 10);
		logServidor(2, "ERROR", "assistente.gateway", "vi um pedaço assim: " + pedaco + " no log");
		var r = ferramentas.executar("buscar_logs", Map.of());
		assertThat(r.texto()).doesNotContain(pedaco).contains("[credencial]");
	}

	@Test
	void ca17_23_ler_documento_mascara_os_valores_do_ambiente_mas_nao_troca_bearer_com_validade() throws IOException {
		documentos(Map.of("manual-tecnico", "# Manual\nO cabeçalho vai como Bearer com validade de 5 minutos.\nSegredo vazado: " + SEG_LLM + " e " + SEG_GW_CLIENT
				+ "\n" + "texto de enchimento ".repeat(40)));
		JsonNode d = ferramenta("ler_documento", "nome", "manual-tecnico");
		String c = d.path("conteudo").asString();
		assertThat(c).contains("Bearer com validade de 5 minutos").doesNotContain("Bearer ***").doesNotContain(SEG_LLM).doesNotContain(SEG_GW_CLIENT).contains("***");
	}

	@Test
	void ca17_23_a_chave_da_anthropic_so_sai_no_cabecalho_x_api_key() {
		perguntarOk("oi");
		assertThat(String.join("\n", br.com.confirmia.assistente.agentes.PonteDaAssistente.corpos())).doesNotContain(CHAVE_API);
		assertThat(logs.tudo()).doesNotContain(CHAVE_API);
	}
}
