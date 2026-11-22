package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA16.12 (falha da Evolution no meio do lote), com a EvolutionFalsa roteirizada a cada sendText (D17): 2xx com key.id, 4xx (recusado),
 * 5xx, conexao fechada depois do pedido e 200 sem key.id (incerto). Os casos de "conexao que nao abriu" e de excecao inesperada do
 * canal ficam em {@link ConexaoQueNaoAbreTest}. Portados de test_spec26_envio_massa.py (CA26.10). O invariante em todos os casos: a falsa
 * registra exatamente um sendText por item enviado, incerto ou falhou/recusado, e nenhum por pulado, cancelado ou pendente.
 */
class FalhasDaEvolutionTest extends BaseDoEnvioEmMassa {

	private void invariante(long... lotes) {
		int esperados = 0;
		for (long id : lotes) {
			for (var i : itens(id)) {
				String e = s(i.get("estado"));
				if (e.equals("enviado") || e.equals("incerto") || (e.equals("falhou") && "recusado".equals(i.get("motivo")))) {
					esperados++;
				}
				else {
					assertThat(e).as("item sem sendText").isIn("pulado", "cancelado", "pendente", "falhou");
				}
			}
		}
		assertThat(totalDeEnvios()).as("um sendText por item que saiu").isEqualTo(esperados);
	}

	@Test
	void ca16_12_4xx_recusado_falhou_sem_nova_tentativa_e_proximo_no_intervalo_sorteado() { // port: test_ca26_10_4xx_falhou_sem_nova_tentativa
		sorteio.intervalo = 90;
		evo.roteiroDoSendText("400");
		long id = novoLote("numeros", tels(1, 2));
		ciclo();
		var i = itens(id).get(0);
		assertThat(i.get("estado")).isEqualTo("falhou");
		assertThat(i.get("motivo")).isEqualTo("recusado");
		assertThat(l(i.get("tentativas"))).isEqualTo(1);
		assertThat(l(lote(id).get("falhas_seguidas"))).isEqualTo(1);
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(agoraMais(90));
		for (int n = 0; n < 3; n++) {
			em(300);
		}
		assertThat(enviados()).containsExactly(tel(1), tel(2));
		assertThat(estados(id)).containsExactly("falhou", "enviado");
		assertThat(mensagensDaConversa(conversaDoPar(numA, tel(1)))).as("recusado nao grava historico").isEmpty();
		invariante(id);
	}

	@ParameterizedTest
	@ValueSource(strings = { "500", "recusada" })
	void ca16_12_5xx_ou_conexao_fechada_vira_incerto_e_nunca_e_reenviado(String modo) { // port: test_ca26_10_incerto_nunca_reenvia_...
		sorteio.intervalo = 90;
		evo.roteiroDoSendText(modo);
		long id = novoLote("numeros", tels(1, 2));
		ciclo();
		var i = itens(id).get(0);
		assertThat(i.get("estado")).as(modo).isEqualTo("incerto");
		assertThat(i.get("enviado_em")).isNotNull();
		assertThat(l(lote(id).get("falhas_seguidas"))).isEqualTo(1);
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(agoraMais(90));
		for (int n = 0; n < 5; n++) {
			em(100);
		}
		assertThat(enviados().stream().filter(t -> t.equals(tel(1)))).hasSize(1);
		assertThat(estados(id)).containsExactly("incerto", "enviado");
		assertThat(mensagensDaConversa(conversaDoPar(numA, tel(1)))).as("incerto nao grava historico").isEmpty();
		invariante(id);
	}

	/**
	 * Corrigido na 16: o canal do Python (canal.py enviar_texto) devolve ok=True, wa_msg_id=None para um 2xx sem key.id (o eco e
	 * reconhecido pelo texto) e a 14 o trata como 201 enviado; o lote segue o mesmo desfecho (envio_massa._desfecho: ok = enviado).
	 */
	@Test
	void ca16_12_2xx_sem_key_id_e_enviado_como_no_canal_do_python() {
		sorteio.intervalo = 90;
		evo.roteiroDoSendText("sem_key_id");
		long id = novoLote("numeros", tels(1, 2));
		ciclo();
		var i = itens(id).get(0);
		assertThat(i.get("estado")).isEqualTo("enviado");
		assertThat(i.get("wa_msg_id")).isNull();
		assertThat(l(lote(id).get("falhas_seguidas"))).isZero();
		assertThat(enviados()).containsExactly(tel(1));
	}

