package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Os limites por cliente no ATENDIMENTO nuvem (spec F3, F3b, D14): o custo de IA do mês a 100% vira a transferência automática {@code limite_custo}
 * (sem chamar a IA) e pula o pedido sombra; a 80% só avisa; sem limite (o cliente 1 da V8) nada bloqueia e nenhum aviso é gravado.
 */
@Timeout(120)
class LimitesDoAtendimentoTest extends BaseDaNuvem {

	private long comUsoNoMes(double gasto) {
		clienteEm("atend-a", numA, CLI, "primeira");
		long c = conversaId(numA, CLI);
		// sem o limite diário da conversa (padrão): o que bloqueia aqui é só o do mês do cliente
		limiteDaConversa(c, null);
		semearUso(c, CLI, gasto, "atendimento_resposta", agora());
		return c;
	}

	private static void limiteDoMes(String usd) {
		PostgresDeTeste.comoDono("UPDATE limite_do_cliente SET custo_ia_mes_usd = " + usd);
	}

	private long avisos(String tipo, int limiar) {
		return jdbc.sql("SELECT count(*) FROM aviso_de_limite WHERE tipo = ? AND limiar = ?").params(tipo, limiar).query(Long.class).single();
	}

	// CAF3.17: 80% pede normalmente e avisa
	@Test
	void caf3_17_a_80_por_cento_do_mes_pede_normalmente_e_grava_o_aviso_de_80() {
		PonteDasFalsas.nuvemPadrao(Nuvem.naoResponder("x"));
		limiteDoMes("10");
		comUsoNoMes(8);
		config(numA, "modo", "ia_primeiro");
		cicloCom("oi", "Maria");
		assertThat(PonteDasFalsas.nuvemPedidos()).hasSize(1);
		assertThat(avisos("custo_ia_mes", 80)).isEqualTo(1);
		assertThat(avisos("custo_ia_mes", 100)).isZero();
	}

	// CAF3.17: 100% transfere sem chamar a IA
	@Test
	void caf3_17_a_100_por_cento_do_mes_o_real_vira_transferencia_limite_custo_sem_chamar_a_ia() {
		limiteDoMes("10");
		long c = comUsoNoMes(10);
		config(numA, "modo", "ia_primeiro");
		cicloCom("oi", "Maria");
		assertThat(PonteDasFalsas.nuvemPedidos()).isEmpty();
		assertThat(enviadasAo(CLI)).containsExactly("Vou verificar os detalhes com atenção e já te retorno.");
		var l = linhaDe(c);
		assertThat(l.get("estado")).isEqualTo("humano");
		assertThat(l.get("motivo_transferencia")).isEqualTo("limite_custo");
		assertThat(pedidos()).isEmpty();
		assertThat(avisos("custo_ia_mes", 100)).isEqualTo(1);
		assertThat(avisos("custo_ia_mes", 80)).isEqualTo(1);
	}

	// CAF3.17: a transferência por custo do mês de um cliente não vem do limite diário da conversa (sem limite de mês, a conversa segue)
	@Test
	void sem_o_limite_do_mes_estourado_o_uso_alto_nao_transfere() {
		PonteDasFalsas.nuvemPadrao(Nuvem.naoResponder("x"));
		limiteDoMes("100000");
		comUsoNoMes(10);
		config(numA, "modo", "ia_primeiro");
		cicloCom("oi", "Maria");
		assertThat(PonteDasFalsas.nuvemPedidos()).hasSize(1);
	}

	// CAF3.17: o sombra é pulado
	@Test
	void caf3_17_a_100_por_cento_do_mes_o_pedido_sombra_e_pulado() {
		limiteDoMes("10");
		long c = comUsoNoMes(12);
		config(numA, "modo", "sombra");
		cicloCom("oi");
		assertThat(PonteDasFalsas.nuvemPedidos()).isEmpty();
		assertThat(pedidos()).isEmpty();
		assertThat(envios()).isEmpty();
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
		assertThat(avisos("custo_ia_mes", 100)).isEqualTo(1);
	}

	// CAF3.17 (o limite de custo zero bloqueia tudo)
	@Test
	void custo_zero_bloqueia_a_ia_do_cliente() {
		limiteDoMes("0");
		long c = comUsoNoMes(0);
		config(numA, "modo", "ia_primeiro");
		cicloCom("oi", "Maria");
		assertThat(PonteDasFalsas.nuvemPedidos()).isEmpty();
		assertThat(linhaDe(c).get("motivo_transferencia")).isEqualTo("limite_custo");
	}

	// CAF3.22: sem limite nada é bloqueado e nenhum aviso é gravado
	@Test
	void caf3_22_sem_limite_nada_bloqueia_mesmo_com_muito_consumo() {
		PonteDasFalsas.nuvemPadrao(Nuvem.naoResponder("x"));
		comUsoNoMes(5000);
		config(numA, "modo", "ia_primeiro");
		cicloCom("oi", "Maria");
		assertThat(PonteDasFalsas.nuvemPedidos()).hasSize(1);
		assertThat(jdbc.sql("SELECT count(*) FROM aviso_de_limite").query(Long.class).single()).isZero();
	}
}
