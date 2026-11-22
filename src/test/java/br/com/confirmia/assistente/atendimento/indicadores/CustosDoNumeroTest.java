package br.com.confirmia.assistente.atendimento.indicadores;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;

/**
 * CA15.19 e CA15.14 (spec 15): GET /api/atendimento/numeros/{numero_id}/custos com o provedor empresa (o padrao). Portes de
 * test_spec12_nuvem.py::test_custos_do_numero_soma_so_as_conversas_dele e test_custos_numero_sem_conversas_e_inexistente. O texto cru
 * vem do oraculo Python (fixtures custos-a.json e custos-b.json: total() com a soma compensada do SQLite, 0.30000000000000004 e 3.3).
 * Se a 14 ja portou a rota (ela esta na 14 e na 15, ver a secao "Interface esperada"), estes viram regressao.
 */
class CustosDoNumeroTest extends BaseDosIndicadores {

	static final String CUSTOS = "/numeros/%d/custos";

	private void semearUso() {
		long a1 = conv(numA, J1);
		long a2 = conv(numA, J2);
		long b1 = conv(numB, J1);
		inserirUso(a1, J1, 0.10, "2026-10-16T00:00:01");
		inserirUso(a2, J2, 0.20, "2026-10-16T14:30:00");
		inserirUso(a1, J1, 1.00, "2026-10-15T14:30:00");
		inserirUso(a1, J1, 2.00, "2026-09-17T00:00:00");
		inserirUso(a1, J1, 4.00, "2026-09-16T23:59:59");
		inserirUso(b1, J1, 8.00, "2026-10-16T09:00:00");
		jdbc.sql("INSERT INTO uso (conversa_id, jid, modelo, tipo, custo_usd, criado_em) VALUES (NULL, ?, 'm', 'atendimento_resposta', 16.0, "
				+ "'2026-10-16T09:00:00')").param(J1).update();
	}

	// port: test_spec12_nuvem.py::test_custos_do_numero_soma_so_as_conversas_dele
	@Test
	void ca15_19_soma_so_as_conversas_do_numero_29_dias_atras_as_00_00_dentro_e_30_dias_as_23_59_59_fora_texto_cru() {
		semearUso();
		var r = get(String.format(CUSTOS, numA));
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo(recurso("custos-a.json"));
		assertThat(r.json().path("desde").asString()).isEqualTo("2026-09-17");
		assertThat(get(String.format(CUSTOS, numB)).corpo()).isEqualTo(recurso("custos-b.json"));
	}

	@Test
	void ca15_19_chaves_na_ordem_e_reais_em_texto_cru() {
		semearUso();
		var r = get(String.format(CUSTOS, numA));
		assertThat(r.json().propertyNames()).containsExactly("provedor", "hoje", "ultimos_30_dias", "desde");
		assertThat(r.corpo()).contains("\"hoje\":0.30000000000000004").contains("\"ultimos_30_dias\":3.3");
	}

	// port: test_spec12_nuvem.py::test_custos_numero_sem_conversas_e_inexistente
	@Test
	void ca15_14_numero_sem_uso_da_0_0_real_no_texto_cru_e_provedor_empresa() {
		var r = get(String.format(CUSTOS, numA));
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("{\"provedor\":\"empresa\",\"hoje\":0.0,\"ultimos_30_dias\":0.0,\"desde\":\"2026-09-17\"}");
	}

	@Test
	void ca15_19_numero_inexistente_404_e_id_invalido_422() {
		var r = get(String.format(CUSTOS, 999999));
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.corpo()).isEqualTo("{\"detail\":\"Número não encontrado\"}");
		assertThat(get("/numeros/abc/custos").status()).isEqualTo(422);
		assertThat(get("/numeros/0/custos").status()).isEqualTo(422);
		assertThat(get("/numeros/1.5/custos").status()).isEqualTo(422);
		assertThat(get("/numeros/-1/custos").status()).isEqualTo(422);
	}

	@ParameterizedTest
	@ValueSource(strings = { "2026-10-16T00:00:00", "2026-10-16T23:59:59" })
	void ca15_19_o_hoje_e_o_dia_do_clock_inclusive_nas_duas_pontas(String momento) {
		long c = conv(numA, J1);
		inserirUso(c, J1, 1.5, momento);
		inserirUso(c, J1, 2.0, "2026-10-15T23:59:59");
		var j = get(String.format(CUSTOS, numA)).json();
		assertThat(j.path("hoje").asDouble()).isEqualTo(1.5);
		assertThat(j.path("ultimos_30_dias").asDouble()).isEqualTo(3.5);
	}

	@Test
	void ca15_11_virada_do_dia_o_hoje_dos_custos_e_o_do_clock_e_nao_o_do_utc() {
		relogio.definir(Instant.parse("2026-11-01T02:30:00Z"));
		long c = conv(numA, J1);
		inserirUso(c, J1, 1.5, "2026-10-31T23:00:00");
		inserirUso(c, J1, 3.0, "2026-11-01T00:30:00");
		var j = get(String.format(CUSTOS, numA)).json();
		assertThat(j.path("desde").asString()).isEqualTo("2026-10-02");
		assertThat(j.path("hoje").asDouble()).as("hoje = 31/10 no fuso do Clock: o uso de 01/11 e do futuro e entra no periodo, nao no hoje")
			.isEqualTo(4.5);
	}

	@Test
	void ca15_19_a_rota_nao_chama_ninguem_nem_a_nuvem_nem_a_empresa() {
		semearUso();
		get(String.format(CUSTOS, numA));
		assertThat(PonteDasFalsas.anthropicPedidos()).isZero();
		assertThat(envios()).isEmpty();
	}
}
