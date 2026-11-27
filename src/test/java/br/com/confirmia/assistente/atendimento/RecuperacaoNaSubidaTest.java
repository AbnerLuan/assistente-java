package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA12.35, CA12.37 e CA12.36 (batimento): a recuperação na subida (agendador.py:134-291). Portes de test_spec06_ia_respondendo.py
 * (ca06_16, subida_*, queda_longa_*, batimento) e test_spec05 (ca05_12). {@code reiniciar} é o {@code _reiniciar} do Python.
 */
@Timeout(240)
class RecuperacaoNaSubidaTest extends BaseDoAgendador {

	/** A subida: por padrão um deploy (batimento de agora); foraMin = minutos fora do ar; null = sem batimento. */
	private int reiniciar(Double foraMin) {
		estadoDoAgendador.zerar();
		if (foraMin == null) {
			jdbc.sql("DELETE FROM meta WHERE chave = 'atendimento_vivo_em'").update();
		}
		else {
			String vivo = LocalDateTime.parse(agora()).minusSeconds(Math.round(foraMin * 60)).toString();
			agendador.bater(vivo.length() == 16 ? vivo + ":00" : vivo);
		}
		return agendador.recuperarInterrompidos();
	}

	private int reiniciar() {
		return reiniciar(0.0);
	}

	private String vivoEm() {
		return jdbc.sql("SELECT valor FROM meta WHERE chave = 'atendimento_vivo_em'").query(String.class).optional().orElse(null);
	}

