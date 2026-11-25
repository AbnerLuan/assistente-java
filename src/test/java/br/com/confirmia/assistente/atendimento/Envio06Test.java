package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.atendimento.EmpresaDeTeste.Saida;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA12.34 (corridas durante o envio e o pedido), CA12.30 (o que sai ao cliente), CA12.28 (limite por hora, horário, silenciada) e
 * CA12.35 (reinício duas vezes): os portes de test_qa_spec06_envio.py. As ações do painel (estado, bloqueio, config, número) chamam os
 * componentes que as rotas da spec 14 chamarão.
 */
@Timeout(240)
class Envio06Test extends BaseDosPortesFinais {

	private static final String BORDA = "{\"sex\":[[\"08:00\",\"15:00\"]]}";

	// --- mudança de estado/modo DURANTE o envio da 1ª de 2 mensagens (CA06.10 / passo 7) ---

	// port: test_qa_spec06_envio.py::test_qa_ca06_10_silenciar_pelo_comando_durante_envio_da_primeira
	@Test
	void ca12_34_silenciar_pelo_comando_durante_o_envio_da_primeira_a_segunda_nao_vai() {
		long c = prepararDuas();
		aposEnvio(1, id -> {
			emFio(() -> webhookDoDono("#silenciar 5542999990001"));
			// O postar volta antes de o comando correr (ele não pega o lock da conversa do cliente, que o envio segura): o
			// gancho só devolve quando o comando já valeu, senão a segunda sairia antes de o estado mudar.
			esperarAte(() -> "silenciada".equals(linhaDe(c).get("estado")), 15);
		});
		rodarAgendador();
		esperarFios();
		esperarAte(() -> "silenciada".equals(linhaDe(c).get("estado")), 15); // o postar volta antes de o comando correr
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(enviadasAo(CLI)).as("mensagem enviada a conversa já silenciada").containsExactly(DUAS.get(0));
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_10_silenciar_pelo_painel_durante_envio_da_primeira
	@Test
	void ca12_34_silenciar_pelo_painel_durante_o_envio_da_primeira_a_segunda_nao_vai() {
		long c = prepararDuas();
		aposEnvio(1, id -> estado.mudarEstado(c, "silenciada", "painel"));
		rodarAgendador();
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(enviadasAo(CLI)).as("mensagem enviada a conversa já silenciada").containsExactly(DUAS.get(0));
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_10_bloqueio_no_painel_durante_envio_da_primeira
	@Test
	void ca12_34_bloqueio_no_painel_durante_o_envio_da_primeira_a_segunda_nao_vai() {
		long c = prepararDuas();
		aposEnvio(1, id -> bloqueios.bloquear(numA, CLI, "colega"));
		rodarAgendador();
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(enviadasAo(CLI)).as("mensagem enviada a contato bloqueado").containsExactly(DUAS.get(0));
	}

	// port: test_qa_spec06_envio.py::test_qa_modo_desligado_durante_envio_da_primeira
	@Test
	void ca12_34_modo_desligado_durante_o_envio_da_primeira_a_segunda_nao_vai() {
		prepararDuas();
		aposEnvio(1, id -> config(numA, "modo", "desligado"));
		rodarAgendador();
		assertThat(enviadasAo(CLI)).as("a IA continuou enviando com o número desligado").containsExactly(DUAS.get(0));
	}

	// port: test_qa_spec06_envio.py::test_qa_atendente_durante_envio_espera_o_lock_e_nao_vira_eco
	@Test
	void ca12_34_atendente_durante_o_envio_espera_o_lock_e_o_eco_da_ia_nunca_vira_atendente() {
		long c = prepararDuas();
		aposEnvio(1, id -> {
			fios.add(Thread.ofVirtual().start(Propaga.run(() -> postar("atend-a", msg(CLI, id).deMim().texto(DUAS.get(0)).push("Atendente Zé")))));
			fios.add(Thread.ofVirtual().start(Propaga.run(() -> postar("atend-a", msg(CLI).deMim().texto("deixa que eu falo").push("Atendente Zé")))));
			dormir(150);
		});
		rodarAgendador();
		esperarFios();
		aquietarAtendimento();
		var ms = mensagensDaConversa();
		assertThat(ms.stream().filter(m -> "atendente".equals(m.get("papel"))).map(m -> m.get("conteudo")).toList())
				.containsExactly("deixa que eu falo");
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		vencer(600);
		pedidosNovos();
		assertThat(enviadasAo(CLI).size()).isLessThanOrEqualTo(2);
	}

	// port: test_qa_spec06_envio.py::test_qa_cliente_durante_envio_gera_um_unico_pedido_novo
	@Test
	void ca12_34_cliente_durante_o_envio_gera_um_unico_pedido_novo() {
		prepararDuas();
		aposEnvio(1, id -> fios.add(Thread.ofVirtual().start(Propaga.run(() -> postar("atend-a", msg(CLI).texto("e o prazo?"))))));
		rodarAgendador();
		esperarFios();
		// O postar volta antes de o webhook gravar a mensagem (que espera o lock do envio): espera as 4 (user, 2 da IA, user).
		esperarMensagens(numA, CLI, 4);
		aquietarAtendimento();
		evo.antesDeResponderSendText(null);
		assertThat(enviadasAo(CLI)).containsExactlyElementsOf(DUAS);
		responderCom("prazo: 3 dias");
		vencer();
		rodarAgendador();
		vencer(600);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).containsExactly(DUAS.get(0), DUAS.get(1), "prazo: 3 dias");
		assertThat(papeis(numA, CLI)).containsExactly("user", "assistant", "assistant", "user", "assistant");
	}

	// --- corridas durante o pedido (a empresa pensando) ---

	// port: test_qa_spec06_envio.py::test_qa_silenciar_pelo_comando_durante_o_pedido
	@Test
	void ca12_34_silenciar_pelo_comando_durante_o_pedido_descarta_com_estado_mudou() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		long c = convA();
		responderCom("oi!");
		var tarefas = penduradas();
		webhookDoDono("#silenciar 5542999990001");
		aquietarAtendimento();
		terminar(tarefas);
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(pedidosDe(c).getFirst().get("descartada_motivo")).isEqualTo("estado_mudou");
		assertThat(presencas().isEmpty() || enviadasAo(CLI).isEmpty()).isTrue();
	}

