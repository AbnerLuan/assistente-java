package br.com.confirmia.assistente.base.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.server.context.WebServerGracefulShutdownLifecycle;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import br.com.confirmia.assistente.base.teste.TesteBase;

/** Spec 19a, CA19.2: o PESSOAL não muda. O pior caso segue em 60 s e só o servidor e a fase dos lembretes têm prazo próprio. */
class PrazosDoPessoalTest extends TesteBase {

	@Autowired
	private ApplicationContext contexto;

	@Test
	@SuppressWarnings("unchecked")
	void ca19_2_o_pessoal_nao_muda_o_pior_caso_e_as_fases() {
		assertThat(PrazosDoDesligamento.PIOR_CASO).isEqualTo(Duration.ofSeconds(60));
		var processador = contexto.getBean("lifecycleProcessor");
		var prazos = (Map<Integer, Long>) ReflectionTestUtils.getField(processador, "timeoutsForShutdownPhases");
		assertThat(prazos.keySet()).as("só o servidor e a fase dos lembretes, como na 18b")
				.containsExactlyInAnyOrder(WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE, Integer.MAX_VALUE - 1000);
	}
}
