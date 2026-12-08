package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.teste.RelogioDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * CA15.2 a CA15.9 e CA15.14 (spec 15): o calculo dos indicadores (GET /api/atendimento/indicadores). Portes de
 * atendimento/test_spec14_indicadores.py (os 47 sao distribuidos por CA nesta classe, em {@link PeriodoEValidacaoTest}, em
 * {@link SemRespostaAgoraTest}, em {@link CsvDosIndicadoresTest} e em {@link IsolamentoEPermissoesDosIndicadoresTest}) e de
 * test_spec32_modos.py::test_ca32_7_*. O texto cru do cenario vem do oraculo Python (fixture ind-cenario-a.json, gerado por
 * indicadores.indicadores no commit 2615734 com os dados de montar_cenario), com ids e a lista de numeros trocados por marcadores.
 */
class CenarioDosIndicadoresTest extends BaseDosIndicadores {

	private static final DateTimeFormatter COM_SEGUNDOS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

	private static JsonNode t(JsonNode d) {
		return d.path("tempos");
	}

	private static JsonNode linhaDoNumero(JsonNode lista, long id) {
		for (JsonNode n : lista) {
			if (n.path("numero_id").asLong() == id) {
				return n;
			}
		}
		return null;
	}

	// port: test_spec14_indicadores.py::test_ca14_1_valores_calculados_a_mao
	@Test
	void ca15_3_valores_calculados_a_mao() {
		montarCenario();
		var d = ind("2026-10-12", "2026-10-14");
		assertThat(d.path("periodo").toString()).isEqualTo("{\"desde\":\"2026-10-12\",\"ate\":\"2026-10-14\",\"dias\":3}");
		assertThat(d.path("volume").toString()).isEqualTo("{\"conversas_atendidas\":4,\"contatos_novos\":3,\"mensagens_recebidas\":7}");
		var t = t(d);
		assertThat(List.of(t.path("rodadas").asInt(), t.path("respondidas_ia").asInt(), t.path("respondidas_colaborador").asInt(),
				t.path("sem_resposta").asInt())).containsExactly(5, 3, 1, 1);
		assertThat(t.path("primeira_resposta").toString()).isEqualTo(tempo(40.0, 102.0, 4));
		assertThat(t.path("primeira_resposta_ia").toString()).isEqualTo(tempo(20.0, 52.0, 3));
		assertThat(t.path("primeira_resposta_colaborador").toString()).isEqualTo(tempo(120.0, 120.0, 1));
		assertThat(t.path("espera_transferencia").toString()).isEqualTo(tempo(300.0, 300.0, 1));
		assertThat(d.path("ia").toString()).isEqualTo("{\"ligada\":true,\"conversas\":4,\"resolvidas\":1,\"taxa\":0.25}");
		var tr = d.path("transferencias");
		assertThat(tr.path("total").asInt()).isEqualTo(1);
		assertThat(tr.path("sem_resposta").asInt()).isZero();
		assertThat(tr.path("com_realerta").asInt()).isZero();
		assertThat(tr.path("por_motivo").get(0).toString()).isEqualTo("{\"motivo\":\"ia\",\"rotulo\":\"pedida pela empresa\",\"total\":1}");
		assertThat(d.path("fora_do_horario").toString()).isEqualTo("{\"rodadas\":1,\"respondidas\":0}");
		assertThat(d.path("por_dia").toString()).isEqualTo(
				"[{\"dia\":\"2026-10-12\",\"conversas\":1,\"respondidas_colaborador\":0,\"respondidas_ia\":1},"
						+ "{\"dia\":\"2026-10-13\",\"conversas\":1,\"respondidas_colaborador\":1,\"respondidas_ia\":0},"
						+ "{\"dia\":\"2026-10-14\",\"conversas\":2,\"respondidas_colaborador\":0,\"respondidas_ia\":0}]");
		var mapa = d.path("mapa_hora");
		assertThat(mapa.size()).isEqualTo(7);
		int soma = 0;
		for (JsonNode linha : mapa) {
			assertThat(linha.size()).isEqualTo(24);
			for (JsonNode v : linha) {
				soma += v.asInt();
			}
		}
		assertThat(soma).isEqualTo(7);
		assertThat(mapa.get(0).get(9).asInt()).isEqualTo(2);
		assertThat(mapa.get(0).get(10).asInt()).isEqualTo(1);
		assertThat(mapa.get(1).get(11).asInt()).isEqualTo(2);
		assertThat(mapa.get(2).get(15).asInt()).isEqualTo(1);
		assertThat(mapa.get(2).get(16).asInt()).isEqualTo(1);
		var linhaA = linhaDoNumero(d.path("por_numero"), numA);
		var linhaB = linhaDoNumero(d.path("por_numero"), numB);
		assertThat(linhaA.toString()).isEqualTo("{\"numero_id\":" + numA + ",\"apelido\":\"João - Vendas\",\"conversas\":4,\"respondidas_ia\":3,"
				+ "\"transferencias_recebidas\":1,\"primeira_resposta_colaborador\":" + tempo(120.0, 120.0, 1) + ",\"espera_transferencia\":"
				+ tempo(300.0, 300.0, 1) + ",\"sem_resposta\":1}");
		assertThat(linhaB.path("conversas").asInt()).isZero();
		assertThat(linhaB.path("primeira_resposta_colaborador").toString()).isEqualTo(tempo(null, null, 0));
	}

