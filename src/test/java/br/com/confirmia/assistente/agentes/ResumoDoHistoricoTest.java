package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;
import br.com.confirmia.assistente.agentes.ServidorLoopback.Pedido;

/**
 * CA10.14 (D8, agentes.py:641-741): o resumo do que sai da janela, gerado pelo claude-haiku-4-5 quando a janela passa de 60,
 * descartado quando a conversa mudou durante a chamada; um por conversa por vez. Casos de test_qa_historico.py e
 * test_qa_volta1.py.
 */
@Timeout(120)
class ResumoDoHistoricoTest extends BaseDoCerebro {

	private static final String PROMPT = """
			Você mantém o resumo de uma conversa de WhatsApp entre um assistente e %s.
			O resumo substitui as mensagens antigas, que saem do contexto: o assistente vai continuar a
			conversa lendo só ele e as mensagens mais recentes.

			Abaixo estão o resumo atual (do que saiu antes) e o trecho que está saindo agora. Escreva o
			resumo atualizado, juntando os dois.

			Guarde o que importa para continuar a conversa: assuntos tratados, decisões, combinados,
			pendências e perguntas em aberto, e o estado emocional quando for relevante.%s Seja objetivo
			e não invente nada que não esteja no resumo atual ou no trecho.

			Cada mensagem começa com [dia, data e hora] em que foi enviada. Use datas absolutas
			("em 03/10/2026", nunca "ontem" ou "semana que vem"), porque o resumo será lido dias depois.

			Responda só com o resumo, em português, em até 400 palavras, sem título.

			<resumo_atual>
			%s
			</resumo_atual>

			<trecho>
			%s
			</trecho>""";

	private long conversa;

	@BeforeEach
	void semear() {
		conversa = conversaCom(CLIENTE, agenteTres(SONNET));
	}

	private static boolean ehResumo(Pedido p) {
		return AnthropicFalsa.HAIKU.equals(AnthropicFalsa.modeloDe(p))
				&& p.json().get("messages").get(0).get("content").asString().startsWith("Você mantém o resumo");
	}

	private List<Pedido> resumos() {
		return claude.doHaiku().stream().filter(ResumoDoHistoricoTest::ehResumo).toList();
	}

	/** n pares u<i>/a<i> já extraídos (a extração não atrapalha) e a regra: resumo para o prompt de resumo, NADA para o resto. */
	private void janelaComPares(long c, int pares) {
		for (int i = 0; i < pares; i++) {
			mensagem(c, "user", "u" + i);
			mensagem(c, "assistant", "a" + i);
		}
		jdbc.sql("UPDATE conversa SET extraido_ate_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?) WHERE id = ?")
			.params(c, c).update();
	}

	private void haikuResumeCom(String texto) {
		claude.regra(p -> ehResumo(p) ? Resposta.texto(texto).comUso(300, 0, 0, 40, 0) : null);
	}

	private String linhasDe(int de, int ate) {
		var l = new ArrayList<String>();
		for (int i = de; i < ate; i++) {
			l.add("Usuário: u" + i);
			l.add("Assistente: a" + i);
		}
		return String.join("\n", l);
	}

	private long idDaMensagemNaPosicao(long c, int posicao) {
		return jdbc.sql("SELECT id FROM mensagem WHERE conversa_id = ? ORDER BY id LIMIT 1 OFFSET ?").params(c, posicao)
			.query(Long.class).single();
	}

