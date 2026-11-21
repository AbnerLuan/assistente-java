package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA12.17, CA12.18, CA12.31 e CA12.32 (o agendador transferindo, avisando e os realertas cobrindo): os portes de test_qa_spec07_alertas.py.
 * O que o Python fazia por monkeypatch de {@code transferencia.avisar} e de {@code locks.de_envio} vira o lock do grupo e a trava de envio
 * seguros pelo teste (o aviso e o envio os esperam); as rotas da fila e dos grupos são da spec 14.
 */
@Timeout(240)
class Alertas07Test extends BaseDosPortesFinais {

	private static final String GRUPO_B = "120363000000000009@g.us";

	/** O cliente diz no número dado e o agendador roda depois do agrupamento. */
	private void cicloEm(String instancia, long numeroId, String jid, String texto, String nome) {
		int antes = mensagensDe(numeroId, jid).size();
		postar(instancia, msg(jid).texto(texto).push(nome));
		esperarMensagens(numeroId, jid, antes + 1);
		vencer();
		rodarAgendador();
	}

	private void atendenteNaConversa() {
		postar("atend-a", msg(CLI).deMim().texto("estou aqui").push("Atendente Zé"));
		esperarMensagens(numA, CLI, 3);
	}

	// --- realertas: queda longa ---

	// port: test_qa_spec07_alertas.py::test_qa_realerta_depois_de_queda_nao_dispara_os_dois_de_uma_vez
	@ParameterizedTest
	@ValueSource(ints = { 25, 180 })
	void ca12_18_depois_de_uma_queda_os_realertas_nunca_saem_colados(int quedaMin) {
		comGrupo(10);
		long c = transferirPelaEmpresa();
		agendador.bater(agora());
		assertThat(aoGrupo()).hasSize(1);
		relogio.avancar(Duration.ofMinutes(quedaMin));
		agendador.recuperarInterrompidos();
		var realertados = new ArrayList<String>();
		for (int i = 0; i < 3; i++) {
			int antes = aoGrupo().size();
			realertas.realertar();
			realertados.addAll(aoGrupo().subList(antes, aoGrupo().size()));
			relogio.avancar(Duration.ofSeconds(60));
		}
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(realertados.size()).as(realertados.toString()).isLessThanOrEqualTo(1);
	}

	// --- bloqueio, #silenciar e desbloqueio com transferência pendente ---

	// port: test_qa_spec07_alertas.py::test_qa_silenciar_e_voltar_para_humano_nao_dispara_dois_realertas_seguidos
	@ParameterizedTest
	@ValueSource(strings = { "bloqueio", "silenciar_e_painel_humano" })
	void ca12_18_silenciar_e_voltar_para_humano_nao_dispara_dois_realertas_seguidos(String como) {
		comGrupo(10);
		long c = transferirPelaEmpresa();
		relogio.avancar(Duration.ofMinutes(1));
		if ("bloqueio".equals(como)) {
			bloqueios.bloquear(numA, CLI, null);
		}
		else {
			comando("#silenciar 5542999990001");
		}
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(passarMinutos(120)).isEmpty();
		if ("bloqueio".equals(como)) {
			bloqueios.desbloquear(numA, CLI);
		}
		else {
			estado.mudarEstado(c, "humano", "painel");
		}
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		var vistos = passarMinutos(30);
		espacados(vistos, 10);
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
	}

	// port: test_qa_spec07_alertas.py::test_qa_bloqueio_entre_a_transferencia_e_o_aviso_nao_avisa
	@Test
	void ca12_17_bloqueio_entre_a_transferencia_e_o_aviso_nao_avisa_o_grupo() {
		comGrupo(60);
		long c = transferirSegurandoOGrupo(() -> bloqueios.bloquear(numA, CLI, "spam"));
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(aoGrupo()).isEmpty();
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		relogio.avancar(Duration.ofMinutes(60));
		assertThat(realertas.realertar()).isZero();
	}

	// port: test_qa_spec07_alertas.py::test_qa_bloqueio_durante_o_envio_da_transferencia_nao_envia_nem_avisa
	@Test
	void ca12_31_bloqueio_enquanto_a_trava_de_envio_e_obtida_nao_envia_nem_avisa_nem_transfere() {
		comGrupo(60);
		empresa.responder("transferir", Map.of("motivo", MOTIVO));
		ligar("ia_primeiro");
		cliente("quero cancelar meu pedido");
		vencer();
		long c = convA();
		comTravaOcupada(() -> bloqueios.bloquear(numA, CLI, null));
		assertThat(envios()).isEmpty();
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
	}