	// port: test_spec14_indicadores.py::test_ca14_1_valores_calculados_a_mao (texto cru, byte a byte com o Python)
	@Test
	void ca15_3_texto_cru_do_corpo_inteiro_igual_ao_do_python() {
		montarCenario();
		var r = obter(IND, "desde", "2026-10-12", "ate", "2026-10-14", "numero_id", String.valueOf(numA));
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo(comIds(recurso("ind-cenario-a.json"), Map.of()));
		assertThat(r.corpo()).contains("\"mediana_s\":40.0").doesNotContain("4.0E1").doesNotContain("\"mediana_s\":40,");
	}

	@Test
	void ca15_3_chaves_na_ordem_do_python() {
		var d = ind("2026-10-12", "2026-10-14");
		assertThat(d.propertyNames()).containsExactly("periodo", "numero_id", "numeros", "volume", "ia", "tempos", "transferencias",
				"fora_do_horario", "por_numero", "por_dia", "mapa_hora", "saude", "sombra", "anterior", "sem_resposta_min");
		assertThat(d.path("saude").propertyNames()).containsExactly("numeros", "pedidos", "falhas", "duracao_ms", "descartadas");
		assertThat(t(d).propertyNames()).containsExactly("rodadas", "respondidas_ia", "respondidas_colaborador", "sem_resposta",
				"primeira_resposta", "primeira_resposta_ia", "primeira_resposta_colaborador", "espera_transferencia");
		assertThat(d.path("por_numero").size()).isEqualTo(d.path("numeros").size());
	}

	// port: test_spec14_indicadores.py::test_ca14_1_saude_e_sombra
	@Test
	void ca15_3_saude_e_sombra_e_so_saude_igual_ao_completo() {
		montarCenario();
		var d = ind("2026-10-12", "2026-10-14", "numero_id", String.valueOf(numA));
		var s = d.path("saude");
		assertThat(s.path("numeros").path("conectados").asInt()).isEqualTo(1);
		assertThat(s.path("numeros").path("ativos").asInt()).isEqualTo(1);
		assertThat(s.path("pedidos").asInt()).isEqualTo(5);
		assertThat(s.path("falhas").toString()).isEqualTo("{\"total\":1,\"por_codigo\":{\"timeout\":1}}");
		assertThat(s.path("duracao_ms").toString()).isEqualTo("{\"mediana\":2000,\"p90\":4200,\"amostras\":5}");
		assertThat(s.path("descartadas").toString()).isEqualTo("{\"total\":1,\"por_motivo\":{\"cliente_escreveu\":1}}");
		assertThat(d.path("sombra").toString()).isEqualTo("{\"avaliadas\":2,\"boa\":1,\"taxa_boa\":0.5}");
		var so = ind("2026-10-12", "2026-10-14", "numero_id", String.valueOf(numA), "so_saude", "true");
		assertThat(so.propertyNames()).containsExactly("saude", "sombra");
		assertThat(so.path("saude")).isEqualTo(s);
		assertThat(so.path("sombra")).isEqualTo(d.path("sombra"));
		var cru = obter(IND, "desde", "2026-10-12", "ate", "2026-10-14", "numero_id", String.valueOf(numA), "so_saude", "true");
		assertThat(cru.corpo()).isEqualTo(comIds(recurso("ind-so-saude-a.json"), Map.of()));
	}

	// port: test_spec14_indicadores.py::test_ca14_1_anterior
	@Test
	void ca15_2_anterior_do_cenario() {
		montarCenario();
		var ant = ind("2026-10-12", "2026-10-14").path("anterior");
		assertThat(ant.path("desde").asString()).isEqualTo("2026-10-09");
		assertThat(ant.path("ate").asString()).isEqualTo("2026-10-11");
		assertThat(ant.path("volume").toString()).isEqualTo("{\"conversas_atendidas\":1,\"contatos_novos\":0,\"mensagens_recebidas\":1}");
		assertThat(ant.path("tempos").path("primeira_resposta").toString()).isEqualTo(tempo(120.0, 120.0, 1));
		assertThat(ant.path("ia").toString()).isEqualTo("{\"ligada\":false,\"conversas\":0,\"resolvidas\":0,\"taxa\":null}");
	}

	// port: test_spec14_indicadores.py::test_ca14_1_zero_amostras_e_null e CA15.14 (texto cru vazio, igual ao Python)
	@Test
	void ca15_14_periodo_vazio_da_zeros_e_nulls_e_o_texto_cru_do_python() {
		var d = ind("2026-10-12", "2026-10-14");
		for (String k : List.of("primeira_resposta", "primeira_resposta_ia", "primeira_resposta_colaborador", "espera_transferencia")) {
			assertThat(t(d).path(k).toString()).isEqualTo(tempo(null, null, 0));
		}
		assertThat(d.path("volume").toString()).isEqualTo("{\"conversas_atendidas\":0,\"contatos_novos\":0,\"mensagens_recebidas\":0}");
		assertThat(d.path("ia").path("taxa").isNull()).isTrue();
		assertThat(d.path("saude").path("duracao_ms").toString()).isEqualTo("{\"mediana\":null,\"p90\":null,\"amostras\":0}");
		assertThat(d.path("sombra").path("taxa_boa").isNull()).isTrue();
		String zeros = "[0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0]";
		assertThat(d.path("mapa_hora").toString()).isEqualTo("[" + String.join(",", java.util.Collections.nCopies(7, zeros)) + "]");
		var r = obter(IND, "desde", "2025-01-01", "ate", "2025-01-03", "numero_id", String.valueOf(numA));
		assertThat(r.corpo()).isEqualTo(comIds(recurso("ind-vazio-a.json"), Map.of()));
	}