	private long respondidoSemEnvio(String jid, String acao, String pedidoId) {
		long c = conversaId(numA, jid);
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ?").param(c).query(Long.class).single();
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, iniciado_em, concluido_em, acao, "
				+ "mensagens_json, motivo) VALUES (?, ?, 'real', ?, ?, ?, ?, ?, ?)")
				.params(pedidoId, c, ultima, agora(), agora(), acao, "responder".equals(acao) ? "[\"resposta perdida\"]" : null,
						"transferir".equals(acao) ? "cancelamento" : null)
				.update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		return c;
	}

	private long abertoReal(String jid, String pedidoId) {
		long c = conversaId(numA, jid);
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ?").param(c).query(Long.class).single();
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em, "
				+ "provedor, transporte) VALUES (?, ?, 'real', ?, ?, ?, 'empresa', 'sincrono')").params(pedidoId, c, ultima, ultima, agora())
				.update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		return c;
	}

	private Object responderEm(long c) {
		return linhaDe(c).get("responder_em");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_16_reinicio_com_a_ultima_do_cliente_sai_um_pedido_novo
	@ParameterizedTest
	@ValueSource(strings = {"responder", "transferir"})
	void ca12_35_resposta_sem_envio_concluida_ha_pouco_com_a_ultima_do_cliente_vira_interrompido_e_sai_um_pedido_novo(String acao) {
		ligar("ia_primeiro");
		cliente("oi");
		long c = respondidoSemEnvio(CLI, acao, "caiu");
		assertThat(reiniciar()).isEqualTo(1);
		var p = pedidoUnico();
		assertThat(p.get("descartada_motivo")).isEqualTo("interrompido");
		assertThat(num(p.get("enviadas"))).isZero();
		assertThat(responderEm(c)).isEqualTo(agora());
		empresa.responder("responder", Map.of("mensagens", List.of("resposta nova")));
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).containsExactly("resposta nova");
		var ps = pedidos();
		assertThat(ps.get(0).get("pedido_id")).isNotEqualTo(ps.get(1).get("pedido_id"));
		assertThat(reiniciar()).isZero();
		vencer(60);
		assertThat(pedidosNovos()).isZero();
		assertThat(enviadasAo(CLI)).containsExactly("resposta nova");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_16_reinicio_depois_do_envio_nao_duplica
	@Test
	void ca12_37_reinicio_depois_do_envio_nao_duplica() {
		ligar("ia_primeiro");
		cicloCom("oi");
		assertThat(enviadasAo(CLI)).hasSize(1);
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), convA()).update();
		assertThat(reiniciar()).isZero();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(pedidos()).hasSize(1);
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_16_reinicio_com_o_atendente_por_ultimo_nao_pede
	@Test
	void ca12_35_reinicio_com_o_atendente_por_ultimo_nao_pede() {
		ligar("ia_primeiro");
		cliente("oi");
		long c = respondidoSemEnvio(CLI, "responder", "caiu");
		atendente("já respondi");
		reiniciar();
		assertThat(pedidos().getFirst().get("descartada_motivo")).isEqualTo("interrompido");
		assertThat(responderEm(c)).isNull();
		vencer(60);
		assertThat(pedidosNovos()).isZero();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_16_reinicio_com_pedido_real_em_aberto
	@Test
	void ca12_35_reinicio_com_pedido_real_em_aberto_vira_interrompido_e_sai_um_novo() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		abertoReal(CLI, "aberto");
		assertThat(reiniciar()).isEqualTo(1);
		assertThat(pedidos().getFirst().get("erro")).isEqualTo("interrompido");
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_spec06_ia_respondendo.py::test_recuperacao_nao_refaz_resposta_antiga, test_subida_respondido_nao_enviado_pela_conclusao
	@ParameterizedTest
	@CsvSource({"9,true", "11,false"})
	void ca12_35_resposta_sem_envio_so_e_refeita_se_concluiu_ha_ate_10_min(int concluidoMin, boolean refaz) {
		ligar("ia_primeiro");
		cliente("oi");
		long c = respondidoSemEnvio(CLI, "responder", "caiu");
		relogio.avancar(Duration.ofMinutes(concluidoMin));
		reiniciar();
		assertThat(pedidos().getFirst().get("descartada_motivo")).isEqualTo("interrompido");
		assertThat(responderEm(c) != null).isEqualTo(refaz);
		if (!refaz) {
			assertThat(pedidosNovos()).isZero();
		}
	}

	// port: test_spec06_ia_respondendo.py::test_recuperacao_com_envio_comecado_nao_refaz
	@Test
	void ca12_35_enviando_vira_interrompido_no_envio_e_nunca_e_refeito_com_o_warning() {
		ligar("ia_primeiro");
		cliente("oi");
		long c = respondidoSemEnvio(CLI, "responder", "caiu");
		jdbc.sql("UPDATE atendimento_pedido SET descartada_motivo = 'enviando'").update();
		assertThat(reiniciar()).isEqualTo(1);
		assertThat(pedidos().getFirst().get("descartada_motivo")).isEqualTo("interrompido_no_envio");
		assertThat(responderEm(c)).isNull();
		vencer(60);
		assertThat(pedidosNovos()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(log.tem("WARNING", "Atendimento: 1 pedido(s) interrompido(s) no meio do envio ao cliente: não serão refeitos")).isTrue();
	}

	// port: test_spec06_ia_respondendo.py::test_subida_com_agendado_e_cliente_antigo_nao_pede
	@Test
	void ca12_35_agendado_real_vencido_ha_mais_de_10_min_cai_e_a_proxima_mensagem_agenda() {
		ligar("ia_primeiro");
		cliente("oi");
		long c = convA();
		relogio.avancar(Duration.ofMinutes(11));
		assertThat(responderEm(c)).isNotNull();
		reiniciar();
		assertThat(responderEm(c)).isNull();
		assertThat(log.tem("INFO", "Atendimento: conversa " + c
				+ " com pedido agendado vencido há mais de 10 min (bot fora do ar): não pede (a próxima mensagem do cliente agenda)")).isTrue();
		assertThat(pedidosNovos()).isZero();
		assertThat(envios()).isEmpty();
		cicloCom("e aí?");
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_spec06_ia_respondendo.py::test_subida_com_agendado_e_cliente_recente_pede, test_subida_responder_em_vencido
	@ParameterizedTest
	@CsvSource({"9,true", "10,true", "11,false"})
	void ca12_35_responder_em_real_vencido_ha_ate_10_min_fica_e_depois_cai(int vencidoMin, boolean mantem) {
		ligar("ia_primeiro");
		cliente("oi");
		long c = convA();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		relogio.avancar(Duration.ofMinutes(vencidoMin));
		reiniciar();
		assertThat(responderEm(c) != null).isEqualTo(mantem);
		assertThat(pedidosNovos()).isEqualTo(mantem ? 1 : 0);
	}

	// port: test_spec06_ia_respondendo.py::test_subida_com_pedido_em_aberto_e_cliente_antigo_nao_refaz, test_subida_pedido_aberto_pelo_inicio
	@ParameterizedTest
	@CsvSource({"11,true", "15,true", "16,false", "180,false"})
	void ca12_35_pedido_real_aberto_so_e_refeito_se_comecou_ha_ate_15_min(int iniciadoMin, boolean refaz) {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		long c = abertoReal(CLI, "aberto");
		relogio.avancar(Duration.ofMinutes(iniciadoMin));
		reiniciar();
		assertThat(pedidos().getFirst().get("erro")).isEqualTo("interrompido");
		assertThat(responderEm(c) != null).isEqualTo(refaz);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(refaz ? 1 : 0);
	}

	// port: test_spec06_ia_respondendo.py::test_subida_pedido_aberto_sombra_antigo_refaz, test_subida_no_sombra_mantem_o_agendado_antigo, test_queda_longa_no_sombra_sem_mudanca
	@Test
	void ca12_35_o_sombra_aberto_e_o_agendado_sombra_sao_sempre_reagendados_mesmo_em_queda_longa() {
		ligarSombra();
		cliente("oi");
		vencer();
		long c = convA();
		semearPedidoAbertoSombra(c);
		relogio.avancar(Duration.ofHours(2));
		reiniciar(null);
		assertThat(pedidos().getFirst().get("erro")).isEqualTo("interrompido");
		assertThat(responderEm(c)).isNotNull();
		assertThat(pedidosNovos()).isEqualTo(1);
		assertThat(envios()).isEmpty();
	}

	private void semearPedidoAbertoSombra(long c) {
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ?").param(c).query(Long.class).single();
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em) "
				+ "VALUES ('aberto-sombra', ?, 'sombra', ?, ?, ?)").params(c, ultima, ultima, agora()).update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
	}

	// port: test_spec06_ia_respondendo.py::test_subida_responder_em_no_futuro_mantem, test_queda_curta_no_meio_da_carencia_longa_responde
	@Test
	void ca12_35_responder_em_no_futuro_fica_quando_a_queda_e_curta() {
		ligar("humano_primeiro", "carencia_s", 1800);
		cliente("oi");
		long c = convA();
		var agendado = responderEm(c);
		relogio.avancar(Duration.ofMinutes(11));
		reiniciar(0.5);
		assertThat(responderEm(c)).isEqualTo(agendado);
		relogio.avancar(Duration.ofMinutes(19));
		assertThat(pedidosNovos()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_spec06_ia_respondendo.py::test_queda_longa_com_responder_em_no_futuro_nao_responde_por_cima
	@Test
	void ca12_35_queda_longa_derruba_ate_o_agendado_no_futuro_e_a_proxima_mensagem_agenda() {
		ligar("humano_primeiro", "carencia_s", 1800);
		cliente("oi");
		long c = convA();
		relogio.avancar(Duration.ofMinutes(28));
		reiniciar(23.0);
		assertThat(responderEm(c)).isNull();
		relogio.avancar(Duration.ofMinutes(5));
		assertThat(pedidosNovos()).isZero();
		assertThat(envios()).isEmpty();
		cliente("?");
		assertThat(responderEm(c)).isNotNull();
	}

	// port: test_spec06_ia_respondendo.py::test_queda_longa_ia_primeiro_de_9_min_sem_batimento_de_11, test_sem_batimento_conta_como_queda_longa
	@Test
	void ca12_35_sem_batimento_ou_com_batimento_antigo_e_queda_longa_e_o_batimento_e_regravado() {
		ligar("humano_primeiro", "carencia_s", 1800);
		cliente("oi");
		long c = convA();
		reiniciar(null);
		assertThat(responderEm(c)).isNull();
		assertThat(vivoEm()).isEqualTo(agora());
		cliente("de novo");
		relogio.avancar(Duration.ofMinutes(9));
		reiniciar(11.0);
		assertThat(responderEm(c)).isNull();
		assertThat(pedidosNovos()).isZero();
	}

	// port: test_spec06_ia_respondendo.py::test_borda_de_10_min_fora
	@ParameterizedTest
	@CsvSource({"600,true", "601,false"})
	void ca12_35_a_borda_de_10_min_fora_do_ar(int foraSegundos, boolean mantem) {
		ligar("humano_primeiro", "carencia_s", 1800);
		cliente("oi");
		long c = convA();
		relogio.avancar(Duration.ofMinutes(12));
		reiniciar(foraSegundos / 60.0);
		assertThat(responderEm(c) != null).isEqualTo(mantem);
	}

	// port: test_spec06_ia_respondendo.py::test_queda_longa_nao_refaz_pedido_aberto_nem_respondido
	@Test
	void ca12_35_queda_longa_nao_refaz_pedido_aberto_nem_respondido_e_loga_o_resumo() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		long c = abertoReal(CLI, "aberto");
		clienteEm("atend-a", numA, CLI2, "outro");
		long c2 = respondidoSemEnvio(CLI2, "responder", "caiu-2");
		relogio.avancar(Duration.ofMinutes(1));
		String vivoAntes = LocalDateTime.parse(agora()).minusMinutes(12).toString() + ":00";
		reiniciar(12.0);
		assertThat(responderEm(c)).isNull();
		assertThat(responderEm(c2)).isNull();
		assertThat(pedidosDe(c).getFirst().get("erro")).isEqualTo("interrompido");
		assertThat(pedidosDe(c2).getFirst().get("descartada_motivo")).isEqualTo("interrompido");
		assertThat(log.tem("INFO", "Atendimento: bot fora do ar desde ")).isTrue();
		assertThat(log.tem("INFO",
				"(mais de 10 min): 0 agendado(s) descartado(s), 1 pedido(s) em aberto e 1 respondido(s) sem envio não refeitos nos modos com IA")).isTrue();
		assertThat(log.tem("INFO", "Atendimento: pedido " + pedidosDe(c).getFirst().get("id") + " em aberto desde ")).isTrue();
		vencer(60);
		assertThat(pedidosNovos()).isZero();
		assertThat(vivoAntes).isNotNull();
	}

	// port: test_spec06_ia_respondendo.py::test_batimento_nao_escreve_a_cada_ciclo
	@Test
	void ca12_27_o_batimento_grava_no_primeiro_ciclo_e_depois_no_maximo_a_cada_30_s() {
		estadoDoAgendador.zerar();
		jdbc.sql("DELETE FROM meta WHERE chave = 'atendimento_vivo_em'").update();
		String primeiro = null;
		for (int i = 0; i < 14; i++) {
			agendador.baterSePreciso();
			if (i == 0) {
				primeiro = vivoEm();
				assertThat(primeiro).isEqualTo(agora());
			}
			relogio.avancar(Duration.ofSeconds(2));
		}
		assertThat(vivoEm()).as("28 s depois: ainda o primeiro").isEqualTo(primeiro);
		relogio.avancar(Duration.ofSeconds(2));
		agendador.baterSePreciso();
		assertThat(vivoEm()).isEqualTo(agora());
		assertThat(estadoDoAgendador.ultimoBatimento()).isEqualTo(agora());
	}

	// port: test_spec06_ia_respondendo.py::test_encerrar_grava_o_batimento (o encerrar grava; a recuperação seguinte mantém o agendado)
	@Test
	void ca12_36_encerrar_grava_o_batimento_e_a_subida_seguinte_mantem_o_agendado() {
		jdbc.sql("DELETE FROM meta WHERE chave = 'atendimento_vivo_em'").update();
		agendador.encerrar();
		assertThat(vivoEm()).isEqualTo(agora());
		ligar("humano_primeiro", "carencia_s", 1800);
		cliente("oi");
		long c = convA();
		relogio.avancar(Duration.ofMinutes(5));
		estadoDoAgendador.zerar();
		agendador.recuperarInterrompidos();
		assertThat(responderEm(c)).isNotNull();
	}

	// ---------------- transferências e marcas (agendador.py:106-170, 187-228) ----------------

	// port: test_qa_spec07_volta1.py::test_recuperacao_transferencia_sem_envio_e_aplicada_sem_mensagem
	@Test
	void ca12_35_transferencia_sem_envio_e_aplicada_sem_mensagem_se_nada_mudou_e_avisada_uma_vez() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		ligar("ia_primeiro");
		cliente("quero cancelar");
		long c = respondidoSemEnvio(CLI, "transferir", "caiu-t");
		// Queda longa (sem batimento), como o _reiniciar(fora_min=None) do Python: num deploy (batimento recente) o pedido é refeito.
		reiniciar(null);
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("motivo_transferencia")).isEqualTo("cancelamento");
		// Como o Python: a queda longa ainda grava o evento "sistema" de retomada dos realertas depois da transferência.
		assertThat(eventos(c)).anyMatch(e -> "ia".equals(e.get("origem")) && "humano".equals(e.get("para")));
		assertThat(envios().stream().filter(e -> CLI.equals(e.number())).toList()).as("sem mensagem ao cliente").isEmpty();
		assertThat(agendador.avisarRecuperadas()).isEqualTo(1);
		assertThat(envios().stream().filter(e -> GRUPO_INTERNO.equals(e.number())).toList()).hasSize(1);
		assertThat(agendador.avisarRecuperadas()).isZero();
		assertThat(envios().stream().filter(e -> GRUPO_INTERNO.equals(e.number())).toList()).hasSize(1);
	}

	private void guardarResumo(String pedidoId) {
		jdbc.sql("UPDATE atendimento_pedido SET motivo = 'pre_agendamento', proximo_passo_json = ? WHERE pedido_id = ?")
				.params("{\"nome\": \"Maria\", \"procedimento\": \"limpeza de pele\", \"preferencia_horario\": \"terça\"}", pedidoId).update();
	}

	@Test
	void vp_queda_depois_do_envio_e_antes_da_transferencia_aplica_o_resumo_do_pedido_como_sistema_e_avisa_com_ele() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		ligar("ia_primeiro");
		cliente("quero marcar uma limpeza de pele");
		long c = respondidoSemEnvio(CLI, "transferir", "caiu-vp");
		guardarResumo("caiu-vp");
		jdbc.sql("UPDATE atendimento_pedido SET descartada_motivo = 'enviando'").update();
		reiniciar();
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("pre_agendamento");
		assertThat(eventos(c)).as("origem sistema, como a transferência com resumo")
				.anyMatch(e -> "sistema".equals(e.get("origem")) && "humano".equals(e.get("para")));
		assertThat(jdbc.sql("SELECT procedimento FROM proximo_passo WHERE conversa_id = ?").param(c).query(String.class).list())
				.containsExactly("limpeza de pele");
		assertThat(envios().stream().filter(e -> CLI.equals(e.number())).toList()).isEmpty();
		assertThat(agendador.avisarRecuperadas()).isEqualTo(1);
		assertThat(envios().stream().filter(e -> GRUPO_INTERNO.equals(e.number())).map(e -> e.text()).toList().getFirst())
				.contains("Quer marcar: limpeza de pele").contains("Nome: Maria");
	}

	@Test
	void vp_transferencia_sem_envio_com_resumo_guardado_tambem_grava_o_resumo() {
		ligar("ia_primeiro");
		cliente("quero marcar uma limpeza de pele");
		long c = respondidoSemEnvio(CLI, "transferir", "caiu-vp2");
		guardarResumo("caiu-vp2");
		reiniciar(null);
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(eventos(c)).anyMatch(e -> "sistema".equals(e.get("origem")) && "humano".equals(e.get("para")));
		assertThat(jdbc.sql("SELECT count(*) FROM proximo_passo WHERE conversa_id = ?").param(c).query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void ca12_35_transferencia_sem_envio_nao_vale_se_o_cliente_escreveu_depois() {
		ligar("ia_primeiro");
		cliente("quero cancelar");
		long c = respondidoSemEnvio(CLI, "transferir", "caiu-t");
		cliente("alô?");
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		reiniciar();
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		assertThat(agendador.avisarRecuperadas()).isZero();
	}

	// port: test_qa_spec07_volta1.py::test_recuperacao_marca_enviando_* (pedido e automática)
	@Test
	void ca12_35_a_marca_enviando_do_pedido_e_aplicada_como_transferencia_sem_reenviar() {
		ligar("ia_primeiro");
		cliente("quero cancelar");
		long c = respondidoSemEnvio(CLI, "transferir", "caiu-t");
		jdbc.sql("UPDATE atendimento_pedido SET descartada_motivo = 'enviando'").update();
		reiniciar();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(pedidos().getFirst().get("descartada_motivo")).isEqualTo("interrompido_no_envio");
		assertThat(envios()).isEmpty();
		assertThat(log.tem("WARNING", "Atendimento: 1 transferência(s) interrompida(s) no envio da mensagem ao cliente: aplicadas na subida, sem reenviar"))
				.isTrue();
	}

	@Test
	void ca12_35_a_marca_da_automatica_e_aplicada_do_sistema_ou_desmarcada_se_nao_da() {
		ligar("ia_primeiro");
		cliente("oi");
		long c = convA();
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = 'enviando:muitos_turnos' WHERE conversa_id = ?").param(c).update();
		reiniciar();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("motivo_transferencia")).isEqualTo("muitos_turnos");
		assertThat(eventos(c).getLast().get("origem")).isEqualTo("sistema");
		assertThat(envios()).isEmpty();
		// agora não dá (já é humano): desmarca
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = 'enviando:erro_ia' WHERE conversa_id = ?").param(c).update();
		reiniciar();
		assertThat(linhaDe(c).get("motivo_transferencia")).isNull();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_12_laco_real_recupera_antes_do_primeiro_ciclo (a ordem)
	@Test
	void ca12_35_o_log_resumo_dos_pedidos_interrompidos_na_ultima_execucao() {
		ligarSombra();
		cliente("oi");
		long c = convA();
		semearPedidoAbertoSombra(c);
		reiniciar();
		assertThat(log.tem("WARNING",
				"Atendimento: 1 pedido(s) ao endpoint interrompido(s) na última execução (0 já respondido(s), sem envio); serão refeitos se o cliente ainda espera"))
				.isTrue();
	}

	// ---------------- test_qa_spec06_volta3.py: bordas e reinícios repetidos ----------------

	private void ate(int segundosTotal, int passo, int... reinicios) {
		int andou = 0;
		while (andou < segundosTotal) {
			relogio.avancar(Duration.ofSeconds(passo));
			andou += passo;
			for (int r : reinicios) {
				if (r == andou) {
					reiniciar();
				}
			}
			rodarAgendador();
		}
	}

	// port: test_qa_spec06_volta3.py::test_qa_v3_varios_deploys_rapidos_na_carencia_de_30_min
	@Test
	void ca12_35_varios_deploys_rapidos_na_carencia_de_30_min_respondem_uma_vez_so() {
		ligar("humano_primeiro", "carencia_s", 1800);
		cliente("oi");
		ate(29 * 60, 60, 5 * 60, 11 * 60, 20 * 60, 29 * 60);
		assertThat(envios()).isEmpty();
		assertThat(empresa.quantos()).isZero();
		ate(60, 60);
		assertThat(enviadasAo(CLI)).hasSize(1);
		ate(30 * 60, 60, 5 * 60, 15 * 60);
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(empresa.quantos()).isEqualTo(1);
	}

	// port: test_qa_spec06_volta3.py::test_qa_v3_deploy_logo_depois_de_a_carencia_vencer
	@Test
	void ca12_35_deploy_logo_depois_de_a_carencia_vencer_responde() {
		ligar("humano_primeiro", "carencia_s", 1800);
		cliente("oi");
		relogio.avancar(Duration.ofSeconds(1801));
		reiniciar();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_volta3.py::test_qa_v3_fora_do_ar_atravessando_o_vencimento_da_carencia
	@ParameterizedTest
	@CsvSource({"9,true", "10,true", "11,false"})
	void ca12_35_fora_do_ar_atravessando_o_vencimento_da_carencia(int foraMin, boolean sai) {
		ligar("humano_primeiro", "carencia_s", 1200);
		cliente("oi");
		ate(19 * 60, 60);
		relogio.avancar(Duration.ofMinutes(1 + foraMin));
		reiniciar();
		rodarAgendador();
		assertThat(enviadasAo(CLI).size() == 1).isEqualTo(sai);
	}

	// port: test_qa_spec06_volta3.py::test_qa_v3_borda_do_agendado_vencido
	@ParameterizedTest
	@CsvSource({"600,true", "601,false"})
	void ca12_35_borda_do_agendado_vencido_em_segundos(int vencidoS, boolean fica) {
		ligar("ia_primeiro");
		cliente("oi");
		long c = convA();
		var agendado = responderEm(c);
		relogio.avancar(Duration.ofSeconds(8 + vencidoS));
		reiniciar();
		assertThat(agendado.equals(responderEm(c))).isEqualTo(fica);
		rodarAgendador();
		assertThat(enviadasAo(CLI).size() == 1).isEqualTo(fica);
	}

	// port: test_qa_spec06_volta3.py::test_qa_v3_borda_do_pedido_em_aberto
	@ParameterizedTest
	@CsvSource({"900,true", "901,false"})
	void ca12_35_borda_do_pedido_em_aberto_em_segundos(int haS, boolean refeito) {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		long c = abertoReal(CLI, "aberto");
		relogio.avancar(Duration.ofSeconds(haS));
		reiniciar();
		rodarAgendador();
		assertThat(enviadasAo(CLI).size() == 1).isEqualTo(refeito);
		assertThat(pedidosDe(c).getFirst().get("erro")).isEqualTo("interrompido");
	}

	// port: test_qa_spec06_volta3.py::test_qa_v3_borda_do_respondido_nao_enviado
	@ParameterizedTest
	@CsvSource({"600,true", "601,false"})
	void ca12_35_borda_do_respondido_nao_enviado_em_segundos(int haS, boolean refeito) {
		ligar("ia_primeiro");
		cliente("oi");
		long c = respondidoSemEnvio(CLI, "responder", "caiu");
		relogio.avancar(Duration.ofSeconds(haS));
		reiniciar();
		rodarAgendador();
		assertThat(enviadasAo(CLI).size() == 1).isEqualTo(refeito);
		assertThat(enviadasAo(CLI)).doesNotContain("resposta perdida");
		assertThat(pedidosDe(c).getFirst().get("descartada_motivo")).isEqualTo("interrompido");
	}

	// port: test_qa_spec06_volta3.py::test_qa_v3_dois_reinicios_seguidos_uma_resposta
	@Test
	void ca12_37_dois_reinicios_seguidos_dao_uma_resposta_so() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		abertoReal(CLI, "aberto");
		relogio.avancar(Duration.ofMinutes(3));
		reiniciar();
		reiniciar();
		rodarAgendador();
		ate(30 * 60, 300, 600, 1200);
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_volta3.py::test_qa_v3_reagendado_na_subida_e_caiu_de_novo_por_11_min
	@Test
	void ca12_35_reagendado_na_subida_e_caiu_de_novo_por_11_min_nao_responde() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		long c = abertoReal(CLI, "aberto");
		relogio.avancar(Duration.ofMinutes(2));
		reiniciar();
		assertThat(responderEm(c)).isNotNull();
		relogio.avancar(Duration.ofMinutes(11));
		reiniciar();
		assertThat(responderEm(c)).isNull();
		rodarAgendador();
		assertThat(envios()).isEmpty();
	}

	// port: test_qa_spec06_volta3.py::test_qa_v3_pedido_aberto_antigo_e_mensagem_nova_do_cliente
	@Test
	void ca12_35_pedido_aberto_antigo_e_mensagem_nova_do_cliente_saem_numa_resposta_so() {
		ligar("ia_primeiro");
		cliente("primeira");
		vencer();
		abertoReal(CLI, "aberto");
		relogio.avancar(Duration.ofMinutes(20));
		reiniciar();
		rodarAgendador();
		assertThat(envios()).isEmpty();
		empresa.responder("responder", Map.of("mensagens", List.of("respondendo às duas")));
		cicloCom("ainda aí?");
		ate(30 * 60, 300);
		assertThat(enviadasAo(CLI)).containsExactly("respondendo às duas");
		var textos = lista(empresa.pedidos().getLast().get("mensagens")).stream().map(m -> (String) m.get("texto")).toList();
		assertThat(textos.subList(textos.size() - 2, textos.size())).containsExactly("primeira", "ainda aí?");
	}

	// port: test_qa_spec06_volta3.py::test_qa_v3_queda_longa_nao_afeta_outra_conversa_recente
	@Test
	void ca12_35_queda_longa_nao_afeta_a_outra_conversa_recente() {
		ligar("ia_primeiro");
		cliente("antiga");
		vencer();
		abertoReal(CLI, "aberto");
		relogio.avancar(Duration.ofMinutes(20));
		clienteEm("atend-a", numA, CLI2, "recente");
		reiniciar();
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(enviadasAo(CLI2)).hasSize(1);
	}
}
