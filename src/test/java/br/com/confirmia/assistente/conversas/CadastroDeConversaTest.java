package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA06.3 e CA06.4 no PESSOAL: {@code POST /api/conversas} (201 para jid novo, 200 para o que já existia; upsert que
 * mantém {@code criada_em}, {@code tipo_jid} e o apelido antigo quando o novo é nulo; {@code limpar_nome} no apelido) e os
 * erros na ordem do Python (jid, número, destino), com as mensagens de {@code rotas.py:1350-1367}, sem gravar nada. Os
 * erros de MODULO ficam em {@link ConversasNoAtendimentoTest}. Portado de test_api.py (cadastrar), test_volta6.py (destino
 * inativo) e test_painel_api.py.
 */
class CadastroDeConversaTest extends BaseDeConversas {

	private static final String TIPOS = "['AGENTE', 'SERVICO']";

	private MvcResult cadastrar(java.util.Map<String, ?> corpo) {
		return post("/api/conversas", tokenDoDono(), corpo);
	}

	private MvcResult cadastrarBruto(String json) {
		return json("POST", "/api/conversas", tokenDoDono(), json);
	}

	// --- CA06.3 ---

	@Test
	void ca06_3_jid_novo_da_201_com_o_detalhe_e_grava_a_conversa_autorizada_no_numero_principal() {
		var corpo = corpoDeConversa(JID_A);
		var r = cadastrar(corpo);
		var c = ok(r, 201);
		assertThat(chaves(c)).containsExactlyElementsOf(CHAVES_DO_DETALHE);
		assertThat(c.get("jid").asString()).isEqualTo(JID_A);
		assertThat(c.get("numero_id").asLong()).isEqualTo(n1);
		assertThat(c.get("tipo_jid").asString()).isEqualTo("individual");
		assertThat(c.get("autorizada").asBoolean()).isTrue();
		assertThat(c.get("responder_sempre").asBoolean()).isFalse();
		assertThat(c.get("destino_tipo").asString()).isEqualTo("AGENTE");
		assertThat(c.get("destino_nome").asString()).isEqualTo("Agente Teste");
		assertThat(c.get("custo_hoje").asDouble()).isZero();
		var linha = conversaNoBanco(c.get("id").asLong());
		assertThat(linha).containsEntry("criada_em", agoraLocal()).containsEntry("autorizada", 1L)
				.containsEntry("responder_sempre", 0L).containsEntry("contexto_desde_id", 0L);
		assertThat(contarConversas()).isEqualTo(1);
	}

	@Test
	void ca06_3_so_digitos_viram_o_jid_completo_e_o_strip_e_o_do_python_inclusive_nbsp_e_espaco_ideografico() {
		var corpo = corpoDeConversa(" 5521977770000 ");
		assertThat(ok(cadastrar(corpo), 201).get("jid").asString()).isEqualTo("5521977770000@s.whatsapp.net");
		corpo = corpoDeConversa(" 5521977771111　");
		assertThat(ok(cadastrar(corpo), 201).get("jid").asString()).isEqualTo("5521977771111@s.whatsapp.net");
		corpo = corpoDeConversa("5521977772222\n");
		assertThat(ok(cadastrar(corpo), 201).get("jid").asString()).isEqualTo("5521977772222@s.whatsapp.net");
		corpo = corpoDeConversa(" 5521977773333@s.whatsapp.net ");
		assertThat(ok(cadastrar(corpo), 201).get("jid").asString()).isEqualTo("5521977773333@s.whatsapp.net");
		// port: test_cadastrar_conversa_e_normalizar_jid
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {GRUPO_A, "5511-123456@g.us"})
	void ca06_3_jid_de_grupo_grava_tipo_jid_grupo(String grupo) {
		var c = ok(cadastrar(corpoDeConversa(grupo)), 201);
		assertThat(c.get("tipo_jid").asString()).isEqualTo("grupo");
		assertThat(conversaNoBanco(c.get("id").asLong())).containsEntry("tipo_jid", "grupo");
	}

