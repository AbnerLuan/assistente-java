package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA08.7: "digitando" (canal.py:234-267). Dentro do bloco, sendPresence composing com delay 8000, repetido sem martelar
 * (8 s ou mais entre dois pedidos, mesmo com a Evolution voltando na hora); falha nunca propaga nem atrasa o bloco; dois jids
 * têm laços independentes; ao fechar, nenhum pedido novo sai. Fonte: test_qa_historico.py (digitando_*).
 */
@Timeout(90)
class DigitandoTest extends BaseComEvolution {

	private final List<Long> chegadas = new CopyOnWriteArrayList<>();

	private long presencas(String jid) {
		return evo.chamadas("presence").stream().filter(p -> jid.equals(p.json().path("number").asString())).count();
	}

	// port: test_digitando_manda_o_payload_certo
	@Test
	void ca08_7_dentro_do_bloco_a_falsa_recebe_sendpresence_composing_com_delay_8000() throws Exception {
		try (var d = canal(idPrincipal).digitando(CLIENTE)) {
			esperarAte(() -> presencas(CLIENTE) >= 1, 5);
		}
		var p = evo.chamadas("presence").getFirst();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo("/chat/sendPresence/" + principal());
		assertThat(p.header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		assertThat(p.json().propertyNames()).containsExactlyInAnyOrder("number", "presence", "delay");
		assertThat(p.json().get("number").asString()).isEqualTo(CLIENTE);
		assertThat(p.json().get("presence").asString()).isEqualTo("composing");
		assertThat(p.json().get("delay").asInt()).isEqualTo(8000);
	}

	// port: test_digitando_repete_sem_martelar (a falsa volta na hora; o laço espera o resto dos 8 s)
	@Test
	void ca08_7_com_a_falsa_respondendo_na_hora_o_intervalo_entre_dois_pedidos_e_de_8_s_ou_mais() throws Exception {
		evo.aoReceber("presence", p -> chegadas.add(System.nanoTime()));
		try (var d = canal(idPrincipal).digitando(CLIENTE)) {
			esperarAte(() -> chegadas.size() >= 2, 15);
			dormir(500);
			assertThat(chegadas.size()).as("sem martelar: no máximo 2 pedidos em ~8,5 s").isLessThanOrEqualTo(2);
		}
		double intervalo = (chegadas.get(1) - chegadas.get(0)) / 1e9;
		assertThat(intervalo).isGreaterThanOrEqualTo(7.9).isLessThan(12.0);
	}

	// port: test_digitando_sem_rede_nao_quebra
	@Test
	void ca08_7_falha_da_evolution_nunca_propaga_nem_atrasa_o_bloco() throws Exception {
		evo.falhar("presence", "500");
		long inicio = System.nanoTime();
		String resultado;
		try (var d = canal(idPrincipal).digitando(CLIENTE)) {
			esperarAte(() -> presencas(CLIENTE) >= 1, 5);
			dormir(100);
			resultado = "bloco terminou";
		}
		assertThat(resultado).isEqualTo("bloco terminou");
		assertThat((System.nanoTime() - inicio) / 1e9).isLessThan(3.0);
		// falha só vira DEBUG: nenhum ERROR por causa do "digitando"
		assertThat(log.tem("ERROR", "digitando")).isFalse();
		assertThat(log.tem("ERROR", "sendPresence")).isFalse();
	}

	@Test
	void ca08_7_evolution_derrubando_a_conexao_tambem_nao_propaga() throws Exception {
		evo.falhar("presence", "derrubar");
		try (var d = canal(idPrincipal).digitando(CLIENTE)) {
			esperarAte(() -> presencas(CLIENTE) >= 1, 5);
		}
		assertThat(log.tem("ERROR", "Falha")).isFalse();
	}

	// port: test_digitando_simultaneo_jids_diferentes
	@Test
	void ca08_7_dois_jids_simultaneos_tem_lacos_independentes() throws Exception {
		var canal = canal(idPrincipal);
		try (var a = canal.digitando(CLIENTE); var b = canal.digitando(TERCEIRO)) {
			esperarAte(() -> presencas(CLIENTE) >= 1 && presencas(TERCEIRO) >= 1, 5);
			// cada laço repete por conta própria, uma vez a cada 8 s
			esperarAte(() -> presencas(CLIENTE) >= 2 && presencas(TERCEIRO) >= 2, 15);
		}
		assertThat(presencas(CLIENTE)).isEqualTo(2);
		assertThat(presencas(TERCEIRO)).isEqualTo(2);
	}

	// port: test_digitando_cancelado_quando_claude_falha (fechar para o laço)
	@Test
	void ca08_7_ao_fechar_nenhum_pedido_novo_sai() throws Exception {
		try (var d = canal(idPrincipal).digitando(CLIENTE)) {
			esperarAte(() -> presencas(CLIENTE) >= 1, 5);
		}
		long depoisDeFechar = evo.chamadas("presence").size();
		avancar(30);
		dormir(1500);
		assertThat(evo.chamadas("presence")).hasSize((int) depoisDeFechar);
	}

	@Test
	void ca08_7_fechar_com_a_evolution_segurando_o_pedido_volta_logo_e_nao_deixa_laco() throws Exception {
		evo.atrasar("presence", 2000);
		var d = canal(idPrincipal).digitando(CLIENTE);
		esperarAte(() -> presencas(CLIENTE) >= 1, 5);
		long inicio = System.nanoTime();
		d.close();
		assertThat((System.nanoTime() - inicio) / 1e9).as("fechar não espera o delay da Evolution").isLessThan(5.0);
		int n = evo.chamadas("presence").size();
		dormir(2500);
		assertThat(evo.chamadas("presence")).hasSize(n);
	}

	@Test
	void ca08_7_um_bloco_que_lanca_excecao_tambem_para_o_laco() throws Exception {
		try {
			try (var d = canal(idPrincipal).digitando(CLIENTE)) {
				esperarAte(() -> presencas(CLIENTE) >= 1, 5);
				throw new IllegalStateException("falha dentro do bloco");
			}
		}
		catch (IllegalStateException esperado) {
			assertThat(esperado.getMessage()).isEqualTo("falha dentro do bloco");
		}
		int n = evo.chamadas("presence").size();
		dormir(1000);
		assertThat(evo.chamadas("presence")).hasSize(n);
	}
}
