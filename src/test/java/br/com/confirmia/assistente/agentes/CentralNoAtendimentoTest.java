package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.central.ConfigDaCentral;

/**
 * CA11a.2 (D3, garantia 8): no ATENDIMENTO não há bean {@code FerramentasDaCentral} nem {@code ConfigDaCentral}, o registro não
 * tem {@code central} e nenhum executor {@code central_*} existe: como o {@code central = None} do Python
 * (test_ca16_7_atendimento_sem_nenhuma_das_sete).
 */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(120)
class CentralNoAtendimentoTest extends BaseDoCerebro {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void ca11a_2_no_atendimento_nao_existe_bean_da_central_nem_a_configuracao_dela() throws Exception {
		assertThat(atendimento()).isTrue();
		assertThat(contexto.getBeansOfType(CentralDoCerebro.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(Class.forName("br.com.confirmia.assistente.central.FerramentasDaCentral"))).isEmpty();
		assertThat(contexto.getBeanNamesForType(ConfigDaCentral.class)).isEmpty();
	}

	// port: test_ca16_7_atendimento_sem_nenhuma_das_sete
	@Test
	void ca11a_2_no_atendimento_o_registro_nao_tem_central_nem_executor_central() {
		var registro = contexto.getBeanProvider(RegistroDeFerramentas.class).getIfAvailable();
		if (registro != null) {
			assertThat(registro.executores().keySet()).noneMatch(n -> n.startsWith("central"));
		}
		for (String nome : BaseDaCentral.NOMES) {
			assertThat(registro == null || !registro.executores().containsKey(nome)).as(nome).isTrue();
		}
	}
}
