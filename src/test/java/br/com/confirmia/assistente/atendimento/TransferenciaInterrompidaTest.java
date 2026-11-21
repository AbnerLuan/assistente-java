package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

/**
 * CA12.35 e CA12.32: a transferência (da empresa ou automática erro_ia) interrompida no envio da mensagem ao cliente é aplicada na
 * subida, sem reenviar e com um aviso só; a marca {@code enviando:<motivo>} nunca sobra. Portes de test_qa_spec07_volta1.py e de
 * test_qa_spec07_alertas.py::test_qa_transferencia_da_empresa_interrompida_no_envio_some_da_fila. O "derruba o processo" é o stop() com
 * prazo curto (1 s) com a falsa segurando o POST ao cliente depois de registrá-lo.
 */
@TestPropertySource(properties = "assistente.atendimento.espera-envio-no-desligamento=1s")
@Timeout(240)
class TransferenciaInterrompidaTest extends BaseDosPortesFinais {

	private long empresaTransfereECai(Runnable durante) {
		comGrupo(10);
		ligar("ia_primeiro");
		empresa.responder("transferir", Map.of("motivo", MOTIVO));
		clienteDizComo("quero cancelar", "Maria");
		esperarMensagens(numA, CLI, 1);
		vencer();
		agendador.bater(agora());
		caiNoEnvioAoCliente(durante);
		return convA();
	}

	private long erroIaECai(Runnable durante) {
		comGrupo(10);
		ligar("ia_primeiro");
		falhar();
		mensagemECiclo("oi");
		clienteDizComo("alô?", "Maria");
		esperarMensagens(numA, CLI, 2);
		vencer();
		agendador.bater(agora());
		caiNoEnvioAoCliente(durante);
		return convA();
	}

	private long cair(String origem, Runnable durante) {
		return "empresa".equals(origem) ? empresaTransfereECai(durante) : erroIaECai(durante);
	}

