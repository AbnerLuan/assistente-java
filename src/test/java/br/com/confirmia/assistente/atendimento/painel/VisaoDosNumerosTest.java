package br.com.confirmia.assistente.atendimento.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA14.12 a CA14.14 e CA14.16: {@code /comandos}, {@code /modos}, {@code /numeros/resumo}, {@code /numeros/{id}/custos} e
 * {@code /aguardando}. Portado de test_spec32_modos.py (test_ca32_6_*), test_spec38_resumo.py (44), test_spec39_lista_aguardando.py
 * (10), test_spec41_servidor.py (test_ca41_1_*), test_spec12_nuvem.py (custos do numero) e test_qa_spec07_alertas.py.
 */
class VisaoDosNumerosTest extends BaseDoPainelDoAtendimento {

	private static final String TODOS_OS_DIAS = "{\"seg\":[[\"00:00\",\"23:59\"]],\"ter\":[[\"00:00\",\"23:59\"]],\"qua\":[[\"00:00\",\"23:59\"]],"
			+ "\"qui\":[[\"00:00\",\"23:59\"]],\"sex\":[[\"00:00\",\"23:59\"]],\"sab\":[[\"00:00\",\"23:59\"]],\"dom\":[[\"00:00\",\"23:59\"]]}";


	private tools.jackson.databind.JsonNode linha(long numeroId) {
		tokenDoDono = tokenDoDono(); // o token de 1 h acompanha o relogio que o teste move
		for (var l : get("/numeros/resumo").json()) {
			if (l.get("numero_id").asLong() == numeroId) {
				return l;
			}
		}
		throw new AssertionError("sem linha do numero " + numeroId);
	}

	// --- CA14.12 ---

	@Test
	void ca14_12_comandos_devolve_numero_id_ou_null_e_gateway_ativo() {
		var r = get("/comandos");
		assertThat(r.corpo()).isEqualTo("{\"numero_id\":null,\"gateway_ativo\":false}");
		config(numA, "papel", "comandos");
		assertThat(get("/comandos").corpo()).isEqualTo("{\"numero_id\":" + numA + ",\"gateway_ativo\":false}");
		empresa.gateway = true;
		assertThat(get("/comandos").json().get("gateway_ativo").asBoolean()).isTrue();
	}

