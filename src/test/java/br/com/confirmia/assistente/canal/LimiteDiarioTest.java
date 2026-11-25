package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA08.24 (D12): limite diário. NULL é ilimitado; 0 bloqueia desde a primeira; no limite, o primeiro do dia recebe o aviso e
 * os seguintes só o INFO "mensagem ignorada"; o aviso que não chegou é tentado de novo. Roda depois dos comandos e antes de
 * imagem e cérebro. Fonte: agentes.py:798-821, test_qa_custos.py.
 */
@Timeout(90)
class LimiteDiarioTest extends BaseDoTratador {

	static final String AVISO = "Limite diário de uso atingido. Volto a responder amanhã.";

	private long c;

	private void limitar(String jid, Double limite) {
		jdbc.sql("UPDATE conversa SET limite_diario_usd = ? WHERE numero_id = ? AND jid = ?").params(limite, idPrincipal, jid).update();
	}

	private String ontem() {
		return LocalDate.parse(hoje()).minusDays(1).toString();
	}

	private void gasto(long conversa, String jid, String dia, double valor) {
		inserirUso(conversa, jid, valor, dia + "T12:00:00");
	}

	private Object avisadoEm(long conversa) {
		return conversaDe(conversa).get("limite_avisado_em");
	}

	// port: test_limite_null_e_ilimitado
	@Test
	void ca08_24_limite_null_e_ilimitado() {
		c = autorizada(CLIENTE);
		gasto(c, CLIENTE, hoje(), 9999.0);
		postar(msg(CLIENTE).texto("oi"));
		esperarCerebro(1);
		assertThat(envios()).isEmpty();
	}

