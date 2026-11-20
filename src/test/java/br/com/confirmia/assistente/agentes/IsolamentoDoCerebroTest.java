package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.AnthropicFalsa.Resposta;

/**
 * CA10.18 (garantia 3): com a mesma pessoa em dois números e duas conversas no mesmo número, nada vaza entre as conversas:
 * contexto, fatos, perfil, resumo, lembretes, busca, extração e uso. A prova é o corpo dos pedidos à falsa (como test_ca29_6) e
 * as linhas gravadas. Mais o teste estático: nenhuma consulta nova filtra só por jid.
 */
@Timeout(180)
class IsolamentoDoCerebroTest extends BaseDoCerebro {

	private long a1; // principal, CLIENTE
	private long a2; // beta, CLIENTE (a mesma pessoa em outro número)
	private long b; // principal, TERCEIRO
	private long beta;

	private void marcar(long conversa, String m) {
		semearFato(conversa, "fato-" + m);
		jdbc.sql("INSERT INTO perfil (conversa_id, jid, conteudo_md, atualizado_em) VALUES (?, (SELECT jid FROM conversa WHERE id = ?), ?, "
				+ "'2026-10-01T00:00:00')").params(conversa, conversa, "perfil-" + m).update();
		jdbc.sql("UPDATE conversa SET resumo = ? WHERE id = ?").params("resumo-" + m, conversa).update();
		semearLembrete(conversa, "lembrete-" + m, "2026-10-20T09:00:00");
		// histórico antigo (fora da janela) para a busca e histórico dentro da janela
		mensagem(conversa, "user", "antigo-" + m + " palavrachave");
		long corte = mensagem(conversa, "assistant", "ok-antigo");
		jdbc.sql("UPDATE conversa SET janela_desde_id = ? WHERE id = ?").params(corte, conversa).update();
		mensagem(conversa, "user", "janela-" + m);
		mensagem(conversa, "assistant", "resposta-janela-" + m);
	}

	@BeforeEach
	void semear() {
		long agente = agenteTres(SONNET);
		beta = numeroBeta();
		a1 = conversaCom(CLIENTE, agente);
		a2 = conversa(beta, CLIENTE, "individual", 1, "AGENTE", agente, 0, null);
		b = conversaCom(TERCEIRO, agente);
		marcar(a1, "A1");
		marcar(a2, "A2");
		marcar(b, "B");
	}

	private void roteiroComFerramentas() {
		claude.roteiro(SONNET,
				Resposta.blocos("tool_use", Resposta.toolUse("t1", "listar_lembretes", entrada()),
						Resposta.toolUse("t2", "buscar_historico", entrada("termos", "palavrachave"))),
				Resposta.texto("fim"));
	}

	private String corposDosPedidos() {
		var sb = new StringBuilder();
		claude.pedidos().forEach(p -> sb.append(p.texto()).append('\n'));
		return sb.toString();
	}

	@Test
	void ca10_18_o_pedido_da_conversa_a1_so_leva_as_marcas_de_a1_inclusive_no_resultado_das_ferramentas() {
		roteiroComFerramentas();
		falar(CLIENTE, "oi");
		String corpos = corposDosPedidos();
		assertThat(corpos).contains("fato-A1").contains("perfil-A1").contains("resumo-A1").contains("janela-A1").contains("lembrete-A1")
			.contains("antigo-A1");
		assertThat(corpos).doesNotContain("-A2").doesNotContain("-B\"").doesNotContain("fato-B").doesNotContain("perfil-B")
			.doesNotContain("resumo-B").doesNotContain("janela-B").doesNotContain("lembrete-B").doesNotContain("antigo-B");
	}

	@Test
	void ca10_18_a_mesma_pessoa_em_outro_numero_so_ve_o_que_e_do_outro_numero() {
		roteiroComFerramentas();
		falarMsg2(inst("beta"), msg(CLIENTE).texto("oi"));
		String corpos = corposDosPedidos();
		assertThat(corpos).contains("fato-A2").contains("perfil-A2").contains("resumo-A2").contains("janela-A2").contains("lembrete-A2")
			.contains("antigo-A2");
		assertThat(corpos).doesNotContain("-A1").doesNotContain("-B\"").doesNotContain("fato-B").doesNotContain("antigo-B");
		assertThat(mensagens(a1).stream().filter(m -> ((String) m.get("conteudo")).contains("oi")).count()).isZero();
		assertThat(usos(a1)).isEmpty();
		assertThat(usos(a2)).isNotEmpty();
		assertThat(envios().stream().map(Enviado::instancia).distinct().toList()).containsExactly(inst("beta"));
	}