	@Test
	void ca14_12_modos_em_ordem_de_id_com_inativos_e_sem_criar_linha_para_numero_sem_config() {
		long c = semearNumero("atend-c", "C", 0, 0, "conectado", "5500000000024", null);
		jdbc.sql("DELETE FROM atendimento_config WHERE numero_id = ?").param(c).update();
		config(numB, "modo", "sombra");
		var r = get("/modos");
		assertThat(r.status()).isEqualTo(200);
		var ids = new java.util.ArrayList<Long>();
		r.json().forEach(l -> ids.add(l.get("numero_id").asLong()));
		assertThat(ids).isSorted().contains(numA, numB, c);
		assertThat(chaves(r.json().get(0))).containsExactly("numero_id", "modo", "papel");
		for (var l : r.json()) {
			if (l.get("numero_id").asLong() == c) {
				assertThat(l.get("modo").asString()).isEqualTo("desligado");
				assertThat(l.get("papel").asString()).isEqualTo("atendimento");
			}
		}
		assertThat(contar("atendimento_config", "numero_id = ?", c)).as("sem criar linha").isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "POST", "PUT", "DELETE" })
	void ca14_12_nao_ha_escrita_em_comandos_nem_modos_405(String metodo) {
		for (String rota : List.of("/comandos", "/modos")) {
			assertThat(http(metodo, API + rota, tokenDoDono, "{}").status()).as(metodo + " " + rota).isEqualTo(405);
		}
	}

	// --- CA14.13 ---

	@Test
	void ca14_13_unitario_sem_horario_pela_verdade_do_python() {
		for (String json : List.of("{}", "{\"seg\":[]}", "{\"seg\":\"\"}", "{\"seg\":0}", "{\"seg\":0.0}", "{\"seg\":{}}", "{\"seg\":null}",
				"{\"seg\":false}", "{\"feriados\":[\"2026-12-25\"]}", "{\"feriados\":[\"2026-12-25\"],\"seg\":[]}", "[]", "5", "null",
				"\"x\"", "{corrompido", "")) {
			assertThat(ResumoDosNumeros.semHorario(json)).as(json).isTrue();
		}
		for (String json : List.of("{\"seg\":[[\"08:00\",\"12:00\"]]}", "{\"seg\":1}", "{\"seg\":\"x\"}", "{\"dom\":true}",
				"{\"sab\":[[\"08:00\",\"12:00\"]],\"seg\":[]}")) {
			assertThat(ResumoDosNumeros.semHorario(json)).as(json).isFalse();
		}
	}

	@Test
	void ca14_13_uma_linha_por_numero_em_ordem_de_id_com_as_chaves_e_sem_jid_do_grupo() {
		config(numA, "grupo_interno_jid", GRUPO_A);
		var r = get("/numeros/resumo");
		assertThat(r.status()).isEqualTo(200);
		assertThat(chaves(r.json().get(0))).containsExactly("numero_id", "modo", "papel", "horario", "grupo_configurado", "aguardando",
				"sugestoes_sem_avaliacao", "ia_responde", "motivo");
		assertThat(linha(numA).get("grupo_configurado").asBoolean()).isTrue();
		assertThat(r.corpo()).doesNotContain(GRUPO_A);
		assertThat(evo.chamadas("grupos")).isEmpty();
	}

	@Test
	void ca14_13_motivo_na_prioridade_inativo_comandos_desligado_sombra_sem_provedor_modos_fixos_e_horario() {
		jdbc.sql("UPDATE numero SET ativo = 0 WHERE id = ?").param(numB).update();
		config(numB, "papel", "comandos");
		assertThat(linha(numB).get("motivo").asString()).isEqualTo("inativo");
		jdbc.sql("UPDATE numero SET ativo = 1 WHERE id = ?").param(numB).update();
		assertThat(linha(numB).get("motivo").asString()).isEqualTo("comandos");
		config(numB, "papel", "atendimento");
		assertThat(linha(numB).get("motivo").asString()).isEqualTo("desligado");
		config(numB, "modo", "sombra");
		assertThat(linha(numB).get("motivo").asString()).isEqualTo("sombra");
		assertThat(linha(numB).get("ia_responde").asBoolean()).isFalse();
		empresa.configurado = false;
		config(numB, "modo", "ia_primeiro");
		assertThat(linha(numB).get("motivo").asString()).isEqualTo("sem_provedor");
		empresa.configurado = true;
		assertThat(linha(numB).get("motivo").asString()).isEqualTo("ia_primeiro");
		assertThat(linha(numB).get("ia_responde").asBoolean()).isTrue();
		config(numB, "modo", "humano_primeiro");
		assertThat(linha(numB).get("motivo").asString()).isEqualTo("humano_primeiro");
	}

	@Test
	void ca14_13_horario_sem_horario_dentro_e_fora_pelo_clock_inicio_inclusivo_e_fim_exclusivo() {
		config(numA, "modo", "so_fora_do_horario", "horario_json", "{\"seg\":[[\"08:00\",\"12:00\"]]}");
		relogio.definir(LocalDateTime.of(2026, 10, 12, 8, 0, 0)); // segunda
		assertThat(linha(numA).get("horario").asString()).isEqualTo("dentro");
		relogio.definir(LocalDateTime.of(2026, 10, 12, 11, 59, 59));
		assertThat(linha(numA).get("horario").asString()).isEqualTo("dentro");
		relogio.definir(LocalDateTime.of(2026, 10, 12, 12, 0, 0));
		assertThat(linha(numA).get("horario").asString()).isEqualTo("fora");
		relogio.definir(LocalDateTime.of(2026, 10, 13, 9, 0, 0)); // terca sem faixa
		assertThat(linha(numA).get("horario").asString()).isEqualTo("fora");
		config(numA, "horario_json", "{\"feriados\":[\"2026-12-25\"]}");
		assertThat(linha(numA).get("horario").asString()).isEqualTo("sem_horario");
		config(numA, "horario_json", "{corrompido");
		assertThat(linha(numA).get("horario").asString()).isEqualTo("sem_horario");
	}

	@Test
	void ca14_13_feriado_de_hoje_conta_no_dia_local_e_fuso_invalido_gravado_da_fora() {
		relogio.definir(LocalDateTime.of(2026, 10, 12, 10, 0, 0));
		config(numA, "modo", "so_fora_do_horario", "horario_json", "{\"seg\":[[\"00:00\",\"23:59\"]],\"feriados\":[\"2026-10-12\"]}");
		assertThat(linha(numA).get("horario").asString()).isEqualTo("fora");
		config(numA, "horario_json", TODOS_OS_DIAS);
		jdbc.sql("UPDATE atendimento_config SET fuso = 'Marte/X' WHERE numero_id = ?").param(numA).update();
		var r = get("/numeros/resumo");
		assertThat(r.status()).as("fuso invalido gravado nao derruba").isEqualTo(200);
		assertThat(linha(numA).get("horario").asString()).isEqualTo("fora");
	}

	@Test
	void ca14_13_o_mesmo_instante_com_dois_fusos_da_dois_resultados() {
		// 10:00 em Sao Paulo = 14:00 em Londres (UTC+1 em outubro: 13:00 BST) ou 22:00 em Toquio
		config(numA, "modo", "so_fora_do_horario", "horario_json", "{\"seg\":[[\"09:00\",\"11:00\"]]}", "fuso", "America/Sao_Paulo");
		config(numB, "modo", "so_fora_do_horario", "horario_json", "{\"seg\":[[\"09:00\",\"11:00\"]]}", "fuso", "Asia/Tokyo");
		assertThat(linha(numA).get("horario").asString()).isEqualTo("dentro");
		assertThat(linha(numB).get("horario").asString()).isEqualTo("fora");
	}

	@Test
	void ca14_13_aguardando_e_sugestoes_contam_so_o_numero_da_linha_e_o_mesmo_jid_em_dois_numeros_sao_duas_conversas() {
		long a = conversaDoAtendimento(numA, CLI, "humano", "A");
		aguardando(a, "2026-10-12T09:00:00", "x", 0);
		long b = conversaDoAtendimento(numB, CLI, "humano", "B");
		aguardando(b, "2026-10-12T09:00:00", "x", 0);
		long b2 = conversaDoAtendimento(numB, CLI2, "humano", "B2");
		aguardando(b2, "2026-10-12T09:00:00", "x", 0);
		semearPedido(a, "s1", "sombra", "2026-10-12T09:00:00", "2026-10-12T09:00:05", null, null);
		semearPedido(a, "s2", "sombra", "2026-10-12T09:00:00", "2026-10-12T09:00:05", null, null);
		jdbc.sql("UPDATE atendimento_pedido SET avaliacao = 'boa' WHERE pedido_id = 's2'").update();
		semearPedido(a, "s3", "sombra", "2026-10-12T09:00:00", null, null, null); // em aberto: nao conta
		semearPedido(a, "r1", "real", "2026-10-12T09:00:00", "2026-10-12T09:00:05", null, null); // real: nao conta
		assertThat(linha(numA).get("aguardando").asInt()).isEqualTo(1);
		assertThat(linha(numB).get("aguardando").asInt()).isEqualTo(2);
		assertThat(linha(numA).get("sugestoes_sem_avaliacao").asInt()).isEqualTo(1);
		assertThat(linha(numB).get("sugestoes_sem_avaliacao").asInt()).isZero();
	}

	// --- CA14.14 ---

	@Test
	void ca14_14_custos_somam_so_o_uso_das_conversas_do_numero_desde_hoje_menos_29_dias() {
		long a = conversaDoAtendimento(numA, CLI, "ia", "A");
		long outro = conversaDoAtendimento(numB, CLI, "ia", "B");
		usoDe(a, CLI, 0.5, "2026-10-12T09:00:00");
		usoDe(a, CLI, 0.25, "2026-09-13T00:00:00");
		usoDe(a, CLI, 4.0, "2026-09-12T23:59:59");
		usoDe(outro, CLI, 100.0, "2026-10-12T09:00:00");
		var r = get("/numeros/" + numA + "/custos");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.corpo()).isEqualTo("{\"provedor\":\"empresa\",\"hoje\":0.5,\"ultimos_30_dias\":0.75,\"desde\":\"2026-09-13\"}");
	}

	@Test
	void ca14_14_banco_vazio_da_0_0_a_conversa_apagada_sai_da_soma_e_numero_inexistente_404() {
		assertThat(get("/numeros/" + numA + "/custos").corpo()).contains("\"hoje\":0.0").contains("\"ultimos_30_dias\":0.0");
		long a = conversaDoAtendimento(numA, CLI, "ia", "A");
		usoDe(a, CLI, 2.0, "2026-10-12T09:00:00");
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(a).update();
		assertThat(get("/numeros/" + numA + "/custos").corpo()).contains("\"hoje\":0.0");
		var r = get("/numeros/9999/custos");
		assertThat(r.status()).isEqualTo(404);
		assertThat(r.detail()).isEqualTo("Número não encontrado");
	}

	@Test
	void ca14_14_o_dia_de_hoje_e_o_de_db_agora_na_virada_do_dia() {
		relogio.definir(LocalDateTime.of(2026, 10, 12, 0, 0, 1));
		long a = conversaDoAtendimento(numA, CLI, "ia", "A");
		usoDe(a, CLI, 1.5, "2026-10-12T00:00:00");
		usoDe(a, CLI, 2.0, "2026-10-11T23:59:59");
		var r = get("/numeros/" + numA + "/custos");
		assertThat(r.json().get("hoje").asDouble()).isEqualTo(1.5);
		assertThat(r.json().get("ultimos_30_dias").asDouble()).isEqualTo(3.5);
	}

	// --- CA14.16 ---

	@Test
	void ca14_16_so_humano_com_espera_a_mais_longa_primeiro_e_as_chaves_do_item() {
		long nova = conversaDoAtendimento(numA, CLI, "humano", "Nova");
		aguardando(nova, "2026-10-12T09:30:00", "pediu humano", 1);
		long velha = conversaDoAtendimento(numA, CLI2, "humano", "Velha");
		aguardando(velha, "2026-10-12T08:00:00", "cobranca", 2);
		conversaDoAtendimento(numA, CLI3, "humano", "SemEspera");
		mensagem(velha, "user", "preciso de ajuda", "2026-10-12T08:00:00", null);
		var r = get("/aguardando");
		assertThat(r.status()).isEqualTo(200);
		assertThat(r.json().size()).isEqualTo(2);
		assertThat(r.json().get(0).get("conversa_id").asLong()).isEqualTo(velha);
		assertThat(chaves(r.json().get(0))).containsExactly("conversa_id", "numero_id", "numero_apelido", "nome", "telefone", "motivo",
				"desde", "alertas_enviados", "alerta_sem_resposta_min", "ultima_mensagem");
		assertThat(r.json().get(0).get("telefone").asString()).isEqualTo("5542999990002");
		assertThat(r.json().get(0).get("motivo").asString()).isEqualTo("cobranca");
		assertThat(r.json().get(0).get("ultima_mensagem").asString()).isEqualTo("preciso de ajuda");
		assertThat(r.json().get(0).get("alerta_sem_resposta_min").asInt()).isEqualTo(10);
	}

	@Test
	void ca14_16_empate_na_espera_ordena_por_conversa_id_e_lid_vira_o_proprio_jid() {
		long a = conversaDoAtendimento(numA, CLI, "humano", "A");
		long b = conversaDoAtendimento(numA, "100000000000077@lid", "humano", "B");
		aguardando(a, "2026-10-12T09:00:00", "x", 0);
		aguardando(b, "2026-10-12T09:00:00", "x", 0);
		var r = get("/aguardando").json();
		assertThat(r.get(0).get("conversa_id").asLong()).isEqualTo(a);
		assertThat(r.get(1).get("telefone").asString()).isEqualTo("100000000000077@lid");
	}

	@Test
	void ca14_16_alerta_do_numero_do_item_e_10_sem_config_e_ultima_mensagem_cortada_em_100() {
		config(numA, "alerta_sem_resposta_min", 25);
		long a = conversaDoAtendimento(numA, CLI, "humano", "A");
		aguardando(a, "2026-10-12T09:00:00", "x", 0);
		mensagem(a, "user", "y".repeat(150), "2026-10-12T09:00:00", null);
		long b = conversaDoAtendimento(numB, CLI, "humano", "B");
		aguardando(b, "2026-10-12T09:00:01", "x", 0);
		jdbc.sql("DELETE FROM atendimento_config WHERE numero_id = ?").param(numB).update();
		var r = get("/aguardando").json();
		assertThat(r.get(0).get("alerta_sem_resposta_min").asInt()).isEqualTo(25);
		assertThat(r.get(0).get("ultima_mensagem").asString()).isEqualTo("y".repeat(99) + "…");
		assertThat(r.get(1).get("alerta_sem_resposta_min").asInt()).isEqualTo(10);
	}

	@Test
	void ca14_16_filtro_por_numero_nao_traz_outro_numero_e_inexistente_da_vazio_e_zero_da_422() {
		long a = conversaDoAtendimento(numA, CLI, "humano", "A");
		aguardando(a, "2026-10-12T09:00:00", "x", 0);
		long b = conversaDoAtendimento(numB, CLI, "humano", "B");
		aguardando(b, "2026-10-12T09:00:00", "x", 0);
		var r = get("/aguardando?numero_id=" + numA).json();
		assertThat(r.size()).isEqualTo(1);
		assertThat(r.get(0).get("numero_id").asLong()).isEqualTo(numA);
		assertThat(get("/aguardando?numero_id=9999").corpo()).isEqualTo("[]");
		assertThat(get("/aguardando?numero_id=0").status()).isEqualTo(422);
	}
}
