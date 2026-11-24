package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.numeros.banco.GanchoNumeroCriado;

/**
 * D3/D7: os ganchos do módulo. {@code numero_criado} (GanchoNumeroCriado da spec 02 passa por ConfigDoAtendimento.garantirConfig) e
 * {@code ao_subir} (garantirConfigs). Os dois idempotentes, sem apagar o que o dono já configurou.
 */
@Timeout(120)
class GanchosDoModuloTest extends BaseDoAtendimento {

	@Autowired
	private GanchoNumeroCriado gancho;
	@Autowired
	private ModuloAtendimento modulo;

	private static final String PADRAO = "Vou verificar os detalhes com atenção e já te retorno.";

	// port: test_spec43_passagem.py (texto padrão da passagem)
	@Test
	void d7_numero_criado_no_atendimento_grava_a_config_desligada_com_a_mensagem_padrao() {
		gancho.numeroCriado(numA, true);
		var l = jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(numA).query().singleRow();
		assertThat(l.get("modo")).isEqualTo("desligado");
		assertThat(l.get("mensagem_transferencia")).isEqualTo(PADRAO);
	}

	@Test
	void d7_numero_criado_de_novo_nao_sobrescreve_o_que_o_dono_configurou() {
		config(numA, "modo", "sombra", "mensagem_transferencia", "meu texto");
		gancho.numeroCriado(numA, true);
		var l = jdbc.sql("SELECT * FROM atendimento_config WHERE numero_id = ?").param(numA).query().singleRow();
		assertThat(l.get("modo")).isEqualTo("sombra");
		assertThat(l.get("mensagem_transferencia")).isEqualTo("meu texto");
	}

	@Test
	void d7_numero_criado_no_pessoal_nao_cria_config() {
		gancho.numeroCriado(numB, false);
		assertThat(contar("atendimento_config", "numero_id = ?", numB)).isZero();
	}

	@Test
	void d7_numero_criado_com_id_inexistente_so_loga_e_nao_lanca() {
		gancho.numeroCriado(999_999L, true);
		assertThat(contar("atendimento_config", "numero_id = 999999")).isZero();
	}

	@Test
	void d3_ao_subir_garante_uma_linha_para_cada_numero_sem_mexer_nas_existentes() {
		config(numA, "agrupamento_s", 44);
		modulo.aoSubir();
		assertThat(jdbc.sql("SELECT count(*) FROM atendimento_config").query(Long.class).single())
				.isEqualTo(jdbc.sql("SELECT count(*) FROM numero").query(Long.class).single());
		assertThat(num(jdbc.sql("SELECT agrupamento_s FROM atendimento_config WHERE numero_id = ?").param(numA).query().singleRow().get("agrupamento_s")))
				.isEqualTo(44);
		assertThat(jdbc.sql("SELECT mensagem_transferencia FROM atendimento_config WHERE numero_id = ?").param(numB).query(String.class).single())
				.isEqualTo(PADRAO);
	}
}
