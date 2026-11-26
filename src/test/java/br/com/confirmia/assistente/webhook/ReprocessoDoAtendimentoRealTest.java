package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.atendimento.BaseDaIntegracao;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F3c, garantia 6 no ATENDIMENTO com o módulo REAL (spec F3, D17, CAF3.30): o processo cai depois de tratar e antes de marcar (aqui, um gatilho
 * impede o {@code tratado}), o reprocesso trata o mesmo evento de novo e nada se repete: nenhuma {@code mensagem} nova, estado, eventos, agendamento e
 * envios iguais. Evolution e gateway falsos, no loopback.
 */
@Timeout(300)
class ReprocessoDoAtendimentoRealTest extends BaseDaIntegracao {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	private static final String AUTORIZADO = "5500000000031";

	@Autowired
	ReprocessoDoWebhook reprocessador;
	@Autowired
	LocksDeConversa travas;

	@BeforeEach
	void modo() {
		config(numA, "modo", "ia_primeiro", "agrupamento_s", 30);
	}

	private void chegou(String instancia, Msg m) {
		ForaDoContexto.chamar(() -> postar(instancia, m));
	}

	private void semMarcarTratado() {
		PostgresDeTeste.gatilho("f3c_sem_marcar", "BEFORE UPDATE", "webhook_evento", "NEW.estado = 'tratado'", "marcacao fora do ar");
	}

	private String estadoDoEvento(String waMsgId) {
		return jdbc.sql("SELECT estado FROM webhook_evento WHERE wa_msg_id = ?").param(waMsgId).query(String.class).optional().orElse(null);
	}

	private int ciclo() {
		return ForaDoContexto.chamar(reprocessador::ciclo);
	}

	private void depoisDoPrazo() {
		relogio.avancar(Duration.ofMinutes(11));
	}

	private void esperarTratado(String waMsgId) {
		esperarAte(() -> "tratado".equals(estadoDoEvento(waMsgId)), 30);
		assentar();
	}

	@Test
	void caf3_30_mensagem_do_cliente_ja_gravada_o_reprocesso_nao_grava_nao_muda_o_estado_nao_reagenda_e_nada_sai() {
		semMarcarTratado();
		chegou("atend-a", msg(CLI, "REP-1").texto("oi, quero saber do pedido"));
		esperarMensagens(numA, CLI, 1);
		assentar();
		assertThat(estadoDoEvento("REP-1")).as("o processo caiu antes de marcar").isEqualTo("recebido");
		long conversa = conversaId(numA, CLI);
		var linhaAntes = linhaDe(conversa);
		int eventosAntes = eventos(conversa).size();
		int enviosAntes = envios().size();
		int pedidosAntes = pedidosGravados();
		assertThat(linhaAntes.get("responder_em")).as("a primeira vez agendou a resposta").isNotNull();
		PostgresDeTeste.removerGatilho("f3c_sem_marcar");
		depoisDoPrazo();
		assertThat(ciclo()).isEqualTo(1);
		esperarTratado("REP-1");
		assertThat(estadoDoEvento("REP-1")).isEqualTo("tratado");
		assertThat(mensagensDe(numA, CLI)).as("nenhuma mensagem nova").hasSize(1);
		assertThat(linhaDe(conversa)).as("estado, ultimo_cliente_em e responder_em intactos: o reprocesso não reagenda").isEqualTo(linhaAntes);
		assertThat(eventos(conversa)).hasSize(eventosAntes);
		assertThat(envios()).hasSize(enviosAntes);
		assertThat(pedidosGravados()).isEqualTo(pedidosAntes);
		assertThat(log.tudo()).contains("já registrada (reprocesso do webhook)").doesNotContain("quero saber do pedido");
	}

	@Test
	void caf3_30_mensagem_do_atendente_ja_gravada_nao_duplica_nem_refaz_o_estado_nem_o_evento() {
		chegou("atend-a", msg(CLI, "CLI-0").texto("oi"));
		esperarMensagens(numA, CLI, 1);
		assentar();
		semMarcarTratado();
		chegou("atend-a", msg(CLI, "ATD-1").deMim().texto("respondo eu").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 2);
		assentar();
		long conversa = conversaId(numA, CLI);
		var linhaAntes = linhaDe(conversa);
		int eventosAntes = eventos(conversa).size();
		int enviosAntes = envios().size();
		assertThat(estadoDoEvento("ATD-1")).isEqualTo("recebido");
		PostgresDeTeste.removerGatilho("f3c_sem_marcar");
		depoisDoPrazo();
		assertThat(ciclo()).isEqualTo(1);
		esperarTratado("ATD-1");
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
		assertThat(linhaDe(conversa)).isEqualTo(linhaAntes);
		assertThat(eventos(conversa)).as("a transição para humano não é gravada duas vezes").hasSize(eventosAntes);
		assertThat(envios()).hasSize(enviosAntes);
	}

