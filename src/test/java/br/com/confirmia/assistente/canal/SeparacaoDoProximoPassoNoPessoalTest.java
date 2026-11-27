package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.EntregaDaResposta;
import br.com.confirmia.assistente.atendimento.IaNaNuvem;
import br.com.confirmia.assistente.atendimento.ProximosPassos;
import br.com.confirmia.assistente.atendimento.Transferencias;

/** QA da fatia VP, garantia 7: no perfil PESSOAL, mesmo com a chave ligada, nada do próximo passo existe. */
@TestPropertySource(properties = "assistente.proximo-passo.ativo=true")
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(120)
class SeparacaoDoProximoPassoNoPessoalTest extends BaseDoTratador {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void garantia7_no_pessoal_nao_existem_os_beans_do_proximo_passo_mesmo_com_a_chave_ligada() {
		assertThat(contexto.getEnvironment().getProperty("assistente.perfil")).isEqualTo("PESSOAL");
		for (Class<?> c : new Class<?>[]{ProximosPassos.class, Transferencias.class, EntregaDaResposta.class, IaNaNuvem.class}) {
			assertThat(contexto.getBeansOfType(c)).as(c.getSimpleName()).isEmpty();
		}
	}
}
