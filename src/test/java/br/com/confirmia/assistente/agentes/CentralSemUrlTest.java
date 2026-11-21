package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA11a.2 (D3, D10): sem URL (só espaço conta como vazia, test_variaveis_so_espaco_contam_como_vazias) toda ferramenta na
 * conversa do dono devolve, sem rede, o texto de central.py:210. Fora do dono vale a recusa antes (a ordem do _conferir).
 */
@Timeout(180)
class CentralSemUrlTest extends BaseDaCentral {

	static final String NAO_CONFIGURADA = "A integração com a Central não está configurada (faltam CENTRAL_URL e CENTRAL_TOKEN).";

	@DynamicPropertySource
	static void semUrl(DynamicPropertyRegistry registro) {
		sobrescrever("assistente.central.url", "   ");
	}

	@Test
	void ca11a_2_url_so_de_espaco_vale_como_vazia_na_configuracao() {
		assertThat(config.url()).isEmpty();
		assertThat(config.token()).isEqualTo(TOKEN);
		assertThat(config.configurada()).isFalse();
	}

	// port: test_sem_url_ou_token_nao_configurada[("", TOKEN)]
	// port: test_qa_spec46.py::test_garantia4_sem_configuracao_recusa_sem_rede, test_qa_spec48.py::test_ca48_10_sem_url_ou_token_nada_sai (spec 11c: as 37)
	@Test
	void ca11a_2_sem_url_as_37_dao_nao_configurada_sem_rede() {
		var c = convDoDono();
		for (String nome : NOMES) {
			assertThat(falha(nome, c, args(nome)).getMessage()).as(nome).isEqualTo(NAO_CONFIGURADA);
		}
		semPedidos();
	}

	@Test
	void ca11a_2_sem_url_fora_do_dono_vale_a_recusa_do_dono_e_nao_a_de_configuracao() {
		assertThat(falha("central_resumo", conv(OUTRO), entrada()).getMessage()).isEqualTo(CentralSoNoDonoTest.RECUSA);
		semPedidos();
	}

	@Test
	void ca11a_2_sem_url_o_laco_devolve_a_mensagem_como_erro_e_responde() {
		var res = rodarPelaConversa(DONO, mid("SU"), chamada("central_lancar", args("central_lancar")));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(ehErro(res.getFirst())).isTrue();
		assertThat(conteudo(res.getFirst())).isEqualTo("Erro: " + NAO_CONFIGURADA);
		semPedidos();
	}
}
