package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** CA11a.2: sem token (só espaço e tabulação) toda ferramenta na conversa do dono diz que não está configurada, sem rede. */
@Timeout(180)
class CentralSemTokenTest extends BaseDaCentral {

	@DynamicPropertySource
	static void semToken(DynamicPropertyRegistry registro) {
		sobrescrever("assistente.central-token", " \t ");
	}

	@Override
	protected String tokenDoContexto() {
		return "";
	}

	@Test
	void ca11a_2_token_so_de_espaco_vale_como_vazio_na_configuracao() {
		assertThat(config.token()).isEmpty();
		assertThat(config.url()).isEqualTo(central.url());
		assertThat(config.configurada()).isFalse();
	}

	// port: test_sem_url_ou_token_nao_configurada[(URL, "")]
	@Test
	void ca11a_2_sem_token_as_16_dao_nao_configurada_sem_rede() {
		var c = convDoDono();
		for (String nome : NOMES) {
			assertThat(falha(nome, c, args(nome)).getMessage()).as(nome).isEqualTo(CentralSemUrlTest.NAO_CONFIGURADA);
		}
		semPedidos();
	}

	@Test
	void ca11a_2_sem_token_nenhum_cabecalho_authorization_sai_nem_vazio() {
		falha("central_resumo", convDoDono(), entrada());
		assertThat(central.pedidos()).isEmpty();
	}
}