	@Test
	void ca06_3_numero_id_explicito_grava_no_numero_pedido_e_sem_ele_vale_o_principal() {
		long n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		var corpo = corpoDeConversa(JID_A);
		corpo.put("numero_id", n2);
		var c = ok(cadastrar(corpo), 201);
		assertThat(c.get("numero_id").asLong()).isEqualTo(n2);
		assertThat(c.get("numero_apelido").asString()).isEqualTo("Outro Número");
		var padrao = ok(cadastrar(corpoDeConversa(JID_A)), 201);
		assertThat(padrao.get("numero_id").asLong()).isEqualTo(n1);
		assertThat(contarConversas()).isEqualTo(2);
	}

	@Test
	void ca06_3_o_mesmo_numero_e_jid_de_novo_da_200_atualiza_e_mantem_criada_em_tipo_jid_e_o_apelido_antigo() {
		long id = novaConversa(n1, GRUPO_A, 1);
		sql("UPDATE conversa SET apelido = 'Antigo', criada_em = '2026-09-01T00:00:00', tipo_jid = 'grupo', "
				+ "limite_diario_usd = 3.5, ultima_mensagem_em = '2026-10-01T10:00:00', contexto_desde_id = 7, "
				+ "resumo = 'meu resumo', resumo_versao = 4 WHERE id = ?", id);
		long outroAgente = agente("Outro Agente");
		var corpo = mapa("jid", GRUPO_A, "destino_tipo", "AGENTE", "destino_id", outroAgente, "autorizada", true,
				"responder_sempre", true);
		var c = ok(cadastrar(corpo), 200);
		assertThat(c.get("id").asLong()).isEqualTo(id);
		assertThat(c.get("destino_id").asLong()).isEqualTo(outroAgente);
		assertThat(c.get("responder_sempre").asBoolean()).isTrue();
		var linha = conversaNoBanco(id);
		assertThat(linha).containsEntry("apelido", "Antigo").containsEntry("criada_em", "2026-09-01T00:00:00")
				.containsEntry("tipo_jid", "grupo").containsEntry("limite_diario_usd", 3.5)
				.containsEntry("ultima_mensagem_em", "2026-10-01T10:00:00").containsEntry("contexto_desde_id", 7L)
				.containsEntry("resumo", "meu resumo").containsEntry("resumo_versao", 4L);
		assertThat(contarConversas()).isEqualTo(1);
	}

	@Test
	void ca06_3_apelido_novo_substitui_o_antigo_e_nulo_ou_so_lixo_mantem() {
		long id = novaConversa(n1, JID_A, 1);
		sql("UPDATE conversa SET apelido = 'Antigo' WHERE id = ?", id);
		var corpo = corpoDeConversa(JID_A);
		corpo.put("apelido", "Novo");
		assertThat(ok(cadastrar(corpo), 200).get("apelido").asString()).isEqualTo("Novo");
		corpo.put("apelido", null);
		assertThat(ok(cadastrar(corpo), 200).get("apelido").asString()).isEqualTo("Novo");
		corpo.put("apelido", "[]():"); // só lixo vira null e então mantém
		assertThat(ok(cadastrar(corpo), 200).get("apelido").asString()).isEqualTo("Novo");
	}

	@Test
	void ca06_3_conversa_pendente_cadastrada_pelo_painel_vira_autorizada_e_responde_200_mantendo_o_apelido_do_webhook() {
		long id = pendente(n1, JID_A, "Zé");
		var c = ok(cadastrar(corpoDeConversa(JID_A)), 200);
		assertThat(c.get("id").asLong()).isEqualTo(id);
		assertThat(c.get("autorizada").asBoolean()).isTrue();
		assertThat(c.get("apelido").asString()).isEqualTo("Zé");
		assertThat(c.get("destino_tipo").asString()).isEqualTo("AGENTE");
		// port: test_autorizar_pendente_via_post_devolve_200
	}

