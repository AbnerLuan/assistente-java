package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** CA12.1 e CA12.35: a volta da nuvem para a empresa na subida (o contexto é o da empresa; o pedido velho é da nuvem). */
@Timeout(240)
class TrocaDeNuvemParaEmpresaTest extends BaseDoAgendador {

	private long abertoReal(String jid, String pedidoId) {
		long c = conversaId(numA, jid);
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ?").param(c).query(Long.class).single();
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em, "
				+ "provedor, transporte) VALUES (?, ?, 'real', ?, ?, ?, 'empresa', 'sincrono')").params(pedidoId, c, ultima, ultima, agora())
			.update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		return c;
	}

	// port: test_spec12_nuvem.py::test_troca_nuvem_para_empresa_com_pedido_em_aberto
	@Test
	void ca12_35_troca_de_nuvem_para_empresa_com_pedido_em_aberto_o_velho_fica_interrompido_e_o_novo_sai_pela_empresa() {
		ligarSombra();
		cliente("oi");
		long c = convA();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		abertoReal(CLI, "aberto");
		jdbc.sql("UPDATE atendimento_pedido SET modo = 'sombra', provedor = 'nuvem' WHERE pedido_id = 'aberto'").update();
		relogio.avancar(java.time.Duration.ofSeconds(30));
		assertThat(agendador.recuperarInterrompidos()).isEqualTo(1);
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		assertThat(rodarAgendador()).isEqualTo(1);
		var ps = pedidosDe(c);
		assertThat(ps).hasSize(2);
		assertThat(ps.get(0).get("erro")).isEqualTo("interrompido");
		assertThat(ps.get(0).get("provedor")).isEqualTo("nuvem");
		assertThat(ps.get(1).get("provedor")).isEqualTo("empresa");
		assertThat(ps.get(1).get("acao")).isEqualTo("responder");
		assertThat(empresa.quantos()).isEqualTo(1);
		assertThat(usos()).isEmpty();
	}
}