	// port: test_resumo_avanca_janela_e_grava
	// port: test_webhook_dispara_resumo_ao_passar_de_60
	@Test
	void ca10_14_passando_de_60_a_falsa_recebe_o_prompt_exato_e_o_resumo_e_gravado_com_a_versao_e_a_janela() {
		janelaComPares(conversa, 30);
		long ultimoQueSai = idDaMensagemNaPosicao(conversa, 31);
		haikuResumeCom("resumo novo");
		falar(CLIENTE, "nova");
		var r = resumos();
		assertThat(r).hasSize(1);
		var j = r.getFirst().json();
		assertThat(j.get("model").asString()).isEqualTo("claude-haiku-4-5");
		assertThat(j.get("max_tokens").asInt()).isEqualTo(1500);
		assertThat(j.propertyNames()).containsExactlyInAnyOrder("model", "max_tokens", "messages");
		assertThat(j.get("messages").get(0).get("content").asString())
			.isEqualTo(PROMPT.formatted("o usuário", "", "(vazio: é o primeiro resumo)", linhasDe(0, 16)));
		var c = conversaDe(conversa);
		assertThat(c.get("resumo")).isEqualTo("resumo novo");
		assertThat(num(c.get("resumo_versao"))).isEqualTo(1);
		assertThat(c.get("resumo_atualizado_em")).isEqualTo(agoraMais(0));
		assertThat(num(c.get("janela_desde_id"))).isEqualTo(ultimoQueSai);
		assertThat(jdbc.sql("SELECT count(*) FROM mensagem WHERE conversa_id = ? AND id > ?").params(conversa, ultimoQueSai)
			.query(Long.class).single()).isEqualTo(30);
		assertThat(log.tem("INFO", "Resumo de " + CLIENTE + " atualizado: 32 mensagens saíram da janela")).isTrue();
		var u = usos(conversa, "resumo");
		assertThat(u).hasSize(1);
		assertThat(u.getFirst().get("modelo")).isEqualTo("claude-haiku-4-5");
		assertThat(num(u.getFirst().get("tokens_entrada"))).isEqualTo(300);
	}

	@Test
	void ca10_14_o_proximo_pedido_ao_agente_ja_leva_o_resumo_e_so_a_janela_nova() {
		janelaComPares(conversa, 30);
		haikuResumeCom("resumo novo");
		falar(CLIENTE, "nova");
		falar(CLIENTE, "segunda");
		var ultimo = claude.doAgente().getLast();
		assertThat(ultimo.json().get("system").get(0).get("text").asString()).contains("# Resumo da conversa anterior")
			.contains("  resumo novo");
		var m = mensagensDe(ultimo);
		assertThat(m.get(0).get("role").asString()).isEqualTo("user");
		assertThat(m.get(0).get("content").asString()).isEqualTo("u16");
		assertThat(m.size()).isEqualTo(31);
	}

	@Test
	void ca10_14_ate_60_na_janela_nao_resume() {
		janelaComPares(conversa, 29); // 58 + o par novo = 60: não passa de 60
		falar(CLIENTE, "nova");
		assertThat(resumos()).isEmpty();
		assertThat(conversaDe(conversa).get("resumo")).isNull();
	}

	// port: test_resumo_inclui_o_anterior
	@Test
	void ca10_14_o_resumo_atual_entra_no_prompt_do_proximo() {
		janelaComPares(conversa, 30);
		jdbc.sql("UPDATE conversa SET resumo = '  resumo antigo  ', resumo_versao = 3, resumo_atualizado_em = '2026-10-01T00:00:00' WHERE id = ?")
			.param(conversa).update();
		haikuResumeCom("resumo juntado");
		falar(CLIENTE, "nova");
		var prompt = resumos().getFirst().json().get("messages").get(0).get("content").asString();
		assertThat(prompt).contains("<resumo_atual>\nresumo antigo\n</resumo_atual>");
		assertThat(num(conversaDe(conversa).get("resumo_versao"))).isEqualTo(4);
	}

	// port: test_resumo_que_falha_nao_avanca_a_janela
	@Test
	void ca10_14_falha_do_haiku_nao_avanca_a_janela_e_so_loga() {
		janelaComPares(conversa, 30);
		claude.regra(p -> ehResumo(p) ? Resposta.erro(400, "invalid_request_error") : null);
		falar(CLIENTE, "nova");
		var c = conversaDe(conversa);
		assertThat(c.get("resumo")).isNull();
		assertThat(num(c.get("janela_desde_id"))).isZero();
		assertThat(log.tem("ERROR", "Falha ao resumir o histórico da conversa")).isTrue();
		assertThat(textosEnviados()).containsExactly("resposta do agente");
		assertThat(usos(conversa, "resumo")).isEmpty();
		assertThat(papeis(conversa)).hasSize(62);
	}

