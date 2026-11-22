package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.JsonNode;

/**
 * CA15.12 (spec 15): GET /api/atendimento/indicadores/sem-resposta, com o relogio na sexta 16/10/2026 14:30. Portes de
 * test_spec14_indicadores.py (test_ca14_6_*, test_unicode_e_texto_enorme_no_apelido_e_na_previa). O texto cru do banco vazio vem do
 * oraculo (fixture sr-vazio.json).
 */
class SemRespostaAgoraTest extends BaseDosIndicadores {

	// port: test_spec14_indicadores.py::test_ca14_6_quem_entra_e_quem_nao_entra
	@Test
	void ca15_12_quem_entra_e_quem_nao_entra_na_ordem_da_espera() {
		var ids = new java.util.LinkedHashMap<String, Long>();
		ids.put("lista", conv(numA, "5542900000001@s.whatsapp.net", "2026-10-01T08:00:00", "ia", "Lista"));
		msg(ids.get("lista"), "assistant", "2026-10-16T13:40:00");
		msg(ids.get("lista"), "user", "2026-10-16T13:50:00", "primeira");
		msg(ids.get("lista"), "user", "2026-10-16T14:00:00", "segunda");
		ids.put("silenciada", conv(numA, "5542900000002@s.whatsapp.net", "2026-10-01T08:00:00", "silenciada", "Cliente"));
		ids.put("bloqueada", conv(numA, "5542900000003@s.whatsapp.net"));
		bloquearNoBanco(numA, "5542900000003@s.whatsapp.net");
		ids.put("pedido", conv(numA, "5542900000004@s.whatsapp.net"));
		ids.put("futuro", conv(numA, "5542900000005@s.whatsapp.net", "2026-10-01T08:00:00", "ia", "Cliente", "responder_em", "2026-10-16T14:31:00"));
		ids.put("recente", conv(numA, "5542900000006@s.whatsapp.net"));
		for (String nome : List.of("silenciada", "bloqueada", "pedido", "futuro")) {
			msg(ids.get(nome), "user", "2026-10-16T13:00:00");
		}
		msg(ids.get("recente"), "user", "2026-10-16T14:20:00");
		ped(ids.get("pedido"), "2026-10-16T13:00:10").aberto().salvar();
		ids.put("transferida", conv(numA, "5542900000007@s.whatsapp.net", "2026-10-01T08:00:00", "humano", "Cliente", "aguardando_humano_desde",
				"2026-10-16T13:30:00"));
		msg(ids.get("transferida"), "user", "2026-10-16T13:29:00");
		msg(ids.get("transferida"), "assistant", "2026-10-16T13:30:00", "vou chamar um atendente");
		ids.put("respondida", conv(numA, "5542900000008@s.whatsapp.net", "2026-10-01T08:00:00", "humano", "Cliente"));
		msg(ids.get("respondida"), "user", "2026-10-16T13:00:00");
		msg(ids.get("respondida"), "atendente", "2026-10-16T13:05:00");
		ids.put("colaborador_sumiu", conv(numA, "5542900000009@s.whatsapp.net", "2026-10-01T08:00:00", "humano", "Cliente"));
		msg(ids.get("colaborador_sumiu"), "atendente", "2026-10-16T12:00:00");
		msg(ids.get("colaborador_sumiu"), "user", "2026-10-16T12:30:00");
		ids.put("vencido", conv(numA, "5542900000010@s.whatsapp.net", "2026-10-01T08:00:00", "ia", "Cliente", "responder_em", "2026-10-16T14:00:00"));
		msg(ids.get("vencido"), "user", "2026-10-16T14:10:00");

		var sr = ok(SR);
		var ordem = new ArrayList<Long>();
		JsonNode lista = null;
		JsonNode transferida = null;
		for (JsonNode c : sr.path("conversas")) {
			ordem.add(c.path("conversa_id").asLong());
			if (c.path("conversa_id").asLong() == ids.get("lista")) {
				lista = c;
			}
			if (c.path("conversa_id").asLong() == ids.get("transferida")) {
				transferida = c;
			}
		}
		assertThat(ordem).containsExactly(ids.get("colaborador_sumiu"), ids.get("transferida"), ids.get("lista"), ids.get("vencido"));
		assertThat(sr.path("total").asInt()).isEqualTo(4);
		assertThat(sr.path("sem_resposta_min").asInt()).isEqualTo(15);
		assertThat(lista.path("desde").asString()).isEqualTo("2026-10-16T13:50:00");
		assertThat(lista.path("ultima_mensagem").asString()).isEqualTo("segunda");
		assertThat(transferida.path("desde").asString()).isEqualTo("2026-10-16T13:30:00");
		assertThat(transferida.path("estado").asString()).isEqualTo("humano");
		assertThat(lista.propertyNames()).containsExactly("conversa_id", "numero_id", "numero_apelido", "nome", "estado", "desde", "ultima_em",
				"ultima_mensagem");
		String texto = obter(SR).corpo();
		assertThat(texto).doesNotContain("@s.whatsapp.net").doesNotContain("5542900000").doesNotContain(A_TEL);
	}

