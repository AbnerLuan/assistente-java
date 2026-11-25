package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.Mockito;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * Achados do revisor no envio da 12b (testes vermelhos, sem correção de produção). No Python não há {@code await} entre o sendText
 * confirmado e o INSERT da mensagem 'assistant' (agendador.py:518-529), nem entre este e o {@code reserva.soltar(1)} (:525-529, :646-648).
 */
@Timeout(240)
class AchadosDoEnvioDoRevisorTest extends BaseDosPortesFinais {

	@MockitoSpyBean
	private TravasDeEnvio travasEspia;
	@MockitoSpyBean
	private EstadoDaConversa estadoEspia;

	// port: agendador.py:518-529 (garantia 9: sendText ok => a mensagem 'assistant' é gravada; só um await cancelaria, e não há um ali)
	@Test
	void ca12_30_interrupcao_depois_do_sendtext_confirmado_ainda_grava_a_mensagem_assistant() {
		responderCom("resposta entregue");
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		// O desligamento chega logo depois de a resposta do sendText ter sido lida (a trava de envio acabou de voltar).
		Mockito.doAnswer(chamada -> {
			Object r = chamada.callRealMethod();
			Thread.currentThread().interrupt();
			return r;
		}).when(travasEspia).comTrava(any(), anyLong(), any(), any());
		rodarAgendador();
		Thread.interrupted();
		assertThat(enviadasAo(CLI)).as("o texto foi entregue à Evolution").containsExactly("resposta entregue");
		assertThat(papeis(numA, CLI)).as("e a mensagem assistant tem de estar gravada").containsExactly("user", "assistant");
	}

	// port: agendador.py:525-529 e 646-648 (INSERT da assistant e reserva.soltar(1) sem await entre eles: ninguém vê a contagem dupla)
	@Test
	void ca12_33_outra_conversa_nao_ve_a_mensagem_gravada_e_a_reserva_ao_mesmo_tempo() throws Exception {
		responderCom("uma");
		ligar("ia_primeiro", "max_respostas_hora", 2);
		cliente("oi");
		vencer();
		var disparado = new AtomicBoolean();
		var outra = new Thread[1];
		// Na janela logo depois do commit do INSERT da assistant de A e antes do soltar da reserva, a conversa B chega e confere o limite.
		Mockito.doAnswer(chamada -> {
			chamada.callRealMethod();
			boolean gravada = jdbc.sql("SELECT count(*) FROM mensagem WHERE papel = 'assistant'").query(Long.class).single() >= 1;
			if (gravada && disparado.compareAndSet(false, true)) {
				outra[0] = Thread.ofVirtual().start(Propaga.run(() -> {
					clienteEm("atend-a", numA, CLI2, "oi");
					vencer();
					esperar(agendador.ciclo());
				}));
				outra[0].join(4000);
			}
			return null;
		}).when(estadoEspia).emTransacao(any(Runnable.class));
		rodarAgendador();
		assertThat(disparado.get()).as("a janela do INSERT da assistant foi atingida").isTrue();
		outra[0].join(20_000);
		long b = conversaId(numA, CLI2);
		assertThat(linhaDe(b).get("estado")).as("B (1 + 1 de A = 2, dentro do limite de 2) não pode cair em limite_hora").isEqualTo("ia");
		assertThat(linhaDe(b).get("motivo_transferencia")).isNull();
		assertThat(enviadasAo(CLI2)).containsExactly("uma");
	}
}
