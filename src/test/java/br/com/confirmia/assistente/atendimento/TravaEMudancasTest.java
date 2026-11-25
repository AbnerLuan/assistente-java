package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA12.34, CA12.35 e CA12.28: a conferência dentro da trava de envio por destinatário (outro número enviando ao mesmo cliente),
 * responder_em zerado ao ir para humano nos modos reais (mantido no sombra), a regra de subida "cliente escreveu há mais de 10 min" e o
 * "(+1)". Portes de test_qa_spec06_volta2.py.
 */
@Timeout(240)
class TravaEMudancasTest extends BaseDosPortesFinais {

	private long preparar(Map<String, Object> transferir) {
		if (transferir == null) {
			responderCom(DUAS.toArray(new String[0]));
		}
		else {
			empresa.responder("transferir", transferir);
		}
		ligar("ia_primeiro");
		clienteDizComo("oi", "Maria");
		esperarMensagens(numA, CLI, 1);
		vencer();
		return convA();
	}

	private void depois(int vezes, int minutos) {
		for (int i = 0; i < vezes; i++) {
			relogio.avancar(Duration.ofMinutes(minutos));
			rodarAgendador();
		}
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_trava_ocupada_sem_mudanca_envia_normalmente
	@Test
	void ca12_34_trava_ocupada_por_outro_numero_sem_mudanca_envia_normalmente_depois_que_ele_solta() {
		long c = preparar(null);
		comTravaOcupada(() -> assertThat(enviadasAo(CLI)).isEmpty());
		assertThat(enviadasAo(CLI)).containsExactlyElementsOf(DUAS);
		assertThat(num(pedidosDe(c).getFirst().get("enviadas"))).isEqualTo(2);
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_mudanca_enquanto_espera_a_trava
	@ParameterizedTest
	@CsvSource({"bloqueio,responder", "silenciar,responder", "desativar,responder", "painel_humano,responder", "desligado,responder",
			"bloqueio,transferir", "silenciar,transferir", "desativar,transferir", "painel_humano,transferir", "desligado,transferir"})
	void ca12_34_mudanca_enquanto_a_ia_espera_a_trava_nada_sai_e_a_transferencia_e_descartada(String acaoNome, String acaoEndpoint) {
		long c = preparar("transferir".equals(acaoEndpoint) ? Map.of("motivo", "cancelar", "mensagem_cliente", "já te passo") : null);
		comTravaOcupada(() -> {
			switch (acaoNome) {
				case "bloqueio" -> bloqueios.bloquear(numA, CLI, null);
				case "silenciar" -> {
					emFio(() -> webhookDoDono("#silenciar 5542999990001"));
					// O postar volta antes de o comando correr (no Python o _webhook só volta com ele aplicado): espera o efeito.
					esperarAte(() -> "silenciada".equals(linhaDe(c).get("estado")), 15);
				}
				case "desativar" -> jdbc.sql("UPDATE numero SET ativo = FALSE WHERE id = ?").param(numA).update();
				case "painel_humano" -> estado.mudarEstado(c, "humano", "painel");
				default -> config(numA, "modo", "desligado");
			}
		});
		assertThat(enviadasAo(CLI)).as("enviou depois de " + acaoNome + " durante a espera da trava").isEmpty();
		var p = pedidosDe(c).getFirst();
		assertThat(num(p.get("enviadas"))).isZero();
		assertThat(p.get("descartada_motivo")).isIn("estado_mudou", "modo_mudou", "numero_inativo");
		var linha = linhaDe(c);
		assertThat(linha.get("aguardando_humano_desde")).isNull();
		assertThat(linha.get("motivo_transferencia")).isNull();
		assertThat(eventos(c)).noneMatch(e -> "ia".equals(e.get("origem")));
		depois(3, 30);
		assertThat(enviadasAo(CLI)).isEmpty();
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_limite_atingido_por_outra_conversa_enquanto_espera_a_trava
	@Test
	void ca12_28_limite_atingido_por_outra_conversa_enquanto_espera_a_trava_nao_envia_e_passa_ao_atendente() {
		ligar("ia_primeiro", "max_respostas_hora", 30);
		jaRespondidas(29);
		responderCom("uma");
		cliente("oi");
		vencer();
		long c = convA();
		comTravaOcupada(() -> {
			long outra = conversaId(numA, "5542999990077" + SUFIXO);
			jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em, wa_msg_id) VALUES (?, ?, 'assistant', ?, ?, 'OLD-X')")
					.params(outra, "5542999990077" + SUFIXO, "gastou a última", agora()).update();
		});
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(pedidosDe(c).getFirst().get("descartada_motivo")).isEqualTo("limite_hora");
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_atendente_e_cliente_enquanto_a_ia_espera_a_trava
	@Test
	void ca12_34_atendente_e_cliente_enquanto_a_ia_espera_a_trava_esperam_o_lock_e_o_eco_nao_vira_atendente() {
		long c = preparar(null);
		responderCom("uma");
		comTravaOcupada(() -> {
			fios.add(Thread.ofVirtual().start(Propaga.run(() -> postar("atend-a", msg(CLI).deMim().texto("eu falo").push("Atendente Zé")))));
			fios.add(Thread.ofVirtual().start(Propaga.run(() -> postar("atend-a", msg(CLI).texto("mais uma coisa")))));
			dormir(150);
		});
		aquietarAtendimento();
		assertThat(enviadasAo(CLI).size()).isLessThanOrEqualTo(1);
		assertThat(papeis(numA, CLI).stream().filter("atendente"::equals).count()).isEqualTo(1);
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		depois(3, 5);
		assertThat(enviadasAo(CLI).size()).isLessThanOrEqualTo(1);
	}

	// --- humano -> ia -> humano com agendamento ---

	// port: test_qa_spec06_volta2.py::test_qa_v2_humano_ia_humano_nao_sobra_agendado
	@Test
	void ca12_28_humano_ia_humano_nao_sobra_agendado() {
		ligar("humano_primeiro", "carencia_s", 120);
		cliente("oi");
		long c = convA();
		assertThat(responderEm(c)).isNotNull();
		vencer(10);
		estado.mudarEstado(c, "humano", "painel");
		assertThat(responderEm(c)).isNull();
		vencer(10);
		estado.mudarEstado(c, "ia", "painel");
		assertThat(responderEm(c)).isNull();
		vencer(120);
		assertThat(pedidosNovos()).isZero();
		cliente("e aí?");
		vencer(119);
		assertThat(pedidosNovos()).isZero();
		vencer(1);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
		cliente("mais");
		estado.mudarEstado(c, "humano", "painel");
		estado.mudarEstado(c, "ia", "painel");
		relogio.avancar(Duration.ofMinutes(30));
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_toda_passagem_para_humano_zera_o_agendado
	@ParameterizedTest
	@ValueSource(strings = {"atendente", "limite", "desbloqueio", "comando_silenciar_e_ia"})
	void ca12_28_toda_passagem_para_humano_zera_o_agendado(String caminho) {
		ligar("humano_primeiro", "carencia_s", 120, "max_respostas_hora", 500);
		cliente("oi");
		long c = convA();
		switch (caminho) {
			case "atendente" -> atendente("oi!");
			case "limite" -> {
				config(numA, "max_respostas_hora", 1);
				jaRespondidas(1);
				estado.pararPorLimite(c);
			}
			case "desbloqueio" -> {
				bloqueios.bloquear(numA, CLI, null);
				bloqueios.desbloquear(numA, CLI);
			}
			default -> {
				comando("#silenciar 5542999990001");
				comando("#ia 5542999990001");
			}
		}
		assertThat(responderEm(c)).as(caminho).isNull();
		depois(3, 10);
		assertThat(enviadasAo(CLI)).isEmpty();
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_sombra_mantem_o_agendado_ao_ir_para_humano
	@Test
	void ca12_28_sombra_mantem_o_agendado_ao_ir_para_humano_e_pede_em_sombra() {
		ligar("sombra");
		cliente("oi");
		long c = convA();
		var agendado = responderEm(c);
		atendente("oi, sou o atendente");
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(responderEm(c)).isEqualTo(agendado);
		vencer();
		rodarAgendador();
		assertThat(empresa.quantos()).isEqualTo(1);
		assertThat(empresa.pedidos().getFirst().get("modo")).isEqualTo("sombra");
		assertThat(envios()).isEmpty();
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_sombra_agendado_e_troca_para_modo_real_com_humano
	@Test
	void ca12_28_agendado_do_sombra_com_humano_nao_vira_envio_ao_trocar_para_modo_real() {
		ligar("sombra");
		cliente("oi");
		atendente("oi");
		ligar("ia_primeiro");
		vencer(30);
		rodarAgendador();
		assertThat(envios()).isEmpty();
		comando("#ia 5542999990001");
		relogio.avancar(Duration.ofMinutes(10));
		rodarAgendador();
		assertThat(enviadasAo(CLI)).isEmpty();
	}

	// --- subida: cliente há 9 e 11 min ---

	private long agendadoEReinicio(int minutos, String modo, Object... extra) {
		ligar(modo, extra);
		cliente("oi");
		long c = convA();
		relogio.avancar(Duration.ofMinutes(minutos));
		reiniciar();
		return c;
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_subida_cliente_ha_9_min_responde
	@Test
	void ca12_35_subida_com_o_cliente_ha_9_min_responde() {
		long c = agendadoEReinicio(9, "ia_primeiro");
		assertThat(responderEm(c)).isNotNull();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_subida_cliente_ha_10_min_exatos_responde
	@Test
	void ca12_35_subida_com_o_cliente_ha_10_min_exatos_responde() {
		agendadoEReinicio(10, "ia_primeiro");
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_subida_cliente_ha_11_min_nao_responde
	@Test
	void ca12_35_subida_com_o_cliente_ha_11_min_nao_responde_mas_a_proxima_mensagem_sim() {
		long c = agendadoEReinicio(11, "ia_primeiro");
		assertThat(responderEm(c)).isNull();
		depois(3, 10);
		assertThat(envios()).isEmpty();
		assertThat(empresa.quantos()).isZero();
		cliente("oi?");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_subida_pedido_aberto_iniciado_ha_16_min
	@Test
	void ca12_35_subida_com_pedido_aberto_iniciado_ha_16_min_nao_refaz_e_marca_interrompido() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		long c = abertoReal(CLI, "aberto");
		relogio.avancar(Duration.ofMinutes(16));
		reiniciar();
		rodarAgendador();
		assertThat(envios()).isEmpty();
		assertThat(pedidosDe(c).getFirst().get("erro")).isEqualTo("interrompido");
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_subida_pedido_aberto_cliente_ha_9_min
	@Test
	void ca12_35_subida_com_pedido_aberto_e_cliente_ha_9_min_refaz() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		abertoReal(CLI, "aberto");
		relogio.avancar(Duration.ofMinutes(9));
		reiniciar();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_subida_sombra_ha_11_min_mantem
	@Test
	void ca12_35_subida_no_sombra_ha_11_min_mantem_o_agendado_e_pede() {
		long c = agendadoEReinicio(11, "sombra");
		assertThat(responderEm(c)).isNotNull();
		rodarAgendador();
		assertThat(empresa.quantos()).isEqualTo(1);
		assertThat(envios()).isEmpty();
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_subida_rapida_no_meio_da_carencia_longa_nao_perde_a_resposta
	@Test
	void ca12_35_subida_rapida_no_meio_da_carencia_longa_nao_perde_a_resposta() {
		long c = agendadoEReinicio(11, "humano_primeiro", "carencia_s", 1800);
		assertThat(responderEm(c)).as("o reinício descartou a resposta agendada").isNotNull();
		relogio.avancar(Duration.ofMinutes(19));
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_subida_descarta_so_a_conversa_antiga
	@Test
	void ca12_35_a_subida_descarta_so_a_conversa_antiga() {
		ligar("ia_primeiro");
		cliente("antiga");
		relogio.avancar(Duration.ofMinutes(11));
		clienteEm("atend-a", numA, CLI2, "recente");
		reiniciar();
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(enviadasAo(CLI2)).hasSize(1);
	}

	// --- "(+1)" e variações (o comando é da 12a) ---

	// port: test_qa_spec06_volta2.py::test_qa_v2_ddi_com_parenteses
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {"#ia (+1) 415 555 0100|14155550100", "#ia ( +1 ) 415-555-0100|14155550100",
			"#ia + 1 415 555 0100|14155550100", "#ia (+55) 42 99999-0001|5542999990001", "#ia (+55 42) 99999-0001|5542999990001",
			"#ia (42) 99999-0001|5542999990001"})
	void ca12_28_ddi_com_parenteses_no_comando_ia(String texto, String tel) {
		ligar("ia_primeiro");
		String jid = tel + SUFIXO;
		postar("atend-a", msg(jid).texto("oi"));
		esperarMensagens(numA, jid, 1);
		atendenteDiz(jid, "atend-a", "oi");
		esperarMensagens(numA, jid, 2);
		long c = conversaId(numA, jid);
		comando(texto);
		assertThat(linhaDe(c).get("estado")).as(texto).isEqualTo("ia");
	}

	// port: test_qa_spec06_volta2.py::test_qa_v2_mais_no_meio_nao_e_ddi
	@Test
	void ca12_28_mais_no_meio_nao_e_ddi() {
		ligar("ia_primeiro");
		cliente("oi");
		atendente("oi");
		long c = convA();
		comando("#ia 42 + 99999-0001");
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
	}
}