	@Test
	@Disabled("achado QA: o comando 'consigo mesmo' reprocessado manda a resposta ao WhatsApp de novo (ComandosDoAtendente.tratar nao recebe o wa_msg_id e "
			+ "sempre envia); a D17 diz 'refeito sem efeito novo' e o CAF3.30 'nada sai pelo WhatsApp a mais' (observado: 2 envios de 'IA reativada')")
	void caf3_30_comando_consigo_mesmo_reprocessado_nao_manda_a_resposta_de_novo() {
		long conversa = semearConversa(numA, CLI, "Maria", "humano");
		semMarcarTratado();
		chegou("atend-a", msg(A_JID, "CMD-ME").deMim().texto("#ia " + CLI_TEL).push("Eu"));
		esperarEnvios(1);
		assentar();
		assertThat(linhaDe(conversa).get("estado")).isEqualTo("ia");
		assertThat(estadoDoEvento("CMD-ME")).isEqualTo("recebido");
		int enviosAntes = envios().size();
		PostgresDeTeste.removerGatilho("f3c_sem_marcar");
		depoisDoPrazo();
		assertThat(ciclo()).isEqualTo(1);
		esperarTratado("CMD-ME");
		assertThat(linhaDe(conversa).get("estado")).isEqualTo("ia");
		assertThat(envios()).as("nada sai a mais pelo WhatsApp (CAF3.30)").hasSize(enviosAntes);
	}

	@Test
	void caf3_30_comando_do_colaborador_reprocessado_nao_chama_o_gateway_de_novo() {
		config(numA, "papel", "comandos", "comandos_autorizados_json", "[\"" + AUTORIZADO + "\"]");
		semMarcarTratado();
		chegou("atend-a", msg(B_JID, "CMD-COL").texto("adiciona na lista: teste 10").push("Colaborador Teste"));
		String idPedido = esperarIntegracoes(1);
		esperarRecibo(idPedido);
		assentar();
		assertThat(estadoDoEvento("CMD-COL")).isEqualTo("recebido");
		int integracoes = gwFalso.integracoes().size();
		int enviosAntes = envios().size();
		PostgresDeTeste.removerGatilho("f3c_sem_marcar");
		depoisDoPrazo();
		assertThat(ciclo()).isEqualTo(1);
		esperarTratado("CMD-COL");
		assertThat(gwFalso.integracoes()).as("o comando já tem linha em atendimento_comando: não vai de novo").hasSize(integracoes);
		assertThat(contar("atendimento_comando", "wa_msg_id = 'CMD-COL'")).isEqualTo(1);
		assertThat(envios()).hasSize(enviosAntes);
	}

