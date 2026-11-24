package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/** CA07.17: a saida de /api/numeros com motivo, proxima_tentativa e aviso vindos da situacao (CA35.9, numeros.py:710-724). */
class SaidaDeNumerosTest extends BaseDeConexao {

	// port: test_ca35_9_chaves_novas_em_repouso_sao_nulas
	@Test
	void ca07_17_em_repouso_as_tres_chaves_saem_nulas_em_toda_rota_que_devolve_o_numero() {
		long b = numero("b", "close");
		for (var n : corpo(get("/api/numeros"))) {
			assertThat(n.propertyNames()).containsExactlyElementsOf(CHAVES_DO_NUMERO);
			assertThat(n.get("motivo").isNull()).isTrue();
			assertThat(n.get("proxima_tentativa").isNull()).isTrue();
			assertThat(n.get("aviso").isNull()).isTrue();
		}
		var patch = corpo(patch(b, corpoJson("apelido", "Outro")));
		assertThat(patch.get("motivo").isNull()).isTrue();
		var novo = corpo(cadastrar("c", "C"));
		assertThat(novo.get("motivo").isNull()).isTrue();
		assertThat(novo.get("aviso").isNull()).isTrue();
	}

	// port: test_ca35_9_motivo_sessao_encerrada
	@Test
	void ca07_17_motivo_sessao_encerrada() {
		long id = numero("b", "close");
		conexao(id, "close", 401);
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		assertThat(proximaTentativaDe(id)).isNull();
	}

	// port: test_ca35_9_motivo_conflito, test_ca35_9_conflito_tem_precedencia_sobre_logout
	@Test
	void ca07_17_precedencia_conflito_depois_sessao_encerrada_depois_reconectando() {
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		verificacao.verificarNumeros(); // reconexao automatica (a falsa responde com QR => sessao perdida)
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		for (int i = 0; i < 10; i++) {
			conexao(id, "close", 440);
		}
		assertThat(motivoDe(id)).isEqualTo("conflito");
		assertThat(proximaTentativaDe(id)).isNull();
	}

	@Test
	void ca07_17_reconectando_perde_para_sessao_encerrada() {
		evo.qrNoConnect(false);
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		verificacao.verificarNumeros();
		assertThat(motivoDe(id)).isEqualTo("reconectando");
		conexao(id, "close", 401);
		assertThat(motivoDe(id)).isEqualTo("sessao_encerrada");
		assertThat(proximaTentativaDe(id)).as("so reconectando mostra a proxima tentativa").isNull();
	}

	// port: test_ca35_9_conectado_nao_mostra_motivo
	@Test
	void ca07_17_conectado_nao_mostra_motivo_mas_mostra_aviso() {
		long id = numero("b", "open", "conectado", "2026-10-12T10:00:00");
		conexao(id, "close", 401);
		jdbc.sql("UPDATE numero SET status = 'conectado' WHERE id = ?").param(id).update();
		assertThat(motivoDe(id)).isNull();
		evo.instancias().get("b").ownerJid = "5500000000011@s.whatsapp.net";
		evo.instancia("c", "open", "5500000000011@s.whatsapp.net");
		verificacao.verificarNumeros();
		assertThat(avisoDe(id)).isEqualTo("Este celular também está conectado na instância c");
	}

	// port: test_ca35_9_motivo_reconectando_traz_horario
	@Test
	void ca07_17_reconectando_traz_o_horario_da_proxima_tentativa() {
		evo.qrNoConnect(false);
		long id = numero("b", "close", "desconectado", "2026-10-12T09:00:00");
		verificacao.verificarNumeros();
		assertThat(proximaTentativaDe(id)).isEqualTo("2026-10-12T10:01:00");
	}

	// port: test_ca35_9_resposta_nao_traz_segredo_nem_qr, test_ca03_6_qr_nao_aparece_na_listagem
	@Test
	void ca07_17_nenhuma_rota_de_numeros_traz_qr_token_ou_hash_fora_de_qr_e_reconectar_e_conectar_novo() {
		long b = numero("b", "close");
		var todas = new java.util.ArrayList<String>();
		todas.add(texto(qr(b)));
		todas.add(texto(reconectar(b)));
		todas.add(texto(conectarNovo("joao-vendas", "J")));
		assertThat(todas.getFirst()).contains(EvolutionFalsa.qr(1)); // a unica que traz QR e essa familia
		var outras = new java.util.ArrayList<String>();
		outras.add(texto(get("/api/numeros")));
		outras.add(texto(patch(b, corpoJson("apelido", "X"))));
		outras.add(texto(consultarStatus(b)));
		outras.add(texto(sincronizar(b)));
		outras.add(texto(desconectar(b)));
		outras.add(texto(cadastrar("c", "C")));
		for (String t : outras) {
			assertThat(t).doesNotContain("iVBORw0KGgoQRSEGREDO").doesNotContain("base64").doesNotContain(EvolutionFalsa.HASH)
					.doesNotContain(EvolutionFalsa.CHAVE).doesNotContain(tokenDoWebhook("b"));
		}
	}

	// port: test_ca35_9_sem_token_401
	@Test
	void ca07_17_sem_token_da_401() {
		assertThat(status(enviar("GET", "/api/numeros", null, null))).isEqualTo(401);
	}

	// port: test_ca35_9_numero_excluido_esquece_o_estado_em_memoria
	@Test
	void ca07_17_numero_excluido_esquece_o_estado_e_um_novo_com_a_mesma_instancia_comeca_limpo() {
		long id = numero("b", "close");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(1));
		conexao(id, "close", 401);
		for (int i = 0; i < 10; i++) {
			conexao(id, "close", 440);
		}
		assertThat(motivoDe(id)).isEqualTo("conflito");
		assertThat(status(delete(id))).isEqualTo(200);
		assertThat(estado.qrAtual("b")).isEmpty();
		assertThat(estado.conflitoAtivo("b")).isFalse();
		assertThat(estado.motivoDaQueda("b")).isNull();
		assertThat(estado.ultimoAtivo("b")).isEmpty();
		long novo = semearNumero("b");
		assertThat(motivoDe(novo)).isNull();
		assertThat(avisoDe(novo)).isNull();
		assertThat(proximaTentativaDe(novo)).isNull();
	}
}
