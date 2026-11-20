package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;

/**
 * Complementos dos portados da spec 10: janela e contexto (test_qa_historico.py), versões do resumo (test_qa_volta1.py), LIMPAR
 * que chega ao Claude (test_agente.py) e o recuo em grupo de legenda, serviço e ferramenta (tests/autoria).
 */
@Timeout(120)
class PortesComplementaresTest extends BaseDoCerebro {

	// port: test_limpar_com_argumento_vai_para_claude
	@Test
	void ca10_9_limpar_com_argumento_nao_e_comando_e_vai_para_o_claude() {
		long c = conversaCom(CLIENTE, agenteTres(SONNET));
		falar(CLIENTE, "limpar a casa amanhã");
		assertThat(claude.pedidos()).hasSize(1);
		assertThat(ultimaMensagem(claude.pedidos().getFirst()).get("content").asString()).isEqualTo(carimbo() + " limpar a casa amanhã");
		assertThat(papeis(c)).containsExactly("user", "assistant");
	}

	// port: test_contexto_com_teto_impar_corta_em_user
	@Test
	void ca10_9_janela_de_80_que_cairia_numa_resposta_comeca_no_proximo_user() {
		long c = conversaCom(CLIENTE, agenteTres(SONNET));
		for (int i = 0; i < 40; i++) {
			mensagem(c, "user", "u" + i);
			mensagem(c, "assistant", "a" + i);
		}
		mensagem(c, "user", "u40");
		falar(CLIENTE, "nova");
		var m = mensagensDe(claude.pedidos().getFirst());
		assertThat(m.get(0).get("role").asString()).isEqualTo("user");
		assertThat(m.get(0).get("content").asString()).isEqualTo("u1");
		assertThat(m.size()).isEqualTo(80);
	}

	// port: test_janela_usa_o_maior_corte
	@Test
	void ca10_9_a_janela_comeca_depois_do_maior_entre_contexto_desde_id_e_janela_desde_id() {
		long c = conversaCom(CLIENTE, agenteTres(SONNET));
		long[] ids = new long[8];
		for (int i = 0; i < 4; i++) {
			ids[2 * i] = mensagem(c, "user", "u" + i);
			ids[2 * i + 1] = mensagem(c, "assistant", "a" + i);
		}
		jdbc.sql("UPDATE conversa SET contexto_desde_id = ?, janela_desde_id = ? WHERE id = ?").params(ids[1], ids[3], c).update();
		falar(CLIENTE, "nova");
		var m = mensagensDe(claude.pedidos().getFirst());
		assertThat(m.get(0).get("content").asString()).isEqualTo("u2");
		assertThat(m.size()).isEqualTo(5);
		jdbc.sql("UPDATE conversa SET contexto_desde_id = ?, janela_desde_id = ? WHERE id = ?").params(ids[5], ids[1], c).update();
		claude.zerar();
		falar(CLIENTE, "outra");
		assertThat(mensagensDe(claude.pedidos().getFirst()).get(0).get("content").asString()).isEqualTo("u3");
	}

	// port: test_limpar_zera_janela_e_resumo
	@Test
	void ca10_9_limpar_no_whatsapp_zera_a_janela_e_o_resumo_e_o_proximo_pedido_vem_limpo() {
		long c = conversaCom(CLIENTE, agenteTres(SONNET));
		semearPares(c, 3);
		jdbc.sql("UPDATE conversa SET resumo = 'resumo que some', janela_desde_id = 2 WHERE id = ?").param(c).update();
		int antes = envios().size();
		postar(msg(CLIENTE).texto("LIMPAR"));
		esperarEnvios(antes + 1);
		assentar();
		assertThat(claude.pedidos()).isEmpty();
		falar(CLIENTE, "depois");
		var p = claude.pedidos().getFirst();
		assertThat(mensagensDe(p)).hasSize(1);
		assertThat(p.json().get("system").get(0).get("text").asString()).doesNotContain("Resumo da conversa anterior").doesNotContain("resumo que some");
	}

