package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;
import br.com.confirmia.assistente.central.CentralFalsa.Resp;

/**
 * Spec 11c, CA11c.17 e CA11c.18 pelo webhook: a reentrega repete as chaves das escritas novas, escritas diferentes numeram
 * {@code :1}, {@code :2} e {@code :3} em ordem, e a falha da Central (timeout, 5xx) nunca derruba o webhook: ele responde
 * {@code 200 {"ok": true}} (o {@code postar} do teste confere) e a resposta do modelo sai.
 */
@Timeout(600)
class CentralWebhook11cTest extends BaseDaCentral11c {

	static Stream<Arguments> as16ECadaFalha() {
		var l = new ArrayList<Arguments>();
		for (String nome : NOMES_11C) {
			l.add(Arguments.of(nome, "timeout"));
			l.add(Arguments.of(nome, "5xx"));
		}
		return l.stream();
	}

	// port: test_qa_central.py::test_falha_da_central_nao_derruba_o_webhook (as 16 da 11c)
	@ParameterizedTest(name = "{0} com {1}")
	@MethodSource("as16ECadaFalha")
	void ca11c_18_falha_da_central_nao_derruba_o_webhook(String nome, String falha) {
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		central.roteiro(falha.equals("timeout") ? Resp.silencio() : Resp.json(503, mapa("mensagem", "fora")));
		claude.roteiro(SONNET, Resposta.ferramenta("a", nome, args(nome)), Resposta.texto("Deu certo ou nao, falo depois."));
		falarMsg(msg(DONO, mid("W11C")).texto("faz isso"));
		assertThat(ultimaResposta()).isEqualTo("Deu certo ou nao, falo depois.");
		assertThat(textosEnviados()).noneMatch(t -> t.contains("Deu problema"));
		var tool = resultadosDaUltimaVolta().getFirst();
		assertThat(ehErro(tool)).isTrue();
		assertThat(conteudo(tool)).startsWith("Erro: ");
		assertThat(locks.quantos()).isZero();
		assertThat(central.pedidos()).hasSize(1);
	}

	static Stream<String> escritasDeAmostra() {
		return Stream.of("central_conta_ajustar", "central_lancamento_excluir", "central_movimentacao_lancar", "central_snapshot", "central_saldo_manual");
	}

	// port: test_qa_central.py::test_webhook_usa_id_da_mensagem_e_reentrega_repete_a_chave (as escritas novas)
	@ParameterizedTest
	@MethodSource("escritasDeAmostra")
	void ca11c_17_a_reentrega_do_webhook_repete_as_chaves(String nome) {
		String m = mid("3EB0REENTREGA");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		responderEscrita("ok");
		for (int i = 0; i < 2; i++) {
			claude.roteiro(SONNET, Resposta.ferramenta("a", nome, args(nome)), Resposta.texto("feito"));
			postar(msg(DONO, m).texto("faz isso"));
			aquietar();
		}
		assertThat(central.chaves()).isNotEmpty().allMatch(k -> k.equals(m + ":1"));
		assertThat(ultimaResposta()).isEqualTo("feito");
	}

	// port: test_qa_spec48.py::test_ca48_9_escritas_diferentes_no_mesmo_turno_numeram_em_ordem (pelo webhook)
	@Test
	void ca11c_17_escritas_diferentes_numeram_1_2_e_3_em_ordem_e_a_recusa_local_nao_gasta_numero() {
		String m = mid("3EB0SEQ");
		responderEscrita("ok");
		var res = rodarPelaConversa(DONO, m, chamada("central_conta_ajustar", args("central_conta_ajustar")),
				chamada("central_conta_ajustar", entrada("conta", "", "valor", "1")), chamada("central_lancamento_excluir", args("central_lancamento_excluir")),
				chamada("central_snapshot", entrada()));
		assertThat(res).hasSize(4);
		assertThat(ehErro(res.get(1))).isTrue();
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":2", m + ":3");
	}

	// port: test_qa_central.py::test_duas_tool_use_na_mesma_volta_numeradas_em_ordem (as novas, na mesma volta do modelo)
	@Test
	void ca11c_17_duas_tool_use_na_mesma_volta_saem_numeradas_na_ordem() {
		String m = mid("3EB0VOLTA");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		responderEscrita("ok");
		claude.roteiro(SONNET,
				Resposta.blocos("tool_use", Resposta.toolUse("a", "central_lancamento_editar", args("central_lancamento_editar")),
						Resposta.toolUse("b", "central_movimentacao_excluir", args("central_movimentacao_excluir"))),
				Resposta.texto("ok"));
		falarMsg(msg(DONO, m).texto("x"));
		assertThat(central.chaves()).containsExactly(m + ":1", m + ":2");
		assertThat(central.pedidos().stream().map(p -> p.metodo()).toList()).containsExactly("PATCH", "DELETE");
	}

	static List<String> leituras() {
		return List.of("central_contas", "central_movimentacoes", "central_simular_aporte", "central_independencia");
	}
}
