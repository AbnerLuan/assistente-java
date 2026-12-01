package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** CAU5.4.2 (spec U5 lote 2): com o limite de custo do mês atingido, a função e o envio concordam que a IA não responde (o envio transfere). */
@Timeout(120)
class RespostaDaIaParidadeNaNuvemTest extends BaseDaNuvem {

	@Autowired
	PreparacaoDoPedido preparacao;
	@Autowired
	LeitorDaRespostaDaIa leitor;

	@Test
	void cau5_4_2_custo_do_mes_atingido_a_funcao_diz_limite_e_o_envio_transfere() {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 9, 0, 0));
		PostgresDeTeste.comoDono("UPDATE limite_do_cliente SET custo_ia_mes_usd = 10");
		config(numA, "modo", "ia_primeiro", "ia_base", BASE_COM_SERVICOS);
		long conversa = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(conversa, "user", "oi", "2026-10-16T08:59:00");
		semearUso(conversa, CLI, 10, "atendimento_resposta", agora());
		var n = leitor.porNumero(true).stream().filter(x -> x.numeroId() == numA).findFirst().orElseThrow();
		assertThat(n.resposta().motivo()).isEqualTo("limite");
		assertThat(n.resposta().responde()).isFalse();
		assertThat(preparacao.preparar(conversa)).isInstanceOf(Automatica.class);
	}

	@Test
	void cau5_4_2_com_folga_no_mes_a_funcao_e_o_envio_respondem() {
		relogio.definir(LocalDateTime.of(2026, 10, 16, 9, 0, 0));
		PostgresDeTeste.comoDono("UPDATE limite_do_cliente SET custo_ia_mes_usd = 100000");
		config(numA, "modo", "ia_primeiro", "ia_base", BASE_COM_SERVICOS);
		long conversa = semearConversa(numA, CLI, "Maria", "ia");
		semearMensagem(conversa, "user", "oi", "2026-10-16T08:59:00");
		semearUso(conversa, CLI, 10, "atendimento_resposta", agora());
		assertThat(leitor.porNumero(true).stream().filter(x -> x.numeroId() == numA).findFirst().orElseThrow().resposta().responde()).isTrue();
		assertThat(preparacao.preparar(conversa) instanceof Preparado).isTrue();
	}
}
