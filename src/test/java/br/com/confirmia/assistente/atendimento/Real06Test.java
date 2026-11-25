package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.atendimento.EmpresaDeTeste.Saida;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA12.28, CA12.30, CA12.31, CA12.34 pelo lado real: a IA responde, transfere ou não faz nada, com as conferências de corrida sob o
 * lock da conversa (agendador.py:523-684). Portes de test_spec06_ia_respondendo.py (a parte do agendador, 83 de 110 com os da 12a).
 */
@Timeout(240)
class Real06Test extends BaseDoAgendador {

	private static final String PADRAO = "Vou verificar os detalhes com atenção e já te retorno.";
	private static final String HORARIO = "{\"sex\":[[\"08:00\",\"18:00\"]]}";

	private void ligarReal(Object... extra) {
		ligar("ia_primeiro", extra);
	}

	private String estadoDaConversa() {
		return (String) linhaDe(convA()).get("estado");
	}

	/** Pendura o provedor, cria a thread e espera o pedido entrar; devolve as threads. */
	private List<Thread> penduradas() {
		empresa.pendurar();
		// aguardarEntradas conta o acumulado: espera as entradas de agora além das de ciclos anteriores do teste.
		int antes = empresa.entradas();
		var tarefas = agendador.ciclo();
		assertThat(empresa.aguardarEntradas(antes + tarefas.size())).isTrue();
		return tarefas;
	}

