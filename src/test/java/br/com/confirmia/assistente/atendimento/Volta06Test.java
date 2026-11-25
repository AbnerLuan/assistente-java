package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA12.34, CA12.35, CA12.28, CA12.31 e CA12.30: os ataques às correções da volta 1 da spec 06 (marca enviando, recuperação até 10 min,
 * transferência condicional, limite reconferido no envio, número inativo, "+" e o DDI, humano_primeiro com responder_em vencido).
 * Portes de test_qa_spec06_volta1.py (o que não depende do desligamento; este está em CancelamentoNoEnvioTest).
 */
@Timeout(240)
class Volta06Test extends BaseDosPortesFinais {

	private void depois() {
		for (int i = 0; i < 3; i++) {
			relogio.avancar(Duration.ofMinutes(30));
			rodarAgendador();
		}
	}

	// --- marca 'enviando' presa ---

	// port: test_qa_spec06_volta1.py::test_qa_v1_marca_enviando_de_outra_conversa_nao_afeta_esta
	@Test
	void ca12_35_marca_enviando_presa_numa_conversa_nao_afeta_a_outra() {
		ligar("ia_primeiro");
		cliente("oi");
		long c1 = convA();
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, iniciado_em, concluido_em, acao, "
				+ "mensagens_json, descartada_motivo) VALUES ('preso', ?, 'real', ?, ?, ?, 'responder', ?, 'enviando')")
				.params(c1, ultimaMensagem(c1), agora(), agora(), "[\"x\"]").update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c1).update();
		clienteEm("atend-a", numA, CLI2, "oi");
		reiniciar();
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(enviadasAo(CLI2)).hasSize(1);
	}

	// --- recuperação até 10 min ---

	private long respondidoHaMin(int haMin) {
		long c = respondidoSemEnvio(CLI, "responder", "caiu", "[\"perdida\"]");
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		relogio.avancar(Duration.ofMinutes(haMin));
		return c;
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_pedido_de_11_min_nao_e_refeito
	@Test
	void ca12_35_pedido_respondido_ha_11_min_nao_e_refeito() {
		ligar("ia_primeiro");
		cliente("oi");
		long c = respondidoHaMin(11);
		reiniciar();
		assertThat(pedidosDe(c).getFirst().get("descartada_motivo")).isEqualTo("interrompido");
		assertThat(responderEm(c)).isNull();
		depois();
		assertThat(envios()).isEmpty();
		assertThat(empresa.quantos()).isZero();
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_pedido_de_10_min_exatos_e_refeito
	@Test
	void ca12_35_pedido_respondido_ha_10_min_exatos_e_refeito() {
		ligar("ia_primeiro");
		cliente("oi");
		long c = respondidoHaMin(10);
		reiniciar();
		rodarAgendador();
		depois();
		assertThat(enviadasAo(CLI)).hasSize(1).doesNotContain("perdida");
		assertThat(pedidosDe(c)).hasSize(2);
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_pedido_de_11_min_e_o_cliente_escreve_depois
	@Test
	void ca12_35_pedido_de_11_min_nao_refeito_mas_a_mensagem_nova_do_cliente_e_atendida_uma_vez() {
		ligar("ia_primeiro");
		cliente("oi");
		respondidoHaMin(11);
		reiniciar();
		cliente("alguém?");
		vencer();
		rodarAgendador();
		depois();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// --- transferência condicional ---

	// port: test_qa_spec06_volta1.py::test_qa_v1_bloqueio_durante_o_envio_da_transferencia
	@Test
	void ca12_31_bloqueio_durante_o_envio_da_transferencia_nao_transfere_e_fica_silenciada() {
		empresa.responder("transferir", Map.of("motivo", "cancelar", "mensagem_cliente", "já te passo"));
		ligar("ia_primeiro");
		cliente("quero cancelar");
		vencer();
		long c = convA();
		aposEnvio(1, id -> bloqueios.bloquear(numA, CLI, null));
		rodarAgendador();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("silenciada");
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(l.get("motivo_transferencia")).isNull();
		var p = pedidoUnico();
		assertThat(p.get("descartada_motivo")).isEqualTo("estado_mudou");
		assertThat(num(p.get("enviadas"))).isEqualTo(1);
		assertThat(eventos(c)).noneMatch(ev -> "ia".equals(ev.get("origem")));
		depois();
		assertThat(enviadasAo(CLI)).containsExactly("já te passo");
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_silenciar_pelo_comando_durante_a_transferencia
	@Test
	void ca12_31_silenciar_pelo_comando_durante_a_transferencia_nao_transfere() {
		empresa.responder("transferir", Map.of("motivo", "cancelar"));
		ligar("ia_primeiro");
		cliente("quero cancelar");
		vencer();
		long c = convA();
		aposEnvio(1, id -> emFio(() -> webhookDoDono("#silenciar 5542999990001")));
		rodarAgendador();
		esperarFios();
		esperarAte(() -> "silenciada".equals(linhaDe(c).get("estado")), 15); // o postar volta antes de o comando correr
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_atendente_durante_o_envio_da_transferencia
	@Test
	void ca12_31_atendente_durante_o_envio_da_transferencia_espera_o_lock_e_limpa_o_aguardando() {
		empresa.responder("transferir", Map.of("motivo", "cancelar"));
		ligar("ia_primeiro");
		cliente("quero cancelar");
		vencer();
		long c = convA();
		aposEnvio(1, id -> {
			fios.add(Thread.ofVirtual().start(Propaga.run(() -> postar("atend-a", msg(CLI).deMim().texto("oi, sou a Ana").push("Atendente Zé")))));
			dormir(150);
		});
		rodarAgendador();
		esperarFios();
		aquietarAtendimento();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(papeis(numA, CLI)).containsExactly("user", "assistant", "atendente");
	}

	// --- limite por hora reconferido no envio ---

	// port: test_qa_spec06_volta1.py::test_qa_v1_limite_exato_no_envio
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {"29|a|a", "29|a,b|", "28|a,b|a,b", "27|a,b,c|a,b,c", "28|a,b,c|"})
	void ca12_28_limite_exato_no_envio_a_resposta_que_estoura_o_limite_nao_sai_inteira(int ja, String mensagens, String saem) {
		ligar("ia_primeiro", "max_respostas_hora", 30);
		jaRespondidas(ja);
		responderCom(mensagens.split(","));
		cliente("oi");
		vencer();
		rodarAgendador();
		List<String> esperadas = saem == null || saem.isEmpty() ? List.of() : List.of(saem.split(","));
		assertThat(enviadasAo(CLI)).isEqualTo(esperadas);
		long c = convA();
		if (esperadas.isEmpty()) {
			assertThat(pedidosDe(c).getFirst().get("descartada_motivo")).isEqualTo("limite_hora");
			assertThat(num(pedidosDe(c).getFirst().get("enviadas"))).isZero();
			assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
			assertThat(eventos(c).getLast().get("dados_json")).isEqualTo("{\"motivo\": \"limite_hora\"}");
		}
		assertThat(estado.respostasNaUltimaHora(numA)).isLessThanOrEqualTo(30);
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_limite_30_ja_atingido_nem_pede
	@Test
	void ca12_28_limite_30_ja_atingido_nem_pede_ao_provedor() {
		ligar("ia_primeiro", "max_respostas_hora", 30);
		jaRespondidas(30);
		cliente("oi");
		vencer();
		rodarAgendador();
		assertThat(empresa.quantos()).isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_limite_com_pedidos_paralelos_nao_estoura
	@Test
	void ca12_28_limite_com_pedidos_paralelos_nao_estoura_o_maximo() {
		ligar("ia_primeiro", "max_respostas_hora", 30);
		jaRespondidas(29);
		var jids = new ArrayList<String>();
		for (int i = 0; i < 4; i++) {
			jids.add("55429999902" + String.format("%02d", i) + SUFIXO);
		}
		for (String j : jids) {
			clienteEm("atend-a", numA, j, "oi");
		}
		vencer();
		rodarAgendador();
		assertThat(jids.stream().mapToInt(j -> enviadasAo(j).size()).sum()).isEqualTo(1);
		assertThat(estado.respostasNaUltimaHora(numA)).isEqualTo(30);
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_limite_de_outro_numero_nao_conta
	@Test
	void ca12_28_o_limite_de_outro_numero_nao_conta() {
		ligar("ia_primeiro", "max_respostas_hora", 30);
		ligar(numB, "ia_primeiro", "max_respostas_hora", 30);
		jaRespondidas(30, numB, "atend-b");
		responderCom("a", "b", "c");
		cliente("oi");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).containsExactly("a", "b", "c");
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_limite_nao_bloqueia_transferencia
	@Test
	void ca12_28_o_limite_nao_bloqueia_a_transferencia() {
		ligar("ia_primeiro", "max_respostas_hora", 30);
		jaRespondidas(29);
		empresa.responder("transferir", Map.of("motivo", "x"));
		cliente("quero cancelar");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(linhaDe(convA()).get("aguardando_humano_desde")).isNotNull();
	}

	// --- número inativo / desconectado e reativado ---

	// port: test_qa_spec06_volta1.py::test_qa_v1_numero_reativado_nao_ressuscita_a_resposta_velha
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {"UPDATE numero SET ativo = FALSE WHERE id = ?|UPDATE numero SET ativo = TRUE WHERE id = ?",
			"UPDATE numero SET status = 'desconectado' WHERE id = ?|UPDATE numero SET status = 'conectado' WHERE id = ?"})
	void ca12_34_numero_reativado_nao_ressuscita_a_resposta_velha(String parar, String voltar) {
		ligar("ia_primeiro");
		cliente("oi");
		jdbc.sql(parar).param(numA).update();
		vencer();
		rodarAgendador();
		assertThat(envios()).isEmpty();
		assertThat(empresa.quantos()).isZero();
		jdbc.sql(voltar).param(numA).update();
		depois();
		assertThat(envios()).as("respondeu à mensagem de quando o número estava parado").isEmpty();
		cliente("oi de novo");
		vencer();
		rodarAgendador();
		depois();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_numero_desativado_entre_a_primeira_e_a_segunda
	@Test
	void ca12_34_numero_desativado_entre_a_primeira_e_a_segunda_para_com_numero_inativo() {
		prepararDuas();
		aposEnvio(1, id -> jdbc.sql("UPDATE numero SET ativo = FALSE WHERE id = ?").param(numA).update());
		rodarAgendador();
		assertThat(enviadasAo(CLI)).containsExactly(DUAS.get(0));
		var p = pedidoUnico();
		assertThat(num(p.get("enviadas"))).isEqualTo(1);
		assertThat(p.get("descartada_motivo")).isEqualTo("numero_inativo");
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_numero_desconectado_durante_o_pedido
	@Test
	void ca12_34_numero_desconectado_durante_o_pedido_descarta_com_numero_inativo() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		long c = convA();
		empresa.responder("transferir", Map.of("motivo", "x"));
		var tarefas = penduradas();
		jdbc.sql("UPDATE numero SET status = 'desconectado' WHERE id = ?").param(numA).update();
		terminar(tarefas);
		assertThat(envios()).isEmpty();
		assertThat(pedidosDe(c).getFirst().get("descartada_motivo")).isEqualTo("numero_inativo");
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_numero_conectando_ou_desconhecido_continua_respondendo
	@Test
	void ca12_34_numero_conectando_ou_desconhecido_continua_respondendo() {
		ligar("ia_primeiro");
		for (String[] caso : new String[][]{{"conectando", CLI}, {"desconhecido", CLI2}}) {
			jdbc.sql("UPDATE numero SET status = ? WHERE id = ?").params(caso[0], numA).update();
			clienteEm("atend-a", numA, caso[1], "oi");
			vencer();
			rodarAgendador();
			assertThat(enviadasAo(caso[1])).as(caso[0]).hasSize(1);
		}
	}

	// --- "+" e o DDI (o comando é da 12a; a conversa é a do agendador) ---

	// port: test_qa_spec06_volta1.py::test_qa_v1_mais_mantem_o_ddi
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {"#ia +55 42 99999-0001|5542999990001", "#ia +5542999990001|5542999990001",
			"#ia +55 (42) 9954-0171|5542999540171", "#ia +554299540171|5542999540171", "#ia +1 415 555 0100|14155550100",
			"#ia +1 (415) 555-0100|14155550100", "#ia (+1) 415 555 0100|14155550100", "#ia +44 20 7946 0958|442079460958"})
	void ca12_28_o_mais_mantem_o_ddi_no_comando_ia(String texto, String tel) {
		ligar("ia_primeiro");
		String jid = tel + SUFIXO;
		postar("atend-a", msg(jid).texto("oi").push("Cliente"));
		esperarMensagens(numA, jid, 1);
		atendenteDiz(jid, "atend-a", "oi");
		esperarMensagens(numA, jid, 2);
		long c = conversaId(numA, jid);
		comando(texto);
		assertThat(linhaDe(c).get("estado")).as(texto).isEqualTo("ia");
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_mais_1_nao_acha_a_conversa_brasileira_com_os_mesmos_digitos
	@Test
	void ca12_28_mais_1_nao_acha_a_conversa_brasileira_com_os_mesmos_digitos() {
		ligar("ia_primeiro");
		String jid = "5511999990001" + SUFIXO;
		postar("atend-a", msg(jid).texto("oi"));
		esperarMensagens(numA, jid, 1);
		atendenteDiz(jid, "atend-a", "oi");
		esperarMensagens(numA, jid, 2);
		long c = conversaId(numA, jid);
		comando("#ia +1 1999990001");
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		comando("#ia 11 99999-0001");
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
	}

	// --- humano_primeiro com responder_em vencido ---

	// port: test_qa_spec06_volta1.py::test_qa_v1_humano_primeiro_timeout_com_o_laco_parado_aplica_a_carencia
	@Test
	void ca12_28_humano_primeiro_timeout_com_o_laco_parado_aplica_a_carencia() {
		ligar("humano_primeiro", "carencia_s", 120, "retorno_ia_min", 30);
		cliente("Quero trocar um produto");
		vencer(60);
		atendente("Oi Maria, claro!");
		relogio.avancar(Duration.ofMinutes(40));
		cliente("Ainda está aí?");
		assertThat(estadoDaConversa()).isEqualTo("ia");
		vencer(119);
		assertThat(pedidosNovos()).isZero();
		vencer(1);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_humano_primeiro_carencia_ja_vencida_sem_vaga_nao_recomeca
	@Test
	void ca12_28_humano_primeiro_carencia_ja_vencida_sem_vaga_nao_recomeca_a_carencia() {
		ligar("humano_primeiro", "carencia_s", 120, "agrupamento_s", 8);
		cliente("oi");
		long c = convA();
		vencer(130);
		cliente("alguém?");
		String esperado = LocalDateTime.parse(agora()).plusSeconds(8).toString();
		assertThat(linhaDe(c).get("responder_em")).as("a carência recomeçou para quem já esperou")
				.isEqualTo(esperado.length() == 16 ? esperado + ":00" : esperado);
	}

	// port: test_qa_spec06_volta1.py::test_qa_v1_humano_primeiro_rajada_sem_atendente_nao_empurra_indefinidamente
	@Test
	void ca12_28_humano_primeiro_rajada_sem_atendente_nao_empurra_a_resposta_indefinidamente() {
		ligar("humano_primeiro", "carencia_s", 120, "agrupamento_s", 8);
		cliente("1");
		long c = convA();
		for (int i = 2; i < 6; i++) {
			vencer(100);
			cliente(String.valueOf(i));
		}
		String limite = LocalDateTime.parse(agora()).plusSeconds(8).toString();
		limite = limite.length() == 16 ? limite + ":00" : limite;
		assertThat(((String) linhaDe(c).get("responder_em")).compareTo(limite)).isLessThanOrEqualTo(0);
	}
}
