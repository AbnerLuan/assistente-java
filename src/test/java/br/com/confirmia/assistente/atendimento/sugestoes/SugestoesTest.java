package br.com.confirmia.assistente.atendimento.sugestoes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;

/**
 * CA15.11 (desde), CA15.14, CA15.15, CA15.16 e CA15.17 (spec 15): GET /api/atendimento/sugestoes e /sugestoes/resumo. O seed e o do
 * {@link BaseDasSugestoes}, o mesmo que gerou os fixtures do oraculo Python: o texto cru da lista e do resumo e comparado byte a byte.
 * Portes de test_spec05_endpoint_sombra.py (test_sugestoes_*, test_resumo), test_qa_spec05_sombra.py (parametros invalidos, resumo vazio,
 * mensagens de outra conversa), test_spec41_servidor.py (test_ca41_3_*), test_spec07_transferencia_alertas.py
 * (test_resumo_traz_as_transferencias_por_motivo) e test_qa_spec07_volta1.py (test_qa_v1_marca_nao_aparece...).
 */
class SugestoesTest extends BaseDasSugestoes {

	private static final String DESDE_INVALIDO = "{\"detail\":\"desde deve ser uma data AAAA-MM-DD ou data e hora ISO\"}";

	private List<Long> ids(String query) {
		var r = get(SUG + query);
		assertThat(r.status()).as(r.corpo()).isEqualTo(200);
		var l = new ArrayList<Long>();
		r.json().forEach(s -> l.add(s.path("id").asLong()));
		return l;
	}

	// port: test_spec05_endpoint_sombra.py::test_sugestoes_lista_do_mais_novo_com_os_campos
	@Test
	void ca15_15_lista_do_mais_novo_so_sombra_concluido_com_os_21_campos_e_texto_cru_do_python() {
		var ids = semearSugestoes();
		var r = get(SUG);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo(comIds(recurso("sug-lista.json"), ids));
		assertThat(ids(""))
			.containsExactly(id(ids, "P4"), id(ids, "P3"), id(ids, "P2"), id(ids, "P1"));
		assertThat(r.json().get(0).propertyNames()).containsExactly("id", "conversa_id", "numero_id", "numero_apelido", "nome_cliente", "telefone",
				"mensagens_cliente", "acao", "mensagens", "motivo", "mensagem_cliente", "erro", "http_status", "duracao_ms", "provedor",
				"iniciado_em", "concluido_em", "resposta_atendente", "respondida_em", "avaliacao", "avaliacao_nota");
		var p1 = r.json().get(3);
		assertThat(p1.path("mensagens_cliente").toString()).isEqualTo("[\"quero comprar\",\"[imagem] a foto\"]");
		assertThat(p1.path("telefone").asString()).isEqualTo("5542999990001");
		assertThat(p1.path("provedor").asString()).isEqualTo("empresa");
		assertThat(r.json().get(1).path("provedor").asString()).isEqualTo("nuvem");
	}

	@Test
	void ca15_15_telefone_e_o_jid_quando_nao_e_telefone_e_mensagens_vazio_sem_json() {
		long c = conv(numA, "123456789012345@lid", "2026-10-01T08:00:00", "ia", "Sem Telefone");
		long u = msg(c, "user", "2026-10-16T13:00:00", "oi");
		ped(c, "2026-10-16T13:00:10").sombra().ultima(u).salvar();
		var s = get(SUG).json().get(0);
		assertThat(s.path("telefone").asString()).isEqualTo("123456789012345@lid");
		assertThat(s.path("mensagens").toString()).isEqualTo("[]");
	}

