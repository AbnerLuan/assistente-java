package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

/**
 * D11: com assistente.atendimento.tarefas-de-fundo=true o {@code TarefasDoAtendimento} (SmartLifecycle) sobe o laço de realertas
 * (a cada 60 s: realertar e dormir) e o da retenção (dorme até as 04:00 do Clock). Contexto próprio, descartado ao fim da classe.
 */
@TestPropertySource(properties = "assistente.atendimento.tarefas-de-fundo=true")
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(240)
class TarefasDeFundoLigadasTest extends BaseDoAtendimento {

	@Autowired
	private TarefasDoAtendimento tarefas;

	@Test
	void d11_os_lacos_estao_rodando_e_param_no_stop_sem_demora() {
		var ciclo = (SmartLifecycle) tarefas;
		assertThat(ciclo.isRunning()).isTrue();
		long t0 = System.nanoTime();
		ciclo.stop();
		assertThat(ciclo.isRunning()).isFalse();
		assertThat(Duration.ofNanos(System.nanoTime() - t0)).as("o stop não espera os 60 s do laço").isLessThan(Duration.ofSeconds(10));
		ciclo.start();
		assertThat(ciclo.isRunning()).isTrue();
	}

	@Test
	void d11_o_laco_de_realertas_roda_sozinho_e_envia_o_realerta_sem_chamada_direta() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", 10);
		postar("atend-a", msg(CLI).texto("oi").push("Maria"));
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		estado.transferir(c, "x", "ia");
		transferencias.avisar(c, null, null);
		relogio.avancar(Duration.ofMinutes(10));
		esperarAte(() -> envios().stream().filter(e -> e.number().equals(GRUPO_INTERNO)).count() >= 2, 100);
		assertThat(envios().stream().filter(e -> e.number().equals(GRUPO_INTERNO)).map(Enviado::text).toList().get(1))
				.startsWith("⏰ Ainda aguardando (há 10 min)\n");
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(1);
	}

	@Test
	void d11_um_numero_do_outro_perfil_ou_uma_falha_no_ciclo_nao_derruba_o_laco() {
		// o laço nunca morre por exceção: um ciclo com a Evolution fora só loga e o próximo roda
		config(numA, "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", 10);
		postar("atend-a", msg(CLI).texto("oi"));
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		estado.transferir(c, "x", "ia");
		evo.falhar("sendtext", "500");
		relogio.avancar(Duration.ofMinutes(10));
		assertThat(realertas.realertar()).isZero();
		assertThat(((SmartLifecycle) tarefas).isRunning()).isTrue();
	}
}