	@Test
	void ca06_3_o_upsert_grava_a_autorizada_do_corpo_mesmo_quando_false() {
		long id = novaConversa(n1, JID_A, 1);
		var corpo = corpoDeConversa(JID_A);
		corpo.put("autorizada", false);
		var c = ok(cadastrar(corpo), 200);
		assertThat(c.get("autorizada").asBoolean()).isFalse();
		assertThat(conversaNoBanco(id)).containsEntry("autorizada", 0L);
	}

	@Test
	void ca06_3_o_mesmo_jid_em_outro_numero_cria_outra_conversa_sem_tocar_na_primeira() {
		long n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		long a = novaConversa(n1, JID_A, 1);
		sql("UPDATE conversa SET apelido = 'Primeira' WHERE id = ?", a);
		var corpo = corpoDeConversa(JID_A);
		corpo.put("numero_id", n2);
		corpo.put("apelido", "Segunda");
		var c = ok(cadastrar(corpo), 201);
		assertThat(c.get("id").asLong()).isNotEqualTo(a);
		assertThat(conversaNoBanco(a)).containsEntry("apelido", "Primeira").containsEntry("numero_id", n1);
		assertThat(contarConversas()).isEqualTo(2);
	}

	static Stream<Arguments> apelidos() {
		return Stream.of(Arguments.of("  Ana\nMaria  ", "Ana Maria"), Arguments.of("[x]: y", "x y"),
				Arguments.of("Ａｎａ", "Ana"), Arguments.of("a".repeat(80), "a".repeat(60)),
				Arguments.of("a\u0007b", "a b"), Arguments.of("Zé ⚠ 🎉", "Zé ⚠ 🎉"), Arguments.of("a  b", "a b"),
				Arguments.of("Ana (…1234) Bia:", "Ana 1234 Bia"), Arguments.of("ＡＢＣ［ｄ］", "ABC d"),
				Arguments.of("😀".repeat(61), "😀".repeat(60)), Arguments.of("é".repeat(61), "é".repeat(60)),
				Arguments.of("[]():", null), Arguments.of("", null), Arguments.of("   ", null),
				Arguments.of("​", null), Arguments.of("ㅤ", null));
	}

	@ParameterizedTest(name = "apelido {0}")
	@MethodSource("apelidos")
	void ca06_3_apelido_passa_por_limpar_nome(String bruto, String esperado) {
		var corpo = corpoDeConversa(JID_A);
		corpo.put("apelido", bruto);
		var c = ok(cadastrar(corpo), 201);
		if (esperado == null) {
			assertThat(c.get("apelido").isNull()).isTrue();
		}
		else {
			assertThat(c.get("apelido").asString()).isEqualTo(esperado);
		}
	}

	@Test
	void ca06_3_booleanos_do_corpo_so_aceitam_true_e_false() {
		// FI-1, regra 1: texto e número não viram booleano
		var corpo = corpoDeConversa(JID_A);
		corpo.put("autorizada", "yes");
		corpo.put("responder_sempre", 1);
		assertThat(erros(cadastrar(corpo))).containsExactly(
				erro("bool_type", "Input should be a valid boolean", "body", "autorizada"),
				erro("bool_type", "Input should be a valid boolean", "body", "responder_sempre"));
		corpo.put("autorizada", true);
		corpo.put("responder_sempre", true);
		var c = ok(cadastrar(corpo), 201);
		assertThat(c.get("autorizada").asBoolean()).isTrue();
		assertThat(c.get("responder_sempre").asBoolean()).isTrue();
	}

	@Test
	void ca06_3_campos_desconhecidos_do_corpo_sao_ignorados() {
		var corpo = corpoDeConversa(JID_A);
		corpo.put("extra", 5);
		corpo.put("id", 999);
		var c = ok(cadastrar(corpo), 201);
		assertThat(c.get("id").asLong()).isNotEqualTo(999);
	}

