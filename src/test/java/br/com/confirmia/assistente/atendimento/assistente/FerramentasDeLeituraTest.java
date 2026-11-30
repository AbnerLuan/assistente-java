package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * CA17.14 a CA17.20: cada uma das sete ferramentas devolve os dados certos, respeita os limites e valida (at.py:254-423). Portes de
 * test_ca42_4_* (buscar_logs, estado_numeros, situacao_integracao, pedidos_recentes, config_numero, mensagens_conversa e
 * ler_documento). A saída é a do envelope {@code <dados_nao_confiaveis ferramenta="...">} desembrulhado. Documentos sintéticos.
 */
class FerramentasDeLeituraTest extends BaseDaAssistente {

	private static final String CORTE = "… (cortado)";

	private static List<String> mensagens(JsonNode d) {
		return campo(d.path("registros"), "mensagem");
	}

	private void garantirConfig(long numeroId) {
		jdbc.sql("INSERT INTO atendimento_config (numero_id, atualizado_em) VALUES (?, '2026-10-01T00:00:00') ON CONFLICT DO NOTHING").param(numeroId).update();
	}

	/** O número da lista pelo id: o banco de teste já traz o número "Principal" antes dos semeados (o Python indexa por apelido). */
	private static JsonNode numero(JsonNode estado, long id) {
		for (JsonNode n : estado.path("numeros")) {
			if (n.path("numero_id").asLong() == id) {
				return n;
			}
		}
		throw new AssertionError("sem o número " + id);
	}

	// ---------- CA17.14 buscar_logs ----------

	// port: test_spec42_assistente.py::test_ca42_4_buscar_logs_filtros_ordem_e_periodo
	@Test
	void ca17_14_buscar_logs_filtros_ordem_e_periodo() {
		cenario();
		var todos = ferramenta("buscar_logs");
		assertThat(mensagens(todos)).containsExactly("timeout no endpoint", "gateway respondeu 502", "aviso 100% estranho_ do gateway", "info das 12h30");
		var ids = new ArrayList<Long>();
		todos.path("registros").forEach(x -> ids.add(x.path("id").asLong()));
		assertThat(ids).isSortedAccordingTo(java.util.Comparator.reverseOrder());
		assertThat(todos.path("nivel_minimo").asString()).isEqualTo("INFO");
		assertThat(todos.path("total").asInt()).isEqualTo(4);
		assertThat(ferramenta("buscar_logs", "nivel", "WARNING").path("total").asInt()).isEqualTo(3);
		assertThat(mensagens(ferramenta("buscar_logs", "nivel", "ERROR", "origem", "assistente.gateway"))).containsExactly("gateway respondeu 502");
		var um = ferramenta("buscar_logs", "limite", 1);
		assertThat(um.path("total").asInt()).isEqualTo(1);
		assertThat(mensagens(um)).containsExactly("timeout no endpoint");
		assertThat(mensagens(ferramenta("buscar_logs", "busca", "boom"))).containsExactly("gateway respondeu 502");
		assertThat(mensagens(ferramenta("buscar_logs", "busca", "%"))).containsExactly("aviso 100% estranho_ do gateway");
		assertThat(ferramenta("buscar_logs", "busca", "y_z").path("total").asInt()).isZero();
		var antigo = ferramenta("buscar_logs", "desde", agoraMenos(60 * 24 * 11, true), "ate", agoraMenos(60 * 24 * 5, true));
		assertThat(mensagens(antigo)).containsExactly("erro de 10 dias atrás");
	}

	@Test
	void ca17_14_a_saida_tem_a_forma_do_python_com_o_periodo_em_milissegundos() {
		cenario();
		var d = ferramenta("buscar_logs", "nivel", "ERROR", "origem", "assistente.gateway");
		assertThat(d.propertyNames()).containsExactly("periodo", "nivel_minimo", "total", "registros");
		assertThat(d.path("periodo").propertyNames()).containsExactly("desde", "ate");
		assertThat(d.path("periodo").path("desde").asString()).isEqualTo("2026-10-15T14:30:00.000");
		assertThat(d.path("periodo").path("ate").asString()).isEqualTo("2026-10-16T14:30:00.000");
		var r = d.path("registros").get(0);
		assertThat(r.propertyNames()).containsExactly("id", "em", "nivel", "origem", "mensagem", "traceback");
		assertThat(r.path("traceback").asString()).isEqualTo("Traceback: boom na linha 7");
	}

