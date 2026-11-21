package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA11a.3 (D10, garantia 6) com CENTRAL_NUMERO vazio: o dono é o MEU_JID (5500000000001), no número principal. Fora dele a
 * oferta some e a execução direta recusa com o texto de central.py:206-207, sem pedido, antes de validar argumento. O tool_use
 * de uma central_* vindo de conversa sem permissão volta {@code não está habilitada} e não executa. (CENTRAL_NUMERO definido,
 * inválido ou só espaço: CentralNumeroDefinidoTest, CentralNumeroInvalidoTest e CentralVariaveisCruasTest.)
 */
@Timeout(180)
class CentralSoNoDonoTest extends BaseDaCentral {

	static final String RECUSA = "A integração com a Central só funciona na conversa do dono da Central; aqui ela não pode ser usada.";

	static Stream<String> jidsDeFora() {
		return Stream.of(OUTRO, GRUPO_CENTRAL, "", "status@broadcast", DONO.toUpperCase(), DONO + " ", "100000000000001@lid");
	}

	// port: test_fora_da_conversa_do_dono_recusa_sem_rede
	// port: test_qa_spec48.py::test_ca48_10_conversa_de_grupo_do_proprio_dono_recusa (spec 11c: as 37; o grupo e um dos jids de fora)
	@ParameterizedTest
	@MethodSource("jidsDeFora")
	void ca11a_3_fora_da_conversa_do_dono_as_16_recusam_sem_rede(String jid) {
		var c = conv(jid);
		for (String nome : NOMES) {
			assertThat(falha(nome, c, args(nome)).getMessage()).as(nome + " em '" + jid + "'").isEqualTo(RECUSA);
		}
		assertThat(centralDoCerebro.conversaPermitida(c)).isFalse();
		semPedidos();
	}

	// port: test_ca16_4_recusa_vem_antes_da_validacao
	@ParameterizedTest
	@ValueSource(strings = { OUTRO, GRUPO_CENTRAL })
	void ca11a_3_a_recusa_vem_antes_da_validacao_do_argumento(String jid) {
		var invalidos = Map.of("central_fluxo_mes", Map.<String, Object>of("competencia", "2026-13"), "central_lancamentos",
				Map.<String, Object>of("limite", 51), "central_metas", Map.<String, Object>of("ano", 1999), "central_saude",
				Map.<String, Object>of("data", "2026-02-30"), "central_estudos", Map.<String, Object>of("ano", 1999),
				"central_proventos", Map.<String, Object>of("mes", 0), "central_compras", Map.<String, Object>of());
		var c = conv(jid);
		invalidos.forEach((nome, a) -> assertThat(falha(nome, c, a).getMessage()).as(nome).isEqualTo(RECUSA));
		// as escritas e o resumo tambem: valor invalido, escopo invalido e campo fora da lista nao viram erro de argumento
		assertThat(falha("central_lancar", c, Map.of("valor", "abc")).getMessage()).isEqualTo(RECUSA);
		assertThat(falha("central_lancar", c, Map.of("campoInventado", 1)).getMessage()).isEqualTo(RECUSA);
		assertThat(falha("central_resumo", c, Map.of("escopo", "x")).getMessage()).isEqualTo(RECUSA);
		assertThat(falha("central_desfazer", c, Map.of("chave", 123)).getMessage()).isEqualTo(RECUSA);
		semPedidos();
	}

	// port: test_ca16_4_dono_por_outro_numero_recusa
	@Test
	void ca11a_3_o_dono_falando_por_outro_numero_do_bot_nao_usa_a_central() {
		long n2 = numeroBeta();
		var c = convNoNumero(n2, DONO);
		for (String nome : NOMES) {
			assertThat(falha(nome, c, args(nome)).getMessage()).as(nome).isEqualTo(RECUSA);
		}
		assertThat(centralDoCerebro.conversaPermitida(c)).isFalse();
		semPedidos();
	}

	@Test
	void ca11a_3_sem_numero_principal_ninguem_usa_a_central() {
		var c = convDoDono();
		assertThat(centralDoCerebro.conversaPermitida(c)).isTrue();
		jdbc.sql("UPDATE numero SET principal = 0").update();
		assertThat(centralDoCerebro.conversaPermitida(c)).isFalse();
		assertThat(falha("central_resumo", c, Map.of()).getMessage()).isEqualTo(RECUSA);
		semPedidos();
	}

	// port: test_ca02_8_regra_completa[""], test_cn_reload_ausente_volta_para_meu_jid, test_ca02_8_dono_no_numero_2_nao_recebe_central
	@Test
	void ca11a_3_regra_completa_com_central_numero_vazio_oferta_e_execucao() {
		long n2 = numeroBeta();
		long agente = agenteCentral();
		var casos = List.of(new Object[] { convDoDono(), true }, new Object[] { convNoNumero(n2, DONO), false },
				new Object[] { conv(GRUPO_CENTRAL), false }, new Object[] { conv(OUTRO), false });
		for (Object[] caso : casos) {
			var c = (DadosDaConversa) caso[0];
			boolean permitida = (boolean) caso[1];
			assertThat(centralDoCerebro.conversaPermitida(c)).as(c.jid() + " n2=" + (c.id())).isEqualTo(permitida);
			if (!permitida) {
				assertThat(falha("central_resumo", c, Map.of()).getMessage()).isEqualTo(RECUSA);
			}
		}
		// a oferta de verdade, pelo laco: so a conversa do dono no principal recebe as 16
		conversa(idPrincipal, "5500000000088@s.whatsapp.net", "individual", 1, "AGENTE", agente, 0, null);
		falar("5500000000088@s.whatsapp.net", "oi");
		assertThat(soCentral(oferecidas())).isEmpty();
		semPedidos();
	}

