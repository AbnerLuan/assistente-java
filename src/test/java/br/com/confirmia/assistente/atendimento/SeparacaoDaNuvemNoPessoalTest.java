package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.ClienteAnthropic;
import br.com.confirmia.assistente.canal.BaseDoTratador;

/**
 * CA12.39 (garantia 8), lado PESSOAL: não existem Agendador, IaNaNuvem nem a segunda instância do ClienteAnthropic, a tabela meta
 * não ganha atendimento_vivo_em, mesmo com as propriedades do agendador presentes.
 */
@TestPropertySource(properties = { "assistente.atendimento.concorrencia=0", "assistente.atendimento.modo-llm=lixo", "assistente.atendimento.tarefas-de-fundo=true" })
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(120)
class SeparacaoDaNuvemNoPessoalTest extends BaseDoTratador {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void ca12_39_no_pessoal_nao_existem_o_agendador_a_ia_na_nuvem_nem_a_segunda_instancia_do_cliente() {
		assertThat(contexto.getEnvironment().getProperty("assistente.perfil")).isEqualTo("PESSOAL");
		for (Class<?> c : new Class<?>[] { Agendador.class, IaNaNuvem.class, MontagemDoPedido.class, ProvedorDoAtendimento.class,
				EstadoDoAgendador.class, ReservasDaHora.class, EsperaDoDigitando.class, RecuperacaoDosComandos.class }) {
			assertThat(contexto.getBeansOfType(c)).as(c.getSimpleName()).isEmpty();
		}
		assertThat(contexto.getBeansOfType(ClienteAnthropic.class)).as("só o do cérebro do PESSOAL").hasSize(1);
	}

	@Test
	void ca12_39_no_pessoal_a_concorrencia_invalida_nao_derruba_e_meta_nao_ganha_o_batimento() {
		assertThat(contexto.getBeansOfType(Agendador.class)).isEmpty();
		assertThat(contar("meta", "chave = 'atendimento_vivo_em'")).isZero();
	}
}