	// port: test_spec42_assistente.py::test_ca42_4_nivel_error_inclui_critical_e_exclui_o_resto
	@Test
	void ca17_14_nivel_error_inclui_critical_e_warning_exclui_info() {
		logServidor(3, "CRITICAL", "assistente.main", "queda geral");
		logServidor(2, "WARNING", "assistente.main", "so um aviso");
		logServidor(1, "INFO", "assistente.main", "so informacao");
		assertThat(mensagens(ferramenta("buscar_logs", "nivel", "ERROR"))).containsExactly("queda geral");
		assertThat(mensagens(ferramenta("buscar_logs", "nivel", "WARNING"))).containsExactly("so um aviso", "queda geral");
	}

	// port: test_spec42_assistente.py::test_ca42_4_buscar_logs_corta_mensagem_e_traceback_longos
	@Test
	void ca17_14_mensagem_de_5000_e_traceback_de_9000_saem_cortados_em_1000_e_1500() {
		logServidor(5, "ERROR", "x", "m".repeat(5000), "t".repeat(9000));
		var r = ferramenta("buscar_logs").path("registros").get(0);
		assertThat(r.path("mensagem").asString()).isEqualTo("m".repeat(1000) + CORTE);
		assertThat(r.path("traceback").asString()).isEqualTo("t".repeat(1500) + CORTE);
	}

	// ---------- CA17.15 estado_numeros ----------

	// port: test_spec42_assistente.py::test_ca42_4_estado_numeros_traz_final_do_telefone_e_nunca_o_token
	@Test
	void ca17_15_estado_numeros_traz_o_final_do_telefone_e_nunca_o_token() {
		cenario();
		var d = ferramenta("estado_numeros");
		var a = numero(d, numA);
		var b = numero(d, numB);
		assertThat(a.propertyNames()).containsExactly("numero_id", "apelido", "telefone_final", "estado_conexao", "estado_conexao_em", "ativo",
				"ultima_mensagem_em", "modo", "papel", "alertas");
		assertThat(a.path("apelido").asString()).isEqualTo("João - Vendas");
		assertThat(a.path("numero_id").asLong()).isEqualTo(numA);
		assertThat(a.path("telefone_final").asString()).isEqualTo("..." + A_TEL.substring(A_TEL.length() - 4));
		assertThat(a.path("ultima_mensagem_em").isString()).isTrue();
		assertThat(a.path("modo").asString()).isEqualTo("desligado");
		assertThat(a.path("papel").asString()).isEqualTo("atendimento");
		assertThat(a.path("alertas").isArray()).isTrue();
		assertThat(b.path("apelido").asString()).isEqualTo("Maria - Suporte");
		assertThat(b.path("ultima_mensagem_em").isNull()).isTrue();
		String bruto = d.toString();
		assertThat(bruto).doesNotContain(A_TEL).doesNotContain(tokenDoWebhookDe("atend-a")).doesNotContainIgnoringCase("webhook");
	}

	@org.springframework.beans.factory.annotation.Autowired
	private br.com.confirmia.assistente.numeros.evolution.WebhookDosNumeros webhooks;

	private String tokenDoWebhookDe(String instancia) {
		return webhooks.token(instancia);
	}