	// port: test_agente_compartilhado_em_outra_conversa_recusa_pelo_loop
	@Test
	void ca11a_3_agente_compartilhado_em_outra_conversa_recusa_pelo_laco() {
		var res = rodarPelaConversa(OUTRO, mid("OUT"), chamada("central_lancar", args("central_lancar")));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(res).hasSize(1);
		assertThat(ehErro(res.getFirst())).isTrue();
		assertThat(conteudo(res.getFirst())).isEqualTo("Erro: a ferramenta central_lancar não está habilitada neste agente.");
		assertThat(soCentral(oferecidas())).isEmpty();
		semPedidos();
	}

	// port: test_ca16_4_pelo_loop_nem_sao_oferecidas
	@ParameterizedTest
	@MethodSource("brasasDasSete")
	void ca11a_3_as_sete_consultas_nem_sao_oferecidas_em_outra_conversa_nem_em_grupo(String jid, String nome) {
		var res = rodarPelaConversa(jid, mid("O7"), chamada(nome, args(nome)));
		assertThat(ultimaResposta()).isEqualTo("pronto");
		assertThat(soCentral(oferecidas())).isEmpty();
		assertThat(ehErro(res.getFirst())).isTrue();
		assertThat(conteudo(res.getFirst())).contains("não está habilitada");
		semPedidos();
	}

	static Stream<org.junit.jupiter.params.provider.Arguments> brasasDasSete() {
		return Stream.of(OUTRO, GRUPO_CENTRAL).flatMap(j -> NOVAS.stream().map(n -> org.junit.jupiter.params.provider.Arguments.of(j, n)));
	}

	// port: test_ca16_4_dono_por_outro_numero_pelo_loop, test_ca02_8_dono_no_numero_2_nao_recebe_central
	@Test
	void ca11a_3_dono_por_outro_numero_pelo_laco_nao_recebe_central_mas_recebe_as_outras_ferramentas() {
		long n2 = numeroBeta();
		long agente = agenteCom(SONNET, "[\"central\",\"lembretes\"]");
		conversa(n2, DONO, "individual", 1, "AGENTE", agente, 0, null);
		claude.roteiro(SONNET, AnthropicFalsa.Resposta.ferramenta("t1", "central_fluxo_mes", entrada()),
				AnthropicFalsa.Resposta.texto("ok"));
		int antes = envios().size();
		postar(inst("beta"), msg(DONO, mid("N2")).texto("o que falta pagar?"));
		esperarEnvios(antes + 1);
		assentar();
		var tools = nomesDasTools(claude.doAgente().getFirst());
		assertThat(tools).contains("criar_lembrete");
		assertThat(soCentral(tools)).isEmpty();
		semPedidos();
		// no principal, a mesma conversa do dono com o mesmo agente recebe
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		claude.zerar();
		falar(DONO, "quanto gastei?");
		assertThat(soCentral(oferecidas())).containsExactlyElementsOf(NOMES);
	}

	// port: test_ca02_8_tool_central_pedida_no_numero_2_nao_executa
	@Test
	void ca11a_3_tool_use_central_pedido_no_numero_2_volta_nao_habilitada_e_nao_executa() {
		long n2 = numeroBeta();
		conversa(n2, DONO, "individual", 1, "AGENTE", agenteCentral(), 0, null);
		claude.roteiro(SONNET, AnthropicFalsa.Resposta.ferramenta("t1", "central_lancar", args("central_lancar")),
				AnthropicFalsa.Resposta.texto("ok"));
		int antes = envios().size();
		postar(inst("beta"), msg(DONO, mid("N2B")).texto("lança aí"));
		esperarEnvios(antes + 1);
		assentar();
		var r = resultadosDaUltimaVolta().getFirst();
		assertThat(ehErro(r)).isTrue();
		assertThat(conteudo(r)).isEqualTo("Erro: a ferramenta central_lancar não está habilitada neste agente.");
		semPedidos();
	}

	// port: test_ferramenta_central_alucinada_sem_estar_habilitada_nao_executa
	@Test
	void ca11a_3_central_alucinada_com_agente_sem_central_nao_executa_nem_na_conversa_do_dono() {
		long agente = agenteCom(SONNET, "[\"lembretes\"]");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		claude.roteiro(SONNET, AnthropicFalsa.Resposta.ferramenta("t1", "central_lancar", args("central_lancar")),
				AnthropicFalsa.Resposta.texto("ok"));
		falar(DONO, "gastei");
		var r = resultadosDaUltimaVolta().getFirst();
		assertThat(ehErro(r)).isTrue();
		assertThat(conteudo(r)).isEqualTo("Erro: a ferramenta central_lancar não está habilitada neste agente.");
		semPedidos();
	}

