package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** CA02.9: GET /api/numeros/{id}/status (PESSOAL), com o db.atualizar_status_numero do Python (db.py:157-168). */
class StatusDoNumeroTest extends NumerosComEvolution {

	private static final String AGORA = "2026-10-12T10:00:00";
	private static final String ANTES = "2026-10-12T08:00:00";

	@ParameterizedTest
	@CsvSource({ "open,conectado", "connecting,conectando", "close,desconectado" })
	void ca02_9_mapeia_o_estado_da_evolution_e_grava(String estado, String esperado) {
		long id = semearNumero("b", "desconhecido", null);
		evo.instancia("b", estado, null);
		var r = consultarStatus(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).propertyNames()).containsExactlyInAnyOrder("status", "telefone", "status_em");
		assertThat(corpo(r).get("status").asString()).isEqualTo(esperado);
		assertThat(corpo(r).get("status_em").asString()).isEqualTo(AGORA);
		assertThat(linha(id)).containsEntry("status", esperado).containsEntry("status_em", AGORA);
		var estadoPedido = evo.chamadas("state");
		assertThat(estadoPedido).hasSize(1);
		assertThat(estadoPedido.getFirst().metodo()).isEqualTo("GET");
		assertThat(estadoPedido.getFirst().caminho()).isEqualTo("/instance/connectionState/b");
		assertThat(estadoPedido.getFirst().header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		// port: test_status_mapeia_estados
	}

	@ParameterizedTest(name = "{0} em {1} + evolution {2} => status_em {3}")
	@CsvSource(nullValues = "NULL", value = {
			"desconhecido, NULL, open, AGORA",
			"desconhecido, NULL, close, AGORA",
			"desconhecido, NULL, connecting, AGORA",
			"conectado, 2026-10-12T08:00:00, open, MANTEM",
			"conectado, 2026-10-12T08:00:00, close, AGORA",
			"conectado, 2026-10-12T08:00:00, connecting, AGORA",
			"desconectado, 2026-10-12T08:00:00, close, MANTEM",
			"desconectado, 2026-10-12T08:00:00, connecting, MANTEM",
			"desconectado, 2026-10-12T08:00:00, open, AGORA",
			"conectando, 2026-10-12T08:00:00, close, MANTEM",
			"conectando, 2026-10-12T08:00:00, connecting, MANTEM",
			"conectando, 2026-10-12T08:00:00, open, AGORA" })
	void ca02_9_status_em_so_muda_ao_cruzar_conectado_ou_nao_conectado_ou_se_era_nulo(String antes, String statusEmAntes,
			String estado, String regra) {
		long id = semearNumero("b", antes, statusEmAntes);
		evo.instancia("b", estado, null);
		assertThat(status(consultarStatus(id))).isEqualTo(200);
		String esperado = regra.equals("AGORA") ? AGORA : statusEmAntes;
		assertThat(linha(id).get("status_em")).isEqualTo(esperado);
		// port: test_status_repetido_nao_renova_status_em; db.atualizar_status_numero
	}

	@Test
	void ca02_9_o_relogio_injetado_define_o_status_em() {
		long id = semearNumero("b", "conectado", ANTES);
		evo.instancia("b", "close", null);
		relogio.definir(java.time.LocalDateTime.of(2026, 11, 3, 23, 59, 58));
		assertThat(status(consultarStatus(id))).isEqualTo(200);
		assertThat(linha(id).get("status_em")).isEqualTo("2026-11-03T23:59:58");
	}

	@Test
	void ca02_9_conectado_sem_telefone_busca_o_owner_jid_e_grava_o_telefone() {
		long id = semearNumero("b", "conectando", ANTES);
		evo.instancia("b", "open", JID_DO_BOT);
		var r = consultarStatus(id);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("conectado");
		assertThat(corpo(r).get("telefone").asString()).isEqualTo("5500000000001");
		assertThat(corpo(r).get("status_em").asString()).isEqualTo(AGORA);
		assertThat(linha(id)).containsEntry("telefone", "5500000000001");
		var busca = evo.chamadas("fetch");
		assertThat(busca).hasSize(1);
		assertThat(busca.getFirst().consulta()).contains("instanceName=b");
		assertThat(busca.getFirst().header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		// port: test_status_conectado_traz_telefone_do_owner_jid
	}

	@Test
	void ca02_9_owner_jid_com_o_aparelho_vira_so_o_telefone() {
		long id = semearNumero("b");
		evo.instancia("b", "open", "5500000000001:12@s.whatsapp.net");
		assertThat(statusOk(id).get("telefone").asString()).isEqualTo("5500000000001");
	}

	@Test
	void ca02_9_owner_jid_de_lid_grava_o_bot_lid_e_nao_o_telefone() {
		long id = semearNumero("b");
		evo.instancia("b", "open", "123456:7@lid");
		var r = consultarStatus(id);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("telefone").isNull()).isTrue();
		var linha = linha(id);
		assertThat(linha.get("telefone")).isNull();
		assertThat(linha.get("bot_lid")).isEqualTo("123456@lid");
		assertThat(texto(r)).doesNotContain("123456");
	}

	static Stream<Arguments> donosEstranhos() {
		return Stream.of(Arguments.of(12345), Arguments.of((Object) null), Arguments.of(""), Arguments.of(List.of("x")),
				Arguments.of("lixo"), Arguments.of(Map.of("a", 1)), Arguments.of("123@s.whatsapp.net"),
				Arguments.of("5500000000001@S.WHATSAPP.NET"), Arguments.of("55000000000011@g.us"),
				Arguments.of(" 5500000000001@s.whatsapp.net"));
	}

