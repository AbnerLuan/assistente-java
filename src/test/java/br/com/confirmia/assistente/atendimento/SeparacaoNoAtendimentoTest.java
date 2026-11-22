package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;

/**
 * CA12.20 (garantia 8), lado ATENDIMENTO: a conversa antiga com destino AGENTE não chama o cérebro; não há tratador do PESSOAL,
 * laço de lembretes nem bean da Central; o canal recusa a instância sem atend-; todo bean de atendimento/ é do ATENDIMENTO.
 */
@Timeout(180)
class SeparacaoNoAtendimentoTest extends BaseDoAtendimento {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void ca12_20_nao_ha_bean_do_pessoal_nem_da_central_nem_laco_de_lembretes_ligado() {
		var achados = new ArrayList<String>();
		for (String nome : contexto.getBeanDefinitionNames()) {
			Class<?> tipo = contexto.getType(nome);
			if (tipo == null) {
				continue;
			}
			String simples = tipo.getSimpleName();
			if (simples.contains("TratadorDoPessoal") || simples.contains("CentralDoCerebro") || simples.contains("RespostaComLlm")
					|| simples.contains("LembretesDaCentral") || simples.contains("RevisoesDaCentral") || simples.contains("RotinaDaCentral")) {
				achados.add(nome + " : " + tipo.getName());
			}
		}
		assertThat(achados).isEmpty();
		contexto.getBeansOfType(SmartLifecycle.class).values().forEach(l -> {
			if (l.getClass().getSimpleName().contains("Lembretes")) {
				assertThat(l.isRunning()).as(l.getClass().getName()).isFalse();
			}
		});
	}

	@Test
	void ca12_20_todo_bean_de_atendimento_existe_aqui_e_o_processador_e_o_do_modulo() {
		for (Class<?> c : new Class<?>[] { ConfigDoAtendimento.class, ProcessadorDoModulo.class, ModuloAtendimento.class, EstadoDaConversa.class,
				BloqueiosDeContato.class, Modos.class, HorarioComercial.class, ComandosDoAtendente.class, Transferencias.class, Realertas.class,
				Retencao.class, EscolhaDoProvedor.class, TarefasDoAtendimento.class, ComandoDoColaborador.class, EmpresaDoAtendimento.class }) {
			assertThat(contexto.getBeansOfType(c)).as(c.getSimpleName()).isNotEmpty();
		}
		assertThat(contexto.getBeansOfType(EmpresaNaoConfigurada.class)).as("o padrão da D4 existe, mesmo trocado pelo de teste").hasSize(1);
		assertThat(contexto.getBeansOfType(ComandosDoColaborador.class)).hasSize(1);
	}

	// port: test_spec04_atendimento.py::test_conversa_antiga_com_destino_agente_nao_chama_claude
	@Test
	void ca12_20_a_conversa_antiga_com_destino_agente_nao_chama_o_cerebro_nem_a_anthropic() {
		conversa(numA, CLI, "individual", 1, "AGENTE", agenteAtivo(), 0, null);
		clienteDiz("oi");
		postar("atend-a", msg(CLI).audio(500));
		atendenteDiz("oi");
		aquietarAtendimento();
		assertThat(contar("mensagem", "jid = ?", CLI)).isZero();
		assertThat(contar("uso", "")).isZero();
		assertThat(PonteDasFalsas.anthropicPedidos()).isZero();
		assertThat(PonteDasFalsas.transcritorPedidos()).isZero();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec04_atendimento.py::test_barreira_canal_real_instancia_de_outro_perfil (D4 da spec 08)
	@Test
	void ca12_20_o_canal_recusa_a_instancia_sem_atend_e_nao_chama_a_evolution() {
		long alheio = semearNumero("alheia", "Alheia", 0, 1, "conectado", "5500000000077", null);
		long antes = evo.pedidos().size();
		var envio = enviar(canal(alheio), alheio, CLI, "não pode sair", null);
		assertThat(envio.ok()).isFalse();
		assertThat(evo.pedidos().size()).isEqualTo(antes);
		assertThat(log.tem("ERROR", "Instância alheia é do outro perfil")).as(log.tudo()).isTrue();
	}

	@Test
	void ca12_20_o_webhook_de_instancia_do_outro_perfil_nao_chega_ao_modulo() {
		semearNumero("pessoal", "Pessoal", 0, 1, "conectado", "5500000000078", null);
		postarJson("pessoal", msg(CLI).texto("oi").json());
		aquietarAtendimento();
		assertThat(contar("conversa", "numero_id = (SELECT id FROM numero WHERE instancia = 'pessoal')")).isZero();
	}
}