	// port: test_spec14_indicadores.py::test_ca14_6_limite_padrao_maximo_e_invalido
	@Test
	void ca15_12_limite_padrao_50_maximo_200_e_invalidos_dao_422() {
		for (int i = 0; i < 60; i++) {
			long c = conv(numA, String.format("55429100%05d@s.whatsapp.net", i));
			msg(c, "user", String.format("2026-10-16T%02d:%02d:00", 10 + i / 60, i % 60));
		}
		var sr = ok(SR);
		assertThat(sr.path("total").asInt()).isEqualTo(60);
		assertThat(sr.path("conversas").size()).isEqualTo(50);
		assertThat(ok(SR, "limite", "200").path("conversas").size()).isEqualTo(60);
		assertThat(ok(SR, "limite", "1").path("conversas").size()).isEqualTo(1);
		for (String ruim : List.of("0", "201", "-1", "abc")) {
			assertThat(obter(SR, "limite", ruim).status()).as(ruim).isEqualTo(422);
		}
	}

	// port: test_spec14_indicadores.py::test_ca14_6_previa_de_midia_como_nas_conversas
	@Test
	void ca15_12_previa_da_midia_sai_com_o_marcador() {
		long c = conv(numA, J1);
		msg(c, "user", "2026-10-16T13:00:00", "[16/10/2026 13:00] [imagem] olha isso");
		assertThat(ok(SR).path("conversas").get(0).path("ultima_mensagem").asString()).isEqualTo("[imagem] olha isso");
	}

	// port: test_spec14_indicadores.py::test_ca14_6_sem_conversas_lista_vazia (texto cru, igual ao do Python)
	@Test
	void ca15_12_banco_vazio_da_total_0_em_texto_cru() {
		var r = obter(SR);
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo(recurso("sr-vazio.json"));
		assertThat(r.corpo()).isEqualTo("{\"total\":0,\"sem_resposta_min\":15,\"conversas\":[]}");
	}