	private void falarMsg2(String instancia, Msg m) {
		int antes = envios().size();
		postar(instancia, m);
		esperarEnvios(antes + 1);
		assentar();
	}

	@Test
	void ca10_18_duas_conversas_no_mesmo_numero_nao_se_misturam() {
		roteiroComFerramentas();
		falar(TERCEIRO, "oi");
		String corpos = corposDosPedidos();
		assertThat(corpos).contains("fato-B").contains("lembrete-B").contains("antigo-B");
		assertThat(corpos).doesNotContain("-A1").doesNotContain("-A2");
	}

	@Test
	void ca10_18_lembrete_criado_em_uma_conversa_nao_aparece_nas_outras() {
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "criar_lembrete", entrada("quando", futuro(30), "texto", "novo-lembrete-do-a1")),
				Resposta.texto("ok"));
		falar(CLIENTE, "cria");
		assertThat(lembretesPendentes(a1)).contains("novo-lembrete-do-a1");
		assertThat(lembretesPendentes(a2)).doesNotContain("novo-lembrete-do-a1");
		assertThat(lembretesPendentes(b)).doesNotContain("novo-lembrete-do-a1");
		claude.zerar();
		claude.roteiro(SONNET, Resposta.ferramenta("t2", "listar_lembretes", entrada()), Resposta.texto("ok"));
		falarMsg2(inst("beta"), msg(CLIENTE).texto("lista"));
		assertThat(corposDosPedidos()).doesNotContain("novo-lembrete-do-a1");
	}

	@Test
	void ca10_18_cancelar_o_id_de_outra_conversa_nao_cancela() {
		long idDoB = jdbc.sql("SELECT id FROM lembrete WHERE conversa_id = ?").param(b).query(Long.class).single();
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "cancelar_lembrete", entrada("id", idDoB)), Resposta.texto("ok"));
		falar(CLIENTE, "cancela");
		assertThat(lembretesPendentes(b)).containsExactly("lembrete-B");
		claude.zerar();
		long idDoA2 = jdbc.sql("SELECT id FROM lembrete WHERE conversa_id = ?").param(a2).query(Long.class).single();
		claude.roteiro(SONNET, Resposta.ferramenta("t1", "cancelar_lembrete", entrada("id", idDoA2)), Resposta.texto("ok"));
		falar(CLIENTE, "cancela de novo");
		assertThat(lembretesPendentes(a2)).containsExactly("lembrete-A2");
	}

	@Test
	void ca10_18_extracao_so_com_o_trecho_e_os_fatos_da_conversa_e_grava_so_nela() {
		for (long c : new long[] { a1, a2, b }) {
			jdbc.sql("UPDATE conversa SET extraido_ate_id = (SELECT max(id) FROM mensagem WHERE conversa_id = ?) WHERE id = ?").params(c, c)
				.update();
		}
		for (int i = 0; i < 4; i++) {
			mensagem(a1, "user", "extra-A1-" + i);
			mensagem(a1, "assistant", "r");
		}
		claude.roteiro(AnthropicFalsa.HAIKU, Resposta.texto("fato extraído do A1"));
		falar(CLIENTE, "quinta");
		var h = claude.doHaiku().stream().map(p -> p.texto()).toList();
		assertThat(h).isNotEmpty();
		for (String corpo : h) {
			assertThat(corpo).contains("fato-A1").doesNotContain("-A2").doesNotContain("fato-B").doesNotContain("janela-B");
		}
		assertThat(jdbc.sql("SELECT texto FROM fato WHERE conversa_id = ? AND origem = 'auto'").param(a1).query(String.class).list())
			.containsExactly("fato extraído do A1");
		assertThat(contar("fato", "conversa_id = ? AND origem = 'auto'", a2)).isZero();
		assertThat(contar("fato", "conversa_id = ? AND origem = 'auto'", b)).isZero();
	}

	@Test
	void ca10_18_uso_so_na_conversa_que_chamou() {
		falar(CLIENTE, "oi");
		assertThat(usos(a1)).hasSize(1);
		assertThat(usos(a2)).isEmpty();
		assertThat(usos(b)).isEmpty();
		assertThat(usos(a1).getFirst().get("jid")).isEqualTo(CLIENTE);
	}

	@Test
	void ca10_18_a_gravacao_do_par_vai_so_para_a_conversa_certa() {
		falar(CLIENTE, "so-no-a1");
		assertThat(mensagens(a1).stream().anyMatch(m -> ((String) m.get("conteudo")).contains("so-no-a1"))).isTrue();
		assertThat(mensagens(a2).stream().anyMatch(m -> ((String) m.get("conteudo")).contains("so-no-a1"))).isFalse();
		assertThat(mensagens(b).stream().anyMatch(m -> ((String) m.get("conteudo")).contains("so-no-a1"))).isFalse();
	}

	// port: test_nenhuma_funcao_de_db_por_conversa_recebe_jid (teste estático do código de produção)
	/** Literal de texto (grupo 1: bloco de texto; grupo 2: literal comum), com quantificadores possessivos: sem recursão em arquivo grande. */
	private static final Pattern LITERAL = Pattern.compile("(?s)\"\"\"(.*?)\"\"\"|\"((?:[^\"\\\\\\n]++|\\\\.)*+)\"");

	private static String literal(java.util.regex.Matcher m) {
		return m.group(1) != null ? m.group(1) : m.group(2);
	}

	@Test
	void ca10_18_nenhuma_consulta_do_codigo_de_producao_filtra_so_por_jid() throws IOException {
		var infratores = new ArrayList<String>();
		try (Stream<Path> arquivos = Files.walk(Path.of("src/main/java"))) {
			for (Path arquivo : arquivos.filter(p -> p.toString().endsWith(".java")).toList()) {
				String fonte = Files.readString(arquivo);
				// junta literais concatenados com + para ver a consulta inteira
				String junto = fonte.replaceAll("\"\\s*\\+\\s*\"", "");
				var m = LITERAL.matcher(junto);
				while (m.find()) {
					String sql = literal(m);
					String baixo = sql.toLowerCase();
					boolean toca = baixo.matches("(?s).*\\b(from|update|into|delete from)\\s+(mensagem|fato|lembrete|uso|perfil)\\b.*");
					if (toca && baixo.matches("(?s).*\\bjid\\s*=\\s*\\?.*") && !baixo.contains("conversa_id")) {
						infratores.add(arquivo.getFileName() + ": " + sql);
					}
					boolean daConversa = baixo.matches("(?s).*\\b(from|update|delete from)\\s+conversa\\b.*");
					if (daConversa && baixo.matches("(?s).*\\bjid\\s*=\\s*\\?.*") && !baixo.contains("numero_id")) {
						infratores.add(arquivo.getFileName() + ": " + sql);
					}
				}
			}
		}
		assertThat(infratores).as("consulta que filtra só por jid (garantia 3)").isEmpty();
	}

	@Test
	void ca10_18_as_consultas_novas_do_cerebro_sempre_citam_conversa_id() throws IOException {
		var novos = List.of("RespostaComLlm", "LacoDoAgente", "FerramentasDeLembrete", "BuscaNoHistorico", "ExtracaoDeFatos",
				"ResumoDoHistorico", "EscritaDoHistorico", "RegistroDeUso", "EncaminhamentoHttp", "SystemPromptDoAgente");
		var existentes = new ArrayList<Path>();
		try (Stream<Path> arquivos = Files.walk(Path.of("src/main/java"))) {
			arquivos.filter(p -> novos.stream().anyMatch(n -> p.getFileName().toString().equals(n + ".java"))).forEach(existentes::add);
		}
		assertThat(existentes).as("as classes novas da spec 10 existem em src/main/java").hasSize(novos.size());
		var infratores = new ArrayList<String>();
		for (Path arquivo : existentes) {
			String junto = Files.readString(arquivo).replaceAll("\"\\s*\\+\\s*\"", "");
			var m = LITERAL.matcher(junto);
			while (m.find()) {
				String baixo = literal(m).toLowerCase();
				boolean sql = baixo.matches("(?s)\\s*(select|insert|update|delete)\\b.*");
				boolean tabelaDaConversa = baixo.matches("(?s).*\\b(from|update|into|delete from)\\s+(mensagem|fato|lembrete|uso|perfil)\\b.*");
				if (sql && tabelaDaConversa && !baixo.contains("conversa_id")) {
					infratores.add(arquivo.getFileName() + ": " + literal(m));
				}
			}
		}
		assertThat(infratores).as("consulta sem conversa_id").isEmpty();
	}
}
