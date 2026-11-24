package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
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
 * Spec 11c, CA11c.11 (edições do dia a dia: spec 47 do Python), porte de {@code test_spec47_edicoes_central.py} (57 funções):
 * editar e excluir lançamento, editar pendência, criar conta fixa e comprar item. A Central é a {@code CentralFalsa}; o relógio
 * é 2026-10-12 10:00 em Brasília; os instantes usam fuso explícito. O corpo é conferido byte a byte (ordem do D9).
 */
@Timeout(300)
class CentralEdicoesTest extends BaseDaCentral11c {

	static final List<String> NOVAS_47 = List.of("central_lancamento_editar", "central_lancamento_excluir", "central_pendencia_editar",
			"central_conta_criar", "central_compra_comprar");

	static Map<String, Object> args47(String nome) {
		return args(nome);
	}

	static Arguments caso(String trecho, Object... pares) {
		return Arguments.of(entrada(pares), trecho);
	}

	static Stream<String> novas() {
		return NOVAS_47.stream();
	}

	// --- CA47.1 ---

	// port: test_spec47_edicoes_central.py::test_ca47_1_editar_lancamento_manda_so_o_informado_com_chave
	@Test
	void ca11c_11_editar_lancamento_manda_so_o_informado_com_chave() throws Exception {
		responderEscrita("Mercado 12/11: R$ 150,00 → R$ 152,30");
		String r = rodarComId("WA1", "central_lancamento_editar", "id", 12, "valor", "152,30");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("PATCH");
		assertThat(p.caminho()).isEqualTo(LANCAMENTO);
		assertThat(p.chave()).isEqualTo("WA1:1");
		assertThat(p.header("content-type")).isEqualTo("application/json");
		assertThat(p.texto()).isEqualTo(j("{'valor':'152.3'}"));
		assertThat(r).isEqualTo("Feito na Central: Mercado 12/11: R$ 150,00 → R$ 152,30. Chave (para central_desfazer): WA1:1");
	}