	// port: test_qa_spec06_envio.py::test_qa_atendente_e_ia_no_comando_ia_durante_o_pedido
	@Test
	void ca12_34_atendente_e_depois_o_comando_ia_durante_o_pedido_a_resposta_velha_nao_sai() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		long c = convA();
		responderCom("resposta velha");
		var tarefas = penduradas();
		postar("atend-a", msg(CLI).deMim().texto("oi Maria, já te ajudo").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 2);
		webhookDoDono("#ia 5542999990001");
		aquietarAtendimento();
		terminar(tarefas);
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(pedidosDe(c).getFirst().get("descartada_motivo")).isEqualTo("humano_assumiu");
		vencer(600);
		assertThat(pedidosNovos()).isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
	}

	// port: test_qa_spec06_envio.py::test_qa_bloqueio_pelo_painel_durante_o_pedido_transferir
	@Test
	void ca12_34_bloqueio_pelo_painel_durante_o_pedido_de_transferir_nada_sai_e_fica_silenciada() {
		ligar("ia_primeiro");
		cliente("quero cancelar");
		vencer();
		long c = convA();
		empresa.responder("transferir", Map.of("mensagem_cliente", "já te passo"));
		var tarefas = penduradas();
		bloqueios.bloquear(numA, CLI, null);
		terminar(tarefas);
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
	}

	// port: test_qa_spec06_envio.py::test_qa_dois_ciclos_simultaneos_um_pedido_so
	@Test
	void ca12_33_dois_ciclos_simultaneos_fazem_um_pedido_so() {
		responderCom(DUAS.toArray(new String[0]));
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		var duas = emParalelo(List.<java.util.concurrent.Callable<List<Thread>>>of(agendador::ciclo, agendador::ciclo));
		for (var lote : duas) {
			esperar(lote);
		}
		for (int i = 0; i < 3; i++) {
			vencer(30);
			rodarAgendador();
		}
		assertThat(empresa.quantos()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).containsExactlyElementsOf(DUAS);
	}

	// port: test_qa_spec06_envio.py::test_qa_rajada_do_mesmo_cliente_um_pedido_e_uma_resposta
	@Test
	void ca12_33_rajada_do_mesmo_cliente_um_pedido_e_uma_resposta() {
		ligar("ia_primeiro");
		var tarefas = new ArrayList<java.util.concurrent.Callable<Object>>();
		for (int i = 0; i < 6; i++) {
			int n = i;
			tarefas.add(() -> {
				postar("atend-a", msg(CLI).texto("msg " + n));
				return null;
			});
		}
		emParalelo(tarefas);
		esperarMensagens(numA, CLI, 6);
		vencer();
		rodarAgendador();
		vencer(60);
		rodarAgendador();
		assertThat(empresa.quantos()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(lista(empresa.pedidos().getFirst().get("mensagens")).stream().map(m -> m.get("texto")).collect(java.util.stream.Collectors.toSet()))
				.containsExactlyInAnyOrder("msg 0", "msg 1", "msg 2", "msg 3", "msg 4", "msg 5");
	}

	// port: test_qa_spec06_envio.py::test_qa_varios_clientes_simultaneos_cada_um_recebe_a_sua
	@Test
	void ca12_33_varios_clientes_simultaneos_cada_um_recebe_a_resposta_dele() {
		var jids = new ArrayList<String>();
		for (int i = 10; i < 16; i++) {
			jids.add("55429999900" + i + SUFIXO);
		}
		empresa.handler = pedido -> Saida.corpo(json(Map.of("pedido_id", pedido.get("pedido_id"), "acao", "responder", "mensagens",
				List.of("para " + mapa(pedido.get("cliente")).get("telefone")))));
		ligar("ia_primeiro", "max_respostas_hora", 500);
		var tarefas = new ArrayList<java.util.concurrent.Callable<Object>>();
		for (String j : jids) {
			tarefas.add(() -> {
				postar("atend-a", msg(j).texto("oi"));
				return null;
			});
		}
		emParalelo(tarefas);
		for (String j : jids) {
			esperarMensagens(numA, j, 1);
		}
		vencer();
		for (int i = 0; i < 4; i++) {
			rodarAgendador();
			vencer(5);
		}
		for (String j : jids) {
			assertThat(enviadasAo(j)).as(j).containsExactly("para " + j.split("@")[0]);
		}
		assertThat(envios().stream().filter(e -> jids.stream().anyMatch(j -> j.startsWith(e.number()))).count()).isEqualTo(jids.size());
	}

	// --- reinício no meio do envio (CA06.16; o cancelamento por stop() está em CancelamentoNoEnvioTest) ---

	// port: test_qa_spec06_envio.py::test_qa_ca06_16_queda_entre_gravar_a_mensagem_e_marcar_enviadas
	@Test
	void ca12_35_queda_entre_gravar_a_mensagem_e_marcar_enviadas_nada_e_reenviado() {
		ligar("ia_primeiro");
		cliente("oi");
		long c = convA();
		long ultima = ultimaMensagem(c);
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, iniciado_em, concluido_em, acao, "
				+ "mensagens_json) VALUES ('caiu', ?, 'real', ?, ?, ?, 'responder', ?)").params(c, ultima, agora(), agora(), json(DUAS)).update();
		jdbc.sql("INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em, wa_msg_id) VALUES (?, ?, 'assistant', ?, ?, 'BOT-ANTES')")
				.params(c, CLI, DUAS.get(0), agora()).update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		reiniciar();
		vencer(600);
		rodarAgendador();
		assertThat(envios()).isEmpty();
		assertThat(responderEm(c)).isNull();
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_16_reinicio_duas_vezes_seguidas_nao_duplica
	@Test
	void ca12_35_reinicio_duas_vezes_seguidas_nao_duplica_a_resposta_perdida() {
		ligar("ia_primeiro");
		cliente("oi");
		long c = convA();
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, iniciado_em, concluido_em, acao, "
				+ "mensagens_json) VALUES ('caiu', ?, 'real', ?, ?, ?, 'responder', ?)")
				.params(c, ultimaMensagem(c), agora(), agora(), "[\"perdida\"]").update();
		reiniciar();
		reiniciar();
		rodarAgendador();
		rodarAgendador();
		vencer(60);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1).doesNotContain("perdida");
	}

	// --- a Evolution (a falsa, pelo canal real): 500 / timeout / conexão na 1ª e na 2ª ---

	// port: test_qa_spec06_envio.py::test_qa_evolution_real_falha_na_primeira_ou_segunda
	@ParameterizedTest
	@CsvSource({"1,500", "1,timeout", "1,recusada", "2,500", "2,timeout", "2,recusada"})
	void ca12_34_a_evolution_falha_na_primeira_ou_na_segunda_nada_depois_da_falha_e_sem_nova_tentativa(int falhaEm, String tipo) {
		responderCom("um", "dois", "três");
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		var n = new java.util.concurrent.atomic.AtomicInteger();
		evo.antesDeResponderSendText((pedido, id) -> {
			if (CLI.equals(pedido.json().path("number").asString())) {
				if (n.incrementAndGet() == falhaEm) {
					evo.falhar("sendtext", tipo);
				}
				else {
					evo.curar("sendtext");
				}
			}
		});
		rodarAgendador();
		assertThat(enviadasAo(CLI)).isEqualTo(List.of("um", "dois", "três").subList(0, falhaEm));
		var p = pedidoUnico();
		assertThat(num(p.get("enviadas"))).isEqualTo(falhaEm - 1);
		assertThat(p.get("descartada_motivo")).isEqualTo("erro_envio");
		var assist = mensagensDaConversa().stream().filter(m -> "assistant".equals(m.get("papel"))).toList();
		assertThat(assist.stream().map(m -> m.get("conteudo")).toList()).isEqualTo(List.of("um", "dois").subList(0, falhaEm - 1));
		assertThat(assist).allMatch(m -> m.get("wa_msg_id") != null);
		vencer(900);
		rodarAgendador();
		reiniciar();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(falhaEm);
		assertThat(pedidos()).hasSize(1);
	}

	// port: test_qa_spec06_envio.py::test_qa_evolution_real_eco_reconhecido
	@Test
	void ca12_34_o_eco_dos_tres_envios_pelo_id_da_evolution_nunca_vira_atendente() {
		responderCom("um", "dois", "três");
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		rodarAgendador();
		var ids = mensagensDaConversa().stream().filter(m -> "assistant".equals(m.get("papel"))).map(m -> (String) m.get("wa_msg_id")).toList();
		assertThat(ids).hasSize(3);
		var textos = List.of("um", "dois", "três");
		for (int i = 0; i < 3; i++) {
			postar("atend-a", msg(CLI, ids.get(i)).deMim().texto(textos.get(i)).push("Atendente Zé"));
		}
		aquietarAtendimento();
		assertThat(papeis(numA, CLI)).containsExactly("user", "assistant", "assistant", "assistant");
		assertThat(estadoDaConversa()).isEqualTo("ia");
	}

	// --- o erro do provedor, as ações e o motivo nunca enviado (CA06.13/14/15) ---

	// port: test_qa_spec06_envio.py::test_qa_ca06_15_endpoint_estoura_o_prazo_total (o erro timeout que o provedor devolve)
	@Test
	void ca12_30_o_provedor_estoura_o_prazo_nada_sai_o_erro_e_timeout_e_nao_ha_pedido_novo() {
		empresa.handler = EmpresaDeTeste.erro("timeout", null);
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		rodarAgendador();
		assertThat(envios()).isEmpty();
		assertThat(presencas()).isEmpty();
		var p = pedidoUnico();
		assertThat(p.get("erro")).isEqualTo("timeout");
		assertThat(num(p.get("enviadas"))).isZero();
		assertThat(estadoDaConversa()).isEqualTo("ia");
		vencer(600);
		assertThat(pedidosNovos()).isZero();
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_14_motivo_nunca_vai_ao_cliente
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {"nao_responder|1", "responder|2", "transferir|3", "transferir|4", "transferir|5"})
	void ca12_30_o_motivo_nunca_vai_ao_cliente(String acao, int variante) {
		String motivo = "MOTIVO-INTERNO-XYZ cliente irritado";
		var extra = new java.util.LinkedHashMap<String, Object>();
		extra.put("motivo", motivo);
		switch (variante) {
			case 1 -> {
				extra.put("mensagens", List.of("isto não pode sair"));
				extra.put("mensagem_cliente", "nem isto");
			}
			case 2 -> {
				extra.put("mensagens", List.of("só isto sai"));
				extra.put("mensagem_cliente", "nem isto");
			}
			case 3 -> {
				extra.put("mensagens", List.of("isto não pode sair"));
				extra.put("mensagem_cliente", "   ");
			}
			case 4 -> extra.put("mensagem_cliente", null);
			default -> extra.put("mensagem_cliente", List.of("lista"));
		}
		empresa.responder(acao, extra);
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		rodarAgendador();
		var enviados = enviadasAo(CLI);
		assertThat(enviados).noneMatch(t -> t.contains("MOTIVO-INTERNO")).doesNotContain("isto não pode sair", "nem isto");
		if ("nao_responder".equals(acao)) {
			assertThat(enviados).isEmpty();
		}
		else if ("responder".equals(acao)) {
			assertThat(enviados).containsExactly("só isto sai");
		}
		else {
			assertThat(enviados).containsExactly(PADRAO);
		}
		assertThat(mensagensDaConversa()).noneMatch(m -> ((String) m.get("conteudo")).contains("MOTIVO-INTERNO"));
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_13_nao_responder_repetido_nunca_envia
	@Test
	void ca12_30_nao_responder_repetido_nunca_envia_e_o_motivo_fica_em_cada_pedido() {
		empresa.responder("nao_responder", Map.of("motivo", "fora do escopo"));
		ligar("ia_primeiro");
		for (int i = 0; i < 4; i++) {
			cliente("oi " + i);
			vencer();
			rodarAgendador();
		}
		assertThat(envios()).isEmpty();
		assertThat(presencas()).isEmpty();
		assertThat(estadoDaConversa()).isEqualTo("ia");
		assertThat(pedidos().stream().map(p -> p.get("motivo")).toList()).containsExactly("fora do escopo", "fora do escopo", "fora do escopo",
				"fora do escopo");
	}

	// port: test_qa_spec06_envio.py::test_qa_transferir_depois_o_cliente_insiste_nada_sai
	@Test
	void ca12_31_depois_de_transferir_o_cliente_insiste_e_nada_sai() {
		empresa.responder("transferir", Map.of("motivo", "cancelamento"));
		ligar("ia_primeiro", "retorno_ia_min", 1);
		cliente("quero cancelar");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
		for (int i = 0; i < 3; i++) {
			relogio.avancar(Duration.ofHours(2));
			cliente("alguém???");
			vencer(600);
			rodarAgendador();
		}
		assertThat(enviadasAo(CLI)).hasSize(1);
		assertThat(empresa.quantos()).isEqualTo(1);
	}

	// --- número desativado / desconectado com pedido pendente ---

	// port: test_qa_spec06_envio.py::test_qa_numero_desativado_com_responder_em_pendente_nao_envia
	@Test
	void ca12_34_numero_desativado_com_responder_em_pendente_nao_envia() {
		ligar("ia_primeiro");
		cliente("oi");
		jdbc.sql("UPDATE numero SET ativo = FALSE WHERE id = ?").param(numA).update();
		vencer();
		rodarAgendador();
		assertThat(envios()).as("número desativado respondeu ao cliente").isEmpty();
	}

	// port: test_qa_spec06_envio.py::test_qa_numero_desativado_durante_o_pedido_nao_envia
	@Test
	void ca12_34_numero_desativado_durante_o_pedido_nao_envia() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		var tarefas = penduradas();
		jdbc.sql("UPDATE numero SET ativo = FALSE WHERE id = ?").param(numA).update();
		terminar(tarefas);
		assertThat(envios()).as("número desativado durante o pedido respondeu ao cliente").isEmpty();
	}

	// port: test_qa_spec06_envio.py::test_qa_numero_desconectado_evolution_recusa_sem_quebrar
	@Test
	void ca12_34_numero_desconectado_e_a_evolution_recusa_sem_quebrar_no_maximo_uma_tentativa() {
		jdbc.sql("UPDATE numero SET status = 'desconectado' WHERE id = ?").param(numA).update();
		evo.falhar("sendtext", "400");
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		rodarAgendador();
		vencer(900);
		rodarAgendador();
		assertThat(evo.chamadas("sendtext").size()).isLessThanOrEqualTo(1);
		assertThat(pedidos()).allMatch(p -> p.get("descartada_motivo") == null || "erro_envio".equals(p.get("descartada_motivo")));
	}

	// --- limite por hora (CA06.8) ---

	// port: test_qa_spec06_envio.py::test_qa_ca06_8_resposta_de_tres_conta_tres
	@Test
	void ca12_28_resposta_de_tres_mensagens_conta_tres_e_a_proxima_conversa_vai_ao_atendente() {
		responderCom("a", "b", "c");
		ligar("ia_primeiro", "max_respostas_hora", 3);
		cliente("um");
		vencer();
		rodarAgendador();
		assertThat(envios()).hasSize(3);
		clienteEm("atend-a", numA, CLI2, "dois");
		vencer();
		rodarAgendador();
		assertThat(envios()).hasSize(3);
		long c2 = conversaId(numA, CLI2);
		assertThat(linhaDe(c2).get("estado")).isEqualTo("humano");
		assertThat(eventos(c2).getLast().get("dados_json")).isEqualTo("{\"motivo\": \"limite_hora\"}");
		assertThat(pedidosDe(c2)).isEmpty();
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_8_pedidos_paralelos_passam_no_maximo_n_menos_1
	@Test
	void ca12_28_pedidos_paralelos_com_limite_1_passam_no_maximo_o_limite_mais_as_outras_tres() {
		var jids = new ArrayList<String>();
		for (int i = 0; i < 4; i++) {
			jids.add("55429999901" + String.format("%02d", i) + SUFIXO);
		}
		ligar("ia_primeiro", "max_respostas_hora", 1);
		for (String j : jids) {
			clienteEm("atend-a", numA, j, "oi");
		}
		vencer();
		rodarAgendador();
		int n = envios().size();
		assertThat(n).isBetween(1, 1 + (jids.size() - 1));
		clienteEm("atend-a", numA, "5542999990199" + SUFIXO, "mais");
		vencer();
		rodarAgendador();
		assertThat(envios()).hasSize(n);
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_8_respostas_aos_comandos_nao_contam
	@Test
	void ca12_28_as_respostas_aos_comandos_nao_contam_no_limite_por_hora() {
		ligar("ia_primeiro", "max_respostas_hora", 1);
		for (int i = 0; i < 3; i++) {
			comando("#ajuda");
		}
		cliente("oi");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_8_limite_e_o_timeout_devolvem_depois
	@Test
	void ca12_28_o_limite_por_hora_vira_transferencia_e_so_o_atendente_destrava_o_timeout() {
		ligar("ia_primeiro", "max_respostas_hora", 1, "retorno_ia_min", 30);
		cliente("um");
		vencer();
		rodarAgendador();
		cliente("dois");
		vencer();
		rodarAgendador();
		assertThat(estadoDaConversa()).isEqualTo("humano");
		assertThat(enviadasAo(CLI)).hasSize(1);
		relogio.avancar(Duration.ofMinutes(61));
		cliente("três");
		assertThat(estadoDaConversa()).isEqualTo("humano");
		atendente("oi, já vejo");
		relogio.avancar(Duration.ofMinutes(31));
		cliente("quatro");
		assertThat(estadoDaConversa()).isEqualTo("ia");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(2);
	}

	// --- horário nas bordas (CA06.5): a sexta 14:30 e o horário até 15:00 (fim exclusivo) ---

	// port: test_qa_spec06_envio.py::test_qa_ca06_5_ultimo_segundo_dentro_nao_responde_nem_depois
	@Test
	void ca12_28_o_ultimo_segundo_dentro_do_horario_nao_agenda_e_nao_responde_nem_depois() {
		ligar("so_fora_do_horario", "horario_json", BORDA);
		relogio.avancar(Duration.ofSeconds(29 * 60 + 59));
		cliente("oi");
		assertThat(responderEm(convA())).isNull();
		relogio.avancar(Duration.ofMinutes(30));
		rodarAgendador();
		assertThat(envios()).isEmpty();
		assertThat(empresa.quantos()).isZero();
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_5_fim_exato_ja_e_fora
	@Test
	void ca12_28_o_fim_exato_do_horario_ja_e_fora_e_responde() {
		ligar("so_fora_do_horario", "horario_json", BORDA);
		relogio.avancar(Duration.ofMinutes(30));
		cliente("oi");
		vencer();
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_5_fora_agendado_e_entra_no_horario_antes_do_pedido
	@Test
	void ca12_28_agendado_fora_do_horario_e_entra_no_horario_antes_do_pedido_nao_pede() {
		ligar("so_fora_do_horario", "horario_json", "{\"sab\":[[\"08:00\",\"12:00\"]]}");
		relogio.avancar(Duration.ofSeconds(17 * 3600 + 29 * 60 + 55));
		cliente("oi");
		assertThat(responderEm(convA())).isNotNull();
		vencer(9);
		rodarAgendador();
		assertThat(envios()).isEmpty();
		assertThat(empresa.quantos()).isZero();
	}

	// --- silenciada / bloqueada em todos os modos (CA06.10) ---

	// port: test_qa_spec06_envio.py::test_qa_ca06_10_bloqueado_antes_da_primeira_mensagem
	@ParameterizedTest
	@ValueSource(strings = {"ia_primeiro", "humano_primeiro", "so_fora_do_horario", "sombra", "desligado"})
	void ca12_28_bloqueado_antes_da_primeira_mensagem_nada_sai_em_nenhum_modo(String modo) {
		ligar(modo);
		bloqueios.bloquear(numA, CLI, null);
		for (int i = 0; i < 3; i++) {
			cliente("oi " + i);
			relogio.avancar(Duration.ofMinutes(45));
			rodarAgendador();
		}
		assertThat(envios()).isEmpty();
		assertThat(presencas()).isEmpty();
		assertThat(empresa.quantos()).isZero();
		assertThat(estadoDaConversa()).isEqualTo("silenciada");
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_10_silenciada_com_responder_em_ja_agendado
	@ParameterizedTest
	@ValueSource(strings = {"ia_primeiro", "humano_primeiro", "so_fora_do_horario"})
	void ca12_28_silenciada_com_responder_em_ja_agendado_nada_sai(String modo) {
		ligar(modo);
		cliente("oi");
		assertThat(responderEm(convA())).isNotNull();
		webhookDoDono("#silenciar 5542999990001");
		aquietarAtendimento();
		relogio.avancar(Duration.ofMinutes(10));
		rodarAgendador();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(empresa.quantos()).isZero();
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_10_desbloqueio_nao_faz_a_ia_responder_sozinha
	@Test
	void ca12_28_o_desbloqueio_nao_faz_a_ia_responder_sozinha() {
		ligar("ia_primeiro", "retorno_ia_min", 1);
		bloqueios.bloquear(numA, CLI, null);
		cliente("oi");
		bloqueios.desbloquear(numA, CLI);
		relogio.avancar(Duration.ofHours(1));
		rodarAgendador();
		assertThat(enviadasAo(CLI)).isEmpty();
	}

	// --- timeout e humano_primeiro (CA06.2 / CA06.6) ---

	// port: test_qa_spec06_envio.py::test_qa_ca06_6_timeout_vale_tambem_no_desligado
	@Test
	void ca12_28_o_timeout_do_atendente_vale_tambem_no_modo_desligado() {
		ligar("desligado", "retorno_ia_min", 30);
		cliente("oi");
		atendente("oi");
		relogio.avancar(Duration.ofMinutes(31));
		cliente("?");
		assertThat(estadoDaConversa()).isEqualTo("ia");
		rodarAgendador();
		assertThat(envios()).isEmpty();
		assertThat(empresa.quantos()).isZero();
	}

	// port: test_qa_spec06_envio.py::test_qa_exemplo_humano_primeiro_completo
	@Test
	void ca12_28_exemplo_do_humano_primeiro_completo() {
		ligar("humano_primeiro", "carencia_s", 120, "retorno_ia_min", 30);
		cliente("Quero trocar um produto");
		vencer(60);
		atendente("Oi Maria, claro! Qual produto?");
		vencer(61);
		rodarAgendador();
		relogio.avancar(Duration.ofMinutes(40));
		cliente("Ainda está aí?");
		assertThat(estadoDaConversa()).isEqualTo("ia");
		vencer(119);
		assertThat(pedidosNovos()).isZero();
		vencer(1);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
		cliente("e o prazo?");
		vencer(30);
		atendente("3 dias");
		vencer(600);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_qa_spec06_envio.py::test_qa_ca06_2_atendente_no_ultimo_segundo_da_carencia
	@Test
	void ca12_28_atendente_no_ultimo_segundo_da_carencia_a_ia_nao_pede_nem_envia() {
		ligar("humano_primeiro", "carencia_s", 120);
		cliente("oi");
		vencer(120);
		atendente("oi!");
		rodarAgendador();
		assertThat(empresa.quantos()).isZero();
		assertThat(envios()).isEmpty();
	}
}
