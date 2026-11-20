package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA05.1 (D4) no perfil PESSOAL: {@code GET /api/status}. Os contadores batem com o banco, o estado da Evolution reflete a
 * Evolution falsa e qualquer falha dá {@code indisponivel}. Portado de test_painel_api.py (test_status_*), test_volta6.py
 * (estados estranhos da Evolution), test_spec33_status.py (3) e test_api.py (autenticação).
 */
class StatusDoPainelPessoalTest extends BaseDePainel {

	private static final String PRINCIPAL = "teste";

	private tools.jackson.databind.JsonNode status() {
		var r = obter("/api/status", tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private String estado() {
		var evolution = status().get("evolution");
		assertThat(chaves(evolution)).containsExactly("estado");
		return evolution.get("estado").asString();
	}

	// --- forma e autenticação ---

	@Test
	void ca05_1_sem_token_da_401_token_ausente() {
		espera(obter("/api/status", null), 401, AUSENTE);
		espera(obter("/api/status", "lixo"), 401, INVALIDO);
	}

	@Test
	void ca05_1_banco_vazio_zera_tudo_e_sem_principal_a_evolution_e_indisponivel() {
		var s = status();
		assertThat(chaves(s)).containsExactlyInAnyOrder("evolution", "conversas", "ultima_mensagem_em", "numeros", "perfil",
				"outro_painel");
		assertThat(chaves(s.get("conversas"))).containsExactlyInAnyOrder("total", "autorizadas", "pendentes");
		assertThat(s.get("conversas").get("total").asLong()).isZero();
		assertThat(s.get("conversas").get("autorizadas").asLong()).isZero();
		assertThat(s.get("conversas").get("pendentes").asLong()).isZero();
		assertThat(s.get("ultima_mensagem_em").isNull()).isTrue();
		assertThat(chaves(s.get("numeros"))).containsExactlyInAnyOrder("conectados", "ativos");
		assertThat(s.get("numeros").get("conectados").asLong()).isZero();
		assertThat(s.get("numeros").get("ativos").asLong()).isZero();
		assertThat(s.get("perfil").asString()).isEqualTo("PESSOAL");
		assertThat(s.get("outro_painel").isBoolean()).isTrue();
		assertThat(s.get("evolution").get("estado").asString()).isEqualTo("indisponivel");
		assertThat(evo.pedidos()).as("sem principal a Evolution nem é consultada").isEmpty();
		// port: test_status_banco_vazio
	}

	// --- contadores ---

	@Test
	void ca05_1_contadores_de_conversas_batem_com_o_banco() {
		long n = principal(PRINCIPAL);
		long a = agente("Agente Teste");
		conversa(n, "5500000000001@s.whatsapp.net", "AGENTE", a, 1, "2026-10-12T09:00:00");
		conversa(n, "5500000000002@s.whatsapp.net", "AGENTE", a, 1, "2026-10-12T09:30:00");
		conversa(n, "5500000000003@s.whatsapp.net", null, null, 0, "2026-10-12T08:00:00");
		conversa(n, "5500000000004@s.whatsapp.net", null, null, 0, null);
		var c = status().get("conversas");
		assertThat(c.get("total").asLong()).isEqualTo(4);
		assertThat(c.get("autorizadas").asLong()).isEqualTo(2);
		assertThat(c.get("pendentes").asLong()).isEqualTo(2);
		// port: test_status_contagens
	}

	@Test
	void ca05_1_conversas_de_todos_os_numeros_entram_na_contagem() {
		long n1 = principal(PRINCIPAL);
		long n2 = numero("outro", "Outro", 0, 1, "desconhecido");
		long a = agente("Agente Teste");
		conversa(n1, "5500000000001@s.whatsapp.net", "AGENTE", a, 1, "2026-10-12T09:00:00");
		conversa(n2, "5500000000001@s.whatsapp.net", "AGENTE", a, 0, "2026-10-12T09:00:00");
		var c = status().get("conversas");
		assertThat(c.get("total").asLong()).isEqualTo(2);
		assertThat(c.get("autorizadas").asLong()).isEqualTo(1);
		assertThat(c.get("pendentes").asLong()).isEqualTo(1);
	}

	@Test
	void ca05_1_ultima_mensagem_em_e_o_maior_valor_e_ignora_as_nulas() {
		long n = principal(PRINCIPAL);
		conversa(n, "5500000000001@s.whatsapp.net", null, null, 0, "2026-10-12T09:00:00");
		conversa(n, "5500000000002@s.whatsapp.net", null, null, 1, "2026-10-12T09:45:30");
		conversa(n, "5500000000003@s.whatsapp.net", null, null, 0, "2026-10-11T23:59:59");
		conversa(n, "5500000000004@s.whatsapp.net", null, null, 0, null);
		assertThat(status().get("ultima_mensagem_em").asString()).isEqualTo("2026-10-12T09:45:30");
	}

	@Test
	void ca05_1_numeros_conta_so_os_ativos_e_conectado_vem_do_status_salvo() {
		// port: test_spec33_status.py (3 testes): CA33.1
		principal(PRINCIPAL);
		numero("a", "A", 0, 1, "conectado");
		numero("b", "B", 0, 1, "desconectado");
		numero("c", "C", 0, 1, "conectando");
		numero("d", "D", 0, 0, "conectado"); // inativo conectado não conta
		numero("e", "E", 0, 0, "desconectado");
		var n = status().get("numeros");
		assertThat(n.get("conectados").asLong()).isEqualTo(2); // o principal (conectado) + a
		assertThat(n.get("ativos").asLong()).isEqualTo(4); // principal, a, b, c
		assertThat(evo.chamadas("fetch")).as("o status salvo basta: nada de fetchInstances").isEmpty();
	}

	@Test
	void ca05_1_sem_numero_ativo_zera() {
		numero("a", "A", 0, 0, "conectado");
		var n = status().get("numeros");
		assertThat(n.get("conectados").asLong()).isZero();
		assertThat(n.get("ativos").asLong()).isZero();
	}

	@Test
	void ca05_1_o_perfil_e_pessoal() {
		assertThat(status().get("perfil").asString()).isEqualTo("PESSOAL");
	}

	// --- estado da Evolution (D4) ---

	@ParameterizedTest
	@ValueSource(strings = { "open", "connecting", "close" })
	void ca05_1_estado_reflete_a_evolution_falsa(String estado) {
		principal(PRINCIPAL);
		evo.instancia(PRINCIPAL, estado, null);
		assertThat(estado()).isEqualTo(estado);
		var pedido = evo.chamadas("state").getFirst();
		assertThat(pedido.caminho()).isEqualTo("/instance/connectionState/" + PRINCIPAL);
		assertThat(pedido.header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		// port: test_status_estados_validos
	}

	@Test
	void ca05_1_a_chave_da_evolution_nao_vai_para_a_resposta() {
		principal(PRINCIPAL);
		evo.instancia(PRINCIPAL, "open", null);
		var r = obter("/api/status", tokenDoDono());
		assertThat(status(r)).isEqualTo(200);
		assertThat(evo.chamadas("state")).hasSize(1);
		assertThat(texto(r)).doesNotContain(EvolutionFalsa.CHAVE);
	}

	@Test
	void ca05_1_o_estado_e_o_do_numero_principal_e_nao_o_de_outro() {
		principal(PRINCIPAL);
		numero("outro", "Outro", 0, 1, "conectado");
		evo.instancia(PRINCIPAL, "connecting", null);
		evo.instancia("outro", "open", null);
		assertThat(estado()).isEqualTo("connecting");
		assertThat(evo.pedidos()).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "500", "nao_json", "vazio", "404", "403", "licenca", "licenca200", "licenca500", "inesperado",
			"derrubar" })
	void ca05_1_falha_da_evolution_vira_indisponivel_sem_500(String modo) {
		principal(PRINCIPAL);
		evo.instancia(PRINCIPAL, "open", null);
		evo.falhar("state", modo);
		var r = obter("/api/status", tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("evolution").get("estado").asString()).isEqualTo("indisponivel");
		assertThat(texto(r)).doesNotContain(EvolutionFalsa.CHAVE).doesNotContain(EvolutionFalsa.HASH);
		// port: test_status_evolution_ruim_vira_indisponivel
	}

	@ParameterizedTest
	@ValueSource(strings = { "banana", "OPEN", "Open", " open", "open ", "", "opening", "unknown", "null" })
	void ca05_1_estado_fora_de_open_connecting_close_vira_indisponivel(String estado) {
		principal(PRINCIPAL);
		evo.instancia(PRINCIPAL, estado, null);
		assertThat(estado()).isEqualTo("indisponivel");
		// port: test_status_evolution_ruim_vira_indisponivel (state_desconhecido, state_maiusculo) e test_volta6
	}

	@Test
	void ca05_1_instancia_que_nao_existe_na_evolution_e_indisponivel() {
		principal(PRINCIPAL);
		assertThat(estado()).isEqualTo("indisponivel");
	}

	@Test
	void ca05_1_evolution_lenta_estoura_o_timeout_de_5_s_e_da_indisponivel() {
		principal(PRINCIPAL);
		evo.instancia(PRINCIPAL, "open", null);
		evo.atrasar("state", 12_000);
		long inicio = System.nanoTime();
		String e = estado();
		long ms = (System.nanoTime() - inicio) / 1_000_000;
		assertThat(e).isEqualTo("indisponivel");
		assertThat(ms).as("timeout de 5 s").isBetween(4_500L, 9_000L);
		assertThat(evo.chamadas("state")).hasSize(1);
	}

	@Test
	void ca05_1_estado_nunca_e_cacheado() {
		principal(PRINCIPAL);
		var inst = evo.instancia(PRINCIPAL, "open", null);
		assertThat(estado()).isEqualTo("open");
		inst.estado = "close";
		assertThat(estado()).isEqualTo("close");
		assertThat(evo.chamadas("state")).hasSize(2);
	}

	@Test
	void ca05_1_principal_ausente_da_indisponivel_sem_chamar_a_evolution() {
		numero("a", "A", 0, 1, "conectado"); // há número, mas nenhum principal
		evo.instancia("a", "open", null);
		assertThat(estado()).isEqualTo("indisponivel");
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca05_1_principal_de_instancia_do_outro_perfil_da_indisponivel_sem_chamar_a_evolution() {
		principal("atend-teste");
		evo.instancia("atend-teste", "open", null);
		assertThat(estado()).isEqualTo("indisponivel");
		assertThat(evo.pedidos()).as("o PESSOAL nunca opera instância atend-*").isEmpty();
	}

	// --- qualquer sessão ---

	@Test
	void ca05_1_usuario_sem_nenhuma_permissao_alcanca_a_rota() {
		principal(PRINCIPAL);
		evo.instancia(PRINCIPAL, "open", null);
		var r = obter("/api/status", usuario("sem-nada"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("evolution").get("estado").asString()).isEqualTo("open");
	}

	@Test
	void ca05_1_usuario_com_outra_funcao_tambem_alcanca() {
		assertThat(status(obter("/api/status", usuario("so-logs", Map.of("logs", "ver"))))).isEqualTo(200);
	}

	@Test
	void ca05_1_usuario_inativo_e_token_expirado_dao_401() {
		long id = criarUsuario("inativo", Map.of(), 1, 0, 0);
		assertThat(status(obter("/api/status", tokenDoUsuario(id)))).isEqualTo(401);
		String expirado = assinar(CABECALHO, payload("\"admin\"", null, expiraEm(java.time.Duration.ofSeconds(-10))), SEGREDO);
		espera(obter("/api/status", expirado), 401, INVALIDO);
	}

	@Test
	void ca05_1_a_leitura_nao_grava_auditoria() {
		principal(PRINCIPAL);
		assertThat(status(obter("/api/status", tokenDoDono()))).isEqualTo(200);
		assertThat(status(obter("/api/status", usuario("sem-nada")))).isEqualTo(200);
		assertThat(auditoriaTodas()).isEmpty();
	}

	@Test
	void ca05_1_metodos_de_escrita_na_rota_dao_405() {
		for (String metodo : List.of("POST", "PUT", "DELETE", "PATCH")) {
			assertThat(status(semCorpo(metodo, "/api/status", tokenDoDono()))).as(metodo).isEqualTo(405);
		}
	}
}
