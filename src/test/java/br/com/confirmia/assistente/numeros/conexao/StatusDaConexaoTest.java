package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** CA25.2: a tradução do state da Evolution é a das três cópias do mapa que existiam (controller, máquina, verificação). */
class StatusDaConexaoTest {

	/** O mapa que estava copiado em NumerosController, MaquinaDeConexao e VerificacaoDosNumeros (git log da spec 25). */
	private static final Map<String, String> MAPA_ANTIGO = Map.of("open", "conectado", "connecting", "conectando", "close",
			"desconectado");

	@ParameterizedTest
	@ValueSource(strings = {"open", "connecting", "close"})
	void ca25_2_open_connecting_e_close_dao_o_mesmo_texto_do_mapa_antigo(String state) {
		var status = StatusDaConexao.daEvolution(state);
		assertThat(status).isPresent();
		assertThat(status.orElseThrow().valor()).isEqualTo(MAPA_ANTIGO.get(state));
	}

	@Test
	void ca25_2_os_tres_valores_gravados_sao_conectado_conectando_e_desconectado() {
		assertThat(StatusDaConexao.daEvolution("open")).contains(StatusDaConexao.CONECTADO);
		assertThat(StatusDaConexao.daEvolution("connecting")).contains(StatusDaConexao.CONECTANDO);
		assertThat(StatusDaConexao.daEvolution("close")).contains(StatusDaConexao.DESCONECTADO);
		assertThat(StatusDaConexao.values()).extracting(StatusDaConexao::valor)
				.containsExactlyInAnyOrder("conectado", "conectando", "desconectado");
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "OPEN", "Open", "closed", "refused", "unknown", " open", "open ", "connecting\n",
			"aberta", "‮open", "o\u0000pen", "close​"})
	void ca25_2_outro_state_nao_tem_status_como_o_mapa_antigo(String state) {
		assertThat(MAPA_ANTIGO.get(state)).isNull();
		assertThat(StatusDaConexao.daEvolution(state)).isEqualTo(Optional.empty());
	}

	@ParameterizedTest
	@NullSource
	void ca25_2_state_nulo_nao_tem_status_e_nao_lanca(String state) {
		assertThat(StatusDaConexao.daEvolution(state)).isEmpty();
	}
}
