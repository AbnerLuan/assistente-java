package br.com.confirmia.assistente.conversas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * O que é próprio do ATENDIMENTO nas rotas da spec 06: o único destino é {@code MODULO} (CA06.4 e CA06.7, com as mensagens
 * de MODULO), {@code destino_nome} é o {@code destino_modulo} (CA06.1), a cascata do apagar leva as tabelas
 * {@code atendimento_*} (CA06.6), nada é migrado mesmo com {@code MEU_NUMERO} configurado e a meta gravada (CA06.11 e D5),
 * o usuário com conversas editar não cadastra nem troca destino (403 {@code master}, CA06.4/CA06.7) e o isolamento por
 * conversa vale com o destino de módulo. Portado de test_spec29_conversas_atendimento.py (CA29.4 a CA29.6).
 */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class ConversasNoAtendimentoTest extends BaseDeConversas {

	private static final String TIPOS = "['MODULO']";
	private static final String MODULOS = "['atendimento']";

	private long modulo(long numeroId, String jid) {
		return novaConversa(numeroId, jid, 1);
	}

	// --- CA06.1 e CA06.2 ---

	@Test
	void ca06_1_destino_nome_e_o_destino_modulo_e_destino_id_e_nulo() {
		long c = modulo(n1, JID_A);
		long pend = pendente(n1, JID_B, "Zé");
		var lista = ok(leitura("/api/conversas"));
		assertThat(lista.size()).isEqualTo(2);
		for (var item : lista) {
			if (item.get("id").asLong() == c) {
				assertThat(chaves(item)).containsExactlyElementsOf(CHAVES_DA_LISTA);
				assertThat(item.get("destino_tipo").asString()).isEqualTo("MODULO");
				assertThat(item.get("destino_modulo").asString()).isEqualTo("atendimento");
				assertThat(item.get("destino_id").isNull()).isTrue();
				assertThat(item.get("destino_nome").asString()).isEqualTo("atendimento");
			}
			else {
				assertThat(item.get("id").asLong()).isEqualTo(pend);
				assertThat(item.get("destino_nome").isNull()).isTrue();
			}
		}
	}

	@Test
	void ca06_2_o_detalhe_no_atendimento_tem_o_formato_da_lista_mais_os_custos() {
		long c = modulo(n1, JID_A);
		uso(JID_A, c, null, "m", 0.5, hoje() + "T09:00:00");
		var d = ok(leitura(url(c)));
		assertThat(chaves(d)).containsExactlyElementsOf(CHAVES_DO_DETALHE);
		assertThat(d.get("destino_nome").asString()).isEqualTo("atendimento");
		assertThat(d.get("custo_hoje").asDouble()).isEqualTo(0.5);
	}

	// --- CA06.3 e CA06.4: cadastro ---

	@Test
	void ca06_3_cadastro_com_modulo_da_201_e_grava_o_modulo_sem_id() {
		var r = post("/api/conversas", tokenDoDono(), mapa("jid", JID_A, "destino_tipo", "MODULO", "destino_modulo", "atendimento"));
		var c = ok(r, 201);
		assertThat(c.get("destino_tipo").asString()).isEqualTo("MODULO");
		assertThat(c.get("destino_modulo").asString()).isEqualTo("atendimento");
		assertThat(c.get("destino_id").isNull()).isTrue();
		assertThat(c.get("destino_nome").asString()).isEqualTo("atendimento");
		assertThat(conversaNoBanco(c.get("id").asLong())).containsEntry("destino_tipo", "MODULO")
			.containsEntry("destino_id", null);
	}

	@Test
	void ca06_3_cadastro_de_pendente_com_modulo_da_200_e_autoriza() {
		long id = pendente(n1, JID_A, "Zé");
		var c = ok(post("/api/conversas", tokenDoDono(), corpoDeConversa(JID_A)), 200);
		assertThat(c.get("id").asLong()).isEqualTo(id);
		assertThat(c.get("autorizada").asBoolean()).isTrue();
		assertThat(c.get("apelido").asString()).isEqualTo("Zé");
	}

	@Test
	void ca06_4_os_erros_de_destino_de_modulo_com_o_repr_do_perfil() {
		String dono = tokenDoDono();
		espera(post("/api/conversas", dono, mapa("jid", JID_A, "destino_tipo", "AGENTE", "destino_id", 1)), 422,
				"Tipo de destino desconhecido: AGENTE. Existem: " + TIPOS);
		espera(post("/api/conversas", dono, mapa("jid", JID_A, "destino_tipo", "modulo", "destino_modulo", "atendimento")), 422,
				"Tipo de destino desconhecido: modulo. Existem: " + TIPOS);
		espera(post("/api/conversas", dono, mapa("jid", JID_A, "destino_tipo", "MODULO", "destino_id", 1, "destino_modulo",
				"atendimento")), 422, "O destino MODULO não leva id: informe só o módulo");
		espera(post("/api/conversas", dono, mapa("jid", JID_A, "destino_tipo", "MODULO", "destino_id", 1)), 422,
				"O destino MODULO não leva id: informe só o módulo");
		espera(post("/api/conversas", dono, mapa("jid", JID_A, "destino_tipo", "MODULO", "destino_modulo", "xpto")), 422,
				"Módulo desconhecido: xpto. Existem: " + MODULOS);
		espera(post("/api/conversas", dono, mapa("jid", JID_A, "destino_tipo", "MODULO", "destino_modulo", "Atendimento")), 422,
				"Módulo desconhecido: Atendimento. Existem: " + MODULOS);
		espera(post("/api/conversas", dono, mapa("jid", JID_A, "destino_tipo", "MODULO")), 422,
				"Módulo desconhecido: None. Existem: " + MODULOS);
		assertThat(contarConversas()).isZero();
	}

	@Test
	void ca06_4_pendente_que_recebe_destino_invalido_continua_pendente() {
		long id = pendente(n1, JID_A, "Zé");
		var r = post("/api/conversas", tokenDoDono(), mapa("jid", JID_A, "destino_tipo", "MODULO", "destino_modulo", "xpto",
				"apelido", "Outro"));
		assertThat(status(r)).isEqualTo(422);
		assertThat(conversaNoBanco(id)).containsEntry("autorizada", 0L).containsEntry("apelido", "Zé")
			.containsEntry("destino_tipo", null);
	}

	@Test
	void ca06_4_o_usuario_com_conversas_editar_recebe_403_master_e_a_contagem_nao_muda_o_dono_passa() {
		String u = usuario("editor", Map.of("conversas", "editar"));
		long antes = contarConversas();
		var corpo = mapa("jid", JID_B, "numero_id", n1, "destino_tipo", "MODULO", "destino_modulo", "atendimento");
		espera(post("/api/conversas", u, corpo), 403, "master");
		assertThat(contarConversas()).isEqualTo(antes);
		assertThat(status(post("/api/conversas", tokenDoDono(), corpo))).isEqualTo(201);
		assertThat(contarConversas()).isEqualTo(antes + 1);
		// port: test_ca29_5_usuario_nao_cadastra_nem_troca_destino_no_atendimento
	}

	// --- CA06.7: destino ---

	@Test
	void ca06_7_o_dono_troca_o_destino_para_o_modulo_e_os_erros_de_modulo_valem() {
		long c = modulo(n1, JID_A);
		String dono = tokenDoDono();
		var ok = ok(put(url(c, "/destino"), dono, mapa("tipo", "MODULO", "modulo", "atendimento")));
		assertThat(ok.get("destino_modulo").asString()).isEqualTo("atendimento");
		espera(put(url(c, "/destino"), dono, mapa("tipo", "MODULO", "modulo", "xpto")), 422,
				"Módulo desconhecido: xpto. Existem: " + MODULOS);
		espera(put(url(c, "/destino"), dono, mapa("tipo", "MODULO", "id", 3, "modulo", "atendimento")), 422,
				"O destino MODULO não leva id: informe só o módulo");
		espera(put(url(c, "/destino"), dono, mapa("tipo", "AGENTE", "id", 3)), 422,
				"Tipo de destino desconhecido: AGENTE. Existem: " + TIPOS);
		assertThat(conversaNoBanco(c)).containsEntry("destino_tipo", "MODULO").containsEntry("destino_modulo", "atendimento");
		// port: test_ca29_5_master_segue_alcancando_no_atendimento
	}

	@Test
	void ca06_7_o_usuario_recebe_403_master_no_destino_e_a_conversa_nao_muda() {
		long c = modulo(n1, JID_A);
		var antes = conversaNoBanco(c);
		String u = usuario("editor", Map.of("conversas", "editar"));
		espera(put(url(c, "/destino"), u, mapa("tipo", "MODULO", "modulo", "atendimento")), 403, "master");
		assertThat(conversaNoBanco(c)).isEqualTo(antes);
	}

	@Test
	void ca06_7_conversa_inexistente_da_404_antes_da_validacao_do_destino_tambem_no_atendimento() {
		espera(put(url(987654, "/destino"), tokenDoDono(), mapa("tipo", "MODULO", "modulo", "xpto")), 404, NAO_ENCONTRADA);
	}

	// --- CA06.5: o usuário com editar alcança as outras escritas ---

	@Test
	void ca06_5_editar_alcanca_as_escritas_que_nao_sao_cadastro_nem_destino() {
		long c = modulo(n1, JID_A);
		String u = usuario("editor", Map.of("conversas", "editar"));
		String base = "/api/conversas/" + c;
		assertThat(status(put(base, u, mapa("apelido", "Cliente A", "autorizada", false, "responder_sempre", true,
				"limite_diario_usd", 1.5)))).isEqualTo(200);
		assertThat(conversaNoBanco(c)).containsEntry("apelido", "Cliente A").containsEntry("autorizada", 0L)
			.containsEntry("responder_sempre", 1L).containsEntry("limite_diario_usd", 1.5);
		assertThat(status(semCorpo("POST", base + "/limpar", u))).isEqualTo(200);
		var fato = post(base + "/fatos", u, mapa("texto", "Prefere e-mail"));
		assertThat(status(fato)).isEqualTo(201);
		assertThat(status(apagar(base + "/fatos/" + corpo(fato).get("id").asLong(), u))).isEqualTo(204);
		assertThat(status(put(base + "/perfil", u, mapa("conteudo_md", "Cliente antigo")))).isEqualTo(200);
		assertThat(status(put(base + "/resumo", u, mapa("resumo", "Falou do pedido")))).isEqualTo(200);
		assertThat(status(apagar(base + "/resumo", u))).isEqualTo(204);
		assertThat(status(apagar(base, u))).isEqualTo(204);
		assertThat(contarConversas()).isZero();
		// port: test_ca29_4_editar_alcanca_as_escritas
	}

	// --- CA06.6: cascata do ATENDIMENTO ---

	@Test
	void ca06_6_apagar_leva_as_tabelas_atendimento_ligadas_pela_cascata_do_schema() {
		long c = modulo(n1, JID_A);
		long outra = modulo(n1, JID_B);
		mensagem(c, "user", "oi");
		sql("INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (?, 'ia', '2026-10-01T09:00:00')", c);
		sql("INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (?, 'ia', '2026-10-01T09:00:00')", outra);
		sql("INSERT INTO atendimento_evento (conversa_id, tipo, origem, criado_em) VALUES (?, 'x', 'teste', '2026-10-01T09:00:00')", c);
		sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em) VALUES ('P1', ?, 'real', '2026-10-01T09:00:00')", c);
		sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em) VALUES ('P2', ?, 'real', '2026-10-01T09:00:00')", outra);
		uso(JID_A, c, null, "m", 1.0, "2026-10-01T09:00:00");
		assertThat(status(apagar(url(c), tokenDoDono()))).isEqualTo(204);
		for (String tabela : new String[] { "atendimento_conversa", "atendimento_evento", "atendimento_pedido", "mensagem" }) {
			assertThat(contar("SELECT count(*) FROM " + tabela + " WHERE conversa_id = " + c)).as(tabela).isZero();
		}
		assertThat(contar("SELECT count(*) FROM atendimento_conversa WHERE conversa_id = " + outra)).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM atendimento_pedido WHERE conversa_id = " + outra)).isEqualTo(1);
		assertThat(contar("SELECT count(*) FROM uso")).as("o uso fica").isEqualTo(1);
	}

	@Test
	void ca06_6_o_usuario_com_editar_apaga_conversa_e_conversa_inexistente_da_404() {
		long c = modulo(n1, JID_A);
		String u = usuario("editor", Map.of("conversas", "editar"));
		espera(apagar(url(987654), u), 404, NAO_ENCONTRADA);
		assertThat(status(apagar(url(c), u))).isEqualTo(204);
	}

	// --- CA06.11: nada é migrado ---

	@Test
	void ca06_11_no_atendimento_nada_e_migrado_mesmo_com_meu_numero_e_a_meta_gravada() {
		long c = modulo(n1, MEU_JID);
		long m = mensagem(c, "assistant", BLOCOS_IMAGEM, null);
		meta("migracao_v1", "2026-09-01T10:00:00");
		meta("migracao_v1_ultimo_id", String.valueOf(m));
		historicoMigrado(MEU_NUMERO, "[{\"role\": \"assistant\", \"content\": \"a\"}]");
		var item = ok(leitura(url(c, "/mensagens"))).get("mensagens").get(0);
		assertThat(item.get("tipo").asString()).isEqualTo("texto");
		assertThat(item.get("texto").asString()).isEqualTo(BLOCOS_IMAGEM);
	}

	@Test
	void ca06_10_a_exibicao_vale_no_atendimento_carimbo_marcador_e_grupo() {
		long g = novaConversa(n1, GRUPO_A, 1);
		mensagem(g, "user", "[segunda-feira, 02/10/2026 10:00] (…1234) Ana: [áudio] a\n  b");
		var m = ok(leitura(url(g, "/mensagens"))).get("mensagens").get(0);
		assertThat(m.get("tipo").asString()).isEqualTo("audio");
		assertThat(m.get("autor").asString()).isEqualTo("Ana");
		assertThat(m.get("texto").asString()).isEqualTo("a\nb");
	}

	// --- CA06.12 a CA06.16: isolamento ---

	@Test
	void ca06_16_isolamento_por_conversa_com_destino_de_modulo_para_o_usuario_com_editar() {
		long a = modulo(n1, JID_A);
		long b = modulo(n1, JID_B);
		fato(a, "fato de A", "manual");
		long fatoB = fato(b, "fato de B", "manual");
		perfilDe(b, "perfil de B");
		sql("UPDATE conversa SET resumo = 'resumo de B' WHERE id = ?", b);
		mensagem(b, "user", "mensagem de B");
		mensagem(a, "user", "mensagem de A");
		uso(JID_B, b, null, "m", 9.0, hoje() + "T09:00:00");
		String u = usuario("editor", Map.of("conversas", "editar"));
		var corpo = new StringBuilder();
		for (String sufixo : new String[] { "", "/fatos", "/perfil", "/resumo", "/mensagens", "/custos" }) {
			corpo.append(texto(obter(url(a, sufixo), u)));
		}
		assertThat(corpo.toString()).doesNotContain("de B").doesNotContain("9.0");
		assertThat(corpo.toString()).contains("fato de A").contains("mensagem de A");
		espera(apagar(url(a, "/fatos/" + fatoB), u), 404, "Fato não encontrado nesta conversa");
		assertThat(contar("SELECT count(*) FROM fato WHERE conversa_id = " + b)).isEqualTo(1);
		// port: test_ca29_6_isolamento_por_conversa
	}

	@Test
	void ca06_17_custos_e_admins_so_do_dono_no_atendimento_e_o_custo_da_conversa_segue_conversas_ver() {
		long c = modulo(n1, JID_A);
		String ver = usuario("ver", Map.of("conversas", "ver"));
		assertThat(status(obter(url(c, "/custos"), ver))).isEqualTo(200);
		espera(obter("/api/custos", ver), 403, "custos");
		espera(obter("/api/admins", ver), 403, "admins_whatsapp");
		assertThat(status(obter("/api/custos", tokenDoDono()))).isEqualTo(200);
	}
}