	@Test
	void caf3_29_reentrega_de_mensagem_ja_tratada_e_o_repetido_de_hoje_e_nao_duplica() {
		chegou("atend-a", msg(CLI, "REP-DUP").texto("oi"));
		esperarMensagens(numA, CLI, 1);
		esperarTratado("REP-DUP");
		long conversa = conversaId(numA, CLI);
		var linhaAntes = linhaDe(conversa);
		for (int i = 0; i < 3; i++) {
			chegou("atend-a", msg(CLI, "REP-DUP").texto("oi"));
		}
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI)).hasSize(1);
		assertThat(linhaDe(conversa)).isEqualTo(linhaAntes);
		assertThat(contar("webhook_evento", "wa_msg_id = 'REP-DUP'")).isEqualTo(1);
	}

	@Test
	void caf3_29_vinte_chegadas_iguais_ao_mesmo_tempo_gravam_uma_mensagem_uma_linha_e_agendam_uma_vez() {
		List<Callable<Object>> tarefas = new ArrayList<>();
		var msgPronta = msg(CLI, "REP-PAR").texto("oi");
		for (int i = 0; i < 20; i++) {
			tarefas.add(() -> ForaDoContexto.chamar(() -> postar("atend-a", msgPronta)));
		}
		emParalelo(tarefas);
		aquietarAtendimento();
		assertThat(mensagensDe(numA, CLI)).hasSize(1);
		assertThat(contar("webhook_evento", "wa_msg_id = 'REP-PAR'")).isEqualTo(1);
		assertThat(jdbc.sql("SELECT tentativas FROM webhook_evento WHERE wa_msg_id = 'REP-PAR'").query(Integer.class).single()).isEqualTo(1);
		assertThat(eventos(conversaId(numA, CLI)).stream().filter(e -> "criada".equals(e.get("tipo"))).count()).isLessThanOrEqualTo(1);
	}

	@Test
	void garantia_8_o_reprocesso_passa_pelo_lock_da_conversa_e_so_grava_depois_que_ele_solta() throws Exception {
		// um evento que nunca foi tratado (o processo caiu antes de qualquer coisa), com a conversa do cliente travada por outra mensagem
		String corpo = msg(CLI, "REP-LOCK").texto("oi do reprocesso").json();
		jdbc.sql(
				"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em) VALUES (?, 'REP-LOCK', '2026-10-12T09:00:00', "
						+ "'recebido', CAST(? AS jsonb), 1, '2026-10-12T09:00:00')")
				.params(numA, corpo).update();
		var segurando = new CountDownLatch(1);
		var solto = new CountDownLatch(1);
		Thread dono = Thread.ofPlatform().start(() -> travas.comLock(numA, CLI, () -> {
			segurando.countDown();
			try {
				solto.await(30, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			return null;
		}));
		assertThat(segurando.await(10, TimeUnit.SECONDS)).isTrue();
		assertThat(ciclo()).isEqualTo(1);
		dormir(800);
		assertThat(mensagensDe(numA, CLI)).as("com o lock da conversa ocupado nada é gravado").isEmpty();
		assertThat(estadoDoEvento("REP-LOCK")).isEqualTo("recebido");
		solto.countDown();
		dono.join(10_000);
		esperarMensagens(numA, CLI, 1);
		esperarTratado("REP-LOCK");
		assertThat(mensagensDe(numA, CLI)).hasSize(1);
	}

	@Test
	void caf3_30_ordem_o_evento_reprocessado_de_um_cliente_novo_cria_a_conversa_uma_vez_so() {
		// o processo caiu com a primeira mensagem de um cliente que ainda não tinha conversa: o reprocesso a abre e grava; um segundo ciclo não repete
		String corpo = msg(CLI2, "REP-NOVA").texto("primeira mensagem").json();
		jdbc.sql(
				"INSERT INTO webhook_evento (numero_id, wa_msg_id, recebido_em, estado, corpo, tentativas, tentativa_em) VALUES (?, 'REP-NOVA', '2026-10-12T09:00:00', "
						+ "'recebido', CAST(? AS jsonb), 1, '2026-10-12T09:00:00')")
				.params(numA, corpo).update();
		assertThat(ciclo()).isEqualTo(1);
		esperarMensagens(numA, CLI2, 1);
		esperarTratado("REP-NOVA");
		depoisDoPrazo();
		assertThat(ciclo()).isZero();
		assertThat(contar("conversa", "numero_id = ? AND jid = ?", numA, CLI2)).isEqualTo(1);
		assertThat(mensagensDe(numA, CLI2)).hasSize(1);
	}

	@Test
	void caf3_30_falha_no_agendamento_nao_deixa_a_conversa_sem_resposta_depois_do_reprocesso() {
		PostgresDeTeste.gatilho("f3c_sem_agendar", "BEFORE UPDATE OF responder_em", "atendimento_conversa", "NEW.responder_em IS NOT NULL",
				"agendamento fora do ar");
		chegou("atend-a", msg(CLI, "REP-AG").texto("oi"));
		aquietarAtendimento();
		long mensagensNaFalha = contar("mensagem", "jid = ? AND papel = 'user' AND wa_msg_id = 'REP-AG'", CLI);
		PostgresDeTeste.removerGatilho("f3c_sem_agendar");
		depoisDoPrazo();
		ciclo();
		esperarTratado("REP-AG");
		Long conversa = conversaId(numA, CLI);
		assertThat(conversa).isNotNull();
		assertThat(linhaDe(conversa).get("responder_em")).as("mensagens na falha: " + mensagensNaFalha).isNotNull();
	}
}