	// port: test_qa_spec07_alertas.py::test_qa_transferencia_da_empresa_interrompida_no_envio_some_da_fila
	@Test
	void ca12_35_transferencia_da_empresa_interrompida_no_envio_entra_na_fila_e_avisa_sem_reenviar() {
		comGrupo(60);
		ligar("ia_primeiro");
		empresa.responder("transferir", Map.of("motivo", MOTIVO));
		clienteDizComo("quero cancelar", "Maria");
		esperarMensagens(numA, CLI, 1);
		vencer();
		long c = convA();
		caiNoEnvioAoCliente(null);
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		subir();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).as("nada é reenviado ao cliente (garantia 5)").containsExactly(PADRAO);
		assertThat(fila()).as(estadoDaConversa() + " " + pedidosDe(c).getLast().get("descartada_motivo")).containsExactly(c);
		assertThat(aoGrupo()).hasSize(1);
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_transferencia_interrompida_tres_reinicios_um_aviso
	@ParameterizedTest
	@ValueSource(strings = { "empresa", "erro_ia" })
	void ca12_35_transferencia_interrompida_com_tres_reinicios_seguidos_um_aviso_so(String origem) {
		long c = cair(origem, null);
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		for (int i = 0; i < 3; i++) {
			relogio.avancar(Duration.ofSeconds(20));
			subir();
			rodarAgendador();
		}
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("aguardando_humano_desde")).isNotNull();
		assertThat(l.get("motivo_transferencia")).isEqualTo("empresa".equals(origem) ? MOTIVO : "erro_ia");
		assertThat(fila()).containsExactly(c);
		var paraHumano = eventos(c).stream().filter(e -> "estado_alterado".equals(e.get("tipo")) && "humano".equals(e.get("para"))).toList();
		assertThat(paraHumano).hasSize(1);
		assertThat(paraHumano.getFirst().get("origem")).isEqualTo("empresa".equals(origem) ? "ia" : "sistema");
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoGrupo().getFirst()).contains("Motivo: " + ("empresa".equals(origem) ? MOTIVO : "falhas seguidas do sistema da empresa"))
			.doesNotContain("enviando");
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		var vistos = passarMinutos(60);
		assertThat(vistos).hasSize(2);
		espacados(vistos, 10);
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_cai_de_novo_antes_de_avisar_as_recuperadas
	@ParameterizedTest
	@ValueSource(strings = { "empresa", "erro_ia" })
	void ca12_35_cai_de_novo_antes_de_avisar_as_recuperadas_a_segunda_subida_nao_reaplica_nem_duplica(String origem) {
		long c = cair(origem, null);
		relogio.avancar(Duration.ofSeconds(20));
		agendador.recuperarInterrompidos();
		estadoDoAgendador.zerar();
		relogio.avancar(Duration.ofSeconds(20));
		subir();
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(aoGrupo()).isEmpty();
		var vistos = passarMinutos(90);
		assertThat(vistos.size()).isBetween(1, 3);
		espacados(vistos, 10);
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_bloqueio_durante_o_post_e_queda
	@ParameterizedTest
	@ValueSource(strings = { "empresa", "erro_ia" })
	void ca12_35_bloqueio_durante_o_post_e_queda_na_subida_nao_transfere_por_cima_da_silenciada(String origem) {
		long c = cair(origem, () -> bloqueios.bloquear(numA, CLI, "spam"));
		relogio.avancar(Duration.ofSeconds(20));
		subir();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("silenciada");
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(String.valueOf(l.get("motivo_transferencia") == null ? "" : l.get("motivo_transferencia"))).doesNotStartWith("enviando:");
		assertThat(fila()).isEmpty();
		assertThat(aoGrupo()).isEmpty();
		assertThat(passarMinutos(40)).isEmpty();
		bloqueios.desbloquear(numA, CLI);
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
		assertThat(passarMinutos(40)).isEmpty();
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_painel_assume_durante_o_post_e_queda
	@ParameterizedTest
	@ValueSource(strings = { "empresa", "erro_ia" })
	void ca12_35_painel_assume_durante_o_post_e_queda_na_subida_nada_e_transferido_por_cima(String origem) {
		long c = cair(origem, () -> estado.mudarEstado(conversaId(numA, CLI), "humano", "painel"));
		relogio.avancar(Duration.ofSeconds(20));
		subir();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(String.valueOf(l.get("motivo_transferencia") == null ? "" : l.get("motivo_transferencia"))).doesNotStartWith("enviando:");
		assertThat(aoGrupo()).isEmpty();
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_marca_nao_aparece_na_fila_nem_no_aviso_durante_o_envio
	@Test
	void ca12_32_a_marca_enviando_nao_aparece_na_fila_nem_conta_como_transferencia_durante_o_envio() {
		long c = erroIaECai(null);
		assertThat((String) linhaDe(c).get("motivo_transferencia")).startsWith("enviando:");
		assertThat(fila()).isEmpty();
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
		assertThat(transferencias.transferidaPeloSistema(c)).isFalse();
		assertThat(aoGrupo()).isEmpty();
	}

	// port: test_spec07_transferencia_alertas.py::test_v1_transferencia_da_empresa_interrompida_e_aplicada_e_avisada_na_subida
	@Test
	void ca12_35_transferencia_da_empresa_interrompida_e_aplicada_e_avisada_uma_vez_na_subida() {
		comGrupo(60);
		ligar("ia_primeiro");
		empresa.responder("transferir", Map.of("motivo", MOTIVO));
		clienteDizComo("quero cancelar", "Maria");
		esperarMensagens(numA, CLI, 1);
		vencer();
		long c = convA();
		caiNoEnvioAoCliente(null);
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		agendador.recuperarInterrompidos();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("motivo_transferencia")).isEqualTo(MOTIVO);
		assertThat(eventos(c)).anyMatch(e -> "ia".equals(e.get("origem")) && "humano".equals(e.get("para")));
		assertThat(pedidosDe(c).getFirst().get("descartada_motivo")).isEqualTo("interrompido_no_envio");
		assertThat(agendador.avisarRecuperadas()).isEqualTo(1);
		assertThat(agendador.avisarRecuperadas()).isZero();
		assertThat(aoGrupo()).hasSize(1);
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
	}
}