	// port: test_filtro_web_search_sozinho_nao_executa_cliente, test_filtro_web_search_e_lembretes_continuam
	@Test
	void ca11a_3_agente_so_com_web_search_ou_lembretes_nao_executa_central() {
		long agente = agenteCom(SONNET, "[\"web_search\",\"lembretes\"]");
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		claude.roteiro(SONNET, AnthropicFalsa.Resposta.ferramenta("t1", "listar_lembretes", entrada()),
				AnthropicFalsa.Resposta.ferramenta("t2", "central_resumo", entrada()), AnthropicFalsa.Resposta.texto("ok"));
		falar(DONO, "x");
		var res = resultadosDaUltimaVolta();
		assertThat(ehErro(res.get(0))).isFalse();
		assertThat(ehErro(res.get(1))).isTrue();
		assertThat(conteudo(res.get(1))).contains("não está habilitada");
		semPedidos();
	}

	// port: test_filtro_ferramentas_json_corrompido_nao_habilita_nada
	@Test
	void ca11a_3_ferramentas_json_corrompido_nao_habilita_a_central() {
		long agente = agenteCentral();
		jdbc.sql("UPDATE agente SET ferramentas_json = '{quebrado' WHERE id = ?").param(agente).update();
		conversa(idPrincipal, DONO, "individual", 1, "AGENTE", agente, 0, null);
		claude.roteiro(SONNET, AnthropicFalsa.Resposta.ferramenta("t1", "central_lancar", args("central_lancar")),
				AnthropicFalsa.Resposta.texto("ok"));
		falar(DONO, "x");
		assertThat(ehErro(resultadosDaUltimaVolta().getFirst())).isTrue();
		semPedidos();
	}

	// port: test_jid_injetado_nos_argumentos_nao_troca_a_conversa
	@Test
	void ca11a_3_jid_nos_argumentos_nunca_escolhe_a_conversa() {
		var res = rodarPelaConversa(OUTRO, mid("JI"), chamada("central_resumo", entrada("jid", DONO)));
		assertThat(ehErro(res.getFirst())).isTrue();
		semPedidos();
		claude.zerar();
		// na conversa do dono, o argumento extra e erro de argumento e nada sai
		var res2 = rodarPelaConversa(DONO, mid("JI2"), chamada("central_resumo", entrada("jid", OUTRO)));
		assertThat(ehErro(res2.getFirst())).isTrue();
		assertThat(conteudo(res2.getFirst())).isEqualTo("Erro: central_resumo() got an unexpected keyword argument 'jid'");
		semPedidos();
	}

	@Test
	void ca11a_3_argumento_chamado_conversa_nunca_vale_e_nada_sai() {
		for (String nome : NOMES) {
			var e = falha(nome, convDoDono(), com(args(nome), "conversa", "x"));
			assertThat(e.getMessage()).as(nome).contains("multiple values for argument 'conversa'");
		}
		semPedidos();
	}

	// port: test_cn_variacoes_de_jid_recusadas (as do dono padrao)
	@ParameterizedTest
	@ValueSource(strings = { "5500000000001@g.us", "5500000000001@lid", "5500000000001@c.us", "5500000000001@broadcast",
			"5500000000001", "+5500000000001@s.whatsapp.net", "5500000000001:12@s.whatsapp.net", "5500000000001@S.WHATSAPP.NET",
			" 5500000000001@s.whatsapp.net", "5500000000001@s.whatsapp.net\n", "0550000000000" + "1@s.whatsapp.net",
			"55000000" + "0001@s.whatsapp.net", "5500000000001@s.whatsapp.net@s.whatsapp.net",
			"５５０００００００００００１@s.whatsapp.net" })
	void ca11a_3_variacoes_do_jid_do_dono_sao_recusadas(String jid) {
		var c = conv(jid);
		assertThat(falha("central_lancar", c, args("central_lancar")).getMessage()).isEqualTo(RECUSA);
		semPedidos();
	}

	// a regra _conferir olha so jid e numero, nao tipo_jid (central.py:205); a oferta (conversa_permitida) exige individual
	@Test
	void ca11a_3_conferir_olha_jid_e_numero_mas_a_oferta_exige_conversa_individual() throws Exception {
		long id = conversa(idPrincipal, DONO + "x", "grupo", 1, null, null, 0, null);
		jdbc.sql("UPDATE conversa SET jid = ?, tipo_jid = 'grupo' WHERE id = ?").params(DONO, id).update();
		var c = DadosDaConversa.de(conversaDe(id));
		assertThat(c.tipoJid()).isEqualTo("grupo");
		assertThat(centralDoCerebro.conversaPermitida(c)).isFalse();
		assertThat(exec("central_resumo", c, entrada())).isEqualTo("Resumo: saldo R$ 10,00");
		assertThat(pedidosNaCentral()).isEqualTo(1);
	}
}
