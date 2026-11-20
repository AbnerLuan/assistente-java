package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.central.CentralFalsa;

/**
 * CA11a.2 e D3: CENTRAL_URL, CENTRAL_TOKEN e CENTRAL_NUMERO lidos CRUS, com o {@code strip()} do Python e o
 * {@code rstrip("/")} na URL. Aqui a URL vem com espaços e três barras no fim, o token com espaços e o número só de espaço
 * (vale o MEU_JID): o pedido sai na URL certa, sem barra dupla, e com o token sem espaço.
 */
@Timeout(180)
class CentralVariaveisCruasTest extends BaseDaCentral {

	@DynamicPropertySource
	static void cruas(DynamicPropertyRegistry registro) {
		sobrescrever("assistente.central.url", "  " + CentralFalsa.compartilhada().url() + "///  ");
		sobrescrever("assistente.central-token", "  " + TOKEN + "  ");
		sobrescrever("assistente.central.numero", " \t ");
	}

	@Override
	protected String tokenDoContexto() {
		return TOKEN;
	}

	// port: test_variaveis_so_espaco_contam_como_vazias, test_cn_reload_vazia_ou_so_espaco_volta_para_meu_jid
	@Test
	void ca11a_2_a_configuracao_tira_espacos_e_as_barras_finais_da_url() {
		assertThat(config.url()).isEqualTo(central.url());
		assertThat(config.token()).isEqualTo(TOKEN);
		assertThat(config.numero()).isEmpty();
		assertThat(config.configurada()).isTrue();
	}

	@Test
	void ca11a_2_numero_so_de_espaco_vale_o_meu_jid() throws Exception {
		assertThat(centralDoCerebro.conversaPermitida(convDoDono())).isTrue();
		assertThat(exec("central_resumo")).isEqualTo("Resumo: saldo R$ 10,00");
		assertThat(centralDoCerebro.conversaPermitida(conv(OUTRO))).isFalse();
	}

	@Test
	void ca11a_4_o_pedido_sai_sem_barra_dupla_e_com_o_token_sem_espaco() throws Exception {
		exec("central_resumo");
		var p = primeiroPedido();
		assertThat(p.alvo()).isEqualTo(PREFIXO + "/resumo?escopo=tudo");
		assertThat(p.header("authorization")).isEqualTo("Bearer " + TOKEN);
	}
}
