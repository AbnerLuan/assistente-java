package br.com.confirmia.assistente.painel;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import br.com.confirmia.assistente.agentes.BaseDoCerebro;
import br.com.confirmia.assistente.agentes.EsperaDeTeste;
import br.com.confirmia.assistente.painel.AnthropicFalsa.Modelo;
import br.com.confirmia.assistente.painel.AnthropicFalsa.Passo;
import tools.jackson.databind.JsonNode;

/**
 * Spec 18b, D10 (b) (CA18.14): a busca de modelos ({@code GET /v1/models} do {@code /api/opcoes}) passa a ter a politica de
 * retentativa do {@code ClienteAnthropic} da spec 10: 2 retentativas (3 pedidos no total), so em 408, 409, 429, 5xx e erro de conexao,
 * com o teto de 60 s no {@code retry-after}. So depois cai na {@code MODELOS_RESERVA}. A espera e a {@code EsperaDeTeste} (nao dorme).
 *
 * <p>
 * Interface de producao esperada: {@code ClienteAnthropicModelos} recebe a {@code Espera} (o bean de teste a substitui).
 */
@Timeout(60)
@Import(BaseDoCerebro.Duplos.class)
class ModelosComRetentativaTest extends BaseDePainel {

	@Autowired
	private EsperaDeTeste espera;

	private JsonNode modelos() {
		var r = obter("/api/opcoes", tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r).get("modelos");
	}

	private static List<String> ids(JsonNode modelos) {
		var lista = new ArrayList<String>();
		modelos.forEach(m -> lista.add(m.get("id").asString()));
		return lista;
	}

	private void falsaComModelos() {
		espera.zerar();
		anthropic.modelos(new Modelo("claude-falso-1", "Falso Um"), new Modelo("claude-falso-2", "Falso Dois"));
	}

	@Test
	void ca18_14_429_529_e_200_trazem_os_modelos_da_falsa_em_3_pedidos() {
		falsaComModelos();
		anthropic.roteiro(Passo.status(429), Passo.status(529), Passo.ok());
		assertThat(ids(modelos())).containsExactly("claude-falso-1", "claude-falso-2");
		assertThat(anthropic.pedidos()).hasSize(3);
		assertThat(espera.esperas()).as("duas esperas, uma por retentativa").hasSize(2);
	}

	@Test
	void ca18_14_500_500_500_traz_a_reserva_em_3_pedidos() {
		falsaComModelos();
		anthropic.roteiro(Passo.status(500), Passo.status(500), Passo.status(500));
		OpcoesBase.confereReserva(modelos());
		assertThat(anthropic.pedidos()).hasSize(3);
	}

	@Test
	void ca18_14_um_quarto_pedido_nunca_sai_sao_so_2_retentativas() {
		falsaComModelos();
		anthropic.roteiro(Passo.status(500), Passo.status(500), Passo.status(500), Passo.ok());
		OpcoesBase.confereReserva(modelos());
		assertThat(anthropic.pedidos()).hasSize(3);
	}

	@Test
	void ca18_14_401_traz_a_reserva_em_1_pedido_sem_retentar() {
		falsaComModelos();
		anthropic.roteiro(Passo.status(401));
		OpcoesBase.confereReserva(modelos());
		assertThat(anthropic.pedidos()).hasSize(1);
		assertThat(espera.esperas()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(ints = { 400, 403, 404, 422 })
	void ca18_14_outros_4xx_nao_retentam(int status) {
		falsaComModelos();
		anthropic.roteiro(Passo.status(status), Passo.ok());
		OpcoesBase.confereReserva(modelos());
		assertThat(anthropic.pedidos()).hasSize(1);
	}

	@ParameterizedTest
	@ValueSource(ints = { 408, 409, 429, 500, 502, 503, 529 })
	void ca18_14_estes_status_retentam_e_a_segunda_tentativa_vale(int status) {
		falsaComModelos();
		anthropic.roteiro(Passo.status(status), Passo.ok());
		assertThat(ids(modelos())).containsExactly("claude-falso-1", "claude-falso-2");
		assertThat(anthropic.pedidos()).hasSize(2);
	}

	@Test
	void ca18_14_erro_de_conexao_tambem_retenta_e_cai_na_reserva_em_3_pedidos() {
		falsaComModelos();
		anthropic.falhar("derrubar");
		OpcoesBase.confereReserva(modelos());
		assertThat(anthropic.pedidos()).hasSize(3);
	}

	@Test
	void ca18_14_retry_after_enorme_espera_no_maximo_60_s() {
		falsaComModelos();
		anthropic.roteiro(new Passo(429, "4294967"), Passo.ok());
		assertThat(ids(modelos())).containsExactly("claude-falso-1", "claude-falso-2");
		assertThat(espera.esperas()).containsExactly(Duration.ofSeconds(60));
	}

	@Test
	void ca18_14_retry_after_pequeno_e_respeitado() {
		falsaComModelos();
		anthropic.roteiro(new Passo(429, "3"), Passo.ok());
		modelos();
		assertThat(espera.esperas()).containsExactly(Duration.ofSeconds(3));
	}

	@Test
	void ca18_14_uma_lista_vinda_so_na_retentativa_entra_no_cache_de_1_hora() {
		falsaComModelos();
		anthropic.roteiro(Passo.status(503), Passo.ok());
		modelos();
		assertThat(anthropic.pedidos()).hasSize(2);
		modelos();
		assertThat(anthropic.pedidos()).as("segunda chamada vem do cache").hasSize(2);
	}
}
