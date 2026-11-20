package br.com.confirmia.assistente.custos;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.conversas.BaseDeConversas;
import tools.jackson.databind.JsonNode;

/**
 * CA06.14 (parte da conversa): {@code GET /api/conversas/{id}/custos} devolve {@code hoje}, {@code mes}, {@code total},
 * {@code limite_diario_usd} e um {@code por_dia} de 30 dias em ordem terminando hoje, só da conversa (filtro por
 * {@code conversa_id}, nunca por jid). Portado de test_qa_custos.py (custos da conversa) e test_spec29 (CA29.6).
 */
class CustosDaConversaTest extends BaseDeConversas {

	private static final LocalDateTime HOJE = LocalDateTime.of(2026, 10, 15, 12, 0, 0);

	private long a;

	@BeforeEach
	void conversa() {
		relogio.definir(HOJE);
		a = novaConversa(JID_A);
	}

	private JsonNode custos(long id) {
		return ok(leitura(url(id, "/custos")));
	}

	@Test
	void ca06_14_formato_chaves_e_30_dias_terminando_hoje_com_os_zerados_presentes() {
		var c = custos(a);
		assertThat(chaves(c)).containsExactly("hoje", "mes", "total", "limite_diario_usd", "por_dia");
		assertThat(c.get("por_dia").size()).isEqualTo(30);
		assertThat(c.get("por_dia").get(0).get("dia").asString()).isEqualTo("2026-09-16");
		assertThat(c.get("por_dia").get(29).get("dia").asString()).isEqualTo("2026-10-15");
		assertThat(chaves(c.get("por_dia").get(0))).containsExactly("dia", "custo");
		c.get("por_dia").forEach(d -> assertThat(d.get("custo").asDouble()).isZero());
		assertThat(c.get("hoje").asDouble()).isZero();
		assertThat(c.get("total").asDouble()).isZero();
		assertThat(c.get("limite_diario_usd").isNull()).isTrue();
	}

	@Test
	void ca06_14_hoje_mes_total_e_por_dia_so_da_conversa_e_o_total_inclui_o_que_saiu_da_janela() {
		uso(JID_A, a, null, "m", 1.0, "2026-10-15T09:00:00");
		uso(JID_A, a, null, "m", 2.0, "2026-10-10T09:00:00");
		uso(JID_A, a, null, "m", 4.0, "2026-09-20T09:00:00"); // mês passado, dentro dos 30 dias
		uso(JID_A, a, null, "m", 8.0, "2026-08-01T09:00:00"); // fora dos 30 dias: só no total
		sql("UPDATE conversa SET limite_diario_usd = 2.5 WHERE id = ?", a);
		var c = custos(a);
		assertThat(c.get("hoje").asDouble()).isEqualTo(1.0);
		assertThat(c.get("mes").asDouble()).isEqualTo(3.0);
		assertThat(c.get("total").asDouble()).isEqualTo(15.0);
		assertThat(c.get("limite_diario_usd").asDouble()).isEqualTo(2.5);
		assertThat(c.get("por_dia").get(29).get("custo").asDouble()).isEqualTo(1.0);
		assertThat(c.get("por_dia").get(24).get("dia").asString()).isEqualTo("2026-10-10");
		assertThat(c.get("por_dia").get(24).get("custo").asDouble()).isEqualTo(2.0);
		assertThat(c.get("por_dia").get(4).get("dia").asString()).isEqualTo("2026-09-20");
		assertThat(c.get("por_dia").get(4).get("custo").asDouble()).isEqualTo(4.0);
		// port: test_custos_da_conversa_isolado
	}