	@Test
	void ca10_14_resumo_vazio_da_o_warning_e_nao_avanca_mas_o_uso_fica() {
		janelaComPares(conversa, 30);
		haikuResumeCom("   \n ");
		falar(CLIENTE, "nova");
		assertThat(conversaDe(conversa).get("resumo")).isNull();
		assertThat(num(conversaDe(conversa).get("janela_desde_id"))).isZero();
		assertThat(log.tem("WARNING", "Resumo de " + CLIENTE + " veio vazio: a janela fica como está")).isTrue();
		assertThat(usos(conversa, "resumo")).hasSize(1);
	}

	@Test
	void ca10_14_depois_de_uma_falha_a_proxima_mensagem_tenta_de_novo_com_a_janela_toda() {
		janelaComPares(conversa, 30);
		claude.regra(p -> ehResumo(p) ? Resposta.erro(400, "invalid_request_error") : null);
		falar(CLIENTE, "nova");
		haikuResumeCom("agora foi");
		falar(CLIENTE, "outra");
		assertThat(conversaDe(conversa).get("resumo")).isEqualTo("agora foi");
		var prompt = resumos().getLast().json().get("messages").get(0).get("content").asString();
		assertThat(prompt).contains("Usuário: u0\n");
	}

	// port: test_resumo_em_grupo_nao_quebra
	@Test
	void ca10_14_em_grupo_o_prompt_pede_quem_disse_o_que_e_o_trecho_nao_leva_o_falante() {
		long g = grupoCom(GRUPO, agenteTres(SONNET), true);
		jdbc.sql("UPDATE conversa SET apelido = 'Família' WHERE id = ?").param(g).update();
		for (int i = 0; i < 30; i++) {
			mensagem(g, "user", "(…0013) Maria: u" + i);
			mensagem(g, "assistant", "  a" + i);
		}
		jdbc.sql("UPDATE conversa SET extraido_ate_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?) WHERE id = ?")
			.params(g, g).update();
		haikuResumeCom("resumo do grupo");
		falarMsg(msg(GRUPO).participant(MEMBRO).push("Maria").texto("nova"));
		var prompt = resumos().getFirst().json().get("messages").get(0).get("content").asString();
		assertThat(prompt).startsWith("Você mantém o resumo de uma conversa de WhatsApp entre um assistente e os participantes do grupo Família.")
			.contains("quando for relevante. Em grupo, diga quem disse o quê. Seja objetivo")
			.contains("<trecho>\n(…0013) Maria: u0\nAssistente: a0\n");
		assertThat(conversaDe(g).get("resumo")).isEqualTo("resumo do grupo");
	}

	@Test
	void ca10_14_individual_com_apelido_usa_o_apelido_em_quem_e_no_falante() {
		jdbc.sql("UPDATE conversa SET apelido = 'Abner' WHERE id = ?").param(conversa).update();
		janelaComPares(conversa, 30);
		haikuResumeCom("r");
		falar(CLIENTE, "nova");
		var prompt = resumos().getFirst().json().get("messages").get(0).get("content").asString();
		assertThat(prompt).contains("entre um assistente e Abner.").contains("<trecho>\nAbner: u0\n");
	}

	// --- a conversa mudou durante a chamada ---

	private AnthropicFalsa.Retencao resumoRetido() {
		janelaComPares(conversa, 30);
		var retencao = claude.segurar(ResumoDoHistoricoTest::ehResumo);
		haikuResumeCom("resumo velho");
		postar(msg(CLIENTE).texto("nova"));
		esperarEnvios(1);
		assertThat(retencao.aguardarEntradas(1)).as("o resumo está no haiku, retido").isTrue();
		return retencao;
	}

