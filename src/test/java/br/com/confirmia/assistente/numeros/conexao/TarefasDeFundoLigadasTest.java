package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

/**
 * CA07.19 com {@code assistente.numeros.tarefas-de-fundo=true} (contexto proprio): a sincronizacao da subida
 * ({@code sincronizar_todos}) e a verificacao periodica sao agendadas. {@code sincronizacaoDaSubida()} e o que o
 * evento de aplicacao pronta chama; o teste o chama de novo depois de semear os numeros.
 */
@TestPropertySource(properties = "assistente.numeros.tarefas-de-fundo=true")
// O laço real de 5 min não pode sobreviver em cache e rodar no meio de outras classes (achado do revisor da spec 07)
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class TarefasDeFundoLigadasTest extends BaseDeConexao {

	@Autowired
	private TarefasDeFundo tarefas;

	@Test
	void ca07_19_a_chave_ligada_ativa_as_duas_tarefas() {
		assertThat(env.getProperty("assistente.numeros.tarefas-de-fundo")).isEqualTo("true");
		assertThat(tarefas.ativas()).isTrue();
		assertThat(tarefas.verificacaoAgendada()).isTrue();
	}

	// port: test_lifespan_cria_a_tarefa_de_verificacao
	@Test
	void ca07_19_a_subida_agenda_a_verificacao_periodica() {
		assertThat(tarefas.verificacaoAgendada()).isTrue();
	}

	@Test
	void ca07_19_sincroniza_o_webhook_dos_ativos_do_perfil_por_principal_desc_e_id() throws Exception {
		semearNumero("c");
		semearNumero("b");
		semearNumero("inativo", "Inativo", 0, 0, "desconhecido", null, null);
		semearNumero("atend-x"); // do outro perfil: nunca e sincronizado
		evo.zerar();
		tarefas.sincronizacaoDaSubida().get(30, TimeUnit.SECONDS);
		assertThat(evo.chamadas("webhook").stream().map(p -> p.caminho()).toList())
				.containsExactly("/webhook/set/" + principal(), "/webhook/set/c", "/webhook/set/b");
		assertThat(evo.webhook("c")).isEqualTo(corpoEsperadoDoWebhook("c"));
	}

	@Test
	void ca07_19_a_sincronizacao_nao_espera_a_evolution() throws Exception {
		evo.atrasar("webhook", 700);
		var futuro = tarefas.sincronizacaoDaSubida();
		assertThat(futuro.isDone()).as("a chamada volta antes de a Evolution responder").isFalse();
		futuro.get(30, TimeUnit.SECONDS);
		assertThat(evo.chamadas("webhook")).isNotEmpty();
	}

	@Test
	void ca07_19_evolution_fora_so_gera_log_e_a_sincronizacao_continua_nos_outros(CapturedOutput saida) throws Exception {
		semearNumero("b");
		evo.zerar(); // as chamadas de outros testes não entram na conferência
		evo.instancia(principal(), "open", JID_PRINCIPAL);
		evo.falhar("webhook", "500");
		var futuro = tarefas.sincronizacaoDaSubida();
		futuro.get(30, TimeUnit.SECONDS);
		assertThat(futuro.isCompletedExceptionally()).isFalse();
		// A sincronização da subida (ApplicationReady, em segundo plano) pode ainda gravar a sua chamada ao principal na Evolution
		// falsa compartilhada: o que importa é que o principal falhou e, mesmo assim, o "b" foi chamado, uma vez, depois dele.
		var caminhos = evo.chamadas("webhook").stream().map(c -> c.caminho()).toList();
		assertThat(caminhos).containsSubsequence("/webhook/set/" + principal(), "/webhook/set/b");
		assertThat(caminhos.stream().filter(c -> c.equals("/webhook/set/b")).count()).isEqualTo(1);
		assertThat(saida.getAll()).contains("Webhook da instância b não sincronizado");
	}
}