	// port: test_spec14_indicadores.py::test_ca14_6_cliente_escreve_depois_da_transferencia_espera_conta_da_transferencia
	@Test
	void ca15_12_cliente_que_escreve_depois_da_transferencia_nao_zera_a_espera() {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 10, 25, 0));
		long c = conv(numA, J1, "2026-10-01T08:00:00", "humano", "Cliente", "aguardando_humano_desde", "2026-10-16T10:00:00");
		msg(c, "user", "2026-10-16T09:59:00");
		msg(c, "assistant", "2026-10-16T10:00:00", "vou chamar um atendente");
		msg(c, "user", "2026-10-16T10:20:00", "alô?");
		assertThat(ok(SR).path("conversas").get(0).path("desde").asString()).isEqualTo("2026-10-16T10:00:00");
	}

	// port: test_spec14_indicadores.py::test_ca14_6_nao_responder_sai_da_lista
	@Test
	void ca15_12_nao_responder_que_cobre_a_ultima_mensagem_tira_e_o_de_mensagem_anterior_nao() {
		long c = conv(numA, J1);
		msg(c, "user", "2026-10-16T13:00:00", "ok, obrigado");
		long u = msg(c, "user", "2026-10-16T13:00:05", "👍");
		ped(c, "2026-10-16T13:00:15").acao("nao_responder").ultima(u).salvar();
		long c2 = conv(numA, J2);
		long u2 = msg(c2, "user", "2026-10-16T12:00:00");
		ped(c2, "2026-10-16T12:00:15").acao("nao_responder").ultima(u2).salvar();
		msg(c2, "user", "2026-10-16T13:00:00", "e aí?");
		var itens = ok(SR).path("conversas");
		assertThat(itens.size()).isEqualTo(1);
		assertThat(itens.get(0).path("conversa_id").asLong()).isEqualTo(c2);
	}

	@Test
	void ca15_12_nao_responder_do_modo_sombra_nao_tira_a_conversa() {
		long c = conv(numA, J1);
		long u = msg(c, "user", "2026-10-16T13:00:05");
		ped(c, "2026-10-16T13:00:15").acao("nao_responder").ultima(u).sombra().salvar();
		assertThat(ok(SR).path("total").asInt()).isEqualTo(1);
	}

	@Test
	void ca15_12_desde_e_a_mais_antiga_entre_a_rodada_em_aberto_e_a_transferencia() {
		// a transferencia (13:00) e mais antiga que a rodada em aberto (13:50): vale 13:00; se fosse mais nova, valeria a rodada
		long c = conv(numA, J1, "2026-10-01T08:00:00", "humano", "Cliente", "aguardando_humano_desde", "2026-10-16T13:00:00");
		msg(c, "assistant", "2026-10-16T13:00:00");
		msg(c, "user", "2026-10-16T13:50:00");
		long c2 = conv(numA, J2, "2026-10-01T08:00:00", "humano", "Cliente", "aguardando_humano_desde", "2026-10-16T14:00:00");
		msg(c2, "user", "2026-10-16T13:20:00");
		msg(c2, "user", "2026-10-16T13:25:00");
		var m = new java.util.HashMap<Long, String>();
		for (JsonNode i : ok(SR).path("conversas")) {
			m.put(i.path("conversa_id").asLong(), i.path("desde").asString());
		}
		assertThat(m).containsEntry(c, "2026-10-16T13:00:00").containsEntry(c2, "2026-10-16T13:20:00");
	}

	// port: test_spec14_indicadores.py::test_unicode_e_texto_enorme_no_apelido_e_na_previa
	@Test
	void ca15_12_unicode_e_texto_enorme_previa_de_100_pontos_de_codigo_com_nulo_e_rtl_preservados() {
		jdbc.sql("UPDATE numero SET apelido = ? WHERE id = ?").params("Vendas שלום 😀 ç" + "x".repeat(5000), numA).update();
		long c = conv(numA, J1, "2026-10-01T08:00:00", "ia", "Zoë ‮😀");
		msg(c, "user", "2026-10-16T13:00:00", "olá 😀 שלום \u0000 " + "é".repeat(10_000));
		var d = ind("2026-10-16", "2026-10-16");
		boolean achou = false;
		for (JsonNode n : d.path("por_numero")) {
			achou |= n.path("apelido").asString().startsWith("Vendas");
		}
		assertThat(achou).isTrue();
		var item = ok(SR).path("conversas").get(0);
		String previa = item.path("ultima_mensagem").asString();
		assertThat(previa.codePointCount(0, previa.length())).isEqualTo(100);
		assertThat(previa).endsWith("…").contains("שלום").contains("\u0000");
		assertThat(item.path("nome").asString()).isEqualTo("Zoë ‮😀");
		var r = csv("2026-10-16", "2026-10-16");
		assertThat(new String(r.bytes(), java.nio.charset.StandardCharsets.UTF_8)).contains("😀");
	}

	@ParameterizedTest
	@ValueSource(strings = { "numero_id=999999" })
	void ca15_12_filtro_de_numero_inexistente_da_404(String query) {
		var r = get(SR + "?" + query);
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.corpo()).isEqualTo("{\"detail\":\"Número não encontrado\"}");
	}

	@Test
	void ca15_12_ordenacao_pelo_texto_cru_de_desde_e_depois_por_conversa_id() {
		long a = conv(numA, J1);
		long b = conv(numA, J2);
		long c = conv(numA, J3);
		msg(a, "user", "2026-10-16T13:00:00");
		msg(b, "user", "2026-10-16T13:00:00");
		msg(c, "user", "2026-10-16T12:00:00");
		var ordem = new ArrayList<Long>();
		for (JsonNode i : ok(SR).path("conversas")) {
			ordem.add(i.path("conversa_id").asLong());
		}
		assertThat(ordem).containsExactly(c, a, b);
	}
}
