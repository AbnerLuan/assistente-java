package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** CA07.1, CA07.2, CA07.4 e CA07.5: POST /api/numeros/conectar-novo no PESSOAL (rotas.py:1791-1804, numeros.py:473-542). */
@ExtendWith(OutputCaptureExtension.class)
class ConectarNovoTest extends BaseDeConexao {

	static final String DETAIL_409 = "Conexão já existe no assistente ou no serviço de WhatsApp: se ela foi criada fora do painel, cadastre-a em POST /api/numeros";

	// port: test_ca03_1_conectar_novo_cria_grava_sincroniza_e_devolve_qr
	@Test
	void ca07_1_cria_grava_sincroniza_e_devolve_numero_e_qr() {
		var r = conectarNovo("joao-vendas", "João - Vendas");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var c = corpo(r);
		assertThat(c.propertyNames()).containsExactly("numero", "qr");
		var n = c.get("numero");
		assertThat(n.propertyNames()).containsExactlyElementsOf(CHAVES_DO_NUMERO);
		assertThat(n.get("instancia").asString()).isEqualTo("joao-vendas");
		assertThat(n.get("apelido").asString()).isEqualTo("João - Vendas");
		assertThat(n.get("status").asString()).isEqualTo("conectando");
		assertThat(n.get("status_em").asString()).isEqualTo("2026-10-12T10:00:00");
		assertThat(n.get("principal").asBoolean()).isFalse();
		assertThat(n.get("ativo").asBoolean()).isTrue();
		assertThat(n.get("conversas").asLong()).isZero();
		assertThat(n.get("motivo").isNull()).isTrue();
		assertThat(n.get("proxima_tentativa").isNull()).isTrue();
		assertThat(n.get("aviso").isNull()).isTrue();
		assertThat(n.get("destino_padrao").isNull()).isTrue();
		// o QR da criacao, com a expiracao 20 s depois, sem fuso
		assertThat(c.get("qr").propertyNames()).containsExactly("base64", "expira_em");
		assertThat(c.get("qr").get("base64").asString()).isEqualTo(qrPng(1));
		assertThat(c.get("qr").get("expira_em").asString()).isEqualTo("2026-10-12T10:00:20");
		var linha = linha("joao-vendas");
		assertThat(linha).containsEntry("status", "conectando").containsEntry("status_em", "2026-10-12T10:00:00")
			.containsEntry("criado_em", "2026-10-12T10:00:00").containsEntry("principal", 0).containsEntry("ativo", 1);
		assertThat(((Number) linha.get("id")).longValue()).isEqualTo(n.get("id").asLong());
	}

	@Test
	void ca07_1_a_evolution_recebe_exatamente_fetch_create_webhook_e_state_nessa_ordem() {
		assertThat(status(conectarNovo("joao-vendas", "João"))).isEqualTo(201);
		assertThat(ordem()).containsExactly("fetch", "create", "webhook", "state");
		assertThat(evo.chamadas("fetch").getFirst().consulta()).isEqualTo("instanceName=joao-vendas");
		assertThat(evo.chamadas("state").getFirst().caminho()).isEqualTo("/instance/connectionState/joao-vendas");
		// a criacao ja abre a conexao: nenhum GET /instance/connect
		assertThat(evo.chamadas("connect")).isEmpty();
		assertThat(evo.chamadas("delete")).isEmpty();
	}

	@Test
	void ca07_1_o_create_leva_o_corpo_da_d11_com_token_de_43_caracteres_base64url() {
		assertThat(status(conectarNovo("joao-vendas", "João"))).isEqualTo(201);
		var corpo = evo.chamadas("create").getFirst().json();
		assertThat(corpo.propertyNames()).containsExactly("instanceName", "token", "integration", "qrcode");
		assertThat(corpo.get("instanceName").asString()).isEqualTo("joao-vendas");
		assertThat(corpo.get("integration").asString()).isEqualTo("WHATSAPP-BAILEYS");
		assertThat(corpo.get("qrcode").asBoolean()).isTrue();
		String token = corpo.get("token").asString();
		assertThat(token).matches("[A-Za-z0-9_-]{43}");
		// o que o create recebeu e o que a falsa guardou como o token da instancia
		assertThat(evo.instancias().get("joao-vendas").token).isEqualTo(token);
	}

