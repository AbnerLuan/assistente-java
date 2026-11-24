package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.numeros.banco.GanchoNumeroCriado;

/**
 * CA23b.2: o evento {@code NumeroCriado} é síncrono. A configuração do atendimento nasce na mesma thread e na mesma transação de quem
 * publicou: desfeita a transação do chamador, a configuração some junto.
 */
@Timeout(120)
class NumeroCriadoSincronoTest extends BaseDoAtendimento {

	@Autowired
	private GanchoNumeroCriado gancho;
	@Autowired
	private PlatformTransactionManager transacoes;

	private long configs(long numeroId) {
		return jdbc.sql("SELECT count(*) FROM atendimento_config WHERE numero_id = ?").param(numeroId).query(Long.class).single();
	}

	@Test
	void ca23b_2_a_config_nasce_antes_de_o_gancho_voltar() {
		gancho.numeroCriado(numA, true);
		assertThat(configs(numA)).isEqualTo(1);
	}

	@Test
	void ca23b_2_a_config_participa_da_transacao_de_quem_publicou() {
		new TransactionTemplate(transacoes).executeWithoutResult(status -> {
			gancho.numeroCriado(numA, true);
			assertThat(configs(numA)).isEqualTo(1);
			status.setRollbackOnly();
		});
		assertThat(configs(numA)).isZero();
	}
}
