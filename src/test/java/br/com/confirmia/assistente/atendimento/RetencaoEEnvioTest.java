package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA12.19 (a exclusão do titular espera o lock da conversa) e CA12.30 (a entrega do agendador só pela instância da tabela do perfil
 * ATENDIMENTO, spec 08 CA08.8). Portes de test_spec08_retencao_titular.py.
 */
@Timeout(240)
class RetencaoEEnvioTest extends BaseDosPortesFinais {

	// port: test_spec08_retencao_titular.py::test_ca08_5_espera_o_lock_da_conversa
	// No Python quem espera o lock é a rota DELETE /api/atendimento/contatos (rotas.py:909; "quem chama segura o lock da conversa",
	// retencao.py:161); apagar_titular em si não pega lock. A rota ainda não existe no Java: aqui vale o contrato de retencao.apagarTitular
	// chamada sob o lock (o outro dono do lock espera a exclusão acabar e já não encontra a conversa).
	@Test
	void ca12_19_apagar_titular_sob_o_lock_da_conversa_serializa_com_quem_espera_o_mesmo_lock() throws Exception {
		long alvo = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(alvo, "user", "oi", agora());
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var viu = new java.util.concurrent.atomic.AtomicReference<Long>();
		var apagou = new java.util.concurrent.atomic.AtomicReference<java.util.Map<String, Long>>();
		var chamador = Thread.ofVirtual().start(Propaga.run(() -> locks.comLock(numA, CLI, () -> {
			segurando.countDown();
			try {
				soltar.await(30, TimeUnit.SECONDS);
			}
			catch (InterruptedException interrompida) {
				Thread.currentThread().interrupt();
			}
			apagou.set(retencao.apagarTitular(numA, CLI));
			return null;
		})));
		esperarLatch(segurando);
		var concorrente = Thread.ofVirtual().start(Propaga.run(() -> locks.comLock(numA, CLI, () -> {
			viu.set(conversaId(numA, CLI));
			return null;
		})));
		dormir(300);
		assertThat(concorrente.isAlive()).as("entrou no lock da conversa enquanto o chamador o segurava").isTrue();
		assertThat(conversaId(numA, CLI)).isNotNull();
		soltar.countDown();
		chamador.join(10_000);
		concorrente.join(10_000);
		assertThat(chamador.isAlive()).isFalse();
		assertThat(concorrente.isAlive()).isFalse();
		assertThat(apagou.get().get("conversas")).isEqualTo(1L);
		assertThat(viu.get()).as("o concorrente só entrou depois da exclusão").isNull();
		assertThat(conversaId(numA, CLI)).isNull();
		assertThat(locks.quantos()).isZero();
	}

	// port: test_spec08_retencao_titular.py::test_ca08_5_lock_de_outro_numero_nao_bloqueia
	@Test
	void ca12_19_o_lock_do_mesmo_jid_em_outro_numero_nao_bloqueia_a_exclusao() throws Exception {
		semearConversa(numA, CLI, "Maria", "ia");
		semearConversa(numB, CLI, "Maria", "ia");
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var dono = Thread.ofVirtual().start(Propaga.run(() -> locks.comLock(numB, CLI, () -> {
			segurando.countDown();
			try {
				soltar.await(30, TimeUnit.SECONDS);
			}
			catch (InterruptedException interrompida) {
				Thread.currentThread().interrupt();
			}
			return null;
		})));
		esperarLatch(segurando);
		var r = new java.util.concurrent.atomic.AtomicReference<java.util.Map<String, Long>>();
		var apagar = Thread.ofVirtual().start(Propaga.run(() -> r.set(retencao.apagarTitular(numA, CLI))));
		apagar.join(5000);
		soltar.countDown();
		dono.join(10_000);
		assertThat(apagar.isAlive()).as("o lock de outro número bloqueou").isFalse();
		assertThat(r.get().get("conversas")).isEqualTo(1L);
		assertThat(conversaId(numB, CLI)).isNotNull();
	}

	// --- CA08.8: a entrega do agendador ---

	private long prontaParaResponder(long numeroId) {
		long c = semearConversa(numeroId, CLI, "Maria", "ia");
		semearMensagem(c, "user", "tem horário amanhã?", agora());
		config(numeroId, "modo", "ia_primeiro");
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ?, ultimo_cliente_em = ? WHERE conversa_id = ?").params(agora(), agora(), c)
				.update();
		vencer();
		return c;
	}

	// port: test_spec08_retencao_titular.py::test_ca08_8_envio_controle_entrega_do_agendador_chama_a_instancia_da_tabela
	@Test
	void ca12_30_a_entrega_do_agendador_chama_a_instancia_da_tabela() {
		long c = prontaParaResponder(numA);
		agendador.processar(c, numA, CLI);
		var caminhos = evo.pedidos().stream().map(p -> p.caminho()).toList();
		assertThat(caminhos).as("controle: a entrega pela instância da tabela não chegou à falsa").isNotEmpty();
		assertThat(caminhos).allMatch(cam -> cam.endsWith("/atend-a"));
		assertThat(caminhos).anyMatch(cam -> cam.endsWith("/message/sendText/atend-a"));
	}

	// port: test_spec08_retencao_titular.py::test_ca08_8_envio_entrega_do_agendador_com_numero_do_pessoal_nada_no_mock
	@Test
	void ca12_30_a_entrega_com_numero_do_pessoal_nada_chega_a_evolution_e_o_pedido_fica_erro_envio() {
		long intrusa = semearNumero("teste-pessoal", "Pessoal", 0, 1, "conectado", "5500000000024", null);
		long c = prontaParaResponder(intrusa);
		agendador.processar(c, intrusa, CLI);
		assertThat(evo.pedidos()).isEmpty();
		var ultimo = pedidosDe(c).getLast();
		assertThat(num(ultimo.get("enviadas"))).isZero();
		assertThat(ultimo.get("descartada_motivo")).isEqualTo("erro_envio");
	}

	// port: test_spec08_retencao_titular.py::test_ca08_8_envio_entrega_do_agendador_com_numero_fora_da_tabela_nada_no_mock
	@Test
	void ca12_30_a_entrega_com_numero_fora_da_tabela_nada_chega_a_evolution() {
		long c = prontaParaResponder(numA);
		agendador.processar(c, 999_999L, CLI);
		assertThat(evo.pedidos()).isEmpty();
	}
}
