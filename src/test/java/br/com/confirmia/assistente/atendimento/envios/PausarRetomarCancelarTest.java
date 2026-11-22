package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA16.13 (pausar, retomar e cancelar, inclusive no meio da verificacao e do envio, com a falsa "segurando" o pedido por trava) e CA16.14
 * (numero que cai no meio). Portados de test_spec26_envio_massa.py (CA26.11, CA26.5, CA26.10). Nenhum teste espera tempo real: a espera e
 * por CountDownLatch da EvolutionFalsa (com teto de 20 s so como rede de seguranca).
 */
class PausarRetomarCancelarTest extends BaseDoEnvioEmMassa {

	private CompletableFuture<Integer> cicloEmOutraThread() {
		return CompletableFuture.supplyAsync(this::ciclo);
	}

	private int esperar(CompletableFuture<Integer> f) throws Exception {
		return f.get(30, TimeUnit.SECONDS);
	}

	// --- CA16.13: transicoes ---

	@Test
	void ca16_13_transicoes_validas_e_invalidas_409() { // port: test_ca26_11_transicoes_validas_e_invalidas_409
		long id = novoLote("numeros", tels(1, 3));
		Resp r = acao(id, "retomar");
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("transicao_invalida");
		r = acao(id, "pausar");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().path("estado").asString()).isEqualTo("pausado");
		assertThat(r.json().path("pausa_motivo").asString()).isEqualTo("manual");
		assertThat(r.json().path("itens")).as("detalhe com limite=1").hasSize(1);
		assertThat(acao(id, "pausar").status()).isEqualTo(409);
		sorteio.zero = 5;
		r = acao(id, "retomar");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().path("estado").asString()).isEqualTo("em_andamento");
		assertThat(r.json().path("pausa_motivo").isNull()).isTrue();
		assertThat(l(lote(id).get("falhas_seguidas"))).isZero();
		assertThat(acao(id, "retomar").status()).isEqualTo(409);
		r = acao(id, "cancelar");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().path("estado").asString()).isEqualTo("cancelado");
		assertThat(acao(id, "cancelar").detail()).isEqualTo("transicao_invalida");
	}

	@Test
	void ca16_13_concluido_nao_aceita_nenhuma_acao() { // port: test_ca26_11_concluido_nao_aceita_nenhuma_acao
		long id = novoLote("numeros", List.of(tel(1)));
		ciclo();
		assertThat(estadoDoLote(id)).isEqualTo("concluido");
		for (String a : List.of("pausar", "retomar", "cancelar")) {
			Resp r = acao(id, a);
			assertThat(r.status()).as(a).isEqualTo(409);
			assertThat(r.detail()).isEqualTo("transicao_invalida");
		}
		assertThat(estadoDoLote(id)).isEqualTo("concluido");
	}

	@Test
	void ca16_13_lote_inexistente_404_e_id_invalido_422() { // port: test_ca26_11_lote_inexistente_404_e_id_invalido_422
		for (String a : List.of("pausar", "retomar", "cancelar")) {
			Resp r = acao(987654321L, a);
			assertThat(r.status()).isEqualTo(404);
			assertThat(r.detail()).isEqualTo("lote_nao_encontrado");
			assertThat(post(URL + "/0/" + a, null).status()).isEqualTo(422);
			assertThat(post(URL + "/abc/" + a, null).status()).isEqualTo(422);
			assertThat(post(URL + "/9223372036854775808/" + a, null).status()).isEqualTo(422);
		}
	}

	@Test
	void ca16_13_cancelar_marca_os_pendentes_grava_encerrado_zera_o_proximo_e_libera_o_numero() { // port: test_ca26_11_cancelar_marca_os_pendentes_...
		long id = novoLote("numeros", tels(1, 3));
		ciclo();
		Resp r = acao(id, "cancelar");
		assertThat(r.status()).isEqualTo(200);
		assertThat(estados(id)).containsExactly("enviado", "cancelado", "cancelado");
		assertThat(itens(id).get(1).get("motivo")).isEqualTo("cancelado");
		var l = lote(id);
		assertThat(l.get("encerrado_em")).isEqualTo(agoraMais(0));
		assertThat(l.get("proximo_envio_em")).isNull();
		assertThat(criar().status()).as("numero livre").isEqualTo(201);
		for (int n = 0; n < 4; n++) {
			em(300);
		}
		assertThat(totalDeEnvios()).as("cancelado nunca envia").isEqualTo(1);
	}

	@Test
	void ca16_13_cancelar_pausado_funciona() { // port: test_ca26_11_cancelar_pausado_funciona
		long id = novoLote("numeros", tels(1, 2));
		acao(id, "pausar");
		assertThat(acao(id, "cancelar").status()).isEqualTo(200);
		assertThat(estados(id)).containsExactly("cancelado", "cancelado");
		assertThat(estadoDoLote(id)).isEqualTo("cancelado");
	}

	@Test
	void ca16_13_retomar_exige_numero_conectado() {
		long id = novoLote();
		acao(id, "pausar");
		numeroEstado(numA, "desconectado");
		Resp r = acao(id, "retomar");
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("numero_indisponivel");
	}

	@Test
	void ca16_13_pausado_nao_envia_mesmo_depois_de_muito_tempo() { // port: test_ca26_11_pausado_nao_envia_mesmo_depois_de_muito_tempo
		long id = novoLote("numeros", tels(1, 3));
		acao(id, "pausar");
		for (int n = 0; n < 5; n++) {
			em(3600);
		}
		assertThat(totalDeEnvios()).isZero();
		assertThat(estados(id)).containsOnly("pendente");
		assertThat(evo.chamadas("numeros")).isEmpty();
	}

	@Test
	void ca16_13_pausar_e_retomar_6_vezes_num_lote_de_20_dao_exatamente_20_sendtext() { // port: test_ca26_5_pausar_e_retomar_varias_vezes_...
		long id = novoLote("numeros", tels(1, 20));
		for (int n = 0; n < 6; n++) {
			ciclo();
			acao(id, "pausar");
			ciclo();
			em(100);
			acao(id, "retomar");
			em(100);
		}
		assertThat(estadoDoLote(id)).isEqualTo("em_andamento");
		for (int n = 0; n < 40; n++) {
			em(300);
		}
		assertThat(enviados()).hasSize(20).containsExactlyInAnyOrderElementsOf(tels(1, 20));
		assertThat(estados(id)).containsOnly("enviado");
	}

	// --- CA16.13: no meio ---

	@Test
	void ca16_13_pausar_no_meio_da_verificacao_nao_envia_e_retomado_cada_item_sai_uma_vez() throws Exception { // port: test_ca26_5_pausado_durante_a_verificacao_...
		long id = novoLote("numeros", tels(1, 2));
		EvolutionFalsa.Segura segura = evo.segurar("numeros");
		var f = cicloEmOutraThread();
		assertThat(segura.aguardarChegada()).isTrue();
		assertThat(acao(id, "pausar").status()).isEqualTo(200);
		segura.soltar();
		esperar(f);
		assertThat(totalDeEnvios()).isZero();
		assertThat(estadoDoLote(id)).isEqualTo("pausado");
		assertThat(estados(id)).containsExactly("pendente", "pendente");
		assertThat(acao(id, "retomar").status()).isEqualTo(200);
		for (int n = 0; n < 6; n++) {
			em(200);
		}
		assertThat(enviados()).containsExactly(tel(1), tel(2));
	}

	@Test
	void ca16_13_cancelar_no_meio_da_verificacao_nada_e_enviado_e_o_item_fica_cancelado() throws Exception { // port: test_ca26_11_cancelar_durante_a_verificacao_...
		long id = novoLote("numeros", tels(1, 2));
		EvolutionFalsa.Segura segura = evo.segurar("numeros");
		var f = cicloEmOutraThread();
		assertThat(segura.aguardarChegada()).isTrue();
		assertThat(acao(id, "cancelar").status()).isEqualTo(200);
		segura.soltar();
		esperar(f);
		assertThat(totalDeEnvios()).isZero();
		assertThat(estados(id)).containsExactly("cancelado", "cancelado");
		assertThat(estadoDoLote(id)).isEqualTo("cancelado");
	}

	@Test
	void ca16_13_pausar_no_meio_do_envio_o_item_termina_e_nada_mais_sai_ate_retomar() throws Exception { // port: test_ca26_5_pausado_durante_o_envio_...
		long id = novoLote("numeros", tels(1, 3));
		EvolutionFalsa.Segura segura = evo.segurar("sendtext");
		var f = cicloEmOutraThread();
		assertThat(segura.aguardarChegada()).isTrue();
		assertThat(estados(id).getFirst()).isEqualTo("enviando");
		assertThat(acao(id, "pausar").status()).isEqualTo(200);
		segura.soltar();
		esperar(f);
		assertThat(estados(id)).containsExactly("enviado", "pendente", "pendente");
		assertThat(estadoDoLote(id)).isEqualTo("pausado");
		for (int n = 0; n < 5; n++) {
			em(300);
		}
		assertThat(totalDeEnvios()).isEqualTo(1);
		acao(id, "retomar");
		for (int n = 0; n < 8; n++) {
			em(300);
		}
		assertThat(enviados()).containsExactly(tel(1), tel(2), tel(3));
	}

	@Test
	void ca16_13_cancelar_no_meio_do_envio_o_enviando_termina_e_os_pendentes_ficam_cancelados() throws Exception { // port: test_ca26_11_cancelar_durante_o_envio_...
		long id = novoLote("numeros", tels(1, 3));
		EvolutionFalsa.Segura segura = evo.segurar("sendtext");
		var f = cicloEmOutraThread();
		assertThat(segura.aguardarChegada()).isTrue();
		assertThat(acao(id, "cancelar").status()).isEqualTo(200);
		segura.soltar();
		esperar(f);
		assertThat(estados(id)).containsExactly("enviado", "cancelado", "cancelado");
		assertThat(estadoDoLote(id)).isEqualTo("cancelado");
		assertThat(mensagensDaConversa(conversaDoPar(numA, tel(1)))).as("o enviando terminou e gravou").hasSize(1);
		for (int n = 0; n < 3; n++) {
			em(300);
		}
		assertThat(totalDeEnvios()).isEqualTo(1);
	}

	@Test
	void ca16_13_cancelar_com_item_enviando_deixa_o_enviando_para_terminar() { // port: test_ca26_11_cancelar_com_item_enviando_...
		long id = novoLote("numeros", tels(1, 2));
		jdbc.sql("UPDATE atendimento_envio_item SET estado = 'enviando', reservado_em = ? WHERE lote_id = ? AND ordem = 0").params(agoraMais(0), id).update();
		acao(id, "cancelar");
		assertThat(estados(id)).containsExactly("enviando", "cancelado");
	}

	@Test
	void ca16_13_pausar_e_cancelar_concorrentes_deixam_um_estado_coerente() { // port: test_ca26_11_duas_acoes_concorrentes_...
		for (int rodada = 0; rodada < 10; rodada++) {
			long id = novoLote("numeros", tels(1, 4));
			var tarefas = new ArrayList<java.util.concurrent.Callable<Integer>>();
			tarefas.add(() -> acao(id, "pausar").status());
			tarefas.add(() -> acao(id, "cancelar").status());
			emParalelo(tarefas);
			assertThat(estadoDoLote(id)).as("rodada " + rodada).isIn("cancelado", "pausado");
			if (estadoDoLote(id).equals("cancelado")) {
				assertThat(estados(id)).as("nunca item pendente num lote cancelado").containsOnly("cancelado");
			}
			acao(id, "cancelar");
			assertThat(estados(id)).containsOnly("cancelado");
		}
		assertThat(totalDeEnvios()).isZero();
	}

	// --- CA16.14 ---

	@Test
	void ca16_14_numero_desconectado_no_meio_pausa_o_lote_e_a_retomada_exige_conectado() { // port: test_ca26_10_numero_desconectado_no_meio_...
		long id = novoLote("numeros", tels(1, 4));
		ciclo();
		assertThat(totalDeEnvios()).isEqualTo(1);
		numeroEstado(numA, "desconectado");
		for (int n = 0; n < 4; n++) {
			em(300);
		}
		var l = lote(id);
		assertThat(l.get("estado")).isEqualTo("pausado");
		assertThat(l.get("pausa_motivo")).isEqualTo("numero_desconectado");
		assertThat(totalDeEnvios()).isEqualTo(1);
		Resp r = acao(id, "retomar");
		assertThat(r.status()).isEqualTo(409);
		assertThat(r.detail()).isEqualTo("numero_indisponivel");
		numeroEstado(numA, "conectando");
		assertThat(acao(id, "retomar").status()).isEqualTo(409);
		numeroEstado(numA, "conectado");
		r = acao(id, "retomar");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().path("estado").asString()).isEqualTo("em_andamento");
		assertThat(r.json().path("pausa_motivo").isNull()).isTrue();
		for (int n = 0; n < 6; n++) {
			em(300);
		}
		assertThat(totalDeEnvios()).isEqualTo(4);
	}

	@Test
	void ca16_14_numero_desativado_pausa_e_conectando_nao_pausa() { // port: test_ca26_10_numero_desativado_pausa_e_conectando_nao_pausa
		long id = novoLote("numeros", tels(1, 3));
		numeroEstado(numA, "conectando");
		ciclo();
		assertThat(estadoDoLote(id)).isEqualTo("em_andamento");
		assertThat(totalDeEnvios()).isEqualTo(1);
		jdbc.sql("UPDATE numero SET ativo = 0 WHERE id = ?").param(numA).update();
		em(300);
		assertThat(estadoDoLote(id)).isEqualTo("pausado");
		assertThat(lote(id).get("pausa_motivo")).isEqualTo("numero_desconectado");
		assertThat(totalDeEnvios()).isEqualTo(1);
	}

	@Test
	void ca16_14_numero_que_cai_durante_a_verificacao_a_recusa_do_envio_pausa_o_lote_e_o_item_continua_pendente() { // port: test_ca26_10_numero_cai_durante_o_envio_...
		long id = novoLote("numeros", tels(1, 2));
		evo.aoReceber("numeros", p -> numeroEstado(numA, "desconectado"));
		ciclo();
		assertThat(totalDeEnvios()).isZero();
		assertThat(estados(id)).containsExactly("pendente", "pendente");
		assertThat(estadoDoLote(id)).isEqualTo("pausado");
		assertThat(lote(id).get("pausa_motivo")).isEqualTo("numero_desconectado");
		assertThat(l(lote(id).get("falhas_seguidas"))).isZero();
	}
}
