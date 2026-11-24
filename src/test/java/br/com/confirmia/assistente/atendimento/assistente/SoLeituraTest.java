package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agentes.PonteDaAssistente;

/**
 * CA17.25 (só leitura, sem efeito externo), CA17.26 (expurgo) e CA17.28 (trava sem rede). Portes de test_ca42_5_*, de
 * test_ca42_10_a_limpeza_apaga_so_o_que_passa_de_90_dias e das travas da spec 10 (D15): nenhum teste fala com a Anthropic real,
 * a chave dos testes é sintética e todo /v1/messages aparece no registro da AnthropicFalsa.
 */
class SoLeituraTest extends BaseDaAssistente {

	@Autowired
	private Environment ambiente;

	private static final List<String> TABELAS_DE_CONTEUDO = List.of("atendimento_config", "atendimento_pedido", "mensagem", "numero", "conversa",
			"log_servidor");

	private Map<String, List<Map<String, Object>>> conteudo() {
		var m = new LinkedHashMap<String, List<Map<String, Object>>>();
		for (String t : TABELAS_DE_CONTEUDO) {
			m.put(t, jdbc.sql("SELECT * FROM \"" + t + "\" ORDER BY 1").query().listOfRows());
		}
		return m;
	}

	// port: test_spec42_assistente.py::test_ca42_5_pergunta_que_chama_todas_as_ferramentas_nao_escreve_em_nenhuma_tabela
	@Test
	void ca17_25_pergunta_que_chama_as_sete_ferramentas_e_depois_duas_com_erro_nao_escreve_em_nenhuma_tabela() {
		var c = cenario();
		jdbc.sql("DELETE FROM atendimento_config WHERE numero_id = ?").param(numB).update();
		roteiro(varias(pede("buscar_logs", Map.of()), pede("estado_numeros", Map.of()), pede("situacao_integracao", Map.of()),
				pede("pedidos_recentes", Map.of()), pede("config_numero", mapa("numero_id", numB)),
				pede("mensagens_conversa", mapa("conversa_id", c.conversa())), pede("ler_documento", mapa("nome", "guia-atendimento"))),
				varias(pede("config_numero", mapa("numero_id", 424242)), pede("buscar_logs", mapa("desde", "2020-01-01"))));
		var antes = contagens(SO_ESCREVEM);
		var conteudoAntes = conteudo();
		perguntarOk("oi");
		assertThat(chamadas()).hasSize(3);
		assertThat(contagens(SO_ESCREVEM)).isEqualTo(antes);
		assertThat(conteudo()).isEqualTo(conteudoAntes);
		assertThat(totalDeLinhas()).isEqualTo(2);
		assertThat(jdbc.sql("SELECT count(*) FROM uso").query(Long.class).single()).as("nenhuma linha de uso (D6)").isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM painel_auditoria WHERE rota LIKE '%assistente%'").query(Long.class).single()).isEqualTo(1);
	}

	// port: test_spec42_assistente.py::test_ca42_5_o_codigo_so_escreve_na_tabela_do_historico
	@Test
	void ca17_25_o_codigo_do_pacote_so_escreve_na_tabela_do_historico_e_nao_toca_o_mundo() throws IOException {
		Path pacote = Path.of(System.getProperty("user.dir"), "src", "main", "java", "br", "com", "confirmia", "assistente", "atendimento", "assistente");
		assertThat(pacote).isDirectory();
		var fontes = new ArrayList<Path>();
		try (var s = Files.walk(pacote)) {
			s.filter(p -> p.toString().endsWith(".java")).forEach(fontes::add);
		}
		assertThat(fontes).isNotEmpty();
		var escrita = Pattern.compile("\\b(INSERT\\s+(?:OR\\s+\\w+\\s+)?INTO|UPDATE|DELETE\\s+FROM|REPLACE\\s+INTO|DROP|ALTER|CREATE)\\s+(\\w+)",
				Pattern.CASE_INSENSITIVE);
		for (Path f : fontes) {
			String texto = Files.readString(f);
			var m = escrita.matcher(texto);
			while (m.find()) {
				assertThat(m.group(2)).as(f.getFileName() + ": " + m.group()).isEqualTo(TABELA);
			}
			for (String proibido : List.of("Canais", "CanalDoNumero", "ClienteEvolution", "ClienteDoEndpoint.chamar", "ClienteDoGateway.postar",
					"ConfigDoAtendimento.garantirConfig", "enviarTexto", "sendText", "ProcessBuilder", "Runtime.getRuntime")) {
				assertThat(texto).as(f.getFileName() + " tem " + proibido).doesNotContain(proibido);
			}
		}
	}