	// --- CA15.5: rodadas ---

	// port: test_spec14_indicadores.py::test_ca14_2_nao_responder_nao_conta_e_sem_resposta_conta
	@Test
	void ca15_5_nao_responder_sai_das_contas_e_sem_resposta_conta() {
		long c1 = conv(numA, J1);
		long u = msg(c1, "user", "2026-10-12T09:00:00");
		ped(c1, "2026-10-12T09:00:10").acao("nao_responder").ultima(u).salvar();
		long c2 = conv(numA, J2);
		msg(c2, "user", "2026-10-12T09:00:00");
		var t = t(ind("2026-10-12", "2026-10-12"));
		assertThat(t.path("rodadas").asInt()).isEqualTo(1);
		assertThat(t.path("sem_resposta").asInt()).isEqualTo(1);
	}

	// port: test_spec14_indicadores.py::test_ca14_2_vale_o_ultimo_pedido_real_da_rodada
	@Test
	void ca15_5_vale_o_ultimo_pedido_real_da_rodada_e_o_sombra_nao_exclui() {
		long c1 = conv(numA, J1);
		long u1 = msg(c1, "user", "2026-10-12T09:00:00");
		ped(c1, "2026-10-12T09:00:10").acao("nao_responder").ultima(u1).salvar();
		long u2 = msg(c1, "user", "2026-10-12T09:05:00");
		ped(c1, "2026-10-12T09:05:10").acao(null).erro("timeout").ultima(u2).salvar();
		long c2 = conv(numA, J2);
		long v1 = msg(c2, "user", "2026-10-12T09:00:00");
		ped(c2, "2026-10-12T09:00:10").acao(null).erro("timeout").ultima(v1).salvar();
		long v2 = msg(c2, "user", "2026-10-12T09:05:00");
		ped(c2, "2026-10-12T09:05:10").acao("nao_responder").ultima(v2).salvar();
		long c3 = conv(numA, J3);
		long w = msg(c3, "user", "2026-10-12T09:00:00");
		ped(c3, "2026-10-12T09:00:10").acao("nao_responder").ultima(w).sombra().salvar();
		var t = t(ind("2026-10-12", "2026-10-12"));
		assertThat(t.path("rodadas").asInt()).isEqualTo(2);
		assertThat(t.path("sem_resposta").asInt()).isEqualTo(2);
	}

	// port: test_spec14_indicadores.py::test_ca14_2_nao_responder_de_rodada_antiga_nao_exclui_a_nova
	@Test
	void ca15_5_nao_responder_de_rodada_antiga_nao_exclui_a_nova() {
		long c1 = conv(numA, J1);
		long u1 = msg(c1, "user", "2026-10-12T09:00:00");
		ped(c1, "2026-10-12T09:00:10").acao("nao_responder").ultima(u1).salvar();
		msg(c1, "atendente", "2026-10-12T09:30:00");
		msg(c1, "user", "2026-10-12T10:00:00");
		var t = t(ind("2026-10-12", "2026-10-12"));
		assertThat(t.path("rodadas").asInt()).isEqualTo(2);
		assertThat(t.path("respondidas_colaborador").asInt()).isEqualTo(1);
		assertThat(t.path("sem_resposta").asInt()).isEqualTo(1);
	}

	// port: test_spec14_indicadores.py::test_rodada_que_atravessa_o_dia
	@Test
	void ca15_5_rodada_que_atravessa_o_dia_conta_no_dia_em_que_comecou() {
		long c = conv(numA, J1);
		msg(c, "user", "2026-10-12T23:50:00");
		msg(c, "user", "2026-10-13T00:05:00");
		msg(c, "assistant", "2026-10-13T00:10:00");
		var d = ind("2026-10-12", "2026-10-12");
		assertThat(t(d).path("rodadas").asInt()).isEqualTo(1);
		assertThat(t(d).path("primeira_resposta").toString()).isEqualTo(tempo(1200.0, 1200.0, 1));
		var d13 = ind("2026-10-13", "2026-10-13");
		assertThat(t(d13).path("rodadas").asInt()).isZero();
		assertThat(d13.path("volume").path("mensagens_recebidas").asInt()).isEqualTo(1);
		assertThat(d13.path("volume").path("conversas_atendidas").asInt()).isEqualTo(1);
		assertThat(t(ind("2026-10-12", "2026-10-13")).path("rodadas").asInt()).isEqualTo(1);
	}