	// port: test_spec05_endpoint_sombra.py::test_sugestoes_filtros_e_paginacao
	@Test
	void ca15_15_filtros_e_paginacao_sozinhos_e_combinados() {
		var s = semearSugestoes();
		long p1 = id(s, "P1");
		long p2 = id(s, "P2");
		long p3 = id(s, "P3");
		long p4 = id(s, "P4");
		assertThat(ids("?numero_id=" + numB)).containsExactly(p3);
		assertThat(ids("?numero_id=" + numA)).containsExactly(p4, p2, p1);
		assertThat(ids("?acao=transferir")).containsExactly(p2);
		assertThat(ids("?com_erro=true")).containsExactly(p4);
		assertThat(ids("?limite=2")).containsExactly(p4, p3);
		assertThat(ids("?limite=2&antes_de=" + p3)).containsExactly(p2, p1);
		assertThat(post(SUG + "/" + p1 + "/avaliacao", "{\"avaliacao\":\"boa\"}").status()).isEqualTo(200);
		assertThat(ids("?avaliacao=boa")).containsExactly(p1);
		assertThat(ids("?sem_avaliacao=true")).containsExactly(p4, p3, p2);
		assertThat(ids("?numero_id=" + numA + "&acao=responder&avaliacao=boa&sem_avaliacao=false")).containsExactly(p1);
		assertThat(ids("?numero_id=" + numA + "&sem_avaliacao=true&com_erro=true")).containsExactly(p4);
		assertThat(ids("?numero_id=999999")).isEmpty();
	}

	@Test
	void ca15_15_paginacao_de_um_em_um_percorre_tudo_sem_repetir() {
		var s = semearSugestoes();
		var vistos = new ArrayList<Long>();
		Long antes = null;
		for (int i = 0; i < 10; i++) {
			var pag = ids("?limite=1" + (antes == null ? "" : "&antes_de=" + antes));
			if (pag.isEmpty()) {
				break;
			}
			assertThat(pag).hasSize(1);
			vistos.add(pag.get(0));
			antes = pag.get(0);
		}
		assertThat(vistos).containsExactly(id(s, "P4"), id(s, "P3"), id(s, "P2"), id(s, "P1"));
	}

	// port: test_spec05_endpoint_sombra.py::test_sugestoes_mensagens_apagadas_viram_lista_vazia
	@Test
	void ca15_15_mensagens_apagadas_pela_retencao_viram_lista_vazia() {
		var s = semearSugestoes();
		jdbc.sql("DELETE FROM mensagem WHERE conversa_id = ?").param(id(s, "C1")).update();
		var lista = get(SUG + "?numero_id=" + numA).json();
		int dela = 0;
		for (JsonNode x : lista) {
			if (x.path("conversa_id").asLong() == id(s, "C1")) {
				dela++;
				assertThat(x.path("mensagens_cliente").toString()).isEqualTo("[]");
			}
		}
		assertThat(dela).isEqualTo(2);
	}

	// port: test_spec05_endpoint_sombra.py::test_sugestoes_mensagens_do_cliente_com_midia
	@Test
	void ca15_15_mensagens_do_cliente_com_midia_levam_o_marcador() {
		long c = conv(numA, J1);
		long m1 = msg(c, "user", "2026-10-16T13:00:00", "[16/10/2026 13:00] [imagem] a foto");
		long m2 = msg(c, "user", "2026-10-16T13:00:02", "e isso");
		ped(c, "2026-10-16T13:00:10").sombra().ultima(m2).novasAPartirDe(m1).salvar();
		assertThat(get(SUG).json().get(0).path("mensagens_cliente").toString()).isEqualTo("[\"[imagem] a foto\",\"e isso\"]");
	}

	// port: test_qa_spec05_sombra.py::test_qa_mensagens_cliente_da_sugestao_nao_pegam_ids_de_outra_conversa
	@Test
	void ca15_20_mensagens_cliente_so_da_conversa_do_pedido_mesmo_com_ids_no_intervalo() {
		long c = conv(numA, J1);
		long c2 = conv(numA, J2);
		long primeira = msg(c, "user", "2026-10-16T13:00:00", "A primeira");
		msg(c2, "user", "2026-10-16T13:00:01", "SEGREDO-DO-OUTRO");
		long segunda = msg(c, "user", "2026-10-16T13:00:02", "A segunda");
		ped(c, "2026-10-16T13:00:10").sombra().ultima(segunda).novasAPartirDe(primeira).salvar();
		var s = get(SUG).json().get(0);
		assertThat(s.path("mensagens_cliente").toString()).isEqualTo("[\"A primeira\",\"A segunda\"]");
		assertThat(get(SUG).corpo()).doesNotContain("SEGREDO-DO-OUTRO");
	}

