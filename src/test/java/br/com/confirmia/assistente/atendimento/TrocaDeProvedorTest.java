package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * CA12.1 e CA12.35 (nuvem): trocar o provedor entre reinícios com pedido em aberto. O Python troca {@code provedor.PROVEDOR} por
 * monkeypatch; aqui o contexto é o da subida com o provedor novo e o pedido velho é semeado com o provedor da subida anterior. Portes de
 * test_spec12_nuvem.py (empresa para nuvem; a volta, para a empresa, está em {@link TrocaDeNuvemParaEmpresaTest}) e do texto da base
 * (CA12.24) que chega intacto ao system.
 */
@Timeout(240)
class TrocaDeProvedorTest extends BaseDaNuvem {

	private long abertoReal(String jid, String pedidoId) {
		long c = conversaId(numA, jid);
		long ultima = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ?").param(c).query(Long.class).single();
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, ultima_msg_cliente_id, novas_a_partir_de_id, iniciado_em, "
				+ "provedor, transporte) VALUES (?, ?, 'real', ?, ?, ?, 'empresa', 'sincrono')").params(pedidoId, c, ultima, ultima, agora())
			.update();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		return c;
	}

	private long semearAberto(String provedor) {
		cliente("oi");
		long c = convA();
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = NULL WHERE conversa_id = ?").param(c).update();
		abertoReal(CLI, "aberto");
		jdbc.sql("UPDATE atendimento_pedido SET modo = 'sombra', provedor = ? WHERE pedido_id = 'aberto'").param(provedor).update();
		return c;
	}

	// port: test_spec12_nuvem.py::test_troca_empresa_para_nuvem_com_pedido_em_aberto
	@Test
	void ca12_35_troca_de_empresa_para_nuvem_com_pedido_em_aberto_o_velho_fica_interrompido_e_o_novo_sai_pela_nuvem() {
		ligarSombra();
		long c = semearAberto("empresa");
		PonteDasFalsas.nuvemPadrao(Nuvem.responder("oi!"));
		relogio.avancar(java.time.Duration.ofSeconds(30));
		assertThat(agendador.recuperarInterrompidos()).isEqualTo(1);
		jdbc.sql("UPDATE atendimento_conversa SET responder_em = ? WHERE conversa_id = ?").params(agora(), c).update();
		assertThat(rodarAgendador()).isEqualTo(1);
		var ps = pedidosDe(c);
		assertThat(ps).hasSize(2);
		assertThat(ps.get(0).get("erro")).isEqualTo("interrompido");
		assertThat(ps.get(0).get("provedor")).isEqualTo("empresa");
		assertThat(ps.get(1).get("provedor")).isEqualTo("nuvem");
		assertThat(ps.get(1).get("acao")).isEqualTo("responder");
		assertThat(empresa.quantos()).isZero();
		assertThat(PonteDasFalsas.nuvemPedidos()).hasSize(1);
		assertThat(contar("atendimento_pedido", "concluido_em IS NULL")).isZero();
	}

	// port: test_spec12_nuvem.py::test_base_com_unicode_e_emoji_chega_intacta
	@Test
	void ca12_24_a_base_com_unicode_e_emoji_chega_intacta_ao_system() {
		String base = "Preço: R$ 10,00 😀👩‍👩‍👧 مرحبا ‮ ação\nlinha 2 <b>&amp;</b>";
		String instrucoes = "Seja cordial 🙂";
		PonteDasFalsas.nuvemPadrao(Nuvem.naoResponder("x"));
		config(numA, "modo", "sombra", "ia_base", base, "ia_instrucoes", instrucoes);
		cicloCom("oi");
		var recebido = PonteDasFalsas.nuvemPedidos().getFirst().json();
		assertThat(recebido.path("system").get(2).path("text").asString()).contains(base);
		assertThat(recebido.path("system").get(1).path("text").asString()).contains(instrucoes);
	}

	// port: test_spec12_nuvem.py::test_base_com_30000_caracteres_aceita_e_30001_recusada (a base de 30000 caracteres chega ao system; a recusa é da rota, 14)
	@Test
	void ca12_24_a_base_de_30000_caracteres_chega_inteira_ao_system() {
		PonteDasFalsas.nuvemPadrao(Nuvem.naoResponder("x"));
		config(numA, "modo", "sombra", "ia_base", "c".repeat(30000));
		cicloCom("oi");
		assertThat(PonteDasFalsas.nuvemPedidos().getFirst().json().path("system").get(2).path("text").asString()).contains("c".repeat(30000));
	}
}
