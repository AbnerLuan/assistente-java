package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CA12.18 e CA12.32: a cadência dos realertas com quedas e reinícios, a contagem recomeçando na nova transferência, #silenciar zerando
 * a pendência e o motivo pela origem. Portes de test_qa_spec07_volta1.py (a parte sem o derruba-no-envio, que está em
 * TransferenciaInterrompidaTest).
 */
@Timeout(240)
class Cadencia07Test extends BaseDosPortesFinais {

	// port: test_qa_spec07_volta1.py::test_qa_v1_automatica_descartada_volta_o_motivo_anterior
	@Test
	void ca12_32_automatica_descartada_na_trava_de_envio_volta_o_motivo_da_empresa() {
		long c = transferirPelaEmpresa();
		estado.mudarEstado(c, "ia", "painel");
		config(numA, "max_turnos_ia", 2);
		vencer(1);
		responderCom("um", "dois");
		cliente("oi");
		vencer();
		rodarAgendador();
		cliente("e aí?");
		vencer();
		comTravaOcupada(() -> semearMensagem(c, "atendente", "oi, sou a Ana", agora()));
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo(MOTIVO);
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO, "um", "dois");
		subir();
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_quedas_longas_repetidas
	@Test
	void ca12_18_quedas_longas_repetidas_no_maximo_tres_avisos_e_sempre_espacados() {
		comGrupo(10);
		long c = transferirPelaEmpresa();
		agendador.bater(agora());
		var vistos = new ArrayList<String[]>();
		for (int quedaMin : new int[] { 180, 45, 30, 15 }) {
			relogio.avancar(Duration.ofMinutes(quedaMin));
			subir();
			vistos.addAll(passarMinutos(12));
			agendador.bater(agora());
		}
		vistos.addAll(passarMinutos(120));
		assertThat(aoGrupo().size()).isLessThanOrEqualTo(3);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isLessThanOrEqualTo(2);
		espacados(vistos, 10);
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_reinicios_curtos_seguidos_nao_mexem_na_cadencia
	@Test
	void ca12_18_reinicios_curtos_seguidos_nao_mexem_na_cadencia() {
		comGrupo(10);
		long c = transferirPelaEmpresa();
		String desde = (String) linhaDe(c).get("aguardando_humano_desde");
		var vistos = new ArrayList<String[]>();
		for (int i = 0; i < 10; i++) {
			agendador.bater(agora());
			relogio.avancar(Duration.ofSeconds(5));
			subir();
			vistos.addAll(passarMinutos(3));
		}
		var esperas = vistos.stream().map(v -> minutosEntre(desde, v[0])).toList();
		assertThat(esperas).hasSize(2);
		assertThat(esperas.get(0)).isGreaterThanOrEqualTo(10).isLessThan(11);
		assertThat(esperas.get(1)).isGreaterThanOrEqualTo(20).isLessThan(22);
		assertThat(eventos(c)).noneMatch(e -> "avisos_retomados".equals(e.get("tipo")));
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_queda_longa_sem_batimento_nenhum
	@Test
	void ca12_18_queda_longa_sem_batimento_nenhum_recomeca_a_cadencia_sem_colar_avisos() {
		comGrupo(10);
		transferirPelaEmpresa();
		jdbc.sql("DELETE FROM meta WHERE chave = ?").param(Agendador.CHAVE_VIVO).update();
		relogio.avancar(Duration.ofMinutes(50));
		subir();
		assertThat(realertas.realertar()).isZero();
		var vistos = passarMinutos(60);
		assertThat(vistos).hasSize(2);
		espacados(vistos, 10);
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_ca07_4_tres_avisos_no_total_com_tudo_junto
	@Test
	void ca12_18_queda_longa_reinicio_curto_e_prazo_reduzido_no_meio_nunca_mais_que_tres_avisos() {
		comGrupo(30);
		long c = transferirPelaEmpresa();
		agendador.bater(agora());
		relogio.avancar(Duration.ofMinutes(100));
		subir();
		var vistos = new ArrayList<>(passarMinutos(31));
		config(numA, "alerta_sem_resposta_min", 1);
		vistos.addAll(passarMinutos(10));
		agendador.bater(agora());
		relogio.avancar(Duration.ofSeconds(10));
		subir();
		vistos.addAll(passarMinutos(300));
		assertThat(aoGrupo()).as(vistos.toString()).hasSize(3);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(2);
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_nova_transferencia_recomeca_a_contagem
	@Test
	void ca12_18_nova_transferencia_recomeca_a_contagem_com_aviso_e_dois_realertas_proprios() {
		comGrupo(10);
		long c = transferirPelaEmpresa();
		passarMinutos(30);
		assertThat(aoGrupo()).hasSize(3);
		atendente("oi");
		estado.mudarEstado(c, "ia", "painel");
		vencer(1);
		clienteDizComo("outra coisa", "Maria");
		esperarMensagens(numA, CLI, 4);
		vencer();
		rodarAgendador();
		assertThat(aoGrupo()).hasSize(4);
		var vistos = passarMinutos(30);
		assertThat(vistos).hasSize(2);
		espacados(vistos, 10);
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_silenciar_e_ia_e_humano_de_novo
	@Test
	void ca12_18_silenciar_zera_a_pendencia_e_voltar_para_humano_nao_a_recria() {
		comGrupo(10);
		long c = transferirPelaEmpresa();
		comando("#silenciar 5542999990001");
		var l = linhaDe(c);
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(num(l.get("alertas_enviados"))).isZero();
		estado.mudarEstado(c, "humano", "painel");
		assertThat(fila()).isEmpty();
		assertThat(passarMinutos(60)).isEmpty();
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_motivo_automatico_recuperado_continua_traduzido_e_o_da_empresa_cru
	@Test
	void ca12_32_motivo_da_empresa_com_o_nome_de_automatica_continua_cru_no_aviso_e_no_realerta() {
		comGrupo(10);
		long c = transferirPelaEmpresa("muitos_turnos");
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoGrupo().getFirst()).contains("Motivo: muitos_turnos");
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("muitos_turnos");
		passarMinutos(10);
		assertThat(aoGrupo().getLast()).contains("Motivo: muitos_turnos");
		assertThat(pedidosDe(c).getLast().get("motivo")).isEqualTo("muitos_turnos");
	}
}