	private void descartado(AnthropicFalsa.Retencao retencao) {
		retencao.liberar();
		assentar();
		var c = conversaDe(conversa);
		assertThat(c == null || !"resumo velho".equals(c.get("resumo"))).isTrue();
		assertThat(log.tem("INFO", "Resumo de " + CLIENTE + " descartado: a conversa mudou enquanto ele era gerado")).isTrue();
		if (c != null) {
			assertThat(num(c.get("janela_desde_id"))).isZero();
		}
	}

	// port: test_resumo_descartado_se_a_conversa_mudou
	// port: test_resumo_descartado_apos_limpar_pela_api_no_meio
	@Test
	void ca10_14_limpar_durante_o_resumo_descarta() throws Exception {
		var retencao = resumoRetido();
		var r = mvc.perform(MockMvcRequestBuilders.post("/api/conversas/" + conversa + "/limpar")
			.header("Authorization", "Bearer " + tokenDoDono())).andReturn();
		assertThat(r.getResponse().getStatus()).isLessThan(300);
		descartado(retencao);
		assertThat(conversaDe(conversa).get("resumo")).isNull();
	}

	// port: test_put_resumo_durante_resumo_do_haiku_vence
	@Test
	void ca10_14_put_resumo_pelo_painel_durante_o_resumo_vence_e_o_do_haiku_e_descartado() throws Exception {
		var retencao = resumoRetido();
		var r = mvc.perform(MockMvcRequestBuilders.put("/api/conversas/" + conversa + "/resumo")
			.header("Authorization", "Bearer " + tokenDoDono()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"resumo\":\"editado pelo painel\"}")).andReturn();
		assertThat(r.getResponse().getStatus()).isEqualTo(200);
		retencao.liberar();
		assentar();
		assertThat(conversaDe(conversa).get("resumo")).isEqualTo("editado pelo painel");
		assertThat(num(conversaDe(conversa).get("janela_desde_id"))).isZero();
		assertThat(log.tem("INFO", "Resumo de " + CLIENTE + " descartado")).isTrue();
	}

	// port: test_apagar_quando_nao_havia_resumo_descarta
	@Test
	void ca10_14_delete_resumo_pelo_painel_mesmo_sem_resumo_antes_descarta() throws Exception {
		var retencao = resumoRetido();
		var r = mvc.perform(MockMvcRequestBuilders.delete("/api/conversas/" + conversa + "/resumo")
			.header("Authorization", "Bearer " + tokenDoDono())).andReturn();
		assertThat(r.getResponse().getStatus()).isEqualTo(204);
		descartado(retencao);
	}

	// port: test_resumo_descartado_se_a_conversa_foi_recriada
	@RepeatedTest(2)
	void ca10_14_conversa_apagada_ou_recriada_com_a_mesma_criada_em_descarta() {
		var retencao = resumoRetido();
		var antiga = conversaDe(conversa);
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(conversa).update();
		long nova = conversa(idPrincipal, CLIENTE, "individual", 1, "AGENTE", num(antiga.get("destino_id")), 0, null);
		jdbc.sql("UPDATE conversa SET criada_em = ? WHERE id = ?").params(antiga.get("criada_em"), nova).update();
		retencao.liberar();
		assentar();
		var c = conversaDe(nova);
		assertThat(c.get("resumo")).isNull();
		assertThat(num(c.get("janela_desde_id"))).isZero();
		assertThat(log.tem("INFO", "Resumo de " + CLIENTE + " descartado")).isTrue();
	}

	@Test
	void ca10_14_conversa_apagada_sem_recriar_descarta_e_nao_lanca() {
		var retencao = resumoRetido();
		jdbc.sql("DELETE FROM conversa WHERE id = ?").param(conversa).update();
		retencao.liberar();
		assentar();
		assertThat(conversaDe(conversa)).isNull();
		assertThat(log.tem("INFO", "Resumo de " + CLIENTE + " descartado")).isTrue();
	}

	// port: test_resumo_da_conversa_recriada_nao_usa_mensagem_reaproveitada
	@Test
	void ca10_14_mensagem_do_corte_trocada_durante_a_chamada_descarta() {
		var retencao = resumoRetido();
		long id = idDaMensagemNaPosicao(conversa, 31);
		jdbc.sql("UPDATE mensagem SET conteudo = 'trocada' WHERE id = ?").param(id).update();
		descartado(retencao);
	}

