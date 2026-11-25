package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** CAF3.18 (spec F3, F3b, D14): custo de IA do mês do cliente estourado, a assistente técnica responde o 429 de hoje sem chamar a IA. */
@Timeout(120)
class LimiteDeCustoDaAssistenteTest extends BaseDaAssistente {

	private void usoDoMes(double custo) {
		jdbc.sql("INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j', 'm', 'atendimento_resposta', ?, ?)")
				.params(custo, agoraMenos(60, false)).update();
	}

	@Test
	void caf3_18_com_o_custo_do_mes_estourado_a_pergunta_da_429_sem_chamar_a_ia() {
		PostgresDeTeste.comoDono("UPDATE limite_do_cliente SET custo_ia_mes_usd = 10");
		usoDoMes(10);
		long antes = totalDeLinhas();
		var r = perguntar("oi");
		assertThat(r.status()).isEqualTo(429);
		assertThat(r.corpo()).isEqualTo("{\"detail\":\"" + TEXTO_LIMITE + "\"}");
		assertThat(chamadas()).isEmpty();
		assertThat(totalDeLinhas()).as("a pergunta barrada não é gravada").isEqualTo(antes);
	}

	@Test
	void abaixo_do_limite_do_mes_a_pergunta_passa() {
		PostgresDeTeste.comoDono("UPDATE limite_do_cliente SET custo_ia_mes_usd = 10");
		usoDoMes(5);
		ok(perguntar("oi"));
		assertThat(chamadas()).hasSize(1);
	}

	@Test
	void caf3_22_sem_limite_a_pergunta_passa_mesmo_com_muito_consumo() {
		usoDoMes(5000);
		ok(perguntar("oi"));
	}
}
