package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.central.CentralFalsa.Resp;
import tools.jackson.databind.JsonNode;

/**
 * Spec 11c, CA11c.10 (gastos fixos: spec 46 do Python), porte de {@code test_spec46_gastos_fixos.py} (31 funções). A Central é a
 * {@code CentralFalsa} no loopback; o relógio de teste é 2026-10-12 10:00 em Brasília (MES_ATUAL 2026-10) e os instantes com
 * fuso usam {@code Instant}. O corpo é conferido byte a byte (ordem fixa do D9).
 */
@Timeout(300)
class CentralContasTest extends BaseDaCentral11c {

	static final List<String> NOVAS_46 = List.of("central_contas", "central_conta_ajustar", "central_conta_encerrar");

	static Map<String, Object> args46(String nome) {
		return switch (nome) {
			case "central_contas" -> entrada("competencia", "2026-11");
			case "central_conta_ajustar" -> entrada("conta", "luz", "valor", "280");
			default -> entrada("conta", "academia", "aPartirDe", "2026-12");
		};
	}

	static Arguments caso(String trecho, Object... pares) {
		return Arguments.of(entrada(pares), trecho);
	}

	// --- CA46.1 ---

	// port: test_spec46_gastos_fixos.py::test_ca46_1_consulta_com_competencia_devolve_texto_e_dados
	@Test
	void ca11c_10_consulta_com_competencia_devolve_texto_e_dados() throws Exception {
		central.regra(p -> Resp.json(200, mapa("competencia", "2026-11", "texto", "Contas fixas de 11/2026: luz R$ 250,00", "contas",
				List.of(mapa("nome", "Luz", "valor", "250.00")))));
		String r = rodar("central_contas", "competencia", "2026-11");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.caminho()).isEqualTo(CONTAS);
		assertThat(p.params()).isEqualTo(Map.of("competencia", "2026-11"));
		assertThat(r).contains("Contas fixas de 11/2026: luz R$ 250,00").contains("\"Luz\"").contains("\n\nDados: ");
		assertThat(p.temHeader("idempotency-key")).isFalse();
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_1_sem_competencia_nao_manda_query
	@Test
	void ca11c_10_sem_competencia_nao_manda_query() throws Exception {
		rodar("central_contas");
		assertThat(unicoPedido().query()).isEmpty();
	}