	// port: test_qa_spec07_alertas.py::test_qa_silenciar_e_ia_com_transferencia_pendente
	@Test
	void ca12_18_silenciar_e_depois_ia_com_transferencia_pendente_sem_realerta_e_sem_nova_transferencia() {
		comGrupo(10);
		config(numA, "max_turnos_ia", 2);
		long c = transferirPelaEmpresa();
		comando("#silenciar 5542999990001");
		assertThat(fila()).isEmpty();
		assertThat(passarMinutos(30)).isEmpty();
		comando("#ia 5542999990001");
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
		assertThat(passarMinutos(30)).isEmpty();
		responderCom("oi de novo");
		vencer(1);
		mensagemECiclo("voltei");
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO, "oi de novo");
		assertThat(aoGrupo()).hasSize(1);
	}

	// --- corrida: atendente no mesmo instante da transferência ---

	// port: test_qa_spec07_alertas.py::test_qa_atendente_no_mesmo_instante_do_pedido_de_transferencia
	@Test
	void ca12_31_atendente_no_mesmo_instante_do_pedido_de_transferencia_descarta_a_transferencia() {
		comGrupo(10);
		ligar("ia_primeiro");
		clienteDizComo("quero cancelar", "Maria");
		esperarMensagens(numA, CLI, 1);
		vencer();
		long c = convA();
		var transferir = EmpresaDeTeste.resposta("transferir", Map.of("motivo", MOTIVO));
		empresa.handler = pedido -> {
			postar("atend-a", msg(CLI).deMim().texto("estou aqui").push("Atendente Zé"));
			esperarMensagens(numA, CLI, 2);
			return transferir.apply(pedido);
		};
		rodarAgendador();
		assertThat(envios()).isEmpty();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("aguardando_humano_desde")).isNull();
		assertThat(pedidosDe(c).getLast().get("descartada_motivo")).isEqualTo("humano_assumiu");
		assertThat(passarMinutos(40)).isEmpty();
	}

	// port: test_qa_spec07_alertas.py::test_qa_atendente_entre_a_transferencia_e_o_aviso
	@Test
	void ca12_17_atendente_entre_a_transferencia_e_o_aviso_o_aviso_nao_sai() {
		comGrupo(10);
		transferirSegurandoOGrupo(this::atendenteNaConversa);
		assertThat(aoGrupo()).isEmpty();
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		assertThat(passarMinutos(40)).isEmpty();
	}

	// --- grupo inexistente e Evolution fora do ar ---

	/** Falha só o envio ao grupo, como a instância que saiu do grupo (o resto da Evolution responde). */
	private AtomicInteger falharOGrupo(String modo) {
		var tentativas = new AtomicInteger();
		evo.antesDeResponderSendText((pedido, id) -> {
			if (GRUPO_INTERNO.equals(pedido.json().path("number").asString())) {
				tentativas.incrementAndGet();
				evo.falhar("sendtext", modo);
			}
			else {
				evo.curar("sendtext");
			}
		});
		return tentativas;
	}

	// port: test_qa_spec07_alertas.py::test_qa_grupo_inexistente_nao_quebra_e_nao_repete_ao_cliente
	@Test
	void ca12_17_grupo_inexistente_nao_quebra_e_o_cliente_recebe_uma_mensagem_so() {
		comGrupo(10);
		falharOGrupo("400");
		long c = transferirPelaEmpresa();
		passarMinutos(90);
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(aoGrupo()).as("o aviso + 2 realertas, cada um tentado uma vez").hasSize(3);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(2);
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		assertThat(fila()).containsExactly(c);
		assertThat(contar("mensagem_enviada", "conversa_id IS NULL AND numero_id = ?", numA)).as("nada para o envio que falhou").isZero();
	}

	// port: test_qa_spec07_alertas.py::test_qa_evolution_fora_ao_avisar_no_erro_ia
	@ParameterizedTest
	@ValueSource(strings = { "500", "recusada", "nao_json", "404" })
	void ca12_32_evolution_fora_ao_avisar_no_erro_ia_o_agendador_nao_morre_e_o_cliente_recebe_uma_vez(String modo) {
		comGrupo(10);
		falharOGrupo(modo);
		falhar();
		ligar("ia_primeiro");
		mensagemECiclo("oi");
		mensagemECiclo("alô?");
		long c = convA();
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("erro_ia");
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		passarMinutos(40);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(2);
		mensagemECiclo("tem alguém?");
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
	}

	// --- sequências de falhas e sucessos do provedor ---

	// port: test_qa_spec07_alertas.py::test_qa_falha_sucesso_falha_falha_pelo_agendador
	@Test
	void ca12_32_falha_sucesso_falha_ainda_com_a_ia_e_outra_falha_transfere_com_um_aviso_so() {
		comGrupo(30);
		ligar("ia_primeiro");
		falhar();
		mensagemECiclo("1");
		responderCom("resposta boa");
		mensagemECiclo("2");
		falhar();
		mensagemECiclo("3");
		long c = convA();
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		assertThat(enviadasAo(CLI)).containsExactly("resposta boa");
		mensagemECiclo("4");
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("erro_ia");
		assertThat(enviadasAo(CLI)).containsExactly("resposta boa", PADRAO);
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoGrupo().getFirst()).contains("Motivo: falhas seguidas do sistema da empresa");
		nenhumMotivoAoCliente();
	}

	// port: test_qa_spec07_alertas.py::test_qa_falhas_em_conversas_diferentes_nao_somam
	@Test
	void ca12_32_falhas_em_conversas_diferentes_nao_somam() {
		ligar("ia_primeiro");
		ligar(numB, "ia_primeiro");
		falhar();
		mensagemECiclo("oi");
		cicloEm("atend-a", numA, CLI2, "oi", "Maria");
		cicloEm("atend-b", numB, CLI, "oi", "Maria");
		for (var par : List.of(Map.entry(numA, CLI), Map.entry(numA, CLI2), Map.entry(numB, CLI))) {
			assertThat(linhaDe(conversaId(par.getKey(), par.getValue())).get("estado")).isEqualTo("ia");
		}
		assertThat(envios()).isEmpty();
	}

	// port: test_qa_spec07_alertas.py::test_qa_interrompido_na_subida_e_falha_depois
	@Test
	void ca12_32_falha_depois_interrompido_e_refeito_que_falha_transfere_uma_vez_so() {
		comGrupo(60);
		ligar("ia_primeiro");
		falhar();
		mensagemECiclo("oi");
		long c = convA();
		cliente("alô?");
		vencer();
		var tarefas = penduradas();
		agendador.encerrar();
		assertThat(tarefas).allMatch(t -> !t.isAlive());
		empresa.liberar();
		agendador.bater(agora());
		assertThat(pedidosDe(c).getLast().get("erro")).isEqualTo("interrompido");
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		estadoDoAgendador.zerar();
		agendador.recuperarInterrompidos();
		falhar();
		rodarAgendador();
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("erro_ia");
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		assertThat(aoGrupo()).hasSize(1);
	}

	// --- muitos_turnos logo depois de devolver à IA ---

	// port: test_qa_spec07_alertas.py::test_qa_muitos_turnos_logo_apos_devolver_a_ia_nao_transfere_de_novo
	@ParameterizedTest
	@ValueSource(strings = { "painel", "comando", "timeout" })
	void ca12_32_muitos_turnos_logo_apos_devolver_a_ia_nao_transfere_de_novo(String como) {
		comGrupo(30);
		ligar("ia_primeiro", "max_turnos_ia", 2, "retorno_ia_min", 5);
		responderCom("um", "dois");
		mensagemECiclo("oi");
		mensagemECiclo("e aí?");
		long c = convA();
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("muitos_turnos");
		assertThat(enviadasAo(CLI)).containsExactly("um", "dois", PADRAO);
		switch (como) {
			case "painel" -> estado.mudarEstado(c, "ia", "painel");
			case "comando" -> comando("#ia 5542999990001");
			default -> {
				atendente("oi, já volto");
				relogio.avancar(Duration.ofMinutes(6));
			}
		}
		responderCom("sigo eu");
		int antes = empresa.quantos();
		mensagemECiclo("voltei");
		assertThat(empresa.quantos()).isEqualTo(antes + 1);
		assertThat(enviadasAo(CLI).getLast()).isEqualTo("sigo eu");
		assertThat(enviadasAo(CLI).stream().filter(PADRAO::equals).count()).isEqualTo(1);
		nenhumMotivoAoCliente();
	}

	// port: test_qa_spec07_alertas.py::test_qa_muitos_turnos_conta_so_a_conversa
	@Test
	void ca12_32_muitos_turnos_conta_so_a_conversa() {
		ligar("ia_primeiro", "max_turnos_ia", 2);
		ligar(numB, "ia_primeiro", "max_turnos_ia", 2);
		responderCom("a", "b", "c");
		cicloEm("atend-a", numA, CLI2, "oi", "Maria");
		cicloEm("atend-b", numB, CLI, "oi", "Maria");
		responderCom("x");
		mensagemECiclo("oi");
		assertThat(enviadasAo(CLI).getLast()).isEqualTo("x");
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("ia");
	}

	// --- conteúdo do aviso: instância certa, motivo nunca ao cliente ---

	// port: test_qa_spec07_alertas.py::test_qa_aviso_pela_instancia_certa_e_so_com_dados_da_conversa
	@Test
	void ca12_17_o_aviso_sai_pela_instancia_certa_e_so_com_os_dados_da_conversa() {
		comGrupo(GRUPO_INTERNO, 10);
		config(numB, "grupo_interno_jid", GRUPO_B, "alerta_sem_resposta_min", 10);
		ligar("ia_primeiro");
		ligar(numB, "ia_primeiro");
		empresa.responder("nao_responder", Map.of());
		cicloEm("atend-a", numA, CLI, "segredo do número A", "Maria A");
		empresa.responder("transferir", Map.of("motivo", "quer falar com o suporte"));
		cicloEm("atend-b", numB, CLI, "preciso do suporte", "Maria B");
		assertThat(envios().stream().filter(e -> GRUPO_INTERNO.equals(e.number())).toList()).isEmpty();
		var avisos = envios().stream().filter(e -> GRUPO_B.equals(e.number())).toList();
		assertThat(avisos).hasSize(1);
		assertThat(envios().stream().filter(e -> e.number().endsWith("@g.us")).map(e -> e.instancia() + "|" + e.number()).toList())
			.containsExactly("atend-b|" + GRUPO_B);
		String aviso = avisos.getFirst().text();
		assertThat(aviso).contains("Número: Maria - Suporte").contains("Última mensagem: \"preciso do suporte\"");
		assertThat(aviso).doesNotContain("segredo").doesNotContain("Maria A").doesNotContain("João");
		passarMinutos(25);
		assertThat(envios().stream().filter(e -> e.number().endsWith("@g.us")).map(e -> e.instancia() + "|" + e.number()).distinct().toList())
			.containsExactly("atend-b|" + GRUPO_B);
		assertThat(envios().stream().filter(e -> CLI_TEL.equals(e.number())).map(e -> e.instancia()).toList()).contains("atend-b");
	}

	// port: test_qa_spec07_alertas.py::test_qa_numero_sem_grupo_nao_usa_o_grupo_do_outro
	@Test
	void ca12_17_numero_sem_grupo_nao_usa_o_grupo_do_outro() {
		comGrupo(GRUPO_INTERNO, 10);
		ligar(numB, "ia_primeiro");
		empresa.responder("transferir", Map.of("motivo", MOTIVO));
		cicloEm("atend-b", numB, CLI, "oi", "Maria");
		passarMinutos(30);
		assertThat(envios().stream().filter(e -> e.number().endsWith("@g.us")).toList()).isEmpty();
	}

	static Stream<Arguments> motivos() {
		return Stream.of(Arguments.of(MOTIVO), Arguments.of("cliente xingou o atendente anterior 🤬"),
				Arguments.of("linha 1\nlinha 2\r\nlinha 3"), Arguments.of("x".repeat(1000)), Arguments.of("‮otivom‬ com RTL"));
	}

	// port: test_qa_spec07_alertas.py::test_qa_motivo_nunca_vai_ao_cliente
	@ParameterizedTest
	@MethodSource("motivos")
	void ca12_31_o_motivo_da_empresa_nunca_vai_ao_cliente_e_o_aviso_tem_cinco_linhas(String motivo) {
		comGrupo(60);
		long c = transferirPelaEmpresa(motivo);
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		nenhumMotivoAoCliente((String) linhaDe(c).get("motivo_transferencia"));
		assertThat(aoGrupo()).hasSize(1);
		var linhas = aoGrupo().getFirst().split("\n", -1);
		assertThat(linhas).hasSize(5);
		assertThat(linhas[3]).startsWith("Motivo: ");
		assertThat(linhas[3].length()).isLessThanOrEqualTo("Motivo: ".length() + 200);
	}

	// port: test_qa_spec07_alertas.py::test_qa_motivo_da_empresa_com_nome_de_automatica_aparece_como_veio
	@Test
	void ca12_32_motivo_da_empresa_com_nome_de_automatica_aparece_como_veio() {
		comGrupo(60);
		long c = transferirPelaEmpresa("erro_ia");
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoGrupo().getFirst()).contains("Motivo: erro_ia");
		assertThat(eventos(c).getLast().get("origem")).isEqualTo("ia");
		assertThat(transferencias.transferidaPeloSistema(c)).isFalse();
	}

	// port: test_qa_spec07_alertas.py::test_qa_limite_hora_nao_manda_nada_ao_cliente_e_avisa_uma_vez
	@Test
	void ca12_32_limite_hora_nao_manda_nada_ao_cliente_e_avisa_uma_vez() {
		comGrupo(10);
		ligar("ia_primeiro", "max_respostas_hora", 1);
		responderCom("um");
		cicloEm("atend-a", numA, CLI2, "oi", "Pedro");
		cicloEm("atend-a", numA, CLI, "oi", "Maria");
		long c = convA();
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("limite_hora");
		assertThat(enviadasAo(CLI)).isEmpty();
		mensagemECiclo("alô?");
		mensagemECiclo("alô??");
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(aoGrupo()).hasSize(1);
		nenhumMotivoAoCliente();
	}

	// --- reinício no meio: contagem persiste; aviso perdido é coberto pelos realertas ---

	// port: test_qa_spec07_alertas.py::test_qa_aviso_perdido_na_queda_os_realertas_cobrem_sem_duplicar
	@Test
	void ca12_18_aviso_perdido_na_queda_os_realertas_cobrem_sem_duplicar() {
		// o aviso que não saiu: a transferência acontece com o número ainda sem grupo e o grupo é configurado em seguida
		long c = transferirPelaEmpresa();
		assertThat(aoGrupo()).isEmpty();
		comGrupo(10);
		var vistos = passarMinutos(60);
		assertThat(vistos).hasSize(2);
		assertThat(vistos).allMatch(v -> v[1].startsWith("⏰"));
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(2);
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
	}

	// port: test_qa_spec07_alertas.py::test_qa_realerta_reinicio_entre_os_dois
	@Test
	void ca12_18_reinicio_entre_os_dois_realertas_o_segundo_so_sai_no_dobro_do_prazo() {
		comGrupo(10);
		long c = transferirPelaEmpresa();
		agendador.bater(agora());
		relogio.avancar(Duration.ofMinutes(10));
		assertThat(realertas.realertar()).isEqualTo(1);
		agendador.bater(agora());
		relogio.avancar(Duration.ofMinutes(3));
		agendador.recuperarInterrompidos();
		assertThat(realertas.realertar()).isZero();
		var vistos = passarMinutos(60);
		assertThat(vistos).hasSize(1);
		assertThat(minutosEntre((String) linhaDe(c).get("aguardando_humano_desde"), vistos.getFirst()[0])).isEqualTo(20.0);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(2);
	}

	// port: test_qa_spec07_alertas.py::test_qa_eco_do_realerta_ignorado
	@Test
	void ca12_18_o_eco_do_realerta_no_grupo_e_ignorado() {
		comGrupo(10);
		long c = transferirPelaEmpresa();
		var idDoRealerta = new AtomicReference<String>();
		aposEnvio(GRUPO_INTERNO, 1, idDoRealerta::set);
		relogio.avancar(Duration.ofMinutes(10));
		assertThat(realertas.realertar()).isEqualTo(1);
		String texto = aoGrupo().getLast();
		assertThat(idDoRealerta.get()).isNotNull();
		var antes = linhaDe(c);
		int eventosAntes = eventos(c).size();
		postar("atend-a", msg(GRUPO_INTERNO, idDoRealerta.get()).deMim().texto(texto).push("Eu"));
		aquietarAtendimento();
		assertThat(linhaDe(c)).isEqualTo(antes);
		assertThat(eventos(c)).hasSize(eventosAntes);
		assertThat(conversaId(numA, GRUPO_INTERNO)).isNull();
	}


	// port: test_spec07_transferencia_alertas.py::test_mensagens_do_grupo_interno_continuam_ignoradas
	@Test
	void ca12_17_as_mensagens_do_grupo_interno_continuam_ignoradas_depois_do_aviso() {
		comGrupo(60);
		long c = transferirPelaEmpresa();
		postar("atend-a", msg(GRUPO_INTERNO).participant("5542933330000@s.whatsapp.net").texto("eu pego esse"));
		postar("atend-a", msg(GRUPO_INTERNO).deMim().texto("#ia 5542999990001"));
		aquietarAtendimento();
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("aguardando_humano_desde")).isNotNull();
		assertThat(conversaId(numA, GRUPO_INTERNO)).isNull();
		assertThat(aoGrupo()).hasSize(1);
	}
}
