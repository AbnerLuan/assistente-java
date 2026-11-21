package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;

/**
 * CA12.2/D11: com assistente.atendimento.tarefas-de-fundo=false (o padrão do profile test) os laços de realertas e de retenção
 * não sobem; os testes chamam Realertas#realertar e Retencao#expurgar direto. Chamar direto não depende do laço.
 */
@Timeout(120)
class TarefasDeFundoDesligadasTest extends BaseDoAtendimento {

	@Autowired
	private TarefasDoAtendimento tarefas;

	@Test
	void d11_o_bean_existe_mas_os_lacos_nao_estao_rodando_com_a_chave_desligada() {
		assertThat(tarefas).isInstanceOf(SmartLifecycle.class);
		assertThat(((SmartLifecycle) tarefas).isRunning()).isFalse();
	}

	@Test
	void d11_a_chave_vale_false_no_profile_test() {
		assertThat(env.getProperty("assistente.atendimento.tarefas-de-fundo")).isEqualTo("false");
	}

	@Test
	void d11_sem_o_laco_nada_realerta_sozinho_so_a_chamada_direta() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", 10);
		postar("atend-a", msg(CLI).texto("oi").push("Maria"));
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		estado.transferir(c, "x", "ia");
		transferencias.avisar(c, null, null);
		relogio.avancar(java.time.Duration.ofMinutes(30));
		dormir(1500);
		assertThat(envios().stream().filter(e -> e.number().equals(GRUPO_INTERNO))).hasSize(1);
		assertThat(realertas.realertar()).isEqualTo(1);
	}
}
