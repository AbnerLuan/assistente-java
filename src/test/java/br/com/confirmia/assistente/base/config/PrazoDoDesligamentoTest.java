package br.com.confirmia.assistente.base.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import org.springframework.context.support.DefaultLifecycleProcessor;
import org.springframework.test.util.ReflectionTestUtils;

import br.com.confirmia.assistente.logs.GravadorDeLogs;
import br.com.confirmia.assistente.base.teste.PropriedadesDoMain;
import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * Spec 18b, D9 (CA18.12): os prazos do desligamento ordenado. Le o {@code application.properties} da producao (do disco: o de
 * {@code src/test/resources} o esconde), o {@code DefaultLifecycleProcessor} do contexto e as constantes. A comparacao com o
 * {@code stop_grace_period} do compose fica na 18c (CA18.22).
 */
class PrazoDoDesligamentoTest extends TesteBase {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void ca18_12_a_producao_liga_o_desligamento_gracioso_do_servidor() {
		assertThat(PropriedadesDoMain.ler("server.shutdown")).isEqualTo("graceful");
	}

	@Test
	@SuppressWarnings("unchecked")
	void ca18_12_o_lifecycle_processor_tem_prazo_por_fase_25_s_no_tomcat_e_30_s_nos_lembretes() {
		var processador = contexto.getBean("lifecycleProcessor");
		assertThat(processador).isInstanceOf(DefaultLifecycleProcessor.class);
		var prazos = (Map<Integer, Long>) ReflectionTestUtils.getField(processador, "timeoutsForShutdownPhases");
		assertThat(prazos).as("setTimeoutsForShutdownPhases (D9)").isNotNull().isNotEmpty();
		assertThat(prazos.get(Integer.MAX_VALUE - 1000)).as("fase dos lembretes e da Central").isEqualTo(30_000L);
		assertThat(prazos.values()).as("a fase do Tomcat gracioso e da drenagem").contains(25_000L);
		assertThat(prazos.values()).allMatch(ms -> ms <= 30_000L);
	}

	@Test
	void ca18_12_as_constantes_dos_prazos() {
		assertThat(PrazosDoDesligamento.PRAZO_HTTP_E_WEBHOOK).isEqualTo(Duration.ofSeconds(25));
		assertThat(PrazosDoDesligamento.PRAZO_LEMBRETES).isEqualTo(Duration.ofSeconds(30));
		assertThat(PrazosDoDesligamento.PRAZO_LOGS).isEqualTo(Duration.ofSeconds(5));
		assertThat(PrazosDoDesligamento.PIOR_CASO).isEqualTo(Duration.ofSeconds(60));
		assertThat(GravadorDeLogs.PRAZO_LOGS_NO_DESLIGAMENTO).isEqualTo(PrazosDoDesligamento.PRAZO_LOGS);
	}

	@Test
	void ca18_12_lembretes_e_central_esperam_20_s_mais_10_s_de_cancelamento() throws Exception {
		var lembretes = Class.forName("br.com.confirmia.assistente.agentes.DisparoDeLembretes");
		assertThat(ReflectionTestUtils.getField(lembretes, "PRAZO_NO_DESLIGAMENTO_S")).isEqualTo(20);
		var central = Class.forName("br.com.confirmia.assistente.central.RotinaDaCentral");
		var construtor = central.getDeclaredConstructors()[0];
		String padrao = null;
		for (var parametro : construtor.getParameters()) {
			Value v = parametro.getAnnotation(Value.class);
			if (v != null && v.value().contains("prazo-no-desligamento")) {
				padrao = v.value();
			}
		}
		assertThat(padrao).contains(":20s}");
		assertThat(PrazosDoDesligamento.PRAZO_LEMBRETES).isEqualTo(Duration.ofSeconds(20).plusSeconds(10));
	}

	@Test
	void ca18_12_o_pior_caso_e_a_soma_das_tres_fases() {
		assertThat(PrazosDoDesligamento.PIOR_CASO).isEqualTo(PrazosDoDesligamento.PRAZO_HTTP_E_WEBHOOK
				.plus(PrazosDoDesligamento.PRAZO_LEMBRETES).plus(PrazosDoDesligamento.PRAZO_LOGS));
	}
}
