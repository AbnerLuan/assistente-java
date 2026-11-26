package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import br.com.confirmia.assistente.atendimento.infra.RepositorioDePedidos;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF3.2 a CAF3.5 e CAF3.13 (spec F3, F3a, D2, D3, D6 e D7), as tarefas do ATENDIMENTO com dois clientes: A (o da instalação) e B têm trabalho
 * vencido; uma volta de cada laço (chamada direto, numa thread sem cliente, como o laço de produção) trata os dois, cada um no seu cliente
 * ({@code tenant_id} lido como superusuário), sem mudar nada do outro. Substitui o "B intacto" do CAF2.17. A falha forçada só em A não impede o B
 * na mesma volta, o {@code ERROR} cita a tarefa e o id de A (sem dado dele) e, sem a falha, A é tratado na volta seguinte.
 */
@Timeout(240)
@ExtendWith(OutputCaptureExtension.class)
class TarefasEntreClientesTest extends BaseDoAgendador {

	private static final String ANTIGO = "2020-01-01T00:00:00";
	private static final String GRUPO_B = "120363000000000002@g.us";
	private static final long NUMERO_DE_B = 201;
	private static final long CONVERSA_DE_B = 201;
	private static final long CONVERSA_HUMANA_DE_B = 202;
	private static final long CONVERSA_ABERTA_DE_B = 203;

