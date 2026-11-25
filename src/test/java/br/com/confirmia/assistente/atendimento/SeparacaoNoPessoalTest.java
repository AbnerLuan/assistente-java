package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.canal.BaseDoTratador;
import br.com.confirmia.assistente.webhook.ProcessadorDoAtendimento;

/**
 * CA12.20 (garantia 8), lado PESSOAL: com assistente.perfil=PESSOAL não existe nenhum bean de atendimento/ (nem processador, nem
 * laços, nem ConfigDoAtendimento), e ATENDIMENTO_PROVEDOR=xyz (e os dias de retenção inválidos, e as tarefas ligadas) não
 * derrubam a subida: no PESSOAL essas variáveis nem são lidas, como o módulo nem é importado no Python.
 */
@TestPropertySource(properties = {"assistente.atendimento.provedor=xyz", "assistente.atendimento.retencao-mensagens-dias=0",
		"assistente.atendimento.retencao-pedidos-dias=abc", "assistente.atendimento.tarefas-de-fundo=true"})
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(120)
@org.junit.jupiter.api.extension.ExtendWith(br.com.confirmia.assistente.base.teste.ClienteDoTeste.class)
class SeparacaoNoPessoalTest extends BaseDoTratador {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void ca12_20_no_pessoal_a_subida_com_provedor_invalido_e_dias_invalidos_nao_derruba() {
		assertThat(contexto.getEnvironment().getProperty("assistente.perfil")).isEqualTo("PESSOAL");
		assertThat(contexto.getEnvironment().getProperty("assistente.atendimento.provedor")).isEqualTo("xyz");
		assertThat(((org.springframework.context.ConfigurableApplicationContext) contexto).isActive()).isTrue();
	}

	@Test
	void ca12_20_no_pessoal_nao_existe_nenhum_bean_de_atendimento() {
		var achados = new ArrayList<String>();
		for (String nome : contexto.getBeanDefinitionNames()) {
			Class<?> tipo = contexto.getType(nome);
			if (tipo != null && tipo.getPackageName().equals("br.com.confirmia.assistente.atendimento")) {
				achados.add(nome + " : " + tipo.getName());
			}
		}
		assertThat(achados).isEmpty();
		for (Class<?> c : new Class<?>[]{ConfigDoAtendimento.class, ProcessadorDoModulo.class, TarefasDoAtendimento.class, Realertas.class,
				Retencao.class, EscolhaDoProvedor.class, ModuloAtendimento.class, EstadoDaConversa.class, EmpresaDoAtendimento.class}) {
			assertThat(contexto.getBeansOfType(c)).as(c.getSimpleName()).isEmpty();
		}
	}

	@Test
	void ca12_20_no_pessoal_o_processador_do_atendimento_e_o_padrao_da_spec_03_e_nunca_o_do_modulo() {
		var processadores = contexto.getBeansOfType(ProcessadorDoAtendimento.class);
		assertThat(processadores).hasSize(1);
		assertThat(processadores.values().iterator().next()).isNotInstanceOf(ProcessadorDoModulo.class);
	}

	// port: test_spec04_atendimento.py::test_ca04_3_pessoal_fromme_sem_registro_nao_grava_nada
	@Test
	void ca12_20_o_fromme_sem_registro_no_pessoal_nao_grava_nada() {
		long c = autorizada(CLIENTE);
		postar(msg(CLIENTE).deMim().texto("eu mesmo escrevi"));
		postar(msg(CLIENTE).deMim().texto("outra"));
		aquietar();
		assertThat(contar("mensagem", "conversa_id = ?", c)).isZero();
		assertThat(contar("atendimento_conversa", "")).isZero();
		assertThat(contar("atendimento_evento", "")).isZero();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca12_20_no_pessoal_o_nome_do_modulo_nao_aparece_em_nenhum_log_de_subida() {
		assertThat(log.tudo()).doesNotContain("Atendimento:");
	}
}
