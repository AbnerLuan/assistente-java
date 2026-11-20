package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** CA02.10: POST /api/numeros/{id}/desconectar (PESSOAL) e o estado em memória da D8. */
class DesconectarNumeroTest extends NumerosComEvolution {

	private static final String ANTES = "2026-10-12T08:00:00";

	@Test
	void ca02_10_faz_logout_na_evolution_grava_desconectado_e_responde_o_numero_com_motivo_sessao_encerrada() {
		long id = semearNumero("b", "conectado", ANTES);
		evo.instancia("b", "open", JID_DO_BOT);
		var r = desconectar(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var c = corpo(r);
		assertThat(c.propertyNames()).containsExactlyInAnyOrderElementsOf(CHAVES_DO_NUMERO);
		assertThat(c.get("id").asLong()).isEqualTo(id);
		assertThat(c.get("status").asString()).isEqualTo("desconectado");
		assertThat(c.get("motivo").asString()).isEqualTo("sessao_encerrada");
		assertThat(c.get("proxima_tentativa").isNull()).isTrue();
		assertThat(c.get("aviso").isNull()).isTrue();
		assertThat(c.get("status_em").asString()).isEqualTo("2026-10-12T10:00:00");
		assertThat(linha(id)).containsEntry("status", "desconectado").containsEntry("status_em",
				"2026-10-12T10:00:00");
		var logout = evo.chamadas("logout");
		assertThat(logout).hasSize(1);
		assertThat(logout.getFirst().metodo()).isEqualTo("DELETE");
		assertThat(logout.getFirst().caminho()).isEqualTo("/instance/logout/b");
		assertThat(logout.getFirst().header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		assertThat(evo.instancias().get("b").estado).isEqualTo("close");
		assertThat(evo.chamadas("delete")).isEmpty();
		// port: test_desconectar_faz_logout_e_marca_desconectado
	}

	@Test
	void ca02_10_o_motivo_aparece_na_lista_so_do_numero_desconectado() {
		long b = semearNumero("b", "conectado", ANTES);
		long c = semearNumero("c", "conectado", ANTES);
		evo.instancia("b", "open", null);
		evo.instancia("c", "open", null);
		assertThat(status(desconectar(b))).isEqualTo(200);
		assertThat(numeroDaLista(b).get("motivo").asString()).isEqualTo("sessao_encerrada");
		assertThat(numeroDaLista(c).get("motivo").isNull()).isTrue();
		assertThat(numeroDaLista(c).get("status").asString()).isEqualTo("conectado");
		assertThat(evo.instancias().get("c").estado).isEqualTo("open");
		// port: test_desconectar_principal_so_mexe_no_principal
	}

	@Test
	void ca02_10_ja_desconectado_na_evolution_not_connected_conta_como_sucesso() {
		long id = semearNumero("b", "conectando", ANTES);
		evo.instancia("b", "close", null); // o logout de quem não está open dá 400 "not connected"
		var r = desconectar(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("desconectado");
		assertThat(corpo(r).get("motivo").asString()).isEqualTo("sessao_encerrada");
		assertThat(linha(id).get("status_em")).as("conectando e desconectado são o mesmo lado da fronteira")
			.isEqualTo(ANTES);
		// port: test_desconectar_ja_desconectado_e_200
	}

	@Test
	void ca02_10_not_connected_com_404_tambem_e_sucesso() {
		long id = semearNumero("b", "conectado", ANTES);
		evo.instancia("b", "open", null);
		evo.falhar("logout", "naoconectado404");
		assertThat(status(desconectar(id))).isEqualTo(200);
		assertThat(linha(id)).containsEntry("status", "desconectado");
	}

	@ParameterizedTest
	@ValueSource(strings = { "nao_json", "vazio" })
	void ca02_10_2xx_sem_corpo_util_conta_como_sucesso_logout_nao_le_o_corpo(String modo) {
		long id = semearNumero("b", "conectado", ANTES);
		evo.instancia("b", "open", null);
		evo.falhar("logout", modo);
		assertThat(status(desconectar(id))).isEqualTo(200);
		assertThat(linha(id)).containsEntry("status", "desconectado");
	}

	@ParameterizedTest
	@CsvSource({ "500,evolution_indisponivel", "403,evolution_indisponivel", "inesperado,evolution_indisponivel",
			"licenca,evolution_licenca", "licenca200,evolution_licenca", "licenca500,evolution_licenca" })
	void ca02_10_evolution_com_erro_da_502_e_nada_e_gravado(String modo, String erro) {
		long id = semearNumero("b", "conectado", ANTES);
		evo.instancia("b", "open", null);
		evo.falhar("logout", modo);
		var antes = linha(id);
		var r = desconectar(id);
		espera502(r, erro);
		assertThat(texto(r)).doesNotContain(EvolutionFalsa.HASH).doesNotContain(EvolutionFalsa.qr(999999));
		assertThat(linha(id)).isEqualTo(antes);
		assertThat(numeroDaLista(id).get("motivo").isNull()).as("a memória também não foi tocada").isTrue();
		// port: test_ca03_7_rotas_com_evolution_fora_502_nada_gravado
	}

	@Test
	void ca02_10_instancia_que_sumiu_da_evolution_da_502_instancia_inexistente_e_nada_e_gravado() {
		long id = semearNumero("b", "conectado", ANTES);
		var antes = linha(id);
		espera502(desconectar(id), "instancia_inexistente_na_evolution");
		assertThat(linha(id)).isEqualTo(antes);
		assertThat(numeroDaLista(id).get("motivo").isNull()).isTrue();
	}

	@Test
	void ca02_10_depois_da_falha_repetir_funciona() {
		long id = semearNumero("b", "conectado", ANTES);
		evo.instancia("b", "open", null);
		evo.falhar("logout", "500");
		espera502(desconectar(id), "evolution_indisponivel");
		evo.zerar();
		evo.instancia("b", "open", null);
		assertThat(status(desconectar(id))).isEqualTo(200);
		assertThat(linha(id)).containsEntry("status", "desconectado");
	}

	@Test
	void ca02_10_numero_inexistente_da_404_sem_chamar_a_evolution() {
		espera(desconectar(987654), 404, "Número não encontrado");
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca02_10_o_principal_desconecta_sem_mexer_nos_outros() {
		evo.instancia("teste", "open", null);
		evo.instancia("outro", "open", null);
		long outro = semearNumero("outro", "conectado", ANTES);
		var r = desconectar(idDoPrincipal);
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("principal").asBoolean()).isTrue();
		assertThat(evo.instancias().get("outro").estado).isEqualTo("open");
		assertThat(linha(outro)).containsEntry("status", "conectado");
	}

	// --- D8: o estado em memória ---

	// Alinhado ao Python na spec 07 (D8 revista): numeros.consultar_status so tira o pareamento (numeros.py:593-594);
	// a marca de sessao encerrada so sai com connection.update open, /qr, /reconectar, conectar-novo e a exclusao.
	// O teste antigo (spec 02) dizia que o /status com open limpava a marca; o motivo so ficava escondido pelo status
	// conectado. Agora a marca continua e reaparece quando o numero cai de novo.
	@Test
	void ca02_10_o_status_que_encontra_open_nao_limpa_a_marca_so_a_esconde_enquanto_conectado() {
		long id = semearNumero("b", "conectado", ANTES);
		evo.instancia("b", "open", JID_DO_BOT);
		assertThat(status(desconectar(id))).isEqualTo(200);
		assertThat(numeroDaLista(id).get("motivo").asString()).isEqualTo("sessao_encerrada");
		evo.instancias().get("b").estado = "open"; // o celular reconectou
		var r = consultarStatus(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("status").asString()).isEqualTo("conectado");
		var n = numeroDaLista(id);
		assertThat(n.get("status").asString()).isEqualTo("conectado");
		assertThat(n.get("motivo").isNull()).as("conectado: o motivo nao aparece").isTrue();
		// cai de novo: a marca (que o /status nao limpou) volta a aparecer
		jdbc.sql("UPDATE numero SET status = 'desconectado' WHERE id = ?").param(id).update();
		assertThat(numeroDaLista(id).get("motivo").asString()).isEqualTo("sessao_encerrada");
		// port: test_ca35_9_motivo_sessao_encerrada (revisao da D8)
	}

	@Test
	void ca02_10_o_delete_limpa_o_motivo_e_um_numero_novo_com_o_mesmo_nome_nasce_sem_ele() {
		long id = semearNumero("b", "conectado", ANTES);
		evo.instancia("b", "open", null);
		assertThat(status(desconectar(id))).isEqualTo(200);
		assertThat(status(delete(id))).isEqualTo(200);
		long novo = semearNumero("b");
		assertThat(numeroDaLista(novo).get("motivo").isNull()).isTrue();
	}

	@Test
	void ca02_10_o_motivo_so_vale_enquanto_nao_conectado() {
		long id = semearNumero("b", "conectado", ANTES);
		evo.instancia("b", "open", null);
		assertThat(status(desconectar(id))).isEqualTo(200);
		jdbc.sql("UPDATE numero SET status = 'conectado' WHERE id = ?").param(id).update();
		assertThat(numeroDaLista(id).get("motivo").isNull()).isTrue();
	}
}