	@Test
	void ca07_1_o_webhook_set_leva_o_corpo_e_o_token_hmac_da_spec_02() {
		assertThat(status(conectarNovo("joao-vendas", "João"))).isEqualTo(201);
		var hook = evo.webhook("joao-vendas").get("webhook");
		assertThat(hook.get("url").asString())
			.isEqualTo(BOT_URL + "/webhook/evolution/joao-vendas/" + tokenDoWebhook("joao-vendas"));
		assertThat(hook.get("enabled").asBoolean()).isTrue();
		assertThat(hook.get("byEvents").asBoolean()).isFalse();
		assertThat(hook.get("base64").asBoolean()).isFalse();
		assertThat(hook.get("events").toString()).isEqualTo("[\"MESSAGES_UPSERT\",\"CONNECTION_UPDATE\",\"QRCODE_UPDATED\"]");
	}

	@Test
	void ca07_1_cada_criacao_manda_um_token_novo() {
		assertThat(status(conectarNovo("joao-vendas", "João"))).isEqualTo(201);
		assertThat(status(conectarNovo("c", "C"))).isEqualTo(201);
		var tokens = evo.tokensRecebidos();
		assertThat(tokens).hasSize(2).doesNotHaveDuplicates();
		// port: test_volta2_cada_criacao_manda_um_token_novo
	}

	@Test
	void ca07_1_o_estado_em_memoria_depois_do_sucesso_pareamento_qr_e_connect_da_criacao() {
		var r = conectarNovo("joao-vendas", "João");
		long id = corpo(r).get("numero").get("id").asLong();
		assertThat(estado.pareamentoDe(id)).isPresent();
		assertThat(estado.qrAtual("joao-vendas")).hasValue(qrPng(1));
		assertThat(estado.ultimoConnect("joao-vendas")).isPresent(); // a criacao conta como connect
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
		// port: test_ca35_3_conectar_novo_conta_a_criacao_como_connect
		avancar(30);
		evo.zerar();
		evo.instancia("joao-vendas", "close", null);
		assertThat(status(qr(id))).isEqualTo(200);
		assertThat(connects()).as("a criacao foi ha 30 s: a janela de 60 s segura o connect").isZero();
	}

	@Test
	void ca07_1_destino_padrao_valido_grava_as_tres_colunas() {
		long agente = semearAgente(1);
		var r = post("/api/numeros/conectar-novo", "{\"instancia\":\"joao-vendas\",\"apelido\":\"J\",\"destino_padrao\":"
				+ "{\"tipo\":\"AGENTE\",\"id\":" + agente + "}}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		var d = corpo(r).get("numero").get("destino_padrao");
		assertThat(d.get("tipo").asString()).isEqualTo("AGENTE");
		assertThat(d.get("id").asLong()).isEqualTo(agente);
		assertThat(d.get("modulo").isNull()).isTrue();
		var linha = linha("joao-vendas");
		assertThat(linha).containsEntry("destino_padrao_tipo", "AGENTE");
		assertThat(((Number) linha.get("destino_padrao_id")).longValue()).isEqualTo(agente);
		assertThat(linha.get("destino_padrao_modulo")).isNull();
		// port: test_ca03_1_conectar_novo_com_destino_padrao
	}

	@Test
	void ca07_1_apelido_com_emoji_e_acentos_e_preservado() {
		String apelido = "João 😀 Vendas — ção ñ";
		var r = conectarNovo("joao-vendas", apelido);
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("numero").get("apelido").asString()).isEqualTo(apelido);
		assertThat(linha("joao-vendas").get("apelido")).isEqualTo(apelido);
	}

	@Test
	void ca07_1_o_numero_aparece_em_get_api_numeros_com_as_tres_chaves_nulas() {
		long id = corpo(conectarNovo("joao-vendas", "João")).get("numero").get("id").asLong();
		var n = numeroDaLista(id);
		assertThat(n.get("status").asString()).isEqualTo("conectando");
		assertThat(n.get("motivo").isNull()).isTrue();
		assertThat(n.get("proxima_tentativa").isNull()).isTrue();
		assertThat(n.get("aviso").isNull()).isTrue();
	}