	@Test
	void ca15_15_novas_a_partir_de_nulo_ou_zero_usa_so_a_ultima_mensagem_do_cliente() {
		long c = conv(numA, J1);
		msg(c, "user", "2026-10-16T13:00:00", "antiga");
		long ultima = msg(c, "user", "2026-10-16T13:00:02", "so esta");
		ped(c, "2026-10-16T13:00:10").sombra().ultima(ultima).salvar();
		ped(c, "2026-10-16T13:00:11").sombra().ultima(ultima).novasAPartirDe(0L).salvar();
		for (JsonNode s : get(SUG).json()) {
			assertThat(s.path("mensagens_cliente").toString()).isEqualTo("[\"so esta\"]");
		}
	}

	@Test
	void ca15_15_mensagens_json_ilegivel_ou_com_nan_da_500() {
		long c = conv(numA, J1);
		ped(c, "2026-10-16T13:00:10").sombra().mensagens("{quebrado").salvar();
		var r = get(SUG);
		assertThat(r.status()).isEqualTo(500);
		assertThat(r.corpo()).isEqualTo("Internal Server Error");
		jdbc.sql("UPDATE atendimento_pedido SET mensagens_json = '[NaN]'").update();
		assertThat(get(SUG).status()).isEqualTo(500);
		jdbc.sql("UPDATE atendimento_pedido SET mensagens_json = '[\"olá 😀 \\u00e7\"]'").update();
		assertThat(get(SUG).json().get(0).path("mensagens").toString()).isEqualTo("[\"olá \uD83D\uDE00 ç\"]");
	}

	// --- desde (CA41.3 e CA15.11) ---

	private List<Long> tresPedidos() {
		long c = conv(numA, J1);
		var l = new ArrayList<Long>();
		l.add(ped(c, "2026-10-01T09:00:00").sombra().mensagens("[\"oi\"]").salvar());
		l.add(ped(c, "2026-10-15T09:00:00").sombra().mensagens("[\"oi\"]").salvar());
		l.add(ped(c, "2026-10-25T09:00:00").sombra().mensagens("[\"oi\"]").salvar());
		return l;
	}

	// port: test_spec41_servidor.py::test_ca41_3_desde_filtra_pela_data
	@Test
	void ca15_15_desde_filtra_pela_data() {
		var p = tresPedidos();
		assertThat(ids("")).containsExactlyInAnyOrderElementsOf(p);
		assertThat(ids("?desde=2026-10-10")).containsExactlyInAnyOrder(p.get(1), p.get(2));
		assertThat(ids("?desde=2026-10-26")).isEmpty();
	}

	// port: test_spec41_servidor.py::test_ca41_3_desde_e_inclusivo_na_borda
	@Test
	void ca15_15_desde_e_inclusivo_na_borda() {
		var p = tresPedidos();
		assertThat(ids("?desde=2026-10-15T09:00:00")).containsExactlyInAnyOrder(p.get(1), p.get(2));
		assertThat(ids("?desde=2026-10-15T09:00:01")).containsExactly(p.get(2));
	}

	// port: test_spec41_servidor.py::test_ca41_3_desde_combina_com_numero_avaliacao_e_erro
	@Test
	void ca15_15_desde_combina_com_numero_avaliacao_e_erro() {
		var p = tresPedidos();
		long cb = conv(numB, J1);
		long pb = ped(cb, "2026-10-26T09:00:00").sombra().avaliacao("ruim").erro("falhou").salvar();
		assertThat(ids("?desde=2026-10-10&numero_id=" + numB)).containsExactly(pb);
		assertThat(ids("?desde=2026-10-10&numero_id=" + numA)).containsExactlyInAnyOrder(p.get(1), p.get(2));
		assertThat(ids("?desde=2026-10-10&avaliacao=ruim")).containsExactly(pb);
		assertThat(ids("?desde=2026-10-10&com_erro=true")).containsExactly(pb);
		assertThat(ids("?desde=2026-10-26&sem_avaliacao=true")).isEmpty();
	}

