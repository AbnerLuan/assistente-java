package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * CA11a.3 com CENTRAL_NUMERO definido (+55 00 00000-0011, que deriva 5500000000011@s.whatsapp.net): só esse jid, no principal,
 * usa a Central; o MEU_JID (dono padrão) deixa de poder. Oferta e execução seguem a tabela de test_ca02_8_regra_completa.
 */
@Timeout(180)
class CentralNumeroDefinidoTest extends BaseDaCentral {

	static final String NUM_CENTRAL = "+55 00 00000-0011";
	static final String JID_CENTRAL = "5500000000011@s.whatsapp.net";

	@DynamicPropertySource
	static void numeroDefinido(DynamicPropertyRegistry registro) {
		sobrescrever("assistente.central.numero", NUM_CENTRAL);
	}

	// port: test_cn_numero_formatado_libera_so_esse_jid, test_cn_reload_le_o_env_e_normaliza_so_na_chamada
	@ParameterizedTest
	@MethodSource("nomes")
	void ca11a_3_numero_formatado_libera_so_esse_jid(String nome) throws Exception {
		var c = conv(JID_CENTRAL);
		assertThat(centralDoCerebro.conversaPermitida(c)).isTrue();
		assertThat(exec(nome, c, args(nome))).isNotBlank();
		assertThat(pedidosNaCentral()).isGreaterThanOrEqualTo(1);
	}

	static java.util.List<String> nomes() {
		return NOMES;
	}

	// port: test_cn_definida_recusa_meu_jid
	// port: test_qa_spec48.py::test_ca48_10_central_numero_de_outra_pessoa_tira_o_dono_do_banco (spec 11c: as 37)
	@Test
	void ca11a_3_central_numero_definido_recusa_o_meu_jid_nas_37() {
		var c = convDoDono();
		assertThat(centralDoCerebro.conversaPermitida(c)).isFalse();
		for (String nome : NOMES) {
			assertThat(falha(nome, c, args(nome)).getMessage()).as(nome).isEqualTo(CentralSoNoDonoTest.RECUSA);
		}
		semPedidos();
	}

	// port: test_cn_variacoes_de_jid_recusadas
	@ParameterizedTest
	@ValueSource(strings = {"5500000000011@g.us", "5500000000011-1600000000@g.us", "120363000000000077@g.us",
			"5500000000011@lid", "123456789012345@lid", "5500000000011@c.us", "5500000000011@broadcast", "status@broadcast",
			"5500000000011", "+5500000000011@s.whatsapp.net", "5500000000011:12@s.whatsapp.net", "5500000000011@S.WHATSAPP.NET",
			"5500000000011@s.whatsapp.net ", " 5500000000011@s.whatsapp.net", "5500000000011@s.whatsapp.net\n",
			"0550000000001" + "1@s.whatsapp.net", "5500000" + "00011@s.whatsapp.net", "55 00 00000-0011@s.whatsapp.net",
			"5500000000011@s.whatsapp.net@s.whatsapp.net",
			"５５１１９７５０７０２３９@s.whatsapp.net", ""})
	void ca11a_3_variacoes_de_jid_do_numero_definido_sao_recusadas(String jid) {
		var c = conv(jid);
		assertThat(centralDoCerebro.conversaPermitida(c)).isFalse();
		assertThat(falha("central_lancar", c, args("central_lancar")).getMessage()).isEqualTo(CentralSoNoDonoTest.RECUSA);
		semPedidos();
	}

	// port: test_ca02_8_regra_completa[5511977776666] (aqui com o numero definido do contexto)
	@Test
	void ca11a_3_regra_completa_com_numero_definido() {
		long n2 = numeroBeta();
		assertThat(centralDoCerebro.conversaPermitida(conv(JID_CENTRAL))).isTrue();
		assertThat(centralDoCerebro.conversaPermitida(convNoNumero(n2, JID_CENTRAL))).isFalse();
		assertThat(centralDoCerebro.conversaPermitida(conv(GRUPO_CENTRAL))).isFalse();
		assertThat(centralDoCerebro.conversaPermitida(conv(OUTRO))).isFalse();
		assertThat(centralDoCerebro.conversaPermitida(conv(DONO))).isFalse();
		jdbc.sql("UPDATE numero SET principal = FALSE").update();
		assertThat(centralDoCerebro.conversaPermitida(conv(JID_CENTRAL))).isFalse();
	}

	// port: test_cn_pelo_loop_libera_dono_e_recusa_meu_jid
	@Test
	void ca11a_3_pelo_laco_libera_o_dono_da_central_e_recusa_o_meu_jid() {
		var res = rodarPelaConversa(JID_CENTRAL, mid("CN1"), chamada("central_lancar", args("central_lancar")));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(ehErro(res.getFirst())).isFalse();
		assertThat(soCentral(oferecidas())).containsExactlyElementsOf(NOMES);
		assertThat(pedidosNaCentral()).isEqualTo(1);
		claude.zerar();
		var res2 = rodarPelaConversa(DONO, mid("CN2"), chamada("central_lancar", args("central_lancar")));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(soCentral(oferecidas())).isEmpty();
		assertThat(conteudo(res2.getFirst())).contains("não está habilitada");
		assertThat(pedidosNaCentral()).isEqualTo(1);
	}

	// port: test_cn_webhook_lid_com_alt_do_dono_chega_a_central
	@Test
	void ca11a_3_webhook_de_lid_com_remoteJidAlt_do_dono_chega_a_central() {
		conversa(idPrincipal, JID_CENTRAL, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		claude.roteiro(SONNET, AnthropicFalsa.Resposta.ferramenta("t1", "central_lancar", args("central_lancar")),
				AnthropicFalsa.Resposta.texto("lançado"));
		falarMsg(msg("99887766554433@lid", mid("LIDCN1")).remoteJidAlt(JID_CENTRAL).texto("gastei 45,90"));
		assertThat(pedidosNaCentral()).isEqualTo(1);
		assertThat(envios().getLast().number()).contains("5500000000011");
		assertThat(ultimaResposta()).isEqualTo("lançado");
	}

	// port: test_cn_webhook_lid_sem_alt_nao_chega_a_central
	@Test
	void ca11a_3_webhook_de_lid_sem_alt_nao_chega_a_central() {
		long agente = agenteCentral();
		conversa(idPrincipal, JID_CENTRAL, "individual", 1, "AGENTE", agente, 0, null);
		claude.roteiro(SONNET, AnthropicFalsa.Resposta.ferramenta("t1", "central_lancar", args("central_lancar")),
				AnthropicFalsa.Resposta.texto("x"));
		postar(msg("5500000000011@lid", mid("LIDCN2")).texto("gastei 45,90"));
		aquietar();
		semPedidos();
	}

	// port: test_cn_webhook_meu_jid_nao_lanca_com_cn_definida
	@Test
	void ca11a_3_webhook_do_meu_jid_nao_lanca_com_central_numero_definido() {
		long agente = agenteCentral();
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		claude.roteiro(SONNET, AnthropicFalsa.Resposta.ferramenta("t1", "central_lancar", args("central_lancar")),
				AnthropicFalsa.Resposta.texto("não deu"));
		falarMsg(msg(DONO, mid("MEUCN1")).texto("gastei 45,90"));
		semPedidos();
		assertThat(ultimaResposta()).isEqualTo("não deu");
	}
}