	// ---------------------------------------------------------------- CA07.2

	// port: test_ca03_1_ja_conectado_na_criacao_devolve_qr_null
	@Test
	void ca07_2_ja_conectado_na_criacao_da_201_com_qr_nulo_e_numero_conectado_com_status_em_renovado() {
		evo.aoCriar(nome -> evo.instancias().get(nome).estado = "open");
		evo.aoReceber("state", p -> avancar(7)); // o status_em e renovado pela transicao conectando -> conectado
		var r = conectarNovo("joao-vendas", "João");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("qr").isNull()).isTrue();
		assertThat(corpo(r).get("numero").get("status").asString()).isEqualTo("conectado");
		assertThat(corpo(r).get("numero").get("status_em").asString()).isEqualTo("2026-10-12T10:00:07");
		assertThat(linha("joao-vendas")).containsEntry("status", "conectado").containsEntry("status_em", "2026-10-12T10:00:07");
		// conectado: sem pareamento pendente
		assertThat(estado.pareamentoDe(corpo(r).get("numero").get("id").asLong())).isEmpty();
	}

	// ---------------------------------------------------------------- CA07.4

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "joao vendas", "João", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "x/y", "x?y", "..", "a\nb" })
	void ca07_4_instancia_fora_do_regex_ou_grande_da_422_sem_evolution_e_sem_gravar(String instancia) {
		var r = post("/api/numeros/conectar-novo", corpoJson("instancia", instancia, "apelido", "A"));
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").isArray()).isTrue();
		assertThat(evo.pedidos()).isEmpty();
		assertThat(contarNumeros()).isEqualTo(1);
		// port: test_conectar_novo_instancia_invalida_422_sem_evolution
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "\t\n" })
	void ca07_4_apelido_vazio_da_422_sem_evolution(String apelido) {
		var r = post("/api/numeros/conectar-novo", corpoJson("instancia", "joao-vendas", "apelido", apelido));
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(evo.pedidos()).isEmpty();
		assertThat(linha("joao-vendas")).isNull();
		// port: test_conectar_novo_apelido_vazio_422_sem_evolution
	}

	@ParameterizedTest
	@ValueSource(strings = { "{", "[]", "null", "\"x\"", "42", "{\"instancia\":1,\"apelido\":2}", "{\"apelido\":\"A\"}",
			"{\"instancia\":\"a\"}", "{\"instancia\":null,\"apelido\":null}" })
	void ca07_4_corpo_malformado_ou_de_tipo_errado_da_422_do_pydantic_sem_evolution(String corpo) {
		var r = post("/api/numeros/conectar-novo", corpo);
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").isArray()).isTrue();
		assertThat(evo.pedidos()).isEmpty();
		assertThat(contarNumeros()).isEqualTo(1);
		// port: test_conectar_novo_corpo_malformado_422
	}

	@Test
	void ca07_4_atend_no_pessoal_da_422_com_o_texto_do_python() {
		espera(post("/api/numeros/conectar-novo", corpoJson("instancia", "atend-joao", "apelido", "J")), 422,
				"Conexões atend-* são do atendimento: use outro identificador");
		assertThat(evo.pedidos()).isEmpty();
		assertThat(linha("atend-joao")).isNull();
	}

	@Test
	void ca07_4_o_422_do_corpo_vem_antes_do_422_do_outro_perfil() {
		// instancia atend-* com apelido vazio: o pydantic (corpo) vence a regra do perfil (D12, ordem 1 antes de 2)
		var r = post("/api/numeros/conectar-novo", corpoJson("instancia", "atend-joao", "apelido", ""));
		assertThat(status(r)).isEqualTo(422);
		assertThat(corpo(r).get("detail").isArray()).isTrue();
	}

	// port: test_ca03_1_conectar_novo_destino_inexistente_nao_toca_evolution
	@Test
	void ca07_4_destino_inexistente_nao_toca_a_evolution_nem_grava() {
		var r = post("/api/numeros/conectar-novo", "{\"instancia\":\"joao-vendas\",\"apelido\":\"J\",\"destino_padrao\":"
				+ "{\"tipo\":\"AGENTE\",\"id\":987654}}");
		assertThat(status(r)).as(texto(r)).isIn(404, 409, 422);
		assertThat(evo.pedidos()).isEmpty();
		assertThat(linha("joao-vendas")).isNull();
	}

	@Test
	void ca07_4_destino_de_agente_inativo_da_409_sem_evolution() {
		long agente = semearAgente(0);
		var r = post("/api/numeros/conectar-novo", "{\"instancia\":\"joao-vendas\",\"apelido\":\"J\",\"destino_padrao\":"
				+ "{\"tipo\":\"AGENTE\",\"id\":" + agente + "}}");
		assertThat(status(r)).as(texto(r)).isIn(409, 422);
		assertThat(evo.pedidos()).isEmpty();
		assertThat(linha("joao-vendas")).isNull();
	}

	// ---------------------------------------------------------------- CA07.5

	// port: test_ca03_7_conectar_novo_evolution_fora_502_nada_gravado
	@ParameterizedTest
	@ValueSource(strings = { "500", "derrubar", "timeout", "recusada", "nao_json", "inesperado" })
	void ca07_5_evolution_fora_no_fetch_da_502_sem_create_e_sem_gravar(String modo) {
		evo.falhar("fetch", modo);
		espera502(conectarNovo("joao-vendas", "João"), "evolution_indisponivel");
		assertThat(evo.chamadas("create")).isEmpty();
		assertThat(evo.chamadas("delete")).isEmpty();
		assertThat(linha("joao-vendas")).isNull();
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
	}

	// port: test_volta1_create_licenca_nenhum_delete
	@Test
	void ca07_5_create_com_licenca_da_502_evolution_licenca_sem_delete() {
		evo.falhar("create", "licenca");
		espera502(conectarNovo("joao-vendas", "João"), "evolution_licenca");
		assertThat(evo.chamadas("delete")).isEmpty();
		assertThat(linha("joao-vendas")).isNull();
		assertThat(evo.chamadas("fetch")).as("so o 'existe?': licenca nao desfaz nada").hasSize(1);
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
	}

	// port: test_volta1_create_falha_sem_ter_criado_nao_chama_delete_e_502
	@ParameterizedTest
	@ValueSource(strings = { "timeout", "recusada", "500" })
	void ca07_5_create_que_falha_sem_ter_criado_nao_chama_delete_e_da_502(String modo) {
		evo.falhar("create", modo);
		espera502(conectarNovo("joao-vendas", "João"), "evolution_indisponivel");
		assertThat(evo.chamadas("delete")).isEmpty();
		assertThat(evo.chamadas("fetch")).as("o 'existe?' e o desfazer").hasSize(2);
		assertThat(linha("joao-vendas")).isNull();
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
	}

	// port: test_volta1_create_timeout_desfaz_com_delete_e_502, test_volta1_create_queda_depois_de_criar_desfaz
	@Test
	void ca07_5_create_que_cai_depois_de_criar_desfaz_com_um_delete_e_da_502() {
		evo.criarECair(true);
		espera502(conectarNovo("joao-vendas", "João"), "evolution_indisponivel");
		var deletes = evo.chamadas("delete");
		assertThat(deletes).hasSize(1);
		assertThat(deletes.getFirst().caminho()).isEqualTo("/instance/delete/joao-vendas");
		assertThat(evo.instancias()).doesNotContainKey("joao-vendas");
		assertThat(linha("joao-vendas")).isNull();
		assertThat(evo.chamadas("webhook")).isEmpty();
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
	}

	// port: test_volta1_create_timeout_depois_tenta_de_novo_201
	@Test
	void ca07_5_repetir_depois_de_um_timeout_que_nao_criou_da_201() {
		evo.falhar("create", "timeout");
		espera502(conectarNovo("joao-vendas", "João"), "evolution_indisponivel");
		evo.zerar();
		var r = conectarNovo("joao-vendas", "João");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
	}

	// port: test_ca03_2_webhook_falha_exclui_instancia_e_nada_gravado, test_ca03_2_depois_do_rollback_da_para_tentar_de_novo
	@Test
	void ca07_5_webhook_que_falha_apaga_o_numero_desfaz_a_criacao_e_da_502_e_repetir_funciona() {
		evo.falhar("webhook", "500");
		espera502(conectarNovo("joao-vendas", "João"), "evolution_indisponivel");
		assertThat(linha("joao-vendas")).isNull();
		assertThat(evo.chamadas("delete")).hasSize(1);
		assertThat(evo.instancias()).doesNotContainKey("joao-vendas");
		assertThat(contarNumeros()).isEqualTo(1);
		assertThat(estado.emCriacao("joao-vendas")).isFalse();
		evo.zerar();
		var r = conectarNovo("joao-vendas", "João");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
	}

	// port: test_ca03_2_webhook_e_delete_falham_nada_gravado_e_log
	@Test
	void ca07_5_webhook_e_delete_falham_nada_fica_gravado_e_o_log_manda_conferir_no_manager(
			org.springframework.boot.test.system.CapturedOutput saida) {
		evo.falhar("webhook", "500");
		evo.falhar("delete", "500");
		espera502(conectarNovo("joao-vendas", "João"), "evolution_indisponivel");
		assertThat(linha("joao-vendas")).isNull();
		assertThat(saida.getAll()).contains("Instância joao-vendas não excluída ao desfazer a criação")
			.contains("exclua pelo Manager se for sua");
	}

	// port: test_ca03_7_conectar_novo_connect_falha_depois_de_criado
	@ParameterizedTest
	@ValueSource(strings = { "500", "derrubar", "nao_json", "inesperado", "404" })
	void ca07_5_connection_state_que_falha_depois_de_criado_da_201_com_o_qr_da_criacao(String modo) {
		evo.falhar("state", modo);
		var r = conectarNovo("joao-vendas", "João");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("qr").get("base64").asString()).isEqualTo(qrPng(1));
		assertThat(corpo(r).get("numero").get("status").asString()).isEqualTo("conectando");
		assertThat(linha("joao-vendas")).containsEntry("status", "conectando");
		assertThat(evo.chamadas("delete")).isEmpty();
	}

	@Test
	void ca07_5_create_2xx_com_corpo_que_nao_e_json_cria_mesmo_assim_e_devolve_qr_nulo() {
		evo.falhar("create", "nao_json");
		var r = conectarNovo("joao-vendas", "João");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).get("qr").isNull()).isTrue();
		assertThat(linha("joao-vendas")).containsEntry("status", "conectando");
	}

	// port: test_ca03_7_rotas_com_evolution_fora_502
	@ParameterizedTest
	@CsvSource({ "500", "derrubar", "nao_json", "inesperado" })
	void ca07_5_as_rotas_novas_com_a_evolution_fora_da_502(String modo) {
		long id = numero("b", "close");
		for (String rota : new String[] { "state", "connect", "fetch" }) {
			evo.falhar(rota, modo);
		}
		espera502(qr(id), "evolution_indisponivel");
		espera502(reconectar(id), "evolution_indisponivel");
		assertThat(statusDe(id)).isEqualTo("desconhecido");
	}

	@Test
	void ca07_5_datas_do_numero_criado_vem_do_relogio_injetado() {
		relogio.definir(LocalDateTime.of(2026, 12, 31, 23, 59, 59));
		var r = conectarNovo("joao-vendas", "João");
		assertThat(corpo(r).get("numero").get("status_em").asString()).isEqualTo("2026-12-31T23:59:59");
		assertThat(corpo(r).get("qr").get("expira_em").asString()).isEqualTo("2027-01-01T00:00:19");
		assertThat(linha("joao-vendas")).containsEntry("criado_em", "2026-12-31T23:59:59");
	}

	@Test
	void ca07_5_lista_de_pedidos_nao_traz_envio_de_whatsapp_nem_rota_fora_do_recorte() {
		assertThat(status(conectarNovo("joao-vendas", "João"))).isEqualTo(201);
		assertThat(evo.estranhas()).isEmpty();
		assertThat(evo.pedidos()).noneMatch(p -> p.caminho().startsWith("/message/") || p.caminho().startsWith("/chat/"));
	}
}