	// port: test_spec47_edicoes_central.py::test_ca47_1_todos_os_campos_validados
	@Test
	void ca11c_11_todos_os_campos_validados() throws Exception {
		rodar("central_lancamento_editar", "id", "12", "valor", " 1.234,56 ", "data", "2026-10-09", "competencia", "2026-10", "conta",
				" Mercado ", "descricao", " Feira ", "obs", "linha 1\nlinha 2", "formaPagamento", "Pix");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'valor':'1234.56','data':'2026-10-09','competencia':'2026-10','conta':'Mercado',"
				+ "'descricao':'Feira','obs':'linha 1\\nlinha 2','formaPagamento':'Pix'}"));
	}

	// port: test_spec47_edicoes_central.py::test_ca47_1_limpar_vira_null_explicito
	@Test
	void ca11c_11_limpar_vira_null_explicito() throws Exception {
		rodar("central_lancamento_editar", "id", 12, "limpar", List.of("obs", "formaPagamento", "obs"));
		assertThat(pedido(0).texto()).isEqualTo(j("{'obs':null,'formaPagamento':null}"));
		rodar("central_lancamento_editar", "id", 12, "descricao", "Feira", "limpar", List.of(), "obs", "");
		assertThat(pedido(1).texto()).isEqualTo(j("{'descricao':'Feira'}"));
	}

	static Stream<Arguments> editarLancamentoRecusas() {
		return Stream.of(caso("Id do lançamento inválido", "valor", "152,30"), caso("Id do lançamento inválido", "id", 0, "valor", "1"),
				caso("Id do lançamento inválido", "id", -3, "valor", "1"),
				caso("Id do lançamento inválido", "id", "12/../x", "valor", "1"),
				caso("Id do lançamento inválido", "id", true, "valor", "1"), caso("Id do lançamento inválido", "id", 1.5, "valor", "1"),
				caso("Nada a alterar", "id", 12), caso("Nada a alterar", "id", 12, "limpar", List.of()),
				caso("Nada a alterar", "id", 12, "valor", " "), caso("categoria ou conta", "id", 12, "categoria", "Lazer", "conta", "Mercado"),
				caso("em limpar e também com valor", "id", 12, "obs", "x", "limpar", List.of("obs")),
				caso("em limpar e também com valor", "id", 12, "formaPagamento", "Pix", "limpar", List.of("formaPagamento")),
				caso("só obs, formaPagamento", "id", 12, "limpar", List.of("descricao")),
				caso("limpar inválido", "id", 12, "limpar", List.of(1)),
				caso("o valor do lançamento deve ser maior que zero", "id", 12, "valor", "0"), caso("ambíguo", "id", 12, "valor", "1,234"),
				caso("Data inválida", "id", 12, "data", "2026-02-30"), caso("Competência inválida", "id", 12, "competencia", "2026-13"),
				caso("inventado", "id", 12, "valor", "1", "inventado", 1), caso("no máximo 200", "id", 12, "descricao", "x".repeat(201)),
				caso("no máximo 1000", "id", 12, "obs", "x".repeat(1001)));
	}

	// port: test_spec47_edicoes_central.py::test_ca47_1_recusa_local_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("editarLancamentoRecusas")
	void ca11c_11_editar_lancamento_recusa_local_nao_chama_a_central(Map<String, Object> args, String trecho) {
		recusaLocal("central_lancamento_editar", trecho, args);
	}

	// port: test_spec47_edicoes_central.py::test_ca47_1_nada_mudou_e_repassado_como_veio
	@Test
	void ca11c_11_nada_mudou_e_repassado_como_veio() throws Exception {
		responderJson(200, mapa("descricao", "Nada mudou: o lançamento já era assim."));
		String r = rodar("central_lancamento_editar", "id", 12, "valor", "150");
		assertThat(r).isEqualTo("Nada mudou: o lançamento já era assim.").doesNotContain("Feito").doesNotContain("Chave");
	}

	// --- CA47.2 ---

	// port: test_spec47_edicoes_central.py::test_ca47_2_excluir_manda_delete_sem_corpo_com_chave
	@Test
	void ca11c_11_excluir_manda_delete_sem_corpo_com_chave() throws Exception {
		responderEscrita("Excluído: Despesa R$ 152,30 em Mercado, 12/11");
		String r = rodarComId("WA2", "central_lancamento_excluir", "id", 12);
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("DELETE");
		assertThat(p.caminho()).isEqualTo(LANCAMENTO);
		assertThat(p.chave()).isEqualTo("WA2:1");
		assertThat(p.corpo()).isEmpty();
		assertThat(p.temHeader("content-type")).isFalse();
		assertThat(r).isEqualTo("Feito na Central: Excluído: Despesa R$ 152,30 em Mercado, 12/11. Chave (para central_desfazer): WA2:1");
	}

	static Stream<Object> idsInvalidos() {
		return Stream.of(null, 0, -1, "abc", "1; DROP", "../9", java.math.BigInteger.TWO.pow(63), 3.5);
	}

	// port: test_spec47_edicoes_central.py::test_ca47_2_id_invalido_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("idsInvalidos")
	void ca11c_11_id_invalido_nao_chama_a_central(Object id) {
		var e = recusa("central_lancamento_excluir", "id", id);
		assertThat(e.getMessage()).contains("Id do lançamento inválido");
		semPedidos();
	}

	// port: test_spec47_edicoes_central.py::test_ca47_2_id_como_texto_numerico_vira_inteiro_no_caminho
	@Test
	void ca11c_11_id_como_texto_numerico_vira_inteiro_no_caminho() throws Exception {
		rodar("central_lancamento_excluir", "id", " 12 ");
		assertThat(unicoPedido().caminho()).isEqualTo(LANCAMENTO);
	}

	// --- CA47.3 ---

	// port: test_spec47_edicoes_central.py::test_ca47_3_editar_pendencia_manda_os_campos_validados
	@Test
	void ca11c_11_editar_pendencia_manda_os_campos_validados() throws Exception {
		responderEscrita("Pendência Pagar IPVA: prazo 25/11 → 28/11");
		String r = rodarComId("WA3", "central_pendencia_editar", "id", 7, "titulo", " Pagar IPVA ", "observacao", "cota única", "prazo",
				"2026-11-28", "prioridade", "alta", "lembrarEm", "2026-10-22T08:00");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("PATCH");
		assertThat(p.caminho()).isEqualTo(PENDENCIA);
		assertThat(p.chave()).isEqualTo("WA3:1");
		assertThat(p.texto()).isEqualTo(j("{'titulo':'Pagar IPVA','observacao':'cota única','prazo':'2026-11-28','prioridade':'ALTA',"
				+ "'lembrarEm':'2026-10-22T08:00:00-03:00'}"));
		assertThat(r).startsWith("Feito na Central: Pendência Pagar IPVA: prazo 25/11 → 28/11.");
	}

	// port: test_spec47_edicoes_central.py::test_ca47_3_limpar_vira_null
	@Test
	void ca11c_11_pendencia_limpar_vira_null() throws Exception {
		rodar("central_pendencia_editar", "id", 7, "limpar", List.of("prazo", "lembrarEm", "observacao"));
		assertThat(unicoPedido().texto()).isEqualTo(j("{'prazo':null,'lembrarEm':null,'observacao':null}"));
	}

	static Stream<Arguments> editarPendenciaRecusas() {
		return Stream.of(caso("Id da pendência inválido", "titulo", "x"), caso("Id da pendência inválido", "id", 0, "titulo", "x"),
				caso("Nada a alterar", "id", 7), caso("até 200", "id", 7, "titulo", "x".repeat(201)),
				caso("numa linha", "id", 7, "titulo", "a\nb"), caso("Prioridade inválida", "id", 7, "prioridade", "URGENTE"),
				caso("Data inválida", "id", 7, "prazo", "28/11"), caso("Horário do lembrete inválido", "id", 7, "lembrarEm", "ontem"),
				caso("agora ou depois", "id", 7, "lembrarEm", "2026-10-11T09:00"),
				caso("em limpar e também com valor", "id", 7, "prazo", "2026-11-28", "limpar", List.of("prazo")),
				caso("só observacao, prazo, lembrarEm", "id", 7, "limpar", List.of("titulo")),
				caso("só observacao, prazo, lembrarEm", "id", 7, "limpar", List.of("prioridade")),
				caso("no máximo 1000", "id", 7, "observacao", "x".repeat(1001)),
				caso("lembrar_em", "id", 7, "lembrar_em", "2026-10-22T08:00"));
	}

	// port: test_spec47_edicoes_central.py::test_ca47_3_recusa_local_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("editarPendenciaRecusas")
	void ca11c_11_editar_pendencia_recusa_local_nao_chama_a_central(Map<String, Object> args, String trecho) {
		recusaLocal("central_pendencia_editar", trecho, args);
	}

	// port: test_spec47_edicoes_central.py::test_ca47_3_lembrete_com_fuso_sai_como_veio_e_nada_mudou_e_repassado
	@Test
	void ca11c_11_lembrete_com_fuso_sai_como_veio_e_nada_mudou_e_repassado() throws Exception {
		responderJson(200, mapa("descricao", "Nada mudou: a pendência já era assim."));
		String r = rodar("central_pendencia_editar", "id", 7, "lembrarEm", "2026-10-22 08:00:00-03:00");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'lembrarEm':'2026-10-22T08:00:00-03:00'}"));
		assertThat(r).isEqualTo("Nada mudou: a pendência já era assim.");
	}

	// --- CA47.4 ---

	// port: test_spec47_edicoes_central.py::test_ca47_4_criar_conta_manda_obrigatorios_e_padroes_preenchidos
	@Test
	void ca11c_11_criar_conta_manda_obrigatorios_e_padroes_preenchidos() throws Exception {
		responderEscrita("Conta Internet criada: R$ 119,90 por mês");
		String r = rodarComId("WA4", "central_conta_criar", "nome", " Internet ", "valor", "119,90", "categoria", "Moradia");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo(CONTAS);
		assertThat(p.chave()).isEqualTo("WA4:1");
		assertThat(p.texto()).isEqualTo(j("{'nome':'Internet','valor':'119.9','categoria':'Moradia','aPartirDe':'" + MES_ATUAL + "','recorrente':true}"));
		assertThat(r).isEqualTo("Feito na Central: Conta Internet criada: R$ 119,90 por mês. Chave (para central_desfazer): WA4:1");
	}

	// port: test_spec47_edicoes_central.py::test_ca47_4_opcionais_validados
	@Test
	void ca11c_11_opcionais_validados() throws Exception {
		rodar("central_conta_criar", "nome", "Curso", "valor", "2.300", "categoria", "Educação", "diaVencimento", "15", "aPartirDe", "2026-12",
				"ateMes", "2027-05", "recorrente", false);
		assertThat(unicoPedido().texto()).isEqualTo(j("{'nome':'Curso','valor':'2300','categoria':'Educação','diaVencimento':15,"
				+ "'aPartirDe':'2026-12','recorrente':false,'ateMes':'2027-05'}"));
	}

	static Stream<Arguments> criarContaRecusas() {
		return Stream.of(caso("nome da conta", "valor", "1", "categoria", "M"), caso("valor mensal", "nome", "I", "categoria", "M"),
				caso("categoria", "nome", "I", "valor", "1"),
				caso("o valor da conta deve ser maior que zero", "nome", "I", "valor", "0", "categoria", "M"),
				caso("o valor da conta deve ser maior que zero", "nome", "I", "valor", "-5", "categoria", "M"),
				caso("Dia de vencimento inválido", "nome", "I", "valor", "1", "categoria", "M", "diaVencimento", 0),
				caso("Dia de vencimento inválido", "nome", "I", "valor", "1", "categoria", "M", "diaVencimento", 32),
				caso("Competência inválida", "nome", "I", "valor", "1", "categoria", "M", "aPartirDe", "dezembro"),
				caso("Competência inválida", "nome", "I", "valor", "1", "categoria", "M", "ateMes", "2026-13"),
				caso("ateMes", "nome", "I", "valor", "1", "categoria", "M", "aPartirDe", "2026-12", "ateMes", "2026-11"),
				caso("Recorrente inválido", "nome", "I", "valor", "1", "categoria", "M", "recorrente", "sim"),
				caso("no máximo 100", "nome", "x".repeat(101), "valor", "1", "categoria", "M"),
				caso("no máximo 80", "nome", "I", "valor", "1", "categoria", "x".repeat(81)),
				caso("inventado", "nome", "I", "valor", "1", "categoria", "M", "inventado", 1));
	}

	// port: test_spec47_edicoes_central.py::test_ca47_4_recusa_local_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("criarContaRecusas")
	void ca11c_11_criar_conta_recusa_local_nao_chama_a_central(Map<String, Object> args, String trecho) {
		recusaLocal("central_conta_criar", trecho, args);
	}

	// port: test_spec47_edicoes_central.py::test_ca47_4_conta_existente_manda_usar_o_ajustar
	@Test
	void ca11c_11_conta_existente_manda_usar_o_ajustar() {
		responderJson(422, mapa("erro", "conta_existente", "mensagem", "Já existe a conta 'Internet'."));
		var e = recusa("central_conta_criar", args("central_conta_criar"));
		assertThat(e.getMessage()).isEqualTo("Já existe a conta 'Internet'. Para mudar o valor de uma conta que já existe, use central_conta_ajustar.");
	}

	// --- CA47.5 ---

	// port: test_spec47_edicoes_central.py::test_ca47_5_comprar_manda_valor_data_padrao_e_opcionais
	@Test
	void ca11c_11_comprar_manda_valor_data_padrao_e_opcionais() throws Exception {
		responderEscrita("Comprado: Geladeira por R$ 3.200,00");
		String r = rodarComId("WA5", "central_compra_comprar", "id", 3, "valorPago", "3.200", "loja", " Loja X ", "obs", "parcelado");
		var p = unicoPedido();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo(COMPRA);
		assertThat(p.chave()).isEqualTo("WA5:1");
		assertThat(p.texto()).isEqualTo(j("{'valorPago':'3200','dataCompra':'" + HOJE + "','loja':'Loja X','obs':'parcelado'}"));
		assertThat(r).isEqualTo("Feito na Central: Comprado: Geladeira por R$ 3.200,00. Chave (para central_desfazer): WA5:1");
	}

	// port: test_spec47_edicoes_central.py::test_ca47_5_data_e_gera_lancamento_informados
	@Test
	void ca11c_11_data_e_gera_lancamento_informados() throws Exception {
		rodar("central_compra_comprar", "id", 3, "valorPago", 152.3, "dataCompra", "2026-10-09", "geraLancamento", false);
		assertThat(unicoPedido().texto()).isEqualTo(j("{'valorPago':'152.3','dataCompra':'2026-10-09','geraLancamento':false}"));
	}

	static Stream<Arguments> comprarRecusas() {
		return Stream.of(caso("Id do item de compra inválido", "valorPago", "1"),
				caso("Id do item de compra inválido", "id", 0, "valorPago", "1"), caso("valor pago", "id", 3),
				caso("o valor pago deve ser maior que zero", "id", 3, "valorPago", "0"),
				caso("o valor pago deve ser maior que zero", "id", 3, "valorPago", "-1"),
				caso("Data inválida", "id", 3, "valorPago", "1", "dataCompra", "ontem"),
				caso("no máximo 80", "id", 3, "valorPago", "1", "loja", "x".repeat(81)),
				caso("no máximo 1000", "id", 3, "valorPago", "1", "obs", "x".repeat(1001)),
				caso("geraLancamento inválido", "id", 3, "valorPago", "1", "geraLancamento", "sim"),
				caso("inventado", "id", 3, "valorPago", "1", "inventado", 1));
	}

	// port: test_spec47_edicoes_central.py::test_ca47_5_recusa_local_nao_chama_a_central
	@ParameterizedTest
	@MethodSource("comprarRecusas")
	void ca11c_11_comprar_recusa_local_nao_chama_a_central(Map<String, Object> args, String trecho) {
		recusaLocal("central_compra_comprar", trecho, args);
	}

	// --- D5b: textos livres, valores e padrões ---

	static Stream<Object> textosComControle() {
		return Stream.of("a\u0000b", "a\u0007b", "\ud800a", "a\udc00", "a\u001b[0m", "a\tb\u0000");
	}

	// port: test_spec47_edicoes_central.py::test_d5b_texto_com_controle_ou_surrogate_solto_e_recusado
	@ParameterizedTest
	@MethodSource("textosComControle")
	void ca11c_11_texto_com_controle_ou_surrogate_solto_e_recusado(String texto) {
		var chamadas = new ArrayList<Arguments>();
		chamadas.add(Arguments.of("central_lancamento_editar", entrada("id", 12, "descricao", texto)));
		chamadas.add(Arguments.of("central_lancamento_editar", entrada("id", 12, "obs", texto)));
		chamadas.add(Arguments.of("central_lancamento_editar", entrada("id", 12, "categoria", texto)));
		chamadas.add(Arguments.of("central_lancamento_editar", entrada("id", 12, "formaPagamento", texto)));
		chamadas.add(Arguments.of("central_pendencia_editar", entrada("id", 7, "titulo", texto)));
		chamadas.add(Arguments.of("central_pendencia_editar", entrada("id", 7, "observacao", texto)));
		chamadas.add(Arguments.of("central_conta_criar", entrada("nome", texto, "valor", "1", "categoria", "M")));
		chamadas.add(Arguments.of("central_conta_criar", entrada("nome", "I", "valor", "1", "categoria", texto)));
		chamadas.add(Arguments.of("central_compra_comprar", entrada("id", 3, "valorPago", "1", "loja", texto)));
		chamadas.add(Arguments.of("central_compra_comprar", entrada("id", 3, "valorPago", "1", "obs", texto)));
		for (Arguments a : chamadas) {
			@SuppressWarnings("unchecked")
			var args = (Map<String, Object>) a.get()[1];
			var e = recusa((String) a.get()[0], args);
			assertThat(ehErroCentral(e)).as(a.get()[0] + " " + args).isTrue();
			assertThat(ehIncerto(e)).as(a.get()[0] + " " + args).isFalse();
		}
		semPedidos();
	}

	// port: test_spec47_edicoes_central.py::test_d5b_obs_aceita_quebra_de_linha_mas_descricao_nao
	@Test
	void ca11c_11_obs_aceita_quebra_de_linha_mas_descricao_nao() throws Exception {
		rodar("central_lancamento_editar", "id", 12, "obs", "a\nb\tc");
		assertThat(unicoPedido().texto()).isEqualTo(j("{'obs':'a\\nb\\tc'}"));
		assertThat(recusa("central_lancamento_editar", "id", 12, "descricao", "a\nb").getMessage()).contains("numa linha só");
	}

	// port: test_spec47_edicoes_central.py::test_d5b_limites_contam_unidades_utf16
	@Test
	void ca11c_11_limites_contam_unidades_utf16() throws Exception {
		assertThat(recusa("central_lancamento_editar", "id", 12, "descricao", "😀".repeat(101)).getMessage()).contains("no máximo 200");
		rodar("central_lancamento_editar", "id", 12, "descricao", "😀".repeat(100));
		assertThat(recusa("central_compra_comprar", "id", 3, "valorPago", "1", "loja", "😀".repeat(41)).getMessage()).contains("no máximo 80");
		rodar("central_compra_comprar", "id", 3, "valorPago", "1", "loja", "😀".repeat(40));
		assertThat(recusa("central_conta_criar", "nome", "😀".repeat(51), "valor", "1", "categoria", "M").getMessage())
				.contains("no máximo 100");
		rodar("central_conta_criar", "nome", "😀".repeat(50), "valor", "1", "categoria", "M");
		assertThat(central.pedidos()).hasSize(3);
	}

	static Stream<Arguments> camposDeValor() {
		return Stream.of(Arguments.of("central_lancamento_editar", "valor"), Arguments.of("central_compra_comprar", "valorPago"),
				Arguments.of("central_conta_criar", "valor"));
	}

	// port: test_spec47_edicoes_central.py::test_d5b_schema_do_valor_e_so_texto
	@ParameterizedTest
	@MethodSource("camposDeValor")
	void ca11c_11_schema_do_valor_e_so_texto(String nome, String campo) {
		JsonNode valor = propriedade(nome, campo);
		assertThat(valor.get("type").asString()).isEqualTo("string");
		assertThat(valor.get("description").asString()).contains("como o usuário escreveu");
	}

	static Stream<Arguments> zerosPorFerramenta() {
		return Stream.of(Arguments.of("central_lancamento_editar", entrada("id", 12, "valor", "0")),
				Arguments.of("central_compra_comprar", entrada("id", 3, "valorPago", "-1")),
				Arguments.of("central_conta_criar", entrada("nome", "I", "valor", "0", "categoria", "M")));
	}

	// port: test_spec47_edicoes_central.py::test_d5b_zero_ou_negativo_nao_cita_despesa_nem_receita
	@ParameterizedTest
	@MethodSource("zerosPorFerramenta")
	void ca11c_11_zero_ou_negativo_nao_cita_despesa_nem_receita(String nome, Map<String, Object> args) {
		var e = recusa(nome, args);
		assertThat(e.getMessage()).contains("maior que zero").doesNotContain("DESPESA").doesNotContain("RECEITA");
	}

	// port: test_spec47_edicoes_central.py::test_d5b_valor_normalizado_pelo_da_conta
	@ParameterizedTest
	@MethodSource("valoresNormalizados")
	void ca11c_11_valor_normalizado_pelo_da_conta(Object entrada, String esperado) throws Exception {
		rodar("central_lancamento_editar", "id", 12, "valor", entrada);
		assertThat(corpo(unicoPedido()).get("valor").asString()).isEqualTo(esperado);
	}

	static Stream<Arguments> valoresNormalizados() {
		return Stream.of(Arguments.of("2.300", "2300"), Arguments.of("152,30", "152.3"), Arguments.of(2300, "2300"),
				Arguments.of("R$ 1.234,56", "1234.56"));
	}

	// port: test_spec47_edicoes_central.py::test_d5b_padroes_da_central_vao_preenchidos_e_pedidos_equivalentes_reusam_a_chave
	@Test
	void ca11c_11_padroes_vao_preenchidos_e_pedidos_equivalentes_reusam_a_chave() {
		var n = new AtomicInteger();
		central.regra(p -> {
			int i = n.incrementAndGet();
			return i == 1 || i == 3 ? Resp.silencio() : escrita(p, "ok");
		});
		String m = mid("MEQ47");
		var saidas = emTurno(m, () -> exec("central_conta_criar", entrada("nome", "Internet", "valor", "119,90", "categoria", "Moradia")),
				() -> exec("central_conta_criar",
						entrada("nome", "Internet", "valor", "119.9", "categoria", "Moradia", "aPartirDe", MES_ATUAL, "recorrente", true)),
				() -> exec("central_compra_comprar", entrada("id", 3, "valorPago", "3200")),
				() -> exec("central_compra_comprar", entrada("id", 3, "valorPago", "3.200", "dataCompra", HOJE)));
		assertThat(ehIncerto((Exception) saidas.get(0))).isTrue();
		assertThat(ehIncerto((Exception) saidas.get(2))).isTrue();
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1", m + ":2", m + ":2");
		assertThat(pedido(0).texto()).isEqualTo(pedido(1).texto());
		assertThat(pedido(2).texto()).isEqualTo(pedido(3).texto());
	}

	// port: test_spec47_edicoes_central.py::test_d5b_mes_atual_e_hoje_vem_do_fuso_de_brasilia
	@Test
	void ca11c_11_mes_atual_e_hoje_vem_do_fuso_de_brasilia() throws Exception {
		relogio.definir(Instant.parse("2026-12-01T02:00:00Z")); // 23:00 de 30/11 em Brasília
		rodar("central_conta_criar", args("central_conta_criar"));
		rodar("central_compra_comprar", args("central_compra_comprar"));
		assertThat(corpo(pedido(0)).get("aPartirDe").asString()).isEqualTo("2026-11");
		assertThat(corpo(pedido(1)).get("dataCompra").asString()).isEqualTo("2026-11-30");
	}

	// port: test_spec47_edicoes_central.py::test_d5b_aviso_de_gravar_bate_com_o_resultado
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_11_aviso_de_gravar_bate_com_o_resultado(String nome) {
		String d = ferramenta(nome).get("description").asString();
		assertThat(d).contains("já estava feito, não repita").doesNotContain("já estava lançado");
	}

	// --- CA47.6 ---

	static Stream<Arguments> erros422() {
		var l = new ArrayList<Arguments>();
		for (String nome : NOVAS_47) {
			l.add(Arguments.of(nome, "lancamento_gerado", "Esse lançamento foi gerado pela Central."));
			l.add(Arguments.of(nome, "conta_existente", "Já existe a conta."));
			l.add(Arguments.of(nome, "item_ja_comprado", "O item já foi comprado."));
			l.add(Arguments.of(nome, "lista_sem_categoria", "A lista do item não tem categoria."));
		}
		return l.stream();
	}

	// port: test_spec47_edicoes_central.py::test_ca47_6_erros_da_central_devolvem_a_mensagem
	@ParameterizedTest
	@MethodSource("erros422")
	void ca11c_11_erros_da_central_devolvem_a_mensagem(String nome, String erro, String mensagem) {
		responderJson(422, mapa("erro", erro, "mensagem", mensagem));
		var e = recusa(nome, args(nome));
		assertThat(e.getMessage()).contains(mensagem);
		assertThat(ehIncerto(e)).isFalse();
	}

	// port: test_spec47_edicoes_central.py::test_ca47_6_mes_fechado_rn45_devolve_a_mensagem_e_o_codigo
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_11_mes_fechado_rn45_devolve_a_mensagem_e_o_codigo(String nome) {
		responderJson(422, mapa("erro", "regra_negocio", "codigo", "RN-45", "mensagem", "Mês fechado."));
		var e = recusa(nome, args(nome));
		assertThat(e.getMessage()).isEqualTo("Mês fechado. (código: RN-45)");
	}

	static Stream<Arguments> incertos() {
		var l = new ArrayList<Arguments>();
		for (String nome : NOVAS_47) {
			for (String falha : List.of("timeout", "5xx", "ilegivel", "queda")) {
				l.add(Arguments.of(nome, falha));
			}
		}
		return l.stream();
	}

	// port: test_spec47_edicoes_central.py::test_ca47_6_incerto_avisa_para_nao_repetir
	@ParameterizedTest
	@MethodSource("incertos")
	void ca11c_11_incerto_avisa_para_nao_repetir(String nome, String falha) {
		responderSempre(CentralContasTest.falha(falha));
		var e = recusa(nome, args(nome));
		assertThat(ehIncerto(e)).isTrue();
		assertThat(e.getMessage()).contains("pode ter sido gravado").contains("não repita sem conferir");
	}

	// port: test_spec47_edicoes_central.py::test_ca47_6_pelo_loop_o_erro_vira_tool_result_sem_excecao
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_11_pelo_laco_o_erro_vira_tool_result_sem_excecao(String nome) {
		responderJson(422, mapa("erro", "lancamento_gerado", "mensagem", "Recusado."));
		var res = rodarPelaConversa(DONO, mid("L47"), chamada(nome, args(nome)));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(ehErro(res.getFirst())).isTrue();
		assertThat(conteudo(res.getFirst())).contains("Recusado.");
	}

	// port: test_spec47_edicoes_central.py::test_ca47_6_404_de_id_inexistente_vira_erro_sem_excecao
	@Test
	void ca11c_11_404_de_id_inexistente_vira_erro_sem_excecao() {
		responderJson(404, mapa("erro", "nao_encontrado", "mensagem", "Não achei."));
		var res = rodarPelaConversa(DONO, mid("L404"), chamada("central_lancamento_excluir", entrada("id", 999)));
		assertThat(ehErro(res.getFirst())).isTrue();
		assertThat(conteudo(res.getFirst())).contains("Não achei.");
	}

	// --- CA47.7 ---

	// port: test_spec47_edicoes_central.py::test_ca47_7_replay_diz_que_ja_estava_feito
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_11_replay_diz_que_ja_estava_feito(String nome) throws Exception {
		responderSempre(Resp.json(200, mapa("descricao", "Feito antes", "chave", "K:1")).com("Idempotent-Replay", "true"));
		String r = rodar(nome, args(nome));
		assertThat(r).startsWith("Já estava feito na Central").contains("Feito antes").contains("Não repita");
	}

	// port: test_spec47_edicoes_central.py::test_ca47_7_chave_reutilizada_diz_que_ja_estava_feito
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_11_chave_reutilizada_diz_que_ja_estava_feito(String nome) throws Exception {
		responderJson(409, mapa("erro", "chave_reutilizada", "mensagem", "x", "original", mapa("descricao", "O original", "chave", "M47:1")));
		String r = rodar(nome, args(nome));
		assertThat(r).startsWith("Já estava feito na Central").contains("O original").contains("Não repita");
	}

	// port: test_spec47_edicoes_central.py::test_ca47_7_retentativa_identica_apos_timeout_reusa_a_chave
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_11_retentativa_identica_apos_timeout_reusa_a_chave(String nome) {
		timeoutNaPrimeira("ok");
		String m = mid("MTO47");
		var c = chamada(nome, args(nome));
		rodarPelaConversa(DONO, m, c, c);
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
	}

	// port: test_spec47_edicoes_central.py::test_ca47_7_patch_e_delete_no_mesmo_id_usam_chaves_diferentes
	@Test
	void ca11c_11_patch_e_delete_no_mesmo_id_usam_chaves_diferentes() {
		var n = new AtomicInteger();
		central.regra(p -> n.incrementAndGet() <= 2 ? Resp.silencio() : escrita(p, "ok"));
		var editar = chamada("central_lancamento_editar", entrada("id", 12, "valor", "10"));
		var excluir = chamada("central_lancamento_excluir", entrada("id", 12));
		rodarPelaConversa(DONO, mid("MPD47"), editar, excluir, editar, excluir);
		assertThat(central.pedidos().stream().map(p -> p.metodo()).toList()).containsExactly("PATCH", "DELETE", "PATCH", "DELETE");
		var k = central.chaves();
		assertThat(k.get(0)).isNotEqualTo(k.get(1));
		assertThat(k.get(0)).isEqualTo(k.get(2));
		assertThat(k.get(1)).isEqualTo(k.get(3));
	}

	// --- CA47.8 ---

	// port: test_spec47_edicoes_central.py::test_ca47_8_dono_no_principal_recebe_as_cinco
	@Test
	void ca11c_11_dono_no_principal_recebe_as_cinco() {
		rodarPelaConversa(DONO, mid("O47"), chamada("central_contas", entrada()));
		assertThat(oferecidas()).containsAll(NOVAS_47);
	}

	// port: test_spec47_edicoes_central.py::test_ca47_8_outras_conversas_nao_recebem_e_o_loop_recusa
	@ParameterizedTest
	@ValueSource(strings = {OUTRO, GRUPO_CENTRAL})
	void ca11c_11_outras_conversas_nao_recebem_e_o_laco_recusa(String jid) {
		var res = rodarPelaConversa(jid, mid("R47"), chamada("central_lancamento_excluir", args("central_lancamento_excluir")));
		assertThat(oferecidas()).doesNotContainAnyElementsOf(NOVAS_47);
		assertThat(recusadaSemOferecer(res.getFirst())).isTrue();
		semPedidos();
	}

	static Stream<Arguments> nomesEJids() {
		var l = new ArrayList<Arguments>();
		for (String nome : NOVAS_47) {
			for (String jid : List.of(OUTRO, GRUPO_CENTRAL, "")) {
				l.add(Arguments.of(nome, jid));
			}
		}
		return l.stream();
	}

	// port: test_spec47_edicoes_central.py::test_ca47_8_executor_recusa_com_conferir_antes_de_validar
	@ParameterizedTest
	@MethodSource("nomesEJids")
	void ca11c_11_executor_recusa_com_conferir_antes_de_validar(String nome, String jid) {
		assertThat(recusaEm(jid, nome, args(nome)).getMessage()).contains("conversa do dono");
		assertThat(recusaEm(jid, nome, entrada()).getMessage()).contains("conversa do dono");
		semPedidos();
	}

	// port: test_spec47_edicoes_central.py::test_ca47_8_sem_o_grupo_central_nao_ha_as_cinco
	@Test
	void ca11c_11_sem_o_grupo_central_nao_ha_as_cinco() {
		assertThat(oferecidasSemCentral()).doesNotContainAnyElementsOf(NOVAS_47);
	}

	// --- D2, D3, D8: descrições e schemas ---

	static Stream<Arguments> descricoesDoId() {
		return Stream.of(Arguments.of("central_lancamento_editar", "central_lancamentos"),
				Arguments.of("central_lancamento_excluir", "central_lancamentos"), Arguments.of("central_pendencia_editar", "central_pendencias"),
				Arguments.of("central_compra_comprar", "central_compras"));
	}

	// port: test_spec47_edicoes_central.py::test_d2_descricoes_mandam_achar_o_id_numa_consulta_e_nao_escolher_sozinho
	@ParameterizedTest
	@MethodSource("descricoesDoId")
	void ca11c_11_descricoes_mandam_achar_o_id_numa_consulta_e_nao_escolher_sozinho(String nome, String consulta) {
		String d = ferramenta(nome).get("description").asString();
		assertThat(d).contains(consulta).contains("SEMPRE").contains("escolh").contains("sozinho");
	}

	// port: test_spec47_edicoes_central.py::test_d2_gerado_nao_se_edita_e_as_consultas_citam_o_id
	@Test
	void ca11c_11_gerado_nao_se_edita_e_as_consultas_citam_o_id() {
		for (String nome : List.of("central_lancamento_editar", "central_lancamento_excluir", "central_lancamentos")) {
			assertThat(ferramenta(nome).get("description").asString()).as(nome).contains("gerado: true");
		}
		assertThat(ferramenta("central_lancamentos").get("description").asString()).contains("id");
		assertThat(ferramenta("central_compras").get("description").asString()).contains("id");
	}

	// port: test_spec47_edicoes_central.py::test_d3_limpar_tem_enum_por_ferramenta
	@Test
	void ca11c_11_limpar_tem_enum_por_ferramenta() {
		assertThat(propriedade("central_lancamento_editar", "limpar").get("items").get("enum").toString()).isEqualTo("[\"obs\",\"formaPagamento\"]");
		assertThat(propriedade("central_pendencia_editar", "limpar").get("items").get("enum").toString())
				.isEqualTo("[\"observacao\",\"prazo\",\"lembrarEm\"]");
	}

	// port: test_spec47_edicoes_central.py::test_d8_desfazer_cita_as_novas_operacoes
	@Test
	void ca11c_11_desfazer_cita_as_novas_operacoes() {
		String d = ferramenta("central_desfazer").get("description").asString();
		for (String trecho : List.of("edição de uma pendência", "criação de uma conta fixa", "edição de um lançamento",
				"exclusão de um lançamento", "id novo", "compra marcada")) {
			assertThat(d).as(trecho).contains(trecho);
		}
		assertThat(d).contains("conta fixa");
	}

	// port: test_spec47_edicoes_central.py::test_log_leva_o_rotulo_sem_id_nem_valores
	@Test
	void ca11c_19_log_leva_o_rotulo_sem_id_nem_valores() throws Exception {
		rodar("central_lancamento_editar", "id", 12, "valor", "152,30", "obs", "segredo do dono");
		rodar("central_lancamento_excluir", "id", 12);
		assertThat(log.tudo()).contains("Central PATCH /lancamentos/{id}: 200").contains("Central DELETE /lancamentos/{id}: 200");
		assertThat(log.tudo()).doesNotContain("/lancamentos/12").doesNotContain("152").doesNotContain("segredo do dono");
		assertThat(logCompleto.tudo()).doesNotContain("segredo do dono");
	}

	// --- Volta 1 ---

	// port: test_spec47_edicoes_central.py::test_v1_limpar_aceita_uma_string_so
	@Test
	void ca11c_11_limpar_aceita_uma_string_so() throws Exception {
		rodar("central_pendencia_editar", "id", 7, "limpar", "prazo");
		rodar("central_lancamento_editar", "id", 12, "limpar", " obs ");
		assertThat(pedido(0).texto()).isEqualTo(j("{'prazo':null}"));
		assertThat(pedido(1).texto()).isEqualTo(j("{'obs':null}"));
	}

	static Stream<Arguments> nadaMudou() {
		var l = new ArrayList<Arguments>();
		for (String d : List.of("Nada mudou: igual.", "nada mudou", "  NADA MUDOU.", "...Nada mudou", "- Nada mudou")) {
			l.add(Arguments.of(d, false));
			l.add(Arguments.of(d, true));
		}
		return l.stream();
	}

	// port: test_spec47_edicoes_central.py::test_v1_nada_mudou_tolerante_e_vale_em_replay
	@ParameterizedTest
	@MethodSource("nadaMudou")
	void ca11c_8_nada_mudou_tolerante_e_vale_em_replay(String descricao, boolean replay) throws Exception {
		responderSempre(Resp.json(200, mapa("descricao", descricao, "chave", "K")).com("Idempotent-Replay", String.valueOf(replay)));
		assertThat(rodar("central_lancamento_editar", "id", 12, "valor", "1")).isEqualTo(descricao.strip());
	}

	// port: test_spec47_edicoes_central.py::test_v1_resultado_da_conta_usa_o_texto_unico_de_ja_estava_feito
	@Test
	void ca11c_8_resultado_da_conta_usa_o_texto_unico_de_ja_estava_feito() throws Exception {
		responderSempre(Resp.json(200, mapa("descricao", "Luz ajustada", "chave", "K:1")).com("Idempotent-Replay", "true"));
		assertThat(rodar("central_conta_ajustar", "conta", "luz", "valor", "280"))
				.isEqualTo("Já estava feito na Central (repetição desta mesma mensagem): Luz ajustada. Chave: K:1. Não repita.");
	}

	static List<Map<String, Object>> lista(int n, int id0) {
		var l = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < n; i++) {
			l.add(mapa("id", id0 + i, "data", "2026-10-01", "descricao", "Item " + i, "valor", i * 1.5));
		}
		return l;
	}

	// port: test_spec47_edicoes_central.py::test_v1_lista_longa_corta_por_item_sem_truncar_id
	@ParameterizedTest
	@ValueSource(strings = {"itens", "pendentes"})
	void ca11c_15_lista_longa_corta_por_item_sem_truncar_id(String chave) throws Exception {
		var itens = lista(500, 1000);
		responderJson(200, mapa("texto", "T", chave, itens, "total", 500));
		String saida = rodar("central_lancamentos", "busca", "item", "ano", 2026);
		String resto = saida.split("\n\nDados: ", 2)[1];
		int corte = resto.lastIndexOf(" (");
		String dados = resto.substring(0, corte);
		String nota = resto.substring(corte + 2);
		JsonNode d = ServidorLoopback.JSON.readTree(dados);
		JsonNode mostrados = d.get(chave);
		assertThat(d.get("total").asInt()).isEqualTo(500);
		assertThat(mostrados.size()).isBetween(1, 499);
		for (int i = 0; i < mostrados.size(); i++) {
			assertThat(mostrados.get(i).get("id").asInt()).isEqualTo(1000 + i);
			assertThat(mostrados.get(i).get("descricao").asString()).isEqualTo("Item " + i);
		}
		assertThat(nota).isEqualTo((500 - mostrados.size()) + " itens não mostrados: refine a busca)");
		assertThat(dados.codePointCount(0, dados.length())).isLessThanOrEqualTo(6000);
		assertThat(saida).doesNotContain("cortado");
	}

	// port: test_spec47_edicoes_central.py::test_v1_lista_curta_nao_leva_nota
	@Test
	void ca11c_15_lista_curta_nao_leva_nota() throws Exception {
		responderJson(200, mapa("texto", "T", "itens", lista(3, 1000)));
		String saida = rodar("central_lancamentos", "busca", "item", "ano", 2026);
		assertThat(saida).doesNotContain("não mostrados").doesNotContain("cortado");
	}

	// port: test_spec47_edicoes_central.py::test_v1_varias_listas_dividem_a_folga_na_ordem
	@Test
	void ca11c_15_varias_listas_dividem_a_folga_na_ordem() throws Exception {
		var itens = lista(100, 1000);
		var pendentes = lista(100, 5000);
		responderJson(200, mapa("itens", itens, "pendentes", pendentes, "total", 200));
		String saida = rodar("central_lancamentos", "busca", "item", "ano", 2026);
		String resto = saida.split("Dados: ", 2)[1];
		int corte = resto.lastIndexOf(" (");
		JsonNode d = ServidorLoopback.JSON.readTree(resto.substring(0, corte));
		String nota = resto.substring(corte + 2);
		assertThat(d.get("total").asInt()).isEqualTo(200);
		int ni = d.get("itens").size();
		int np = d.get("pendentes").size();
		for (int i = 0; i < ni; i++) {
			assertThat(d.get("itens").get(i).get("id").asInt()).isEqualTo(1000 + i);
		}
		assertThat(ni + np).isLessThan(200);
		assertThat(nota).startsWith((200 - ni - np) + " itens não mostrados");
	}

	// port: test_spec47_edicoes_central.py::test_v1_hoje_congelado_no_turno_mesma_chave_apos_meia_noite
	@Test
	void ca11c_6_hoje_congelado_no_turno_mesma_chave_apos_meia_noite() {
		relogio.definir(Instant.parse("2026-11-01T02:59:59Z")); // 23:59:59 de 31/10 em Brasília
		var n = new AtomicInteger();
		central.regra(p -> n.incrementAndGet() == 1 ? Resp.silencio() : escrita(p, "ok"));
		String m = mid("MMN47");
		var saidas = emTurno(m, () -> exec("central_compra_comprar", entrada("id", 3, "valorPago", "3200")), () -> {
			relogio.definir(Instant.parse("2026-11-01T03:00:01Z")); // 00:00:01 de 01/11 em Brasília
			return exec("central_compra_comprar", entrada("id", 3, "valorPago", "3200"));
		}, () -> exec("central_conta_criar", args("central_conta_criar")), () -> exec("central_conta_ajustar", entrada("conta", "luz", "valor", "280")));
		assertThat(ehIncerto((Exception) saidas.getFirst())).isTrue();
		assertThat(central.chaves().subList(0, 2)).containsExactly(m + ":1", m + ":1");
		assertThat(pedido(0).texto()).isEqualTo(pedido(1).texto());
		assertThat(corpo(pedido(1)).get("dataCompra").asString()).isEqualTo("2026-10-31");
		assertThat(corpo(pedido(2)).get("aPartirDe").asString()).isEqualTo("2026-10");
		assertThat(corpo(pedido(3)).get("aPartirDe").asString()).isEqualTo("2026-10");
	}

	// port: test_spec47_edicoes_central.py::test_v1_texto_do_gerado_fala_de_holerite_ou_compra
	@Test
	void ca11c_16_texto_do_gerado_fala_de_holerite_ou_compra() {
		for (String nome : List.of("central_lancamento_editar", "central_lancamento_excluir", "central_lancamentos")) {
			String d = ferramenta(nome).get("description").asString();
			assertThat(d).as(nome).contains("holerite");
			String depois = d.split("gerado: true", 2)[1];
			assertThat(depois.substring(0, Math.min(80, depois.length()))).as(nome).doesNotContain("conta fixa");
		}
		assertThat(ferramenta("central_lancamento_editar").get("description").asString()).contains("desfazendo a compra");
	}

	// port: test_spec47_edicoes_central.py::test_v1_erro_lancamento_gerado_orienta_desfazer_a_compra
	@Test
	void ca11c_7_erro_lancamento_gerado_orienta_desfazer_a_compra() {
		responderJson(422, mapa("erro", "lancamento_gerado", "mensagem", "Gerado."));
		var e = recusa("central_lancamento_excluir", "id", 12);
		assertThat(e.getMessage()).isEqualTo("Gerado. Lançamento que veio do holerite ou de uma compra não se edita nem se exclui pelo "
				+ "WhatsApp; o de compra se corrige desfazendo a compra.");
	}

	// port: test_spec47_edicoes_central.py::test_v1_texto_do_id_das_pendencias_cita_editar
	@Test
	void ca11c_16_texto_do_id_das_pendencias_cita_editar() throws Exception {
		responderJson(200, mapa("texto", "T", "itens", List.of(mapa("id", 7, "texto", "IPVA"))));
		assertThat(rodar("central_pendencias")).contains("central_pendencia_editar");
		responderJson(200, mapa("texto", "R", "tarefas", mapa("itens", List.of(mapa("id", 7, "texto", "IPVA")))));
		assertThat(rodar("central_resumo")).contains("central_pendencia_editar");
	}

	// port: test_spec47_edicoes_central.py::test_v1_ca47_8_dono_por_outro_numero_do_bot_recusa
	@ParameterizedTest
	@MethodSource("novas")
	void ca11c_4_dono_por_outro_numero_do_bot_recusa(String nome) {
		var c2 = convNoNumero(numeroBeta(), DONO);
		var e = falha(nome, c2, args(nome));
		assertThat(e.getMessage()).contains("conversa do dono");
		semPedidos();
	}
}