	// port: test_spec14_indicadores.py::test_resposta_alem_do_horizonte_fica_sem_resposta
	@Test
	void ca15_5_resposta_depois_de_30_dias_do_fim_deixa_a_rodada_sem_resposta_e_a_de_24_dias_vale() {
		long c = conv(numA, J1);
		msg(c, "user", "2026-08-01T10:00:00");
		msg(c, "assistant", "2026-09-02T10:00:00");
		long c2 = conv(numA, J2);
		msg(c2, "user", "2026-08-01T10:00:00");
		msg(c2, "assistant", "2026-08-25T10:00:00");
		var t = t(ind("2026-08-01", "2026-08-01"));
		assertThat(t.path("rodadas").asInt()).isEqualTo(2);
		assertThat(t.path("sem_resposta").asInt()).isEqualTo(1);
		assertThat(t.path("respondidas_ia").asInt()).isEqualTo(1);
	}

	// port: test_spec14_indicadores.py::test_borda_meia_noite
	@Test
	void ca15_5_meia_noite_do_primeiro_dia_e_23_59_59_do_ultimo_estao_dentro() {
		long c = conv(numA, J1, "2026-10-12T00:00:00");
		msg(c, "user", "2026-10-12T00:00:00");
		msg(c, "assistant", "2026-10-12T00:00:05");
		msg(c, "user", "2026-10-14T23:59:59");
		msg(c, "assistant", "2026-10-15T00:00:00");
		msg(c, "user", "2026-10-15T00:00:00");
		msg(c, "user", "2026-10-11T23:59:59");
		var d = ind("2026-10-12", "2026-10-14");
		assertThat(d.path("volume").path("mensagens_recebidas").asInt()).isEqualTo(2);
		assertThat(d.path("volume").path("contatos_novos").asInt()).isEqualTo(1);
		assertThat(t(d).path("rodadas").asInt()).isEqualTo(2);
		assertThat(t(d).path("respondidas_ia").asInt()).isEqualTo(2);
		assertThat(t(d).path("primeira_resposta").toString()).isEqualTo(tempo(3.0, 4.6, 2));
		assertThat(d.path("mapa_hora").get(0).get(0).asInt()).isEqualTo(1);
		assertThat(d.path("mapa_hora").get(2).get(23).asInt()).isEqualTo(1);
	}

	// port: test_spec14_indicadores.py::test_conversa_criada_antes_com_mensagens_dentro e test_contato_novo_sem_mensagem_conta_so_como_novo
	@Test
	void ca15_5_conversa_antiga_com_mensagem_dentro_e_contato_novo_sem_mensagem() {
		long c = conv(numA, J1, "2025-01-01T08:00:00");
		msg(c, "user", "2026-10-12T09:00:00");
		assertThat(ind("2026-10-12", "2026-10-12").path("volume").toString())
				.isEqualTo("{\"conversas_atendidas\":1,\"contatos_novos\":0,\"mensagens_recebidas\":1}");
		conv(numA, J2, "2026-10-12T08:00:00");
		assertThat(ind("2026-10-12", "2026-10-12").path("volume").toString())
				.isEqualTo("{\"conversas_atendidas\":1,\"contatos_novos\":1,\"mensagens_recebidas\":1}");
	}

	@Test
	void ca15_5_vale_o_ultimo_pedido_por_id_e_nao_o_mais_tarde() {
		long c = conv(numA, J1);
		long u = msg(c, "user", "2026-10-12T09:00:00");
		ped(c, "2026-10-12T09:10:00").acao("nao_responder").ultima(u).salvar();
		ped(c, "2026-10-12T09:05:00").acao(null).erro("timeout").ultima(u).salvar();
		var t = t(ind("2026-10-12", "2026-10-12"));
		assertThat(t.path("rodadas").asInt()).isEqualTo(1);
		assertThat(t.path("sem_resposta").asInt()).isEqualTo(1);
	}

	// --- CA15.6: IA ligada e resolvidas ---

	// port: test_spec14_indicadores.py::test_ca14_3_numero_sem_ia_fica_fora_do_denominador
	@Test
	void ca15_6_numero_sem_pedido_real_e_sem_ia_no_modo_atual_fica_fora_do_denominador() {
		long ca = conv(numA, J1);
		long u = msg(ca, "user", "2026-10-12T09:00:00");
		ped(ca, "2026-10-12T09:00:05", u);
		msg(ca, "assistant", "2026-10-12T09:00:10");
		long cb = conv(numB, J1);
		long ub = msg(cb, "user", "2026-10-12T09:00:00");
		ped(cb, "2026-10-12T09:00:05").sombra().ultima(ub).salvar();
		msg(cb, "assistant", "2026-10-12T09:00:10");
		assertThat(ind("2026-10-12", "2026-10-12").path("ia").toString())
				.isEqualTo("{\"ligada\":true,\"conversas\":1,\"resolvidas\":1,\"taxa\":1.0}");
		var soB = ind("2026-10-12", "2026-10-12", "numero_id", String.valueOf(numB)).path("ia");
		assertThat(soB.path("ligada").asBoolean()).isFalse();
		assertThat(soB.path("conversas").asInt()).isZero();
		assertThat(soB.path("taxa").isNull()).isTrue();
	}

