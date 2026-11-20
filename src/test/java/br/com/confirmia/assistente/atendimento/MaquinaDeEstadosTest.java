package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA12.14: a máquina de estados (estado.py:133-146, :327-394, :411-438): mudar_estado, bloquear, desbloquear, transferir e
 * parar_por_limite, chamados direto sobre conversas semeadas (o painel e os comandos os chamam sem o lock da conversa, D6).
 */
@Timeout(240)
class MaquinaDeEstadosTest extends BaseDoAtendimento {

	private static final String RECUSA_ESTADO = "estado deve ser ia, humano, silenciada";
	private static final String RECUSA_BLOQUEIO = "contato bloqueado neste número: desbloqueie antes de mudar o estado";

	private String est(long c) {
		return (String) linhaDe(c).get("estado");
	}

	private static String nomeDaClasse(Throwable t) {
		return t.getClass().getSimpleName();
	}

	// port: test_spec04_atendimento.py::test_api_estado_invalido_422 (mudar_estado direto)
	@ParameterizedTest
	@ValueSource(strings = { "xyz", "IA", "", "Humano", "silenciado", " ia" })
	void ca12_14_estado_fora_de_ia_humano_silenciada_e_recusado_com_o_texto_do_python(String para) {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		assertThatThrownBy(() -> estado.mudarEstado(c, para, "painel")).hasMessage(RECUSA_ESTADO)
			.satisfies(e -> assertThat(nomeDaClasse(e)).isEqualTo("EstadoRecusado"));
		assertThat(est(c)).isEqualTo("ia");
		assertThat(eventos(c)).isEmpty();
	}

