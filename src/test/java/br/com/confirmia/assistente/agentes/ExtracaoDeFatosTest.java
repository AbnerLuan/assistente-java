package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;

/**
 * CA10.13 (D8, agentes.py:539-640): a extração de fatos pelo claude-haiku-4-5, a cada 10 mensagens, fora do lock, com o
 * PROMPT_EXTRACAO literal, descartada quando a conversa mudou e isolada por conversa. Casos de test_agente.py, test_qa_volta1.py
 * e test_concorrencia_lembretes.py.
 */
@Timeout(120)
class ExtracaoDeFatosTest extends BaseDoCerebro {

	private static final String PROMPT = """
			Você extrai fatos para a memória de longo prazo de um assistente no WhatsApp.

			Abaixo estão o perfil, os fatos já guardados e um trecho recente da conversa.
			Liste APENAS fatos novos e duráveis %s (quem são, trabalho, projetos,
			pessoas próximas, preferências, rotinas) que apareçam no trecho e ainda não estejam
			no perfil nem nos fatos guardados.%s

			Ignore o que é passageiro (o que estão fazendo agora, perguntas pontuais, o clima)
			e o que só o assistente disse sem confirmação.

			Hoje é %s. Converta datas relativas em absolutas ("semana que vem" vira a data),
			porque o fato será lido meses depois.

			Responda com um fato por linha, frases curtas em português, sem marcadores nem numeração.
			Se não houver nada novo, responda exatamente: NADA

			<perfil>
			%s
			</perfil>

			<fatos_guardados>
			%s
			</fatos_guardados>

			<conversa>
			%s
			</conversa>""";

	private long conversa;

	@BeforeEach
	void semear() {
		conversa = conversaCom(CLIENTE, agenteTres(SONNET));
	}

	private void trocas(String jid, String prefixo, int n) {
		for (int i = 0; i < n; i++) {
			falar(jid, prefixo + i);
		}
	}

	private List<String> fatosAuto(long c) {
		return jdbc.sql("SELECT texto FROM fato WHERE conversa_id = ? ORDER BY id").param(c).query(String.class).list();
	}

	/** Prepara 4 trocas já gravadas e não extraídas: a próxima mensagem fecha o bloco de 10. */
	private void quatroTrocasSemExtrair() {
		for (int i = 0; i < 4; i++) {
			mensagem(conversa, "user", carimbo() + " m" + i);
			mensagem(conversa, "assistant", "resposta do agente");
		}
	}