	// port: test_spec41_servidor.py::test_ca41_3_desde_combina_com_antes_de
	@Test
	void ca15_15_desde_combina_com_antes_de_e_paginacao() {
		var p = tresPedidos();
		assertThat(ids("?desde=2026-10-10&antes_de=" + p.get(2))).containsExactly(p.get(1));
		assertThat(ids("?desde=2026-10-10&antes_de=" + p.get(1))).isEmpty();
		var pag1 = ids("?desde=2026-10-10&limite=1");
		assertThat(pag1).containsExactly(p.get(2));
		assertThat(ids("?desde=2026-10-10&limite=1&antes_de=" + pag1.get(0))).containsExactly(p.get(1));
	}

	// port: test_spec41_servidor.py::test_ca41_3_desde_invalido_da_422_igual_ao_resumo e test_qa_resumo_desde_invalido_422
	@ParameterizedTest
	@ValueSource(strings = { "ontem", "2026-13-01", "2026-13-45", "2026-02-30", "16/10/2026", "9999999-01-01" })
	void ca15_16_desde_invalido_da_o_texto_nas_sugestoes_e_no_resumo(String desde) {
		tresPedidos();
		for (String rota : List.of(SUG, SUG + "/resumo")) {
			var r = obter(rota, "desde", desde);
			assertThat(r.status()).as(rota).isEqualTo(422);
			assertThat(r.corpo()).isEqualTo(DESDE_INVALIDO);
		}
	}

	// port: test_spec41_servidor.py::test_ca41_3_desde_invalido_combinado_com_antes_de_ainda_422
	@Test
	void ca15_16_desde_invalido_combinado_com_antes_de_valido_ainda_da_422_com_o_texto() {
		var p = tresPedidos();
		var r = obter(SUG, "desde", "lixo", "antes_de", String.valueOf(p.get(2)));
		assertThat(r.status()).isEqualTo(422);
		assertThat(r.corpo()).isEqualTo(DESDE_INVALIDO);
	}

	@Test
	void ca15_16_41_caracteres_em_desde_da_422_string_too_long_nas_duas_rotas() {
		for (String rota : List.of(SUG, SUG + "/resumo")) {
			var r = obter(rota, "desde", "x".repeat(41));
			assertThat(r.status()).isEqualTo(422);
			assertThat(r.tipos422()).containsExactly("string_too_long");
			assertThat(r.msgs422()).containsExactly("String should have at most 40 characters");
			assertThat(r.json().path("detail").get(0).path("loc").toString()).isEqualTo("[\"query\",\"desde\"]");
		}
	}

	// port: test_spec41_servidor.py::test_ca41_3_desde_vazio_ou_so_espacos_equivale_a_sem_filtro
	@Test
	void ca15_15_desde_vazio_ou_so_espacos_equivale_a_sem_filtro_e_com_espacos_aparados() {
		var p = tresPedidos();
		assertThat(ids("?desde=")).containsExactlyInAnyOrderElementsOf(p);
		assertThat(ids("?desde=%20%20%20")).containsExactlyInAnyOrderElementsOf(p);
		assertThat(ids("?desde=%202026-10-10%20")).containsExactlyInAnyOrder(p.get(1), p.get(2));
	}

	// port: test_spec41_servidor.py::test_ca41_3_desde_com_fuso_aceito_como_no_resumo e CA15.11 (D4, _desde converte para o fuso do Clock)
	@Test
	void ca15_11_desde_com_fuso_converte_para_a_zona_do_clock() {
		long c = conv(numA, J1);
		long dentro = ped(c, "2026-10-15T09:00:00").sombra().salvar();
		long fora = ped(c, "2026-10-15T08:59:59").sombra().salvar();
		for (String desde : List.of("2026-10-15T12:00:00Z", "2026-10-15T09:00:00-03:00", "2026-10-15T12:00:00+00:00",
				"2026-10-15T18:00:00+06:00")) {
			var r = obter(SUG, "desde", desde);
			assertThat(r.status()).as(desde).isEqualTo(200);
			var l = new ArrayList<Long>();
			r.json().forEach(s -> l.add(s.path("id").asLong()));
			assertThat(l).as(desde).containsExactly(dentro);
			assertThat(l).doesNotContain(fora);
			assertThat(obter(SUG + "/resumo", "desde", desde).json().path("total").asInt()).as(desde).isEqualTo(1);
		}
		assertThat(obter(SUG, "desde", "2026-10-15T12:00:01Z").json().size()).isZero();
	}

