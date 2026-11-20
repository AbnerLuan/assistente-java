package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

/**
 * CA05.2 / D3 com as duas variáveis válidas (segredo de 47 bytes, diferente do JWT_SECRET, e URL válida):
 * {@code outro_painel} é {@code true}, e nenhum valor aparece na resposta, no log nem no banco. As propriedades são as
 * que o {@code nucleo/Segredos} lê quando não há variável de ambiente: {@code assistente.painel-master-secret} e
 * {@code assistente.painel-outro-url}. Portado de test_ca09_8_ligado_status_true_sem_url.
 */
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = { "assistente.painel-master-secret=" + OutroPainelNoStatusLigadoTest.MASTER,
		"assistente.painel-outro-url=" + OutroPainelNoStatusLigadoTest.URL })
class OutroPainelNoStatusLigadoTest extends BaseDePainel {

	static final String MASTER = "master-sintetico-do-painel-0123456789-abcdefghij";
	static final String URL = "https://atendimento.exemplo.test";

	@Test
	void ca05_2_configuracao_valida_liga_sem_vazar_valor_nenhum(CapturedOutput saida) {
		var r = obter("/api/status", tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("outro_painel").asBoolean()).isTrue();
		assertThat(texto(r)).doesNotContain(MASTER).doesNotContain(URL).doesNotContain("atendimento.exemplo");
		assertThat(saida.getAll()).doesNotContain(MASTER).doesNotContain(URL);
		assertThat(despejoDoBanco()).doesNotContain(MASTER).doesNotContain(URL);
	}

	@Test
	void ca05_2_continua_true_para_qualquer_sessao() {
		assertThat(corpo(obter("/api/status", usuario("sem-nada"))).get("outro_painel").asBoolean()).isTrue();
	}
}
