package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA11a.3: CENTRAL_NUMERO inválido ("55 11 9750 7023 9x") bloqueia a Central para TODAS as conversas, inclusive o MEU_JID e
 * mesmo sem URL nem token (o contexto também tem os dois em branco: a recusa vem antes de olhar a configuração, central.py:202-204).
 */
@Timeout(180)
class CentralNumeroInvalidoTest extends BaseDaCentral {

	static final String BLOQUEADA = "CENTRAL_NUMERO inválido: a integração com a Central está bloqueada até ser corrigido.";

	@DynamicPropertySource
	static void numeroInvalido(DynamicPropertyRegistry registro) {
		sobrescrever("assistente.central.numero", "55 11 9750 7023 9x");
		sobrescrever("assistente.central.url", "");
		sobrescrever("assistente.central-token", "");
	}

	// port: test_cn_invalido_recusa_tudo_inclusive_meu_jid, test_cn_invalido_recusa_mesmo_sem_url_e_token, test_ca16_4_central_numero_invalido_bloqueia
	// port: test_qa_spec46.py::test_garantia4_numero_do_dono_invalido_bloqueia, test_qa_spec48.py::test_ca48_10_central_numero_invalido_bloqueia_as_oito (spec 11c: as 37)
	@Test
	void ca11a_3_numero_invalido_recusa_as_37_em_toda_conversa_mesmo_sem_url_e_token() {
		for (String jid : List.of(DONO, "5500000000011@s.whatsapp.net", OUTRO, GRUPO_CENTRAL, "", "550000000001" + "19@s.whatsapp.net")) {
			var c = conv(jid);
			assertThat(centralDoCerebro.conversaPermitida(c)).as(jid).isFalse();
			for (String nome : NOMES) {
				assertThat(falha(nome, c, args(nome)).getMessage()).as(nome + " em '" + jid + "'").isEqualTo(BLOQUEADA);
			}
		}
		semPedidos();
	}

	// port: test_cn_invalido_pelo_loop_vira_is_error_sem_rede, test_cn_reload_executores_do_agentes_usam_o_novo_valor
	@Test
	void ca11a_3_numero_invalido_pelo_laco_nem_o_dono_recebe_as_central() {
		for (String jid : List.of(DONO, "5500000000011@s.whatsapp.net")) {
			claude.zerar();
			var res = rodarPelaConversa(jid, mid("CNI"), chamada("central_lancar", args("central_lancar")));
			assertThat(ultimaResposta()).isEqualTo("pronto");
			assertThat(soCentral(oferecidas())).isEmpty();
			assertThat(ehErro(res.getFirst())).isTrue();
			assertThat(conteudo(res.getFirst())).contains("não está habilitada");
		}
		semPedidos();
	}

	@Test
	void ca11a_3_a_configuracao_guarda_o_valor_cru_com_strip_e_nao_configurada() {
		assertThat(config.numero()).isEqualTo("55 11 9750 7023 9x");
		assertThat(config.url()).isEmpty();
		assertThat(config.token()).isEmpty();
		assertThat(config.configurada()).isFalse();
	}
}
