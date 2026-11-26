package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * D9 (subida) e CA12.27/CA12.35 com as tarefas de fundo LIGADAS (assistente.atendimento.tarefas-de-fundo=true): a subida recupera e o
 * laço do agendador (a cada 2 s) processa sozinho a conversa vencida e grava o batimento. Contexto à parte (DirtiesContext).
 */
@TestPropertySource(properties = "assistente.atendimento.tarefas-de-fundo=true")
@Import(TarefasDoAgendadorTest.Marca.class)
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(240)
class TarefasDoAgendadorTest extends BaseDaNuvem {

	static final List<String> CHAMADAS = new CopyOnWriteArrayList<>();

	@TestConfiguration
	static class Marca {

		@Bean
		@Primary
		RecuperacaoDosComandos recuperacaoDeTeste() {
			return () -> CHAMADAS.add("recuperar@" + br.com.confirmia.assistente.base.cliente.ContextoDoCliente.exigir());
		}
	}

	// port: test_spec05_endpoint_sombra.py::test_lifespan_do_atendimento_cria_o_agendador, test_ca05_12_laco_real_recupera_antes_do_primeiro_ciclo
	@Test
	void ca12_35_a_subida_chama_a_recuperacao_dos_comandos_uma_vez_e_o_laco_esta_de_pe() {
		// F3a: uma vez por cliente ativo (o banco compartilhado ainda pode ter o cliente B de uma classe de teste anterior: a subida sobe antes da limpeza)
		assertThat(CHAMADAS).contains("recuperar@1").doesNotHaveDuplicates().allMatch(c -> c.startsWith("recuperar@"));
		assertThat(agendador).isNotNull();
	}

	// port: test_spec06_ia_respondendo.py::test_laco_grava_o_batimento_no_primeiro_ciclo
	@Test
	void ca12_27_o_laco_processa_a_conversa_vencida_sozinho_e_grava_o_batimento() {
		PonteDasFalsas.nuvemPadrao(Nuvem.naoResponder("x"));
		ligarSombra();
		cliente("oi");
		vencer();
		esperarAte(() -> !pedidos().isEmpty() && pedidos().getFirst().get("concluido_em") != null, 20);
		assertThat(pedidoUnico().get("acao")).isEqualTo("nao_responder");
		assertThat(jdbc.sql("SELECT count(*) FROM meta WHERE chave = 'atendimento_vivo_em'").query(Long.class).single()).isEqualTo(1L);
	}

	// port: test_spec05_endpoint_sombra.py::test_laco_nao_morre_com_excecao_no_ciclo
	@Test
	void ca12_27_o_laco_nao_morre_com_excecao_no_ciclo() {
		PonteDasFalsas.nuvemPadrao(Nuvem.naoResponder("x"));
		ligarSombra();
		cliente("oi");
		vencer();
		PostgresDeTeste.tirarTabela("atendimento_conversa");
		try {
			esperarAte(() -> log.tem("ERROR", "Tarefa agendador: falha no cliente 1"), 20);
		}
		finally {
			PostgresDeTeste.devolverTabela("atendimento_conversa");
		}
		esperarAte(() -> !pedidos().isEmpty(), 20);
	}
}