	// port: test_mensagem_nova_durante_o_resumo_fica_na_janela
	@Test
	void ca10_14_mensagem_nova_durante_o_resumo_fica_na_janela_e_o_resumo_vale() {
		var retencao = resumoRetido();
		long ultimoQueSai = idDaMensagemNaPosicao(conversa, 31);
		int antes = envios().size();
		postar(msg(CLIENTE).texto("chegou durante"));
		esperarEnvios(antes + 1);
		retencao.liberar();
		assentar();
		var c = conversaDe(conversa);
		assertThat(c.get("resumo")).isEqualTo("resumo velho");
		assertThat(num(c.get("janela_desde_id"))).isEqualTo(ultimoQueSai);
		assertThat(jdbc.sql("SELECT count(*) FROM mensagem WHERE conversa_id = ? AND id > ?").params(conversa, ultimoQueSai)
			.query(Long.class).single()).isEqualTo(32);
	}

	// --- um por conversa por vez ---

	// port: test_um_resumo_por_conversa_por_vez
	// port: test_webhook_simultaneo_dispara_um_resumo_so
	@RepeatedTest(3)
	void ca10_14_duas_mensagens_simultaneas_disparam_um_resumo_so() {
		janelaComPares(conversa, 30);
		var retencao = claude.segurar(ResumoDoHistoricoTest::ehResumo);
		haikuResumeCom("resumo");
		postar(msg(CLIENTE).texto("primeira"));
		postar(msg(CLIENTE).texto("segunda"));
		esperarEnvios(2);
		esperarAte(() -> locks.quantos() == 0, 10);
		assertThat(retencao.aguardarEntradas(1)).isTrue();
		dormir(200);
		assertThat(resumos()).hasSize(1);
		retencao.liberar();
		assentar();
		assertThat(resumos()).hasSize(1);
		assertThat(num(conversaDe(conversa).get("resumo_versao"))).isEqualTo(1);
	}

	// port: test_resumos_de_jids_diferentes_rodam_juntos
	@Test
	void ca10_14_duas_conversas_resumem_juntas() {
		long outra = conversaCom(TERCEIRO, agenteTres(SONNET));
		janelaComPares(conversa, 30);
		janelaComPares(outra, 30);
		var retencao = claude.segurar(ResumoDoHistoricoTest::ehResumo);
		haikuResumeCom("resumo");
		postar(msg(CLIENTE).texto("a"));
		postar(msg(TERCEIRO).texto("b"));
		esperarEnvios(2);
		assertThat(retencao.aguardarEntradas(2)).as("os dois resumos estão no haiku ao mesmo tempo").isTrue();
		retencao.liberar();
		assentar();
		assertThat(conversaDe(conversa).get("resumo")).isEqualTo("resumo");
		assertThat(conversaDe(outra).get("resumo")).isEqualTo("resumo");
	}

	@Test
	void ca10_14_o_resumo_de_uma_conversa_nao_toca_na_outra() {
		long outra = conversaCom(TERCEIRO, agenteTres(SONNET));
		janelaComPares(conversa, 30);
		mensagem(outra, "user", "x");
		mensagem(outra, "assistant", "y");
		haikuResumeCom("resumo da a");
		falar(CLIENTE, "nova");
		assertThat(conversaDe(outra).get("resumo")).isNull();
		assertThat(num(conversaDe(outra).get("janela_desde_id"))).isZero();
		assertThat(usos(outra)).isEmpty();
	}

	@Test
	void ca10_14_o_resumo_roda_fora_do_lock() {
		janelaComPares(conversa, 30);
		var retencao = claude.segurar(ResumoDoHistoricoTest::ehResumo);
		haikuResumeCom("resumo");
		postar(msg(CLIENTE).texto("a"));
		esperarEnvios(1);
		assertThat(retencao.aguardarEntradas(1)).isTrue();
		esperarAte(() -> locks.quantos() == 0, 10);
		retencao.liberar();
		assentar();
	}
}