	// port: test_limpar_pela_api_zera_resumo
	@Test
	void ca10_9_limpar_pelo_painel_zera_o_resumo_e_o_proximo_pedido_vem_limpo() throws Exception {
		long c = conversaCom(CLIENTE, agenteTres(SONNET));
		semearPares(c, 3);
		jdbc.sql("UPDATE conversa SET resumo = 'resumo que some' WHERE id = ?").param(c).update();
		var r = mvc.perform(MockMvcRequestBuilders.post("/api/conversas/" + c + "/limpar").header("Authorization", "Bearer " + tokenDoDono())).andReturn();
		assertThat(r.getResponse().getStatus()).isLessThan(300);
		falar(CLIENTE, "depois");
		assertThat(mensagensDe(claude.pedidos().getFirst())).hasSize(1);
		assertThat(claude.pedidos().getFirst().texto()).doesNotContain("resumo que some");
	}

	// port: test_resumo_gerado_sobe_a_versao_e_o_seguinte_ainda_vale
	@Test
	void ca10_14_dois_resumos_seguidos_sobem_a_versao_e_o_segundo_ainda_vale() {
		long c = conversaCom(CLIENTE, agenteTres(SONNET));
		for (int i = 0; i < 30; i++) {
			mensagem(c, "user", "u" + i);
			mensagem(c, "assistant", "a" + i);
		}
		jdbc.sql("UPDATE conversa SET extraido_ate_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?) WHERE id = ?").params(c, c).update();
		claude.regra(p -> p.json().get("messages").get(0).get("content").asString().startsWith("Você mantém o resumo")
				? Resposta.texto("resumo " + System.nanoTime()) : null);
		falar(CLIENTE, "um");
		assertThat(num(conversaDe(c).get("resumo_versao"))).isEqualTo(1);
		for (int i = 0; i < 16; i++) {
			mensagem(c, "user", "v" + i);
			mensagem(c, "assistant", "b" + i);
		}
		jdbc.sql("UPDATE conversa SET extraido_ate_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?) WHERE id = ?").params(c, c).update();
		falar(CLIENTE, "dois");
		assertThat(num(conversaDe(c).get("resumo_versao"))).isEqualTo(2);
		assertThat(((String) conversaDe(c).get("resumo"))).startsWith("resumo ");
	}

	// port: test_resumo_descartado_com_versao_nova
	@Test
	void ca10_14_put_do_mesmo_texto_do_resumo_durante_a_chamada_sobe_a_versao_e_descarta() throws Exception {
		long c = conversaCom(CLIENTE, agenteTres(SONNET));
		for (int i = 0; i < 30; i++) {
			mensagem(c, "user", "u" + i);
			mensagem(c, "assistant", "a" + i);
		}
		jdbc.sql("UPDATE conversa SET extraido_ate_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?), resumo = 'igual', "
				+ "resumo_versao = 5, resumo_atualizado_em = ? WHERE id = ?").params(c, agoraMais(0), c).update();
		var retencao = claude.segurar(p -> p.json().get("messages").get(0).get("content").asString().startsWith("Você mantém o resumo"));
		claude.regra(p -> Resposta.texto("resumo do haiku"));
		postar(msg(CLIENTE).texto("nova"));
		esperarEnvios(1);
		assertThat(retencao.aguardarEntradas(1)).isTrue();
		mvc.perform(MockMvcRequestBuilders.put("/api/conversas/" + c + "/resumo").header("Authorization", "Bearer " + tokenDoDono())
			.contentType(MediaType.APPLICATION_JSON).content("{\"resumo\":\"igual\"}")).andReturn();
		retencao.liberar();
		assentar();
		assertThat(conversaDe(c).get("resumo")).isEqualTo("igual");
		assertThat(num(conversaDe(c).get("resumo_versao"))).isEqualTo(6);
		assertThat(log.tem("INFO", "Resumo de " + CLIENTE + " descartado")).isTrue();
	}