	// port: test_spec14_indicadores.py::test_ca14_3_atendente_ou_transferencia_nao_e_resolvida
	@Test
	void ca15_6_atendente_ou_passagem_para_humano_nao_e_resolvida() {
		long c1 = conv(numA, J1);
		long u = msg(c1, "user", "2026-10-12T09:00:00");
		ped(c1, "2026-10-12T09:00:05", u);
		msg(c1, "assistant", "2026-10-12T09:00:10");
		long c2 = conv(numA, J2);
		u = msg(c2, "user", "2026-10-12T09:00:00");
		ped(c2, "2026-10-12T09:00:05", u);
		msg(c2, "assistant", "2026-10-12T09:00:10");
		msg(c2, "atendente", "2026-10-12T09:10:00");
		long c3 = conv(numA, J3);
		u = msg(c3, "user", "2026-10-12T09:00:00");
		ped(c3, "2026-10-12T09:00:05").ultima(u).acao("transferir").salvar();
		msg(c3, "assistant", "2026-10-12T09:00:10");
		evento(c3, "2026-10-12T09:00:11", "ia");
		long c4 = conv(numA, J4);
		msg(c4, "user", "2026-10-12T09:00:00");
		assertThat(ind("2026-10-12", "2026-10-12").path("ia").toString())
				.isEqualTo("{\"ligada\":true,\"conversas\":4,\"resolvidas\":1,\"taxa\":0.25}");
	}