	static Stream<Object> competenciasInvalidas() {
		return Stream.of("2026-13", "2026-1", "novembro", "2026-00", 202611, "2026-11-01");
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_1_competencia_invalida_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("competenciasInvalidas")
	void ca11c_10_competencia_invalida_nao_chama_a_central(Object valor) {
		var e = recusa("central_contas", "competencia", valor);
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(e.getMessage()).contains("Competência inválida");
		semPedidos();
	}

	// --- CA46.2 ---

	// port: test_spec46_gastos_fixos.py::test_ca46_2_ajuste_manda_os_campos_informados_e_os_padroes_com_chave
	@Test
	void ca11c_10_ajuste_manda_os_campos_informados_e_os_padroes_com_chave() throws Exception {
		responderEscrita("Luz em 11/2026: R$ 250,00 → R$ 280,00 (só este mês)");
		String r = rodarComId("WA1", "central_conta_ajustar", "conta", "luz", "valor", "280,50");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo(AJUSTAR);
		assertThat(p.chave()).isEqualTo("WA1:1");
		assertThat(p.texto()).isEqualTo(j("{'conta':'luz','valor':'280.5','aPartirDe':'" + MES_ATUAL + "','escopo':'DAQUI_EM_DIANTE'}"));
		assertThat(r).isEqualTo("Feito na Central: Luz em 11/2026: R$ 250,00 → R$ 280,00 (só este mês). Chave (para central_desfazer): WA1:1");
	}

	static Stream<Arguments> valoresNormalizados() {
		return Stream.of(Arguments.of("2.300", "2300"), Arguments.of("280,50", "280.5"), Arguments.of(2300, "2300"),
				Arguments.of("R$ 1.234,56", "1234.56"), Arguments.of("1.234.567", "1234567"), Arguments.of("0,5", "0.5"),
				Arguments.of(280.5, "280.5"));
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_2_valor_normalizado
	@ParameterizedTest
	@MethodSource("valoresNormalizados")
	void ca11c_10_valor_normalizado(Object entrada, String esperado) throws Exception {
		rodar("central_conta_ajustar", "conta", "aluguel", "valor", entrada);
		assertThat(corpo(unicoPedido()).get("valor").asString()).isEqualTo(esperado);
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_2_todos_os_campos_e_vazios_viram_os_padroes
	@Test
	void ca11c_10_todos_os_campos_e_vazios_viram_os_padroes() throws Exception {
		rodar("central_conta_ajustar", "conta", " cartão ", "diaVencimento", "10", "aPartirDe", "2026-12", "escopo", "daqui_em_diante", "valor",
				null);
		assertThat(pedido(0).texto()).isEqualTo(j("{'conta':'cartão','diaVencimento':10,'aPartirDe':'2026-12','escopo':'DAQUI_EM_DIANTE'}"));
		rodar("central_conta_ajustar", "conta", "luz", "valor", "280", "aPartirDe", "", "escopo", "  ");
		assertThat(pedido(1).texto()).isEqualTo(j("{'conta':'luz','valor':'280','aPartirDe':'" + MES_ATUAL + "','escopo':'DAQUI_EM_DIANTE'}"));
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_2_escopo_mes_so_com_valor
	@Test
	void ca11c_10_escopo_mes_so_com_valor() throws Exception {
		rodar("central_conta_ajustar", "conta", "luz", "valor", 280, "escopo", "MES", "aPartirDe", "2026-11");
		assertThat(corpo(unicoPedido()).get("escopo").asString()).isEqualTo("MES");
	}

	// --- CA46.3 ---

	static Stream<Arguments> validacoesLocais() {
		return Stream.of(caso("conta fixa pelo nome", "valor", "280"), caso("conta fixa pelo nome", "conta", "  ", "valor", "280"),
				caso("Nada a ajustar", "conta", "luz"), caso("Nada a ajustar", "conta", "luz", "valor", ""),
				caso("Dia de vencimento inválido", "conta", "luz", "diaVencimento", 0),
				caso("Dia de vencimento inválido", "conta", "luz", "diaVencimento", 32),
				caso("Dia de vencimento inválido", "conta", "luz", "diaVencimento", "dez"),
				caso("Escopo inválido", "conta", "luz", "valor", "280", "escopo", "SEMPRE"),
				caso("Competência inválida", "conta", "luz", "valor", "280", "aPartirDe", "dezembro"),
				caso("Competência inválida", "conta", "luz", "valor", "280", "aPartirDe", "2026-13"),
				caso("inventado", "conta", "luz", "valor", "280", "inventado", 1), caso("maior que zero", "conta", "luz", "valor", "-5"),
				caso("ambíguo", "conta", "luz", "valor", "1,234"),
				caso("dia de vencimento", "conta", "luz", "diaVencimento", 10, "escopo", "MES"),
				caso("Conta inválida", "conta", "x".repeat(101), "valor", "280"));
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_3_validacao_local_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("validacoesLocais")
	void ca11c_10_validacao_local_nao_chama_a_central(Map<String, Object> args, String trecho) {
		var e = recusa("central_conta_ajustar", args);
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(e.getMessage().toLowerCase()).contains(trecho.toLowerCase());
		semPedidos();
	}

	// --- CA46.4 ---

	// port: test_spec46_gastos_fixos.py::test_ca46_4_encerrar_manda_conta_e_mes_com_chave
	@Test
	void ca11c_10_encerrar_manda_conta_e_mes_com_chave() throws Exception {
		responderEscrita("Academia encerrada: último mês 11/2026");
		String r = rodarComId("WA2", "central_conta_encerrar", "conta", "academia", "aPartirDe", "2026-12");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo(ENCERRAR);
		assertThat(p.chave()).isEqualTo("WA2:1");
		assertThat(p.texto()).isEqualTo(j("{'conta':'academia','aPartirDe':'2026-12'}"));
		assertThat(r).isEqualTo("Feito na Central: Academia encerrada: último mês 11/2026. Chave (para central_desfazer): WA2:1");
	}

	static Stream<Arguments> encerrarRecusas() {
		return Stream.of(caso("aPartirDe", "conta", "academia"), caso("aPartirDe", "conta", "academia", "aPartirDe", " "),
				caso("conta fixa pelo nome", "aPartirDe", "2026-12"),
				caso("Competência inválida", "conta", "academia", "aPartirDe", "dezembro"),
				caso("valor", "conta", "academia", "aPartirDe", "2026-12", "valor", "1"));
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_4_encerrar_recusa_local
	@ParameterizedTest
	@MethodSource("encerrarRecusas")
	void ca11c_10_encerrar_recusa_local(Map<String, Object> args, String trecho) {
		var e = recusa("central_conta_encerrar", args);
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(e.getMessage()).contains(trecho);
		semPedidos();
	}

	@Test
	void ca11c_10_encerrar_sem_a_partir_de_tem_o_texto_de_central_py_1231() {
		var e = recusa("central_conta_encerrar", "conta", "academia");
		assertThat(e.getMessage()).isEqualTo("Informe aPartirDe (AAAA-MM): o primeiro mês sem a conta. Sem o mês dito, use o mês seguinte ao do "
				+ "carimbo da última mensagem.");
	}

	// --- CA46.5 ---

	// port: test_spec46_gastos_fixos.py::test_ca46_5_conta_desconhecida_devolve_sugestoes
	@ParameterizedTest
	@ValueSource(strings = { "central_conta_ajustar", "central_conta_encerrar" })
	void ca11c_10_conta_desconhecida_devolve_sugestoes(String nome) {
		responderJson(422, mapa("erro", "conta_desconhecida", "mensagem", "Não achei a conta 'lus'.", "sugestoes", List.of("Luz", "Água")));
		var e = recusa(nome, com(args46(nome), "conta", "lus"));
		assertThat(e.getMessage()).contains("Luz, Água").contains("Pergunte ao usuário");
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_5_regra_de_negocio_devolve_a_mensagem
	@ParameterizedTest
	@ValueSource(strings = { "RN-117", "RN-118", "RN-119", "RN-45" })
	void ca11c_10_regra_de_negocio_devolve_a_mensagem(String codigo) {
		responderJson(422, mapa("erro", "regra_negocio", "codigo", codigo, "mensagem", "Mês fechado, não dá para ajustar."));
		var e = recusa("central_conta_ajustar", "conta", "luz", "valor", "280");
		assertThat(e.getMessage()).isEqualTo("Mês fechado, não dá para ajustar. (código: " + codigo + ")");
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_5_outros_422_repassam_a_mensagem
	@ParameterizedTest
	@ValueSource(strings = { "ajuste_vazio", "valor_invalido", "competencia_invalida" })
	void ca11c_10_outros_422_repassam_a_mensagem(String erro) {
		responderJson(422, mapa("erro", erro, "mensagem", "Recusado: " + erro));
		var e = recusa("central_conta_ajustar", "conta", "luz", "valor", "280");
		assertThat(e.getMessage()).isEqualTo("Recusado: " + erro);
	}

	static Stream<Arguments> incertos() {
		var l = new java.util.ArrayList<Arguments>();
		for (String nome : List.of("central_conta_ajustar", "central_conta_encerrar")) {
			l.add(Arguments.of(nome, "timeout"));
			l.add(Arguments.of(nome, "5xx"));
			l.add(Arguments.of(nome, "ilegivel"));
		}
		return l.stream();
	}

	static Resp falha(String falha) {
		return switch (falha) {
			case "timeout" -> Resp.silencio();
			case "queda" -> Resp.fechar();
			case "5xx" -> Resp.json(503, mapa("mensagem", "fora"));
			default -> Resp.texto(200, "<html>manutenção</html>");
		};
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_5_incerto_avisa_para_nao_repetir
	@ParameterizedTest
	@MethodSource("incertos")
	void ca11c_10_incerto_avisa_para_nao_repetir(String nome, String falha) {
		responderSempre(falha(falha));
		var e = recusa(nome, args46(nome));
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).contains("pode ter sido gravado").contains("não repita sem conferir");
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_5_consulta_com_erro_vira_erro_central_e_404_e_aviso
	@Test
	void ca11c_10_consulta_com_erro_vira_erro_central_e_404_e_aviso() throws Exception {
		responderJson(500, mapa("mensagem", "falhou"));
		assertThat(recusa("central_contas").getMessage()).contains("falhou");
		responderJson(404, mapa());
		assertThat(rodar("central_contas")).contains("ainda não está disponível");
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_5_pelo_loop_o_erro_vira_tool_result_sem_excecao
	@Test
	void ca11c_10_pelo_laco_o_erro_vira_tool_result_sem_excecao() {
		responderJson(422, mapa("erro", "conta_desconhecida", "mensagem", "Sem essa conta.", "sugestoes", List.of("Luz")));
		var res = rodarPelaConversa(DONO, mid("L46"), chamada("central_conta_ajustar", entrada("conta", "lus", "valor", "280")));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(ehErro(res.getFirst())).isTrue();
		assertThat(conteudo(res.getFirst())).contains("Pergunte ao usuário");
	}

	// --- CA46.6 ---

	// port: test_spec46_gastos_fixos.py::test_ca46_6_replay_diz_que_ja_estava_feito
	@ParameterizedTest
	@ValueSource(strings = { "central_conta_ajustar", "central_conta_encerrar" })
	void ca11c_10_replay_diz_que_ja_estava_feito(String nome) throws Exception {
		responderSempre(Resp.json(200, mapa("descricao", "Luz ajustada", "chave", "K:1")).com("Idempotent-Replay", "true"));
		String r = rodar(nome, args46(nome));
		assertThat(r).contains("Já estava feito na Central").contains("Não repita").startsWith("Já");
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_6_chave_reutilizada_diz_que_ja_estava_feito
	@ParameterizedTest
	@ValueSource(strings = { "central_conta_ajustar", "central_conta_encerrar" })
	void ca11c_10_chave_reutilizada_diz_que_ja_estava_feito(String nome) throws Exception {
		responderJson(409, mapa("erro", "chave_reutilizada", "mensagem", "x", "original",
				mapa("descricao", "Luz: R$ 250,00 → R$ 280,00", "chave", "M46:1")));
		String r = rodar(nome, args46(nome));
		assertThat(r).contains("Já estava feito na Central").contains("Luz: R$ 250,00 → R$ 280,00").contains("Não repita");
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_6_retentativa_identica_apos_timeout_reusa_a_chave
	@Test
	void ca11c_10_retentativa_identica_apos_timeout_reusa_a_chave() {
		timeoutNaPrimeira("Luz ajustada");
		String m = mid("MTO46");
		var c = chamada("central_conta_ajustar", entrada("conta", "luz", "valor", "280"));
		rodarPelaConversa(DONO, m, c, c);
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
	}

	// --- CA46.7 ---

	// port: test_spec46_gastos_fixos.py::test_ca46_7_dono_no_principal_recebe_as_tres
	@Test
	void ca11c_10_dono_no_principal_recebe_as_tres() {
		rodarPelaConversa(DONO, mid("O46"), chamada("central_contas", entrada()));
		assertThat(oferecidas()).containsAll(NOVAS_46);
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_7_outras_conversas_nao_recebem_e_o_loop_recusa
	@ParameterizedTest
	@ValueSource(strings = { OUTRO, GRUPO_CENTRAL })
	void ca11c_10_outras_conversas_nao_recebem_e_o_laco_recusa(String jid) {
		var res = rodarPelaConversa(jid, mid("R46"), chamada("central_conta_ajustar", args46("central_conta_ajustar")));
		assertThat(oferecidas()).doesNotContainAnyElementsOf(NOVAS_46);
		assertThat(recusadaSemOferecer(res.getFirst())).as(conteudo(res.getFirst())).isTrue();
		semPedidos();
	}

	static Stream<Arguments> nomesEJids() {
		var l = new java.util.ArrayList<Arguments>();
		for (String nome : NOVAS_46) {
			for (String jid : List.of(OUTRO, GRUPO_CENTRAL, "")) {
				l.add(Arguments.of(nome, jid));
			}
		}
		return l.stream();
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_7_executor_recusa_com_conferir
	@ParameterizedTest
	@MethodSource("nomesEJids")
	void ca11c_10_executor_recusa_com_conferir(String nome, String jid) {
		var e = recusaEm(jid, nome, args46(nome));
		assertThat(e.getMessage()).contains("conversa do dono");
		semPedidos();
	}

	// port: test_spec46_gastos_fixos.py::test_ca46_7_sem_o_grupo_central_nao_ha_ferramentas_de_conta
	@Test
	void ca11c_10_sem_o_grupo_central_nao_ha_ferramentas_de_conta() {
		assertThat(oferecidasSemCentral()).doesNotContainAnyElementsOf(NOVAS_46);
	}

	// --- D7 ---

	// port: test_spec46_gastos_fixos.py::test_d7_desfazer_cita_conta_fixa
	@Test
	void ca11c_10_desfazer_cita_conta_fixa() {
		assertThat(ferramenta("central_desfazer").get("description").asString()).contains("conta fixa");
	}

	// --- Volta 2 do code-review ---

	static Stream<Object> contasComControle() {
		return Stream.of("luz\u0000", "lu\u0007z", "\ud800luz", "luz\udc00", "luz\u001b[0m");
	}

	// port: test_spec46_gastos_fixos.py::test_conta_com_controle_ou_surrogate_solto_e_recusada_localmente
	@ParameterizedTest
	@MethodSource("contasComControle")
	void ca11c_10_conta_com_controle_ou_surrogate_solto_e_recusada_localmente(String conta) {
		recusaLocal("central_conta_ajustar", entrada("conta", conta, "valor", "280"));
		recusaLocal("central_conta_encerrar", entrada("conta", conta, "aPartirDe", "2026-12"));
	}

	// port: test_spec46_gastos_fixos.py::test_limite_da_conta_conta_unidades_utf16
	@Test
	void ca11c_10_limite_da_conta_conta_unidades_utf16() throws Exception {
		var e = recusa("central_conta_ajustar", "conta", "😀".repeat(51), "valor", "280");
		assertThat(e.getMessage()).contains("até 100");
		rodar("central_conta_ajustar", "conta", "😀".repeat(50), "valor", "280");
		assertThat(central.pedidos()).hasSize(1);
	}

	// port: test_spec46_gastos_fixos.py::test_schema_do_valor_da_conta_e_so_texto
	@Test
	void ca11c_10_schema_do_valor_da_conta_e_so_texto() {
		JsonNode valor = propriedade("central_conta_ajustar", "valor");
		assertThat(valor.get("type").asString()).isEqualTo("string");
		assertThat(valor.get("description").asString()).contains("como o usuário escreveu");
	}

	static Stream<Object> zerosENegativos() {
		return Stream.of("0", "0,00", "-5", 0, -1, "R$ -10");
	}

	// port: test_spec46_gastos_fixos.py::test_valor_zero_ou_negativo_tem_mensagem_propria
	@ParameterizedTest
	@MethodSource("zerosENegativos")
	void ca11c_10_valor_zero_ou_negativo_tem_mensagem_propria(Object entrada) {
		var e = recusa("central_conta_ajustar", "conta", "luz", "valor", entrada);
		assertThat(e.getMessage()).contains("o valor da conta deve ser maior que zero").doesNotContain("DESPESA");
		semPedidos();
	}

	// port: test_spec46_gastos_fixos.py::test_pedidos_equivalentes_reusam_a_chave_depois_do_timeout
	@Test
	void ca11c_10_pedidos_equivalentes_reusam_a_chave_depois_do_timeout() {
		timeoutNaPrimeira("Luz ajustada");
		String m = mid("MEQ46");
		var saidas = emTurno(m, () -> exec("central_conta_ajustar", entrada("conta", "luz", "valor", "280")),
				() -> exec("central_conta_ajustar",
						entrada("conta", "luz", "valor", "280", "aPartirDe", MES_ATUAL, "escopo", "DAQUI_EM_DIANTE")));
		assertThat(saidas.getFirst()).isInstanceOf(Exception.class);
		assertThat(ehIncerto((Exception) saidas.getFirst())).isTrue();
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
		assertThat(pedido(0).texto()).isEqualTo(pedido(1).texto());
	}

	// port: test_spec46_gastos_fixos.py::test_mes_atual_vem_do_fuso_de_brasilia
	@Test
	void ca11c_10_mes_atual_vem_do_fuso_de_brasilia() throws Exception {
		relogio.definir(Instant.parse("2026-12-01T02:00:00Z")); // 23:00 de 30/11 em Brasília: ainda novembro
		rodar("central_conta_ajustar", "conta", "luz", "valor", "280");
		assertThat(corpo(unicoPedido()).get("aPartirDe").asString()).isEqualTo("2026-11");
	}

	// port: test_spec46_gastos_fixos.py::test_aviso_de_gravar_das_contas_bate_com_o_resultado
	@Test
	void ca11c_10_aviso_de_gravar_das_contas_bate_com_o_resultado() {
		for (String nome : List.of("central_conta_ajustar", "central_conta_encerrar")) {
			String d = ferramenta(nome).get("description").asString();
			assertThat(d).as(nome).contains("já estava feito, não repita").doesNotContain("já estava lançado");
		}
	}
}