	@Autowired
	private TarefasDoAtendimento tarefas;
	@MockitoSpyBean
	private RepositorioDePedidos repositorioDePedidos;

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, telefone, criado_em) VALUES (" + NUMERO_DE_B
						+ ", 'atend-cliente-b', 'B', false, true, 'conectado', '5500000000031', now())",
				"INSERT INTO atendimento_config (numero_id, modo, grupo_interno_jid, alerta_sem_resposta_min, atualizado_em) VALUES (" + NUMERO_DE_B
						+ ", 'sombra', '" + GRUPO_B + "', 10, now())",
				// uma resposta vencida (com a mensagem do cliente)
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (" + CONVERSA_DE_B
						+ ", " + NUMERO_DE_B + ", '" + CLI + "', 'B', 'individual', 'MODULO', 'atendimento', true, now())",
				"INSERT INTO atendimento_conversa (conversa_id, estado, responder_em, atualizado_em) VALUES (" + CONVERSA_DE_B + ", 'ia', '" + ANTIGO
						+ "', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + CONVERSA_DE_B + ", '" + CLI + "', 'user', 'oi de B', '"
						+ ANTIGO + "')",
				// uma conversa esperando o atendente há muito tempo (o realerta vence)
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES ("
						+ CONVERSA_HUMANA_DE_B + ", " + NUMERO_DE_B + ", '" + CLI2 + "', 'B2', 'individual', 'MODULO', 'atendimento', true, now())",
				"INSERT INTO atendimento_conversa (conversa_id, estado, aguardando_humano_desde, alertas_enviados, motivo_transferencia, atualizado_em) VALUES ("
						+ CONVERSA_HUMANA_DE_B + ", 'humano', '" + ANTIGO + "', 0, 'cliente de B', now())");
		evo.instancia("atend-cliente-b", "open", "5500000000031@s.whatsapp.net");
	}

	/** Uma conversa de B com uma transferência automática no meio do envio, um pedido em aberto e um comando do colaborador em aberto. */
	private void semearAbertosDeB() {
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES ("
						+ CONVERSA_ABERTA_DE_B + ", " + NUMERO_DE_B + ", '" + CLI3 + "', 'B3', 'individual', 'MODULO', 'atendimento', true, now())",
				"INSERT INTO atendimento_conversa (conversa_id, estado, motivo_transferencia, atualizado_em) VALUES (" + CONVERSA_ABERTA_DE_B
						+ ", 'ia', 'enviando:limite_custo', now())",
				"INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em) VALUES ('ped-aberto-b', " + CONVERSA_DE_B + ", 'sombra', '"
						+ ANTIGO + "')",
				"INSERT INTO atendimento_comando (numero_id, wa_msg_id, jid, remetente, origem, tipo, id_pedido, criado_em) VALUES (" + NUMERO_DE_B
						+ ", 'cmd-b', '5500000000031@s.whatsapp.net', '5500000000031', 'corporativo', 'texto', 'idp-b', '" + ANTIGO + "')");
	}

	private void semearAbertosDeA() {
		long conversa = semearConversa(numA, CLI, "Maria", "ia");
		jdbc.sql("UPDATE atendimento_conversa SET motivo_transferencia = 'enviando:limite_custo' WHERE conversa_id = ?").param(conversa).update();
		semearPedido(conversa, "ped-aberto-a", "sombra", ANTIGO, null, null, null);
		jdbc.sql("INSERT INTO atendimento_comando (numero_id, wa_msg_id, jid, remetente, origem, tipo, id_pedido, criado_em) VALUES (?, 'cmd-a', ?, "
				+ "'5500000000021', 'corporativo', 'texto', 'idp-a', ?)").params(numA, A_JID, ANTIGO).update();
	}

	private String doBanco(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** O dublê do colaborador que lança no cliente A: a tarefa só lê as vencidas, então a falha vem da leitura. */
	private void falharNaLeituraDoClienteA() {
		Mockito.doAnswer(chamada -> {
			if (ContextoDoCliente.exigir().valor() == 1) {
				throw new IllegalStateException("falha forçada no cliente A");
			}
			return chamada.callRealMethod();
		}).when(repositorioDePedidos).vencidas(Mockito.anyString(), Mockito.anyInt());
	}

	private void transferenciaDeAEmEsperaHaMuito() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", 10);
		long c = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(c, "user", "quero falar com um atendente", agora());
		semearEvento(c, "transferencia", "ia", "humano", "ia", "{}", agora());
		aguardando(c, ANTIGO, "cliente de A", 0);
	}

	// --- CAF3.2: o agendador ---

	@Test
	void caf3_2_o_agendador_trata_a_resposta_vencida_de_a_e_a_de_b_cada_uma_no_seu_cliente() {
		ligarSombra();
		cliente("oi de A");
		vencer();
		int criadas = 0;
		for (int volta = 0; volta < 3; volta++) {
			criadas += ForaDoContexto.chamar(this::rodarAgendador);
		}
		assertThat(criadas).as("as duas conversas").isEqualTo(2);
		assertThat(empresa.conversas()).containsExactlyInAnyOrder(conversaId(numA, CLI), CONVERSA_DE_B);
		assertThat(doBanco("SELECT string_agg(conversa_id || ':' || tenant_id, ',' ORDER BY conversa_id) FROM atendimento_pedido"))
				.isEqualTo(conversaId(numA, CLI) + ":1," + CONVERSA_DE_B + ":2");
	}

	@Test
	void caf3_13_a_falha_do_cliente_a_no_agendador_nao_impede_o_b_e_a_volta_seguinte_trata_a(CapturedOutput saida) {
		ligarSombra();
		cliente("oi de A");
		vencer();
		falharNaLeituraDoClienteA();
		ForaDoContexto.chamar(this::rodarAgendador);
		assertThat(empresa.conversas()).as("B tratado na mesma volta, A não").containsExactly(CONVERSA_DE_B);
		assertThat(saida.getAll()).contains("Tarefa agendador: falha no cliente 1").doesNotContain("falha forçada no cliente");
		Mockito.reset(repositorioDePedidos);
		ForaDoContexto.chamar(this::rodarAgendador);
		assertThat(empresa.conversas()).as("sem a falha, A é tratado na volta seguinte").containsExactlyInAnyOrder(conversaId(numA, CLI), CONVERSA_DE_B);
	}

	// --- CAF3.3: os realertas ---

	@Test
	void caf3_3_o_realerta_sai_para_a_conversa_de_a_e_para_a_de_b_cada_um_pelo_grupo_do_proprio_cliente() {
		transferenciaDeAEmEsperaHaMuito();
		long c = conversaId(numA, CLI);
		int enviados = ForaDoContexto.chamar(agendador::realertarEmCadaCliente);
		assertThat(enviados).as("um realerta por cliente").isEqualTo(2);
		assertThat(envios().stream().map(e -> e.instancia() + ">" + e.number()).toList())
				.containsExactlyInAnyOrder("atend-a>" + GRUPO_INTERNO, "atend-cliente-b>" + GRUPO_B);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(1);
		assertThat(doBanco("SELECT alertas_enviados FROM atendimento_conversa WHERE conversa_id = " + CONVERSA_HUMANA_DE_B)).isEqualTo("1");
		assertThat(doBanco("SELECT tenant_id FROM atendimento_evento WHERE conversa_id = " + CONVERSA_HUMANA_DE_B + " AND tipo = 'aviso_equipe'"))
				.as("o evento no cliente certo").isEqualTo("2");
		assertThat(doBanco("SELECT string_agg(tenant_id::text, ',') FROM atendimento_evento WHERE conversa_id = " + c + " AND tipo = 'aviso_equipe'"))
				.isEqualTo("1");
	}

	@Test
	void caf3_13_a_falha_do_cliente_a_nos_realertas_nao_impede_o_b_e_a_volta_seguinte_trata_a(CapturedOutput saida) {
		transferenciaDeAEmEsperaHaMuito();
		long c = conversaId(numA, CLI);
		PostgresDeTeste.gatilho("falha_realerta_a", "BEFORE UPDATE", "atendimento_conversa",
				"NEW.tenant_id = 1 AND NEW.alertas_enviados > OLD.alertas_enviados", "falha forçada no cliente 1");
		assertThat(ForaDoContexto.chamar(agendador::realertarEmCadaCliente)).as("só o de B").isEqualTo(1);
		assertThat(envios().stream().map(e -> e.instancia()).toList()).containsExactly("atend-cliente-b");
		assertThat(saida.getAll()).contains("Tarefa realertas: falha no cliente 1").doesNotContain("falha forçada no cliente");
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isZero();
		PostgresDeTeste.removerGatilho("falha_realerta_a");
		assertThat(ForaDoContexto.chamar(agendador::realertarEmCadaCliente)).isEqualTo(1);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).as("sem a falha, A é tratado na volta seguinte").isEqualTo(1);
	}

	// --- CAF3.4: as recuperações da subida e o batimento ---

	@Test
	void caf3_4_a_recuperacao_trata_os_abertos_de_a_e_de_b_le_o_vivo_em_uma_vez_e_bate_uma_vez() {
		semearAbertosDeA();
		semearAbertosDeB();
		ForaDoContexto.executar(agendador::recuperarNaSubida);
		assertThat(doBanco("SELECT string_agg(pedido_id || ':' || tenant_id || ':' || coalesce(erro, ''), ',' ORDER BY pedido_id) FROM atendimento_pedido"))
				.isEqualTo("ped-aberto-a:1:interrompido,ped-aberto-b:2:interrompido");
		assertThat(doBanco(
				"SELECT string_agg(wa_msg_id || ':' || tenant_id || ':' || (concluido_em IS NOT NULL), ',' ORDER BY wa_msg_id) FROM atendimento_comando"))
				.as("os comandos em aberto dos dois foram concluídos").isEqualTo("cmd-a:1:true,cmd-b:2:true");
		assertThat(doBanco("SELECT string_agg(tenant_id || ':' || estado, ',' ORDER BY tenant_id) FROM atendimento_conversa "
				+ "WHERE estado = 'humano' AND motivo_transferencia = 'limite_custo'"))
				.as("as transferências automáticas no meio do envio foram aplicadas, cada uma no seu cliente").isEqualTo("1:humano,2:humano");
		verify(repositorioDePedidos, times(1)).batimento();
		verify(repositorioDePedidos, times(1)).gravarBatimento(Mockito.anyString());
	}

	@Test
	void caf3_4_o_aviso_das_transferencias_recuperadas_sai_para_cada_cliente_pelo_grupo_dele() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", 10);
		semearAbertosDeA();
		semearAbertosDeB();
		ForaDoContexto.executar(agendador::recuperarNaSubida);
		int avisadas = ForaDoContexto.chamar(agendador::avisarRecuperadas);
		assertThat(avisadas).isEqualTo(2);
		assertThat(envios().stream().map(e -> e.instancia() + ">" + e.number()).toList())
				.containsExactlyInAnyOrder("atend-a>" + GRUPO_INTERNO, "atend-cliente-b>" + GRUPO_B);
	}

	@Test
	void caf3_13_a_falha_do_cliente_a_na_recuperacao_nao_impede_o_b_nem_grava_o_batimento_e_a_volta_seguinte_trata_a(CapturedOutput saida) {
		semearAbertosDeA();
		semearAbertosDeB();
		PostgresDeTeste.gatilho("falha_recuperacao_a", "BEFORE UPDATE", "atendimento_pedido", "NEW.tenant_id = 1", "falha forçada no cliente 1");
		ForaDoContexto.executar(agendador::recuperarNaSubida);
		assertThat(doBanco("SELECT erro FROM atendimento_pedido WHERE pedido_id = 'ped-aberto-b'")).as("B tratado").isEqualTo("interrompido");
		assertThat(doBanco("SELECT erro IS NULL FROM atendimento_pedido WHERE pedido_id = 'ped-aberto-a'")).as("A não").isEqualTo("t");
		assertThat(saida.getAll()).contains("Tarefa recuperação do agendador: falha no cliente 1").doesNotContain("falha forçada no cliente");
		verify(repositorioDePedidos, Mockito.never()).gravarBatimento(Mockito.anyString());
		PostgresDeTeste.removerGatilho("falha_recuperacao_a");
		ForaDoContexto.executar(agendador::recuperarNaSubida);
		assertThat(doBanco("SELECT erro FROM atendimento_pedido WHERE pedido_id = 'ped-aberto-a'")).as("sem a falha, A é tratado na volta seguinte")
				.isEqualTo("interrompido");
	}

	@Test
	void caf3_4_o_batimento_do_ciclo_e_gravado_uma_vez_por_volta_e_nao_uma_por_cliente() {
		ForaDoContexto.executar(agendador::baterSePreciso);
		verify(repositorioDePedidos, times(1)).gravarBatimento(Mockito.anyString());
	}

	// --- CAF3.5: a configuração dos números na subida e a retenção ---

	@Test
	void caf3_5_a_subida_da_configuracao_dos_numeros_atende_os_dois_clientes() {
		PostgresDeTeste.compartilhado().semearComoDono(2, "DELETE FROM atendimento_config");
		jdbc.sql("DELETE FROM atendimento_config").update();
		ForaDoContexto.executar(tarefas::aoSubirEmCadaCliente);
		assertThat(doBanco("SELECT string_agg(numero_id || ':' || tenant_id, ',' ORDER BY numero_id) FROM atendimento_config WHERE numero_id IN (" + numA + ", "
				+ NUMERO_DE_B + ")")).isEqualTo(numA + ":1," + NUMERO_DE_B + ":2");
	}

	@Test
	void caf3_13_a_falha_do_cliente_a_na_configuracao_da_subida_nao_impede_o_b(CapturedOutput saida) {
		PostgresDeTeste.compartilhado().semearComoDono(2, "DELETE FROM atendimento_config");
		jdbc.sql("DELETE FROM atendimento_config").update();
		PostgresDeTeste.gatilho("falha_config_a", "BEFORE INSERT", "atendimento_config", "NEW.tenant_id = 1", "falha forçada no cliente 1");
		ForaDoContexto.executar(tarefas::aoSubirEmCadaCliente);
		assertThat(doBanco("SELECT string_agg(numero_id || ':' || tenant_id, ',' ORDER BY numero_id) FROM atendimento_config")).isEqualTo(NUMERO_DE_B + ":2");
		assertThat(saida.getAll()).contains("Tarefa configuração dos números na subida: falha no cliente 1").doesNotContain("falha forçada no cliente");
		PostgresDeTeste.removerGatilho("falha_config_a");
		ForaDoContexto.executar(tarefas::aoSubirEmCadaCliente);
		assertThat(doBanco("SELECT count(*) FROM atendimento_config WHERE tenant_id = 1")).as("A na volta seguinte").isNotEqualTo("0");
	}

	private void semearMensagensAntigasDeTodos() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(3, "INSERT INTO cliente (id, nome, situacao) VALUES (3, 'Suspenso', 'suspenso')");
		banco.semearComoDono(3,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (301, 'atend-suspenso', 'S', false, true, 'conectado', now())",
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, destino_tipo, destino_modulo, autorizada, criada_em) VALUES (301, 301, '" + CLI
						+ "', 'S', 'individual', 'MODULO', 'atendimento', true, now())",
				"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (301, 'ia', now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (301, '" + CLI + "', 'user', 'velha do suspenso', '" + ANTIGO
						+ "')");
		long c = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(c, "user", "velha de A", ANTIGO);
	}

	@Test
	void caf3_5_a_retencao_apaga_as_mensagens_velhas_de_a_de_b_e_do_cliente_suspenso() {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30));
		semearMensagensAntigasDeTodos();
		assertThat(doBanco("SELECT count(DISTINCT tenant_id) FROM mensagem WHERE criado_em = '" + ANTIGO + "'")).isEqualTo("3");
		ForaDoContexto.executar(() -> tarefas.expurgarEmCadaCliente(LocalDateTime.of(2026, 10, 16, 14, 30)));
		assertThat(doBanco("SELECT count(*) FROM mensagem WHERE criado_em = '" + ANTIGO + "'")).as("as dos três clientes foram apagadas").isEqualTo("0");
	}

	@Test
	void caf3_13_a_falha_do_cliente_a_na_retencao_nao_impede_o_b_nem_o_suspenso_e_a_volta_seguinte_trata_a(CapturedOutput saida) {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 14, 30));
		semearMensagensAntigasDeTodos();
		PostgresDeTeste.gatilho("falha_retencao_a", "BEFORE DELETE", "mensagem", "OLD.tenant_id = 1", "falha forçada no cliente 1");
		ForaDoContexto.executar(() -> tarefas.expurgarEmCadaCliente(LocalDateTime.of(2026, 10, 16, 14, 30)));
		assertThat(doBanco("SELECT string_agg(DISTINCT tenant_id::text, ',') FROM mensagem WHERE criado_em = '" + ANTIGO + "'")).isEqualTo("1");
		assertThat(saida.getAll()).contains("Tarefa retenção do atendimento: falha no cliente 1").doesNotContain("falha forçada no cliente");
		PostgresDeTeste.removerGatilho("falha_retencao_a");
		ForaDoContexto.executar(() -> tarefas.expurgarEmCadaCliente(LocalDateTime.of(2026, 10, 16, 14, 30)));
		assertThat(doBanco("SELECT count(*) FROM mensagem WHERE criado_em = '" + ANTIGO + "'")).isEqualTo("0");
	}
}
