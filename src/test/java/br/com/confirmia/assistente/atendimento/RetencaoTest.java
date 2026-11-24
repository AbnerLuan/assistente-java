package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CA12.19: retenção diária e exclusão por titular (retencao.py:405-540), com o Clock em 2026-11-20 04:00. Padrões 180 dias
 * (mensagens) e 90 dias (pedidos, comandos e lotes), 30 dias (envios do painel). O que tem exatamente o prazo fica.
 */
@Timeout(240)
class RetencaoTest extends BaseDoAtendimento {

	private static final LocalDateTime AGORA = LocalDateTime.of(2026, 11, 20, 4, 0, 0);

	private static String iso(LocalDateTime t) {
		return t.withNano(0).toString().length() == 16 ? t + ":00" : t.toString();
	}

	private long n(Map<String, ?> r, String chave) {
		return ((Number) r.get(chave)).longValue();
	}

	private long mensagem(long conversaId, String criadoEm) {
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, (SELECT jid FROM conversa WHERE id = ?), "
				+ "'user', 'oi', ?)").params(conversaId, conversaId, criadoEm).update();
		return jdbc.sql("SELECT max(id) FROM mensagem").query(Long.class).single();
	}

	private List<Long> ids(String tabela, String coluna, long valor) {
		return jdbc.sql("SELECT id FROM " + tabela + " WHERE " + coluna + " = ? ORDER BY id").param(valor).query(Long.class).list();
	}

	private long pedido(long conversaId, String pedidoId, String concluidoEm, Long ultimaMsg) {
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em, "
				+ "concluido_em) VALUES (?, ?, 'sombra', ?, ?, '2020-01-01T00:00:00', ?)").params(pedidoId, conversaId, ultimaMsg, ultimaMsg, concluidoEm)
				.update();
		return jdbc.sql("SELECT max(id) FROM atendimento_pedido").query(Long.class).single();
	}

	private void comandoDoColaborador(String waMsgId, String concluidoEm) {
		jdbc.sql("INSERT INTO atendimento_comando (numero_id, wa_msg_id, jid, remetente, origem, tipo, criado_em, concluido_em) VALUES "
				+ "(?, ?, ?, 'x', 'autorizado', 'texto', '2020-01-01T00:00:00', ?)").params(numA, waMsgId, CLI, concluidoEm).update();
	}

	private void envioPainel(String chave, long conversaId, String estado, Long mensagemId, String criadoEm) {
		jdbc.sql("INSERT INTO atendimento_envio_painel (chave, conversa_id, numero_id, texto_sha256, login, estado, mensagem_id, criado_em) "
				+ "VALUES (?, ?, ?, 'h', 'tec', ?, ?, ?)").params(chave, conversaId, numA, estado, mensagemId, criadoEm).update();
	}

	private long lote(String chave, String estado, String encerradoEm, long numeroId) {
		jdbc.sql("INSERT INTO atendimento_envio_lote (chave, numero_id, texto, intervalo_min_s, intervalo_max_s, janela_inicio, janela_fim, "
				+ "estado, login, aceite_em, criado_em, atualizado_em, encerrado_em) VALUES (?, ?, 't', 1, 2, '08:00', '18:00', ?, 'tec', "
				+ "'2020-01-01T00:00:00', '2020-01-01T00:00:00', '2020-01-01T00:00:00', ?)").params(chave, numeroId, estado, encerradoEm).update();
		return jdbc.sql("SELECT max(id) FROM atendimento_envio_lote").query(Long.class).single();
	}

	private void item(long loteId, String telefone, String jid) {
		jdbc.sql("INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, atualizado_em) VALUES (?, 1, ?, ?, 'pendente', "
				+ "'2020-01-01T00:00:00')").params(loteId, telefone, jid).update();
	}

	// ---------------- expurgar ----------------

	// port: test_spec08_retencao_titular.py::test_ca08_4_fronteira_exata_das_mensagens / test_ca08_4_padrao_de_180_dias_na_fronteira
	@Test
	void ca12_19_mensagens_com_mais_de_180_dias_saem_e_o_prazo_exato_fica() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		LocalDateTime limite = AGORA.minusDays(180);
		long antiga = mensagem(c, iso(limite.minusSeconds(1)));
		long muitoAntiga = mensagem(c, "2001-01-01T00:00:00");
		long fronteira = mensagem(c, iso(limite));
		long depois = mensagem(c, iso(limite.plusSeconds(1)));
		long hoje = mensagem(c, iso(AGORA));
		Map<String, ?> r = retencao.expurgar(AGORA);
		assertThat(n(r, "mensagens")).isEqualTo(2);
		assertThat(ids("mensagem", "conversa_id", c)).containsExactly(fronteira, depois, hoje).doesNotContain(antiga, muitoAntiga);
		assertThat(PostgresDeTeste.chavesEstrangeirasSemValidar()).isEmpty();
	}

	// port: test_spec08_retencao_titular.py::test_ca08_4_so_conversas_modulo_atendimento
	@Test
	void ca12_19_so_as_conversas_do_atendimento_as_de_outro_destino_ficam() {
		relogio.definir(AGORA);
		String antigo = "2020-01-01T00:00:00";
		long atend = semearConversa(numA, CLI, "Maria", "ia");
		long agente = conversa(numA, CLI2, "individual", 1, "AGENTE", agenteAtivo(), 0, null);
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (?, ?, "
				+ "'individual', 'MODULO', 'outro_modulo', 1, '2020-01-01T00:00:00')").params(numB, CLI2).update();
		long outroModulo = conversaId(numB, CLI2);
		long pendente = conversa(numB, CLI3, "individual", 0, null, null, 0, null);
		long mAtend = mensagem(atend, antigo);
		long mAgente = mensagem(agente, antigo);
		long mOutro = mensagem(outroModulo, antigo);
		long mPend = mensagem(pendente, antigo);
		Map<String, ?> r = retencao.expurgar(AGORA);
		assertThat(n(r, "mensagens")).isEqualTo(1);
		assertThat(ids("mensagem", "conversa_id", atend)).isEmpty();
		assertThat(ids("mensagem", "conversa_id", agente)).containsExactly(mAgente);
		assertThat(ids("mensagem", "conversa_id", outroModulo)).containsExactly(mOutro);
		assertThat(ids("mensagem", "conversa_id", pendente)).containsExactly(mPend);
		assertThat(mAtend).isNotNull();
	}

	@Test
	void ca12_19_mensagem_sem_data_nao_e_apagada() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, ?, 'user', 'sem data', NULL)")
				.params(c, CLI).update();
		assertThat(n(retencao.expurgar(AGORA), "mensagens")).isZero();
	}

	// port: test_spec08_retencao_titular.py::test_ca08_4_pedidos_so_concluidos_e_antes_do_limite (90 dias)
	@Test
	void ca12_19_pedidos_concluidos_ha_mais_de_90_dias_saem_o_exato_e_o_em_aberto_ficam() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		LocalDateTime limite = AGORA.minusDays(90);
		long velho = pedido(c, "p-velho", iso(limite.minusSeconds(1)), null);
		long fronteira = pedido(c, "p-fronteira", iso(limite), null);
		long recente = pedido(c, "p-recente", iso(AGORA), null);
		long aberto = pedido(c, "p-aberto", null, null);
		Map<String, ?> r = retencao.expurgar(AGORA);
		assertThat(n(r, "pedidos")).isEqualTo(1);
		assertThat(n(r, "mensagens")).isZero();
		assertThat(n(r, "comandos")).isZero();
		assertThat(n(r, "envios_painel")).isZero();
		assertThat(n(r, "envios_em_massa")).isZero();
		assertThat(ids("atendimento_pedido", "conversa_id", c)).containsExactly(fronteira, recente, aberto).doesNotContain(velho);
	}

	@Test
	void ca12_19_o_retorno_traz_as_cinco_contagens_com_os_nomes_do_python() {
		Map<String, ?> r = retencao.expurgar(AGORA);
		assertThat(r.keySet()).containsExactlyInAnyOrder("mensagens", "pedidos", "comandos", "envios_painel", "envios_em_massa");
		for (String k : r.keySet()) {
			assertThat(n(r, k)).isZero();
		}
	}

	// port: test_spec08_retencao_titular.py::test_ca08_4_mensagem_apagada_vira_null_no_pedido_que_fica
	@Test
	void ca12_19_a_mensagem_apagada_vira_null_no_pedido_que_fica_e_a_fk_continua_integra() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		long velha = mensagem(c, "2020-01-01T00:00:00");
		long nova = mensagem(c, iso(AGORA));
		long p = pedido(c, "p1", iso(AGORA), velha);
		long p2 = pedido(c, "p2", iso(AGORA), nova);
		retencao.expurgar(AGORA);
		var l = jdbc.sql("SELECT * FROM atendimento_pedido WHERE id = ?").param(p).query().singleRow();
		assertThat(l.get("ultima_msg_cliente_id")).isNull();
		assertThat(l.get("novas_a_partir_de_id")).isNull();
		assertThat(num(jdbc.sql("SELECT ultima_msg_cliente_id FROM atendimento_pedido WHERE id = ?").param(p2).query().singleRow()
				.get("ultima_msg_cliente_id"))).isEqualTo(nova);
		assertThat(PostgresDeTeste.chavesEstrangeirasSemValidar()).isEmpty();
	}

	@Test
	void ca12_19_comandos_do_colaborador_concluidos_ha_mais_de_90_dias_saem_e_o_em_aberto_fica() {
		relogio.definir(AGORA);
		LocalDateTime limite = AGORA.minusDays(90);
		comandoDoColaborador("c-velho", iso(limite.minusSeconds(1)));
		comandoDoColaborador("c-fronteira", iso(limite));
		comandoDoColaborador("c-aberto", null);
		Map<String, ?> r = retencao.expurgar(AGORA);
		assertThat(n(r, "comandos")).isEqualTo(1);
		assertThat(jdbc.sql("SELECT wa_msg_id FROM atendimento_comando ORDER BY wa_msg_id").query(String.class).list())
				.containsExactly("c-aberto", "c-fronteira");
	}

	@Test
	void ca12_19_envios_do_painel_incertos_ou_sem_mensagem_ha_mais_de_30_dias_saem_o_enviado_com_mensagem_fica() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		long m = mensagem(c, iso(AGORA));
		LocalDateTime limite = AGORA.minusDays(30);
		envioPainel("incerto-velho", c, "incerto", m, iso(limite.minusSeconds(1)));
		envioPainel("incerto-fronteira", c, "incerto", m, iso(limite));
		envioPainel("sem-mensagem-velho", c, "enviado", null, iso(limite.minusDays(10)));
		envioPainel("enviado-velho-com-mensagem", c, "enviado", m, iso(limite.minusDays(400)));
		envioPainel("enviando-velho-com-mensagem", c, "enviando", m, iso(limite.minusDays(400)));
		Map<String, ?> r = retencao.expurgar(AGORA);
		assertThat(n(r, "envios_painel")).isEqualTo(2);
		assertThat(jdbc.sql("SELECT chave FROM atendimento_envio_painel ORDER BY chave").query(String.class).list())
				.containsExactly("enviado-velho-com-mensagem", "enviando-velho-com-mensagem", "incerto-fronteira");
	}

	@Test
	void ca12_19_lotes_encerrados_ha_mais_de_90_dias_saem_com_os_itens_os_abertos_e_o_exato_ficam() {
		relogio.definir(AGORA);
		LocalDateTime limite = AGORA.minusDays(90);
		long velho = lote("l-velho", "concluido", iso(limite.minusSeconds(1)), numA);
		long cancelado = lote("l-cancelado", "cancelado", iso(limite.minusDays(5)), numA);
		long fronteira = lote("l-fronteira", "concluido", iso(limite), numA);
		long andamento = lote("l-andamento", "em_andamento", null, numA);
		long pausado = lote("l-pausado", "pausado", "2001-01-01T00:00:00", numA);
		for (long l : new long[]{velho, cancelado, fronteira, andamento, pausado}) {
			item(l, CLI_TEL, CLI);
		}
		Map<String, ?> r = retencao.expurgar(AGORA);
		assertThat(n(r, "envios_em_massa")).isEqualTo(2);
		assertThat(jdbc.sql("SELECT chave FROM atendimento_envio_lote ORDER BY chave").query(String.class).list())
				.containsExactly("l-andamento", "l-fronteira", "l-pausado");
		assertThat(contar("atendimento_envio_item", "")).as("itens saem em cascata").isEqualTo(3);
	}

	// port: test_spec08_retencao_titular.py::test_ca08_4_outro_numero_recente_intacto_e_eventos_uso_mantidos
	@Test
	void ca12_19_eventos_estado_uso_e_conversa_ficam_so_as_mensagens_saem() {
		relogio.definir(AGORA);
		long a = semearConversa(numA, CLI, "Maria", "ia");
		long b = semearConversa(numB, CLI, "Maria", "ia");
		mensagem(a, "2020-01-01T00:00:00");
		var recentes = List.of(mensagem(b, iso(AGORA.minusDays(1))), mensagem(b, iso(AGORA)));
		semearEvento(a, "estado_alterado", "ia", "humano", "ia", "{\"motivo\": \"x\"}", "2020-01-01T00:00:00");
		semearEvento(b, "estado_alterado", "ia", "humano", "ia", "{\"motivo\": \"x\"}", "2020-01-01T00:00:00");
		jdbc.sql("INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em, conversa_id) VALUES (?, 'm', 'atendimento_sombra', 0.1, "
				+ "'2020-01-01T00:00:00', ?)").params(CLI, a).update();
		retencao.expurgar(AGORA);
		assertThat(ids("mensagem", "conversa_id", a)).isEmpty();
		assertThat(ids("mensagem", "conversa_id", b)).containsExactlyElementsOf(recentes);
		assertThat(contar("atendimento_evento", "")).isEqualTo(2);
		assertThat(contar("atendimento_conversa", "")).isEqualTo(2);
		assertThat(contar("uso", "")).isEqualTo(1);
		assertThat(conversaId(numA, CLI)).isEqualTo(a);
	}

	// port: test_spec08_retencao_titular.py::test_ca08_4_banco_vazio_e_segunda_rodada
	@Test
	void ca12_19_banco_vazio_e_segunda_rodada_dao_zero() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		mensagem(c, "2001-01-01T00:00:00");
		assertThat(n(retencao.expurgar(AGORA), "mensagens")).isEqualTo(1);
		Map<String, ?> r = retencao.expurgar(AGORA);
		for (String k : r.keySet()) {
			assertThat(n(r, k)).isZero();
		}
	}

	@Test
	void ca12_19_o_expurgo_roda_com_o_momento_dado_e_nao_com_o_relogio_da_maquina() {
		relogio.definir(LocalDateTime.of(2026, 10, 12, 10, 0));
		long c = semearConversa(numA, CLI, "Maria", "ia");
		mensagem(c, "2026-05-23T04:00:00");
		assertThat(n(retencao.expurgar(AGORA), "mensagens")).as("181 dias antes de 20/11").isEqualTo(1);
	}

	// ---------------- apagar_titular ----------------

	private long[] cenario() {
		long alvo = semearConversa(numA, CLI, "Maria", "ia");
		long outroNumero = semearConversa(numB, CLI, "Maria", "ia");
		long vizinho = semearConversa(numA, CLI2, "Pedro", "ia");
		for (long c : new long[]{alvo, outroNumero, vizinho}) {
			long m1 = mensagem(c, iso(AGORA));
			jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (?, (SELECT jid FROM conversa WHERE id = ?), "
					+ "'atendente', 'resposta', ?)").params(c, c, iso(AGORA)).update();
			pedido(c, "ped-" + c, iso(AGORA), m1);
			semearEvento(c, "estado_alterado", "ia", "humano", "ia", "{\"motivo\": \"x\"}", "2020-01-01T00:00:00");
			jdbc.sql("INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em, conversa_id) VALUES ((SELECT jid FROM conversa WHERE id = ?), "
					+ "'m', 'atendimento_sombra', 0.1, '2020-01-01T00:00:00', ?)").params(c, c).update();
		}
		semearMensagem(alvo, "assistant", "mais uma", iso(AGORA));
		pedido(alvo, "ped-aberto", null, null);
		semearEvento(alvo, "estado", null, null, "ia", "{}", "2020-01-01T00:00:00");
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, conversa_id, enviada_em) VALUES (?, 'BOT-QA08-1', ?, '2020-01-01T00:00:00')")
				.params(numA, alvo).update();
		return new long[]{alvo, outroNumero, vizinho};
	}

	private long contarDe(String tabela, long conversaId) {
		return jdbc.sql("SELECT count(*) FROM " + tabela + " WHERE conversa_id = ?").param(conversaId).query(Long.class).single();
	}

	// port: test_spec08_retencao_titular.py::test_ca08_5_apaga_so_aquele_numero_e_jid
	@Test
	void ca12_19_apagar_titular_devolve_as_contagens_e_so_apaga_aquele_numero_e_jid() {
		long[] c = cenario();
		var antesB = new long[]{contarDe("mensagem", c[1]), contarDe("atendimento_pedido", c[1]), contarDe("atendimento_evento", c[1])};
		Map<String, ?> r = retencao.apagarTitular(numA, CLI);
		assertThat(n(r, "conversas")).isEqualTo(1);
		assertThat(n(r, "mensagens")).isEqualTo(3);
		assertThat(n(r, "pedidos")).isEqualTo(2);
		assertThat(n(r, "eventos")).isEqualTo(2);
		assertThat(n(r, "uso_anonimizado")).isEqualTo(1);
		assertThat(n(r, "assistente_fios")).isZero();
		assertThat(r.keySet()).containsExactlyInAnyOrder("conversas", "mensagens", "pedidos", "eventos", "uso_anonimizado", "assistente_fios");
		assertThat(conversaId(numA, CLI)).isNull();
		assertThat(contarDe("mensagem", c[0]) + contarDe("atendimento_pedido", c[0]) + contarDe("atendimento_evento", c[0])
				+ contarDe("atendimento_conversa", c[0])).isZero();
		assertThat(new long[]{contarDe("mensagem", c[1]), contarDe("atendimento_pedido", c[1]), contarDe("atendimento_evento", c[1])}).isEqualTo(antesB);
		assertThat(conversaId(numB, CLI)).isEqualTo(c[1]);
		assertThat(conversaId(numA, CLI2)).isEqualTo(c[2]);
		assertThat(contar("mensagem", "conteudo = 'oi' AND conversa_id = ?", c[0])).isZero();
		assertThat(PostgresDeTeste.chavesEstrangeirasSemValidar()).isEmpty();
	}

	// port: test_spec08_retencao_titular.py::test_ca08_5_uso_vira_apagado_e_outros_usos_intactos
	@Test
	void ca12_19_uso_vira_apagado_e_os_outros_usos_ficam_com_o_jid() {
		long[] c = cenario();
		jdbc.sql("INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em, conversa_id) VALUES (?, 'm', 'resposta', 0.1, '2020-01-01T00:00:00', ?)")
				.params(CLI, c[0]).update();
		assertThat(n(retencao.apagarTitular(numA, CLI), "uso_anonimizado")).isEqualTo(2);
		assertThat(jdbc.sql("SELECT jid FROM uso WHERE conversa_id = ?").param(c[0]).query(String.class).list()).containsExactly("(apagado)", "(apagado)");
		assertThat(jdbc.sql("SELECT jid FROM uso WHERE conversa_id = ?").param(c[1]).query(String.class).list()).containsExactly(CLI);
		assertThat(jdbc.sql("SELECT jid FROM uso WHERE conversa_id = ?").param(c[2]).query(String.class).list()).containsExactly(CLI2);
	}

	// port: test_spec08_retencao_titular.py::test_ca08_5_bloqueio_e_mantido_e_mensagem_enviada_perde_a_conversa
	@Test
	void ca12_19_o_bloqueio_e_mantido_e_mensagem_enviada_perde_a_conversa() {
		cenario();
		bloqueios.bloquear(numA, CLI, "pediu para não ser atendido");
		retencao.apagarTitular(numA, CLI);
		assertThat(bloqueios.bloqueado(numA, CLI)).isTrue();
		var enviada = jdbc.sql("SELECT * FROM mensagem_enviada WHERE wa_msg_id = 'BOT-QA08-1'").query().listOfRows();
		assertThat(enviada.isEmpty() || enviada.getFirst().get("conversa_id") == null).isTrue();
		assertThat(PostgresDeTeste.chavesEstrangeirasSemValidar()).isEmpty();
	}

	// port: test_spec08_retencao_titular.py::test_ca08_5_segunda_chamada_zerada_e_jid_inexistente / test_ca08_5_apagar_titular_direto_sem_conversa
	@Test
	void ca12_19_segunda_chamada_e_titular_sem_conversa_dao_zeros() {
		cenario();
		retencao.apagarTitular(numA, CLI);
		for (Map<String, ?> r : List.of(retencao.apagarTitular(numA, CLI), retencao.apagarTitular(numA, "5500000000000" + SUFIXO),
				retencao.apagarTitular(999_999L, CLI))) {
			for (String k : List.of("conversas", "mensagens", "pedidos", "eventos", "uso_anonimizado", "assistente_fios")) {
				assertThat(n(r, k)).as(k).isZero();
			}
		}
	}

	// port: test_spec08_retencao_titular.py::test_ca08_5_exclusoes_simultaneas_contam_uma_vez
	@Test
	void ca12_19_exclusoes_simultaneas_contam_uma_vez_so() {
		cenario();
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			tarefas.add(() -> retencao.apagarTitular(numA, CLI));
		}
		var rs = emParalelo(tarefas);
		long conversas = 0, mensagens = 0;
		for (Object o : rs) {
			@SuppressWarnings("unchecked")
			Map<String, ?> r = (Map<String, ?>) o;
			conversas += n(r, "conversas");
			mensagens += n(r, "mensagens");
		}
		assertThat(conversas).isEqualTo(1);
		assertThat(mensagens).isEqualTo(3);
	}

	// port: test_spec08_retencao_titular.py::test_ca08_5_cliente_volta_a_escrever_depois_da_exclusao
	@Test
	void ca12_19_o_cliente_volta_a_escrever_e_a_conversa_nova_nasce_sem_resto_do_historico() {
		long[] c = cenario();
		retencao.apagarTitular(numA, CLI);
		clienteDiz("oi de novo");
		esperarMensagens(numA, CLI, 1);
		long nova = conversaId(numA, CLI);
		assertThat(nova).isNotEqualTo(c[0]);
		assertThat(contarDe("mensagem", nova)).isEqualTo(1);
		assertThat(contarDe("atendimento_pedido", nova)).isZero();
	}

	@Test
	void ca12_19_apagar_titular_apaga_os_itens_de_lote_do_numero_com_as_duas_formas_do_telefone_e_so_do_numero() {
		long loteA = lote("lA", "em_andamento", null, numA);
		long loteB = lote("lB", "em_andamento", null, numB);
		jdbc.sql("INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, jid, estado, atualizado_em) VALUES (?, 1, '5542999990001', NULL, "
				+ "'pendente', '2026-10-01T00:00:00'), (?, 2, '554299990001', NULL, 'pendente', '2026-10-01T00:00:00'), (?, 3, '5542999990002', NULL, 'pendente', '2026-10-01T00:00:00'), "
				+ "(?, 4, '5542999990001', NULL, 'pendente', '2026-10-01T00:00:00')").params(loteA, loteA, loteA, loteB).update();
		retencao.apagarTitular(numA, CLI);
		assertThat(jdbc.sql("SELECT telefone FROM atendimento_envio_item WHERE lote_id = ?").param(loteA).query(String.class).list())
				.containsExactly("5542999990002");
		assertThat(contar("atendimento_envio_item", "lote_id = ?", loteB)).as("o lote de outro número fica").isEqualTo(1);
	}

	// ---- fios da assistente técnica (spec 42, CA42.17) ----

	private void fio(String fioId, String texto, String fontes) {
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, fontes_json, criado_em) VALUES (?, NULL, "
				+ "'tec', 'user', ?, NULL, '2026-11-20T04:00:00'), (?, NULL, 'tec', 'assistant', 'resposta', ?, '2026-11-20T04:00:00')")
				.params(fioId, texto, fioId, fontes).update();
	}

	private static String fonte(long conversaId) {
		return "[{\"ferramenta\":\"mensagens_conversa\",\"argumentos\":{\"conversa_id\":" + conversaId + "}}]";
	}

	private List<String> fiosQueRestam() {
		return jdbc.sql("SELECT DISTINCT fio_id FROM assistente_tecnica_mensagem ORDER BY fio_id").query(String.class).list();
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_apaga_o_fio_que_cita_o_conversa_id_do_titular / _conta_fios_e_nao_mensagens
	@Test
	void ca12_19_fio_que_cita_o_conversa_id_sai_inteiro_e_a_contagem_e_de_fios() {
		long alvo = semearConversa(numA, CLI, "Maria", "ia");
		fio("citado", "pergunta", fonte(alvo));
		fio("neutro", "pergunta", "[{\"ferramenta\":\"estado_numeros\",\"argumentos\":{}}]");
		fio("misto", "x", "[{\"ferramenta\":\"estado_numeros\",\"argumentos\":{}},{\"ferramenta\":\"m\",\"argumentos\":{\"conversa_id\":" + alvo + "}}]");
		jdbc.sql(
				"INSERT INTO assistente_tecnica_mensagem (fio_id, login, papel, texto, criado_em) VALUES ('citado', 'tec', 'user', 'mais', '2026-10-01T00:00:00')")
				.update();
		Map<String, ?> r = retencao.apagarTitular(numA, CLI);
		assertThat(n(r, "assistente_fios")).isEqualTo(2);
		assertThat(fiosQueRestam()).containsExactly("neutro");
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_conversa_id_parecido_1_vs_12_fica / _conversa_id_booleano_nao_e_o_id_1
	@Test
	void ca12_19_conversa_id_parecido_texto_ou_true_nao_conta_e_o_de_outro_titular_fica() {
		long alvo = semearConversa(numA, CLI, "Maria", "ia");
		long outro = semearConversa(numA, CLI2, "Pedro", "ia");
		fio("do_titular", "x", fonte(alvo));
		fio("parecido", "x", fonte(alvo * 10 + 2));
		fio("string", "x", "[{\"ferramenta\":\"x\",\"argumentos\":{\"conversa_id\":\"" + alvo + "\"}}]");
		fio("bool", "x", "[{\"argumentos\":{\"conversa_id\":true}}]");
		fio("de_outro", "x", fonte(outro));
		assertThat(n(retencao.apagarTitular(numA, CLI), "assistente_fios")).isEqualTo(1);
		assertThat(fiosQueRestam()).containsExactly("bool", "de_outro", "parecido", "string");
		assertThat(conversaId(numA, CLI2)).isEqualTo(outro);
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_apaga_o_fio_cujo_texto_tem_o_telefone_em_varios_formatos
	@Test
	void ca12_19_fio_com_o_telefone_em_varios_formatos_sai_e_o_telefone_colado_em_outro_digito_fica() {
		semearConversa(numA, CLI, "Maria", "ia");
		fio("cru", "o cliente 5542999990001 reclamou", null);
		fio("mais", "numero +5542999990001 sem resposta", null);
		fio("formatado", "ligar para +55 (42) 99999-0001 hoje", null);
		fio("pontos", "55.42.99999.0001", null);
		fio("sem_nono", "jid 554299990001 sem o nono digito", null);
		fio("jid", "5542999990001@s.whatsapp.net falhou", null);
		fio("nbsp", "tel 55\u00a042\u00a099999\u00a00001", null);
		fio("tabs", "tel 55\t42\t99999\t0001", null);
		fio("vizinho", "pedido 12 +55 (42) 99999-0001", null);
		fio("outro", "cliente 5542999990002 e 554299990002", null);
		fio("parecido", "cliente 5542999990011", null);
		fio("maior", "protocolo 15542999990001 e 55429999900019", null);
		fio("sem_numero", "falha 502 no gateway as 12:30", null);
		Map<String, ?> r = retencao.apagarTitular(numA, CLI);
		assertThat(fiosQueRestam()).containsExactly("maior", "outro", "parecido", "sem_numero");
		assertThat(n(r, "assistente_fios")).isEqualTo(9);
	}

	@Test
	void ca12_19_o_telefone_na_resposta_do_assistente_tambem_conta() {
		semearConversa(numA, CLI, "Maria", "ia");
		fio("na_resposta", "sem telefone", null);
		jdbc.sql("UPDATE assistente_tecnica_mensagem SET texto = 'o cliente 5542999990001 está sem sinal' WHERE papel = 'assistant'").update();
		assertThat(n(retencao.apagarTitular(numA, CLI), "assistente_fios")).isEqualTo(1);
		assertThat(fiosQueRestam()).isEmpty();
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_telefone_so_no_numero_sem_conversa_tambem_apaga_os_fios
	@Test
	void ca12_19_titular_sem_conversa_neste_numero_ainda_apaga_os_fios_do_telefone() {
		fio("sem_conversa", "cliente 5542999990001", null);
		Map<String, ?> r = retencao.apagarTitular(numA, CLI);
		assertThat(n(r, "assistente_fios")).isEqualTo(1);
		assertThat(n(r, "conversas")).isZero();
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_jid_que_nao_e_telefone_cai_no_texto_exato
	@Test
	void ca12_19_jid_que_nao_e_telefone_cai_no_texto_exato() {
		String grupo = "120363000000000009@g.us";
		semearConversa(numA, grupo, "Grupo", "ia");
		fio("grupo", "o grupo " + grupo + " caiu", null);
		fio("outro", "o grupo 120363000000000002@g.us caiu", null);
		assertThat(n(retencao.apagarTitular(numA, grupo), "assistente_fios")).isEqualTo(1);
		assertThat(fiosQueRestam()).containsExactly("outro");
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_fontes_json_malformado_ou_estranho_nao_derruba
	@Test
	void ca12_19_fontes_json_malformado_ou_estranho_nao_derruba_e_nao_conta() {
		long alvo = semearConversa(numA, CLI, "Maria", "ia");
		// JSON quebrado e vazio saíram (a coluna json do PostgreSQL só guarda JSON válido, F1c); ficam os válidos de forma estranha
		String[] estranhos = {"null", "5", "\"texto\"", "{\"argumentos\": {\"conversa_id\": 1}}", "[[1,2],[3]]",
				"[1, 2, null, \"x\"]", "[{\"argumentos\": [1]}]", "[{\"argumentos\": null}]", "[{}]",
				"[{\"ferramenta\": \"ação ✓\", \"argumentos\": {\"conversa_id\": null}}]",
				"[{\"argumentos\": {\"conversa_id\": " + "9".repeat(40) + "}}]",
				"[".repeat(5000) + "]".repeat(5000)};
		for (int i = 0; i < estranhos.length; i++) {
			fio("estranho" + i, "sem telefone", estranhos[i]);
		}
		fio("cita", "x", fonte(alvo));
		Map<String, ?> r = retencao.apagarTitular(numA, CLI);
		assertThat(n(r, "assistente_fios")).isEqualTo(1);
		assertThat(fiosQueRestam()).hasSize(estranhos.length);
		assertThat(fiosQueRestam()).doesNotContain("cita");
	}

	@Test
	void ca12_19_texto_com_caracteres_estranhos_e_fontes_nulas_nao_derrubam() {
		semearConversa(numA, CLI, "Maria", "ia");
		fio("nulo", "sem telefone 😀 ação", null);
		fio("nul", "\u0001 5542999990001 \u0001", null);
		assertThat(n(retencao.apagarTitular(numA, CLI), "assistente_fios")).isEqualTo(1);
		assertThat(fiosQueRestam()).containsExactly("nulo");
	}

	@Test
	void ca12_19_apagar_titular_sem_nada_na_tabela_de_fios_nao_quebra() {
		semearConversa(numA, CLI, "Maria", "ia");
		assertThat(n(retencao.apagarTitular(numA, CLI), "assistente_fios")).isZero();
	}
}
