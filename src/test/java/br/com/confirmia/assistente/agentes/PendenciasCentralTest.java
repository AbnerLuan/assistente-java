package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.Supplier;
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
 * CA11b.2 (oferta e chave de idempotencia) e CA11b.5 (respostas) das quatro ferramentas de pendencia (D2), pela Central falsa do
 * loopback. Reaproveita a regra da 11a: a chave {@code <wa_msg_id>:<n>}, a retentativa depois de timeout e o 409/replay.
 *
 * <p>
 * Interface de producao esperada: executores {@code central_pendencia_*} e {@code central_pendencias} em
 * {@code CentralDoCerebro#executores()}; {@code CentralDoCerebro#ferramentas()} com as 21 definicoes, na ordem do Python.
 */
@Timeout(300)
class PendenciasCentralTest extends BaseDaRotina {

	static final List<String> NOVAS_PENDENCIA = List.of("central_pendencia_criar", "central_pendencias", "central_pendencia_concluir",
			"central_pendencia_reabrir");
	static final List<String> ESCRITAS_PENDENCIA = List.of("central_pendencia_criar", "central_pendencia_concluir",
			"central_pendencia_reabrir");
	static final List<String> NOMES_11B = List.of("central_revisao", "central_pendencia_criar", "central_pendencias",
			"central_pendencia_concluir", "central_pendencia_reabrir");

	static Map<String, Object> argsDe(String nome) {
		return switch (nome) {
			case "central_pendencia_criar" -> entrada("titulo", "Pagar IPVA");
			case "central_pendencia_concluir", "central_pendencia_reabrir" -> entrada("id", 7);
			case "central_revisao" -> entrada("competencia", "2026-09");
			default -> entrada();
		};
	}

	static Stream<String> novas() {
		return NOMES_11B.stream();
	}

	static Stream<String> escritas() {
		return ESCRITAS_PENDENCIA.stream();
	}

	static Stream<String> pendencias() {
		return NOVAS_PENDENCIA.stream();
	}

	// ------------------------------------------------------------------------------------------------ CA11b.2: oferta

	// port: test_ca19_1_quatro_ferramentas_registradas_com_executor, test_ca34_6_registrada_no_agente_com_executor_e_descricao
	@Test
	void ca11b_2_as_21_ferramentas_na_ordem_do_python_e_cada_uma_com_executor() {
		var nomes = new ArrayList<String>();
		centralDoCerebro.ferramentas().forEach(f -> nomes.add(f.path("name").asString()));
		var esperado = new ArrayList<>(NOMES);
		esperado.add("central_revisao");
		esperado.addAll(NOVAS_PENDENCIA);
		assertThat(nomes).containsExactlyElementsOf(esperado).hasSize(21).doesNotHaveDuplicates();
		assertThat(centralDoCerebro.executores().keySet()).containsAll(esperado);
	}

	// port: test_ca19_1_descricoes_com_exemplos_e_regra_do_id, test_ca34_6_registrada_no_agente_com_executor_e_descricao
	@Test
	void ca11b_2_descricoes_e_schemas_das_cinco_ferramentas_novas() {
		Map<String, JsonNode> por = new LinkedHashMap<>();
		centralDoCerebro.ferramentas().forEach(f -> por.put(f.path("name").asString(), f));
		assertThat(por.get("central_pendencia_criar").path("description").asString().toLowerCase()).contains("anota");
		assertThat(por.get("central_pendencias").path("description").asString().toLowerCase()).contains("o que tenho para fazer");
		for (String nome : List.of("central_pendencias", "central_pendencia_concluir", "central_pendencia_reabrir")) {
			String d = por.get(nome).path("description").asString();
			assertThat(d).as(nome).contains("id").contains("pergunte");
		}
		assertThat(por.get("central_pendencia_criar").path("input_schema").path("required").toString()).isEqualTo("[\"titulo\"]");
		for (String nome : List.of("central_pendencia_concluir", "central_pendencia_reabrir")) {
			assertThat(por.get(nome).path("input_schema").path("required").toString()).isEqualTo("[\"id\"]");
		}
		var revisao = por.get("central_revisao");
		String d = revisao.path("description").asString().toLowerCase();
		assertThat(d).contains("como foi setembro").contains("revisão do mês passado").contains("aaaa-mm").contains("último que já passou");
		var props = new ArrayList<String>();
		revisao.path("input_schema").path("properties").propertyNames().forEach(props::add);
		assertThat(props).containsExactly("competencia");
		var obrigatorios = revisao.path("input_schema").path("required");
		assertThat(obrigatorios.isMissingNode() || obrigatorios.isEmpty()).isTrue();
		var criar = new ArrayList<String>();
		por.get("central_pendencia_criar").path("input_schema").path("properties").propertyNames().forEach(criar::add);
		assertThat(criar).containsExactly("titulo", "observacao", "prazo", "prioridade", "lembrar_em");
	}

	// D12: o recurso central/ferramentas.json regravado pelo exportar_ferramentas_central.py com as 21
	@Test
	void ca11b_2_o_recurso_ferramentas_json_tem_as_21_na_ordem() {
		var url = Thread.currentThread().getContextClassLoader().getResource("central/ferramentas.json");
		assertThat(url).as("central/ferramentas.json no classpath (D12)").isNotNull();
		JsonNode arvore;
		try (var in = url.openStream()) {
			arvore = JSON.readTree(in);
		}
		catch (java.io.IOException erro) {
			throw new IllegalStateException(erro);
		}
		var nomes = new ArrayList<String>();
		arvore.forEach(f -> nomes.add(f.path("name").asString()));
		assertThat(nomes).hasSize(21);
		assertThat(nomes.subList(16, 21)).containsExactly("central_revisao", "central_pendencia_criar", "central_pendencias",
				"central_pendencia_concluir", "central_pendencia_reabrir");
	}

	// port: test_ca19_1_oferecidas_e_executadas_na_conversa_do_dono
	@Test
	void ca11b_2_oferecidas_e_executadas_na_conversa_do_dono() {
		var chamadas = NOVAS_PENDENCIA.stream().map(n -> chamada(n, argsDe(n))).toArray(Chamada[]::new);
		var res = rodarPelaConversa(DONO, mid("OFERTA"), chamadas);
		assertThat(oferecidas()).containsAll(NOMES_11B);
		assertThat(res).hasSize(4);
		res.forEach(r -> assertThat(ehErro(r)).as(conteudo(r)).isFalse());
		var vistos = central.pedidos().stream().map(p -> p.metodo() + " " + p.caminho()).toList();
		assertThat(vistos).containsExactly("POST " + PREFIXO + "/pendencias", "GET " + PREFIXO + "/pendencias",
				"POST " + PREFIXO + "/pendencias/7/concluir", "POST " + PREFIXO + "/pendencias/7/reabrir");
	}

	// port: test_ca19_1_fora_do_dono_nem_oferece_nem_executa, test_ca34_7_fora_do_dono_nem_oferece_nem_executa
	@ParameterizedTest
	@ValueSource(strings = { OUTRO, GRUPO_CENTRAL })
	void ca11b_2_fora_da_conversa_do_dono_nao_oferece_e_o_tool_use_nao_executa(String jid) {
		// o laco aceita no maximo 4 rodadas de ferramenta por mensagem: as quatro de pendencia numa, a revisao noutra
		var chamadas = NOVAS_PENDENCIA.stream().map(n -> chamada(n, argsDe(n))).toArray(Chamada[]::new);
		var res = rodarPelaConversa(jid, mid("FORA"), chamadas);
		assertThat(oferecidas()).doesNotContainAnyElementsOf(NOMES_11B);
		assertThat(res).hasSize(4);
		res.forEach(r -> assertThat(ehErro(r)).isTrue());
		var rev = rodarPelaConversa(jid, mid("FORA-REV"), chamada("central_revisao", argsDe("central_revisao")));
		assertThat(rev).hasSize(1);
		assertThat(ehErro(rev.getFirst())).isTrue();
		semPedidos();
	}

	// port: test_ca19_1_executor_direto_fora_do_dono_recusa_sem_rede, test_ca34_7_executor_fora_do_dono_recusa_sem_rede
	@ParameterizedTest
	@MethodSource("novas")
	void ca11b_2_executor_direto_fora_do_dono_recusa_sem_rede_nos_tres_casos(String nome) {
		long beta = numeroBeta();
		for (DadosDaConversa c : List.of(conv(OUTRO), conv(GRUPO_CENTRAL), convNoNumero(beta, DONO))) {
			assertThat(falha(nome, c, argsDe(nome)).getMessage()).as(nome + " em " + c.jid()).isEqualTo(CentralSoNoDonoTest.RECUSA);
			assertThat(centralDoCerebro.conversaPermitida(c)).isFalse();
		}
		semPedidos();
	}

	// port: test_ca19_1_recusa_fora_do_dono_vem_antes_da_validacao, test_ca34_7_recusa_da_conversa_vem_antes_da_validacao
	@ParameterizedTest
	@MethodSource("novas")
	void ca11b_2_a_recusa_da_conversa_vem_antes_da_validacao_do_argumento(String nome) {
		var invalido = switch (nome) {
			case "central_revisao" -> entrada("competencia", "lixo");
			case "central_pendencias" -> entrada("status", "lixo");
			case "central_pendencia_criar" -> entrada("titulo", "");
			default -> entrada("id", "abc");
		};
		assertThat(falha(nome, conv(OUTRO), invalido).getMessage()).isEqualTo(CentralSoNoDonoTest.RECUSA);
		semPedidos();
	}

	// ------------------------------------------------------------------------------------------------ CA11b.2: chave

	// port: test_ca19_1_chave_derivada_do_wa_msg_id_e_retentativa_nao_duplica
	@Test
	void ca11b_2_chave_derivada_do_wa_msg_id_e_a_reentrega_da_mesma_mensagem_nao_duplica() {
		central.simularRegistros(true);
		Passo criar = () -> exec("central_pendencia_criar", entrada("titulo", "Pagar IPVA", "prioridade", "alta"));
		Passo concluir = () -> exec("central_pendencia_concluir", entrada("id", 7));
		Passo reabrir = () -> exec("central_pendencia_reabrir", entrada("id", 7));
		String m = mid("3EB0AAAA");
		var r1 = emTurno(m, criar, concluir, reabrir);
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":2", m + ":3");
		// reentrega da mesma mensagem: as mesmas chaves, e a Central nao cria de novo
		var r2 = emTurno(m, criar, concluir, reabrir);
		assertThat(central.chaves().subList(3, 6)).containsExactly(m + ":1", m + ":2", m + ":3");
		assertThat(r1).allMatch(o -> o instanceof String);
		assertThat((String) r1.get(0)).startsWith("Criada na Central: ");
		assertThat((String) r2.get(0)).startsWith("Já estava feito na Central (repetição desta mesma mensagem): ");
		assertThat((String) r2.get(1)).startsWith("Já estava feito na Central (repetição desta mesma mensagem): ");
		// outra mensagem: chaves novas
		String m2 = mid("3EB0BBBB");
		emTurno(m2, criar);
		assertThat(ultimoPedido().chave()).isEqualTo(m2 + ":1");
	}

	// port: test_ca19_1_listar_nao_manda_chave_nem_consome_a_numeracao
	@Test
	void ca11b_2_listar_nao_manda_chave_nem_consome_a_numeracao() {
		String m = mid("MID1");
		emTurno(m, () -> exec("central_pendencias"), () -> exec("central_pendencia_criar", entrada("titulo", "X")));
		assertThat(pedido(0).temHeader("idempotency-key")).isFalse();
		assertThat(pedido(1).chave()).isEqualTo(m + ":1");
	}

	// port: test_ca19_1_timeout_e_nova_tentativa_no_mesmo_turno_reusa_a_chave
	@ParameterizedTest
	@MethodSource("escritas")
	void ca11b_2_timeout_e_nova_tentativa_no_mesmo_turno_reusa_a_chave(String nome) {
		central.roteiro(Resp.silencio());
		String m = mid("MSGTURNO");
		var saidas = emTurno(m, () -> exec(nome, argsDe(nome)), () -> exec(nome, argsDe(nome)));
		assertThat(saidas.get(0)).isInstanceOf(Exception.class);
		assertThat(ehIncerto((Throwable) saidas.get(0))).isTrue();
		assertThat(texto(saidas.get(0))).contains("pode ter sido gravado");
		assertThat(saidas.get(1)).isInstanceOf(String.class);
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":1");
	}

	// port: test_ca19_1_duas_mensagens_ao_mesmo_tempo_nao_misturam_as_chaves
	@Test
	void ca11b_2_duas_mensagens_ao_mesmo_tempo_nao_misturam_as_chaves() throws Exception {
		central.roteiro(Resp.json(200, Map.of("id", 1, "descricao", "A", "chave", "x")).aposDormir(300),
				Resp.json(200, Map.of("id", 2, "descricao", "B", "chave", "y")).aposDormir(300));
		String a = mid("WAMSG0");
		String b = mid("WAMSG1");
		var largada = new CountDownLatch(1);
		var fios = new ArrayList<Thread>();
		for (String m : List.of(a, b)) {
			fios.add(Thread.ofVirtual().start(() -> {
				try {
					largada.await();
				}
				catch (InterruptedException e) {
					return;
				}
				emTurno(m, () -> exec("central_pendencia_criar", entrada("titulo", "Pagar IPVA")));
			}));
		}
		largada.countDown();
		for (Thread t : fios) {
			t.join(20_000);
		}
		assertThat(central.chaves()).containsExactlyInAnyOrder(a + ":1", b + ":1");
	}

	// port: test_ca19_1_sem_mensagem_chave_aleatoria_mas_presente
	@Test
	void ca11b_2_sem_mensagem_a_chave_e_aleatoria_mas_presente() throws Exception {
		exec("central_pendencia_criar", entrada("titulo", "A"));
		exec("central_pendencia_criar", entrada("titulo", "A"));
		var chaves = central.chaves();
		assertThat(chaves).hasSize(2).doesNotContainNull();
		assertThat(chaves.get(0)).isNotEqualTo(chaves.get(1)).endsWith(":1");
		assertThat(chaves.get(1)).endsWith(":1");
	}

	// port: test_ca19_1_chave_reutilizada_409_devolve_o_original
	@Test
	void ca11b_2_409_chave_reutilizada_devolve_o_original_com_o_texto_exato() {
		central.roteiro(Resp.json(409, Map.of("erro", "chave_reutilizada", "mensagem", "Chave já usada", "original",
				Map.of("id", 41, "descricao", "Pendência Pagar IPVA", "chave", "M:1", "operacao", "PENDENCIA"))));
		var saidas = emTurno("M", () -> exec("central_pendencia_criar", entrada("titulo", "Pagar IPVA")));
		assertThat(saidas.get(0)).isEqualTo("Já estava feito na Central (esta mensagem já tinha sido processada): "
				+ "Pendência Pagar IPVA. Chave: M:1. Não repita.");
	}

	// o mesmo, com a falsa que simula a RN-91: outro corpo na mesma mensagem e na mesma chave
	@Test
	void ca11b_2_409_da_central_que_simula_a_rn91_quando_o_corpo_muda_com_a_mesma_chave() {
		central.simularRegistros(true);
		String m = mid("RN91");
		emTurno(m, () -> exec("central_pendencia_criar", entrada("titulo", "A")));
		var saidas = emTurno(m, () -> exec("central_pendencia_criar", entrada("titulo", "B")));
		assertThat(saidas.get(0)).isEqualTo("Já estava feito na Central (esta mensagem já tinha sido processada): "
				+ "Registro 1 de /pendencias. Chave: " + m + ":1. Não repita.");
	}

	// ----------------------------------------------------------------------------------------------- CA11b.5: criar

	// port: test_criar_sucesso_resposta_com_descricao_id_e_chave
	@Test
	void ca11b_5_a_criacao_devolve_descricao_id_e_chave_e_manda_o_pedido_certo() throws Exception {
		central.roteiro(Resp.json(200, Map.of("id", 42, "operacao", "PENDENCIA", "dryRun", false, "chave", "3EB0X:1", "descricao",
				"Pendência Pagar IPVA (vence sexta, alta), lembrete 22/10 08:00")));
		String saida = exec("central_pendencia_criar", entrada("titulo", "Pagar IPVA"));
		assertThat(saida).isEqualTo("Criada na Central: Pendência Pagar IPVA (vence sexta, alta), lembrete 22/10 08:00. "
				+ "Id da pendência: 42. Chave (para central_desfazer): 3EB0X:1");
		var p = primeiroPedido();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.alvo()).isEqualTo(PREFIXO + "/pendencias");
		assertThat(p.header("authorization")).isEqualTo("Bearer " + TOKEN);
		assertThat(p.header("content-type")).startsWith("application/json");
		assertThat(p.json().toString()).isEqualTo("{\"titulo\":\"Pagar IPVA\"}");
	}

	@Test
	void ca11b_5_a_resposta_sem_id_inteiro_e_sem_descricao_usa_os_textos_de_reserva() throws Exception {
		central.roteiro(Resp.json(200, Map.of("id", "x", "chave", "K:1")), Resp.json(200, Map.of("id", true, "chave", "K:2")),
				Resp.json(200, Map.of("id", 9, "chave", "K:3", "descricao", "  ")));
		assertThat(exec("central_pendencia_criar", entrada("titulo", "A"))).isEqualTo("Criada na Central: pendência. "
				+ "Chave (para central_desfazer): K:1");
		assertThat(exec("central_pendencia_criar", entrada("titulo", "A"))).isEqualTo("Criada na Central: pendência. "
				+ "Chave (para central_desfazer): K:2");
		assertThat(exec("central_pendencia_criar", entrada("titulo", "A"))).isEqualTo("Criada na Central: pendência. Id da pendência: 9. "
				+ "Chave (para central_desfazer): K:3");
	}

	// port: test_criar_corpo_completo_normalizado
	@Test
	void ca11b_5_o_corpo_completo_vai_normalizado_na_ordem_do_python() throws Exception {
		exec("central_pendencia_criar", entrada("titulo", "  Pagar IPVA 🚗 ação  ", "observacao", "  cota única  ", "prazo",
				" 2036-10-24 ", "prioridade", "alta", "lembrar_em", "2036-10-22T08:00"));
		JsonNode corpo = primeiroPedido().json();
		var campos = new ArrayList<String>();
		corpo.propertyNames().forEach(campos::add);
		assertThat(campos).containsExactly("titulo", "observacao", "prazo", "prioridade", "lembrarEm");
		assertThat(corpo.get("titulo").asString()).isEqualTo("Pagar IPVA 🚗 ação");
		assertThat(corpo.get("observacao").asString()).isEqualTo("cota única");
		assertThat(corpo.get("prazo").asString()).isEqualTo("2036-10-24");
		assertThat(corpo.get("prioridade").asString()).isEqualTo("ALTA");
		assertThat(corpo.get("lembrarEm").asString()).isEqualTo("2036-10-22T08:00:00-03:00");
	}

	// port: test_concluir_reabrir_sem_corpo_com_chave
	@ParameterizedTest
	@ValueSource(strings = { "concluir", "reabrir" })
	void ca11b_5_concluir_e_reabrir_sem_corpo_com_chave_e_a_saida_feito_na_central(String acao) {
		central.simularRegistros(true);
		String m = mid("ACAO");
		var saidas = emTurno(m, () -> exec("central_pendencia_" + acao, entrada("id", "7")));
		var p = primeiroPedido();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo(PREFIXO + "/pendencias/7/" + acao);
		assertThat(p.corpo()).isEmpty();
		assertThat(p.temHeader("content-type")).isFalse();
		assertThat(p.chave()).isEqualTo(m + ":1");
		assertThat(saidas.get(0)).isEqualTo("Feito na Central: Registro 1 de /pendencias/7/" + acao + ". Id da pendência: 1. "
				+ "Chave (para central_desfazer): " + m + ":1");
	}

	// a assinatura do concluir e caminho + "null" (central.py:396): o retry no turno reusa a chave; outro id nao
	@Test
	void ca11b_5_concluir_ids_diferentes_no_mesmo_turno_usam_chaves_diferentes_e_o_retry_do_mesmo_id_reusa() {
		central.roteiro(Resp.silencio());
		String m = mid("ASS");
		emTurno(m, () -> exec("central_pendencia_concluir", entrada("id", 7)), () -> exec("central_pendencia_concluir", entrada("id", 8)),
				() -> exec("central_pendencia_concluir", entrada("id", 7)));
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":2", m + ":1");
	}

	// port: test_concluir_ja_concluida_repassa_a_descricao
	@Test
	void ca11b_5_concluir_ja_concluida_repassa_a_descricao() throws Exception {
		central.roteiro(Resp.json(200, Map.of("id", 7, "operacao", "PENDENCIA_CONCLUIR", "descricao", "Já estava concluída: Pagar IPVA",
				"chave", "K:1")));
		assertThat(exec("central_pendencia_concluir", entrada("id", 7))).contains("Já estava concluída: Pagar IPVA");
	}

	static Stream<Arguments> operacoes() {
		var l = new ArrayList<Arguments>();
		for (String nome : ESCRITAS_PENDENCIA) {
			for (Object op : new Object[] { "PENDENCIA", "PENDENCIA_CONCLUIR", "PENDENCIA_REABRIR", "ALGO_QUE_AINDA_NAO_EXISTE", 42,
					"" }) {
				l.add(Arguments.of(nome, op));
			}
			l.add(Arguments.of(nome, null));
		}
		return l.stream();
	}

	// port: test_ca19_9_operacao_desconhecida_e_aceita
	@ParameterizedTest
	@MethodSource("operacoes")
	void ca11b_5_operacao_desconhecida_e_aceita(String nome, Object operacao) throws Exception {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("id", 41);
		corpo.put("operacao", operacao);
		corpo.put("descricao", "Algo");
		corpo.put("chave", "K:1");
		central.roteiro(Resp.json(200, corpo));
		assertThat(exec(nome, argsDe(nome)))
			.matches("(Feito|Criada) na Central: Algo\\. Id da pendência: 41\\. Chave \\(para central_desfazer\\): K:1");
	}

	// ----------------------------------------------------------------------------------------------- CA11b.5: listar

	// port: test_listar_texto_e_itens_com_id
	@Test
	void ca11b_5_listar_mostra_texto_e_itens_com_id_feita_observacao_e_lembrete_em_sao_paulo() throws Exception {
		var itens = new ArrayList<Object>();
		itens.add(Map.of("id", 5, "titulo", "Pagar IPVA", "texto", "Pagar IPVA (atrasada, alta)", "observacao", "cota única",
				"lembrarEm", "2036-05-25T11:00:00Z", "status", "A_FAZER"));
		itens.add(Map.of("id", 6, "titulo", "Renovar CNH", "texto", "Renovar CNH", "status", "FEITO"));
		itens.add(Map.of("titulo", "Sem id"));
		itens.add("lixo");
		itens.add(null);
		itens.add(3);
		central.roteiro(Resp.json(200, Map.of("texto", "2 pendências: IPVA atrasado.", "itens", itens)));
		assertThat(exec("central_pendencias")).isEqualTo("2 pendências: IPVA atrasado.\n\nItens (o id serve para concluir ou reabrir):\n"
				+ "- id 5: Pagar IPVA (atrasada, alta); observação: cota única; lembrete: 25/05/2036 08:00\n"
				+ "- id 6: Renovar CNH; feita\n- id ?: Sem id");
		var p = primeiroPedido();
		assertThat(p.metodo()).isEqualTo("GET");
		assertThat(p.query()).isEmpty();
		assertThat(p.temHeader("idempotency-key")).isFalse();
	}

	@Test
	void ca11b_5_o_lembrete_sem_fuso_vale_sao_paulo_e_o_ilegivel_vai_cru() throws Exception {
		central.roteiro(Resp.json(200, Map.of("texto", "T", "itens",
				List.of(Map.of("id", 1, "texto", "A", "lembrarEm", "2036-05-25T08:00:00"),
						Map.of("id", 2, "texto", "B", "lembrarEm", " amanhã "), Map.of("id", 3, "texto", "C", "lembrarEm", "  ")))));
		assertThat(exec("central_pendencias")).isEqualTo("T\n\nItens (o id serve para concluir ou reabrir):\n"
				+ "- id 1: A; lembrete: 25/05/2036 08:00\n- id 2: B; lembrete: amanhã\n- id 3: C");
	}

	// port: test_listar_vazia_devolve_o_texto_da_central
	@Test
	void ca11b_5_listar_vazia_devolve_so_o_texto_da_central() throws Exception {
		central.roteiro(Resp.json(200, Map.of("itens", List.of(), "texto", "Nenhuma pendência.")));
		assertThat(exec("central_pendencias")).isEqualTo("Nenhuma pendência.");
	}

	static Stream<Arguments> corposEstranhos() {
		return Stream.of(Arguments.of("{}"), Arguments.of("{\"itens\":null}"), Arguments.of("{\"itens\":{\"a\":1}}"),
				Arguments.of("{\"itens\":\"x\",\"texto\":5}"), Arguments.of("{\"itens\":[1,null,\"x\"],\"texto\":\"  \"}"));
	}

	// port: test_listar_corpo_estranho_nao_quebra
	@ParameterizedTest
	@MethodSource("corposEstranhos")
	void ca11b_5_listar_corpo_estranho_nao_quebra(String corpo) throws Exception {
		central.roteiro(Resp.json(200, corpo));
		assertThat(exec("central_pendencias")).isEqualTo("A Central não devolveu o texto da lista.");
	}

	// port: test_listar_corta_em_50_itens
	@Test
	void ca11b_5_a_listagem_com_51_itens_mostra_50_e_e_mais_1() throws Exception {
		var itens = new ArrayList<Object>();
		for (int i = 1; i <= 51; i++) {
			itens.add(Map.of("id", i, "texto", "T" + i));
		}
		central.roteiro(Resp.json(200, Map.of("texto", "Muitas", "itens", itens)));
		String saida = exec("central_pendencias");
		assertThat(saida).contains("- id 50: T50").doesNotContain("id 51:").endsWith("\n… e mais 1");
		assertThat(saida.lines().filter(l -> l.startsWith("- id ")).count()).isEqualTo(50);
		central.roteiro(Resp.json(200, Map.of("texto", "Muitas", "itens", itens.subList(0, 50))));
		assertThat(exec("central_pendencias")).doesNotContain("e mais");
	}

	// -------------------------------------------------------------------------------- CA11b.5: erros e rede

	static Stream<Arguments> combinacoesDeErro() {
		var erros = List.<Object[]>of(
				new Object[] { 422, Map.of("erro", "regra_negocio", "codigo", "RN-101", "mensagem", "Título obrigatório, até 200 caracteres."),
						"Título obrigatório, até 200 caracteres. (código: RN-101)" },
				new Object[] { 422, Map.of("erro", "regra_negocio", "codigo", "RN-103", "mensagem", "O lembrete não pode estar no passado."),
						"O lembrete não pode estar no passado. (código: RN-103)" },
				new Object[] { 404, Map.of("erro", "nao_encontrado", "mensagem", "Pendência 7 não encontrada."),
						"Pendência 7 não encontrada." },
				new Object[] { 400, Map.of("erro", "dados_invalidos", "mensagem", "Status inválido.", "campo", "status"),
						"Status inválido. (campo: status)" },
				new Object[] { 404, Map.of("erro", "nao_encontrado"), "A Central recusou o pedido (HTTP 404)." },
				new Object[] { 401, Map.of("erro", "token_invalido", "mensagem", "x"),
						"A Central recusou o token do assistente (confira CENTRAL_TOKEN). Nada foi gravado." });
		var l = new ArrayList<Arguments>();
		for (Object[] e : erros) {
			for (String nome : NOVAS_PENDENCIA) {
				l.add(Arguments.of(nome, e[0], e[1], e[2]));
			}
		}
		return l.stream();
	}

	// port: test_ca19_4_erros_da_central_em_portugues
	@ParameterizedTest
	@MethodSource("combinacoesDeErro")
	void ca11b_5_os_erros_da_central_chegam_em_portugues_sem_o_token(String nome, int status, Map<String, Object> corpo, String esperado) {
		central.roteiro(Resp.json(status, corpo));
		Exception e = falha(nome, argsDe(nome));
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(ehIncerto(e)).as("erro 4xx definitivo nao e incerto").isFalse();
		assertThat(e.getMessage()).isEqualTo(esperado);
	}

	// port: test_ca19_4_token_ecoado_no_erro_nao_volta, test_ca19_4_token_ecoado_no_sucesso_nao_volta
	@ParameterizedTest
	@MethodSource("pendencias")
	void ca11b_5_o_token_ecoado_pela_central_no_erro_e_no_sucesso_nao_volta(String nome) throws Exception {
		central.roteiro(Resp.json(422, Map.of("erro", "regra_negocio", "codigo", "RN-101", "mensagem", "Recusado: Bearer " + TOKEN)));
		Exception e = falha(nome, argsDe(nome));
		assertThat(e.getMessage()).doesNotContain(TOKEN).doesNotContain(TOKEN.substring(0, 8)).endsWith("(código: RN-101)");
		var eco = Map.of("id", 1, "descricao", "Bearer " + TOKEN, "chave", "Bearer " + TOKEN, "texto", "Bearer " + TOKEN, "itens",
				List.of(Map.of("id", 1, "texto", "Bearer " + TOKEN, "observacao", "Bearer " + TOKEN)));
		central.roteiro(Resp.json(200, eco));
		assertThat(exec(nome, argsDe(nome))).doesNotContain(TOKEN);
	}

	// port: test_ca19_4_erro_chega_ao_claude_como_is_error_sem_token
	@Test
	void ca11b_5_o_erro_rn103_chega_ao_modelo_como_is_error_sem_o_token() {
		central.roteiro(Resp.json(422, Map.of("erro", "regra_negocio", "codigo", "RN-103", "mensagem", "Lembrete no passado " + TOKEN)));
		var res = rodarPelaConversa(DONO, mid("RN103"), chamada("central_pendencia_criar", entrada("titulo", "X")));
		assertThat(ehErro(res.get(0))).isTrue();
		assertThat(conteudo(res.get(0))).contains("RN-103").doesNotContain(TOKEN);
	}

	static Stream<Arguments> falhasDeRede() {
		var falhas = new LinkedHashMap<String, Supplier<Resp>>();
		falhas.put("timeout", Resp::silencio);
		falhas.put("queda", Resp::fechar);
		falhas.put("500", () -> Resp.json(500, Map.of("erro", "interno", "mensagem", "Erro interno")));
		falhas.put("html", () -> Resp.bytes(200, "text/html", "<html>manutencao</html>".getBytes()));
		falhas.put("linha_invalida", Resp::lixo);
		falhas.put("corpo_cortado", Resp::corpoCortado);
		var l = new ArrayList<Arguments>();
		for (String nome : ESCRITAS_PENDENCIA) {
			falhas.forEach((k, v) -> l.add(Arguments.of(nome, k, v)));
		}
		return l.stream();
	}

	// port: test_escrita_sem_desfecho_e_incerta
	@ParameterizedTest(name = "{0} com {1}")
	@MethodSource("falhasDeRede")
	void ca11b_5_escrita_sem_desfecho_e_incerta(String nome, String rotulo, Supplier<Resp> falha) {
		central.roteiro(falha.get());
		Exception e = falha(nome, argsDe(nome));
		assertThat(ehIncerto(e)).as(rotulo + ": " + e).isTrue();
		assertThat(e.getMessage()).contains("pode ter sido gravado").doesNotContain(TOKEN);
	}

	static Stream<Arguments> corposSemObjeto() {
		var l = new ArrayList<Arguments>();
		for (String nome : ESCRITAS_PENDENCIA) {
			for (String c : List.of("", "null", "[]", "\"ok\"", "{quebrado", "<html/>")) {
				l.add(Arguments.of(nome, c));
			}
		}
		return l.stream();
	}

	// port: test_escrita_200_sem_json_objeto_nao_confirma
	@ParameterizedTest
	@MethodSource("corposSemObjeto")
	void ca11b_5_escrita_200_sem_json_objeto_nao_confirma(String nome, String corpo) {
		central.roteiro(Resp.jsonCru(200, corpo.getBytes()));
		assertThat(ehIncerto(falha(nome, argsDe(nome)))).isTrue();
	}

	static Stream<Supplier<Resp>> falhasDeLeitura() {
		return Stream.<Supplier<Resp>>of(Resp::silencio, Resp::fechar, () -> Resp.json(500, Map.of("erro", "interno")),
				() -> Resp.bytes(200, "text/html", "<html>x</html>".getBytes()), () -> Resp.jsonCru(200, "[]".getBytes()),
				() -> Resp.jsonCru(200, "{quebrado".getBytes()), Resp::lixo, Resp::corpoCortado);
	}

	// port: test_listar_com_falha_e_erro_comum
	@ParameterizedTest
	@MethodSource("falhasDeLeitura")
	void ca11b_5_listar_com_falha_e_erro_comum_e_nao_incerto(Supplier<Resp> falha) {
		central.roteiro(falha.get());
		Exception e = falha("central_pendencias", entrada());
		assertThat(ehErroCentral(e)).isTrue();
		assertThat(ehIncerto(e)).isFalse();
		assertThat(e.getMessage()).doesNotContain(TOKEN);
	}

	// port: test_falha_de_rede_pelo_loop_nao_derruba_a_conversa
	@ParameterizedTest
	@MethodSource("pendencias")
	void ca11b_5_falha_de_rede_pelo_laco_nao_derruba_a_conversa(String nome) {
		central.roteiro(Resp.silencio());
		var res = rodarPelaConversa(DONO, mid("REDE"), chamada(nome, argsDe(nome)));
		assertThat(ehErro(res.get(0))).isTrue();
		assertThat(conteudo(res.get(0))).doesNotContain(TOKEN).startsWith("Erro: A Central não respondeu em 1 s");
		assertThat(ultimaResposta()).isEqualTo("pronto");
	}

	// port: test_ca19_9_desfazer_aceita_operacao_nova
	@ParameterizedTest
	@ValueSource(strings = { "PENDENCIA", "PENDENCIA_CONCLUIR", "PENDENCIA_REABRIR", "NOVA_OPERACAO" })
	void ca11b_5_desfazer_aceita_operacao_nova(String operacao) throws Exception {
		var corpo = Map.of("operacao", operacao, "descricao", "Pendência Pagar IPVA", "jaDesfeito", false, "chave", "K:1");
		central.roteiro(Resp.json(200, corpo), Resp.json(200, corpo));
		assertThat(exec("central_desfazer")).isEqualTo("Desfeito na Central: Pendência Pagar IPVA.");
		assertThat(exec("central_desfazer", entrada("chave", "K:1"))).isEqualTo("Desfeito na Central: Pendência Pagar IPVA.");
	}

	// port: test_ca19_9_cliente_nao_tem_lista_fechada_de_operacao
	@Test
	void ca11b_5_o_cliente_nao_tem_lista_fechada_de_operacao() throws Exception {
		try (var arquivos = java.nio.file.Files.walk(java.nio.file.Path.of("src/main/java/br/com/confirmia/assistente/central"))) {
			for (var arquivo : arquivos.filter(a -> a.toString().endsWith(".java")).toList()) {
				String fonte = java.nio.file.Files.readString(arquivo);
				assertThat(fonte).as(arquivo.toString()).doesNotContain("LANCAMENTO").doesNotContain("PENDENCIA_CONCLUIR");
			}
		}
	}

	@Test
	void ca11b_5_o_rotulo_do_log_das_pendencias_nao_leva_o_id_nem_o_titulo() {
		central.roteiro(Resp.silencio(), Resp.silencio(), Resp.silencio());
		falha("central_pendencia_concluir", entrada("id", 7));
		falha("central_pendencia_criar", entrada("titulo", "segredo-do-titulo-xyz"));
		falha("central_pendencias", entrada("status", "feito"));
		var avisos = log.linhas().stream().filter(l -> l.startsWith("WARNING Central ")).toList();
		assertThat(avisos).containsExactly("WARNING Central POST /pendencias/{id}/concluir: sem resposta em 1 s",
				"WARNING Central POST /pendencias: sem resposta em 1 s", "WARNING Central GET /pendencias: sem resposta em 1 s");
		assertThat(log.tudo()).doesNotContain("segredo-do-titulo-xyz");
	}
}