	@Test
	void ca15_11_desde_com_fuso_que_sai_do_intervalo_ao_converter_da_500() {
		var r = obter(SUG, "desde", "0001-01-01T00:00:00+14:00");
		assertThat(r.status()).isEqualTo(500);
		assertThat(r.corpo()).isEqualTo("Internal Server Error");
	}

	// port: test_spec41_servidor.py::test_ca41_3_desde_com_injecao_de_sql_e_so_texto
	@Test
	void ca15_15_desde_com_injecao_de_sql_da_422() {
		tresPedidos();
		assertThat(obter(SUG, "desde", "2026-10-01' OR '1'='1").status()).isEqualTo(422);
		assertThat(obter(SUG + "/resumo", "desde", "2026-10-01'; DROP TABLE atendimento_pedido; --").status()).isEqualTo(422);
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_pedido").query(Long.class).single()).isEqualTo(3L);
	}

	// port: test_qa_spec05_sombra.py::test_qa_sugestoes_parametros_invalidos_422 e test_spec05_endpoint_sombra.py::test_sugestoes_filtros_e_paginacao
	@ParameterizedTest
	@ValueSource(strings = { "limite=0", "limite=201", "limite=abc", "limite=-1", "antes_de=-1", "antes_de=abc", "antes_de=x", "antes_de=0",
			"acao=RESPONDER", "acao=responder%20", "avaliacao=otima", "avaliacao=BOA", "numero_id=0", "numero_id=abc", "numero_id=1.5",
			"sem_avaliacao=talvez", "com_erro=2" })
	void ca15_16_parametros_invalidos_dao_422_no_formato_do_pydantic(String q) {
		var r = get(SUG + "?" + q);
		assertThat(r.status()).as(q).isEqualTo(422);
		assertThat(r.json().path("detail").isArray()).isTrue();
		assertThat(r.json().path("detail").get(0).path("loc").get(0).asString()).isEqualTo("query");
	}

	@Test
	void ca15_16_literais_dos_filtros_dizem_as_opcoes_do_python() {
		var a = get(SUG + "?acao=RESPONDER");
		assertThat(a.msgs422()).containsExactly("Input should be 'responder', 'nao_responder' or 'transferir'");
		assertThat(a.tipos422()).containsExactly("literal_error");
		var b = get(SUG + "?avaliacao=otima");
		assertThat(b.msgs422()).containsExactly("Input should be 'boa', 'aceitavel' or 'ruim'");
		assertThat(b.tipos422()).containsExactly("literal_error");
	}

	@Test
	void ca15_16_limites_do_limite_1_a_200_passam() {
		semearSugestoes();
		assertThat(get(SUG + "?limite=1").status()).isEqualTo(200);
		assertThat(get(SUG + "?limite=200").status()).isEqualTo(200);
		assertThat(ids("?limite=1")).hasSize(1);
	}

	// --- CA15.14: vazio ---

	// port: test_qa_spec05_sombra.py::test_qa_resumo_vazio
	@Test
	void ca15_14_sugestoes_vazias_tambem_com_numero_inexistente_e_resumo_zerado_em_texto_cru() {
		assertThat(get(SUG).corpo()).isEqualTo("[]");
		var r = get(SUG + "?numero_id=999999");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("[]");
		var resumo = get(SUG + "/resumo");
		assertThat(resumo.status()).isEqualTo(200);
		assertThat(resumo.corpo()).isEqualTo("{\"total\":0,\"responder\":0,\"nao_responder\":0,\"transferir\":0,\"falhas\":0,\"avaliadas\":0,"
				+ "\"boa\":0,\"aceitavel\":0,\"ruim\":0,\"duracao_media_ms\":null,\"transferencias\":{\"empresa\":0,\"limite_hora\":0,"
				+ "\"erro_ia\":0,\"muitos_turnos\":0}}");
		assertThat(get(SUG + "/resumo?numero_id=999999").status()).isEqualTo(200);
	}