	private void terminar(List<Thread> tarefas) {
		empresa.liberar();
		esperar(tarefas);
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_1_dois_envios_em_ordem_apos_o_agrupamento
	@Test
	void ca12_30_dois_envios_em_ordem_depois_do_agrupamento_gravados_como_assistant() {
		empresa.responder("responder", Map.of("mensagens", List.of("Oi! Abrimos sim.", "Posso ajudar com mais alguma coisa?")));
		ligarReal();
		cliente("vocês abrem sábado?");
		vencer(7);
		assertThat(pedidosNovos()).isZero();
		assertThat(empresa.quantos()).isZero();
		assertThat(envios()).isEmpty();
		vencer(1);
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(empresa.pedidos().getFirst().get("modo")).isEqualTo("real");
		assertThat(enviadasAo(CLI)).containsExactly("Oi! Abrimos sim.", "Posso ajudar com mais alguma coisa?");
		var ms = mensagensDaConversa();
		assertThat(ms.stream().map(m -> m.get("papel")).toList()).containsExactly("user", "assistant", "assistant");
		var p = pedidoUnico();
		assertThat(ms.subList(1, 3).stream().map(m -> num(m.get("pedido_id") == null ? 0 : 1)).toList()).containsExactly(1L, 1L);
		assertThat(ms.get(1).get("wa_msg_id")).isNotNull();
		assertThat(contar("mensagem_enviada", "numero_id = ?", numA)).isEqualTo(2);
		assertThat(p.get("modo")).isEqualTo("real");
		assertThat(p.get("acao")).isEqualTo("responder");
		assertThat(num(p.get("enviadas"))).isEqualTo(2);
		assertThat(p.get("descartada_motivo")).isNull();
		var l = linhaDe(convA());
		assertThat(l.get("estado")).isEqualTo("ia");
		assertThat(l.get("ultima_ia_em")).isNotNull();
		assertThat(l.get("responder_em")).isNull();
		assertThat(presencas()).isNotEmpty().allMatch(x -> x.startsWith("atend-a|"));
		assertThat(digitando.esperas().getFirst().segundos()).isEqualTo(Math.min(2 + "Oi! Abrimos sim.".length() / 40.0, 8));
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_1_eco_do_envio_nunca_vira_atendente
	@Test
	void ca12_34_o_eco_fromme_do_envio_nunca_vira_atendente() {
		ligarReal();
		cicloCom("oi");
		String idEnviado = (String) mensagensDaConversa().get(1).get("wa_msg_id");
		postar("atend-a", msg(CLI, idEnviado).deMim().texto("Olá! Já vejo isso para você.").push("Atendente Zé"));
		aquietarAtendimento();
		assertThat(papeis(numA, CLI)).containsExactly("user", "assistant");
		assertThat(estadoDaConversa()).isEqualTo("ia");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_9_envio_acontece_sob_o_lock (o eco antes de o sendText voltar)
	@Test
	void ca12_34_o_envio_acontece_sob_o_lock_e_o_eco_que_chega_antes_do_retorno_nao_vira_atendente() {
		ligarReal();
		cliente("oi");
		vencer();
		var ocupado = new AtomicReference<Boolean>();
		evo.antesDeResponderSendText((pedido, id) -> {
			ocupado.set(locks.ocupado(numA, CLI));
			// o eco fromMe chega ANTES de o sendText voltar: o webhook espera o lock, que o envio segura
			Thread.ofVirtual().start(Propaga.run(() -> postar("atend-a", msg(CLI, id).deMim().texto("Olá! Já vejo isso para você.").push("Atendente Zé"))));
			dormir(150);
		});
		rodarAgendador();
		assertThat(ocupado.get()).isTrue();
		aquietarAtendimento();
		assertThat(papeis(numA, CLI)).containsExactly("user", "assistant");
		assertThat(estadoDaConversa()).isEqualTo("ia");
	}

	// port: test_spec06_ia_respondendo.py::test_digitando_tem_teto_de_8_segundos
	@Test
	void ca12_30_o_digitando_tem_teto_de_8_segundos() {
		empresa.responder("responder", Map.of("mensagens", List.of("x".repeat(1000))));
		ligarReal();
		cicloCom("oi");
		assertThat(digitando.esperas().getFirst().segundos()).isEqualTo(8.0);
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_11_texto_enviado_e_exatamente_o_do_endpoint
	@Test
	void ca12_30_o_texto_enviado_e_exatamente_o_que_o_provedor_mandou_sem_aparar() {
		var textos = List.of("*Olá*, Maria!  👩‍👩‍👧 ação\n\n  linha 2", "مرحبا _itálico_ <b>não é html</b> [imagem]", "3️⃣ fim");
		// o contrato apara (validar): o que sai é o aparado, sem mais nenhuma alteração
		empresa.responder("responder", Map.of("mensagens", List.of("  " + textos.get(0) + "\n", textos.get(1), textos.get(2))));
		ligarReal();
		cicloCom("oi");
		assertThat(enviadasAo(CLI)).isEqualTo(textos);
		assertThat(mensagensDaConversa().stream().filter(m -> "assistant".equals(m.get("papel"))).map(m -> m.get("conteudo")).toList())
				.isEqualTo(textos);
	}

	// port: test_spec06_ia_respondendo.py::test_responder_grava_a_ia_no_historico_do_proximo_pedido
	@Test
	void ca12_30_a_resposta_da_ia_entra_no_historico_do_pedido_seguinte() {
		ligarReal();
		cicloCom("oi");
		cicloCom("e o prazo?");
		var segundo = empresa.pedidos().get(1);
		assertThat(lista(segundo.get("mensagens")).stream().map(m -> m.get("autor")).toList()).containsExactly("cliente", "ia", "cliente");
		assertThat(enviadasAo(CLI)).hasSize(2);
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_3_atendente_durante_o_pedido_descarta, test_ca06_3_atendente_no_mesmo_segundo_que_o_pedido
	@Test
	void ca12_34_atendente_durante_o_pedido_descarta_com_humano_assumiu_mesmo_no_mesmo_segundo() {
		ligarReal();
		cliente("oi, preciso de ajuda");
		vencer();
		var tarefas = penduradas();
		assertThat(locks.ocupado(numA, CLI)).isFalse();
		postar("atend-a", msg(CLI).deMim().texto("Oi! Já vejo").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 2);
		terminar(tarefas);
		assertThat(envios()).isEmpty();
		var p = pedidoUnico();
		assertThat(p.get("acao")).isEqualTo("responder");
		assertThat(num(p.get("enviadas"))).isZero();
		assertThat(p.get("descartada_motivo")).isEqualTo("humano_assumiu");
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_3_atendente_durante_o_digitando_descarta
	@Test
	void ca12_34_atendente_durante_o_digitando_descarta_e_a_presenca_foi_desligada() {
		ligarReal();
		cliente("oi");
		vencer();
		var livre = new AtomicReference<Boolean>();
		digitando.aoDormir = () -> {
			livre.set(!locks.ocupado(numA, CLI));
			postar("atend-a", msg(CLI).deMim().texto("deixa comigo").push("Atendente Zé"));
		};
		rodarAgendador();
		assertThat(livre.get()).isTrue();
		assertThat(envios()).isEmpty();
		assertThat(pedidoUnico().get("descartada_motivo")).isEqualTo("humano_assumiu");
		assertThat(presencas()).isNotEmpty();
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_4_cliente_durante_o_pedido_descarta_e_sai_um_novo
	@Test
	void ca12_34_cliente_durante_o_pedido_descarta_com_cliente_mandou_mais_e_sai_um_pedido_novo() {
		ligarReal();
		cliente("primeira");
		vencer();
		empresa.responder("responder", Map.of("mensagens", List.of("resposta à primeira")));
		var tarefas = penduradas();
		postar("atend-a", msg(CLI).texto("segunda, durante o pedido"));
		esperarMensagens(numA, CLI, 2);
		terminar(tarefas);
		vencer();
		empresa.responder("responder", Map.of("mensagens", List.of("resposta às duas")));
		var segunda = agendador.ciclo();
		assertThat(segunda).hasSize(1);
		esperar(segunda);
		assertThat(enviadasAo(CLI)).containsExactly("resposta às duas");
		var ps = pedidos();
		assertThat(ps.get(0).get("descartada_motivo")).isEqualTo("cliente_mandou_mais");
		assertThat(num(ps.get(0).get("enviadas"))).isZero();
		assertThat(num(ps.get(1).get("enviadas"))).isEqualTo(1);
		assertThat(ps.get(1).get("descartada_motivo")).isNull();
		assertThat(lista(empresa.pedidos().get(1).get("mensagens")).stream().map(m -> m.get("texto")).toList())
				.containsExactly("primeira", "segunda, durante o pedido");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_9_lock_livre_no_digitando
	@Test
	void ca12_30_o_lock_esta_livre_durante_o_digitando() {
		ligarReal();
		cicloCom("oi");
		assertThat(digitando.esperas()).hasSize(1);
		assertThat(digitando.esperas().getFirst().locksOcupados()).isZero();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_5_dentro_do_horario_nada, test_ca06_5_fora_do_horario_responde, test_ca06_5_feriado_e_fora_do_horario, test_ca06_5_agendado_fora_e_vencido_dentro_nao_pede
	@Test
	void ca12_28_so_fora_do_horario_dentro_nada_fora_e_feriado_respondem_e_vencido_dentro_nao_pede() {
		ligar("so_fora_do_horario", "horario_json", HORARIO);
		cliente("oi");
		assertThat(linhaDe(convA()).get("responder_em")).isNull();
		vencer(30);
		assertThat(pedidosNovos()).isZero();
		assertThat(envios()).isEmpty();
		// fora: 18:30
		relogio.avancar(Duration.ofHours(4));
		cicloCom("de novo");
		assertThat(mapa(empresa.pedidos().getFirst().get("contexto")).get("dentro_do_horario")).isEqualTo(false);
		assertThat(enviadasAo(CLI)).hasSize(1);
		// feriado
		jdbc.sql("DELETE FROM atendimento_pedido").update();
		relogio.definir(java.time.LocalDateTime.of(2026, 10, 16, 14, 30));
		config(numA, "horario_json", "{\"sex\":[[\"08:00\",\"18:00\"]],\"feriados\":[\"2026-10-16\"]}");
		cicloCom("feriado");
		assertThat(enviadasAo(CLI)).hasSize(2);
		// agendado fora, vencido dentro
		config(numA, "horario_json", "{\"sex\":[[\"14:31\",\"18:00\"]]}");
		cliente("fora agora");
		int antes = empresa.quantos();
		vencer(60);
		rodarAgendador();
		assertThat(empresa.quantos()).isEqualTo(antes);
		assertThat(linhaDe(convA()).get("responder_em")).isNull();
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_8_limite_por_hora
	@Test
	void ca12_28_limite_por_hora_transfere_sem_pedido_e_sem_mensagem() {
		ligarReal("max_respostas_hora", 2);
		cicloCom("um");
		clienteEm("atend-a", numA, CLI2, "dois");
		vencer();
		rodarAgendador();
		assertThat(envios()).hasSize(2);
		cicloCom("três");
		assertThat(empresa.quantos()).isEqualTo(2);
		assertThat(envios()).hasSize(2);
		long c = convA();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("responder_em")).isNull();
		var ultimo = eventos(c).getLast();
		assertThat(ultimo.get("origem")).isEqualTo("sistema");
		assertThat(ultimo.get("dados_json")).isEqualTo("{\"motivo\": \"limite_hora\"}");
		assertThat(pedidosDe(c)).hasSize(1);
		assertThat(log.tem("WARNING", "atingiu 2 respostas da IA na última hora: a conversa " + c + " passa para o atendente")).isTrue();
	}

	// port: test_spec06_ia_respondendo.py::test_limite_por_hora_conta_so_a_ultima_hora_e_so_o_numero
	@Test
	void ca12_28_limite_por_hora_conta_so_a_ultima_hora_e_so_o_numero() {
		ligarReal("max_respostas_hora", 1);
		ligar(numB, "ia_primeiro", "max_respostas_hora", 1);
		cicloCom("um");
		clienteEm("atend-b", numB, CLI, "oi");
		vencer();
		rodarAgendador();
		assertThat(envios()).hasSize(2);
		relogio.avancar(Duration.ofMinutes(61));
		cicloCom("depois de uma hora");
		assertThat(envios()).hasSize(3);
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_10_silenciada_nunca_recebe
	@ParameterizedTest
	@ValueSource(strings = {"sombra", "ia_primeiro", "humano_primeiro", "so_fora_do_horario"})
	void ca12_28_silenciada_nunca_recebe_nada(String modo) {
		ligar(modo);
		cliente("oi");
		estado.mudarEstado(convA(), "silenciada", "painel");
		cliente("oi de novo");
		relogio.avancar(Duration.ofMinutes(10));
		rodarAgendador();
		assertThat(envios()).isEmpty();
		assertThat(presencas()).isEmpty();
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_10_silenciada_durante_o_pedido_descarta
	@Test
	void ca12_34_silenciada_durante_o_pedido_descarta_com_estado_mudou() {
		ligarReal();
		cliente("oi");
		vencer();
		var tarefas = penduradas();
		bloqueios.bloquear(numA, CLI, "colega");
		terminar(tarefas);
		assertThat(envios()).isEmpty();
		assertThat(pedidoUnico().get("descartada_motivo")).isEqualTo("estado_mudou");
	}

	// port: test_spec06_ia_respondendo.py::test_modo_mudou_durante_o_pedido, test_troca_entre_modos_reais_nao_descarta
	@Test
	void ca12_34_modo_mudou_para_sombra_descarta_mas_troca_entre_modos_reais_nao() {
		ligarReal();
		cliente("oi");
		vencer();
		var t1 = penduradas();
		config(numA, "modo", "sombra");
		terminar(t1);
		assertThat(envios()).isEmpty();
		assertThat(pedidoUnico().get("descartada_motivo")).isEqualTo("modo_mudou");
		jdbc.sql("DELETE FROM atendimento_pedido").update();
		config(numA, "modo", "ia_primeiro");
		cliente("outra");
		vencer();
		var t2 = penduradas();
		config(numA, "modo", "humano_primeiro");
		terminar(t2);
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_spec06_ia_respondendo.py::test_modos_reais_com_estado_humano_nao_agendam
	@Test
	void ca12_28_modos_reais_com_estado_humano_nao_agendam_e_nao_pedem() {
		ligarReal();
		cliente("oi");
		atendente("oi");
		var agendado = linhaDe(convA()).get("responder_em");
		for (String modo : List.of("ia_primeiro", "humano_primeiro", "so_fora_do_horario")) {
			ligar(modo);
			vencer(1);
			cliente("mais uma no " + modo);
			assertThat(linhaDe(convA()).get("responder_em")).as(modo).isEqualTo(agendado);
		}
		vencer(600);
		assertThat(pedidosNovos()).isZero();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_13_nao_responder
	@Test
	void ca12_30_nao_responder_nao_envia_nada_nem_digitando() {
		empresa.responder("nao_responder", Map.of("motivo", "cliente pediu boleto fora do escopo"));
		ligarReal();
		cicloCom("oi");
		assertThat(envios()).isEmpty();
		assertThat(presencas()).isEmpty();
		assertThat(estadoDaConversa()).isEqualTo("ia");
		var p = pedidoUnico();
		assertThat(p.get("acao")).isEqualTo("nao_responder");
		assertThat(p.get("motivo")).isEqualTo("cliente pediu boleto fora do escopo");
		assertThat(num(p.get("enviadas"))).isZero();
		assertThat(p.get("descartada_motivo")).isNull();
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_14_transferir_com_mensagem_do_endpoint
	@Test
	void ca12_31_transferir_envia_a_mensagem_cliente_nunca_o_motivo_e_estado_vai_para_humano_com_origem_ia() {
		empresa.responder("transferir", Map.of("motivo", "MOTIVO-INTERNO cancelamento", "mensagem_cliente", "Já te passo para o time, um instante."));
		ligarReal();
		cicloCom("quero cancelar meu pedido");
		assertThat(enviadasAo(CLI)).containsExactly("Já te passo para o time, um instante.");
		assertThat(presencas()).isEmpty();
		long c = convA();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("aguardando_humano_desde")).isNotNull();
		assertThat(l.get("motivo_transferencia")).isEqualTo("MOTIVO-INTERNO cancelamento");
		assertThat(num(l.get("alertas_enviados"))).isZero();
		var ev = eventos(c).getLast();
		assertThat(List.of(ev.get("tipo"), ev.get("de"), ev.get("para"), ev.get("origem"))).containsExactly("estado_alterado", "ia", "humano", "ia");
		assertThat(ev.get("dados_json")).isEqualTo("{\"motivo\": \"MOTIVO-INTERNO cancelamento\"}");
		assertThat(envios().stream().noneMatch(e -> e.text().contains("MOTIVO-INTERNO"))).isTrue();
		var p = pedidoUnico();
		assertThat(num(p.get("enviadas"))).isEqualTo(1);
		assertThat(p.get("descartada_motivo")).isNull();
		assertThat(mensagensDaConversa().getLast().get("papel")).isEqualTo("assistant");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_14_transferir_sem_mensagem_usa_a_configurada, test_ca06_14_transferir_mensagem_invalida_usa_a_padrao
	@Test
	void ca12_31_sem_mensagem_cliente_ou_com_ela_invalida_usa_a_mensagem_de_transferencia_do_numero() {
		empresa.responder("transferir", Map.of("motivo", "MOTIVO-INTERNO"));
		ligarReal("mensagem_transferencia", "Um atendente já vai falar com você 🙏");
		cicloCom("quero falar com alguém");
		assertThat(enviadasAo(CLI)).containsExactly("Um atendente já vai falar com você 🙏");
		jdbc.sql("DELETE FROM conversa WHERE jid = ?").param(CLI).update();
		config(numA, "mensagem_transferencia", PADRAO);
		empresa.responder("transferir", Map.of("motivo", "x", "mensagem_cliente", "y".repeat(10001)));
		cicloCom("oi");
		assertThat(enviadasAo(CLI)).endsWith(PADRAO);
	}

	// port: test_spec06_ia_respondendo.py::test_transferir_com_envio_falhando_transfere_mesmo_assim
	@Test
	void ca12_31_transferir_com_o_envio_falhando_transfere_mesmo_assim() {
		empresa.responder("transferir", Map.of());
		evo.falhar("sendtext", "500");
		ligarReal();
		cicloCom("oi");
		var l = linhaDe(convA());
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("aguardando_humano_desde")).isNotNull();
		var p = pedidoUnico();
		assertThat(num(p.get("enviadas"))).isZero();
		assertThat(p.get("descartada_motivo")).isEqualTo("erro_envio");
		assertThat(papeis(numA, CLI)).containsExactly("user");
	}

	// port: test_spec06_ia_respondendo.py::test_caso_8_transferir_com_conversa_ja_humano
	@Test
	void ca12_31_transferir_com_a_conversa_ja_humano_nao_grava_nada_por_cima() {
		ligarReal();
		cliente("oi");
		vencer();
		long c = convA();
		empresa.responder("transferir", Map.of());
		var tarefas = penduradas();
		estado.mudarEstado(c, "humano", "painel");
		terminar(tarefas);
		assertThat(envios()).isEmpty();
		assertThat(pedidoUnico().get("descartada_motivo")).isEqualTo("estado_mudou");
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
	}

	// port: test_spec06_ia_respondendo.py::test_transferir_com_atendente_escrevendo_junto
	@Test
	void ca12_31_transferir_com_o_atendente_escrevendo_junto_descarta_com_humano_assumiu() {
		ligarReal();
		cliente("oi");
		vencer();
		empresa.responder("transferir", Map.of());
		var tarefas = penduradas();
		postar("atend-a", msg(CLI).deMim().texto("já estou aqui").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 2);
		terminar(tarefas);
		assertThat(envios()).isEmpty();
		assertThat(pedidoUnico().get("descartada_motivo")).isEqualTo("humano_assumiu");
		assertThat(linhaDe(convA()).get("aguardando_humano_desde")).isNull();
	}

	// port: test_spec06_ia_respondendo.py::test_caso_3_evolution_falhando_no_envio
	@ParameterizedTest
	@ValueSource(ints = {1, 2})
	void ca12_30_falha_de_envio_para_em_erro_envio_com_enviadas_parcial_e_nunca_tenta_de_novo(int falharEm) {
		empresa.responder("responder", Map.of("mensagens", List.of("um", "dois", "três")));
		var n = new AtomicInteger();
		evo.antesDeResponderSendText((pedido, id) -> {
			if (n.incrementAndGet() >= falharEm) {
				evo.falhar("sendtext", "500");
			}
		});
		ligarReal();
		cicloCom("oi");
		assertThat(envios()).hasSize(falharEm);
		var p = pedidoUnico();
		assertThat(num(p.get("enviadas"))).isEqualTo(falharEm - 1);
		assertThat(p.get("descartada_motivo")).isEqualTo("erro_envio");
		assertThat(mensagensDaConversa().stream().filter(m -> "assistant".equals(m.get("papel"))).map(m -> m.get("conteudo")).toList())
				.isEqualTo(List.of("um", "dois").subList(0, falharEm - 1));
		vencer(600);
		assertThat(pedidosNovos()).isZero();
		assertThat(envios()).hasSize(falharEm);
	}

	// port: test_spec06_ia_respondendo.py::test_envio_que_levanta_excecao_vira_erro_envio
	@Test
	void ca12_30_conexao_recusada_no_envio_vira_erro_envio() {
		evo.falhar("sendtext", "recusada");
		ligarReal();
		cicloCom("oi");
		assertThat(pedidoUnico().get("descartada_motivo")).isEqualTo("erro_envio");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_15_falha_do_endpoint_nao_envia
	@ParameterizedTest
	@ValueSource(ints = {0, 1, 2, 3})
	void ca12_30_falha_do_provedor_nao_envia_nem_digita(int caso) {
		empresa.handler = switch (caso) {
			case 0 -> EmpresaDeTeste.erro("http_5xx", 500);
			case 1 -> EmpresaDeTeste.erro("http_4xx", 401);
			case 2 -> EmpresaDeTeste.erro("timeout", null);
			default -> p -> Saida.corpo("nao e json");
		};
		ligarReal();
		cicloCom("oi");
		assertThat(envios()).isEmpty();
		assertThat(presencas()).isEmpty();
		var p = pedidoUnico();
		assertThat(p.get("erro")).isNotNull();
		assertThat(p.get("acao")).isNull();
		assertThat(num(p.get("enviadas"))).isZero();
		assertThat(estadoDaConversa()).isEqualTo("ia");
		vencer(600);
		assertThat(pedidosNovos()).isZero();
	}

	// port: test_spec06_ia_respondendo.py::test_envio_terminado_limpa_a_marca, test_ca06_14 (marca enviando antes do primeiro POST)
	@Test
	void ca12_30_a_marca_enviando_vale_antes_do_primeiro_post_e_some_no_fim() {
		ligarReal();
		cliente("oi");
		vencer();
		var vista = new AtomicReference<Object>();
		evo.antesDeResponderSendText((pedido, id) -> vista.set(pedidos().getFirst().get("descartada_motivo")));
		rodarAgendador();
		assertThat(vista.get()).isEqualTo("enviando");
		var p = pedidoUnico();
		assertThat(p.get("descartada_motivo")).isNull();
		assertThat(num(p.get("enviadas"))).isEqualTo(1);
	}

	// port: test_spec06_ia_respondendo.py::test_numero_parado_antes_do_envio_descarta
	@ParameterizedTest
	@ValueSource(strings = {"ativo=0", "status=desconectado"})
	void ca12_30_numero_parado_antes_do_envio_descarta_com_numero_inativo(String campo) {
		ligarReal();
		cliente("oi");
		vencer();
		var tarefas = penduradas();
		String[] kv = campo.split("=");
		jdbc.sql("UPDATE numero SET " + kv[0] + " = ? WHERE id = ?").params("ativo".equals(kv[0]) ? (Object) 0 : kv[1], numA).update();
		terminar(tarefas);
		assertThat(envios()).isEmpty();
		assertThat(pedidoUnico().get("descartada_motivo")).isEqualTo("numero_inativo");
	}

	// port: test_spec06_ia_respondendo.py::test_transferir_com_bloqueio_durante_o_envio
	@Test
	void ca12_34_bloqueio_durante_o_envio_da_transferencia_nao_grava_humano_por_cima() {
		empresa.responder("transferir", Map.of());
		ligarReal();
		cliente("oi");
		vencer();
		long c = convA();
		var bloqueio = new java.util.concurrent.atomic.AtomicReference<Thread>();
		evo.antesDeResponderSendText((pedido, id) -> bloqueio.set(Thread.ofVirtual().start(Propaga.run(() -> bloqueios.bloquear(numA, CLI, "colega")))));
		rodarAgendador();
		aquietarAtendimento();
		// O bloqueio corre num fio à parte, que pega o lock da conversa depois do envio: espera-o terminar antes de olhar o estado.
		assertThat(bloqueio.get()).isNotNull();
		try {
			bloqueio.get().join(15_000);
		}
		catch (InterruptedException interrompida) {
			Thread.currentThread().interrupt();
		}
		aquietarAtendimento();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("silenciada");
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(pedidoUnico().get("descartada_motivo")).isEqualTo("estado_mudou");
	}

	// port: test_spec06_ia_respondendo.py::test_limite_por_hora_reconferido_no_envio, test_limite_por_hora_nao_segura_a_transferencia
	@ParameterizedTest
	@ValueSource(strings = {"responder", "transferir"})
	void ca12_33_duas_conversas_juntas_o_limite_por_hora_e_reconferido_no_envio(String segunda) {
		ligarReal("max_respostas_hora", 2);
		cliente("oi");
		clienteEm("atend-a", numA, CLI2, "oi");
		vencer();
		empresa.handler = pedido -> {
			boolean ehSegunda = !CLI_TEL.equals(mapa(pedido.get("cliente")).get("telefone"));
			return ehSegunda && "transferir".equals(segunda) ? EmpresaDeTeste.resposta("transferir", Map.of()).apply(pedido)
					: EmpresaDeTeste.resposta("responder", Map.of("mensagens", List.of("uma", "duas"))).apply(pedido);
		};
		empresa.pendurar();
		var tarefas = agendador.ciclo();
		assertThat(empresa.aguardarEntradas(2)).isTrue();
		terminar(tarefas);
		if ("responder".equals(segunda)) {
			assertThat(envios()).hasSize(2);
			var descartado = pedidos().stream().filter(p -> "limite_hora".equals(p.get("descartada_motivo"))).toList();
			assertThat(descartado).hasSize(1);
			assertThat(num(descartado.getFirst().get("enviadas"))).isZero();
			long c = num(descartado.getFirst().get("conversa_id"));
			assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
			assertThat(eventos(c).getLast().get("dados_json")).isEqualTo("{\"motivo\": \"limite_hora\"}");
		}
		else {
			long c2 = conversaId(numA, CLI2);
			assertThat(enviadasAo(CLI2)).containsExactly(PADRAO);
			assertThat(linhaDe(c2).get("aguardando_humano_desde")).isNotNull();
		}
	}

	// port: test_spec06_ia_respondendo.py::test_isolamento_entre_numeros_no_envio
	@Test
	void ca12_30_o_mesmo_cliente_em_dois_numeros_recebe_pela_instancia_de_cada_um() {
		ligarReal();
		ligar(numB, "ia_primeiro");
		clienteEm("atend-a", numA, CLI, "oi A");
		clienteEm("atend-b", numB, CLI, "oi B");
		vencer();
		rodarAgendador();
		assertThat(envios().stream().map(Enviado::instancia).sorted().toList()).containsExactly("atend-a", "atend-b");
		assertThat(papeis(numA, CLI)).containsExactly("user", "assistant");
		assertThat(papeis(numB, CLI)).containsExactly("user", "assistant");
		assertThat(empresa.pedidos().stream().map(c -> mapa(c.get("cliente")).get("telefone")).distinct().toList()).containsExactly(CLI_TEL);
	}

	// port: test_spec06_ia_respondendo.py::test_passar_para_humano_zera_o_agendado_nos_modos_reais, test_passar_para_humano_no_sombra_mantem_o_agendado
	@ParameterizedTest
	@ValueSource(strings = {"atendente", "painel", "limite", "transferir"})
	void ca12_28_passar_para_humano_zera_o_agendado_nos_modos_reais(String como) {
		ligar("humano_primeiro", "carencia_s", 120);
		clienteDizComo("oi", "Maria");
		esperarMensagens(numA, CLI, 1);
		long c = convA();
		assertThat(linhaDe(c).get("responder_em")).isNotNull();
		switch (como) {
			case "atendente" -> atendente("oi");
			case "painel" -> estado.mudarEstado(c, "humano", "painel");
			case "limite" -> estado.pararPorLimite(c);
			default -> assertThat(estado.transferir(c, "motivo", "ia")).isTrue();
		}
		assertThat(linhaDe(c).get("responder_em")).isNull();
	}

	@Test
	void ca12_28_passar_para_humano_no_sombra_mantem_o_agendado() {
		ligarSombra();
		cliente("oi");
		atendente("oi");
		assertThat(linhaDe(convA()).get("responder_em")).isNotNull();
	}
}