	@Test
	void ca06_14_nao_soma_o_uso_de_outra_conversa_nem_o_do_mesmo_jid_em_outro_numero_nem_sem_conversa_id() {
		long n2 = numero("outro", "Outro Número", 0, 1, "desconhecido");
		long linha = novaConversa(n2, JID_A, 1);
		long b = novaConversa(JID_B);
		uso(JID_A, a, null, "m", 1.0, "2026-10-15T09:00:00");
		uso(JID_A, linha, null, "m", 50.0, "2026-10-15T09:00:00");
		uso(JID_A, null, null, "m", 70.0, "2026-10-15T09:00:00");
		uso(JID_B, b, null, "m", 90.0, "2026-10-15T09:00:00");
		var r = leitura(url(a, "/custos"));
		var c = ok(r);
		assertThat(c.get("hoje").asDouble()).isEqualTo(1.0);
		assertThat(c.get("total").asDouble()).isEqualTo(1.0);
		assertThat(c.get("por_dia").get(29).get("custo").asDouble()).isEqualTo(1.0);
		assertThat(texto(r)).doesNotContain("50.0").doesNotContain("70.0").doesNotContain("90.0");
		assertThat(custos(linha).get("total").asDouble()).isEqualTo(50.0);
	}

	@Test
	void ca06_14_o_por_dia_soma_varias_linhas_do_mesmo_dia() {
		uso(JID_A, a, null, "m", 0.25, "2026-10-14T01:00:00");
		uso(JID_A, a, null, "m", 0.5, "2026-10-14T23:59:59");
		assertThat(custos(a).get("por_dia").get(28).get("custo").asDouble()).isEqualTo(0.75);
	}

	@Test
	void ca06_14_as_bordas_de_texto_de_hoje_e_do_mes_valem_como_no_detalhe() {
		uso(JID_A, a, null, "m", 1.0, "2026-10-15T00:00:00");
		uso(JID_A, a, null, "m", 2.0, "2026-10-14T23:59:59");
		uso(JID_A, a, null, "m", 4.0, "2026-10-01T00:00:00");
		uso(JID_A, a, null, "m", 8.0, "2026-09-30T23:59:59");
		var c = custos(a);
		assertThat(c.get("hoje").asDouble()).isEqualTo(1.0);
		assertThat(c.get("mes").asDouble()).isEqualTo(7.0);
		assertThat(c.get("total").asDouble()).isEqualTo(15.0);
	}

	@Test
	void ca06_14_os_numeros_saem_no_texto_do_repr_do_python() {
		sql("UPDATE conversa SET limite_diario_usd = 0.0005 WHERE id = ?", a);
		uso(JID_A, a, null, "m", 0.0005, "2026-10-15T09:00:00");
		uso(JID_A, a, null, "m", 0.00001, "2026-10-14T09:00:00");
		uso(JID_A, a, null, "m", 2.0, "2026-10-13T09:00:00");
		var texto = compacto(leitura(url(a, "/custos")));
		assertThat(texto).contains("\"hoje\":0.0005,").contains("\"limite_diario_usd\":0.0005,");
		assertThat(texto).contains("{\"dia\":\"2026-10-14\",\"custo\":1e-05}");
		assertThat(texto).contains("{\"dia\":\"2026-10-13\",\"custo\":2.0}");
		assertThat(texto).contains("{\"dia\":\"2026-10-12\",\"custo\":0.0}");
	}

	@Test
	void ca06_14_conversa_inexistente_da_404_e_os_digitos_do_telefone_sao_so_um_id_inexistente() {
		espera(leitura(url(987654, "/custos")), 404, NAO_ENCONTRADA);
		espera(leitura("/api/conversas/" + MEU_NUMERO + "/custos"), 404, NAO_ENCONTRADA);
		uso(JID_A, a, null, "m", 1.0, "2026-10-15T09:00:00");
		assertThat(custos(a).get("hoje").asDouble()).isEqualTo(1.0);
		// port: test_custos_da_conversa_por_numero_sem_sufixo
	}

	@ParameterizedTest(name = "id={0}")
	@ValueSource(strings = { "status%40broadcast", "abc", "1.5", "0", "-1", "9223372036854775808" })
	void ca06_14_id_invalido_da_422_e_nunca_500(String id) {
		var r = leitura("/api/conversas/" + id + "/custos");
		assertThat(status(r)).as(texto(r)).isEqualTo(422);
		// port: test_custos_da_conversa_inexistente_ou_malformada
	}

	@Test
	void ca06_14_sem_token_da_401_e_a_leitura_nao_grava_auditoria() {
		espera(obter(url(a, "/custos"), null), 401, AUSENTE);
		custos(a);
		assertThat(auditoriaTodas()).isEmpty();
	}
}