	// port: test_versao_de_um_jid_nao_mexe_no_outro
	@Test
	void ca10_14_a_versao_do_resumo_de_uma_conversa_nao_mexe_na_da_outra() {
		long a = conversaCom(CLIENTE, agenteTres(SONNET));
		long b = conversaCom(TERCEIRO, agenteTres(SONNET));
		for (int i = 0; i < 30; i++) {
			mensagem(a, "user", "u" + i);
			mensagem(a, "assistant", "a" + i);
		}
		jdbc.sql("UPDATE conversa SET extraido_ate_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?) WHERE id = ?").params(a, a).update();
		claude.regra(p -> p.json().get("messages").get(0).get("content").asString().startsWith("Você mantém o resumo") ? Resposta.texto("r") : null);
		falar(CLIENTE, "x");
		assertThat(num(conversaDe(a).get("resumo_versao"))).isEqualTo(1);
		assertThat(num(conversaDe(b).get("resumo_versao"))).isZero();
	}

	// port: test_legenda_multilinha_em_grupo_fica_recuada
	@Test
	void ca10_10_legenda_multilinha_em_grupo_fica_recuada_no_texto_ao_claude_e_no_historico() {
		long g = grupoCom(GRUPO, agenteTres(SONNET), true);
		evo.midia(new byte[] { 1, 2, 3 });
		falarMsg(msg(GRUPO).participant(MEMBRO).push("Maria").imagem("linha um\nlinha dois", "image/png"));
		var texto = ultimaMensagem(claude.pedidos().getFirst()).get("content").get(1).get("text").asString();
		assertThat(texto).isEqualTo(carimbo() + " (…0013) Maria: linha um\n  linha dois");
		assertThat(mensagens(g).get(0).get("conteudo")).isEqualTo(carimbo() + " (…0013) Maria: [imagem] linha um\n  linha dois");
	}

	// port: test_servico_legenda_multilinha_em_grupo
	@Test
	void ca10_15_servico_em_grupo_legenda_multilinha_vai_recuada_e_e_gravada_recuada() {
		long s = servicoDoCerebro();
		long g = conversa(idPrincipal, GRUPO, "grupo", 1, "SERVICO", s, 1, null);
		postar(msg(GRUPO).participant(MEMBRO).imagem("a\nb", "image/png"));
		esperarAte(() -> servico.pedidos().size() >= 1, 15);
		aquietar();
		assentar();
		assertThat(servico.pedidos().getFirst().json().get("texto").asString()).isEqualTo("a\n  b");
		assertThat((String) mensagens(g).get(0).get("conteudo")).endsWith("[imagem] a\n  b");
	}

	// port: test_servico_audio_multilinha_em_grupo
	@Test
	void ca10_15_servico_em_grupo_audio_multilinha_vai_recuado() {
		long s = servicoDoCerebro();
		long g = conversa(idPrincipal, GRUPO, "grupo", 1, "SERVICO", s, 1, null);
		transcritor.devolver("um\ndois");
		evo.midia("x".getBytes());
		postar(msg(GRUPO).participant(MEMBRO).audio(3));
		esperarAte(() -> servico.pedidos().size() >= 1, 15);
		aquietar();
		assentar();
		assertThat(servico.pedidos().getFirst().json().get("texto").asString()).isEqualTo("um\n  dois");
		assertThat(mensagens(g).get(0).get("conteudo").toString()).endsWith("[áudio] um\n  dois");
	}

	// port: test_servico_grupo_reply_invalido_nao_grava
	@Test
	void ca10_15_servico_em_grupo_reply_invalido_so_grava_o_user() {
		long s = servicoDoCerebro();
		long g = conversa(idPrincipal, GRUPO, "grupo", 1, "SERVICO", s, 1, null);
		servico.responder(200, "{\"reply\":123}");
		postar(msg(GRUPO).participant(MEMBRO).texto("oi"));
		esperarAte(() -> servico.pedidos().size() >= 1, 15);
		aquietar();
		assentar();
		assertThat(papeis(g)).containsExactly("user");
	}

