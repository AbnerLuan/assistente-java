package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.context.annotation.Import;

import br.com.confirmia.assistente.base.teste.ConfigDoResolvedor;

/** CA10.15 (D11): a resposta do serviço acima do teto (o do TestadorDeServico) é falha e nada é enviado; abaixo dele, vale. */
@Import(ConfigDoResolvedor.class)
@Timeout(120)
class ServicoCorpoGrandeTest extends BaseDoCerebro {

	@Test
	void ca10_15_corpo_acima_do_teto_e_falha_com_warning_e_nada_e_enviado() {
		long servicoId = servicoDoCerebro();
		long conversa = conversaDeServico(CLIENTE, servicoId);
		String nome = jdbc.sql("SELECT nome FROM servico WHERE id = ?").param(servicoId).query(String.class).single();
		servico.responder(200, "{\"reply\":\"" + "x".repeat(70_000) + "\"}");
		postar(msg(CLIENTE).texto("oi"));
		esperarAte(() -> log.tem("WARNING", "Serviço '" + nome + "' falhou para " + CLIENTE + ": CorpoGrandeDemais"), 15);
		aquietar();
		assentar();
		assertThat(envios()).isEmpty();
		assertThat(papeis(conversa)).containsExactly("user");
		assertThat(locks.quantos()).isZero();
	}

	@Test
	void ca10_15_corpo_logo_abaixo_do_teto_ainda_vale() {
		long servicoId = servicoDoCerebro();
		long conversa = conversaDeServico(CLIENTE, servicoId);
		String reply = "y".repeat(60_000);
		servico.responder(200, "{\"reply\":\"" + reply + "\"}");
		postar(msg(CLIENTE).texto("oi"));
		esperarEnvios(1);
		assentar();
		assertThat(textosEnviados()).containsExactly(reply);
		assertThat(papeis(conversa)).containsExactly("user", "assistant");
	}
}
