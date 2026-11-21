package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA12.28 a CA12.35: a revisão final das specs 05 a 07 (itens A a F): o eco "em dúvida", a marca da automática, a transferência
 * recuperada, a reserva do limite por hora, a automática sem_telefone e a conferência antes do "digitando". Portes de
 * test_qa_revisao_final.py e test_revisao_final_05_07.py (só os casos da 12b; o cliente do canal e a leitura da config são da 12a e da 14).
 */
@Timeout(240)
class RevisaoFinalTest extends BaseDosPortesFinais {

	private static final String SEM_TEL = "123456789012345678901@s.whatsapp.net";
	private static final String RESPOSTA_PADRAO = "Olá! Já vejo isso para você.";

	/** O eco (fromMe) do atendente no chat e a espera de o webhook assentar. */
	private void eco(String texto, String jid, String instancia) {
		postar(instancia, msg(jid).deMim().texto(texto).push("Atendente Zé"));
		aquietarAtendimento();
	}

	private void eco(String texto) {
		eco(texto, CLI, "atend-a");
	}

	// --- A. eco de envio em dúvida ---

	// port: test_qa_revisao_final.py::test_qa_rf_a_texto_diferente_logo_apos_envio_em_duvida_vira_atendente
	@Test
	void ca12_7_texto_diferente_logo_apos_envio_em_duvida_vira_atendente_e_o_eco_de_verdade_continua_ignorado() {
		cliente("oi");
		long c = convA();
		evo.falhar("sendtext", "sem_key_id");
		enviar(canal(numA), numA, CLI, "Já vejo isso", c);
		evo.curar("sendtext");
		assertThat(emDuvida.quantos()).isEqualTo(1);
		eco("deixa comigo, Maria");
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		eco("Já vejo isso");
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
		assertThat(emDuvida.quantos()).isZero();
	}

	// port: test_qa_revisao_final.py::test_qa_rf_a_mesmo_texto_em_outra_conversa_e_outro_numero_nao_e_engolido
	@Test
	void ca12_7_mesmo_texto_em_outra_conversa_e_em_outro_numero_nao_e_engolido() {
		cliente("oi");
		clienteEm("atend-a", numA, CLI2, "oi");
		clienteEm("atend-b", numB, CLI, "oi");
		emDuvida.registrar(numA, CLI, "ok");
		eco("ok", CLI2, "atend-a");
		eco("ok", CLI, "atend-b");
		assertThat(papeis(numA, CLI2)).containsExactly("user", "atendente");
		assertThat(papeis(numB, CLI)).containsExactly("user", "atendente");
		assertThat(emDuvida.quantos()).isEqualTo(1);
		eco("ok");
		assertThat(papeis(numA, CLI)).containsExactly("user");
	}

	// port: test_qa_revisao_final.py::test_qa_rf_a_eco_em_duvida_como_extended_e_por_lid
	@Test
	void ca12_7_o_eco_em_duvida_chega_como_extended_ou_por_lid_com_remotejidalt() {
		cliente("oi");
		emDuvida.registrar(numA, CLI, "texto A");
		emDuvida.registrar(numA, CLI, "texto B");
		postar("atend-a", msg(CLI).deMim().estendida("texto A").push("Atendente Zé"));
		postar("atend-a", msg("98765432109876@lid").deMim().remoteJidAlt(CLI).texto("texto B").push("Zé"));
		aquietarAtendimento();
		assertThat(papeis(numA, CLI)).containsExactly("user");
		assertThat(emDuvida.quantos()).isZero();
	}

	// port: test_qa_revisao_final.py::test_qa_rf_a_midia_do_atendente_com_legenda_igual_nao_e_eco
	@Test
	void ca12_7_midia_do_atendente_com_legenda_igual_ao_texto_em_duvida_nao_e_eco() {
		cliente("oi");
		evo.midia(new byte[] { 1, 2, 3 });
		emDuvida.registrar(numA, CLI, "foto do pedido");
		postar("atend-a", msg(CLI).deMim().imagem("foto do pedido", "image/jpeg").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 2);
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
		assertThat(emDuvida.quantos()).isEqualTo(1);
	}

