package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA13.22: o fluxo ponta a ponta pelo agendador da 12b com o GatewayFalso (ia_primeiro, conferências durante a espera, transferir,
 * nao_responder, recibo silencioso, falha_ia, mensagem nova durante a espera) e, no síncrono, o mesmo fluxo da 12b contra a EmpresaFalsa.
 */
@Timeout(240)
class GatewayPeloAgendadorTest extends BaseDoGateway {

	@DynamicPropertySource
	static void ambiente(DynamicPropertyRegistry registro) {
		gateway(registro);
	}

	private static final String PADRAO = "Vou verificar os detalhes com atenção e já te retorno.";

	private void preparar() {
		ligar("ia_primeiro");
		cliente("Oi, quero saber do meu pedido");
		vencer();
	}

	/** Um ciclo: espera o recibo e roda a ação enquanto a tarefa espera o retorno. */
	private void ciclo(Consumer<String> aoReceberORecibo) {
		var tarefas = agendador.ciclo();
		String id = esperarIntegracoes(1);
		esperarRecibo(id);
		aoReceberORecibo.accept(id);
		esperar(tarefas);
	}

	private void retornar(String id, Object... pares) {
		var m = new java.util.HashMap<String, Object>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put((String) pares[i], pares[i + 1]);
		}
		try {
			enviarRetorno(id, m);
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	// port: test_spec28_gateway.py::test_ca28_5_10_responder_pelo_callback_sem_lock_nem_conexao_na_espera
	@Test
	void ca13_22_ia_primeiro_com_responder_envia_e_grava_os_campos_do_gateway_sem_lock_nem_conexao_na_espera() {
		preparar();
		var durante = new boolean[2];
		ciclo(id -> {
			durante[0] = locks.ocupado(numA, CLI);
			durante[1] = gwFalso.emCurso() > 0;
			retornar(id);
		});
		assertThat(durante).containsExactly(false, false);
		assertThat(enviadasAo(CLI)).containsExactly(GatewayFalso.TEXTO);
		var env = gwFalso.envelopes().getFirst();
		assertThat(env.get("modo")).isEqualTo("real");
		var p = pedidoUnico();
		assertThat(p.get("transporte")).isEqualTo("gateway");
		assertThat(p.get("provedor")).isEqualTo("empresa");
		assertThat(p.get("pedido_id")).isEqualTo(env.get("idPedido"));
		assertThat(p.get("gateway_status")).isEqualTo("ENVIADA_IA");
		assertThat(p.get("gateway_mensagem_id")).isEqualTo(GatewayFalso.mensagemId((String) env.get("idPedido")));
		assertThat(p.get("aceito_em")).isNotNull();
		assertThat(p.get("retorno_em")).isNotNull();
		assertThat(p.get("acao")).isEqualTo("responder");
		assertThat(num(p.get("enviadas"))).isEqualTo(1);
		assertThat(p.get("erro")).isNull();
		assertThat(p.get("descartada_motivo")).isNull();
		assertThat(contar("mensagem_enviada", "numero_id = ?", numA)).isEqualTo(1);
		assertThat(gwFalso.integracoes().getFirst().requisicao().header("authorization")).isEqualTo("Bearer " + GatewayFalso.PREFIXO_BEARER + "1");
	}

	static Stream<Arguments> conferencias() {
		return Stream.of(Arguments.of("atendente", "humano_assumiu"), Arguments.of("cliente", "cliente_mandou_mais"), Arguments.of("modo", "modo_mudou"),
				Arguments.of("silenciar", "estado_mudou"), Arguments.of("desativar", "numero_inativo"));
	}

	// port: test_spec28_gateway.py::test_ca28_10_conferencias_da_v1_descartam_o_retorno, test_ca28_10_modo_mudado_descarta, test_qa_spec28_ataques.py::test_ca28_10_outras_conferencias_da_v1_descartam_o_retorno
	@ParameterizedTest(name = "ca13_22_confere {0}")
	@MethodSource("conferencias")
	void ca13_22_o_que_muda_durante_a_espera_descarta_pelas_conferencias_da_12b(String acontece, String motivo) {
		preparar();
		ciclo(id -> {
			switch (acontece) {
				case "atendente" -> atendenteDiz("deixa comigo");
				case "cliente" -> clienteDiz("mais uma coisa");
				case "modo" -> ligar("sombra");
				case "silenciar" -> jdbc.sql("UPDATE atendimento_conversa SET estado = 'silenciada' WHERE conversa_id = ?").param(convA()).update();
				default -> jdbc.sql("UPDATE numero SET ativo = FALSE WHERE id = ?").param(numA).update();
			}
			aquietarAtendimento();
			retornar(id);
		});
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(pedidos().getFirst().get("descartada_motivo")).isEqualTo(motivo);
	}

	// port: test_qa_spec28_ataques.py::test_conversa_apagada_durante_a_espera_nada_sai
	@Test
	void ca13_22_conversa_apagada_durante_a_espera_nada_sai_e_nada_fica_registrado() {
		preparar();
		long c = convA();
		ciclo(id -> {
			jdbc.sql("DELETE FROM conversa WHERE id = ?").param(c).update();
			retornar(id);
		});
		assertThat(envios()).isEmpty();
		assertThat(esperas.registradas()).isZero();
	}

	// port: test_spec28_gateway.py::test_ca28_11_transferir_com_a_mensagem_do_cliente, test_ca28_11_transferir_sem_mensagem_usa_a_configurada, test_ca28_11_nao_responder_nada_sai_e_a_conversa_fica_com_a_ia
	@Test
	void ca13_22_transferir_usa_a_mensagem_cliente_ou_a_configurada_e_nao_responder_nao_envia_nada() {
		preparar();
		ciclo(id -> retornar(id, "acao", "transferir", "mensagens", GatewayFalso.APAGAR, "motivo", "cliente quer cancelar", "mensagemCliente",
				"Vou chamar alguém."));
		assertThat(enviadasAo(CLI)).containsExactly("Vou chamar alguém.");
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("humano");
		assertThat(linhaDe(convA()).get("motivo_transferencia")).isEqualTo("cliente quer cancelar");
		jdbc.sql("DELETE FROM atendimento_pedido").update();
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'ia', aguardando_humano_desde = NULL, motivo_transferencia = NULL WHERE conversa_id = ?")
				.param(convA()).update();
		cliente("de novo");
		vencer();
		gwFalso.zerar(); // o esperarIntegracoes(1) do ciclo conta só os pedidos novos
		ciclo(id -> retornar(id, "acao", "transferir", "mensagens", GatewayFalso.APAGAR, "motivo", "x"));
		assertThat(enviadasAo(CLI)).containsExactly("Vou chamar alguém.", PADRAO);
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'ia' WHERE conversa_id = ?").param(convA()).update();
		int antes = envios().size();
		cliente("e agora?");
		vencer();
		gwFalso.zerar();
		ciclo(id -> retornar(id, "acao", "nao_responder", "mensagens", GatewayFalso.APAGAR, "motivo", "dado sensível"));
		assertThat(envios()).hasSize(antes);
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("ia");
	}

	// port: test_spec28_gateway.py::test_ca28_16_sombra_pelo_gateway_so_registra, test_ca28_12_recibo_silencioso_no_sombra_so_registra
	@Test
	void ca13_22_no_sombra_o_gateway_so_registra_e_o_recibo_silencioso_nao_transfere() {
		ligarSombra();
		cliente("Oi");
		vencer();
		ciclo(id -> retornar(id));
		assertThat(gwFalso.envelopes().getFirst().get("modo")).isEqualTo("sombra");
		assertThat(envios()).isEmpty();
		assertThat(pedidoUnico().get("acao")).isEqualTo("responder");
		assertThat(pedidoUnico().get("transporte")).isEqualTo("gateway");
		jdbc.sql("DELETE FROM atendimento_pedido").update();
		cliente("de novo");
		vencer();
		gwFalso.statusRecibo = "NAO_ASSOCIADO";
		rodarAgendador();
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("ia");
		assertThat(pedidoUnico().get("motivo")).isEqualTo("nao_associado");
	}

	// port: test_spec28_gateway.py::test_ca28_12_recibo_silencioso_no_real, test_qa_spec28_ataques.py::test_ca28_12_recibo_silencioso_avisa_a_equipe_pelo_grupo_e_nada_ao_cliente
	@ParameterizedTest(name = "ca13_22_silencioso {0}")
	@ValueSource(strings = {"NAO_ASSOCIADO", "FALHA_CADASTRO"})
	void ca13_22_recibo_silencioso_no_real_avisa_a_equipe_sem_mensagem_ao_cliente(String status) {
		jdbc.sql("SELECT 1").query().listOfRows();
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		gwFalso.statusRecibo = status;
		preparar();
		rodarAgendador();
		String motivo = status.equals("NAO_ASSOCIADO") ? "nao_associado" : "falha_cadastro";
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(envios().stream().map(e -> e.number()).toList()).containsOnly(GRUPO_INTERNO);
		assertThat(linhaDe(convA()).get("estado")).isEqualTo("humano");
		assertThat(linhaDe(convA()).get("motivo_transferencia")).isEqualTo(motivo);
		var p = pedidoUnico();
		assertThat(p.get("acao")).isEqualTo("transferir");
		assertThat(p.get("erro")).isNull();
		assertThat(num(p.get("enviadas"))).isZero();
		assertThat(p.get("gateway_status")).isEqualTo(status);
	}

	// port: test_spec28_gateway.py::test_ca28_13_falha_ia_no_recibo_duas_vezes_transfere_com_erro_ia, test_qa_spec28_ataques.py::test_ca28_13_falha_ia_no_sombra_nao_transfere
	@Test
	void ca13_22_duas_falha_ia_seguidas_transferem_com_erro_ia_e_no_sombra_nao() {
		gwFalso.statusRecibo = "FALHA_IA";
		preparar();
		rodarAgendador();
		assertThat(pedidos().getFirst().get("erro")).isEqualTo("falha_ia");
		assertThat(enviadasAo(CLI)).isEmpty();
		cliente("alô?");
		vencer();
		rodarAgendador();
		assertThat(pedidos().stream().map(p -> p.get("erro")).toList()).containsExactly("falha_ia", "falha_ia");
		assertThat(enviadasAo(CLI)).containsExactly(PADRAO);
		assertThat(linhaDe(convA()).get("motivo_transferencia")).isEqualTo("erro_ia");
	}

	// port: test_qa_spec28_ataques.py::test_mensagem_nova_durante_a_espera_nao_abre_outro_pedido_e_o_retorno_velho_morre
	@Test
	void ca13_22_mensagem_nova_durante_a_espera_nao_abre_outro_pedido_e_o_retorno_velho_morre() {
		preparar();
		var velho = new String[1];
		ciclo(id -> {
			velho[0] = id;
			clienteDiz("mais uma coisa");
			aquietarAtendimento();
			vencer(60);
			assertThat(agendador.ciclo()).as("um pedido em aberto por conversa").isEmpty();
			assertThat(gwFalso.integracoes()).hasSize(1);
			retornar(id, "mensagens", List.of("resposta velha"));
		});
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(pedidos().getFirst().get("descartada_motivo")).isEqualTo("cliente_mandou_mais");
		var tarefas = agendador.ciclo();
		String novo = esperarIntegracoes(2);
		esperarRecibo(novo);
		assertThat(novo).isNotEqualTo(velho[0]);
		retornar(velho[0], "mensagens", List.of("resposta velha"));
		assertThat(esperas.mensagemIdDe(novo)).isNotNull();
		retornar(novo, "mensagens", List.of("resposta nova"));
		esperar(tarefas);
		assertThat(enviadasAo(CLI)).containsExactly("resposta nova");
		assertThat(pedidos()).hasSize(2);
	}

	// port: test_spec28_gateway.py::test_ca28_24_sem_numero_colaborador_nada_vai_ao_gateway
	@Test
	void ca13_9_sem_telefone_do_atendente_o_pedido_da_sem_numero_colaborador_sem_nenhum_pedido_ao_gateway() {
		jdbc.sql("UPDATE numero SET telefone = NULL WHERE id = ?").param(numA).update();
		evo.fetchVazio(true); // o canal real regravaria o telefone pelo ownerJid; o fake do Python não
		preparar();
		rodarAgendador();
		assertThat(pedidoUnico().get("erro")).isEqualTo("sem_numero_colaborador");
		assertThat(pedidoUnico().get("transporte")).isEqualTo("gateway");
		assertThat(gwFalso.requisicoes()).isEmpty();
		assertThat(envios()).isEmpty();
		var r = chamar(PedidosDaEmpresa.pedidoV1(PedidosDaEmpresa.novoId(), null, "real"));
		assertThat(r.erro()).isEqualTo("sem_numero_colaborador");
		assertThat(gwFalso.requisicoes()).isEmpty();
	}

	@SuppressWarnings("unused")
	private static final Map<String, String> NADA = Map.of();
}
