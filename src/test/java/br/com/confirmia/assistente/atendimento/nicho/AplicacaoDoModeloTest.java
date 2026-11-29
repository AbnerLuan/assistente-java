package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.JsonNode;

/**
 * CAV.11 (D10): a equipe aplica {@code estetica} a um número. Sem {@code sobrescrever}, só os campos vazios são preenchidos (a mensagem padrão de número novo
 * conta como vazia) e o nicho é sempre gravado; com {@code sobrescrever}, os quatro copiados são trocados e a auditoria guarda o "antes". A retomada vai
 * desligada. As regras de saúde não são copiadas para lugar nenhum (são herdadas, CAV.12).
 */
@TestPropertySource(properties = {"assistente.modelo-de-nicho.ativo=true", "assistente.retomada.ativo=true"})
@Timeout(300)
class AplicacaoDoModeloTest extends BaseDoNicho {

	private ModeloDeNicho estetica;

	@BeforeEach
	void preparar() {
		estetica = modelos.modelo("estetica").orElseThrow();
		numeroComoNovo(numA);
	}

	private List<String> preenchidos(JsonNode saida) {
		var lista = new java.util.ArrayList<String>();
		saida.path("preenchidos").forEach(n -> lista.add(n.asString()));
		return lista;
	}

	private JsonNode retomadaGravada(long numeroId) {
		return json(get("/api/atendimento/numeros/" + numeroId + "/retomada", tokenDoDono()));
	}