	// --- CA15.17: resumo ---

	// port: test_spec05_endpoint_sombra.py::test_resumo
	@Test
	void ca15_17_resumo_com_4_pedidos_e_2_avaliados_texto_cru_do_python() {
		var s = semearSugestoes();
		assertThat(get(SUG + "/resumo").corpo()).isEqualTo(recurso("sug-resumo-0.json"));
		assertThat(post(SUG + "/" + id(s, "P1") + "/avaliacao", "{\"avaliacao\":\"aceitavel\",\"nota\":\"  faltou perguntar o CEP \uD83D\uDCEE  \"}")
			.status()).isEqualTo(200);
		assertThat(post(SUG + "/" + id(s, "P2") + "/avaliacao", "{\"avaliacao\":\"ruim\",\"nota\":\" \"}").status()).isEqualTo(200);
		assertThat(get(SUG + "/resumo").corpo()).isEqualTo(recurso("sug-resumo-1.json"));
		assertThat(get(SUG + "/resumo").json().path("duracao_media_ms").isIntegralNumber()).isTrue();
		assertThat(get(SUG + "/resumo?numero_id=" + numB).corpo()).isEqualTo(recurso("sug-resumo-b.json"));
	}

	// port: test_spec05_endpoint_sombra.py::test_resumo (desde futuro e hoje)
	@Test
	void ca15_17_desde_futuro_da_total_0_com_media_nula_e_desde_hoje_da_4() {
		semearSugestoes();
		var vazio = get(SUG + "/resumo?desde=2026-10-17").json();
		assertThat(vazio.path("total").asInt()).isZero();
		assertThat(vazio.path("duracao_media_ms").isNull()).isTrue();
		assertThat(get(SUG + "/resumo?desde=2026-10-16").json().path("total").asInt()).isEqualTo(4);
	}

	@Test
	void ca15_17_media_de_duracao_e_round_meio_par() {
		long c = conv(numA, J1);
		ped(c, "2026-10-16T13:00:00").sombra().duracao(2500).salvar();
		ped(c, "2026-10-16T13:01:00").sombra().duracao(2501).salvar();
		// avg = 2500.5 -> round() do Python = 2500 (meio-par), nao 2501
		assertThat(get(SUG + "/resumo").json().path("duracao_media_ms").asInt()).isEqualTo(2500);
		ped(c, "2026-10-16T13:02:00").sombra().duracao(2503).salvar();
		ped(c, "2026-10-16T13:03:00").sombra().duracao(2502).salvar();
		// avg de [2500,2501,2503,2502] = 2501.5 -> 2502
		assertThat(get(SUG + "/resumo").json().path("duracao_media_ms").asInt()).isEqualTo(2502);
	}

	// port: test_spec07_transferencia_alertas.py::test_resumo_traz_as_transferencias_por_motivo
	@Test
	void ca15_17_transferencias_por_motivo_uma_de_cada_grupo_sem_sem_telefone_nem_as_do_colaborador() {
		var s = semearSugestoes();
		long c = id(s, "C1");
		evento(c, "2026-10-16T14:00:00", "ia");
		evento(c, "2026-10-16T14:01:00", "sistema", "{\"motivo\": \"limite_hora\"}");
		evento(c, "2026-10-16T14:02:00", "sistema", "{\"motivo\": \"erro_ia\"}");
		evento(c, "2026-10-16T14:03:00", "sistema", "{\"motivo\": \"muitos_turnos\"}");
		evento(c, "2026-10-16T14:04:00", "sistema", "{\"motivo\": \"sem_telefone\"}");
		evento(c, "2026-10-16T14:05:00", "atendente_mensagem");
		evento(c, "2026-10-16T14:06:00", "painel");
		var r = get(SUG + "/resumo");
		assertThat(r.json().path("transferencias").toString()).isEqualTo("{\"empresa\":1,\"limite_hora\":1,\"erro_ia\":1,\"muitos_turnos\":1}");
		assertThat(r.json().path("transferencias").propertyNames()).containsExactly("empresa", "limite_hora", "erro_ia", "muitos_turnos");
		// por numero: o B nao tem nenhuma; desde depois dos eventos zera
		assertThat(get(SUG + "/resumo?numero_id=" + numB).json().path("transferencias").toString())
			.isEqualTo("{\"empresa\":0,\"limite_hora\":0,\"erro_ia\":0,\"muitos_turnos\":0}");
		assertThat(get(SUG + "/resumo?desde=2026-10-16T14:03:30").json().path("transferencias").toString())
			.isEqualTo("{\"empresa\":0,\"limite_hora\":0,\"erro_ia\":0,\"muitos_turnos\":0}");
		assertThat(get(SUG + "/resumo?desde=2026-10-16T14:02:00").json().path("transferencias").toString())
			.isEqualTo("{\"empresa\":0,\"limite_hora\":0,\"erro_ia\":1,\"muitos_turnos\":1}");
	}