	// port: test_spec14_indicadores.py::test_ca14_3_modo_atual_com_ia_conta_hoje
	@Test
	void ca15_6_modo_atual_com_ia_conta_hoje_e_ontem_nao() {
		cfg(numA, "modo", "ia_primeiro");
		long c1 = conv(numA, J1);
		msg(c1, "user", "2026-10-16T09:00:00");
		msg(c1, "assistant", "2026-10-16T09:00:10");
		long c2 = conv(numA, J2);
		msg(c2, "user", "2026-10-15T09:00:00");
		msg(c2, "assistant", "2026-10-15T09:00:10");
		assertThat(ind("2026-10-15", "2026-10-16").path("ia").toString())
				.isEqualTo("{\"ligada\":true,\"conversas\":1,\"resolvidas\":1,\"taxa\":1.0}");
		cfg(numA, "modo", "sombra");
		var ia = ind("2026-10-15", "2026-10-16").path("ia");
		assertThat(ia.path("ligada").asBoolean()).isFalse();
		assertThat(ia.path("conversas").asInt()).isZero();
		assertThat(ia.path("taxa").isNull()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = {"ia_primeiro", "humano_primeiro", "so_fora_do_horario"})
	void ca15_6_os_tres_modos_reais_contam_hoje(String modo) {
		cfg(numA, "modo", modo);
		long c = conv(numA, J1);
		msg(c, "user", "2026-10-16T09:00:00");
		assertThat(ind("2026-10-16", "2026-10-16").path("ia").path("ligada").asBoolean()).isTrue();
	}

	// port: test_spec14_indicadores.py::test_mudanca_de_modo_no_meio_do_periodo
	@Test
	void ca15_6_mudanca_de_modo_no_meio_do_periodo() {
		long c1 = conv(numA, J1);
		long u = msg(c1, "user", "2026-10-12T09:00:00");
		ped(c1, "2026-10-12T09:00:05", u);
		msg(c1, "assistant", "2026-10-12T09:00:10");
		long c2 = conv(numA, J2);
		u = msg(c2, "user", "2026-10-13T09:00:00");
		ped(c2, "2026-10-13T09:00:05").sombra().ultima(u).salvar();
		msg(c2, "atendente", "2026-10-13T09:10:00");
		var d = ind("2026-10-12", "2026-10-13");
		assertThat(d.path("ia").toString()).isEqualTo("{\"ligada\":true,\"conversas\":1,\"resolvidas\":1,\"taxa\":1.0}");
		assertThat(d.path("volume").path("conversas_atendidas").asInt()).isEqualTo(2);
	}

	@Test
	void ca15_4_taxa_de_um_terco_e_0_3333() {
		for (int i = 0; i < 3; i++) {
			long c = conv(numA, "55429999900" + (50 + i) + "@s.whatsapp.net");
			long u = msg(c, "user", "2026-10-12T09:00:00");
			ped(c, "2026-10-12T09:00:05", u);
			msg(c, i == 0 ? "assistant" : "atendente", "2026-10-12T09:00:10");
		}
		assertThat(ind("2026-10-12", "2026-10-12").path("ia").toString()).isEqualTo("{\"ligada\":true,\"conversas\":3,\"resolvidas\":1,\"taxa\":0.3333}");
	}

	// --- CA15.7: transferencias ---

	// port: test_spec14_indicadores.py::test_transferencia_e_volta_a_ia_sem_resposta_do_colaborador
	@Test
	void ca15_7_volta_a_ia_antes_da_resposta_conta_sem_resposta_e_sem_amostra_de_espera() {
		long c = conv(numA, J1);
		long u = msg(c, "user", "2026-10-13T11:00:00");
		ped(c, "2026-10-13T11:00:05").ultima(u).acao("transferir").salvar();
		msg(c, "assistant", "2026-10-13T11:00:10", "vou chamar");
		evento(c, "2026-10-13T11:00:15", "ia");
		evento(c, "2026-10-13T11:20:00", "ia", "sistema", "humano", "estado_alterado", "{}");
		msg(c, "atendente", "2026-10-13T12:00:00");
		var d = ind("2026-10-13", "2026-10-13");
		assertThat(d.path("transferencias").path("total").asInt()).isEqualTo(1);
		assertThat(d.path("transferencias").path("sem_resposta").asInt()).isEqualTo(1);
		assertThat(t(d).path("espera_transferencia").toString()).isEqualTo(tempo(null, null, 0));
		assertThat(d.path("ia").path("resolvidas").asInt()).isZero();
	}

	// port: test_spec14_indicadores.py::test_transferencia_com_realerta_e_espera
	@Test
	void ca15_7_realerta_atendente_mensagem_nao_e_espera_e_transferencias_recebidas_exclui_atendente_e_painel() {
		long c = conv(numA, J1);
		msg(c, "user", "2026-10-13T11:00:00");
		evento(c, "2026-10-13T11:00:15", "sistema", "{\"motivo\": \"limite_hora\"}");
		evento(c, "2026-10-13T11:10:15", null, "sistema", null, "aviso_equipe", "{}");
		msg(c, "atendente", "2026-10-13T11:20:15");
		long c2 = conv(numA, J2);
		msg(c2, "user", "2026-10-13T11:00:00");
		evento(c2, "2026-10-13T11:01:00", "atendente_mensagem");
		msg(c2, "atendente", "2026-10-13T11:01:00");
		var d = ind("2026-10-13", "2026-10-13");
		var tr = d.path("transferencias");
		// Spec X lote 3 (DXL3.5): a equipe que escreve não é passagem; fica no contador à parte
		assertThat(tr.path("total").asInt()).isEqualTo(1);
		assertThat(tr.path("assumidas_pela_equipe").path("total").asInt()).isEqualTo(1);
		assertThat(tr.path("assumidas_pela_equipe").path("conversas").asInt()).isEqualTo(1);
		assertThat(tr.path("com_realerta").asInt()).isEqualTo(1);
		assertThat(tr.path("sem_resposta").asInt()).isZero();
		assertThat(t(d).path("espera_transferencia").toString()).isEqualTo(tempo(1200.0, 1200.0, 1));
		assertThat(linhaDoNumero(d.path("por_numero"), numA).path("transferencias_recebidas").asInt()).isEqualTo(1);
	}

	// port: test_spec14_indicadores.py::test_transferencias_por_motivo_todos_os_grupos
	@Test
	void ca15_7_por_motivo_na_ordem_do_painel_com_os_rotulos_e_silenciada_nao_conta() {
		long c = conv(numA, J1);
		msg(c, "user", "2026-10-13T08:00:00");
		int[] minuto = {0};
		java.util.function.Supplier<String> momento = () -> String.format("2026-10-13T09:%02d:00", minuto[0]++);
		evento(c, momento.get(), "ia");
		for (String m : List.of("limite_hora", "erro_ia", "muitos_turnos", "sem_telefone", "limite_custo", "nao_associado", "falha_cadastro",
				"pre_agendamento")) {
			evento(c, momento.get(), "sistema", "{\"motivo\": \"" + m + "\"}");
		}
		evento(c, momento.get(), "atendente_mensagem");
		evento(c, momento.get(), "painel");
		evento(c, momento.get(), "silenciada", "painel", "ia", "estado_alterado", "{}");
		var tr = ind("2026-10-13", "2026-10-13").path("transferencias");
		// 9 passagens da IA ou do sistema; a equipe que escreveu e a que assumiu pelo painel (2) ficam à parte
		assertThat(tr.path("total").asInt()).isEqualTo(9);
		assertThat(tr.path("assumidas_pela_equipe").path("total").asInt()).isEqualTo(2);
		var motivos = new ArrayList<String>();
		for (JsonNode m : tr.path("por_motivo")) {
			motivos.add(m.path("motivo").asString());
			// pergunta_de_saude (VE) é automático e não é gerado neste cenário
			assertThat(m.path("total").asInt()).as(m.path("motivo").asString())
					.isEqualTo("pergunta_de_saude".equals(m.path("motivo").asString()) ? 0 : 1);
		}
		assertThat(motivos).containsExactly("ia", "limite_hora", "erro_ia", "muitos_turnos", "sem_telefone", "limite_custo", "nao_associado",
				"falha_cadastro", "pergunta_de_saude", "pre_agendamento");
		assertThat(tr.path("por_motivo").get(1).path("rotulo").asString()).isEqualTo("limite de respostas por hora");
		assertThat(tr.path("por_motivo").get(5).path("rotulo").asString()).isEqualTo("limite de custo do dia");
		assertThat(tr.path("por_motivo").get(9).path("rotulo").asString()).isEqualTo("pré-agendamento: a cliente quer marcar");
	}

	@Test
	void ca15_7_motivo_fora_das_automaticas_numerico_ou_nulo_vira_sistema_no_fim_da_lista() {
		long c = conv(numA, J1);
		msg(c, "user", "2026-10-13T08:00:00");
		evento(c, "2026-10-13T09:00:00", "sistema", "{\"motivo\": \"qualquer coisa\"}");
		evento(c, "2026-10-13T09:01:00", "sistema", "{\"motivo\": 7}");
		evento(c, "2026-10-13T09:02:00", "sistema", "{\"motivo\": null}");
		evento(c, "2026-10-13T09:03:00", "ia");
		var tr = ind("2026-10-13", "2026-10-13").path("transferencias");
		assertThat(tr.path("total").asInt()).isEqualTo(4);
		var ultimo = tr.path("por_motivo").get(tr.path("por_motivo").size() - 1);
		assertThat(ultimo.path("motivo").asString()).isEqualTo("sistema");
		assertThat(ultimo.path("total").asInt()).isEqualTo(3);
	}

	@ParameterizedTest
	@ValueSource(strings = {"[]", "{\"motivo\": []}", "{\"motivo\": {}}"})
	void ca15_7_dados_json_ilegivel_de_transferencia_do_sistema_da_500_nos_indicadores_no_csv_e_no_resumo(String dados) {
		long c = conv(numA, J1);
		msg(c, "user", "2026-10-13T08:00:00");
		evento(c, "2026-10-13T09:00:00", "sistema", dados);
		for (String rota : List.of(IND, CSV)) {
			var r = obter(rota, "desde", "2026-10-13", "ate", "2026-10-13");
			assertThat(r.status()).as(rota).isEqualTo(500);
			assertThat(r.corpo()).isEqualTo("Internal Server Error");
		}
		var resumo = get(SUG + "/resumo");
		assertThat(resumo.status()).isEqualTo(500);
		assertThat(resumo.corpo()).isEqualTo("Internal Server Error");
	}

	// --- CA15.8: fora do horario ---

	private static String local(ZoneId zonaDoClock, int mes, int dia, int hora) {
		return ZonedDateTime.of(2026, mes, dia, hora, 0, 0, 0, ZoneId.of("Asia/Tokyo")).withZoneSameInstant(zonaDoClock).toLocalDateTime()
				.format(COM_SEGUNDOS);
	}

	private void conferirTokyo(ZoneId zona) {
		cfg(numA, "fuso", "Asia/Tokyo", "horario_json",
				"{\"seg\":[[\"09:00\",\"18:00\"]],\"ter\":[[\"09:00\",\"18:00\"]],\"qua\":[[\"09:00\",\"18:00\"]],\"qui\":[[\"09:00\",\"18:00\"]],"
						+ "\"sex\":[[\"09:00\",\"18:00\"]]}");
		String dentro = local(zona, 10, 13, 10);
		String fora = local(zona, 10, 14, 3);
		long c = conv(numA, J1);
		msg(c, "user", dentro);
		msg(c, "assistant", LocalDateTime.parse(dentro).plusMinutes(1).format(COM_SEGUNDOS));
		msg(c, "user", fora);
		msg(c, "assistant", LocalDateTime.parse(fora).plusMinutes(1).format(COM_SEGUNDOS));
		String de = dentro.substring(0, 10).compareTo(fora.substring(0, 10)) <= 0 ? dentro.substring(0, 10) : fora.substring(0, 10);
		String ate = dentro.substring(0, 10).compareTo(fora.substring(0, 10)) >= 0 ? dentro.substring(0, 10) : fora.substring(0, 10);
		var d = ind(de, ate);
		assertThat(t(d).path("rodadas").asInt()).isEqualTo(2);
		assertThat(d.path("fora_do_horario").toString()).isEqualTo("{\"rodadas\":1,\"respondidas\":1}");
	}

	// port: test_spec14_indicadores.py::test_fuso_do_numero_diferente_do_processo
	@Test
	void ca15_8_numero_em_toquio_10h_e_dentro_e_03h_e_fora_com_o_clock_em_sao_paulo() {
		conferirTokyo(RelogioDeTeste.ZONA);
	}

	@Test
	void ca15_8_o_mesmo_caso_com_o_clock_em_utc_da_o_mesmo_resultado() {
		relogio.definirZona(ZoneId.of("UTC"));
		relogio.definir(Instant.parse("2026-10-16T17:30:00Z"));
		conferirTokyo(ZoneId.of("UTC"));
	}

	// port: test_spec14_indicadores.py::test_horario_vazio_tudo_fora_e_config_invalida_nao_derruba
	@Test
	void ca15_8_horario_vazio_da_tudo_fora_e_json_quebrado_ou_fuso_invalido_nao_derrubam_e_avisam_no_log() {
		// no Python o numero ja nasce com a linha de config (sem ela nao ha verificador e nada e "fora")
		cfg(numA);
		long c = conv(numA, J1);
		msg(c, "user", "2026-10-13T10:00:00");
		assertThat(ind("2026-10-13", "2026-10-13").path("fora_do_horario").toString()).isEqualTo("{\"rodadas\":1,\"respondidas\":0}");
		cfg(numA, "horario_json", "{}");
		assertThat(ind("2026-10-13", "2026-10-13").path("fora_do_horario").path("rodadas").asInt()).isEqualTo(1);
		// horario_json quebrado saiu (coluna json); fica o formato inesperado e o fuso desconhecido
		cfg(numA, "horario_json", "[]", "fuso", "Marte/Olympus");
		assertThat(obter(IND, "desde", "2026-10-13", "ate", "2026-10-13").status()).isEqualTo(200);
		assertThat(ind("2026-10-13", "2026-10-13").path("fora_do_horario").path("rodadas").asInt()).isEqualTo(1);
		assertThat(log.tudo()).contains("WARNING");
	}

	// --- CA15.9: saude e sombra ---

	// port: test_spec32_modos.py::test_ca32_7_saude_traz_modo_e_papel_dos_ativos
	@Test
	void ca15_9_saude_traz_modo_e_papel_dos_ativos_e_sem_config_vale_desligado_atendimento_sem_escrever() {
		cfg(numA, "modo", "so_fora_do_horario");
		jdbc.sql("DELETE FROM atendimento_config WHERE numero_id = ?").param(numB).update();
		var lista = ind("2026-10-12", "2026-10-14").path("saude").path("numeros").path("lista");
		var a = linhaDoNumero(lista, numA);
		var b = linhaDoNumero(lista, numB);
		assertThat(a.path("modo").asString()).isEqualTo("so_fora_do_horario");
		assertThat(a.path("papel").asString()).isEqualTo("atendimento");
		assertThat(b.path("modo").asString()).isEqualTo("desligado");
		assertThat(b.path("papel").asString()).isEqualTo("atendimento");
		assertThat(a.propertyNames()).containsExactly("numero_id", "apelido", "status", "status_em", "modo", "papel");
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config WHERE numero_id = ?").param(numB).query(Long.class).single()).isZero();
	}

	// port: test_spec32_modos.py::test_ca32_7_polling_so_saude_igual_ao_completo
	@Test
	void ca15_9_polling_so_saude_igual_ao_completo() {
		cfg(numB, "modo", "sombra", "papel", "comandos");
		var cheio = ind("2026-10-12", "2026-10-14");
		var so = ind("2026-10-12", "2026-10-14", "so_saude", "true");
		assertThat(so.propertyNames()).containsExactly("saude", "sombra");
		assertThat(so.path("saude").path("numeros")).isEqualTo(cheio.path("saude").path("numeros"));
		var b = linhaDoNumero(so.path("saude").path("numeros").path("lista"), numB);
		assertThat(b.path("modo").asString()).isEqualTo("sombra");
		assertThat(b.path("papel").asString()).isEqualTo("comandos");
	}

	// port: test_spec32_modos.py::test_ca32_7_inativo_fora_da_lista_e_filtro_por_numero_isola
	@Test
	void ca15_9_inativo_fora_da_lista_filtro_isola_e_conectados_conta_so_status_conectado() {
		jdbc.sql("UPDATE numero SET ativo = FALSE WHERE id = ?").param(numB).update();
		var lista = ind("2026-10-12", "2026-10-14").path("saude").path("numeros").path("lista");
		assertThat(linhaDoNumero(lista, numA)).isNotNull();
		assertThat(linhaDoNumero(lista, numB)).isNull();
		jdbc.sql("UPDATE numero SET ativo = TRUE WHERE id = ?").param(numB).update();
		var so = ind("2026-10-12", "2026-10-14", "numero_id", String.valueOf(numA)).path("saude").path("numeros").path("lista");
		assertThat(so.size()).isEqualTo(1);
		assertThat(so.get(0).path("numero_id").asLong()).isEqualTo(numA);
		jdbc.sql("UPDATE numero SET status = 'desconectado' WHERE id = ?").param(numB).update();
		var n = ind("2026-10-12", "2026-10-14").path("saude").path("numeros");
		long esperados = jdbc.sql("SELECT count(*) FROM numero WHERE ativo = TRUE AND status = 'conectado'").query(Long.class).single();
		assertThat(n.path("conectados").asLong()).isEqualTo(esperados);
	}

	@Test
	void ca15_9_falhas_e_descartadas_na_ordem_do_most_common_e_enviando_nao_e_descarte() {
		long c = conv(numA, J1);
		for (String erro : List.of("zeta", "meio", "alfa", "meio")) {
			ped(c, "2026-10-12T09:00:00").acao(null).erro(erro).salvar();
		}
		for (String d : List.of("x_primeiro", "y_depois", "y_depois", "enviando")) {
			ped(c, "2026-10-12T09:01:00").descartada(d).salvar();
		}
		var s = ind("2026-10-12", "2026-10-12").path("saude");
		assertThat(s.path("falhas").toString()).isEqualTo("{\"total\":4,\"por_codigo\":{\"meio\":2,\"zeta\":1,\"alfa\":1}}");
		assertThat(s.path("descartadas").toString()).isEqualTo("{\"total\":3,\"por_motivo\":{\"y_depois\":2,\"x_primeiro\":1}}");
		assertThat(s.path("pedidos").asInt()).isEqualTo(8);
	}

	@Test
	void ca15_9_sombra_conta_so_sombra_concluido_pela_hora_do_pedido_e_taxa_boa_com_4_casas() {
		long c = conv(numA, J1);
		ped(c, "2026-10-12T09:00:00").sombra().avaliacao("boa").salvar();
		ped(c, "2026-10-12T09:01:00").sombra().avaliacao("ruim").salvar();
		ped(c, "2026-10-12T09:02:00").sombra().avaliacao("aceitavel").salvar();
		ped(c, "2026-10-12T09:03:00").sombra().salvar();
		ped(c, "2026-10-12T09:04:00").sombra().aberto().avaliacao("boa").salvar();
		ped(c, "2026-10-12T09:05:00").avaliacao("boa").salvar();
		ped(c, "2026-10-11T23:59:59").sombra().avaliacao("boa").salvar();
		ped(c, "2026-10-13T00:00:00").sombra().avaliacao("boa").salvar();
		assertThat(ind("2026-10-12", "2026-10-12").path("sombra").toString()).isEqualTo("{\"avaliadas\":3,\"boa\":1,\"taxa_boa\":0.3333}");
	}
}
