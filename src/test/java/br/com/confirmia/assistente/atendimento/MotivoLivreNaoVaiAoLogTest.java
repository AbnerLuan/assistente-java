package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;

/**
 * D12/D17: o motivo livre da IA pode ter dado de saúde em qualquer número; o log da transferência sem mensagem só traz o código conhecido ou o rótulo
 * genérico, nunca o texto livre (com ou sem nicho).
 */
@ExtendWith(OutputCaptureExtension.class)
@Timeout(240)
class MotivoLivreNaoVaiAoLogTest extends BaseDoAgendador {

	private static final String LIVRE = "gestante com dor no tratamento X";

	@Autowired
	private EntregaDaResposta entrega;

	private boolean silenciosaCom(String motivo) {
		ligar("ia_primeiro");
		cliente("oi");
		long c = convA();
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ?").param(c).query(Long.class).single();
		long pedido = jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, iniciado_em, concluido_em, acao) "
				+ "VALUES ('p-log', ?, 'real', ?, ?, ?, 'transferir') RETURNING id").params(c, ultima, agora(), agora()).query(Long.class).single();
		return entrega.entregar(pedido, Resultado.silenciosa(motivo), c, numA, CLI);
	}

	@Test
	void motivo_livre_nao_aparece_no_log_e_vira_o_rotulo_generico(CapturedOutput saida) {
		assertThat(silenciosaCom(LIVRE)).isTrue();
		assertThat(saida.getAll()).doesNotContain("gestante").doesNotContain("tratamento X")
				.contains("passa para o colaborador sem mensagem ao cliente (motivo transferencia");
	}

	@Test
	void codigo_conhecido_aparece_no_log(CapturedOutput saida) {
		assertThat(silenciosaCom("Pergunta de saúde")).isTrue();
		assertThat(saida.getAll()).contains("(motivo pergunta_de_saude");
	}
}
