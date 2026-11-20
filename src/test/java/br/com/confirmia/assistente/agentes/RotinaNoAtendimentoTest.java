package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.central.CentralFalsa;
import br.com.confirmia.assistente.central.LembretesDaCentral;
import br.com.confirmia.assistente.central.RepositorioDaCentral;
import br.com.confirmia.assistente.central.RevisoesDaCentral;
import br.com.confirmia.assistente.central.RotinaDaCentral;

/**
 * CA11b.13 (D9, CA19.8 e CA34.7 do Python): no ATENDIMENTO nao ha rotina, nem ferramenta, nem consulta, mesmo com as tarefas de
 * fundo ligadas: nenhum bean das rotinas da Central, nenhum executor de pendencia ou revisao, e a Central falsa nao recebe nada.
 * (A recusa das variaveis CENTRAL_* no ATENDIMENTO e do {@code nucleo/Perfil} e ja tem teste na spec 04: reaproveitado,
 * port: test_ca19_8_atendimento_recusa_variaveis_da_central, test_ca34_7_atendimento_recusa_as_variaveis_da_central =
 * SubidaDaAplicacaoTest::ca02_5_variavel_central_no_ambiente_do_atendimento_derruba_a_subida_e_so_o_nome_vai_na_mensagem.)
 */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste",
		"assistente.central.tarefas-de-fundo=true" })
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(120)
class RotinaNoAtendimentoTest extends BaseDoCerebro {

	@Autowired
	private ApplicationContext contexto;

	/** A CentralFalsa e compartilhada na JVM: pedidos de outras classes nao podem vazar para o "nao recebe nada". */
	@org.junit.jupiter.api.BeforeEach
	void zerarACentralFalsaCompartilhada() {
		CentralFalsa.compartilhada().zerar();
	}

	// port: test_ca19_8_ciclo_de_vida_atendimento_nao_cria_a_tarefa, test_ca34_7_atendimento_ciclo_de_vida_nao_cria_a_tarefa_nem_consulta
	@Test
	void ca11b_13_no_atendimento_nao_ha_rotina_nem_beans_das_rotinas_nem_consulta() {
		assertThat(atendimento()).isTrue();
		for (Class<?> tipo : java.util.List.of(RotinaDaCentral.class, LembretesDaCentral.class, RevisoesDaCentral.class,
				RepositorioDaCentral.class, CentralDoCerebro.class)) {
			assertThat(contexto.getBeanNamesForType(tipo)).as(tipo.getSimpleName()).isEmpty();
		}
		assertThat(CentralFalsa.compartilhada().pedidos()).isEmpty();
	}

	// port: test_ca19_8_atendimento_sem_as_ferramentas_nem_o_modulo, test_ca34_7_atendimento_sem_a_ferramenta_nem_o_modulo
	@Test
	void ca11b_13_no_atendimento_nao_ha_ferramenta_de_pendencia_nem_de_revisao() {
		var registro = contexto.getBeanProvider(RegistroDeFerramentas.class).getIfAvailable();
		for (String nome : PendenciasCentralTest.NOMES_11B) {
			assertThat(registro == null || !registro.executores().containsKey(nome)).as(nome).isTrue();
		}
		if (registro != null) {
			assertThat(registro.executores().keySet()).noneMatch(n -> n.startsWith("central"));
		}
	}
}