	// port: test_extracao_a_cada_10_mensagens
	@Test
	void ca10_13_na_5a_troca_a_falsa_recebe_o_haiku_com_o_prompt_exato_e_os_fatos_sao_gravados() {
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("- Mora em Recife\nNADA\n\n• Tem um gato"));
		trocas(CLIENTE, "m", 4);
		assertThat(claude.doHaiku()).isEmpty();
		falar(CLIENTE, "m4");
		var h = claude.doHaiku();
		assertThat(h).hasSize(1);
		var j = h.getFirst().json();
		assertThat(j.get("model").asString()).isEqualTo("claude-haiku-4-5");
		assertThat(j.get("max_tokens").asInt()).isEqualTo(500);
		assertThat(j.propertyNames()).containsExactlyInAnyOrder("model", "max_tokens", "messages");
		assertThat(j.get("messages")).hasSize(1);
		assertThat(j.get("messages").get(0).get("role").asString()).isEqualTo("user");
		var linhas = new ArrayList<String>();
		for (int i = 0; i < 5; i++) {
			linhas.add("Usuário: " + carimbo() + " m" + i);
			linhas.add("Assistente: resposta do agente");
		}
		String esperado = PROMPT.formatted("sobre o usuário", "", "12/10/2026", "(vazio)", "(nenhum)", String.join("\n", linhas));
		assertThat(j.get("messages").get(0).get("content").asString()).isEqualTo(esperado);
		assertThat(fatosAuto(conversa)).containsExactly("Mora em Recife", "Tem um gato");
		assertThat(jdbc.sql("SELECT origem FROM fato WHERE conversa_id = ?").param(conversa).query(String.class).list())
			.containsOnly("auto");
		assertThat(log.tem("INFO", "Memória de " + CLIENTE + ": 2 fato(s) novo(s) extraído(s)")).isTrue();
		// o 10º par dispara a 2ª
		trocas(CLIENTE, "n", 5);
		assertThat(claude.doHaiku()).hasSize(2);
	}

	@Test
	void ca10_13_o_marcador_extraido_ate_id_avanca_na_mesma_decisao() {
		trocas(CLIENTE, "m", 5);
		long ultimo = jdbc.sql("SELECT max(id) FROM mensagem WHERE conversa_id = ?").param(conversa).query(Long.class).single();
		assertThat(num(conversaDe(conversa).get("extraido_ate_id"))).isEqualTo(ultimo);
	}

	@Test
	void ca10_13_o_bloco_e_so_o_das_ultimas_20_mensagens() {
		for (int i = 0; i < 12; i++) {
			mensagem(conversa, "user", "antigo" + i);
			mensagem(conversa, "assistant", "resposta antiga" + i);
		}
		falar(CLIENTE, "novo");
		var prompt = claude.doHaiku().getFirst().json().get("messages").get(0).get("content").asString();
		assertThat(prompt).doesNotContain("antigo0").doesNotContain("antigo1" + "\n").contains("novo");
		String trecho = prompt.substring(prompt.indexOf("<conversa>\n") + 11, prompt.indexOf("\n</conversa>"));
		assertThat(trecho.lines().count()).isEqualTo(20);
	}

	@Test
	void ca10_13_perfil_e_fatos_existentes_entram_no_prompt() {
		jdbc.sql("INSERT INTO perfil (conversa_id, jid, conteudo_md, atualizado_em) VALUES (?, ?, ?, '2026-10-01T00:00:00')")
			.params(conversa, CLIENTE, "<!-- x -->\nEngenheiro").update();
		semearFato(conversa, "Gosta de café");
		semearFato(conversa, "Mora em Recife");
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		var prompt = claude.doHaiku().getFirst().json().get("messages").get(0).get("content").asString();
		assertThat(prompt).contains("<perfil>\nEngenheiro\n</perfil>").contains("<fatos_guardados>\nGosta de café\nMora em Recife\n</fatos_guardados>");
	}

	@Test
	void ca10_13_perfil_so_com_titulos_vira_vazio_e_sem_fatos_vira_nenhum() {
		jdbc.sql("INSERT INTO perfil (conversa_id, jid, conteudo_md, atualizado_em) VALUES (?, ?, ?, '2026-10-01T00:00:00')")
			.params(conversa, CLIENTE, "# Perfil\n<!-- x -->\n## Trabalho").update();
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		var prompt = claude.doHaiku().getFirst().json().get("messages").get(0).get("content").asString();
		assertThat(prompt).contains("<perfil>\n(vazio)\n</perfil>").contains("<fatos_guardados>\n(nenhum)\n</fatos_guardados>");
	}

	@Test
	void ca10_13_em_grupo_o_prompt_pede_de_quem_e_o_trecho_nao_leva_o_falante() {
		long g = grupoCom(GRUPO, agenteTres(SONNET), true);
		jdbc.sql("UPDATE conversa SET apelido = 'Família' WHERE id = ?").param(g).update();
		for (int i = 0; i < 4; i++) {
			mensagem(g, "user", carimbo() + " (…0013) Maria: m" + i);
			mensagem(g, "assistant", "  resposta do agente");
		}
		falarMsg(msg(GRUPO).participant(MEMBRO).push("Maria").texto("m4"));
		var prompt = claude.doHaiku().getFirst().json().get("messages").get(0).get("content").asString();
		assertThat(prompt).contains("duráveis sobre o grupo Família e seus participantes (quem são,")
			.contains("guardados.\nEm cada fato, diga de quem ele é.\n");
		assertThat(prompt).contains(carimbo() + " (…0013) Maria: m0\nAssistente: resposta do agente\n");
		assertThat(prompt).doesNotContain("Usuário: ");
	}

	@Test
	void ca10_13_individual_com_apelido_usa_o_apelido_como_falante() {
		jdbc.sql("UPDATE conversa SET apelido = 'Abner' WHERE id = ?").param(conversa).update();
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		var prompt = claude.doHaiku().getFirst().json().get("messages").get(0).get("content").asString();
		assertThat(prompt).contains("duráveis sobre Abner (quem são,").contains("Abner: " + carimbo() + " m0");
	}

	// port: test_extracao_nao_duplica_fatos
	@Test
	void ca10_13_linhas_repetidas_ou_ja_conhecidas_sem_diferenciar_caixa_nao_duplicam() {
		semearFato(conversa, "Mora em Recife");
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("mora em recife\nMora em Recife\nnovo fato\nnovo fato"));
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		assertThat(fatosAuto(conversa)).containsExactly("Mora em Recife", "novo fato");
	}

	@Test
	void ca10_13_nada_em_qualquer_caixa_e_ignorado_mas_nada_com_ponto_e_fato() {
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("nada\nNada\nNADA\n  NADA  \n- NADA\nNADA.\nＮＡＤＡ"));
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		assertThat(fatosAuto(conversa)).containsExactly("NADA.", "ＮＡＤＡ");
	}

	@Test
	void ca10_13_marcadores_so_saem_do_comeco_da_linha() {
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("-- x\n* y\n•z\n- - w\n  - com recuo\nmeio - fim -\n*\n-"));
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		assertThat(fatosAuto(conversa)).containsExactly("x", "y", "z", "- w", "com recuo", "meio - fim -");
	}

	@Test
	void ca10_13_comparacao_pelo_lower_do_python_straße_e_strasse_sao_diferentes() {
		semearFato(conversa, "Straße");
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("STRASSE\nSTRAßE\nçaçá\nÇAÇÁ"));
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		// "STRAßE".lower() == "straße" (já conhecido) e "ÇAÇÁ".lower() == "çaçá" (acabou de entrar): só os dois primeiros e o çaçá ficam
		assertThat(fatosAuto(conversa)).containsExactly("Straße", "STRASSE", "çaçá");
	}

	@Test
	void ca10_13_so_o_primeiro_bloco_text_da_resposta_do_haiku_conta() {
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.blocos("end_turn", Resposta.bloco("thinking", "thinking", "hum"),
				Resposta.bloco("text", "text", "fato A"), Resposta.bloco("text", "text", "fato B")));
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		assertThat(fatosAuto(conversa)).containsExactly("fato A");
	}

	@Test
	void ca10_13_resposta_do_haiku_sem_texto_nao_grava_nada_nem_da_erro_e_o_uso_fica() {
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.blocos("end_turn"));
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		assertThat(fatosAuto(conversa)).isEmpty();
		assertThat(log.tem("ERROR", "Falha ao extrair")).isFalse();
		assertThat(usos(conversa, "extracao")).hasSize(1);
	}

	@Test
	void ca10_13_mais_de_100_fatos_loga_o_aviso_do_limite_sugerido() {
		for (int i = 0; i < 100; i++) {
			semearFato(conversa, "fato antigo " + i);
		}
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("fato novo 101"));
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		assertThat(log.tem("WARNING", CLIENTE + " tem 101 fatos (limite sugerido: 100)")).isTrue();
	}

	// port: test_extracao_falha_nao_derruba
	@Test
	void ca10_13_falha_na_extracao_nao_derruba_nada_e_so_loga_o_error() {
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.erro(400, "invalid_request_error"));
		trocas(CLIENTE, "m", 5);
		assertThat(papeis(conversa)).hasSize(10);
		assertThat(log.tem("ERROR", "Falha ao extrair fatos da conversa")).isTrue();
		assertThat(fatosAuto(conversa)).isEmpty();
		assertThat(usos(conversa, "extracao")).isEmpty();
		assertThat(locks.quantos()).isZero();
		// e a conversa segue sendo atendida
		falar(CLIENTE, "depois");
		assertThat(textosEnviados().getLast()).isEqualTo("resposta do agente");
	}

	@Test
	void ca10_13_haiku_fora_do_ar_com_5xx_repete_e_so_depois_loga_a_falha() {
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.erro(500, "api_error"), Resposta.erro(500, "api_error"), Resposta.erro(500, "api_error"));
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		assertThat(claude.doHaiku()).hasSize(3);
		assertThat(log.tem("ERROR", "Falha ao extrair fatos da conversa")).isTrue();
	}

	// port: test_extracao_isolada_por_jid
	@Test
	void ca10_13_a_extracao_de_uma_conversa_nao_grava_na_outra_e_o_prompt_so_tem_a_dela() {
		long outra = conversaCom(TERCEIRO, agenteTres(SONNET));
		falar(CLIENTE, "mensagem-da-a-so");
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("fato do outro"));
		trocas(TERCEIRO, "m", 5);
		assertThat(fatosAuto(outra)).containsExactly("fato do outro");
		assertThat(fatosAuto(conversa)).isEmpty();
		var prompt = claude.doHaiku().getFirst().json().get("messages").get(0).get("content").asString();
		assertThat(prompt).contains("m4").doesNotContain("mensagem-da-a-so");
	}

	// port: test_comandos_nao_contam_para_extracao
	@Test
	void ca10_13_comandos_nao_contam_para_a_extracao() {
		for (int i = 0; i < 12; i++) {
			falarComando("MEMORIA");
		}
		assertThat(claude.pedidos()).isEmpty();
	}

	private void falarComando(String texto) {
		int antes = envios().size();
		postar(msg(CLIENTE).texto(texto));
		esperarEnvios(antes + 1);
		assentar();
	}

	// port: test_extracao_grava_uso_do_tipo_extracao
	@Test
	void ca10_13_grava_um_uso_extracao_com_o_agente_e_o_haiku() {
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("fato").comUso(111, 0, 0, 22, 0));
		quatroTrocasSemExtrair();
		falar(CLIENTE, "m4");
		var u = usos(conversa, "extracao");
		assertThat(u).hasSize(1);
		assertThat(u.getFirst().get("modelo")).isEqualTo("claude-haiku-4-5");
		assertThat(num(u.getFirst().get("agente_id"))).isEqualTo(num(conversaDe(conversa).get("destino_id")));
		assertThat(num(u.getFirst().get("tokens_entrada"))).isEqualTo(111);
		assertThat(u.getFirst().get("jid")).isEqualTo(CLIENTE);
	}

	// --- conversa mudou durante a extração (test_qa_volta1.py) ---

	private AnthropicFalsa.Retencao dispararExtracaoRetida() {
		var retencao = claude.segurarHaiku();
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("- gosta de café\n- mora em Recife"));
		quatroTrocasSemExtrair();
		postar(msg(CLIENTE).texto("m4"));
		esperarEnvios(1);
		assertThat(retencao.aguardarEntradas(1)).as("o haiku foi chamado e está retido").isTrue();
		return retencao;
	}

	// port: test_fatos_descartados_se_a_conversa_foi_apagada
	@Test
	void ca10_13_conversa_apagada_durante_a_extracao_descarta_os_fatos() {
		var retencao = dispararExtracaoRetida();
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(conversa).update();
		retencao.liberar();
		assentar();
		assertThat(contar("fato", "")).isZero();
		assertThat(log.tem("INFO", "Fatos de " + CLIENTE + " descartados: a conversa foi apagada enquanto eram extraídos")).isTrue();
	}

	// port: test_fatos_descartados_se_a_conversa_foi_recriada
	@RepeatedTest(2)
	void ca10_13_conversa_recriada_com_o_mesmo_jid_e_a_mesma_hora_descarta_os_fatos() {
		var retencao = dispararExtracaoRetida();
		var antiga = conversaDe(conversa);
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(conversa).update();
		long nova = conversa(idPrincipal, CLIENTE, "individual", 1, "AGENTE", num(antiga.get("destino_id")), 0, null);
		jdbc.sql("UPDATE conversa SET criada_em = ? WHERE id = ?").params(antiga.get("criada_em"), nova).update();
		assertThat(nova).isNotEqualTo(conversa);
		retencao.liberar();
		assentar();
		assertThat(contar("fato", "")).isZero();
		assertThat(log.tem("INFO", "Fatos de " + CLIENTE + " descartados")).isTrue();
	}

	@Test
	void ca10_13_ultima_mensagem_do_bloco_trocada_durante_a_extracao_descarta_os_fatos() {
		var retencao = dispararExtracaoRetida();
		jdbc.sql("UPDATE mensagem SET conteudo = 'editada' WHERE id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?)")
			.param(conversa).update();
		retencao.liberar();
		assentar();
		assertThat(contar("fato", "")).isZero();
		assertThat(log.tem("INFO", "Fatos de " + CLIENTE + " descartados")).isTrue();
	}

	// port: test_fatos_gravados_mesmo_com_limpar_no_meio
	// port: test_fatos_gravados_quando_nada_mudou
	@Test
	void ca10_13_limpar_no_meio_da_extracao_nao_descarta_os_fatos() {
		var retencao = dispararExtracaoRetida();
		jdbc.sql("UPDATE conversa SET contexto_desde_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?), janela_desde_id = 0, "
				+ "resumo = NULL, resumo_versao = resumo_versao + 1 WHERE id = ?").params(conversa, conversa).update();
		retencao.liberar();
		assentar();
		assertThat(fatosAuto(conversa)).containsExactly("gosta de café", "mora em Recife");
	}

	@Test
	void ca10_13_anotar_durante_a_extracao_vale_o_fato_manual_nao_e_duplicado_pelo_automatico() {
		var retencao = dispararExtracaoRetida();
		semearFato(conversa, "GOSTA DE CAFÉ");
		retencao.liberar();
		assentar();
		assertThat(fatosAuto(conversa)).containsExactly("GOSTA DE CAFÉ", "mora em Recife");
	}

	// port: test_fatos_de_um_jid_nao_vao_para_outro_recriado
	// port: test_extracao_pelo_webhook_com_conversa_recriada_via_api
	@Test
	void ca10_13_a_extracao_de_a_nao_cai_na_conversa_b_recriada_com_o_mesmo_jid_em_outro_numero() {
		long beta = numeroBeta();
		long outra = autorizadaEm(beta, CLIENTE);
		var retencao = dispararExtracaoRetida();
		retencao.liberar();
		assentar();
		assertThat(fatosAuto(outra)).isEmpty();
		assertThat(fatosAuto(conversa)).hasSize(2);
	}

	// --- fora do lock e concorrência ---

	@Test
	void ca10_13_a_extracao_roda_fora_do_lock_a_proxima_mensagem_e_respondida_com_o_haiku_retido() {
		var retencao = dispararExtracaoRetida();
		esperarAte(() -> locks.quantos() == 0, 10);
		int antes = envios().size();
		postar(msg(CLIENTE).texto("segue a conversa"));
		esperarEnvios(antes + 1);
		assertThat(envios().getLast().text()).isEqualTo("resposta do agente");
		assertThat(retencao.aguardarEntradas(1)).isTrue();
		retencao.liberar();
		assentar();
	}

	// port: test_extracao_simultanea_nao_duplica_fatos
	@RepeatedTest(5)
	void ca10_13_duas_extracoes_simultaneas_da_mesma_conversa_nao_duplicam_fatos() {
		var retencao = claude.segurarHaiku();
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("fato único"), Resposta.texto("fato único"), Resposta.texto("fato único"));
		for (int i = 0; i < 10; i++) {
			postar(msg(CLIENTE).texto("m" + i));
			esperarEnvios(i + 1);
			esperarAte(() -> locks.quantos() == 0, 10);
		}
		assertThat(retencao.aguardarEntradas(2)).as("as duas extrações estão no haiku ao mesmo tempo").isTrue();
		retencao.liberar();
		assentar();
		assertThat(fatosAuto(conversa).stream().filter("fato único"::equals).count()).isLessThanOrEqualTo(1);
	}

	@Test
	void ca10_13_vinte_mensagens_de_conversas_diferentes_cada_uma_com_a_sua_extracao() {
		var ids = new ArrayList<Long>();
		for (int i = 40; i < 44; i++) {
			long c = conversaCom(jidN(i), agenteTres(SONNET));
			ids.add(c);
			for (int k = 0; k < 4; k++) {
				mensagem(c, "user", carimbo() + " semente" + k);
				mensagem(c, "assistant", "ok");
			}
		}
		claude.regra(p -> AnthropicFalsa.HAIKU.equals(AnthropicFalsa.modeloDe(p)) ? Resposta.texto("fato novo") : null);
		for (int i = 40; i < 44; i++) {
			postar(msg(jidN(i)).texto("quinta"));
		}
		esperarEnvios(4);
		assentar();
		for (long id : ids) {
			assertThat(fatosAuto(id)).hasSize(1);
		}
		assertThat(claude.doHaiku()).hasSize(4);
	}
}
