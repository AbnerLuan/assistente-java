package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agentes.DisparoDeLembretes;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAF4.22b (spec F4, F4b, D14) no PESSOAL: a volta dos lembretes percorre só os clientes ativos, então um lembrete vencido de cliente suspenso não sai (relógio fixo, nenhum
 * envio, nenhum turno, nenhum uso). O lembrete é do dono e fica pendente: ao voltar a ativo ele segue o fluxo de sempre (não é resposta a mensagem da suspensão), e nada
 * é enviado por causa das mensagens gravadas na suspensão.
 */
@Timeout(90)
class LembretesDeClienteSuspensoTest extends BaseDoTratador {

	@Autowired
	private DisparoDeLembretes lembretes;

	@BeforeEach
	void suspender() {
		situacao("suspenso");
	}

	@AfterEach
	void reativar() {
		situacao("ativo");
	}

	private static void situacao(String situacao) {
		PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE cliente SET situacao = '" + situacao + "' WHERE id = 1");
	}

	@Test
	void caf4_22b_lembrete_vencido_de_cliente_suspenso_nao_sai_e_a_mensagem_da_suspensao_nao_gera_resposta_ao_voltar() {
		long c = autorizada(CLIENTE);
		long l = semearLembrete(c, "pagar a conta", agoraMais(-60));
		postar(msg(CLIENTE, "SUSP-L").texto("oi, escrevendo na suspensão"));
		esperarAte(() -> contar("mensagem", "conversa_id = ?", c) >= 1, 15);
		ForaDoContexto.executar(lembretes::verificarUmaVez);
		assertThat(envios()).as("nenhum envio").isEmpty();
		assertThat(jdbc.sql("SELECT disparado_em IS NULL FROM lembrete WHERE id = ?").param(l).query(Boolean.class).single()).isTrue();
		assertThat(cerebro.chamadas()).isEmpty();
		assertThat(contar("uso", "")).isZero();
		situacao("ativo");
		ForaDoContexto.executar(lembretes::verificarUmaVez);
		assertThat(cerebro.chamadas()).as("a mensagem da suspensão não vira turno").isEmpty();
		assertThat(contar("mensagem", "papel = 'assistant'")).isZero();
		assertThat(contar("uso", "")).isZero();
	}
}
