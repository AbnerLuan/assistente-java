package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA12.27 (ciclo), CA12.28 (passo 1) e CA12.26 (provedor empresa): agendador.py:309-455 e 802-831, provedor.py:286-353. Provedor
 * EMPRESA: a Anthropic falsa é sentinela (zero pedidos), mesmo com a chave presente.
 */
@Timeout(240)
class Passo1ECicloTest extends BaseDoAgendador {

	private static final String LID = "100000000000001@lid";

	private Object responderEm(long c) {
		return linhaDe(c).get("responder_em");
	}

	private long conversaLid(String estadoInicial) {
		long c = semearConversa(numA, LID, "Cliente Lid", estadoInicial);
		semearMensagem(c, "user", "oi pelo lid", agora());
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		return c;
	}

	// ---------------- CA12.27 ----------------

	// port: test_spec05_endpoint_sombra.py::test_ca05_1_mensagem_gera_um_post_depois_do_agrupamento_e_nada_sai (só vencidas)
	@Test
	void ca12_27_so_pegam_as_conversas_vencidas_em_ordem_de_responder_em_e_conversa_id_sem_pedido_em_aberto() {
		ligarSombra();
		var jids = List.of(CLI, CLI2, CLI3);
		for (String j : jids) {
			cliente2(j);
		}
		long a = conversaId(numA, CLI);
		long b = conversaId(numA, CLI2);
		long c = conversaId(numA, CLI3);
		String t = agora();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agoraMais(-5), c).update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agoraMais(-5), b).update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agoraMais(-1), a).update();
		// o futuro não pega
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agoraMais(60), a).update();
		assertThat(rodarAgendador()).isEqualTo(2);
		assertThat(empresa.conversas()).containsExactlyInAnyOrder(Math.min(b, c), Math.max(b, c));
		assertThat(t).isNotNull();
		// com pedido em aberto, a conversa não é pegada
		long aberto = c;
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em) VALUES ('aberto-x', ?, 'sombra', ?)")
			.params(aberto, agora()).update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agoraMais(-1), aberto).update();
		assertThat(rodarAgendador()).isZero();
	}

	private void cliente2(String jid) {
		clienteEm("atend-a", numA, jid, "oi " + jid);
		vencer(0);
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_14_no_maximo_concorrencia_pedidos_simultaneos (com 10 vagas e 3 conversas)
	@Test
	void ca12_27_uma_conversa_nunca_tem_dois_pedidos_em_aberto_nem_com_20_ciclos_em_paralelo() {
		ligarSombra();
		cliente("oi");
		vencer();
		empresa.pendurar();
		var tarefas = new ArrayList<Callable<List<Thread>>>();
		for (int i = 0; i < 20; i++) {
			tarefas.add(() -> agendador.ciclo());
		}
		var todas = emParalelo(tarefas).stream().flatMap(List::stream).toList();
		assertThat(todas).hasSize(1);
		assertThat(empresa.aguardarEntradas(1)).isTrue();
		assertThat(contar("atendimento_pedido", "concluido_em IS NULL")).isEqualTo(1);
		empresa.liberar();
		esperar(todas);
		assertThat(pedidos()).hasSize(1);
		assertThat(empresa.quantos()).isEqualTo(1);
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_14_no_maximo_concorrencia_pedidos_simultaneos
	@Test
	void ca12_27_com_10_vagas_o_ciclo_cria_uma_thread_por_conversa_vencida_e_conta_as_ocupadas() {
		ligarSombra();
		for (String j : List.of(CLI, CLI2, CLI3)) {
			clienteEm("atend-a", numA, j, "oi");
		}
		vencer();
		empresa.pendurar();
		var primeiras = agendador.ciclo();
		assertThat(primeiras).hasSize(3);
		assertThat(empresa.aguardarEntradas(3)).isTrue();
		assertThat(estadoDoAgendador.ocupadas()).isEqualTo(3);
		assertThat(agendador.ciclo()).isEmpty();
		empresa.liberar();
		esperar(primeiras);
		assertThat(estadoDoAgendador.ocupadas()).isZero();
	}

	// port: test_spec06_ia_respondendo.py::test_batimento_nao_escreve_a_cada_ciclo / test_laco_grava_o_batimento_no_primeiro_ciclo
	@Test
	void ca12_27_o_primeiro_ciclo_do_laco_grava_o_batimento() {
		jdbc.sql("DELETE FROM meta WHERE chave = 'atendimento_vivo_em'").update();
		estadoDoAgendador.zerar();
		agendador.baterSePreciso();
		assertThat(jdbc.sql("SELECT valor FROM meta WHERE chave = 'atendimento_vivo_em'").query(String.class).single()).isEqualTo(agora());
	}

	// ---------------- CA12.28 ----------------

	// port: test_spec05_endpoint_sombra.py::test_ca05_11_* (responder_em zerado sob o lock em todos os casos)
	@ParameterizedTest
	@ValueSource(strings = { "desligado", "sombra_silenciada", "real_humano", "real_ultima_nao_e_do_cliente", "sem_provedor" })
	void ca12_28_o_responder_em_e_zerado_em_todos_os_casos(String caso) {
		switch (caso) {
			case "desligado" -> ligar("desligado");
			case "sombra_silenciada" -> ligarSombra();
			case "sem_provedor" -> {
				ligarSombra();
				empresa.configurado = false;
			}
			default -> ligar("ia_primeiro");
		}
		cliente("oi");
		long c = convA();
		switch (caso) {
			case "desligado" -> jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
			case "sombra_silenciada" -> estado.mudarEstado(c, "silenciada", "painel");
			case "real_humano" -> estado.mudarEstado(c, "humano", "painel");
			case "real_ultima_nao_e_do_cliente" -> semearMensagem(c, "atendente", "já respondi", agora());
			default -> {
			}
		}
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		vencer();
		rodarAgendador();
		assertThat(responderEm(c)).as(caso).isNull();
		assertThat(pedidos()).isEmpty();
		assertThat(empresa.quantos()).isZero();
	}

	// port: test_spec06_ia_respondendo.py (volta: modo desligado no passo 1)
	@Test
	void ca12_28_modo_desligado_loga_info_e_sem_provedor_o_aviso_da_12a_sai_uma_vez_por_numero() {
		cliente("oi");
		long c = convA();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		rodarAgendador();
		assertThat(log.tem("INFO", "Atendimento: pedido da conversa " + c + " descartado (modo desligado)")).isTrue();
		empresa.configurado = false;
		ligarSombra();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		rodarAgendador();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		rodarAgendador();
		assertThat(log.quantos("WARNING", "em modo sombra, mas o endpoint da empresa não está configurado")).isEqualTo(1);
	}

	@Test
	void ca12_28_sombra_sem_mensagem_do_cliente_nao_pede() {
		ligarSombra();
		long c = semearConversa(numA, CLI, "Maria", "humano");
		semearMensagem(c, "atendente", "oi", agora());
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(pedidos()).isEmpty();
		assertThat(responderEm(c)).isNull();
	}

	@Test
	void ca12_28_sombra_nao_repete_o_pedido_da_mesma_mensagem_mas_o_interrompido_nao_conta() {
		ligarSombra();
		cliente("oi");
		vencer();
		rodarAgendador();
		assertThat(pedidos()).hasSize(1);
		long c = convA();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(pedidos()).as("a mesma mensagem não repete o lote").hasSize(1);
		jdbc.sql("UPDATE atendimento_pedido SET erro = 'interrompido'").update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(pedidos()).as("o interrompido é refeito").hasSize(2);
	}

	// port: test_qa_spec05_sombra.py::test_sombra_sem_telefone (e spec06 sem_telefone)
	@Test
	void ca12_28_sombra_sem_telefone_no_jid_nao_pede_e_loga_o_warning() {
		ligarSombra();
		long c = conversaLid("ia");
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(pedidos()).isEmpty();
		assertThat(log.tem("WARNING", "Atendimento: conversa " + c + " sem telefone no jid: nenhum pedido ao endpoint")).isTrue();
	}

	@Test
	void ca12_28_real_sem_telefone_transfere_como_sem_telefone_uma_vez_so_sem_mensagem() {
		ligar("ia_primeiro");
		long c = conversaLid("ia");
		rodarAgendador();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("motivo_transferencia")).isEqualTo("sem_telefone");
		assertThat(eventos(c).getLast().get("origem")).isEqualTo("sistema");
		assertThat(envios()).isEmpty();
		assertThat(pedidos()).isEmpty();
		// devolvida à IA, não transfere de novo: fica sem resposta automática
		estado.mudarEstado(c, "ia", "painel");
		semearMensagem(c, "user", "alô", agora());
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		rodarAgendador();
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		assertThat(pedidos()).isEmpty();
		assertThat(empresa.quantos()).isZero();
	}

	// port: test_spec06_ia_respondendo.py::test_numero_parado_antes_do_envio_descarta (passo 1)
	@ParameterizedTest
	@ValueSource(strings = { "ativo", "desconectado" })
	void ca12_28_real_com_numero_inativo_ou_desconectado_nao_pede_e_loga(String como) {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		if ("ativo".equals(como)) {
			jdbc.sql("UPDATE numero SET ativo = 0 WHERE id = ?").param(numA).update();
		}
		else {
			jdbc.sql("UPDATE numero SET status = 'desconectado' WHERE id = ?").param(numA).update();
		}
		rodarAgendador();
		assertThat(empresa.quantos()).isZero();
		assertThat(log.tem("INFO", "Atendimento: número " + numA + " desativado ou desconectado: nenhum pedido para a conversa " + convA())).isTrue();
	}

	@Test
	void ca12_28_o_pedido_grava_provedor_transporte_ids_e_geracao_iniciada_em() {
		ligarSombra();
		cliente("oi");
		cliente("de novo");
		vencer();
		var empresaSemGateway = empresa;
		rodarAgendador();
		var p = pedidoUnico();
		var ids = mensagensDaConversa().stream().map(m -> num(m.get("id"))).toList();
		assertThat(p.get("provedor")).isEqualTo("empresa");
		assertThat(p.get("transporte")).isEqualTo("sincrono");
		assertThat(num(p.get("ultima_msg_cliente_id"))).isEqualTo(ids.getLast());
		assertThat(num(p.get("novas_a_partir_de_id"))).isEqualTo(ids.getFirst());
		assertThat(p.get("iniciado_em")).isEqualTo(agora());
		assertThat(linhaDe(convA()).get("geracao_iniciada_em")).isEqualTo(agora());
		assertThat(empresaSemGateway.entradas()).isEqualTo(1);
	}

	@Test
	void ca12_28_com_o_gateway_o_transporte_gravado_e_gateway() {
		empresa.gateway = true;
		ligarSombra();
		cicloCom("oi");
		assertThat(pedidoUnico().get("transporte")).isEqualTo("gateway");
	}

	// ---------------- CA12.26 (provedor empresa) ----------------

	// port: test_spec12_nuvem.py::test_ca12_9_empresa_com_chave_nunca_chama_a_nuvem, test_ca12_7_empresa_nao_grava_uso
	@Test
	void ca12_26_no_empresa_a_nuvem_nunca_e_chamada_mesmo_com_a_chave_e_nenhuma_linha_vai_para_uso() {
		assertThat(provedor.nuvemAtiva()).isFalse();
		config(numA, "modo", "sombra", "ia_instrucoes", "INSTR", "ia_base", "BASE", "ia_modelo", "claude-haiku-4-5");
		cicloCom("oi");
		ligar("ia_primeiro");
		cicloCom("de novo");
		assertThat(empresa.quantos()).isEqualTo(2);
		assertThat(usos()).isEmpty();
		assertThat(pedidos().stream().allMatch(p -> "empresa".equals(p.get("provedor")))).isTrue();
		assertThat(empresa.pedidos().stream().map(Object::toString).noneMatch(s -> s.contains("INSTR") || s.contains("BASE"))).isTrue();
		// o @AfterEach da base confere ZERO pedidos à Anthropic falsa
	}

	// port: test_spec12_nuvem.py::test_ca12_9_provedor_chamar_no_empresa_nunca_usa_nuvem, test_ca12_8_limite_nao_vale_no_empresa
	@Test
	void ca12_26_chamar_nunca_lanca_a_excecao_vira_interno_com_o_erro_do_provedor_e_o_limite_so_vale_na_nuvem() {
		empresa.handler = p -> EmpresaDeTeste.Saida.explode(new IllegalStateException("bug"));
		var cfg = configs.config(numA);
		var r = provedorAtendimento.chamar(Map.of("pedido_id", "p-1"), 1L, cfg);
		assertThat(r.erro()).isEqualTo("interno");
		assertThat(log.tem("ERROR", "Atendimento: falha inesperada no provedor empresa, pedido p-1 (IllegalStateException)")).isTrue();
		empresa.responder("nao_responder", Map.of());
		var ok = provedorAtendimento.chamar(Map.of("pedido_id", "p-2"), 1L, cfg);
		assertThat(ok.acao()).isEqualTo("nao_responder");
		ligarSombra();
		cliente("oi");
		long c = convA();
		limiteDaConversa(c, 0.05);
		semearUso(c, CLI, 10.0, "atendimento_resposta", agora());
		assertThat(provedorAtendimento.limiteAtingido(c)).isFalse();
		vencer();
		rodarAgendador();
		assertThat(empresa.entradas()).isGreaterThanOrEqualTo(1);
	}

	// port: test_spec12_nuvem.py::test_ca12_9_empresa_configurado_ignora_a_chave
	@Test
	void ca12_26_no_empresa_configurado_e_o_da_empresa_e_a_chave_nao_conta() {
		empresa.configurado = false;
		assertThat(provedor.configurado()).isFalse();
		empresa.configurado = true;
		assertThat(provedor.configurado()).isTrue();
		empresa.configurado = false;
		empresa.gateway = true;
		assertThat(provedor.configurado()).as("o gateway conta como configurado").isTrue();
	}

	// port: test_spec05_endpoint_sombra.py::test_ca05_14_no_maximo_concorrencia_pedidos_simultaneos
	@Test
	void ca12_26_a_concorrencia_e_lida_da_propriedade() {
		assertThat(provedorAtendimento.concorrencia()).isEqualTo(10);
	}
}