	@Test
	void ca16_12_cinco_falhas_seguidas_pausam_com_o_motivo_e_o_sexto_nao_sai() { // port: test_ca26_10_cinco_falhas_seguidas_...
		evo.roteiroDoSendText("400", "500", "400", "500", "400");
		long id = novoLote("numeros", tels(1, 8));
		for (int n = 0; n < 10; n++) {
			em(300);
		}
		var l = lote(id);
		assertThat(l.get("estado")).isEqualTo("pausado");
		assertThat(l.get("pausa_motivo")).isEqualTo("falhas_seguidas");
		assertThat(l(l.get("falhas_seguidas"))).isEqualTo(5);
		assertThat(estados(id)).containsExactly("falhou", "incerto", "falhou", "incerto", "falhou", "pendente", "pendente", "pendente");
		assertThat(totalDeEnvios()).isEqualTo(5);
		invariante(id);
	}

	@Test
	void ca16_12_sucesso_no_meio_zera_a_contagem_e_quatro_falhas_nao_pausam() { // port: test_ca26_10_sucesso_no_meio_zera_a_contagem
		evo.roteiroDoSendText("400", "400", "400", "400");
		long id = novoLote("numeros", tels(1, 12));
		for (int n = 0; n < 4; n++) {
			em(300);
		}
		assertThat(l(lote(id).get("falhas_seguidas"))).isEqualTo(4);
		em(300); // sucesso
		assertThat(l(lote(id).get("falhas_seguidas"))).isZero();
		evo.roteiroDoSendText("400", "400", "400", "400");
		for (int n = 0; n < 4; n++) {
			em(300);
		}
		assertThat(estadoDoLote(id)).isEqualTo("em_andamento");
		assertThat(l(lote(id).get("falhas_seguidas"))).isEqualTo(4);
		invariante(id);
	}

	@Test
	void ca16_12_pulado_no_meio_nao_zera_nem_conta() { // port: test_ca26_10_pulado_no_meio_nao_zera_nem_conta
		evo.semWhatsapp(tel(3));
		evo.roteiroDoSendText("400", "400", "400", "400");
		long id = novoLote("numeros", tels(1, 8));
		for (int n = 0; n < 5; n++) {
			em(300);
		}
		// 1 e 2 falham, 3 e pulado (nem zera nem conta), 4 e 5 falham: 4 falhas; ainda nao pausou
		assertThat(estados(id).subList(0, 5)).containsExactly("falhou", "falhou", "pulado", "falhou", "falhou");
		assertThat(l(lote(id).get("falhas_seguidas"))).isEqualTo(4);
		assertThat(estadoDoLote(id)).isEqualTo("em_andamento");
		invariante(id);
	}

	@Test
	void ca16_12_evolution_com_status_4xx_no_meio_nao_derruba_o_resto_do_lote() { // port: test_ca26_10_lote_com_canal_real_4xx_vira_falhou_...
		evo.sendTextDoDestino(tel(1), "400");
		evo.sendTextDoDestino(tel(2), "recusada");
		long id = novoLote("numeros", tels(1, 3));
		for (int n = 0; n < 5; n++) {
			em(300);
		}
		assertThat(estados(id)).containsExactly("falhou", "incerto", "enviado");
		assertThat(itens(id).get(0).get("motivo")).isEqualTo("recusado");
		assertThat(totalDeEnvios()).isEqualTo(3);
		invariante(id);
	}

	@Test
	void ca16_12_falha_ao_gravar_o_historico_nao_reenvia_e_o_item_fica_enviado() { // port: test_ca26_10_falha_ao_gravar_o_historico_...
		jdbc.sql("CREATE TRIGGER sem_historico BEFORE INSERT ON mensagem WHEN NEW.papel = 'atendente' "
				+ "BEGIN SELECT RAISE(ABORT, 'disco cheio'); END").update();
		long id = novoLote("numeros", List.of(tel(1)));
		ciclo();
		var i = itens(id).get(0);
		assertThat(i.get("estado")).isEqualTo("enviado");
		assertThat(i.get("mensagem_id")).isNull();
		assertThat(i.get("wa_msg_id")).isNotNull();
		assertThat(log.tem("ERROR", "falha ao registrar o envio")).as(log.tudo()).isTrue();
		for (int n = 0; n < 3; n++) {
			em(300);
		}
		assertThat(totalDeEnvios()).isEqualTo(1);
		assertThat(log.tudo()).doesNotContain(TEXTO).doesNotContain(tel(1));
		jdbc.sql("DROP TRIGGER sem_historico").update();
	}

	@Test
	void ca16_12_o_wa_msg_id_da_falsa_fica_no_item_e_na_mensagem() {
		long id = novoLote("numeros", List.of(tel(1)));
		ciclo();
		String wa = s(itens(id).get(0).get("wa_msg_id"));
		assertThat(wa).startsWith("BOT");
		assertThat(contar("mensagem", "wa_msg_id = ?", wa)).isEqualTo(1);
		assertThat(contar("mensagem_enviada", "wa_msg_id = ?", wa)).isEqualTo(1);
	}
}