	// port: test_limite_zero_bloqueia_desde_a_primeira
	@Test
	void ca08_24_limite_zero_bloqueia_desde_a_primeira_e_avisa() {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 0.0);
		assertThat(respostaA(msg(CLIENTE).texto("oi"))).isEqualTo(AVISO);
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(contar("mensagem", "conversa_id = ?", c)).isZero();
		assertThat(avisadoEm(c)).isEqualTo(hoje());
		assertThat(log.tem("INFO", "Limite diário de " + CLIENTE + " atingido")).isTrue();
	}

	// port: test_aviso_so_na_primeira_vez_do_dia
	@Test
	void ca08_24_so_o_primeiro_do_dia_recebe_o_aviso_os_seguintes_so_o_info() {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 0.5);
		gasto(c, CLIENTE, hoje(), 0.5);
		assertThat(respostaA(msg(CLIENTE).texto("oi 0"))).isEqualTo(AVISO);
		for (int i = 1; i < 4; i++) {
			postar(msg(CLIENTE).texto("oi " + i));
		}
		aquietar();
		assertThat(envios()).hasSize(1);
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(log.quantos("INFO", "Limite diário de " + CLIENTE + " atingido")).isGreaterThanOrEqualTo(4);
		assertThat(log.tem("INFO", "mensagem ignorada")).isTrue();
	}

	// port: test_abaixo_do_limite_responde
	@Test
	void ca08_24_abaixo_do_limite_segue_ao_cerebro() {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 0.5);
		gasto(c, CLIENTE, hoje(), 0.4999);
		postar(msg(CLIENTE).texto("oi"));
		esperarCerebro(1);
		assertThat(envios()).isEmpty();
		assertThat(avisadoEm(c)).isNull();
	}

	// port: test_gasto_de_ontem_nao_conta_e_aviso_de_ontem_nao_cala_hoje
	@Test
	void ca08_24_gasto_de_ontem_nao_conta_e_aviso_de_ontem_nao_cala_hoje() {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 1.0);
		gasto(c, CLIENTE, ontem(), 50.0);
		jdbc.sql("UPDATE conversa SET limite_avisado_em = ? WHERE id = ?").params(ontem(), c).update();
		postar(msg(CLIENTE).texto("oi"));
		esperarCerebro(1);
		gasto(c, CLIENTE, hoje(), 2.0);
		assertThat(respostaA(msg(CLIENTE).texto("de novo"))).isEqualTo(AVISO);
		assertThat(cerebro.chamadas()).hasSize(1);
		assertThat(avisadoEm(c)).isEqualTo(hoje());
	}

	// port: test_virada_do_dia_volta_a_responder
	@Test
	void ca08_24_na_virada_do_dia_volta_a_responder() {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 0.1);
		gasto(c, CLIENTE, hoje(), 1.0);
		assertThat(respostaA(msg(CLIENTE).texto("oi"))).isEqualTo(AVISO);
		avancar(24 * 3600);
		postar(msg(CLIENTE).texto("bom dia"));
		// o gasto de ontem não conta mais: o cérebro recebe
		esperarCerebro(1);
	}

	// port: test_gasto_de_outro_jid_nao_bloqueia
	@Test
	void ca08_24_gasto_de_outro_jid_nao_bloqueia() {
		c = autorizada(CLIENTE);
		long outro = autorizada(TERCEIRO);
		limitar(CLIENTE, 0.1);
		limitar(TERCEIRO, 0.1);
		gasto(outro, TERCEIRO, hoje(), 5.0);
		postar(msg(CLIENTE).texto("oi"));
		esperarCerebro(1);
		assertThat(respostaA(msg(TERCEIRO).texto("oi"))).isEqualTo(AVISO);
		assertThat(cerebro.chamadas()).hasSize(1);
	}

	@Test
	void ca08_24_gasto_de_outra_conversa_do_mesmo_jid_em_outro_numero_nao_bloqueia() {
		c = autorizada(CLIENTE);
		long beta = numeroBeta();
		long cb = autorizadaEm(beta, CLIENTE);
		limitar(CLIENTE, 0.1);
		gasto(cb, CLIENTE, hoje(), 5.0);
		postar(msg(CLIENTE).texto("oi"));
		esperarCerebro(1);
	}

	// port: test_aviso_de_um_jid_nao_cala_o_outro
	@Test
	void ca08_24_o_aviso_de_um_jid_nao_cala_o_outro() {
		autorizada(CLIENTE);
		autorizada(TERCEIRO);
		limitar(CLIENTE, 0.0);
		limitar(TERCEIRO, 0.0);
		postar(msg(CLIENTE).texto("oi"));
		postar(msg(TERCEIRO).texto("oi"));
		esperarEnvios(2);
		assertThat(envios()).extracting(BaseDeEnvio.Enviado::number).containsExactlyInAnyOrder(CLIENTE, TERCEIRO);
	}

	// port: test_comandos_funcionam_com_limite_estourado
	@Test
	void ca08_24_comandos_funcionam_com_o_limite_estourado() {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 0.0);
		assertThat(comando("ANOTAR gosto de café")).startsWith("Anotado");
		assertThat(comando("MEMORIA")).contains("gosto de café");
		assertThat(comando("LIMPAR")).startsWith("Histórico limpo");
		assertThat(comando("ESQUECER 1")).startsWith("Esqueci");
		assertThat(comando("ANOTAR")).startsWith("Uso: ANOTAR");
		assertThat(textosEnviados()).doesNotContain(AVISO);
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(avisadoEm(c)).isNull();
	}

	// port: test_aviso_que_nao_chegou_e_tentado_de_novo
	@Test
	void ca08_24_aviso_que_nao_chegou_volta_o_limite_avisado_em_e_e_tentado_de_novo() {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 0.0);
		evo.falhar("sendtext", "500");
		postar(msg(CLIENTE).texto("oi"));
		esperarEnvios(1);
		esperarAte(() -> log.tem("ERROR", "Falha ao enviar mensagem pela Evolution"), 10);
		aquietar();
		assertThat(avisadoEm(c)).isNull();
		evo.curar("sendtext");
		assertThat(respostaA(msg(CLIENTE).texto("oi de novo"))).isEqualTo(AVISO);
		assertThat(avisadoEm(c)).isEqualTo(hoje());
		postar(msg(CLIENTE).texto("e agora"));
		aquietar();
		assertThat(envios()).hasSize(2);
	}

	@Test
	void ca08_24_aviso_que_falhou_volta_ao_valor_lido_antes_nao_a_null() {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 0.0);
		jdbc.sql("UPDATE conversa SET limite_avisado_em = ? WHERE id = ?").params(ontem(), c).update();
		evo.falhar("sendtext", "400");
		postar(msg(CLIENTE).texto("oi"));
		esperarEnvios(1);
		aquietar();
		assertThat(avisadoEm(c)).isEqualTo(ontem());
	}

	// port: test_falha_ao_somar_gasto_responde
	@Test
	void ca08_24_falha_ao_somar_o_gasto_loga_error_e_segue_ao_cerebro() {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 0.0);
		PostgresDeTeste.tirarTabela("uso");
		postar(msg(CLIENTE).texto("oi"));
		esperarCerebro(1);
		assertThat(log.tem("ERROR", "Falha ao conferir o limite diário de " + CLIENTE)).as(log.tudo()).isTrue();
		assertThat(envios()).isEmpty();
	}

	// port: test_mensagens_simultaneas_no_limite_avisam_uma_vez
	@RepeatedTest(3)
	void ca08_24_dez_mensagens_simultaneas_no_limite_dao_um_aviso() throws Exception {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 0.01);
		gasto(c, CLIENTE, hoje(), 1.0);
		evo.antesDeResponderSendText((p, id) -> dormir(50));
		var largada = new CountDownLatch(1);
		var pool = java.util.concurrent.Executors.newFixedThreadPool(10);
		try {
			var fs = new ArrayList<java.util.concurrent.Future<?>>();
			for (int i = 0; i < 10; i++) {
				int n = i;
				fs.add(pool.submit(Propaga.call(() -> {
					largada.await();
					postar(msg(CLIENTE, "SIM-" + n).texto("m" + n));
					return null;
				})));
			}
			largada.countDown();
			for (var f : fs) {
				f.get(30, java.util.concurrent.TimeUnit.SECONDS);
			}
		}
		finally {
			pool.shutdownNow();
		}
		esperarAte(() -> contar("webhook_evento", "numero_id = ?", idPrincipal) == 10, 15);
		aquietar();
		assertThat(envios()).hasSize(1);
		assertThat(envios().getFirst().text()).isEqualTo(AVISO);
		assertThat(cerebro.chamadas()).isEmpty();
	}

	// port: test_put_zera_o_aviso_so_quando_o_limite_muda / test_limite_novo_ainda_estourado_avisa_de_novo_uma_vez
	@Test
	void ca08_24_limite_novo_ainda_estourado_avisa_de_novo_uma_vez() {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 0.0);
		assertThat(respostaA(msg(CLIENTE).texto("oi"))).isEqualTo(AVISO);
		// o painel muda o limite (spec 06): zera limite_avisado_em; ainda estoura (gasto 1,0 >= 0,5)
		gasto(c, CLIENTE, hoje(), 1.0);
		jdbc.sql("UPDATE conversa SET limite_diario_usd = 0.5, limite_avisado_em = NULL WHERE id = ?").param(c).update();
		assertThat(respostaA(msg(CLIENTE).texto("de novo"))).isEqualTo(AVISO);
		postar(msg(CLIENTE).texto("mais uma"));
		aquietar();
		assertThat(envios()).hasSize(2);
	}

	@Test
	void ca08_24_o_dia_e_o_do_relogio_injetado() {
		c = autorizada(CLIENTE);
		limitar(CLIENTE, 0.0);
		respostaA(msg(CLIENTE).texto("oi"));
		assertThat(avisadoEm(c)).isEqualTo("2026-10-12");
	}
}
