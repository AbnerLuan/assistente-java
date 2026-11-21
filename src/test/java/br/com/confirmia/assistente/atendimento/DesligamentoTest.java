package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * CA12.36 (D6): o stop() reproduz agendador.encerrar. A tarefa pendurada na nuvem é cancelada e o HTTP é ABORTADO (o Apache bloqueante
 * não para com interrupt): o encerrar volta em poucos segundos com a falsa ainda segurando o pedido; a tarefa enviando termina dentro
 * do prazo (1 s no teste, 15 s em produção); a que passa do prazo é cancelada e nunca refeita; o batimento é gravado no fim.
 */
@TestPropertySource(properties = "assistente.atendimento.espera-envio-no-desligamento=1s")
@Timeout(240)
class DesligamentoTest extends BaseDaNuvem {

	private long ms(Runnable r) {
		long t0 = System.nanoTime();
		r.run();
		return (System.nanoTime() - t0) / 1_000_000;
	}

	// port: test_spec05_endpoint_sombra.py::test_desligamento_no_meio_do_pedido_marca_interrompido, test_qa_spec05_volta1.py::test_qa_v1_desligamento_durante_o_prazo_marca_interrompido
	@Test
	void ca12_36_tarefa_na_chamada_a_nuvem_e_cancelada_o_http_e_abortado_e_o_pedido_fica_interrompido() {
		ligarSombra();
		cliente("oi");
		vencer();
		PonteDasFalsas.nuvemSegurar();
		var tarefas = agendador.ciclo();
		assertThat(PonteDasFalsas.nuvemAguardar(1)).isTrue();
		long gasto = ms(agendador::encerrar);
		assertThat(gasto).as("o abort do HTTP: sem ele esperaria o timeout da etapa").isLessThan(5000);
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		assertThat(PonteDasFalsas.nuvemEntradas()).as("e sem nova tentativa").isEqualTo(1);
		var p = pedidoUnico();
		assertThat(p.get("erro")).isEqualTo("interrompido");
		assertThat(p.get("concluido_em")).isNotNull();
		assertThat(linhaDe(p.get("conversa_id") instanceof Number n ? n.longValue() : 0).get("responder_em")).isNotNull();
		assertThat(agendador.ocupadas()).isZero();
		assertThat(jdbc.sql("SELECT valor FROM meta WHERE chave = 'atendimento_vivo_em'").query(String.class).single()).isEqualTo(agora());
		PonteDasFalsas.nuvemLiberar();
		assertThat(PonteDasFalsas.nuvemPedidos()).hasSize(1);
		assertThat(usos()).as("cancelada: nada de uso").isEmpty();
	}

	// port: test_spec06_ia_respondendo.py::test_desligamento_no_digitando_nao_envia_e_refaz_na_subida
	@Test
	void ca12_36_desligamento_no_digitando_nao_envia_e_a_subida_refaz() {
		ligar("ia_primeiro");
		PonteDasFalsas.nuvemPadrao(Nuvem.responder("oi!"));
		cliente("oi");
		vencer();
		digitando.aoDormir = () -> {
			try {
				Thread.sleep(3_600_000);
			}
			catch (InterruptedException interrompida) {
				Thread.currentThread().interrupt();
			}
		};
		var tarefas = agendador.ciclo();
		esperarAte(() -> !digitando.esperas().isEmpty(), 15);
		agendador.encerrar();
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		assertThat(envios()).isEmpty();
		digitando.aoDormir = null;
		estadoDoAgendador.zerar();
		assertThat(agendador.recuperarInterrompidos()).isEqualTo(1);
		assertThat(pedidos().getFirst().get("descartada_motivo")).isEqualTo("interrompido");
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_spec06_ia_respondendo.py::test_desligamento_espera_o_envio_em_curso
	@Test
	void ca12_36_a_tarefa_enviando_termina_dentro_do_prazo() {
		ligar("ia_primeiro");
		PonteDasFalsas.nuvemPadrao(Nuvem.responder("uma", "duas"));
		cliente("oi");
		vencer();
		evo.atrasar("sendtext", 200);
		var tarefas = agendador.ciclo();
		esperarAte(() -> !pedidos().isEmpty() && "enviando".equals(pedidos().getFirst().get("descartada_motivo")), 15);
		agendador.encerrar();
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		assertThat(enviadasAo(CLI)).containsExactly("uma", "duas");
		var p = pedidoUnico();
		assertThat(num(p.get("enviadas"))).isEqualTo(2);
		assertThat(p.get("descartada_motivo")).isNull();
		estadoDoAgendador.zerar();
		assertThat(agendador.recuperarInterrompidos()).isZero();
	}

	@Test
	void ca12_36_a_que_passa_do_prazo_e_cancelada_com_warning_e_nunca_refeita() {
		ligar("ia_primeiro");
		PonteDasFalsas.nuvemPadrao(Nuvem.responder("uma", "duas"));
		cliente("oi");
		vencer();
		evo.atrasar("sendtext", 4000);
		var tarefas = agendador.ciclo();
		esperarAte(() -> !pedidos().isEmpty() && "enviando".equals(pedidos().getFirst().get("descartada_motivo")), 15);
		long gasto = ms(agendador::encerrar);
		assertThat(gasto).isBetween(900L, 4500L);
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		assertThat(log.tem("WARNING", "Atendimento: envio ao cliente ainda em curso no desligamento: cancelado (não será refeito)")).isTrue();
		assertThat(pedidoUnico().get("descartada_motivo")).as("a marca fica para a subida").isEqualTo("enviando");
		evo.atrasar("sendtext", 0);
		estadoDoAgendador.zerar();
		assertThat(agendador.recuperarInterrompidos()).isEqualTo(1);
		assertThat(pedidos().getFirst().get("descartada_motivo")).isEqualTo("interrompido_no_envio");
		vencer(60);
		int antes = PonteDasFalsas.nuvemPedidos().size();
		rodarAgendador();
		assertThat(PonteDasFalsas.nuvemPedidos()).hasSize(antes);
		assertThat(pedidos()).hasSize(1);
	}

	// port: test_spec06_ia_respondendo.py::test_encerrar_grava_o_batimento
	@Test
	void ca12_36_o_batimento_e_gravado_no_fim_do_desligamento_limpo() {
		jdbc.sql("DELETE FROM meta WHERE chave = 'atendimento_vivo_em'").update();
		agendador.stop();
		assertThat(jdbc.sql("SELECT valor FROM meta WHERE chave = 'atendimento_vivo_em'").query(String.class).single()).isEqualTo(agora());
	}
}