	@Test
	void ca06_3_dois_posts_simultaneos_do_mesmo_jid_dao_um_201_e_os_outros_200_e_uma_so_linha() throws Exception {
		var corpo = corpoDeConversa(JID_A);
		String dono = tokenDoDono();
		var tarefas = new ArrayList<java.util.function.Supplier<Integer>>();
		for (int i = 0; i < 8; i++) {
			tarefas.add(() -> status(post("/api/conversas", dono, corpo)));
		}
		var statuses = emParalelo(tarefas);
		assertThat(statuses.stream().filter(s -> s == 201).count()).as(statuses.toString()).isEqualTo(1);
		assertThat(statuses.stream().filter(s -> s == 200).count()).as(statuses.toString()).isEqualTo(7);
		assertThat(contarConversas()).isEqualTo(1);
	}

	@Test
	void ca06_3_jids_diferentes_em_paralelo_dao_todos_201() throws Exception {
		String dono = tokenDoDono();
		var corpo0 = corpoDeConversa("5511900000010@s.whatsapp.net");
		var tarefas = new ArrayList<java.util.function.Supplier<Integer>>();
		for (int i = 0; i < 6; i++) {
			var corpo = new java.util.LinkedHashMap<String, Object>(corpo0);
			corpo.put("jid", "55119000001" + i + "0");
			tarefas.add(() -> status(post("/api/conversas", dono, corpo)));
		}
		assertThat(emParalelo(tarefas)).containsOnly(201);
		assertThat(contarConversas()).isEqualTo(6);
	}

	// --- CA06.4: erros, na ordem do Python ---

	static Stream<String> jidsInvalidos() {
		return Stream.of("", "   ", "abc", "@s.whatsapp.net", "@g.us", "status@broadcast", "123@lid", "abc@s.whatsapp.net",
				"123@s.whatsapp.net@g.us x", "５５２１", "٥٥٢١", "5511-123@G.US", "+5511900000001", "5511 900000001");
	}

	@ParameterizedTest(name = "jid [{0}]")
	@MethodSource("jidsInvalidos")
	void ca06_4_jid_invalido_da_422_com_a_mensagem_do_python_e_nao_grava(String jid) {
		var r = cadastrar(corpoDeConversa(jid));
		espera(r, 422, MSG_JID);
		assertThat(contarConversas()).isZero();
	}

	@Test
	void ca06_4_sem_numero_id_e_sem_principal_da_409_com_a_mensagem_do_env() {
		sql("UPDATE numero SET principal = FALSE");
		var corpo = corpoDeConversa(JID_A);
		espera(cadastrar(corpo), 409, MSG_SEM_PRINCIPAL);
		assertThat(contarConversas()).isZero();
	}

	@Test
	void ca06_4_numero_id_inexistente_da_422_numero_n_nao_existe() {
		var corpo = corpoDeConversa(JID_A);
		corpo.put("numero_id", 987654);
		espera(cadastrar(corpo), 422, "Número 987654 não existe");
		assertThat(contarConversas()).isZero();
	}

	@Test
	void ca06_4_a_ordem_e_jid_depois_numero_depois_destino() {
		// jid ruim + numero ruim + destino ruim: o jid
		var tudo = mapa("jid", "lixo", "numero_id", 987654, "destino_tipo", "XPTO");
		espera(cadastrar(tudo), 422, MSG_JID);
		// numero ruim + destino ruim: o número
		tudo = mapa("jid", JID_A, "numero_id", 987654, "destino_tipo", "XPTO");
		espera(cadastrar(tudo), 422, "Número 987654 não existe");
		// sem principal (409) e destino ruim: o 409 do número vem antes do destino
		sql("UPDATE numero SET principal = FALSE");
		espera(cadastrar(mapa("jid", JID_A, "destino_tipo", "XPTO")), 409, MSG_SEM_PRINCIPAL);
		// jid ruim e sem principal: o jid
		espera(cadastrar(mapa("jid", "lixo", "destino_tipo", "XPTO")), 422, MSG_JID);
	}

