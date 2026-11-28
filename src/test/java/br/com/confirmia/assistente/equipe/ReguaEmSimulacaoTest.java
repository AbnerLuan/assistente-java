package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/**
 * Spec A, D5, CAA.5: a régua em {@code simulacao} roda, calcula e escreve um {@code INFO} por mudança que faria, sem gravar nada; a rota de prévia devolve a mesma lista.
 */
@TestPropertySource(properties = "assistente.cobranca.regua.modo=simulacao")
@ExtendWith(OutputCaptureExtension.class)
class ReguaEmSimulacaoTest extends BaseDaCobranca {

	@Test
	void caa5_a_simulacao_nao_muda_nada_loga_o_que_faria_e_a_previa_mostra_a_mesma_lista(CapturedOutput saida) {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		long id = assinar(c.clienteId(), "2026-11-20");
		hoje(2026, 11, 26);
		long eventos = escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura");
		var volta = voltaDaRegua();
		assertThat(volta.mudancas()).isEqualTo(1);
		assertThat(estadoDaAssinatura(id)).isEqualTo("teste");
		assertThat(situacao(c.clienteId())).isEqualTo("ativo");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_da_assinatura")).isEqualTo(eventos);
		assertThat(saida.getAll()).contains("régua (simulação): cliente " + c.clienteId() + " iria de teste para suspensa");
		var previa = corpo(obter("/api/equipe/cobranca/previa", tokenDaEquipe()));
		assertThat(previa).hasSize(1);
		assertThat(previa.get(0).get("cliente_id").asLong()).isEqualTo(c.clienteId());
		assertThat(previa.get(0).get("de").asString()).isEqualTo("teste");
		assertThat(previa.get(0).get("para").asString()).isEqualTo("suspensa");
		assertThat(previa.get(0).get("dias_de_atraso").asInt()).isEqualTo(6);
	}

	@Test
	void caa5_a_previa_e_vazia_sem_mudanca() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-30");
		assertThat(corpo(obter("/api/equipe/cobranca/previa", tokenDaEquipe()))).isEmpty();
	}
}
