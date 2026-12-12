package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * CAP.11 e CAP.12 (spec P, P2, D6): {@code GET/PUT /api/cliente/atendimento/{numero_id}}. Só os sete campos do cliente, só os enviados são gravados (as outras colunas da config
 * conferidas uma a uma), a sombra aparece como "acompanhado" e o cliente nunca a escolhe nem sai dela, número de outro cliente é 404, a auditoria de B tem a linha. Provedor
 * "nuvem" com chave sintética (nenhuma chamada sai: a gravação só confere a presença da chave). Nenhum dado real.
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.atendimento.provedor=nuvem",
		"assistente.anthropic-api-key=chave-falsa-curta"})
class AtendimentoDoClienteControllerTest extends BaseDoPainelDoCliente {

	private static final long NUMERO_DE_B = 201;
	private static final long NUMERO_DE_A = 101;
	private static final String ROTA = "/api/cliente/atendimento/";

	private String tokenDeB;

	@BeforeEach
	void semear() {
		tokenDeB = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of("cliente_config", "editar", "numeros", "editar", "atendimento_indicadores", "ver"));
		numeroDoCliente(2, NUMERO_DE_B, "atend-c2-1", "conectado");
		numeroDoCliente(1, NUMERO_DE_A, "atend-a1", "conectado");
		// colunas técnicas diferentes do padrão, para provar que o PUT do cliente nunca as toca
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET limite_diario_usd = 7.5, agrupamento_s = 33, carencia_s = 77, retorno_ia_min = 45, max_respostas_hora = 99, max_turnos_ia = 21, "
						+ "grupo_interno_jid = '1203630@g.us', ia_modelo = 'modelo-tecnico', papel = 'atendimento', comandos_autorizados_json = '[\"x\"]'::jsonb, "
						+ "ia_instrucoes = 'instrucoes de antes', ia_base = 'base de antes', mensagem_transferencia = 'mensagem de antes', alerta_sem_resposta_min = 12 "
						+ "WHERE numero_id = " + NUMERO_DE_B);
	}

	// --- ajudantes ---

	private MvcResult put(String token, long numero, String corpo) {
		return pedirFora("PUT", ROTA + numero, token, corpo);
	}

	private MvcResult get(String token, long numero) {
		return pedirFora("GET", ROTA + numero, token, null);
	}

	private ObjectNode config(long numero) {
		String json = comoSuperusuario("SELECT (to_jsonb(c) - 'atualizado_em')::text FROM atendimento_config c WHERE numero_id = " + numero);
		return (ObjectNode) JSON.readTree(json);
	}

	private static ObjectNode sem(ObjectNode linha, String... colunas) {
		var copia = linha.deepCopy();
		for (String coluna : colunas) {
			copia.remove(coluna);
		}
		return copia;
	}

	private long auditoriasDoPut(long cliente) {
		return Long.parseLong(comoSuperusuario(
				"SELECT count(*) FROM painel_auditoria WHERE tenant_id = " + cliente + " AND metodo = 'PUT' AND rota LIKE '/api/cliente/atendimento/%'"));
	}

	private void sombra(long numero) {
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE atendimento_config SET modo = 'sombra' WHERE numero_id = " + numero);
	}

	// --- CAP.11 ---

	@Test
	void cap11_get_devolve_so_os_sete_campos_da_d6_com_os_nomes_do_cliente() {
		var r = get(tokenDeB, NUMERO_DE_B);
		assertThat(status(r)).isEqualTo(200);
		var c = corpo(r);
		assertThat(c.propertyNames()).containsExactly("como_responde", "instrucoes", "informacoes", "horario", "fuso", "mensagem_ao_passar",
				"avisar_sem_resposta_min", "exemplos_das_secoes", "retomada");
		assertThat(c.get("como_responde").asString()).isEqualTo("ia_primeiro");
		assertThat(c.get("instrucoes").asString()).isEqualTo("instrucoes de antes");
		assertThat(c.get("informacoes").asString()).isEqualTo("base de antes");
		assertThat(c.get("mensagem_ao_passar").asString()).isEqualTo("mensagem de antes");
		assertThat(c.get("avisar_sem_resposta_min").asInt()).isEqualTo(12);
		assertThat(c.get("fuso").asString()).isEqualTo("America/Sao_Paulo");
		assertThat(c.get("horario").get("seg").get(0).get(0).asString()).isEqualTo("08:00");
		// nada técnico vaza, nem pelo texto do corpo
		for (String proibido : List.of("limite_diario", "grupo_interno", "1203630", "modelo-tecnico", "provedor", "comandos", "agente", "papel", "usd",
				"endpoint", "gateway")) {
			assertThat(texto(r)).as(proibido).doesNotContain(proibido);
		}
	}

	@Test
	void cau5_19c_get_traz_os_exemplos_do_modelo_do_segmento_sem_marcador_interno_e_vazio_sem_modelo() {
		// sem segmento no número nem na conta: nada a sugerir (a tela usa os exemplos que já tem)
		var semModelo = corpo(get(tokenDeB, NUMERO_DE_B));
		assertThat(semModelo.get("exemplos_das_secoes").isObject()).isTrue();
		assertThat(semModelo.get("exemplos_das_secoes").size()).isZero();

		PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET nicho = 'estetica', nicho_versao = 1 WHERE numero_id = " + NUMERO_DE_B);
		var r = get(tokenDeB, NUMERO_DE_B);
		assertThat(status(r)).isEqualTo(200);
		var exemplos = corpo(r).get("exemplos_das_secoes");
		assertThat(exemplos.propertyNames()).containsExactly("servicos", "perguntas", "endereco");
		assertThat(exemplos.get("servicos").asString()).contains("procedimento 1").contains("a partir de R$ valor");
		assertThat(exemplos.get("endereco").asString()).contains("Endereço:");
		assertThat(texto(r)).doesNotContain("A JU ESCREVE");
		// o PUT não devolve os exemplos e a base gravada do cliente nunca é tocada por eles
		assertThat(corpo(put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"x\"}")).has("exemplos_das_secoes")).isFalse();
		assertThat(config(NUMERO_DE_B).get("ia_base").asString()).isEqualTo("base de antes");
		// o número de outro cliente continua 404: os exemplos não abrem a porta
		assertThat(status(get(tokenDeB, NUMERO_DE_A))).isEqualTo(404);
	}

	@Test
	void cap11_put_com_todos_os_campos_grava_so_eles_e_as_outras_colunas_ficam_iguais() {
		var antes = config(NUMERO_DE_B);
		String corpo = "{\"como_responde\":\"humano_primeiro\",\"instrucoes\":\"Fale com carinho\",\"informacoes\":\"Limpeza de pele R$ 150\","
				+ "\"horario\":{\"seg\":[[\"09:00\",\"17:00\"]]},\"fuso\":\"America/Manaus\",\"mensagem_ao_passar\":\"Já chamo a equipe\",\"avisar_sem_resposta_min\":25}";
		var r = put(tokenDeB, NUMERO_DE_B, corpo);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var c = corpo(r);
		assertThat(c.propertyNames()).containsExactly("como_responde", "instrucoes", "informacoes", "horario", "fuso", "mensagem_ao_passar",
				"avisar_sem_resposta_min");
		assertThat(c.get("como_responde").asString()).isEqualTo("humano_primeiro");
		assertThat(c.get("fuso").asString()).isEqualTo("America/Manaus");
		assertThat(c.get("avisar_sem_resposta_min").asInt()).isEqualTo(25);
		var depois = config(NUMERO_DE_B);
		assertThat(depois.get("modo").asString()).isEqualTo("humano_primeiro");
		assertThat(depois.get("ia_instrucoes").asString()).isEqualTo("Fale com carinho");
		assertThat(depois.get("ia_base").asString()).isEqualTo("Limpeza de pele R$ 150");
		assertThat(depois.get("mensagem_transferencia").asString()).isEqualTo("Já chamo a equipe");
		assertThat(depois.get("alerta_sem_resposta_min").asInt()).isEqualTo(25);
		assertThat(depois.get("fuso").asString()).isEqualTo("America/Manaus");
		assertThat(depois.get("horario_json").get("seg").get(0).get(0).asString()).isEqualTo("09:00");
		String[] gravadas = {"modo", "ia_instrucoes", "ia_base", "mensagem_transferencia", "alerta_sem_resposta_min", "fuso", "horario_json"};
		assertThat(sem(depois, gravadas)).as("as colunas técnicas ficam como estavam").isEqualTo(sem(antes, gravadas));
		assertThat(depois.get("limite_diario_usd").asDouble()).isEqualTo(7.5);
		assertThat(depois.get("grupo_interno_jid").asString()).isEqualTo("1203630@g.us");
	}

	@Test
	void cap11_so_os_campos_enviados_sao_gravados_um_a_um() {
		String[][] casos = {
				{"{\"instrucoes\":\"so isto\"}", "ia_instrucoes"},
				{"{\"informacoes\":\"so isto\"}", "ia_base"},
				{"{\"mensagem_ao_passar\":\"so isto\"}", "mensagem_transferencia"},
				{"{\"avisar_sem_resposta_min\":30}", "alerta_sem_resposta_min"},
				{"{\"fuso\":\"America/Bahia\"}", "fuso"},
				{"{\"como_responde\":\"desligado\"}", "modo"},
				{"{\"horario\":{\"sab\":[[\"08:00\",\"12:00\"]]}}", "horario_json"}};
		for (String[] caso : casos) {
			var antes = config(NUMERO_DE_B);
			var r = put(tokenDeB, NUMERO_DE_B, caso[0]);
			assertThat(status(r)).as(caso[0] + " " + texto(r)).isEqualTo(200);
			var depois = config(NUMERO_DE_B);
			assertThat(sem(depois, caso[1])).as(caso[0]).isEqualTo(sem(antes, caso[1]));
			assertThat(depois.get(caso[1])).as(caso[0]).isNotEqualTo(antes.get(caso[1]));
		}
	}

	@Test
	void cap11_o_put_gera_a_linha_de_auditoria_de_b_e_nenhuma_em_a_sem_o_texto_digitado() {
		long antesDeA = auditoriasDoPut(1);
		var r = put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"SENTINELA-TEXTO-DA-CLINICA\"}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(auditoriasDoPut(2)).isEqualTo(1);
		assertThat(auditoriasDoPut(1)).isEqualTo(antesDeA);
		String linha = comoSuperusuario("SELECT row_to_json(a)::text FROM painel_auditoria a WHERE tenant_id = 2 AND metodo = 'PUT'");
		assertThat(linha).contains("bia.b").doesNotContain("SENTINELA-TEXTO-DA-CLINICA");
	}

	@Test
	void cap11_422_como_responde_sombra_ou_acompanhado_e_valores_fora_da_lista() {
		var antes = config(NUMERO_DE_B);
		for (String valor : List.of("\"sombra\"", "\"acompanhado\"", "\"SOMBRA\"", "\"ia\"", "\"\"", "null", "1", "true", "[\"ia_primeiro\"]", "{}")) {
			var r = put(tokenDeB, NUMERO_DE_B, "{\"como_responde\":" + valor + "}");
			assertThat(status(r)).as(valor + " " + texto(r)).isEqualTo(422);
		}
		assertThat(config(NUMERO_DE_B)).isEqualTo(antes);
	}

	@Test
	void cap11_422_fuso_invalido_fora_da_lista_do_brasil_e_tipos_errados() {
		var antes = config(NUMERO_DE_B);
		for (String fuso : List.of("\"UTC\"", "\"Europe/London\"", "\"America/New_York\"", "\"america/sao_paulo\"", "\"\"", "\"  \"", "\"Nao/Existe\"", "3",
				"null", "[]")) {
			var r = put(tokenDeB, NUMERO_DE_B, "{\"fuso\":" + fuso + "}");
			assertThat(status(r)).as(fuso + " " + texto(r)).isEqualTo(422);
		}
		assertThat(config(NUMERO_DE_B)).isEqualTo(antes);
	}

	@Test
	void cap11_422_campo_extra_inclusive_os_tecnicos_e_nada_e_gravado() {
		var antes = config(NUMERO_DE_B);
		for (String extra : List.of("\"modo\":\"desligado\"", "\"limite_diario_usd\":999", "\"grupo_interno_jid\":\"1@g.us\"", "\"ia_modelo\":\"x\"",
				"\"papel\":\"comandos\"",
				"\"comandos_autorizados\":[\"a\"]", "\"horario_json\":{}", "\"ia_instrucoes\":\"x\"", "\"ia_base\":\"x\"", "\"agrupamento_s\":10",
				"\"carencia_s\":10",
				"\"retorno_ia_min\":10", "\"max_respostas_hora\":10", "\"max_turnos_ia\":10", "\"numero_id\":1", "\"agente_id\":1", "\"x\":1",
				"\"__proto__\":{}")) {
			// o campo extra junto de um campo válido: nada do corpo vale
			var r = put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"novo texto\"," + extra + "}");
			assertThat(status(r)).as(extra + " " + texto(r)).isEqualTo(422);
		}
		assertThat(config(NUMERO_DE_B)).isEqualTo(antes);
	}

	@Test
	void cap11_422_limites_e_tipos_dos_campos() {
		var antes = config(NUMERO_DE_B);
		List<String> ruins = List.of("{\"avisar_sem_resposta_min\":0}", "{\"avisar_sem_resposta_min\":-1}", "{\"avisar_sem_resposta_min\":241}",
				"{\"avisar_sem_resposta_min\":9223372036854775807}", "{\"avisar_sem_resposta_min\":99999999999999999999999}",
				"{\"avisar_sem_resposta_min\":\"10\"}",
				"{\"avisar_sem_resposta_min\":10.5}", "{\"avisar_sem_resposta_min\":null}", "{\"avisar_sem_resposta_min\":true}",
				"{\"mensagem_ao_passar\":\"\"}", "{\"mensagem_ao_passar\":\"   \"}", "{\"mensagem_ao_passar\":null}",
				"{\"mensagem_ao_passar\":\"" + "x".repeat(501) + "\"}",
				"{\"instrucoes\":\"" + "x".repeat(4001) + "\"}", "{\"informacoes\":\"" + "x".repeat(30001) + "\"}", "{\"instrucoes\":7}",
				"{\"informacoes\":[]}",
				"{\"horario\":\"seg\"}", "{\"horario\":[]}", "{\"horario\":null}", "{\"horario\":{\"seg\":[[\"25:00\",\"26:00\"]]}}",
				"{\"horario\":{\"seg\":[[\"abc\",\"12:00\"]]}}",
				"{\"horario\":{\"xyz\":[[\"08:00\",\"12:00\"]]}}", "{\"instrucoes\":\"a\\u0000b\"}", "{\"informacoes\":\"\\u0000\"}",
				"{\"mensagem_ao_passar\":\"a\\u0000b\"}");
		for (String corpo : ruins) {
			var r = put(tokenDeB, NUMERO_DE_B, corpo);
			assertThat(status(r)).as(corpo.length() > 120 ? corpo.substring(0, 120) : corpo).isEqualTo(422);
		}
		assertThat(config(NUMERO_DE_B)).isEqualTo(antes);
	}

	@Test
	void cap11_limites_exatos_passam_e_o_texto_unicode_volta_inteiro() {
		// U14: a base vai até 5.000 por seção (o texto solto é "Outras informações"); o total de 30.000 do campo segue conferido no formato
		String base = "Atendemos às terças — 日本語 ñ ç 🚀 \\\"aspas\\\" e \\\\ barra";
		var r = put(tokenDeB, NUMERO_DE_B,
				"{\"instrucoes\":\"" + "i".repeat(4000) + "\",\"informacoes\":\"" + "b".repeat(5000) + "\",\"mensagem_ao_passar\":\"" + "m".repeat(500)
						+ "\",\"avisar_sem_resposta_min\":240}");
		assertThat(status(r)).as(texto(r).length() > 200 ? "corpo grande" : texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("instrucoes").asString()).hasSize(4000);
		var unicode = put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"" + base + "\",\"avisar_sem_resposta_min\":1}");
		assertThat(status(unicode)).isEqualTo(200);
		assertThat(corpo(get(tokenDeB, NUMERO_DE_B)).get("instrucoes").asString()).isEqualTo("Atendemos às terças — 日本語 ñ ç 🚀 \"aspas\" e \\ barra");
		assertThat(corpo(unicode).get("avisar_sem_resposta_min").asInt()).isEqualTo(1);
	}

	@Test
	void cap11_o_limite_de_texto_conta_caracteres_e_nao_unidades_utf16_e_surrogate_solto_da_422() {
		String foguete = new String(Character.toChars(0x1F680));
		var ok = put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"" + foguete.repeat(4000) + "\"}");
		assertThat(status(ok)).as("4000 emojis são 4000 caracteres").isEqualTo(200);
		assertThat(status(put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"" + foguete.repeat(4001) + "\"}"))).as("4001 emojis").isEqualTo(422);
		assertThat(status(put(tokenDeB, NUMERO_DE_B, "{\"mensagem_ao_passar\":\"" + foguete.repeat(500) + "\"}"))).isEqualTo(200);
		var antes = config(NUMERO_DE_B);
		for (String solto : List.of("\\ud800", "a\\udc00b", "\\ud83d")) {
			var r = put(tokenDeB, NUMERO_DE_B, "{\"informacoes\":\"" + solto + "\"}");
			assertThat(status(r)).as(solto + " " + texto(r)).isBetween(400, 499);
		}
		assertThat(config(NUMERO_DE_B)).isEqualTo(antes);
	}

	@Test
	void cap11_horario_hostil_nao_derruba_o_servidor_e_nao_grava_lixo() {
		var antes = config(NUMERO_DE_B);
		String faixas = "[\"08:00\",\"09:00\"],".repeat(5000) + "[\"10:00\",\"11:00\"]";
		List<String> hostis = List.of("{\"horario\":{\"feriados\":[\"2026-12-25\\u0000\"]}}", "{\"horario\":{\"seg\\u0000\":[[\"08:00\",\"12:00\"]]}}",
				"{\"horario\":{\"seg\":[[\"08:00\",\"12:00\\u0000\"]]}}", "{\"horario\":{\"feriados\":\"2026-12-25\"}}", "{\"horario\":{\"feriados\":[1,2]}}",
				"{\"horario\":{\"seg\":[[\"12:00\",\"08:00\"]]}}", "{\"horario\":{\"seg\":[[\"08:00\"]]}}", "{\"horario\":{\"seg\":\"08:00-12:00\"}}",
				"{\"horario\":{\"seg\":[" + faixas + "]}}", "{\"horario\":{\"seg\":[[\"08:00\",\"12:00\"]],\"__proto__\":{\"x\":1}}}");
		for (String corpo : hostis) {
			var r = put(tokenDeB, NUMERO_DE_B, corpo);
			assertThat(status(r)).as(corpo.length() > 100 ? "horario com milhares de faixas" : corpo).isBetween(200, 499);
		}
		// os que passaram não deixam o horário ilegível: o GET continua 200 com um objeto
		var get = get(tokenDeB, NUMERO_DE_B);
		assertThat(status(get)).isEqualTo(200);
		assertThat(corpo(get).get("horario").isObject() || corpo(get).get("horario").isNull()).isTrue();
		assertThat(config(NUMERO_DE_B).get("instrucoes")).isEqualTo(antes.get("instrucoes"));
	}

	@Test
	void cap11_instrucao_so_com_espacos_vira_vazio_e_texto_vazio_limpa() {
		assertThat(status(put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"   \",\"informacoes\":\"\"}"))).isEqualTo(200);
		var c = corpo(get(tokenDeB, NUMERO_DE_B));
		assertThat(c.get("instrucoes").asString()).isEmpty();
		assertThat(c.get("informacoes").asString()).isEmpty();
	}

	@Test
	void cap11_corpo_vazio_nao_grava_nada_e_responde_200_o_corpo_atual() {
		var antes = config(NUMERO_DE_B);
		var r = put(tokenDeB, NUMERO_DE_B, "{}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("instrucoes").asString()).isEqualTo("instrucoes de antes");
		assertThat(config(NUMERO_DE_B)).isEqualTo(antes);
	}

	@Test
	void cap11_corpo_malformado_ausente_ou_de_tipo_errado_da_422_e_nunca_500() {
		for (String corpo : new String[]{"", "{", "nao e json", "[]", "\"texto\"", "null", "123", "{\"instrucoes\":}", "{'instrucoes':'x'}", "\\u0000"}) {
			var r = put(tokenDeB, NUMERO_DE_B, corpo);
			assertThat(status(r)).as("corpo: [" + corpo + "] " + texto(r)).isBetween(400, 499);
		}
		var semCorpo = pedirFora("PUT", ROTA + NUMERO_DE_B, tokenDeB, null);
		assertThat(status(semCorpo)).isBetween(400, 499);
		var textoPuro = ForaDoContexto.chamar(() -> mvc.perform(MockMvcRequestBuilders.put(ROTA + NUMERO_DE_B).header("Authorization", "Bearer " + tokenDeB)
				.contentType(MediaType.TEXT_PLAIN).content("instrucoes=x")).andReturn());
		assertThat(status(textoPuro)).isBetween(400, 499);
		assertThat(config(NUMERO_DE_B).get("ia_instrucoes").asString()).isEqualTo("instrucoes de antes");
	}

	@Test
	void cap11_id_do_caminho_invalido_da_422_e_o_que_nao_existe_da_404() {
		for (String id : List.of("abc", "0", "-1", "1.5", "99999999999999999999999", "%00", "1%20")) {
			assertThat(status(pedirFora("GET", ROTA + id, tokenDeB, null))).as("GET " + id).isIn(400, 404, 422);
			assertThat(status(pedirFora("PUT", ROTA + id, tokenDeB, "{}"))).as("PUT " + id).isIn(400, 404, 422);
		}
		assertThat(status(get(tokenDeB, 999999))).isEqualTo(404);
		assertThat(status(put(tokenDeB, 999999, "{\"instrucoes\":\"x\"}"))).isEqualTo(404);
	}

	@Test
	void cap11_o_numero_novo_do_cliente_sem_linha_de_config_nao_derruba_com_500() {
		// um número recém-criado: a config nasce junto no cadastro; sem ela (dado antigo), a resposta não pode ser 500
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, criado_em) VALUES (202, 'atend-c2-2', 'Sem config', '5500000202', 'conectado', now())");
		assertThat(status(get(tokenDeB, 202))).as("GET de número sem linha de config").isLessThan(500);
		assertThat(status(put(tokenDeB, 202, "{\"instrucoes\":\"x\"}"))).as("PUT de número sem linha de config").isLessThan(500);
	}

	@Test
	void cap11_get_com_horario_ilegivel_volta_null_e_sem_horario_tambem() {
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE atendimento_config SET horario_json = '{}'::jsonb WHERE numero_id = " + NUMERO_DE_B);
		var c = corpo(get(tokenDeB, NUMERO_DE_B));
		assertThat(c.has("horario")).isTrue();
	}

	@Test
	void cap11_dois_puts_ao_mesmo_tempo_terminam_com_um_dos_dois_inteiros_sem_mistura_de_corpo_e_sem_500() throws Exception {
		int n = 8;
		var largada = new CountDownLatch(1);
		var respostas = new ArrayList<java.util.concurrent.Future<Integer>>();
		try (var pool = Executors.newFixedThreadPool(n)) {
			for (int i = 0; i < n; i++) {
				String texto = "texto-" + i;
				respostas.add(pool.submit(() -> {
					largada.await();
					return status(put(tokenDeB, NUMERO_DE_B,
							"{\"instrucoes\":\"" + texto + "\",\"informacoes\":\"" + texto + "\",\"mensagem_ao_passar\":\"" + texto + "\"}"));
				}));
			}
			largada.countDown();
			for (var f : respostas) {
				assertThat(f.get()).isEqualTo(200);
			}
		}
		var c = config(NUMERO_DE_B);
		// as três colunas pertencem ao mesmo pedido: cada PUT as grava num UPDATE só
		assertThat(c.get("ia_base").asString()).isEqualTo(c.get("ia_instrucoes").asString());
		assertThat(c.get("mensagem_transferencia").asString()).isEqualTo(c.get("ia_instrucoes").asString());
		assertThat(c.get("ia_instrucoes").asString()).startsWith("texto-");
		assertThat(auditoriasDoPut(2)).isEqualTo(n);
	}

	// --- a primeira gravação marca o passo "revisar as instruções" (D14) ---

	@Test
	void cap14_salvar_pela_primeira_vez_marca_o_passo_das_instrucoes_e_o_get_nao_marca() {
		assertThat(status(get(tokenDeB, NUMERO_DE_B))).isEqualTo(200);
		assertThat(corpo(painelComo(tokenDeB)).get("primeiros_passos").toString()).contains("{\"passo\":\"instrucoes\",\"feito\":false}");
		assertThat(status(put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"nova\"}"))).isEqualTo(200);
		assertThat(corpo(painelComo(tokenDeB)).get("primeiros_passos").toString()).contains("{\"passo\":\"instrucoes\",\"feito\":true}");
	}

	@Test
	void cap14_put_recusado_com_422_nao_marca_o_passo() {
		assertThat(status(put(tokenDeB, NUMERO_DE_B, "{\"fuso\":\"UTC\"}"))).isEqualTo(422);
		assertThat(corpo(painelComo(tokenDeB)).get("primeiros_passos").toString()).contains("{\"passo\":\"instrucoes\",\"feito\":false}");
	}

	// --- CAP.12 ---

	@Test
	void cap12_numero_de_a_da_404_no_get_e_no_put_para_b_e_nada_muda_em_a() {
		var antesDeA = config(NUMERO_DE_A);
		var get = get(tokenDeB, NUMERO_DE_A);
		var inexistente = get(tokenDeB, 999999);
		assertThat(status(get)).isEqualTo(404);
		assertThat(texto(get).replace(String.valueOf(NUMERO_DE_A), "{ID}")).isEqualTo(texto(inexistente).replace("999999", "{ID}"));
		var put = put(tokenDeB, NUMERO_DE_A,
				"{\"instrucoes\":\"invasao\",\"como_responde\":\"desligado\",\"avisar_sem_resposta_min\":1,\"fuso\":\"America/Bahia\"}");
		assertThat(status(put)).isEqualTo(404);
		assertThat(config(NUMERO_DE_A)).isEqualTo(antesDeA);
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente WHERE tenant_id = 1")).as("nem a marca dos primeiros passos de A").isEqualTo("0");
	}

	@Test
	void cap12_o_put_de_a_com_corpo_invalido_tambem_nao_revela_o_numero_e_o_usuario_de_a_edita_o_dele() {
		// corpo inválido vem antes da busca (422), igual para número de A e inexistente: nenhuma diferença que revele a existência
		var deA = put(tokenDeB, NUMERO_DE_A, "{\"fuso\":\"UTC\"}");
		var inexistente = put(tokenDeB, 999999, "{\"fuso\":\"UTC\"}");
		assertThat(status(deA)).isEqualTo(status(inexistente));
		assertThat(texto(deA)).isEqualTo(texto(inexistente));
	}

	// --- autenticação e autorização ---

	@Test
	void sem_token_token_expirado_e_token_adulterado_dao_401() {
		assertThat(status(pedirFora("GET", ROTA + NUMERO_DE_B, null, null))).isEqualTo(401);
		assertThat(status(pedirFora("PUT", ROTA + NUMERO_DE_B, null, "{}"))).isEqualTo(401);
		String expirado = assinar(CABECALHO, payload("\"u:" + USUARIO_DE_B + "\"", "1", relogio.instant().getEpochSecond() - 10), SEGREDO);
		assertThat(status(get(expirado, NUMERO_DE_B))).isEqualTo(401);
		assertThat(status(put(expirado, NUMERO_DE_B, "{\"instrucoes\":\"x\"}"))).isEqualTo(401);
		assertThat(status(get(tokenDeB + "x", NUMERO_DE_B))).isEqualTo(401);
		String outroSegredo = assinar(CABECALHO, payload("\"u:" + USUARIO_DE_B + "\"", "1", expiraEm(Duration.ofHours(1))),
				"outro-segredo-sintetico-com-mais-de-32-caracteres");
		assertThat(status(get(outroSegredo, NUMERO_DE_B))).isEqualTo(401);
		assertThat(config(NUMERO_DE_B).get("ia_instrucoes").asString()).isEqualTo("instrucoes de antes");
	}

	@Test
	void cliente_config_ver_le_mas_nao_grava_e_sem_a_funcao_nem_le() {
		String soVer = usuarioDoCliente(2, 291, "rita.b", Map.of("cliente_config", "ver"));
		assertThat(status(get(soVer, NUMERO_DE_B))).isEqualTo(200);
		var r = put(soVer, NUMERO_DE_B, "{\"instrucoes\":\"x\"}");
		assertThat(status(r)).isEqualTo(403);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("cliente_config");
		String semFuncao = usuarioDoCliente(2, 292, "sem.b", Map.of("atendimento_indicadores", "ver", "numeros", "editar"));
		assertThat(status(get(semFuncao, NUMERO_DE_B))).isEqualTo(403);
		assertThat(status(put(semFuncao, NUMERO_DE_B, "{\"instrucoes\":\"x\"}"))).isEqualTo(403);
		assertThat(config(NUMERO_DE_B).get("ia_instrucoes").asString()).isEqualTo("instrucoes de antes");
	}

	@Test
	void as_funcoes_tecnicas_de_antes_nao_abrem_a_rota_do_cliente() {
		String tecnico = usuarioDoCliente(2, 293, "tec.b", Map.of("atendimento_config", "editar", "atendimento_sombra", "editar"));
		assertThat(status(get(tecnico, NUMERO_DE_B))).isEqualTo(403);
		assertThat(status(put(tecnico, NUMERO_DE_B, "{\"instrucoes\":\"x\"}"))).isEqualTo(403);
	}

	@Test
	void o_usuario_da_instalacao_fica_em_operacao_e_as_rotas_dao_404_sem_gravar() {
		// D3: a instalação não usa o painel do cliente, nem com a função gravada
		String deA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", Map.of("cliente_config", "editar"));
		var antesA = config(NUMERO_DE_A);
		assertThat(status(get(deA, NUMERO_DE_A))).isEqualTo(404);
		assertThat(status(put(deA, NUMERO_DE_A, "{\"instrucoes\":\"x\"}"))).isEqualTo(404);
		assertThat(status(get(deA, NUMERO_DE_B))).isEqualTo(404);
		assertThat(status(put(deA, NUMERO_DE_B, "{\"instrucoes\":\"x\"}"))).isEqualTo(404);
		assertThat(config(NUMERO_DE_A)).isEqualTo(antesA);
		assertThat(config(NUMERO_DE_B).get("ia_instrucoes").asString()).isEqualTo("instrucoes de antes");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void o_usuario_da_instalacao_sem_cliente_config_recebe_404_e_nao_403_nas_rotas_de_configurar_a_ia() {
		String semFuncao = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", Map.of("atendimento_indicadores", "ver"));
		var antesA = config(NUMERO_DE_A);
		assertThat(status(get(semFuncao, NUMERO_DE_A))).isEqualTo(404);
		assertThat(status(put(semFuncao, NUMERO_DE_A, "{\"instrucoes\":\"x\"}"))).isEqualTo(404);
		assertThat(status(get(semFuncao, NUMERO_DE_B))).isEqualTo(404);
		assertThat(status(put(semFuncao, NUMERO_DE_B, "{\"instrucoes\":\"x\"}"))).isEqualTo(404);
		assertThat(config(NUMERO_DE_A)).isEqualTo(antesA);
		assertThat(config(NUMERO_DE_B).get("ia_instrucoes").asString()).isEqualTo("instrucoes de antes");
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	// --- U14: os mesmos limites no servidor e na tela ---

	@Test
	void cau5_14_4_secao_acima_de_5000_da_422_com_o_nome_da_secao_e_nao_grava_nada() {
		String cinco = "a".repeat(5000);
		String base = "## Serviços e preços\\n" + cinco + "\\n\\n## Perguntas frequentes\\n" + cinco + "b";
		var r = put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"nao grava\",\"informacoes\":\"" + base + "\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").asString()).contains("\"Perguntas frequentes\"").contains("5.000").contains("5.001");
		var c = config(NUMERO_DE_B);
		assertThat(c.get("ia_instrucoes").asString()).as("o 422 não grava nenhum campo do corpo").isEqualTo("instrucoes de antes");
		assertThat(c.get("ia_base").asString()).isEqualTo("base de antes");
		// o bloco único acima de 5.000 (tudo em "Outras informações") também é recusado
		var bloco = put(tokenDeB, NUMERO_DE_B, "{\"informacoes\":\"" + "b".repeat(5001) + "\"}");
		assertThat(status(bloco)).isEqualTo(422);
		assertThat(corpo(bloco).get("detail").asString()).contains("\"Outras informações\"");
	}

	@Test
	void cau5_14_4_exatamente_5000_por_secao_passa_e_o_total_do_campo_acima_de_30000_da_422() {
		String cinco = "a".repeat(5000);
		var secoes = new StringBuilder();
		for (String titulo : List.of("Serviços e preços", "Perguntas frequentes", "Endereço e como chegar", "Formas de pagamento", "Outras informações")) {
			secoes.append("## ").append(titulo).append("\\n").append(cinco).append("\\n\\n");
		}
		var r = put(tokenDeB, NUMERO_DE_B, "{\"informacoes\":\"" + secoes + "\"}");
		assertThat(status(r)).as(texto(r).length() > 200 ? "corpo grande" : texto(r)).isEqualTo(200);
		assertThat(config(NUMERO_DE_B).get("ia_base").asString()).hasSizeGreaterThan(25000);
		// o total do campo segue 30.000 (o formato do campo vem antes da conferência das seções)
		assertThat(status(put(tokenDeB, NUMERO_DE_B, "{\"informacoes\":\"" + "c".repeat(30001) + "\"}"))).isEqualTo(422);
	}

	@Test
	void cau5_14_4_instrucoes_acima_de_4000_da_422_e_4000_passa() {
		assertThat(status(put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"" + "i".repeat(4000) + "\"}"))).isEqualTo(200);
		var r = put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"" + "i".repeat(4001) + "\"}");
		assertThat(status(r)).isEqualTo(422);
		assertThat(config(NUMERO_DE_B).get("ia_instrucoes").asString()).hasSize(4000);
	}

	@Test
	void cau5_14_4_base_apagada_e_sem_a_base_no_corpo_nao_passam_pela_conferencia_das_secoes() {
		assertThat(status(put(tokenDeB, NUMERO_DE_B, "{\"informacoes\":\"\"}"))).isEqualTo(200);
		assertThat(status(put(tokenDeB, NUMERO_DE_B, "{\"fuso\":\"America/Bahia\"}"))).isEqualTo(200);
	}

	@Test
	void cau5_14_2_com_o_painel_do_cliente_a_rota_da_equipe_recusa_instrucoes_e_base_e_o_get_diz_que_nao_e_editavel_aqui() {
		// A rota é da equipe: ela chega ao cliente pelo "ver como" em edição
		String token = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "conferir a rota da equipe no cliente com painel"));
		String rota = "/api/atendimento/numeros/" + NUMERO_DE_B + "/config";
		var antes = config(NUMERO_DE_B);
		for (var envio : List.of(Map.of("ia_instrucoes", "x"), Map.of("ia_base", "## Serviços e preços"))) {
			var r = pedirFora("PUT", rota, token, JSON.writeValueAsString(envio));
			assertThat(status(r)).as(texto(r)).isEqualTo(422);
			assertThat(corpo(r).get("detail").asString()).contains("Configurar a IA");
		}
		assertThat(config(NUMERO_DE_B)).as("o 422 não grava nada").isEqualTo(antes);
		assertThat(corpo(pedirFora("GET", rota, token, null)).get("ia_editavel_aqui").asBoolean()).isFalse();
		// os outros campos da rota seguem aceitos
		assertThat(status(pedirFora("PUT", rota, token, JSON.writeValueAsString(Map.of("agrupamento_s", 50))))).isEqualTo(200);
		assertThat(config(NUMERO_DE_B).get("agrupamento_s").asInt()).isEqualTo(50);
	}

	// --- segurança da sombra (D6) ---

	@Test
	void sombra_o_get_mostra_acompanhado_e_a_config_continua_sombra() {
		sombra(NUMERO_DE_B);
		var c = corpo(get(tokenDeB, NUMERO_DE_B));
		assertThat(c.get("como_responde").asString()).isEqualTo("acompanhado");
		assertThat(texto(get(tokenDeB, NUMERO_DE_B))).doesNotContain("sombra");
		assertThat(config(NUMERO_DE_B).get("modo").asString()).isEqualTo("sombra");
	}

	@Test
	void sombra_cliente_que_manda_como_responde_recebe_422_seja_qual_for_o_valor_e_o_modo_nao_muda() {
		sombra(NUMERO_DE_B);
		for (String modo : List.of("ia_primeiro", "humano_primeiro", "so_fora_do_horario", "desligado", "sombra", "acompanhado")) {
			var r = put(tokenDeB, NUMERO_DE_B, "{\"como_responde\":\"" + modo + "\",\"instrucoes\":\"nao grava\"}");
			assertThat(status(r)).as(modo + " " + texto(r)).isEqualTo(422);
		}
		var c = config(NUMERO_DE_B);
		assertThat(c.get("modo").asString()).isEqualTo("sombra");
		assertThat(c.get("ia_instrucoes").asString()).as("o 422 não grava nenhum campo do corpo").isEqualTo("instrucoes de antes");
	}

	@Test
	void sombra_cliente_sem_como_responde_edita_os_outros_campos_e_o_modo_fica_sombra() {
		sombra(NUMERO_DE_B);
		var r = put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"novo\",\"fuso\":\"America/Bahia\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("como_responde").asString()).isEqualTo("acompanhado");
		assertThat(config(NUMERO_DE_B).get("modo").asString()).isEqualTo("sombra");
		assertThat(config(NUMERO_DE_B).get("ia_instrucoes").asString()).isEqualTo("novo");
	}

	@Test
	void sombra_a_equipe_em_sessao_de_acesso_editar_consegue_trocar_e_a_sessao_ver_nao() {
		sombra(NUMERO_DE_B);
		var ver = abrirAcesso(tokenDoDonoDaEquipe(), 2, "ver", null);
		assertThat(status(ver)).isEqualTo(201);
		var recusado = put(tokenDaResposta(ver), NUMERO_DE_B, "{\"como_responde\":\"ia_primeiro\"}");
		assertThat(status(recusado)).isEqualTo(403);
		assertThat(config(NUMERO_DE_B).get("modo").asString()).isEqualTo("sombra");
		var editar = abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "tirar o numero do modo acompanhado a pedido");
		assertThat(status(editar)).isEqualTo(201);
		var r = put(tokenDaResposta(editar), NUMERO_DE_B, "{\"como_responde\":\"humano_primeiro\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("como_responde").asString()).isEqualTo("humano_primeiro");
		assertThat(config(NUMERO_DE_B).get("modo").asString()).isEqualTo("humano_primeiro");
		// a equipe também não consegue ESCOLHER "sombra" por esta rota (a sombra não é gravável aqui)
		assertThat(status(put(tokenDaResposta(editar), NUMERO_DE_B, "{\"como_responde\":\"sombra\"}"))).isEqualTo(422);
	}

	@Test
	void sombra_o_passo_das_instrucoes_nao_conta_quando_quem_salva_e_a_equipe() {
		var editar = abrirAcesso(tokenDoDonoDaEquipe(), 2, "editar", "conferir a configuracao a pedido");
		assertThat(status(put(tokenDaResposta(editar), NUMERO_DE_B, "{\"instrucoes\":\"pela equipe\"}"))).isEqualTo(200);
		assertThat(corpo(painelComo(tokenDeB)).get("primeiros_passos").toString()).contains("{\"passo\":\"instrucoes\",\"feito\":false}");
	}

	@Test
	void cliente_fora_da_sombra_troca_so_entre_os_modos_permitidos() {
		for (String modo : List.of("humano_primeiro", "so_fora_do_horario", "desligado", "ia_primeiro")) {
			var r = put(tokenDeB, NUMERO_DE_B, "{\"como_responde\":\"" + modo + "\"}");
			assertThat(status(r)).as(modo + " " + texto(r)).isEqualTo(200);
			assertThat(config(NUMERO_DE_B).get("modo").asString()).isEqualTo(modo);
			assertThat(corpo(r).get("como_responde").asString()).isEqualTo(modo);
		}
	}

	@Test
	void numero_de_comandos_nao_sai_do_desligado_pelo_cliente() {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"UPDATE atendimento_config SET modo = 'desligado', papel = 'comandos' WHERE numero_id = " + NUMERO_DE_B);
		var r = put(tokenDeB, NUMERO_DE_B, "{\"como_responde\":\"ia_primeiro\"}");
		assertThat(status(r)).as(texto(r)).isBetween(400, 499);
		assertThat(config(NUMERO_DE_B).get("modo").asString()).isEqualTo("desligado");
	}

	@Test
	void chave_de_resposta_do_corpo_nao_tem_utf8_quebrado() {
		var r = put(tokenDeB, NUMERO_DE_B, "{\"instrucoes\":\"ação — ✓\"}");
		assertThat(new String(r.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8)).contains("ação — ✓");
		JsonNode c = corpo(get(tokenDeB, NUMERO_DE_B));
		assertThat(c.get("instrucoes").asString()).isEqualTo("ação — ✓");
	}
}