	@Test
	void ca06_4_o_corpo_invalido_vem_antes_de_tudo_e_junta_os_erros_numa_lista() {
		var r = cadastrarBruto("{\"jid\": 5, \"destino_tipo\": 7, \"destino_id\": 0, \"numero_id\": 0}");
		assertThat(erros(r)).containsExactly(erro("string_type", "Input should be a valid string", "body", "jid"),
				erro("greater_than_equal", MAIOR_QUE_UM, "body", "numero_id"),
				erro("string_type", "Input should be a valid string", "body", "destino_tipo"),
				erro("greater_than_equal", MAIOR_QUE_UM, "body", "destino_id"));
	}

	@Test
	void ca06_4_campos_obrigatorios_faltando_dao_missing_para_jid_e_destino_tipo() {
		var r = cadastrarBruto("{}");
		assertThat(erros(r)).containsExactly(erro("missing", "Field required", "body", "jid"),
				erro("missing", "Field required", "body", "destino_tipo"));
		assertThat(contarConversas()).isZero();
	}

	@Test
	void ca06_4_tipos_errados_dos_campos_dao_o_type_do_pydantic() {
		destino();
		String base = "\"jid\": \"" + JID_A + "\", \"destino_tipo\": \"AGENTE\", \"destino_id\": 1";
		espera422(cadastrarBruto("{" + base + ", \"autorizada\": null}"), "bool_type", "Input should be a valid boolean",
				"body", "autorizada");
		espera422(cadastrarBruto("{" + base + ", \"autorizada\": \"talvez\"}"), "bool_type",
				"Input should be a valid boolean", "body", "autorizada");
		espera422(cadastrarBruto("{" + base + ", \"responder_sempre\": 2}"), "bool_type",
				"Input should be a valid boolean", "body", "responder_sempre");
		espera422(cadastrarBruto("{" + base + ", \"apelido\": 5}"), "string_type", "Input should be a valid string", "body",
				"apelido");
		espera422(cadastrarBruto("{" + base + ", \"destino_modulo\": 5}"), "string_type", "Input should be a valid string",
				"body", "destino_modulo");
		espera422(cadastrarBruto("{\"jid\": \"" + JID_A + "\", \"destino_tipo\": \"AGENTE\", \"destino_id\": \"x\"}"),
				"int_type", "Input should be a valid integer", "body", "destino_id");
		espera422(cadastrarBruto("{\"jid\": \"" + JID_A + "\", \"destino_tipo\": \"AGENTE\", \"destino_id\": 1.5}"),
				"int_type", "Input should be a valid integer", "body", "destino_id");
		assertThat(contarConversas()).isZero();
	}

	@Test
	void ca06_4_destino_id_enorme_da_422_less_than_equal_e_nunca_500() {
		var r = cadastrarBruto("{\"jid\": \"" + JID_A + "\", \"destino_tipo\": \"AGENTE\", \"destino_id\": 9223372036854775808}");
		espera422(r, "less_than_equal", MENOR_QUE_MAX, "body", "destino_id");
		// port: test_destino_id_enorme_nao_da_500
	}

	// --- os erros de destino ---

	@Test
	void ca06_4_tipo_de_destino_desconhecido_traz_a_lista_do_perfil_no_repr() {
		for (String tipo : new String[]{"XPTO", "agente", "", "MODULO"}) {
			var r = cadastrar(mapa("jid", JID_A, "destino_tipo", tipo, "destino_id", 1));
			espera(r, 422, "Tipo de destino desconhecido: " + tipo + ". Existem: " + TIPOS);
		}
		assertThat(contarConversas()).isZero();
		// port: test_cadastrar_destino_invalido_422
	}