	// port: test_spec42_assistente.py::test_ca42_5_nada_sai_para_o_whatsapp_nem_para_a_evolution
	@Test
	void ca17_25_nada_sai_para_o_whatsapp_nem_para_a_evolution_nem_para_a_empresa() {
		cenario();
		roteiro(varias(pede("buscar_logs", Map.of()), pede("estado_numeros", Map.of()), pede("situacao_integracao", Map.of()),
				pede("pedidos_recentes", Map.of())));
		perguntarOk("oi");
		assertThat(todosOsEnvios()).isEmpty();
		assertThat(evo.pedidos().stream().filter(p -> p.caminho().contains("sendText") || p.caminho().contains("sendPresence")).toList()).isEmpty();
		if (empresa != null) {
			assertThat(empresa.quantos()).isZero();
		}
	}

	// ---------- CA17.26 ----------

	// port: test_spec42_assistente.py::test_ca42_10_a_limpeza_apaga_so_o_que_passa_de_90_dias
	@Test
	void ca17_26_expurgar_apaga_so_o_que_passa_de_90_dias_e_a_segunda_chamada_devolve_zero() {
		String[][] linhas = {{"120", "velha"}, {"91", "noventa e um"}, {"89", "recente"}, {"0", "hoje"}};
		for (String[] l : linhas) {
			jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, criado_em) VALUES ('f', NULL, 'm', 'user', ?, ?)")
					.params(l[1], agoraMenos(Long.parseLong(l[0]) * 24 * 60, false)).update();
		}
		assertThat(assistente.expurgar()).isEqualTo(2);
		assertThat(linhas().stream().map(m -> m.get("texto")).toList()).containsExactly("recente", "hoje");
		assertThat(assistente.expurgar()).isZero();
		assertThat(AssistenteTecnica.RETENCAO_DIAS).isEqualTo(90);
	}

	@Test
	void ca17_26_expurgar_com_dias_explicitos() {
		jdbc.sql("INSERT INTO assistente_tecnica_mensagem (fio_id, usuario_id, login, papel, texto, criado_em) VALUES ('f', NULL, 'm', 'user', 'x', ?)")
				.param(agoraMenos(10L * 24 * 60, false)).update();
		assertThat(assistente.expurgar(30)).isZero();
		assertThat(assistente.expurgar(5)).isEqualTo(1);
	}

	// ---------- CA17.28 ----------

	@Test
	void ca17_28_a_url_da_anthropic_dos_testes_e_o_loopback_e_a_chave_e_sintetica() {
		String url = ambiente.getProperty("assistente.anthropic.url");
		assertThat(java.net.URI.create(url).getHost()).isIn("127.0.0.1", "localhost");
		assertThat(PonteDaAssistente.chave()).startsWith("chave-anthropic-falsa");
		assertThat(System.getenv("ANTHROPIC_API_KEY")).isNull();
		perguntarOk("oi");
		assertThat(PonteDaAssistente.cabecalhos()).allSatisfy(h -> assertThat(h.get("x-api-key")).isEqualTo(PonteDaAssistente.chave()));
		assertThat(PonteDaAssistente.forasDoContrato()).isEmpty();
	}

	@Test
	void ca17_28_todo_v1_messages_da_suite_aparece_no_registro_da_falsa() {
		perguntarOk("a");
		perguntarOk("b");
		assertThat(chamadas()).hasSize(2);
		assertThat(PonteDaAssistente.corpos()).hasSize(2);
	}
}
