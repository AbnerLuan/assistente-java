package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

/** CA02.3: POST /api/numeros no PESSOAL, com a Evolution falsa viva. */
class CadastroDeNumeroTest extends NumerosComEvolution {

	@Test
	void ca02_3_valido_grava_chama_o_webhook_com_o_corpo_e_o_token_do_python_e_responde_201_true() {
		var r = cadastrar("b", "B");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var c = corpo(r);
		var chaves = new ArrayList<>(CHAVES_DO_NUMERO);
		chaves.add("webhook_sincronizado");
		assertThat(c.propertyNames()).containsExactlyInAnyOrderElementsOf(chaves);
		assertThat(c.get("instancia").asString()).isEqualTo("b");
		assertThat(c.get("apelido").asString()).isEqualTo("B");
		assertThat(c.get("status").asString()).isEqualTo("desconhecido");
		assertThat(c.get("status_em").isNull()).isTrue();
		assertThat(c.get("telefone").isNull()).isTrue();
		assertThat(c.get("principal").asBoolean()).isFalse();
		assertThat(c.get("ativo").asBoolean()).isTrue();
		assertThat(c.get("destino_padrao").isNull()).isTrue();
		assertThat(c.get("conversas").asLong()).isZero();
		assertThat(c.get("webhook_sincronizado").isBoolean()).isTrue();
		assertThat(c.get("webhook_sincronizado").asBoolean()).isTrue();

		var linha = linha("b");
		assertThat(((Number) linha.get("id")).longValue()).isEqualTo(c.get("id").asLong());
		assertThat(linha).containsEntry("status", "desconhecido").containsEntry("principal", 0)
				.containsEntry("ativo", 1).containsEntry("criado_em", "2026-10-12T10:00:00");
		assertThat(linha.get("status_em")).isNull();

		var pedidos = evo.pedidos();
		assertThat(pedidos).hasSize(1);
		var p = pedidos.getFirst();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo("/webhook/set/b");
		assertThat(p.header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		assertThat(p.header("content-type")).startsWith("application/json");
		assertThat(p.json()).isEqualTo(corpoEsperadoDoWebhook("b"));
		assertThat(p.json().get("webhook").get("url").asString()).doesNotContain("//webhook");

		// o token nunca vai para a resposta nem para o banco
		assertThat(texto(r)).doesNotContain(TOKEN_DO_WEBHOOK.get("b")).doesNotContain(SEGREDO_DO_WEBHOOK);
		assertThat(despejoDoBanco()).doesNotContain(TOKEN_DO_WEBHOOK.get("b")).doesNotContain(SEGREDO_DO_WEBHOOK);
		// port: test_ca02_9_post_sincroniza_webhook_na_evolution
	}

	@ParameterizedTest
	@ValueSource(strings = {"nova-1", "b"})
	void ca02_3_o_token_do_webhook_e_o_hmac_base64url_sem_padding_que_o_python_calcula(String instancia) {
		assertThat(status(cadastrar(instancia, "X"))).isEqualTo(201);
		String url = evo.webhook(instancia).get("webhook").get("url").asString();
		assertThat(url).isEqualTo(BOT_URL + "/webhook/evolution/" + instancia + "/" + TOKEN_DO_WEBHOOK.get(instancia));
		assertThat(url).doesNotContain("=").doesNotContain("+");
	}

	@Test
	void ca02_3_o_token_de_instancia_de_40_caracteres_tambem_bate() {
		String longa = "a".repeat(40);
		assertThat(status(cadastrar(longa, "X"))).isEqualTo(201);
		assertThat(evo.webhook(longa).get("webhook").get("url").asString())
				.endsWith("/" + TOKEN_DO_WEBHOOK.get(longa));
	}

	@Test
	void ca02_3_ordem_insert_primeiro_e_so_depois_o_webhook() {
		var visto = new ArrayList<Object>();
		evo.aoReceber("webhook", p -> visto.add(linha("b") == null ? "sem-linha" : "com-linha"));
		assertThat(status(cadastrar("b", "B"))).isEqualTo(201);
		assertThat(visto).containsExactly("com-linha");
	}

	@Test
	void ca02_3_sem_gancho_no_pessoal_nao_cria_atendimento_config() {
		assertThat(status(cadastrar("b", "B"))).isEqualTo(201);
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config").query(Integer.class).single()).isZero();
	}

	@Test
	void ca02_3_evolution_responde_500_da_201_com_false_e_a_linha_fica_sem_vazar_o_corpo_do_erro() {
		evo.falhar("webhook", "500");
		var r = cadastrar("b", "B");
		assertThat(status(r)).isEqualTo(201);
		assertThat(corpo(r).get("webhook_sincronizado").asBoolean()).isFalse();
		assertThat(linha("b")).isNotNull();
		assertThat(texto(r)).doesNotContain(EvolutionFalsa.HASH).doesNotContain(EvolutionFalsa.qr(999999))
				.doesNotContain(TOKEN_DO_WEBHOOK.get("b")).doesNotContain(EvolutionFalsa.CHAVE);
		// port: test_post_numero_evolution_fora_do_ar_201_com_sincronizado_false
	}

	@ParameterizedTest
	@CsvSource({"403,false", "404,false", "licenca,false", "inesperado,false", "nao_json,true", "vazio,true"})
	void ca02_3_so_o_status_2xx_do_webhook_set_conta_o_corpo_nao_e_lido(String modo, boolean esperado) {
		evo.falhar("webhook", modo);
		var r = cadastrar("b", "B");
		assertThat(status(r)).isEqualTo(201);
		assertThat(corpo(r).get("webhook_sincronizado").asBoolean()).isEqualTo(esperado);
		assertThat(linha("b")).isNotNull();
		// Quebra: a Evolution devolvendo 200 com corpo vazio
	}

	@Test
	void ca02_3_principal_ativo_e_telefone_no_corpo_sao_ignorados() {
		var r = post("/api/numeros", corpoJson("instancia", "b", "apelido", "B", "principal", true, "ativo", false,
				"telefone", "5511", "status", "conectado", "bot_lid", "1@lid"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("principal").asBoolean()).isFalse();
		assertThat(corpo(r).get("ativo").asBoolean()).isTrue();
		var linha = linha("b");
		assertThat(linha.get("telefone")).isNull();
		assertThat(linha.get("bot_lid")).isNull();
		assertThat(linha.get("status")).isEqualTo("desconhecido");
		assertThat(jdbc.sql("SELECT instancia FROM numero WHERE principal = TRUE").query(String.class).list())
				.containsExactly("teste");
		// port: test_post_numero_ignora_principal_e_ativo_no_corpo
	}

	@ParameterizedTest
	@ValueSource(strings = {"teste", "b"})
	void ca02_3_instancia_duplicada_da_409_conexao_ja_cadastrada_sem_chamar_a_evolution(String instancia) {
		if (instancia.equals("b")) {
			assertThat(status(cadastrar("b", "B"))).isEqualTo(201);
		}
		evo.zerar();
		int antes = contarNumeros();
		var r = cadastrar(instancia, "dup");
		espera(r, 409, "Conexão já cadastrada");
		assertThat(contarNumeros()).isEqualTo(antes);
		assertThat(evo.pedidos()).isEmpty();
		assertThat(linha(instancia).get("apelido")).isNotEqualTo("dup");
		// port: test_post_numero_duplicado_409
	}

	@Test
	void ca02_3_cinco_cadastros_simultaneos_da_mesma_instancia_dao_um_201_e_quatro_409() throws Exception {
		var tarefas = new ArrayList<Supplier<MvcResult>>();
		for (int i = 0; i < 5; i++) {
			tarefas.add(() -> cadastrar("corrida", "C"));
		}
		var codigos = emParalelo(tarefas).stream().map(r -> status(r)).sorted().toList();
		assertThat(codigos).containsExactly(201, 409, 409, 409, 409);
		assertThat(jdbc.sql("SELECT count(*) FROM numero WHERE instancia = 'corrida'").query(Integer.class).single())
				.isEqualTo(1);
	}

	@Test
	void ca02_3_apelido_com_emoji_acentos_e_arabe_volta_igual_e_com_strip() {
		for (String apelido : List.of("Atendimento 🛎️", "João 📱 Vendas ção ñ", "مرحبا بالعالم",
				"👨‍👩‍👧‍👦".repeat(10))) {
			evo.zerar();
			jdbc.sql("DELETE FROM numero WHERE principal = FALSE").update();
			var r = cadastrar("b", "  " + apelido + "  ");
			assertThat(status(r)).as(apelido).isEqualTo(201);
			assertThat(corpo(r).get("apelido").asString()).isEqualTo(apelido);
			assertThat(linha("b").get("apelido")).isEqualTo(apelido);
			assertThat(corpo(get("/api/numeros")).get(1).get("apelido").asString()).isEqualTo(apelido);
		}
		// port: test_ca02_9_post_201_sem_token_na_resposta, test_conectar_novo_apelido_com_emoji_e_acentos_preservado
	}
}