	@Test
	void ca06_4_destino_com_modulo_na_tabela_e_sem_id_e_com_id_inexistente() {
		long agente = agente("A1");
		espera(cadastrar(mapa("jid", JID_A, "destino_tipo", "AGENTE", "destino_id", agente, "destino_modulo", "atendimento")),
				422, "O destino AGENTE não leva módulo");
		espera(cadastrar(mapa("jid", JID_A, "destino_tipo", "SERVICO", "destino_id", 1, "destino_modulo", "x")), 422,
				"O destino SERVICO não leva módulo");
		espera(cadastrar(mapa("jid", JID_A, "destino_tipo", "AGENTE")), 422, "O destino AGENTE precisa do id");
		espera(cadastrar(mapa("jid", JID_A, "destino_tipo", "SERVICO", "destino_id", null)), 422,
				"O destino SERVICO precisa do id");
		espera(cadastrar(mapa("jid", JID_A, "destino_tipo", "AGENTE", "destino_id", 9999)), 422, "AGENTE 9999 não existe");
		espera(cadastrar(mapa("jid", JID_A, "destino_tipo", "SERVICO", "destino_id", 1)), 422, "SERVICO 1 não existe");
		assertThat(contarConversas()).isZero();
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"AGENTE", "SERVICO"})
	void ca06_4_destino_inativo_da_409_com_a_mensagem_e_nada_e_gravado(String tipo) {
		long inativo = tipo.equals("AGENTE") ? agente("Inativo", "p", "m", "[]", 0) : servico("Inativo", "https://servico.exemplo.test/x", "{}", 0, 0);
		var r = cadastrar(mapa("jid", JID_A, "destino_tipo", tipo, "destino_id", inativo));
		espera(r, 409, tipo + " " + inativo + " está inativo: ative-o antes de apontar uma conversa para ele");
		assertThat(contarConversas()).isZero();
		// port: test_post_conversa_com_destino_inativo_409_e_nada_gravado
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"AGENTE", "SERVICO"})
	void ca06_4_pendente_que_recebe_destino_inativo_continua_pendente_com_o_apelido_do_webhook(String tipo) {
		long id = pendente(n1, JID_A, "Zé");
		long inativo = tipo.equals("AGENTE") ? agente("Inativo", "p", "m", "[]", 0) : servico("Inativo", "https://servico.exemplo.test/x", "{}", 0, 0);
		var r = cadastrar(mapa("jid", JID_A, "destino_tipo", tipo, "destino_id", inativo, "apelido", "Outro"));
		assertThat(status(r)).isEqualTo(409);
		assertThat(conversaNoBanco(id)).containsEntry("autorizada", 0L).containsEntry("apelido", "Zé")
				.containsEntry("destino_tipo", null);
		// port: test_post_conversa_pendente_com_destino_inativo_continua_pendente
	}

	@Test
	void ca06_4_servico_com_o_mesmo_id_de_agente_inativo_nao_se_confunde_com_ele() {
		long agente = agente("Inativo", "p", "m", "[]", 0);
		long servico = servico("Ativo");
		sql("UPDATE servico SET id = ? WHERE id = ?", agente, servico);
		var c = ok(cadastrar(mapa("jid", JID_A, "destino_tipo", "SERVICO", "destino_id", agente)), 201);
		assertThat(c.get("destino_nome").asString()).isEqualTo("Ativo");
		// port: test_servico_com_mesmo_id_de_agente_inativo_nao_confunde
	}

	@Test
	void ca06_4_reativar_o_destino_e_cadastrar_de_novo_funciona() {
		long agente = agente("Volta", "p", "m", "[]", 0);
		var corpo = mapa("jid", JID_A, "destino_tipo", "AGENTE", "destino_id", agente);
		assertThat(status(cadastrar(corpo))).isEqualTo(409);
		sql("UPDATE agente SET ativo = TRUE WHERE id = ?", agente);
		assertThat(status(cadastrar(corpo))).isEqualTo(201);
		// port: test_reativar_destino_e_depois_apontar_funciona
	}

	@Test
	void ca06_4_erro_de_regra_nao_grava_auditoria_diferente_do_status_real_e_a_escrita_audita_o_status() {
		cadastrar(mapa("jid", "lixo", "destino_tipo", "AGENTE", "destino_id", 1));
		var l = auditoriaTodas();
		assertThat(l).hasSize(1);
		assertThat(l.getFirst()).containsEntry("metodo", "POST").containsEntry("rota", "/api/conversas")
				.containsEntry("status", 422L);
		assertThat(l.getFirst().get("alvo")).isNull();
	}
}
