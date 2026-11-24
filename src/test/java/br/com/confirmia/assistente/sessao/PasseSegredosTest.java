package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.system.CapturedOutput;

/**
 * CA09.12 (garantia 5 estendida, D12): nada do segredo mestre nem do passe em log, banco ou resposta de erro. A varredura
 * geral roda no fim de TODO teste da {@link PasseBase}; aqui ficam os testes que a provocam de propósito.
 */
class PasseSegredosTest extends PasseBase {

	@Test
	void ca09_12_fluxo_completo_deixa_so_o_jti_no_banco_e_a_recusa_no_log(CapturedOutput saida) {
		// port: test_spec09_passe.py::test_ca09_9_fluxo_completo_sem_vazamento
		String p = pedirPasse();
		// o destino aqui é o mesmo contexto: o passe é de ATENDIMENTO para ATENDIMENTO, então recusa; o válido vem do MASTER
		String valido = passe();
		var r = trocar(valido);
		aceito(r);
		recusado(trocar(valido, ip(2)));
		String adulterado = valido.substring(0, valido.length() - 3) + "AAA";
		recusado(trocar(registrar(adulterado), ip(3)));
		assertThat(texto(r)).doesNotContain(valido).doesNotContain(MASTER);
		String jti = claimsDoPasse(valido).get("jti").asString();
		assertThat(jtiUsados()).containsExactly(jti);
		assertThat(jdbc.sql(
				"SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'painel_passe_usado' ORDER BY ordinal_position")
				.query(String.class).list())
				.containsExactly("jti", "usado_em");
		assertThat(saida.getAll().toLowerCase()).contains("recusado");
		assertThat(saida.getAll()).doesNotContain(p).doesNotContain(valido).doesNotContain(adulterado);
	}

	@Test
	void ca09_12_o_debug_do_spring_mvc_nao_leva_o_passe_do_emitir_ao_log(CapturedOutput saida) {
		String p = pedirPasse();
		assertThat(saida.getAll()).doesNotContain(p).doesNotContain(p.split("\\.")[1]).doesNotContain(p.split("\\.")[2]);
		if (saida.getAll().contains("Writing [{url=")) {
			assertThat(saida.getAll()).contains("#passe=[passe]");
		}
	}

	@Test
	void ca09_12_respostas_de_erro_nunca_trazem_o_passe_a_assinatura_nem_o_segredo() {
		// port: test_spec09_passe.py::test_ca09_9_respostas_de_erro_nunca_trazem_o_passe
		int n = 0;
		for (String valor : List.of(passe(Map.of("iat", agoraEpoch() - 100, "exp", agoraEpoch() - 40)),
				passe(Map.of("aud", "ATENDIMENTO")), passeCom(SEGREDO, Map.of()), "lixo-" + MASTER)) {
			var r = trocar(valor, ip(++n));
			assertThat(texto(r)).doesNotContain(valor).doesNotContain(valor.split("\\.")[valor.split("\\.").length - 1])
					.doesNotContain(MASTER);
		}
	}

	@Test
	void ca09_12_o_segredo_mestre_enviado_como_passe_nao_volta_na_resposta_nem_no_log(CapturedOutput saida) {
		var r = trocar(MASTER);
		recusado(r);
		assertThat(texto(r)).doesNotContain(MASTER);
		assertThat(saida.getAll()).doesNotContain(MASTER);
		assertThat(despejoDoBanco()).doesNotContain(MASTER);
	}

	@Test
	void ca09_12_mudanca_de_configuracao_em_execucao_nao_deixa_o_segredo_no_log(CapturedOutput saida) {
		configurar("  " + MASTER + "  ", "ftp://invalida");
		assertThat(status(emitirComo(tokenDoDono()))).isEqualTo(404);
		assertThat(status(trocar("lixo"))).isEqualTo(404);
		configurar(MASTER.substring(0, 20), URL_ATENDIMENTO);
		assertThat(status(trocar("lixo"))).isEqualTo(404);
		assertThat(saida.getAll()).doesNotContain(MASTER).doesNotContain(MASTER.substring(0, 20)).doesNotContain("ftp://invalida");
	}

	@Test
	void ca09_12_a_resposta_do_status_nunca_traz_a_url_nem_o_segredo() {
		var r = obter("/api/status", tokenDoDono());
		assertThat(corpo(r).get("outro_painel").asBoolean()).isTrue();
		assertThat(texto(r)).doesNotContain(URL_ATENDIMENTO).doesNotContain("exemplo.invalid").doesNotContain(MASTER)
				.doesNotContain("PAINEL");
	}

	@Test
	void ca09_12_a_auditoria_do_emitir_nao_leva_o_passe_nem_o_corpo() {
		String p = pedirPasse();
		var linhas = auditoriaTodas();
		assertThat(linhas).hasSize(1);
		assertThat(linhas.get(0).toString()).doesNotContain(p).doesNotContain(MASTER).doesNotContain("passe=");
		assertThat(corpo(obter("/api/auditoria", tokenDoDono())).toString()).doesNotContain(p);
	}
}
