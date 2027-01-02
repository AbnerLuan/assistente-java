package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.atendimento.EmpresaDeTeste.Saida;
import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA12.31 (transferência pedida) e CA12.32 (automáticas: erro_ia, muitos_turnos, limite_hora, marca enviando:): agendador.py:654-753 e
 * transferencia.py:65-93. Portes de test_spec07_transferencia_alertas.py (a parte do agendador) e test_qa_spec07_*.
 */
@Timeout(240)
class Transferencia07Test extends BaseDoAgendador {

	private static final String PADRAO = "Vou verificar os detalhes com atenção e já te retorno.";
	private static final String MOTIVO = "cliente quer cancelar o pedido";

	private void comGrupo() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
	}

	private List<String> aoGrupo() {
		return envios().stream().filter(e -> GRUPO_INTERNO.equals(e.number())).map(Enviado::text).toList();
	}

	private void falhar() {
		empresa.handler = EmpresaDeTeste.erro("http_5xx", 500);
	}

	private void mensagemECiclo(String texto) {
		cicloCom(texto, "Maria");
	}

	private boolean estadoIa() {
		return "ia".equals(linhaDe(convA()).get("estado"));
	}

	private long transferirPelaEmpresa(Map<String, Object> extra) {
		var campos = new java.util.LinkedHashMap<String, Object>();
		campos.put("motivo", MOTIVO);
		campos.putAll(extra);
		empresa.responder("transferir", campos);
		ligar("ia_primeiro");
		cicloCom("quero cancelar meu pedido", "Maria");
		return convA();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_1_transferir_avisa_o_grupo_com_o_motivo
	@Test
	void ca12_31_transferir_pela_empresa_muda_o_estado_envia_ao_cliente_e_avisa_a_equipe_com_o_motivo() {
		comGrupo();
		long c = transferirPelaEmpresa(Map.of());
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("aguardando_humano_desde")).isEqualTo(agora());
		assertThat(l.get("motivo_transferencia")).isEqualTo(MOTIVO);
		assertThat(num(l.get("alertas_enviados"))).isZero();
		var ev = eventos(c).getLast();
		assertThat(ev.get("origem")).isEqualTo("ia");
		assertThat(ev.get("para")).isEqualTo("humano");
		assertThat(ev.get("dados_json")).isEqualTo("{\"motivo\": \"" + MOTIVO + "\"}");
		assertThat(envios().stream().map(e -> e.instancia() + "|" + e.number()).toList())
				.containsExactly("atend-a|" + CLI, "atend-a|" + GRUPO_INTERNO);
		assertThat(aoGrupo()).containsExactly("🔔 Cliente aguardando atendimento\nNúmero: João - Vendas\nCliente: Maria (42 99999-0001)\nMotivo: "
				+ MOTIVO + "\nÚltima mensagem: \"quero cancelar meu pedido\"");
		assertThat(enviadasAo(CLI).stream().noneMatch(t -> t.contains(MOTIVO))).isTrue();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_1_mensagem_cliente_do_endpoint_e_aviso
	@Test
	void ca12_31_a_mensagem_cliente_da_empresa_vai_ao_cliente_e_o_aviso_sai_uma_vez() {
		comGrupo();
		transferirPelaEmpresa(Map.of("mensagem_cliente", "Já te passo para um atendente"));
		assertThat(enviadasAo(CLI)).containsExactly("Já te passo para um atendente");
		assertThat(aoGrupo()).hasSize(1);
	}

	// port: test_spec07_transferencia_alertas.py::test_transferencia_com_envio_falhando_ainda_avisa
	@Test
	void ca12_31_transferencia_com_o_envio_ao_cliente_falhando_ainda_avisa_a_equipe() {
		comGrupo();
		empresa.responder("transferir", Map.of("motivo", MOTIVO));
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		evo.antesDeResponderSendText((pedido, id) -> {
			if (CLI.equals(pedido.json().path("number").asString())) {
				evo.falhar("sendtext", "500");
			}
			else {
				evo.curar("sendtext");
			}
		});
		rodarAgendador();
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("humano");
		assertThat(pedidoUnico().get("descartada_motivo")).isEqualTo("erro_envio");
		assertThat(aoGrupo()).hasSize(1);
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_2_aviso_fora_do_lock_da_conversa_e_sob_o_do_grupo
	@Test
	void ca12_31_o_aviso_sai_depois_de_soltar_o_lock_da_conversa_e_nenhuma_thread_segura_dois_locks_de_conversa() {
		comGrupo();
		var vistos = new AtomicReference<String>();
		var maximo = new java.util.concurrent.atomic.AtomicInteger();
		evo.antesDeResponderSendText((pedido, id) -> {
			maximo.accumulateAndGet(locks.quantos(), Math::max);
			if (GRUPO_INTERNO.equals(pedido.json().path("number").asString())) {
				vistos.set("conversa=" + locks.ocupado(numA, CLI) + " grupo=" + locks.ocupado(numA, GRUPO_INTERNO) + " quantos=" + locks.quantos());
			}
		});
		transferirPelaEmpresa(Map.of());
		assertThat(vistos.get()).isEqualTo("conversa=false grupo=true quantos=1");
		assertThat(maximo.get()).isLessThanOrEqualTo(1);
		assertThat(contar("mensagem_enviada", "numero_id = ? AND conversa_id IS NULL", numA)).isEqualTo(1);
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_3_sem_grupo_transfere_e_nada_vai_para_grupo
	@Test
	void ca12_31_sem_grupo_a_conversa_transfere_e_nada_vai_para_grupo() {
		transferirPelaEmpresa(Map.of());
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("humano");
		assertThat(aoGrupo()).isEmpty();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_6_max_turnos_transfere_sem_chamar_o_endpoint
	@Test
	void ca12_32_muitos_turnos_transfere_sem_pedido_com_mensagem_de_transferencia_e_aviso() {
		comGrupo();
		empresa.responder("responder", Map.of("mensagens", List.of("um", "dois", "três")));
		ligar("ia_primeiro", "max_turnos_ia", 1);
		cicloCom("oi", "Maria");
		assertThat(enviadasAo(CLI)).containsExactly("um", "dois", "três");
		cliente("e agora?");
		vencer();
		assertThat(pedidosNovos()).isZero();
		long c = convA();
		assertThat(pedidosDe(c)).hasSize(1);
		assertThat(enviadasAo(CLI)).containsExactly("um", "dois", "três", PADRAO);
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("aguardando_humano_desde")).isNotNull();
		assertThat(l.get("motivo_transferencia")).isEqualTo("muitos_turnos");
		var ev = eventos(c).getLast();
		assertThat(ev.get("origem")).isEqualTo("sistema");
		assertThat(ev.get("dados_json")).isEqualTo("{\"motivo\": \"muitos_turnos\"}");
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoGrupo().getFirst()).contains("Motivo: muitas respostas automáticas seguidas").contains("Última mensagem: \"e agora?\"");
		var ultima = mensagensDaConversa().getLast();
		assertThat(ultima.get("papel")).isEqualTo("assistant");
		assertThat(ultima.get("conteudo")).isEqualTo(PADRAO);
		assertThat(contar("mensagem_enviada", "wa_msg_id = ?", ultima.get("wa_msg_id"))).isEqualTo(1);
		assertThat(log.tem("INFO", "Atendimento: conversa " + c + " com 1 ou mais respostas da IA seguidas: passa para o atendente")).isTrue();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_6_abaixo_do_limite_pede_normalmente
	@Test
	void ca12_32_abaixo_do_limite_de_turnos_pede_normalmente() {
		empresa.responder("responder", Map.of("mensagens", List.of("um", "dois")));
		ligar("ia_primeiro", "max_turnos_ia", 2);
		cicloCom("oi");
		cliente("e agora?");
		vencer();
		assertThat(pedidosNovos()).isEqualTo(1);
		assertThat(estadoIa()).isTrue();
	}

	@Test
	void cars2_o_teto_de_respostas_zera_depois_de_24_horas() {
		ligar("ia_primeiro", "max_turnos_ia", 1);
		cicloCom("oi");
		relogio.avancar(Duration.ofHours(24).plusMinutes(1));
		cliente("voltei no dia seguinte");
		vencer();
		assertThat(pedidosNovos()).as("fora do prazo a IA responde").isEqualTo(1);
		assertThat(estadoIa()).isTrue();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_6_mensagem_do_atendente_zera_a_contagem
	@Test
	void ca12_32_mensagem_do_atendente_zera_a_contagem_de_turnos() {
		empresa.responder("responder", Map.of("mensagens", List.of("um", "dois", "três")));
		ligar("ia_primeiro", "max_turnos_ia", 1, "retorno_ia_min", 1);
		cicloCom("oi");
		atendente("oi, sou a Ana");
		relogio.avancar(Duration.ofMinutes(2));
		cliente("ainda aí?");
		assertThat(estadoIa()).isTrue();
		vencer();
		assertThat(pedidosNovos()).isEqualTo(1);
		assertThat(transferencias.turnosDaIa(convA(), agora().substring(0, 10))).as("três mensagens, uma resposta").isEqualTo(1);
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_6_devolver_a_ia_zera_a_contagem
	@Test
	void ca12_32_devolver_a_ia_zera_a_contagem_de_turnos() {
		empresa.responder("responder", Map.of("mensagens", List.of("um", "dois", "três")));
		ligar("ia_primeiro", "max_turnos_ia", 1);
		cicloCom("oi");
		cicloCom("e agora?");
		long c = convA();
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		vencer(1);
		estado.mudarEstado(c, "ia", "painel");
		vencer(1);
		cliente("voltei");
		vencer();
		assertThat(pedidosNovos()).isEqualTo(1);
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_6_atendente_escreveu_durante_a_transferencia_descarta
	@Test
	void ca12_32_atendente_durante_a_transferencia_automatica_descarta_sem_enviar_nem_transferir() {
		empresa.responder("responder", Map.of("mensagens", List.of("um", "dois", "três")));
		ligar("ia_primeiro", "max_turnos_ia", 1);
		cicloCom("oi");
		cliente("e agora?");
		vencer();
		long c = convA();
		var disparou = new java.util.concurrent.atomic.AtomicBoolean();
		digitando.aoDormir = null;
		evo.antesDeResponderSendText((pedido, id) -> disparou.set(true));
		// o atendente escreve (webhook) logo antes do ciclo: a conferência sob o lock descarta
		postar("atend-a", msg(CLI).deMim().texto("oi, sou a Ana").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 6);
		rodarAgendador();
		assertThat(enviadasAo(CLI)).containsExactly("um", "dois", "três");
		var l = linhaDe(c);
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(disparou.get()).isFalse();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_7_duas_falhas_seguidas_transferem_com_mensagem
	@Test
	void ca12_32_duas_falhas_seguidas_do_provedor_transferem_como_erro_ia_com_a_mensagem_e_o_aviso() {
		comGrupo();
		falhar();
		ligar("ia_primeiro");
		mensagemECiclo("oi");
		long c = convA();
		assertThat(envios()).isEmpty();
		assertThat(estadoIa()).isTrue();
		mensagemECiclo("alô?");
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("motivo_transferencia")).isEqualTo("erro_ia");
		assertThat(l.get("aguardando_humano_desde")).isNotNull();
		var ev = eventos(c).getLast();
		assertThat(ev.get("origem")).isEqualTo("sistema");
		assertThat(ev.get("dados_json")).isEqualTo("{\"motivo\": \"erro_ia\"}");
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoGrupo().getFirst()).contains("Motivo: falhas seguidas do sistema da empresa");
		assertThat(pedidosDe(c).stream().map(p -> p.get("erro")).toList()).containsExactly("http_5xx", "http_5xx");
		assertThat(log.tem("WARNING", "Atendimento: duas falhas seguidas do endpoint da empresa na conversa " + c + ": passa para o atendente")).isTrue();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_7_falha_sucesso_falha_nao_transfere
	@Test
	void ca12_32_falha_sucesso_falha_nao_transfere() {
		ligar("ia_primeiro");
		falhar();
		mensagemECiclo("um");
		empresa.responder("nao_responder", Map.of());
		mensagemECiclo("dois");
		falhar();
		mensagemECiclo("três");
		assertThat(estadoIa()).isTrue();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_7_interrompido_nao_conta, test_ca07_7_interrompido_nao_vira_falha
	@Test
	void ca12_32_o_interrompido_nao_conta_como_falha_nem_a_quebra() {
		ligar("ia_primeiro");
		falhar();
		mensagemECiclo("um");
		long c = convA();
		semearPedido(c, "interrompido-1", "real", agora(), agora(), null, "interrompido");
		assertThat(transferencias.falhasSeguidas(c)).isFalse();
		assertThat(estadoIa()).isTrue();
		mensagemECiclo("dois");
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("motivo_transferencia")).isEqualTo("erro_ia");
	}

	// port: test_spec07_transferencia_alertas.py::test_falhas_do_sombra_nao_contam
	@Test
	void ca12_32_falhas_do_sombra_nao_contam() {
		ligarSombra();
		falhar();
		mensagemECiclo("um");
		mensagemECiclo("dois");
		assertThat(transferencias.falhasSeguidas(convA())).isFalse();
		assertThat(estadoIa()).isTrue();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec07_transferencia_alertas.py::test_respondido_e_descartado_conta_como_sucesso
	@Test
	void ca12_32_respondido_e_descartado_conta_como_sucesso() {
		ligar("ia_primeiro");
		falhar();
		mensagemECiclo("um");
		long c = convA();
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, acao, mensagens_json, "
				+ "descartada_motivo) VALUES ('ok-1', ?, 'real', ?, ?, 'responder', '[\"x\"]', 'interrompido_no_envio')")
				.params(c, agora(), agora()).update();
		falhar();
		mensagemECiclo("dois");
		assertThat(estadoIa()).isTrue();
	}

	// port: test_spec07_transferencia_alertas.py::test_erro_ia_com_atendente_durante_a_falha_nao_transfere
	@Test
	void ca12_32_erro_ia_com_o_atendente_escrevendo_durante_a_segunda_falha_nao_transfere() {
		ligar("ia_primeiro");
		falhar();
		mensagemECiclo("um");
		long c = convA();
		cliente("dois");
		vencer();
		empresa.handler = pedido -> {
			int antes = mensagensDe(numA, CLI).size();
			postar("atend-a", msg(CLI).deMim().texto("oi").push("Atendente Zé"));
			// o webhook trata em segundo plano: a falha só pode voltar depois de a mensagem do atendente estar gravada
			esperarMensagens(numA, CLI, antes + 1);
			return Saida.erro("http_5xx", 500);
		};
		rodarAgendador();
		assentar();
		assertThat(envios()).isEmpty();
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
	}

	// port: test_spec07_transferencia_alertas.py::test_erro_ia_depois_de_devolver_a_ia_precisa_de_duas_falhas_novas
	@Test
	void ca12_32_depois_de_devolver_a_ia_sao_precisas_duas_falhas_novas() {
		ligar("ia_primeiro");
		falhar();
		mensagemECiclo("um");
		mensagemECiclo("dois");
		long c = convA();
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("erro_ia");
		vencer(1);
		estado.mudarEstado(c, "ia", "painel");
		vencer(1);
		mensagemECiclo("três");
		assertThat(estadoIa()).isTrue();
		mensagemECiclo("quatro");
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO, PADRAO);
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_8_limite_por_hora_avisa_sem_mensagem_ao_cliente, test_limite_por_hora_no_envio_tambem_avisa
	@Test
	void ca12_32_limite_por_hora_avisa_a_equipe_sem_mensagem_ao_cliente() {
		comGrupo();
		ligar("ia_primeiro", "max_respostas_hora", 1);
		cicloCom("um");
		clienteEm("atend-a", numA, CLI2, "dois");
		vencer();
		rodarAgendador();
		var avisos = aoGrupo();
		assertThat(avisos).hasSize(1);
		assertThat(avisos.getFirst()).contains("Motivo: limite de respostas por hora");
		assertThat(enviadasAo(CLI2)).isEmpty();
		assertThat(linhaDe(conversaId(numA, CLI2)).get("estado")).isEqualTo("humano");
	}

	// port: test_qa_spec07_volta1.py::test_v1_automatica_interrompida_no_envio_e_aplicada_na_subida (a marca durante o POST)
	@Test
	void ca12_32_durante_o_post_da_automatica_a_marca_enviando_motivo_fica_e_some_na_transferencia() {
		empresa.responder("responder", Map.of("mensagens", List.of("um", "dois", "três")));
		ligar("ia_primeiro", "max_turnos_ia", 1);
		cicloCom("oi");
		cliente("e agora?");
		vencer();
		var vista = new AtomicReference<Object>();
		evo.antesDeResponderSendText((pedido, id) -> vista.set(linhaDe(convA()).get("motivo_transferencia")));
		rodarAgendador();
		assertThat(vista.get()).isEqualTo("enviando:muitos_turnos");
		assertThat(linhaDe(convA()).get("motivo_transferencia")).isEqualTo("muitos_turnos");
	}

	// port: test_qa_spec07_volta1.py::test_v1_automatica_descartada_devolve_o_motivo_de_antes
	@Test
	void ca12_32_automatica_com_o_estado_mudando_durante_o_envio_devolve_o_motivo_de_antes() {
		empresa.responder("responder", Map.of("mensagens", List.of("um", "dois", "três")));
		ligar("ia_primeiro", "max_turnos_ia", 1);
		cicloCom("oi");
		cliente("e agora?");
		vencer();
		long c = convA();
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = 'antigo' WHERE conversa_id = ?").param(c).update();
		evo.antesDeResponderSendText((pedido, id) -> Thread.ofVirtual().start(Propaga.run(() -> bloqueios.bloquear(numA, CLI, "colega"))));
		rodarAgendador();
		aquietarAtendimento();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("silenciada");
		// Silenciar zera o motivo (estado.py:137-141) e o _desmarcar_automatica só devolve o anterior se a marca ainda estiver lá.
		assertThat(l.get("motivo_transferencia")).isNull();
	}

	@Test
	void ca12_32_automatica_com_o_envio_falho_ainda_transfere_com_o_motivo_do_sistema() {
		empresa.responder("responder", Map.of("mensagens", List.of("um", "dois", "três")));
		ligar("ia_primeiro", "max_turnos_ia", 1);
		cicloCom("oi");
		cliente("e agora?");
		vencer();
		evo.falhar("sendtext", "500");
		rodarAgendador();
		var l = linhaDe(convA());
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("motivo_transferencia")).isEqualTo("muitos_turnos");
	}
}