	// port: test_qa_spec07_volta1.py::test_qa_v1_marca_nao_aparece_na_fila_nem_no_aviso_durante_o_envio (o resumo)
	@Test
	void ca15_17_a_marca_enviando_da_12b_nao_aparece_como_transferencia() {
		long c = conv(numA, J1, "2026-10-01T08:00:00", "ia", "Cliente", "motivo_transferencia", "enviando:erro_ia");
		msg(c, "user", "2026-10-16T13:00:00");
		var r = get(SUG + "/resumo");
		assertThat(r.json().path("transferencias").toString()).isEqualTo("{\"empresa\":0,\"limite_hora\":0,\"erro_ia\":0,\"muitos_turnos\":0}");
	}

	// --- D14: segredo e conteudo fora do log e da resposta ---

	// port: test_qa_spec05_endpoint.py::test_qa_segredo_e_caminho_da_url_fora_de_tudo... (so o texto da lista e do resumo)
	@Test
	void ca15_20_nenhum_segredo_no_texto_da_lista_e_do_resumo_e_nenhum_conteudo_no_log() {
		long c = conv(numA, J1);
		long u = msg(c, "user", "2026-10-16T13:00:00", "CPF-DO-CLIENTE-111.222.333-44");
		ped(c, "2026-10-16T13:00:10").sombra().acao("responder").mensagens("[\"RESPOSTA-PRIVADA-77\"]").ultima(u).erro("conexao").salvar();
		var lista = get(SUG);
		var resumo = get(SUG + "/resumo");
		for (var r : List.of(lista, resumo)) {
			assertThat(r.corpo()).doesNotContain(SEGREDO_SENTINELA).doesNotContain("segredo-sintetico-dos-testes");
		}
		assertThat(log.tudo()).doesNotContain("CPF-DO-CLIENTE").doesNotContain("RESPOSTA-PRIVADA").doesNotContain(SEGREDO_SENTINELA);
	}

	@Test
	void ca15_20_isolamento_o_resumo_e_a_lista_com_numero_id_nao_misturam() {
		var s = semearSugestoes();
		assertThat(ids("?numero_id=" + numB)).containsExactly(id(s, "P3"));
		assertThat(get(SUG + "/resumo?numero_id=" + numB).json().path("total").asInt()).isEqualTo(1);
		assertThat(get(SUG + "/resumo?numero_id=" + numA).json().path("total").asInt()).isEqualTo(3);
		assertThat(get(SUG + "?numero_id=" + numA).corpo()).doesNotContain("Maria - Suporte").doesNotContain("Beltrana");
	}

	@Test
	void ca15_15_leituras_sao_so_leitura_nada_e_escrito() {
		semearSugestoes();
		var antes = tabela("atendimento_pedido");
		var antesAud = auditoriaDoAtendimento();
		get(SUG);
		get(SUG + "/resumo");
		get(SUG + "?desde=2026-10-10&limite=1");
		assertThat(tabela("atendimento_pedido")).isEqualTo(antes);
		assertThat(auditoriaDoAtendimento()).isEqualTo(antesAud);
	}
}