	@Test
	void ca12_14_estado_nulo_tambem_e_recusado() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		assertThatThrownBy(() -> estado.mudarEstado(c, null, "painel")).hasMessage(RECUSA_ESTADO);
	}

	// port: test_spec04_atendimento.py::test_bloqueado_estado_manual_ia_ou_humano_422
	@Test
	void ca12_14_contato_bloqueado_recusa_ia_e_humano_mas_aceita_silenciada() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		bloqueios.bloquear(numA, CLI, null);
		for (String para : new String[] { "ia", "humano" }) {
			assertThatThrownBy(() -> estado.mudarEstado(c, para, "painel")).hasMessage(RECUSA_BLOQUEIO)
				.satisfies(e -> assertThat(nomeDaClasse(e)).isEqualTo("EstadoRecusado"));
		}
		assertThat(estado.mudarEstado(c, "silenciada", "painel")).as("já silenciada pelo bloqueio: false").isFalse();
		assertThat(eventos(c)).hasSize(1);
		assertThat(eventos(c).getFirst().get("tipo")).isEqualTo("bloqueado");
	}

	@Test
	void ca12_14_conversa_sem_linha_de_estado_da_lookup_error_e_nao_estado_recusado() {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (?, ?, "
				+ "'individual', 'MODULO', 'atendimento', 1, '2026-10-01T00:00:00')").params(numA, CLI).update();
		long semLinha = conversaId(numA, CLI);
		for (long id : new long[] { semLinha, 999_999L, -1L, 0L }) {
			assertThatThrownBy(() -> estado.mudarEstado(id, "ia", "painel")).isInstanceOf(RuntimeException.class)
				.satisfies(e -> assertThat(nomeDaClasse(e)).isNotEqualTo("EstadoRecusado"));
		}
		assertThat(contar("atendimento_evento", "")).isZero();
	}

	@Test
	void ca12_14_o_estado_invalido_vence_a_conversa_inexistente() {
		assertThatThrownBy(() -> estado.mudarEstado(999_999L, "xyz", "painel")).hasMessage(RECUSA_ESTADO);
	}

	@Test
	void ca12_14_devolve_false_se_o_estado_ja_era_o_pedido_e_true_com_o_evento_se_mudou() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		assertThat(estado.mudarEstado(c, "ia", "painel")).isFalse();
		assertThat(eventos(c)).isEmpty();
		assertThat(estado.mudarEstado(c, "humano", "painel")).isTrue();
		assertThat(estado.mudarEstado(c, "humano", "painel")).isFalse();
		assertThat(estado.mudarEstado(c, "silenciada", "comando")).isTrue();
		var evs = eventos(c);
		assertThat(evs).hasSize(2);
		assertThat(evs.get(0).get("de")).isEqualTo("ia");
		assertThat(evs.get(0).get("para")).isEqualTo("humano");
		assertThat(evs.get(0).get("origem")).isEqualTo("painel");
		assertThat(evs.get(0).get("tipo")).isEqualTo("estado_alterado");
		assertThat(evs.get(0).get("dados_json")).isEqualTo("{}");
		assertThat(evs.get(1).get("origem")).isEqualTo("comando");
	}

	// port: test_spec06_ia_respondendo.py::test_post_estado_ia_limpa_aguardando
	@Test
	void ca12_14_ia_limpa_aguardando_mesmo_quando_ja_era_ia_e_nos_modos_reais_tambem_o_responder_em() {
		config(numA, "modo", "ia_primeiro");
		long c = semearConversa(numA, CLI, "Maria", "ia");
		jdbc.sql("UPDATE atendimento_conversa SET aguardando_humano_desde = '2026-10-12T09:00:00', responder_em = '2026-10-12T10:05:00' "
				+ "WHERE conversa_id = ?").param(c).update();
		assertThat(estado.mudarEstado(c, "ia", "painel")).isFalse();
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
		assertThat(linhaDe(c).get("responder_em")).as("modo real: devolver à IA derruba o agendado").isNull();
	}

	// port: test_spec06_ia_respondendo.py::test_devolver_a_ia_no_sombra_mantem_o_agendado
	@Test
	void ca12_14_ia_no_sombra_mantem_o_responder_em() {
		config(numA, "modo", "sombra");
		long c = semearConversa(numA, CLI, "Maria", "humano");
		jdbc.sql("UPDATE atendimento_conversa SET aguardando_humano_desde = '2026-10-12T09:00:00', responder_em = '2026-10-12T10:05:00' "
				+ "WHERE conversa_id = ?").param(c).update();
		assertThat(estado.mudarEstado(c, "ia", "painel")).isTrue();
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
		assertThat(linhaDe(c).get("responder_em")).isEqualTo("2026-10-12T10:05:00");
	}

	// port: test_spec06_ia_respondendo.py::test_passar_para_humano_zera_o_agendado_nos_modos_reais / _no_sombra_mantem
	@Test
	void ca12_14_humano_num_modo_real_zera_o_responder_em_e_no_sombra_mantem() {
		for (String modo : new String[] { "ia_primeiro", "humano_primeiro", "so_fora_do_horario" }) {
			config(numA, "modo", modo);
			String jid = "5500000000" + (200 + List.of("ia_primeiro", "humano_primeiro", "so_fora_do_horario").indexOf(modo)) + SUFIXO;
			long c = semearConversa(numA, jid, "X", "ia");
			jdbc.sql("UPDATE atendimento_conversa SET responder_em = '2026-10-12T10:05:00' WHERE conversa_id = ?").param(c).update();
			estado.mudarEstado(c, "humano", "painel");
			assertThat(linhaDe(c).get("responder_em")).as(modo).isNull();
		}
		config(numA, "modo", "sombra");
		long s = semearConversa(numA, CLI, "S", "ia");
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = '2026-10-12T10:05:00' WHERE conversa_id = ?").param(s).update();
		estado.mudarEstado(s, "humano", "painel");
		assertThat(linhaDe(s).get("responder_em")).isEqualTo("2026-10-12T10:05:00");
	}

	@Test
	void ca12_14_silenciada_zera_aguardando_alertas_e_motivo_em_qualquer_modo() {
		config(numA, "modo", "sombra");
		long c = semearConversa(numA, CLI, "Maria", "ia");
		aguardando(c, "2026-10-12T09:30:00", "cancelamento", 2);
		estado.mudarEstado(c, "silenciada", "painel");
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("silenciada");
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(l.get("motivo_transferencia")).isNull();
		assertThat(num(l.get("alertas_enviados"))).isZero();
		// depois, de volta a humano: não reaparece na fila com a espera antiga
		estado.mudarEstado(c, "humano", "painel");
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
	}

	// port: test_spec04_atendimento.py::test_ca04_7_bloqueio_depois_da_conversa_silencia_e_desbloqueio_vai_para_humano
	@Test
	void ca12_14_bloquear_silencia_com_evento_e_bloquear_de_novo_so_atualiza_o_motivo_sem_evento_repetido() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		bloqueios.bloquear(numA, CLI, null);
		assertThat(est(c)).isEqualTo("silenciada");
		bloqueios.bloquear(numA, CLI, "família ❤️");
		var evs = eventos(c);
		assertThat(evs).hasSize(1);
		assertThat(evs.getFirst().get("tipo")).isEqualTo("bloqueado");
		assertThat(evs.getFirst().get("de")).isEqualTo("ia");
		assertThat(evs.getFirst().get("para")).isEqualTo("silenciada");
		assertThat(evs.getFirst().get("origem")).isEqualTo("bloqueio");
		assertThat(jdbc.sql("SELECT motivo FROM bloqueio_contato WHERE numero_id = ? AND jid = ?").params(numA, CLI)
			.query(String.class).single()).isEqualTo("família ❤️");
		assertThat(contar("bloqueio_contato", "")).isEqualTo(1);
		assertThat(bloqueios.bloqueado(numA, CLI)).isTrue();
		assertThat(bloqueios.bloqueado(numB, CLI)).isFalse();
	}

	@Test
	void ca12_14_bloquear_de_humano_registra_de_humano_e_o_bloqueio_nao_mexe_em_conversa_de_outro_destino() {
		long h = semearConversa(numA, CLI, "Maria", "humano");
		long agente = conversa(numA, CLI2, "individual", 1, "AGENTE", agenteAtivo(), 0, null);
		bloqueios.bloquear(numA, CLI, null);
		bloqueios.bloquear(numA, CLI2, null);
		assertThat(eventos(h).getFirst().get("de")).isEqualTo("humano");
		assertThat(contar("atendimento_conversa", "conversa_id = ?", agente)).isZero();
		assertThat(contar("atendimento_evento", "conversa_id = ?", agente)).isZero();
		assertThat(contar("bloqueio_contato", "")).isEqualTo(2);
	}

	@Test
	void ca12_14_bloquear_conversa_do_atendimento_sem_linha_de_estado_cria_a_linha_silenciada() {
		jdbc.sql("INSERT INTO conversa (numero_id, jid, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (?, ?, "
				+ "'individual', 'MODULO', 'atendimento', 1, '2026-10-01T00:00:00')").params(numA, CLI).update();
		bloqueios.bloquear(numA, CLI, null);
		assertThat(estadoDe(numA, CLI)).isEqualTo("silenciada");
	}

	@Test
	void ca12_14_bloquear_sem_conversa_so_grava_o_bloqueio() {
		bloqueios.bloquear(numA, CLI, "antes de existir");
		assertThat(bloqueios.bloqueado(numA, CLI)).isTrue();
		assertThat(contar("conversa", "")).isZero();
		assertThat(contar("atendimento_evento", "")).isZero();
	}

	// port: test_spec04_atendimento.py::test_bloqueio_e_por_numero
	@Test
	void ca12_14_o_bloqueio_e_por_numero() {
		long a = semearConversa(numA, CLI, "Maria", "ia");
		long b = semearConversa(numB, CLI, "Maria", "ia");
		bloqueios.bloquear(numB, CLI, null);
		assertThat(est(b)).isEqualTo("silenciada");
		assertThat(est(a)).isEqualTo("ia");
		assertThat(bloqueios.desbloquear(numA, CLI)).as("desbloquear no número errado").isFalse();
		assertThat(est(b)).isEqualTo("silenciada");
		assertThat(bloqueios.bloqueado(numB, CLI)).isTrue();
		assertThat(bloqueios.listarBloqueios(numA)).isEmpty();
		assertThat(bloqueios.listarBloqueios(numB)).hasSize(1);
	}

	@Test
	void ca12_14_desbloquear_leva_silenciada_para_humano_nunca_para_ia_e_devolve_false_sem_bloqueio() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		bloqueios.bloquear(numA, CLI, null);
		assertThat(bloqueios.desbloquear(numA, CLI)).isTrue();
		assertThat(est(c)).isEqualTo("humano");
		var evs = eventos(c);
		assertThat(evs.stream().map(e -> e.get("tipo") + ":" + e.get("de") + ">" + e.get("para") + ":" + e.get("origem")).toList())
			.containsExactly("bloqueado:ia>silenciada:bloqueio", "desbloqueado:silenciada>humano:bloqueio");
		assertThat(bloqueios.desbloquear(numA, CLI)).isFalse();
		assertThat(eventos(c)).hasSize(2);
	}

	@Test
	void ca12_14_desbloquear_com_a_conversa_ja_fora_de_silenciada_nao_mexe_no_estado() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		jdbc.sql("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (?, ?, NULL, '2026-10-01T00:00:00')")
			.params(numA, CLI).update();
		assertThat(bloqueios.desbloquear(numA, CLI)).isTrue();
		assertThat(est(c)).isEqualTo("ia");
		assertThat(eventos(c)).isEmpty();
		// sem conversa nenhuma
		bloqueios.bloquear(numA, CLI3, null);
		assertThat(bloqueios.desbloquear(numA, CLI3)).isTrue();
	}

	// port: test_spec06_ia_respondendo.py::test_caso_8_transferir_com_conversa_ja_humano
	@Test
	void ca12_14_transferir_grava_aguardando_motivo_zera_alertas_e_responder_em_com_o_evento() {
		config(numA, "modo", "ia_primeiro");
		long c = semearConversa(numA, CLI, "Maria", "ia");
		jdbc.sql("UPDATE atendimento_conversa SET alertas_enviados = 2, responder_em = '2026-10-12T10:05:00' WHERE conversa_id = ?")
			.param(c).update();
		assertThat(estado.transferir(c, "cliente quer cancelar", "ia")).isTrue();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("aguardando_humano_desde")).isEqualTo("2026-10-12T10:00:00");
		assertThat(l.get("motivo_transferencia")).isEqualTo("cliente quer cancelar");
		assertThat(num(l.get("alertas_enviados"))).isZero();
		assertThat(l.get("responder_em")).isNull();
		var ev = eventos(c).getFirst();
		assertThat(ev.get("tipo")).isEqualTo("estado_alterado");
		assertThat(ev.get("de")).isEqualTo("ia");
		assertThat(ev.get("para")).isEqualTo("humano");
		assertThat(ev.get("origem")).isEqualTo("ia");
		assertThat(ev.get("dados_json")).isEqualTo("{\"motivo\": \"cliente quer cancelar\"}");
	}

	@Test
	void ca12_14_transferir_com_motivo_nulo_e_unicode_segue_o_json_dumps_sem_ascii() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		estado.transferir(c, null, "sistema");
		assertThat(eventos(c).getFirst().get("dados_json")).isEqualTo("{\"motivo\": null}");
		long d = semearConversa(numA, CLI2, "Pedro", "ia");
		estado.transferir(d, "ação ✓ \"aspas\"", "ia");
		assertThat(eventos(d).getFirst().get("dados_json")).isEqualTo("{\"motivo\": \"ação ✓ \\\"aspas\\\"\"}");
	}

	// port: test_spec06_ia_respondendo.py::test_transferir_nao_grava_humano_por_cima_de_silenciada
	@ParameterizedTest
	@ValueSource(strings = { "humano", "silenciada" })
	void ca12_14_transferir_so_sai_de_ia_de_outro_estado_devolve_false_sem_evento(String estadoInicial) {
		long c = semearConversa(numA, CLI, "Maria", estadoInicial);
		assertThat(estado.transferir(c, "x", "ia")).isFalse();
		assertThat(est(c)).isEqualTo(estadoInicial);
		assertThat(eventos(c)).isEmpty();
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
	}

	@Test
	void ca12_14_transferir_conversa_inexistente_devolve_false() {
		assertThat(estado.transferir(999_999L, "x", "ia")).isFalse();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_8_limite_por_hora_avisa_sem_mensagem_ao_cliente
	@Test
	void ca12_14_parar_por_limite_transfere_com_origem_sistema_e_motivo_limite_hora() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		assertThat(estado.pararPorLimite(c)).isTrue();
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("limite_hora");
		assertThat(eventos(c).getFirst().get("origem")).isEqualTo("sistema");
		assertThat(eventos(c).getFirst().get("dados_json")).isEqualTo("{\"motivo\": \"limite_hora\"}");
		assertThat(estado.pararPorLimite(c)).isFalse();
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca12_14_respostas_na_ultima_hora_conta_so_assistant_so_do_numero_e_so_dentro_da_hora() {
		long a = semearConversa(numA, CLI, "Maria", "ia");
		long a2 = semearConversa(numA, CLI2, "Pedro", "ia");
		long b = semearConversa(numB, CLI, "Maria", "ia");
		semearMensagem(a, "assistant", "r1", "2026-10-12T09:00:00");
		semearMensagem(a, "assistant", "r2", "2026-10-12T08:59:59");
		semearMensagem(a2, "assistant", "r3", "2026-10-12T09:30:00");
		semearMensagem(a2, "user", "u", "2026-10-12T09:30:00");
		semearMensagem(a2, "atendente", "h", "2026-10-12T09:30:00");
		semearMensagem(b, "assistant", "outro número", "2026-10-12T09:30:00");
		assertThat(num(estado.respostasNaUltimaHora(numA))).as("09:00:00 conta (>=), 08:59:59 não").isEqualTo(2);
		assertThat(num(estado.respostasNaUltimaHora(numB))).isEqualTo(1);
		relogio.avancar(Duration.ofMinutes(29));
		assertThat(num(estado.respostasNaUltimaHora(numA))).as("agora 10:29: desde 09:29").isEqualTo(1);
	}

	// novo: nenhuma transição se perde nem se duplica sob mudar_estado concorrente (CA12.16, nível da função)
	@Test
	void ca12_14_mudar_estado_concorrente_deixa_uma_cadeia_de_eventos_coerente() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		String[] alvos = { "ia", "humano", "silenciada" };
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 30; i++) {
			String alvo = alvos[i % 3];
			tarefas.add(() -> estado.mudarEstado(c, alvo, "painel"));
		}
		emParalelo(tarefas);
		var evs = eventos(c);
		String atual = "ia";
		for (var e : evs) {
			assertThat(e.get("de")).as("cadeia de eventos").isEqualTo(atual);
			assertThat(e.get("para")).isNotEqualTo(atual);
			atual = (String) e.get("para");
		}
		assertThat(est(c)).isEqualTo(atual);
	}
}
