package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.JsonNode;

/**
 * Spec X, lote 2 (DXL2.1, DXL2.2, DXL2.4; CAXL2.1 a CAXL2.4): as seis etapas da ativação no {@code GET /api/cliente/painel} (quatro calculadas dos fatos, duas marcadas pela equipe pela rota
 * {@code PUT /api/equipe/clientes/{id}/ativacao/etapas/{etapa}}), o fim da lista quando a IA responde, a permissão da rota e o isolamento entre clientes. Sem rede, dados sintéticos.
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.painel-cliente.suporte-whatsapp=5500000000000"})
class AtivacaoDoClienteTest extends BaseDoSuporte {

	private static final List<String> ORDEM = List.of("cadastro_aprovado", "servicos_conferidos", "conversa_de_ativacao", "whatsapp_conectado",
			"primeira_semana_acompanhada", "ia_respondendo");

	private String tokenDeB;

	@BeforeEach
	void cenario() {
		tokenDeB = usuarioDoCliente(B, USUARIO_DE_B, "bia.b", Map.of("atendimento_indicadores", "ver", "cliente_config", "editar"));
	}

	private static String rota(long cliente, String etapa) {
		return "/api/equipe/clientes/" + cliente + "/ativacao/etapas/" + etapa;
	}

	private JsonNode painel(String token) {
		var r = obterFora("/api/cliente/painel", token);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	/** Os estados na ordem fixa das seis etapas. */
	private static List<String> estados(JsonNode painel) {
		var ativacao = painel.get("ativacao");
		assertThat(ativacao).as("a lista da ativação").isNotNull();
		var saida = new ArrayList<String>();
		for (int i = 0; i < ORDEM.size(); i++) {
			assertThat(ativacao.get(i).get("etapa").asString()).isEqualTo(ORDEM.get(i));
			saida.add(ativacao.get(i).get("estado").asString());
		}
		return saida;
	}

	private int marcar(long cliente, String etapa, String corpo) {
		return status(pedirFora("PUT", rota(cliente, etapa), tokenDoDonoDaEquipe(), corpo));
	}

	private static void numeroComModo(long cliente, long id, String status, String modo) {
		semear(cliente,
				"INSERT INTO numero (id, instancia, apelido, telefone, status, status_em, criado_em, principal) VALUES (" + id + ", 'inst-" + id
						+ "', 'Recepcao', '550000000"
						+ id + "', '" + status + "', now(), now(), true)",
				"INSERT INTO atendimento_config (numero_id, modo, atualizado_em) VALUES (" + id + ", '" + modo + "', now())");
	}

	@Test
	void caxl2_1_conta_aprovada_sem_whatsapp_tem_so_o_cadastro_feito() {
		assertThat(estados(painel(tokenDeB))).containsExactly("feito", "falta", "falta", "falta", "falta", "falta");
	}

	@Test
	void caxl2_2_a_equipe_marca_servicos_e_a_conversa_com_data_e_o_inicio_do_cliente_passa_a_mostrar() {
		assertThat(marcar(B, "servicos_conferidos", "{\"estado\":\"feito\"}")).isEqualTo(200);
		assertThat(marcar(B, "conversa_de_ativacao", "{\"estado\":\"andamento\",\"marcada_para\":\"2026-10-20T14:30:00-03:00\"}")).isEqualTo(200);
		var p = painel(tokenDeB);
		assertThat(estados(p)).containsExactly("feito", "feito", "andamento", "falta", "falta", "falta");
		assertThat(p.get("ativacao").get(2).get("marcada_para").asString()).startsWith("2026-10-20T17:30");
		assertThat(p.get("ativacao").get(1).has("marcada_para")).as("só a conversa tem data").isFalse();
		// repetir é idempotente; "falta" de volta zera a data
		assertThat(marcar(B, "conversa_de_ativacao", "{\"estado\":\"falta\"}")).isEqualTo(200);
		assertThat(estados(painel(tokenDeB))).containsExactly("feito", "feito", "falta", "falta", "falta", "falta");
		assertThat(comoSuperusuario("SELECT count(*) FROM ativacao_etapa WHERE tenant_id = " + B)).isEqualTo("2");
		assertThat(comoSuperusuario("SELECT atualizado_por FROM ativacao_etapa WHERE tenant_id = " + B + " AND etapa = 'servicos_conferidos'")).isEqualTo("1");
	}

	@Test
	void caxl2_2_marcar_a_conversa_como_feita_sem_data_nova_mantem_a_data_combinada() {
		assertThat(marcar(B, "conversa_de_ativacao", "{\"estado\":\"andamento\",\"marcada_para\":\"2026-10-20T14:30:00-03:00\"}")).isEqualTo(200);
		assertThat(marcar(B, "conversa_de_ativacao", "{\"estado\":\"feito\"}")).isEqualTo(200);
		var p = painel(tokenDeB);
		assertThat(p.get("ativacao").get(2).get("estado").asString()).isEqualTo("feito");
		assertThat(p.get("ativacao").get(2).get("marcada_para").asString()).startsWith("2026-10-20T17:30");
	}

	@Test
	void caxl2_3_numero_conectado_em_modo_acompanhado_e_depois_com_a_ia_respondendo_a_lista_some() {
		numeroComModo(B, 201, "conectado", "sombra");
		assertThat(estados(painel(tokenDeB))).containsExactly("feito", "falta", "falta", "feito", "andamento", "falta");
		semear(B, "UPDATE atendimento_config SET modo = 'ia_primeiro' WHERE numero_id = 201");
		var depois = painel(tokenDeB);
		assertThat(depois.has("ativacao")).as("a IA responde: o Início volta ao normal").isFalse();
	}

	@Test
	void caxl2_3_numero_desconectado_em_modo_acompanhado_nao_tem_o_whatsapp_feito() {
		numeroComModo(B, 202, "desconectado", "sombra");
		assertThat(estados(painel(tokenDeB))).containsExactly("feito", "falta", "falta", "falta", "andamento", "falta");
	}

	@Test
	void caxl2_3_conta_com_a_ia_respondendo_nao_volta_ao_estamos_configurando_se_o_numero_cair() {
		numeroComModo(B, 203, "desconectado", "ia_primeiro");
		assertThat(painel(tokenDeB).has("ativacao")).isFalse();
	}

	@Test
	void caxl2_4_a_rota_so_aceita_a_equipe_e_valida_o_corpo() {
		String corpo = "{\"estado\":\"feito\"}";
		var doCliente = pedirFora("PUT", rota(B, "servicos_conferidos"), tokenDeB, corpo);
		assertThat(status(doCliente)).isEqualTo(403);
		assertThat(status(pedirFora("PUT", rota(B, "servicos_conferidos"), null, corpo))).isEqualTo(401);
		String acesso = tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), B, "editar", "conferir a pedido do cliente"));
		assertThat(status(pedirFora("PUT", rota(B, "servicos_conferidos"), acesso, corpo))).isEqualTo(403);
		assertThat(marcar(B, "ia_respondendo", corpo)).as("só as duas manuais").isEqualTo(404);
		assertThat(marcar(B, "qualquer", corpo)).isEqualTo(404);
		assertThat(marcar(9999, "servicos_conferidos", corpo)).isEqualTo(404);
		assertThat(marcar(B, "servicos_conferidos", "{\"estado\":\"pronto\"}")).isEqualTo(422);
		assertThat(marcar(B, "servicos_conferidos", "{}")).isEqualTo(422);
		assertThat(marcar(B, "servicos_conferidos", "{\"estado\":\"feito\",\"extra\":1}")).isEqualTo(422);
		assertThat(marcar(B, "servicos_conferidos", "{\"estado\":\"feito\",\"marcada_para\":\"2026-10-20T14:30:00-03:00\"}")).as("data só da conversa")
				.isEqualTo(422);
		assertThat(marcar(B, "conversa_de_ativacao", "{\"estado\":\"andamento\",\"marcada_para\":\"amanhã\"}")).isEqualTo(422);
		assertThat(comoSuperusuario("SELECT count(*) FROM ativacao_etapa")).as("nada gravado pelas recusas").isEqualTo("0");
	}

	@Test
	void caxl2_4_a_etapa_de_um_cliente_nunca_aparece_no_painel_de_outro() {
		criarCliente(3, "Clinica Sintetica C", "ativo");
		String deC = usuarioDoCliente(3, 390, "caio.c", Map.of("atendimento_indicadores", "ver"));
		assertThat(marcar(B, "servicos_conferidos", "{\"estado\":\"feito\"}")).isEqualTo(200);
		assertThat(estados(painel(deC))).containsExactly("feito", "falta", "falta", "falta", "falta", "falta");
		assertThat(estados(painel(tokenDeB))).containsExactly("feito", "feito", "falta", "falta", "falta", "falta");
	}
}