	// port: test_qa_revisao_final.py::test_qa_rf_a_resposta_da_ia_em_duvida_eco_nao_passa_para_humano_ponta_a_ponta
	@ParameterizedTest
	@ValueSource(strings = { "500", "sem_key_id" })
	void ca12_7_resposta_da_ia_em_duvida_o_eco_nao_passa_para_humano_ponta_a_ponta(String falha) {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		responderCom("Olá! Já vejo isso.");
		evo.falhar("sendtext", falha);
		rodarAgendador();
		evo.curar("sendtext");
		assertThat(emDuvida.quantos()).isEqualTo(1);
		eco("Olá! Já vejo isso.");
		long c = convA();
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		assertThat(papeis(numA, CLI)).doesNotContain("atendente");
		eco("Maria, sou eu");
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
	}

	// port: test_revisao_final_05_07.py::test_a_eco_de_envio_em_duvida_nao_vira_atendente
	@Test
	void ca12_7_eco_da_mensagem_de_transferencia_em_duvida_nao_zera_a_transferencia_e_os_realertas_continuam() {
		comGrupo(10);
		long c = transferirPelaEmpresa();
		emDuvida.registrar(numA, CLI, PADRAO);
		postar("atend-a", msg(CLI, "EVO-ECO-DUVIDA").deMim().texto(PADRAO).push("Atendente Zé"));
		aquietarAtendimento();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("aguardando_humano_desde")).isNotNull();
		assertThat(papeis(numA, CLI)).containsExactly("user", "assistant");
		assertThat(emDuvida.quantos()).isZero();
		relogio.avancar(Duration.ofMinutes(10));
		assertThat(realertas.realertar()).isEqualTo(1);
	}

	// port: test_revisao_final_05_07.py::test_a_eco_em_duvida_de_resposta_nao_passa_para_humano
	@Test
	void ca12_7_eco_em_duvida_de_resposta_nao_passa_para_humano() {
		ligar("ia_primeiro");
		cliente("oi");
		emDuvida.registrar(numA, CLI, RESPOSTA_PADRAO);
		eco(RESPOSTA_PADRAO);
		assertThat(estadoDaConversa()).isEqualTo("ia");
		assertThat(papeis(numA, CLI)).containsExactly("user");
	}

	// port: test_revisao_final_05_07.py::test_a_texto_diferente_do_atendente_continua_sendo_atendente
	@Test
	void ca12_7_texto_diferente_do_atendente_continua_sendo_atendente_e_o_registro_fica_para_o_eco_de_verdade() {
		ligar("ia_primeiro");
		cliente("oi");
		emDuvida.registrar(numA, CLI, RESPOSTA_PADRAO);
		atendente("Oi, sou a Ana");
		assertThat(estadoDaConversa()).isEqualTo("humano");
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
		assertThat(emDuvida.quantos()).isEqualTo(1);
	}

	// port: test_revisao_final_05_07.py::test_a_cada_envio_reconhece_um_eco_so
	@Test
	void ca12_7_cada_envio_em_duvida_reconhece_um_eco_so_o_mesmo_texto_depois_e_do_atendente() {
		ligar("ia_primeiro");
		cliente("oi");
		emDuvida.registrar(numA, CLI, "ok");
		eco("ok");
		atendente("ok");
		assertThat(papeis(numA, CLI)).containsExactly("user", "atendente");
	}

	// --- B. marca oculta e desmarcada ---

	// port: test_qa_revisao_final.py::test_qa_rf_b_excecao_no_transferir_da_automatica_volta_o_motivo_anterior, test_revisao_final_05_07.py::test_b_excecao_no_envio_da_automatica_tira_a_marca
	@Test
	void ca12_32_excecao_ao_transferir_a_automatica_depois_do_envio_tira_a_marca_e_volta_o_motivo_anterior() {
		long c = transferirPelaEmpresa();
		estado.mudarEstado(c, "ia", "painel");
		vencer(1);
		falhar();
		// o "banco travou": a transferência para humano falha (um gatilho no SQLite temporário do teste)
		for (String texto : List.of("1", "2")) {
			cliente(texto);
			vencer();
			if ("2".equals(texto)) {
				jdbc.sql("CREATE TRIGGER falha_transferir BEFORE UPDATE OF estado ON atendimento_conversa WHEN NEW.estado = 'humano' "
						+ "BEGIN SELECT RAISE(ABORT, 'banco travou'); END").update();
			}
			try {
				rodarAgendador();
			}
			finally {
				jdbc.sql("DROP TRIGGER IF EXISTS falha_transferir").update();
			}
		}
		var l = linhaDe(c);
		assertThat(l.get("motivo_transferencia")).isEqualTo(MOTIVO);
		assertThat(l.get("estado")).isEqualTo("ia");
		assertThat(json(l)).doesNotContain("enviando");
		reiniciar();
		assertThat(estadoDaConversa()).isEqualTo("ia");
	}

	// --- C. transferência respondida e não enviada, aplicada na subida ---

	private long transferenciaPerdida() {
		comGrupo(60);
		ligar("ia_primeiro");
		clienteDizComo("quero cancelar", "Maria");
		esperarMensagens(numA, CLI, 1);
		long c = respondidoSemEnvio(CLI, "transferir", "caiu", null);
		jdbc.sql("UPDATE atendimento_pedido SET motivo = ? WHERE conversa_id = ?").params(MOTIVO, c).update();
		return c;
	}

	// port: test_revisao_final_05_07.py::test_c_transferencia_nao_refeita_e_aplicada_sem_mensagem
	@ParameterizedTest
	@CsvSource(value = { "null,false", "30,false", "0,true" }, nullValues = "null")
	void ca12_35_transferencia_nao_refeita_e_aplicada_sem_mensagem_e_avisada_uma_vez(Double foraMin, boolean antigo) {
		long c = transferenciaPerdida();
		if (antigo) {
			relogio.avancar(Duration.ofMinutes(Agendador.RECUPERAR_ATE_MIN + 1));
		}
		reiniciar(foraMin);
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("motivo_transferencia")).isEqualTo(MOTIVO);
		assertThat(l.get("aguardando_humano_desde")).isNotNull();
		assertThat(l.get("responder_em")).isNull();
		assertThat(pedidosDe(c).getFirst().get("descartada_motivo")).isEqualTo("interrompido");
		assertThat(eventos(c)).anyMatch(e -> "ia".equals(e.get("origem")) && "humano".equals(e.get("para")));
		assertThat(agendador.avisarRecuperadas()).isEqualTo(1);
		assertThat(aoGrupo()).hasSize(1);
		assertThat(enviadasAo(CLI)).isEmpty();
		vencer(60);
		assertThat(pedidosNovos()).isZero();
	}

	// port: test_revisao_final_05_07.py::test_c_transferencia_recente_continua_sendo_refeita
	@Test
	void ca12_35_transferencia_recente_continua_sendo_refeita() {
		ligar("ia_primeiro");
		cliente("quero cancelar");
		long c = respondidoSemEnvio(CLI, "transferir", "caiu", null);
		reiniciar();
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		assertThat(responderEm(c)).isNotNull();
		assertThat(agendador.avisarRecuperadas()).isZero();
	}

	// port: test_revisao_final_05_07.py::test_c_transferencia_nao_refeita_com_estado_mudado_nao_transfere
	@Test
	void ca12_35_transferencia_nao_refeita_com_o_estado_mudado_nao_transfere_e_nao_avisa() {
		ligar("ia_primeiro");
		cliente("quero cancelar");
		long c = respondidoSemEnvio(CLI, "transferir", "caiu", null);
		estado.mudarEstado(c, "silenciada", "painel");
		reiniciar(null);
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(agendador.avisarRecuperadas()).isZero();
	}

	// port: test_qa_revisao_final.py::test_qa_rf_c_recuperacao_com_mudanca_antes_da_queda
	@ParameterizedTest
	@ValueSource(strings = { "atendente", "bloqueio", "silenciar", "atendente_e_ia" })
	void ca12_35_recuperacao_com_mudanca_antes_da_queda_a_transferencia_antiga_nao_vale_por_cima(String antesDaQueda) {
		long c = transferenciaPerdida();
		switch (antesDaQueda) {
			case "atendente" -> atendente("oi Maria, sou a Ana");
			case "atendente_e_ia" -> {
				atendente("oi Maria, sou a Ana");
				comando("#ia 5542999990001");
			}
			case "bloqueio" -> bloqueios.bloquear(numA, CLI, null);
			default -> comando("#silenciar 5542999990001");
		}
		String estadoAntes = estadoDaConversa();
		reiniciar(null);
		assertThat(agendador.avisarRecuperadas()).isZero();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo(estadoAntes);
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(aoGrupo()).isEmpty();
		assertThat(enviadasAo(CLI)).isEmpty();
	}

	// port: test_qa_revisao_final.py::test_qa_rf_c_dois_reinicios_um_aviso
	@Test
	void ca12_35_dois_reinicios_um_aviso() {
		long c = transferenciaPerdida();
		reiniciar(null);
		assertThat(agendador.avisarRecuperadas()).isEqualTo(1);
		reiniciar(null);
		assertThat(agendador.avisarRecuperadas()).isZero();
		reiniciar();
		assertThat(agendador.avisarRecuperadas()).isZero();
		assertThat(aoGrupo()).hasSize(1);
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(eventos(c).stream().filter(e -> "humano".equals(e.get("para"))).count()).isEqualTo(1);
	}

	// port: test_qa_revisao_final.py::test_qa_rf_c_refeito_que_transfere_manda_uma_mensagem_so
	@Test
	void ca12_35_refeito_que_transfere_manda_uma_mensagem_so_um_aviso_e_uma_transferencia() {
		long c = transferenciaPerdida();
		reiniciar();
		agendador.avisarRecuperadas();
		empresa.responder("transferir", Map.of("motivo", MOTIVO));
		rodarAgendador();
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		assertThat(aoGrupo()).hasSize(1);
		assertThat(eventos(c).stream().filter(e -> "humano".equals(e.get("para"))).count()).isEqualTo(1);
	}

	// --- D. reserva do limite por hora ---

	// port: test_revisao_final_05_07.py::test_d_limite_por_hora_conta_as_mensagens_em_envio
	@Test
	void ca12_33_o_limite_por_hora_conta_as_mensagens_em_envio_de_outra_conversa() {
		ligar("ia_primeiro", "max_respostas_hora", 3);
		responderCom("uma", "duas");
		cliente("oi");
		clienteEm("atend-a", numA, CLI2, "oi");
		vencer();
		var primeiro = new AtomicInteger();
		evo.antesDeResponderSendText((pedido, id) -> {
			// o primeiro POST fica em curso enquanto a outra conversa confere o limite
			if (primeiro.incrementAndGet() == 1) {
				esperarAte(() -> pedidos().stream().anyMatch(p -> "limite_hora".equals(p.get("descartada_motivo"))), 15);
			}
		});
		rodarAgendador();
		assertThat(envios()).hasSize(2);
		assertThat(estado.respostasNaUltimaHora(numA)).isLessThanOrEqualTo(3);
		assertThat(pedidos().stream().map(p -> p.get("descartada_motivo") == null ? "" : (String) p.get("descartada_motivo")).sorted().toList())
			.containsExactly("", "limite_hora");
		assertThat(estadoDoAgendador.reservadas(numA)).isZero();
	}

	// port: test_qa_revisao_final.py::test_qa_rf_d_limite_exato_com_tres_conversas_em_paralelo
	@Test
	void ca12_33_limite_exato_com_tres_conversas_em_paralelo() {
		comGrupo(10);
		ligar("ia_primeiro", "max_respostas_hora", 2);
		responderCom("resposta");
		for (String jid : List.of(CLI, CLI2, CLI3)) {
			clienteEm("atend-a", numA, jid, "oi");
		}
		vencer();
		evo.atrasar("sendtext", 150);
		assertThat(rodarAgendador()).isEqualTo(3);
		var aosClientes = envios().stream().filter(e -> !e.number().endsWith("@g.us")).toList();
		assertThat(aosClientes).hasSize(2);
		assertThat(estado.respostasNaUltimaHora(numA)).isEqualTo(2);
		var motivos = pedidos().stream().map(p -> p.get("descartada_motivo") == null ? "" : (String) p.get("descartada_motivo")).sorted().toList();
		assertThat(motivos).isIn(List.of("", "", "limite_hora"), List.of("", ""));
		long transferidas = List.of(CLI, CLI2, CLI3).stream()
			.filter(j -> "limite_hora".equals(linhaDe(conversaId(numA, j)).get("motivo_transferencia"))).count();
		assertThat(transferidas).isEqualTo(1);
		assertThat(aoGrupo()).hasSize(1);
		assertThat(estadoDoAgendador.reservadas(numA)).isZero();
	}

	// port: test_qa_revisao_final.py::test_qa_rf_d_limite_com_pedidos_de_varias_mensagens
	@Test
	void ca12_33_limite_com_pedidos_de_varias_mensagens_nao_estoura() {
		ligar("ia_primeiro", "max_respostas_hora", 3);
		responderCom("a", "b");
		for (String jid : List.of(CLI, CLI2, CLI3)) {
			clienteEm("atend-a", numA, jid, "oi");
		}
		vencer();
		evo.atrasar("sendtext", 150);
		rodarAgendador();
		assertThat(estado.respostasNaUltimaHora(numA)).isLessThanOrEqualTo(3);
		assertThat(envios()).hasSize(2);
		assertThat(estadoDoAgendador.reservadas(numA)).isZero();
	}

	// port: test_qa_revisao_final.py::test_qa_rf_d_reserva_nunca_fica_presa (o cancelamento está em CancelamentoNoEnvioTest)
	@ParameterizedTest
	@ValueSource(strings = { "evolution_500", "evolution_excecao", "endpoint_500", "descarte_atendente", "estado_muda_no_meio" })
	void ca12_33_a_reserva_nunca_fica_presa_e_o_numero_continua_respondendo(String como) {
		ligar("ia_primeiro", "max_respostas_hora", 2);
		responderCom("a", "b");
		cliente("oi");
		vencer();
		long c = convA();
		switch (como) {
			case "evolution_500" -> {
				evo.falhar("sendtext", "500");
				evo.atrasar("sendtext", 100);
			}
			case "evolution_excecao" -> evo.falhar("sendtext", "recusada");
			case "endpoint_500" -> falhar();
			case "descarte_atendente" -> {
				var responder = EmpresaDeTeste.resposta("responder", Map.of("mensagens", List.of("a", "b")));
				empresa.handler = pedido -> {
					semearMensagem(c, "atendente", "eu respondo", agora());
					return responder.apply(pedido);
				};
			}
			default -> aposEnvio(1, id -> estado.mudarEstado(c, "silenciada", "painel"));
		}
		rodarAgendador();
		assertThat(estadoDoAgendador.reservadas(numA)).isZero();
		evo.curar("sendtext");
		evo.atrasar("sendtext", 0);
		evo.antesDeResponderSendText(null);
		responderCom("oi Pedro");
		clienteEm("atend-a", numA, CLI2, "oi");
		vencer();
		rodarAgendador();
		assertThat(linhaDe(conversaId(numA, CLI2)).get("motivo_transferencia")).isNotEqualTo("limite_hora");
	}

	// --- E. sem_telefone ---

	// port: test_revisao_final_05_07.py::test_e_sem_telefone_transfere_uma_vez_sem_mensagem_ao_cliente, test_qa_revisao_final.py::test_qa_rf_e_sem_telefone_uma_vez_com_varias_mensagens_e_depois_de_devolver
	@Test
	void ca12_31_conversa_sem_telefone_transfere_uma_vez_sem_mensagem_ao_cliente_mesmo_depois_de_devolver() {
		comGrupo(10);
		ligar("ia_primeiro");
		for (String texto : List.of("oi", "alô", "tem alguém?")) {
			postar("atend-a", msg(SEM_TEL).texto(texto).push("Maria"));
		}
		esperarMensagens(numA, SEM_TEL, 3);
		vencer();
		assertThat(pedidosNovos()).isZero();
		long c = conversaId(numA, SEM_TEL);
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("motivo_transferencia")).isEqualTo("sem_telefone");
		assertThat(l.get("aguardando_humano_desde")).isNotNull();
		var ultimo = eventos(c).getLast();
		assertThat(ultimo.get("origem")).isEqualTo("sistema");
		assertThat(ultimo.get("dados_json")).isEqualTo("{\"motivo\": \"sem_telefone\"}");
		assertThat(enviadasAo(SEM_TEL)).isEmpty();
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoGrupo().getFirst()).contains("Motivo: cliente sem telefone identificado").contains("Cliente: Maria\n");
		for (int i = 0; i < 3; i++) {
			clienteEm("atend-a", numA, SEM_TEL, "e aí?");
			vencer();
			assertThat(pedidosNovos()).isZero();
		}
		assertThat(aoGrupo()).hasSize(1);
		estado.mudarEstado(c, "ia", "painel");
		for (int i = 0; i < 3; i++) {
			clienteEm("atend-a", numA, SEM_TEL, "oi de novo");
			vencer();
			assertThat(pedidosNovos()).isZero();
		}
		estado.mudarEstado(c, "silenciada", "painel");
		estado.mudarEstado(c, "ia", "painel");
		clienteEm("atend-a", numA, SEM_TEL, "e agora?");
		vencer();
		assertThat(pedidosNovos()).isZero();
		assertThat(aoGrupo()).hasSize(1);
		assertThat(enviadasAo(SEM_TEL)).isEmpty();
		assertThat(eventos(c).stream().filter(e -> "humano".equals(e.get("para")) && "sistema".equals(e.get("origem"))).count()).isEqualTo(1);
		relogio.avancar(Duration.ofMinutes(30));
		assertThat(realertas.realertar()).isZero();
	}

	// port: test_revisao_final_05_07.py::test_e_sombra_sem_telefone_nao_transfere
	@Test
	void ca12_31_no_sombra_a_conversa_sem_telefone_nao_transfere_e_nao_pede() {
		ligar("sombra");
		clienteEm("atend-a", numA, SEM_TEL, "oi");
		vencer();
		rodarAgendador();
		assertThat(linhaDe(conversaId(numA, SEM_TEL)).get("estado")).isEqualTo("ia");
		assertThat(empresa.quantos()).isZero();
	}

	// port: test_qa_revisao_final.py::test_qa_rf_e_sem_telefone_nao_contamina_outra_conversa
	@Test
	void ca12_31_sem_telefone_numa_conversa_nao_impede_a_outra_de_ser_pedida() {
		ligar("ia_primeiro");
		clienteEm("atend-a", numA, SEM_TEL, "oi");
		cliente("oi");
		vencer();
		assertThat(pedidosNovos()).isEqualTo(1);
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("ia");
	}

	// port: test_qa_revisao_final.py::test_qa_rf_e_sem_telefone_em_varios_numeros
	@Test
	void ca12_31_sem_telefone_em_varios_numeros_cada_um_transfere_a_sua() {
		ligar("ia_primeiro");
		ligar(numB, "ia_primeiro");
		clienteEm("atend-a", numA, SEM_TEL, "oi");
		clienteEm("atend-b", numB, SEM_TEL, "oi");
		vencer();
		rodarAgendador();
		for (long numeroId : List.of(numA, numB)) {
			assertThat(linhaDe(conversaId(numeroId, SEM_TEL)).get("motivo_transferencia")).isEqualTo("sem_telefone");
		}
	}

	// port: test_qa_revisao_final.py::test_qa_rf_e_sem_telefone_com_lid_cru
	@Test
	void ca12_31_conversa_lid_sem_telefone_criada_direto_transfere_uma_vez_sem_mensagem() {
		ligar("ia_primeiro");
		String lid = "98765432101234@lid";
		long c = semearConversa(numA, lid, "Zé", "ia");
		for (int i = 0; i < 2; i++) {
			semearMensagem(c, "user", "oi " + i, agora());
			jdbc.sql("UPDATE atendimento_conversa SET responder_em = ?, ultimo_cliente_em = ? WHERE conversa_id = ?")
				.params(agora(), agora(), c).update();
			vencer();
			assertThat(pedidosNovos()).isZero();
		}
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("sem_telefone");
		assertThat(envios()).isEmpty();
	}

	// --- F. sem "digitando" quando já há motivo para descartar ---

	// port: test_revisao_final_05_07.py::test_f_sem_digitando_quando_o_atendente_ja_respondeu
	@Test
	void ca12_34_sem_digitando_quando_o_atendente_ja_respondeu_durante_o_pedido() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		responderCom("resposta velha");
		var tarefas = penduradas();
		postar("atend-a", msg(CLI).deMim().texto("Oi! Já vejo").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 2);
		terminar(tarefas);
		assertThat(presencas()).isEmpty();
		assertThat(digitando.esperas()).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(pedidos().getFirst().get("descartada_motivo")).isEqualTo("humano_assumiu");
	}

	// port: test_revisao_final_05_07.py::test_f_digitando_continua_no_caminho_normal
	@Test
	void ca12_34_o_digitando_continua_no_caminho_normal() {
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		rodarAgendador();
		assertThat(presencas()).containsExactly("atend-a|" + CLI_TEL);
	}

	// port: test_qa_revisao_final.py::test_qa_rf_f_sem_digitando_quando_ja_ha_motivo
	@ParameterizedTest
	@ValueSource(strings = { "atendente", "cliente", "bloqueio", "painel_humano", "modo_desligado", "limite", "numero_desativado" })
	void ca12_34_sem_digitando_quando_ja_ha_motivo_para_descartar(String mudanca) {
		ligar("ia_primeiro", "max_respostas_hora", 1);
		cliente("oi");
		vencer();
		long c = convA();
		var responder = EmpresaDeTeste.resposta("responder", Map.of("mensagens", List.of("Olá!")));
		empresa.handler = pedido -> {
			switch (mudanca) {
				case "atendente" -> semearMensagem(c, "atendente", "eu", agora());
				case "cliente" -> semearMensagem(c, "user", "[16/10 14:30] mais uma", agora());
				case "bloqueio" -> bloqueios.bloquear(numA, CLI, null);
				case "painel_humano" -> estado.mudarEstado(c, "humano", "painel");
				case "modo_desligado" -> config(numA, "modo", "desligado");
				case "limite" -> semearMensagem(c, "assistant", "outra", agora());
				default -> jdbc.sql("UPDATE numero SET ativo = 0 WHERE id = ?").param(numA).update();
			}
			return responder.apply(pedido);
		};
		rodarAgendador();
		assertThat(presencas()).isEmpty();
		assertThat(digitando.esperas()).isEmpty();
		assertThat(enviadasAo(CLI)).isEmpty();
	}
}