	// port: test_servico_grupo_envio_falha_nao_grava
	@Test
	void ca10_15_servico_em_grupo_com_envio_que_falha_so_grava_o_user() {
		long s = servicoDoCerebro();
		long g = conversa(idPrincipal, GRUPO, "grupo", 1, "SERVICO", s, 1, null);
		servico.responder(200, "{\"reply\":\"oi\"}");
		evo.falhar("sendtext", "500");
		postar(msg(GRUPO).participant(MEMBRO).texto("oi"));
		esperarAte(() -> evo.chamadas("sendtext").size() >= 1, 15);
		assentar();
		assertThat(papeis(g)).containsExactly("user");
	}

	// port: test_toda_quebra_de_linha_e_recuada
	@Test
	void ca10_9_grupo_resposta_com_toda_quebra_do_splitlines_fica_recuada() {
		long g = grupoCom(GRUPO, agenteTres(SONNET), true);
		claude.roteiro(SONNET, Resposta.texto("a\rb\u000bc\fd\u001ce\u0085f\u2028g\u2029h\r\ni"));
		falarMsg(msg(GRUPO).participant(MEMBRO).texto("oi"));
		assertThat(mensagens(g).get(1).get("conteudo")).isEqualTo("  a\n  b\n  c\n  d\n  e\n  f\n  g\n  h\n  i");
	}

	// port: test_resposta_unicode_pesada_recuada
	@Test
	void ca10_9_grupo_resposta_unicode_pesada_e_recuada_sem_quebrar() {
		long g = grupoCom(GRUPO, agenteTres(SONNET), true);
		String pesada = "😀🎉 עברית مرحبا 日本語\n" + "é".repeat(5000) + "\n\u202e RTL";
		claude.roteiro(SONNET, Resposta.texto(pesada));
		falarMsg(msg(GRUPO).participant(MEMBRO).texto("oi"));
		var conteudo = (String) mensagens(g).get(1).get("conteudo");
		assertThat(conteudo).startsWith("  😀🎉").contains("\n  " + "é".repeat(5000)).endsWith("\n  \u202e RTL");
	}

	// port: test_resposta_de_tool_use_em_grupo_tambem_recuada
	@Test
	void ca10_9_grupo_resposta_final_depois_de_tool_use_tambem_e_recuada() {
		long g = grupoCom(GRUPO, agenteTres(SONNET), true);
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "listar_lembretes", entrada()), Resposta.texto("resultado\nem duas linhas"));
		falarMsg(msg(GRUPO).participant(MEMBRO).texto("lista"));
		assertThat(mensagens(g).get(1).get("conteudo")).isEqualTo("  resultado\n  em duas linhas");
	}

	// port: test_lembrete_em_grupo_nao_grava_no_historico
	@Test
	void ca10_9_lembrete_criado_em_grupo_fica_na_conversa_do_grupo_e_nao_entra_no_historico() {
		long g = grupoCom(GRUPO, agenteTres(SONNET), true);
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "criar_lembrete", entrada("quando", futuro(60), "texto", "reunião")), Resposta.texto("criado"));
		falarMsg(msg(GRUPO).participant(MEMBRO).texto("me lembra"));
		assertThat(lembretesPendentes(g)).containsExactly("reunião");
		assertThat(mensagens(g).stream().noneMatch(m -> ((String) m.get("conteudo")).contains("Lembrete 1 criado"))).isTrue();
		assertThat(papeis(g)).containsExactly("user", "assistant");
	}

	// port: test_mensagens_simultaneas_mesmo_jid
	@Test
	void ca10_20_mensagens_simultaneas_da_mesma_conversa_sao_todas_gravadas_em_pares() {
		long c = conversaCom(CLIENTE, agenteTres(SONNET));
		for (int i = 0; i < 6; i++) {
			postar(msg(CLIENTE).texto("s" + i));
		}
		esperarEnvios(6);
		assentar();
		assertThat(papeis(c)).hasSize(12);
		for (int i = 0; i < 12; i++) {
			assertThat(papeis(c).get(i)).isEqualTo(i % 2 == 0 ? "user" : "assistant");
		}
	}
}
