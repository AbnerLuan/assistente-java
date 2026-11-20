package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.annotation.DirtiesContext.ClassMode;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.webhook.TratadorDeMensagem;

/**
 * CA08.29 (garantia 8) no ATENDIMENTO: não há laço de lembretes nem TratadorDoPessoal; nenhum envio sai pelo PESSOAL, e o
 * AfterEach da base confere que nenhum pedido chegou a instância fora de atend-*.
 */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste",
		"assistente.lembretes.tarefas-de-fundo=true" })
@DirtiesContext(classMode = ClassMode.AFTER_CLASS)
@Timeout(90)
class PerfilAtendimentoNoEnvioTest extends BaseDoTratador {

	@Autowired
	private ApplicationContext contexto;

	@Test
	void ca08_29_no_atendimento_nao_ha_tratador_do_pessoal() {
		assertThat(atendimento()).isTrue();
		var tratadores = contexto.getBeansOfType(TratadorDeMensagem.class).values();
		assertThat(tratadores).noneMatch(t -> t.getClass().getSimpleName().contains("TratadorDoPessoal"));
	}

	@Test
	void ca08_29_no_atendimento_nao_ha_laco_de_lembretes_mesmo_com_a_chave_ligada() {
		var lembretes = contexto.getBeansOfType(br.com.confirmia.assistente.agentes.DisparoDeLembretes.class).values();
		for (var l : lembretes) {
			assertThat(((SmartLifecycle) l).isRunning()).isFalse();
		}
		long c = autorizada(CLIENTE);
		semearLembrete(c, "nao sai", agoraMais(-60));
		dormir(1500);
		lembretes.forEach(l -> {
			if (l instanceof br.com.confirmia.assistente.agentes.DisparoDeLembretes d) {
				d.verificarUmaVez();
			}
		});
		assertThat(envios()).isEmpty();
	}

	@Test
	void ca08_29_mensagem_no_atendimento_nao_passa_pelo_tratador_do_pessoal() {
		long c = autorizada(CLIENTE);
		var m = msg(CLIENTE).texto("ANOTAR nao deve executar");
		postar(m);
		// o receptor da spec 03 processou (dedupe gravado), mas nenhum tratador do PESSOAL tocou na mensagem
		esperarAte(() -> eventosRegistrados(idPrincipal, m.id()) == 1, 10);
		aquietarSemFato();
		assertThat(fatos(c)).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(cerebro.chamadas()).isEmpty();
	}

	private void aquietarSemFato() {
		dormir(1200);
	}

	@Test
	void ca08_29_o_envio_pelo_canal_so_aceita_instancia_atend() {
		long b = numeroBeta();
		var envio = enviar(canal(b), b, CLIENTE, "oi", null);
		assertThat(envio.ok()).isTrue();
		assertThat(evo.chamadas("sendtext").getFirst().caminho()).isEqualTo("/message/sendText/atend-beta");
	}
}
