package br.com.confirmia.assistente.base.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.test.util.ReflectionTestUtils;

import br.com.confirmia.assistente.atendimento.BaseDoAtendimento;

/**
 * Spec 19a, D5 (CA19.2): o desligamento do perfil ATENDIMENTO. O agendador (fase MAX-2100) e os comandos do colaborador (MAX-2200) ganham
 * prazo próprio, e o pior caso (85 s) é a soma das fases. O PESSOAL (60 s) não muda: ver {@link PrazosDoPessoalTest}.
 */
class PrazosDoAtendimentoTest extends BaseDoAtendimento {

	@Autowired
	private ApplicationContext contexto;

	@SuppressWarnings("unchecked")
	private Map<Integer, Long> prazos() {
		var processador = contexto.getBean("lifecycleProcessor");
		return (Map<Integer, Long>) ReflectionTestUtils.getField(processador, "timeoutsForShutdownPhases");
	}

	@Test
	void ca19_2_as_constantes_dos_prazos_e_o_pior_caso_do_atendimento() {
		assertThat(PrazosDoDesligamento.PRAZO_AGENDADOR).isEqualTo(Duration.ofSeconds(20));
		assertThat(PrazosDoDesligamento.PRAZO_COMANDOS).isEqualTo(Duration.ofSeconds(5));
		assertThat(PrazosDoDesligamento.PIOR_CASO_ATENDIMENTO).isEqualTo(Duration.ofSeconds(85));
		assertThat(PrazosDoDesligamento.PIOR_CASO_ATENDIMENTO).isEqualTo(PrazosDoDesligamento.PRAZO_HTTP_E_WEBHOOK
				.plus(PrazosDoDesligamento.PRAZO_LEMBRETES).plus(PrazosDoDesligamento.PRAZO_AGENDADOR)
				.plus(PrazosDoDesligamento.PRAZO_COMANDOS).plus(PrazosDoDesligamento.PRAZO_LOGS));
		// a espera dos envios (15 s) mais 5 s para cancelar e gravar o batimento
		assertThat(PrazosDoDesligamento.PRAZO_AGENDADOR).isEqualTo(Duration.ofSeconds(15).plusSeconds(5));
	}

	@Test
	void ca19_2_todo_smart_lifecycle_do_perfil_esta_numa_fase_com_prazo_explicito() {
		var prazos = prazos();
		var sem = new TreeMap<String, Integer>();
		var vistos = new TreeMap<String, Integer>();
		contexto.getBeansOfType(SmartLifecycle.class).forEach((nome, bean) -> {
			vistos.put(bean.getClass().getSimpleName(), bean.getPhase());
			// O único do framework fora do mapa: o do sistema de log do Boot, que só desliga o logger depois de todas as fases
			boolean logDoBoot = bean.getClass().getName().startsWith("org.springframework.boot.context.logging.");
			if (!logDoBoot && !prazos.containsKey(bean.getPhase())) {
				sem.put(nome + " (" + bean.getClass().getName() + ")", bean.getPhase());
			}
		});
		assertThat(vistos).as("o agendador e os comandos do colaborador são SmartLifecycle deste perfil")
				.containsKeys("Agendador", "ComandosDoColaborador");
		assertThat(sem).as("SmartLifecycle numa fase sem prazo explícito no PrazosDoDesligamento").isEmpty();
	}

	@Test
	void ca19_2_o_agendador_tem_20_s_e_os_comandos_5_s() {
		var prazos = prazos();
		assertThat(prazos.get(Integer.MAX_VALUE - 2100)).isEqualTo(20_000L);
		assertThat(prazos.get(Integer.MAX_VALUE - 2200)).isEqualTo(5_000L);
	}

	@Test
	void ca19_2_o_pior_caso_e_a_soma_dos_prazos_das_fases() {
		long soma = prazos().values().stream().mapToLong(Long::longValue).sum();
		assertThat(Duration.ofMillis(soma)).isEqualTo(PrazosDoDesligamento.PIOR_CASO_ATENDIMENTO);
	}
}