	@Test
	void cav11_1_numero_sem_instrucoes_recebe_os_quatro_campos_e_o_nicho() {
		var r = aplicar(numA, "{\"nicho\":\"estetica\",\"sobrescrever\":false}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(preenchidos(json(r))).containsExactly("ia_instrucoes", "ia_base", "mensagem_transferencia", "retomada");
		assertThat(json(r).path("nicho").asString()).isEqualTo("estetica");
		assertThat(json(r).path("versao").asInt()).isEqualTo(versaoPublicada);
		var linha = linhaDaConfig(numA);
		assertThat(linha.get("ia_instrucoes")).isEqualTo(estetica.instrucoes());
		assertThat(linha.get("ia_base")).isEqualTo(estetica.base());
		assertThat(linha.get("mensagem_transferencia")).isEqualTo(estetica.mensagemTransferencia());
		assertThat(linha.get("nicho")).isEqualTo("estetica");
		assertThat(((Number) linha.get("nicho_versao")).intValue()).isEqualTo(versaoPublicada);
		assertThat(configs.config(numA).nichoAplicadoEm()).isNotNull().startsWith("2026-10-16T14:30:00");
		var retomada = retomadaGravada(numA);
		assertThat(retomada.path("ligada").asBoolean()).as("a retomada vai desligada").isFalse();
		assertThat(retomada.path("tentativas")).hasSize(3);
		assertThat(retomada.path("tentativas").get(0).path("apos_dias").asInt()).isEqualTo(1);
		assertThat(retomada.path("tentativas").get(1).path("apos_dias").asInt()).isEqualTo(3);
		assertThat(retomada.path("tentativas").get(2).path("apos_dias").asInt()).isEqualTo(7);
		assertThat(retomada.path("tentativas").get(0).path("texto").asString()).isEqualTo(estetica.tentativas().getFirst().texto());
	}

	@Test
	void cav11_2_as_regras_de_saude_nao_sao_copiadas_para_o_numero() {
		aplicar(numA, "{\"nicho\":\"estetica\"}");
		var linha = linhaDaConfig(numA);
		assertThat((String) linha.get("ia_instrucoes")).doesNotContain(estetica.regras());
		assertThat((String) linha.get("ia_base")).doesNotContain(estetica.regras());
	}

	@Test
	void cav11_3_numero_com_instrucoes_proprias_so_tem_os_campos_vazios_preenchidos() {
		config(numA, "ia_instrucoes", "Instruções da clínica.", "mensagem_transferencia", "Já te respondo!");
		var r = aplicar(numA, "{\"nicho\":\"estetica\",\"sobrescrever\":false}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(preenchidos(json(r))).containsExactly("ia_base", "retomada");
		var linha = linhaDaConfig(numA);
		assertThat(linha.get("ia_instrucoes")).isEqualTo("Instruções da clínica.");
		assertThat(linha.get("mensagem_transferencia")).isEqualTo("Já te respondo!");
		assertThat(linha.get("ia_base")).isEqualTo(estetica.base());
		assertThat(linha.get("nicho")).as("o nicho é sempre gravado").isEqualTo("estetica");
	}

	@Test
	void cav11_4_com_retomada_propria_a_retomada_nao_e_tocada() {
		assertThat(status(post("/api/atendimento/numeros/" + numA + "/modelo", tokenDoDono(), "{\"nicho\":\"estetica\"}"))).isEqualTo(200);
		var propria = "{\"ligada\":false,\"tentativas\":[{\"apos_dias\":2,\"texto\":\"Oi, tudo bem?\"}]}";
		assertThat(status(put("/api/atendimento/numeros/" + numA + "/retomada", propria))).isEqualTo(200);
		var r = aplicar(numA, "{\"nicho\":\"estetica\"}");
		assertThat(preenchidos(json(r))).isEmpty();
		assertThat(retomadaGravada(numA).path("tentativas")).hasSize(1);
	}

	private org.springframework.test.web.servlet.MvcResult put(String url, String corpo) {
		var b = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url).contentType("application/json")
				.content(corpo.getBytes(java.nio.charset.StandardCharsets.UTF_8)).header("Authorization", "Bearer " + tokenDoDono());
		return chamar(b);
	}

	@Test
	void cav11_5_sobrescrever_troca_os_quatro_e_a_auditoria_guarda_o_antes() {
		config(numA, "ia_instrucoes", "Instruções da clínica.", "ia_base", "Base da clínica.", "mensagem_transferencia", "Já te respondo!");
		put("/api/atendimento/numeros/" + numA + "/retomada", "{\"ligada\":true,\"tentativas\":[{\"apos_dias\":2,\"texto\":\"Oi, tudo bem?\"}]}");
		var r = aplicar(numA, "{\"nicho\":\"estetica\",\"sobrescrever\":true}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(preenchidos(json(r))).containsExactly("ia_instrucoes", "ia_base", "mensagem_transferencia", "retomada");
		var linha = linhaDaConfig(numA);
		assertThat(linha.get("ia_instrucoes")).isEqualTo(estetica.instrucoes());
		assertThat(linha.get("ia_base")).isEqualTo(estetica.base());
		assertThat(linha.get("mensagem_transferencia")).isEqualTo(estetica.mensagemTransferencia());
		var retomada = retomadaGravada(numA);
		assertThat(retomada.path("ligada").asBoolean()).isFalse();
		assertThat(retomada.path("tentativas")).hasSize(3);
		var antes = jdbc.sql("SELECT alvo::text FROM painel_auditoria WHERE rota = '/api/atendimento/numeros/{numero_id}/modelo#antes'").query(String.class)
				.list();
		assertThat(antes).hasSize(1);
		assertThat(antes.getFirst()).contains("Instruções da clínica.", "Base da clínica.", "Já te respondo!", "Oi, tudo bem?").contains("\"numero_id\"");
		// a linha da escrita, a de sempre (só os ids), continua sendo gravada pelo filtro
		assertThat(jdbc.sql("SELECT alvo::text FROM painel_auditoria WHERE rota = '/api/atendimento/numeros/{numero_id}/modelo'").query(String.class).list())
				.hasSize(1).allSatisfy(alvo -> assertThat(alvo).doesNotContain("clínica"));
	}

	@Test
	void cav11_6_sem_sobrescrever_nenhuma_linha_de_antes_e_aplicar_de_novo_nao_muda_nada() {
		aplicar(numA, "{\"nicho\":\"estetica\"}");
		var depoisDaPrimeira = linhaDaConfig(numA);
		var segunda = aplicar(numA, "{\"nicho\":\"estetica\"}");
		assertThat(preenchidos(json(segunda))).isEmpty();
		assertThat(linhaDaConfig(numA)).isEqualTo(depoisDaPrimeira);
		assertThat(contar("painel_auditoria", "rota LIKE '%#antes'")).isZero();
	}

	@Test
	void cav11_7_nicho_desconhecido_e_404_corpo_invalido_e_422_e_nada_e_gravado() {
		var antes = linhaDaConfig(numA);
		assertThat(status(aplicar(numA, "{\"nicho\":\"odontologia\"}"))).isEqualTo(404);
		assertThat(status(aplicar(numA, "{}"))).isEqualTo(422);
		assertThat(status(aplicar(numA, "{\"nicho\":5}"))).isEqualTo(422);
		assertThat(status(aplicar(numA, "{\"nicho\":\"estetica\",\"sobrescrever\":\"sim\"}"))).isEqualTo(422);
		assertThat(status(aplicar(numA, "[]"))).isEqualTo(422);
		assertThat(status(aplicar(999999, "{\"nicho\":\"estetica\"}"))).isEqualTo(404);
		assertThat(status(post("/api/atendimento/numeros/abc/modelo", tokenDoDono(), "{\"nicho\":\"estetica\"}"))).isEqualTo(422);
		assertThat(linhaDaConfig(numA)).isEqualTo(antes);
		assertThat(contar("retomada_config", "numero_id = ?", numA)).isZero();
	}

	@Test
	void cav11_8_sem_token_401_e_so_leitura_403() {
		assertThat(status(post(ROTA_DO_MODELO.formatted(numA), null, "{\"nicho\":\"estetica\"}"))).isEqualTo(401);
		long somenteLeitura = criarUsuario("so-leitura", java.util.Map.of("atendimento_config", "ver"));
		assertThat(status(post(ROTA_DO_MODELO.formatted(numA), tokenDoUsuario(somenteLeitura), "{\"nicho\":\"estetica\"}"))).isEqualTo(403);
		assertThat(status(get(ROTA_DA_LISTA, tokenDoUsuario(somenteLeitura)))).isEqualTo(200);
		assertThat(status(get(ROTA_DA_LISTA, null))).isEqualTo(401);
		assertThat(linhaDaConfig(numA).get("nicho")).isNull();
	}

	@Test
	void cav11_9_a_lista_de_nichos_traz_nicho_versao_e_nome() {
		var r = get(ROTA_DA_LISTA, tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		assertThat(json(r).toString()).isEqualTo("[{\"nicho\":\"estetica\",\"versao\":" + versaoPublicada + ",\"nome\":\"Estética\"}]");
	}
}