	/** CAU5.9.3: a ferramenta conta "aguardando" pela mesma definição única: contato ignorado e bloqueado (mesmo com o nono dígito) não contam. */
	@Test
	void cau5_9_3_estado_numeros_conta_esperando_a_equipe_sem_ignorados_nem_bloqueados() {
		garantirConfig(numA);
		long c = semearConversa(numA, CLI, "Cliente", "ia");
		aguardando(c, "2026-10-16T14:00:00", "pediu humano", 0);
		long ignorada = semearConversa(numA, "5511912340001@s.whatsapp.net", "Ignorada", "ia");
		aguardando(ignorada, "2026-10-16T14:10:00", "pediu humano", 0);
		long bloqueada = semearConversa(numA, "551187654321@s.whatsapp.net", "Bloqueada", "ia");
		aguardando(bloqueada, "2026-10-16T14:20:00", "pediu humano", 0);
		jdbc.sql("INSERT INTO contato_ignorado (numero_id, contato, apelido, criado_em, criado_por) VALUES (?, '5511912340001', 'Ignorada', now(), 'teste')")
				.param(numA).update();
		jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, '5511987654321', 'pediu', now())").param(numA).update();
		var a = numero(ferramenta("estado_numeros"), numA);
		assertThat(textos(a.path("alertas"))).contains("1 conversa(s) aguardando atendente").doesNotContain("3 conversa(s) aguardando atendente");
	}

	@Test
	void ca17_15_os_alertas_na_ordem_do_python() {
		long c = semearConversa(numA, CLI, "Cliente", "ia");
		garantirConfig(numA);
		jdbc.sql("UPDATE numero SET ativo = FALSE, status = 'desconectado' WHERE id = ?").param(numA).update();
		jdbc.sql("UPDATE atendimento_config SET modo = 'sombra', grupo_interno_jid = NULL, horario_json = '{}' WHERE numero_id = ?").param(numA).update();
		aguardando(c, "2026-10-16T14:00:00", "pediu humano", 0);
		long c2 = semearConversa(numA, CLI2, "Outro", "ia");
		aguardando(c2, "2026-10-16T14:10:00", "pediu humano", 0);
		var a = numero(ferramenta("estado_numeros"), numA);
		assertThat(textos(a.path("alertas"))).containsExactly(
				"número inativo", "conexão: desconectado", "sem grupo interno configurado", "sem horário de atendimento",
				"2 conversa(s) aguardando atendente");
		assertThat(a.path("ativo").asBoolean()).isFalse();
		assertThat(a.path("estado_conexao").asString()).isEqualTo("desconectado");
	}

	@Test
	void ca17_15_modo_desligado_nao_gera_alerta_de_grupo_nem_de_horario() {
		garantirConfig(numA);
		var a = numero(ferramenta("estado_numeros"), numA);
		assertThat(a.path("alertas")).isEmpty();
	}

	// ---------- CA17.16 situacao_integracao ----------

	// port: test_spec42_assistente.py::test_ca42_4_situacao_integracao_e_a_mesma_da_rota
	@Test
	void ca17_16_situacao_integracao_e_a_mesma_da_rota_da_13b_e_sem_pedido_a_empresa() {
		var r = ferramentaCom("situacao_integracao", Map.of());
		assertThat(r.erro()).isFalse();
		var rota = ok(get("/integracao"));
		assertThat(r.saida()).isEqualTo(rota);
		assertThat(r.saida().path("provedor").isMissingNode()).isFalse();
	}

	// ---------- CA17.17 pedidos_recentes ----------

	// port: test_spec42_assistente.py::test_ca42_4_pedidos_filtros_limites_e_sem_mensagens_json
	@Test
	void ca17_17_pedidos_filtros_limites_e_sem_mensagens_json() {
		var c = cenario();
		long outra = semearConversa(numB, CLI2, "Outro", "ia");
		pedido(outra, 15, 3, "erro", "timeout", "http_status", null);
		pedido(outra, 60 * 24 * 3, 4);
		var todos = ferramenta("pedidos_recentes");
		assertThat(campo(todos.path("pedidos"), "pedido_id")).containsExactly("ped-0003", "ped-0002", "ped-0001");
		assertThat(todos.toString()).doesNotContain("RESPOSTA-QUE-NAO-PODE-VAZAR").doesNotContain("mensagens_json");
		var primeiro = todos.path("pedidos").get(2);
		assertThat(primeiro.path("mensagem_cliente").asString()).isEqualTo(BOLETO);
		assertThat(primeiro.path("motivo").asString()).isEqualTo("m".repeat(300) + CORTE);
		assertThat(primeiro.propertyNames()).containsExactly("pedido_id", "conversa_id", "numero_id", "modo", "provedor", "transporte", "iniciado_em",
				"concluido_em", "http_status", "duracao_ms", "acao", "erro", "gateway_status", "motivo", "mensagem_cliente");
		assertThat(campo(ferramenta("pedidos_recentes", "so_erros", true).path("pedidos"), "pedido_id")).containsExactly("ped-0003", "ped-0001");
		assertThat(campo(ferramenta("pedidos_recentes", "numero_id", numB).path("pedidos"), "pedido_id")).containsExactly("ped-0003");
		assertThat(campo(ferramenta("pedidos_recentes", "conversa_id", c.conversa()).path("pedidos"), "pedido_id")).containsExactlyInAnyOrder("ped-0002",
				"ped-0001");
		assertThat(ferramenta("pedidos_recentes", "limite", 1).path("pedidos")).hasSize(1);
		var tresDias = ferramenta("pedidos_recentes", "desde", agoraMenos(60 * 24 * 4, true), "ate", agoraMenos(60 * 24 * 2, true));
		assertThat(campo(tresDias.path("pedidos"), "pedido_id")).containsExactly("ped-0004");
	}

	@Test
	void ca17_17_o_periodo_da_saida_tem_19_caracteres_e_o_total_conta_os_pedidos() {
		cenario();
		var d = ferramenta("pedidos_recentes");
		assertThat(d.propertyNames()).containsExactly("periodo", "total", "pedidos");
		assertThat(d.path("periodo").path("desde").asString()).isEqualTo("2026-10-15T14:30:00");
		assertThat(d.path("periodo").path("ate").asString()).isEqualTo("2026-10-16T14:30:00");
		assertThat(d.path("total").asInt()).isEqualTo(2);
	}

	// port: test_spec42_assistente.py::test_ca42_4_pedidos_corta_a_mensagem_do_cliente_em_500
	@Test
	void ca17_17_corta_a_mensagem_do_cliente_em_500() {
		long c = semearConversa(numA, CLI, "Cliente", "ia");
		long m = mensagem(c, "user", "z".repeat(3000), agoraMenos(6, false), null);
		pedido(c, 5, 9, "ultima_msg_cliente_id", m);
		assertThat(ferramenta("pedidos_recentes").path("pedidos").get(0).path("mensagem_cliente").asString()).isEqualTo("z".repeat(500) + CORTE);
	}

	// ---------- CA17.18 config_numero ----------

	// port: test_spec42_assistente.py::test_ca42_4_config_numero_sem_segredos_e_sem_criar_linha
	@Test
	void ca17_18_config_numero_sem_linha_nao_cria_e_com_linha_nao_expoe_grupo_nem_telefone() {
		jdbc.sql("DELETE FROM atendimento_config WHERE numero_id = ?").param(numB).update();
		garantirConfig(numA);
		var antes = contagens();
		var d = ferramenta("config_numero", "numero_id", numB);
		assertThat(d.path("configuracao_gravada").asBoolean()).isFalse();
		assertThat(d.path("apelido").asString()).isEqualTo("Maria - Suporte");
		jdbc.sql("UPDATE atendimento_config SET modo = 'sombra', grupo_interno_jid = '120363000000000000@g.us', comandos_autorizados_json = '[\"a\",\"b\"]' "
				+ "WHERE numero_id = ?").param(numA).update();
		var a = ferramenta("config_numero", "numero_id", numA);
		assertThat(a.path("modo").asString()).isEqualTo("sombra");
		assertThat(a.path("grupo_interno_configurado").asBoolean()).isTrue();
		assertThat(a.path("comandos_autorizados_quantidade").asInt()).isEqualTo(2);
		assertThat(a.has("comandos_autorizados_json")).isFalse();
		assertThat(a.has("grupo_interno_jid")).isFalse();
		assertThat(a.toString()).doesNotContain("120363000000000000").doesNotContain(A_TEL);
		assertThat(a.path("telefone_final").asString()).isEqualTo("..." + A_TEL.substring(A_TEL.length() - 4));
		assertThat(contagens()).isEqualTo(antes);
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config WHERE numero_id = ?").param(numB).query(Long.class).single()).isZero();
	}

	// port: test_spec42_assistente.py::test_ca42_4_config_nao_expoe_coluna_com_cara_de_segredo
	@Test
	void ca17_18_as_colunas_na_ordem_do_schema_e_nenhuma_chave_com_cara_de_segredo() {
		garantirConfig(numA);
		jdbc.sql("UPDATE atendimento_config SET mensagem_transferencia = ? WHERE numero_id = ?").params("t".repeat(3000), numA).update();
		var a = ferramenta("config_numero", "numero_id", numA);
		var esperadas = new ArrayList<>(List.of("numero_id", "apelido", "telefone_final", "estado_conexao", "ativo", "configuracao_gravada"));
		for (var linha : jdbc.sql(
				"SELECT column_name AS name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'atendimento_config' AND column_name <> 'tenant_id' ORDER BY ordinal_position")
				.query().listOfRows()) {
			String nome = (String) linha.get("name");
			if (!List.of("numero_id", "comandos_autorizados_json", "grupo_interno_jid").contains(nome)) {
				esperadas.add(nome);
			}
		}
		esperadas.add("grupo_interno_configurado");
		esperadas.add("comandos_autorizados_quantidade");
		assertThat(a.propertyNames()).containsExactlyElementsOf(esperadas);
		for (String k : a.propertyNames()) {
			assertThat(k).doesNotContainPattern("(?i)token|secret|senha|chave|key|auth");
		}
		assertThat(a.path("mensagem_transferencia").asString()).isEqualTo("t".repeat(1500) + CORTE);
	}

	// ca17_18_comandos_autorizados_json_invalido_da_quantidade_nula: saiu na F1c. A coluna comandos_autorizados_json é jsonb e recusa JSON quebrado.

	// ---------- CA17.19 mensagens_conversa ----------

	// port: test_spec42_assistente.py::test_ca42_4_mensagens_conversa_limite_ordem_e_so_de_atendimento
	@Test
	void ca17_19_mensagens_conversa_limite_ordem_cronologica_e_so_de_atendimento() {
		var c = cenario();
		for (int i = 0; i < 60; i++) {
			mensagem(c.conversa(), "user", "extra " + i, agoraMenos(30 - i / 3, false), null);
		}
		jdbc.sql("INSERT INTO agente (nome, system_prompt, modelo, ativo, criado_em, atualizado_em) VALUES ('ag-17', 'p', 'm', 1, '2026-10-01T00:00:00', "
				+ "'2026-10-01T00:00:00')").update();
		long agente = jdbc.sql("SELECT max(id) FROM agente").query(Long.class).single();
		jdbc.sql("INSERT INTO conversa (numero_id, jid, apelido, tipo_jid, destino_tipo, destino_id, autorizada, criada_em) VALUES (?, "
				+ "'5511977770000@s.whatsapp.net', 'Pessoal', 'individual', 'AGENTE', ?, 1, '2026-10-01T00:00:00')").params(numB, agente).update();
		long pessoal = jdbc.sql("SELECT max(id) FROM conversa").query(Long.class).single();
		var d = ferramenta("mensagens_conversa", "conversa_id", c.conversa());
		assertThat(d.path("total").asInt()).isEqualTo(20);
		var textos = campo(d.path("mensagens"), "texto");
		assertThat(textos.get(19)).isEqualTo("extra 59");
		assertThat(textos.get(0)).isEqualTo("extra 40");
		assertThat(d.path("cliente_telefone_final").asString()).isEqualTo("...0001");
		assertThat(d.propertyNames()).containsExactly("conversa_id", "numero_id", "cliente_telefone_final", "total", "mensagens");
		assertThat(d.path("mensagens").get(0).propertyNames()).containsExactly("id", "autor", "em", "texto", "pedido_id");
		assertThat(ferramenta("mensagens_conversa", "conversa_id", c.conversa(), "limite", 50).path("total").asInt()).isEqualTo(50);
		mensagem(c.conversa(), "user", "w".repeat(5000), agoraMenos(1, false), null);
		var um = ferramenta("mensagens_conversa", "conversa_id", c.conversa(), "limite", 1);
		assertThat(um.path("mensagens").get(0).path("texto").asString()).isEqualTo("w".repeat(2000) + CORTE);
		var r = ferramentaCom("mensagens_conversa", mapa("conversa_id", pessoal));
		assertThat(r.erro()).isTrue();
		assertThat(r.saida().path("erro").asString()).isEqualTo("não existe conversa de atendimento com id " + pessoal);
	}

	@Test
	void ca17_19_o_autor_vira_cliente_ia_ou_atendente() {
		long c = semearConversa(numA, CLI, "Cliente", "ia");
		mensagem(c, "user", "a", agoraMenos(5, false), null);
		mensagem(c, "assistant", "b", agoraMenos(4, false), null);
		mensagem(c, "atendente", "c", agoraMenos(3, false), null);
		assertThat(campo(ferramenta("mensagens_conversa", "conversa_id", c).path("mensagens"), "autor")).containsExactly("cliente", "ia", "atendente");
	}

	// ---------- CA17.20 ler_documento ----------

	// port: test_spec42_assistente.py::test_ca42_4_ler_documento_so_da_lista e test_ca42_4_ler_documento_devolve_o_documento_integro
	@Test
	void ca17_20_cada_nome_da_lista_devolve_o_documento_integro_sem_os_padroes_genericos() throws IOException {
		for (String nome : DOCUMENTOS) {
			var d = ferramenta("ler_documento", "nome", nome);
			assertThat(d.propertyNames()).containsExactly("nome", "conteudo");
			assertThat(d.path("nome").asString()).isEqualTo(nome);
			assertThat(d.path("conteudo").asString()).isEqualTo(lerDocumento(nome)).hasSizeGreaterThan(500);
		}
		assertThat(ferramenta("ler_documento", "nome", "manual-tecnico").path("conteudo").asString()).contains("Bearer com validade");
	}

	@Test
	void ca17_20_fora_da_lista_da_o_erro_legivel_e_nunca_vira_caminho() {
		String msg = "documento fora da lista; use um de manual-tecnico, contrato-gateway-empresa, guia-atendimento";
		for (String ruim : List.of("../.env", "..\\..\\.env", "/etc/passwd", "manual-tecnico.md", "docs/guia", "arquitetura", "contrato-llm-empresa",
				"MANUAL-TECNICO", "manual-tecnico\u0000.md", "C:/Windows/win.ini", "manual-tecnico/../../.env")) {
			var r = ferramentaCom("ler_documento", mapa("nome", ruim));
			assertThat(r.erro()).as(ruim).isTrue();
			assertThat(r.saida().propertyNames()).containsExactly("erro");
			assertThat(r.saida().path("erro").asString()).as(ruim).isEqualTo(msg);
		}
		for (Object ruim : new Object[]{7, List.of("manual-tecnico"), Map.of("a", 1)}) {
			var r = ferramentaCom("ler_documento", mapa("nome", ruim));
			assertThat(r.erro()).as(String.valueOf(ruim)).isTrue();
			assertThat(r.saida().has("erro")).isTrue();
		}
	}

	@Test
	void ca17_20_sem_nome_da_o_erro_de_obrigatorio() {
		var r = ferramentaCom("ler_documento", Map.of());
		assertThat(r.erro()).isTrue();
		assertThat(r.saida().path("erro").asString()).isEqualTo("nome é obrigatório; use um de manual-tecnico, contrato-gateway-empresa, guia-atendimento");
	}

	// port: test_spec42_assistente.py::test_ca42_4_ler_documento_ausente_vira_erro_legivel
	@Test
	void ca17_20_arquivo_ausente_vira_o_documento_nao_esta_disponivel() throws IOException {
		Files.delete(pastaDeDocs().resolve("manual-tecnico.md"));
		var r = ferramentaCom("ler_documento", mapa("nome", "manual-tecnico"));
		assertThat(r.erro()).isTrue();
		assertThat(r.saida().path("erro").asString()).isEqualTo("o documento não está disponível neste servidor");
	}

	@Test
	void ca17_20_arquivo_vazio_devolve_conteudo_vazio_e_acima_de_80000_pontos_de_codigo_corta_com_a_marca() throws IOException {
		Files.write(pastaDeDocs().resolve("guia-atendimento.md"), new byte[0]);
		var vazio = ferramentaCom("ler_documento", mapa("nome", "guia-atendimento"));
		assertThat(vazio.erro()).isFalse();
		assertThat(vazio.saida().path("conteudo").asString()).isEmpty();
		Files.write(pastaDeDocs().resolve("guia-atendimento.md"), pontoDeCodigo(0x1F600).repeat(80_001).getBytes(StandardCharsets.UTF_8));
		var grande = ferramentaCom("ler_documento", mapa("nome", "guia-atendimento"));
		// O Python corta o documento em 80.000 pontos de código, mas o envelope corta a saída inteira em 60.000 (at.py:189-191): o que o modelo
		// recebe é o aviso com os 30.000 primeiros pontos de código do JSON, nunca o documento. O teste de antes esperava o documento cortado,
		// que o Python nunca devolve por esta via (conferido no serializar_saida do oráculo).
		assertThat(grande.erro()).isFalse();
		assertThat(grande.saida().propertyNames()).containsExactly("aviso", "inicio");
		assertThat(grande.saida().path("aviso").asString()).isEqualTo("saída grande demais; cortada");
		String inicio = grande.saida().path("inicio").asString();
		assertThat(inicio.codePointCount(0, inicio.length())).isEqualTo(30_000);
		assertThat(inicio).startsWith("{\"nome\": \"guia-atendimento\", \"conteudo\": \"" + pontoDeCodigo(0x1F600));
	}
	@Test
	@SuppressWarnings("unchecked")
	void ca17_20_a_funcao_corta_o_documento_em_80000_pontos_de_codigo_com_a_marca() throws IOException {
		Files.write(pastaDeDocs().resolve("guia-atendimento.md"), pontoDeCodigo(0x1F600).repeat(80_001).getBytes(StandardCharsets.UTF_8));
		var dados = (Map<String, Object>) ferramentas.lerDocumento(mapa("nome", "guia-atendimento"));
		assertThat(dados.get("conteudo")).isEqualTo(pontoDeCodigo(0x1F600).repeat(80_000) + CORTE);
	}
}