	@ParameterizedTest
	@MethodSource("donosEstranhos")
	void ca02_9_owner_jid_estranho_nao_quebra_e_nao_grava_telefone(Object dono) {
		long id = semearNumero("b");
		evo.instancia("b", "open", dono);
		var r = consultarStatus(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("conectado");
		assertThat(corpo(r).get("telefone").isNull()).isTrue();
		assertThat(linha(id).get("telefone")).isNull();
		assertThat(linha(id).get("bot_lid")).isNull();
		// port: test_status_owner_jid_estranho_nao_quebra
	}

	@Test
	void ca02_9_telefone_so_entra_por_coalesce_numero_que_ja_tem_telefone_nao_busca_nem_troca() {
		long id = semearNumero("b", "B", 0, 1, "conectando", ANTES, "5500000000009");
		evo.instancia("b", "open", JID_DO_BOT);
		var r = consultarStatus(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("telefone").asString()).isEqualTo("5500000000009");
		assertThat(linha(id)).containsEntry("telefone", "5500000000009");
		assertThat(evo.chamadas("fetch")).isEmpty();
	}

	@Test
	void ca02_9_so_busca_o_telefone_quando_conectado() {
		long id = semearNumero("b");
		evo.instancia("b", "close", JID_DO_BOT);
		var r = consultarStatus(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("desconectado");
		assertThat(evo.chamadas("fetch")).isEmpty();
		assertThat(linha(id).get("telefone")).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "500", "nao_json", "vazio", "inesperado", "licenca", "404", "403" })
	void ca02_9_fetch_fora_ao_buscar_o_telefone_ainda_da_200_conectado(String modo) {
		long id = semearNumero("b");
		evo.instancia("b", "open", JID_DO_BOT);
		evo.falhar("fetch", modo);
		var r = consultarStatus(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("conectado");
		assertThat(corpo(r).get("telefone").isNull()).isTrue();
		assertThat(linha(id)).containsEntry("status", "conectado");
		// port: test_status_fetch_fora_ao_buscar_telefone_ainda_200
	}

	@Test
	void ca02_9_fetch_que_lista_todas_as_instancias_escolhe_pela_nome() {
		long id = semearNumero("b");
		evo.listarTudoNoFetch(true);
		evo.instancia("a-outra", "open", "5500000000777@s.whatsapp.net");
		evo.instancia("b", "open", JID_DO_BOT);
		evo.instancia("b-2", "open", "5500000000888@s.whatsapp.net");
		assertThat(statusOk(id).get("telefone").asString()).isEqualTo("5500000000001");
	}

	@ParameterizedTest
	@ValueSource(strings = { "refused", "", "OPEN", "Close", "qualquer", "unknown" })
	void ca02_9_estado_fora_do_mapa_nao_grava_nada(String estado) {
		long id = semearNumero("b", "B", 0, 1, "conectando", ANTES, "5500000000009");
		evo.instancia("b", estado, JID_DO_BOT);
		var antes = linha(id);
		var r = consultarStatus(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("conectando");
		assertThat(corpo(r).get("status_em").asString()).isEqualTo(ANTES);
		assertThat(linha(id)).isEqualTo(antes);
		// port: test_status_estado_fora_do_mapa_nao_muda
	}

	@Test
	void ca02_9_estado_fora_do_mapa_em_numero_desconhecido_continua_desconhecido_sem_status_em() {
		long id = semearNumero("b");
		evo.instancia("b", "refused", null);
		var r = consultarStatus(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("desconhecido");
		assertThat(corpo(r).get("status_em").isNull()).isTrue();
	}

	@Test
	void ca02_9_instancia_ausente_na_evolution_da_502_instancia_inexistente_e_nao_grava() {
		long id = semearNumero("b", "conectado", ANTES);
		var antes = linha(id);
		espera502(consultarStatus(id), "instancia_inexistente_na_evolution");
		assertThat(linha(id)).isEqualTo(antes);
		// port: test_ca03_7_instancia_sumiu_da_evolution_502_codigo_proprio
	}

	@Test
	void ca02_9_numero_inexistente_da_404_sem_chamar_a_evolution() {
		espera(consultarStatus(987654), 404, "Número não encontrado");
		assertThat(evo.pedidos()).isEmpty();
		// port: test_rotas_id_inexistente_404_sem_evolution
	}

	@Test
	void ca02_9_consultar_um_numero_nao_mexe_no_outro_nem_pede_a_outra_instancia() {
		long a = semearNumero("b");
		long c = semearNumero("c");
		evo.instancia("b", "open", JID_DO_BOT);
		evo.instancia("c", "open", OUTRO_JID);
		var antesC = linha(c);
		assertThat(status(consultarStatus(a))).isEqualTo(200);
		assertThat(linha(c)).isEqualTo(antesC);
		assertThat(evo.pedidos()).allSatisfy(p -> {
			assertThat(p.caminho()).doesNotEndWith("/c");
			assertThat(String.valueOf(p.consulta())).doesNotContain("instanceName=c");
		});
		// port: test_qr_de_um_numero_nao_mexe_no_outro
	}

	@Test
	void ca02_9_o_principal_tambem_se_consulta() {
		evo.instancia("teste", "open", JID_DO_BOT);
		var r = consultarStatus(idDoPrincipal);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("conectado");
		assertThat(linha(idDoPrincipal)).containsEntry("principal", 1);
	}
}
