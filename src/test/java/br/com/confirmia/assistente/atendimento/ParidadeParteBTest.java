package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA12.41: o script scripts/paridade/paridade_atendimento.py --parte b existe, usa só as portas 19201 (Evolution falsa), 19202 (Anthropic
 * falsa), 19210 (Python) e 19220 (Java), recusa rodar ANTES de subir qualquer lado fora do ambiente certo, e imprime TOTAL DIFERENÇAS. O
 * "TOTAL DIFERENÇAS: 0" é medido na verificação ponta a ponta (a 12b o grava em docs/poc-medicao.md).
 */
@Timeout(240)
class ParidadeParteBTest {

	private static final Path SCRIPT = Path.of("scripts/paridade/paridade_atendimento.py");
	private static final Map<String, String> CERTAS = Map.of("EVOLUTION_URL", "http://127.0.0.1:19201", "ANTHROPIC_BASE_URL", "http://127.0.0.1:19202");

	private static Process rodar(Map<String, String> ambiente, Path cwd) throws Exception {
		var comando = new ArrayList<String>();
		comando.add(new File("C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe").exists() ? "C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe" : "python");
		comando.add(SCRIPT.toAbsolutePath().toString());
		comando.add("--parte");
		comando.add("b");
		var pb = new ProcessBuilder(comando).directory(cwd.toFile()).redirectErrorStream(true);
		for (String chave : new String[] { "EVOLUTION_URL", "ANTHROPIC_BASE_URL", "ATENDIMENTO_LLM_URL", "ATENDIMENTO_LLM_AUTH_VALOR", "MEMORIA_DB",
				"ATENDIMENTO_PROVEDOR", "ANTHROPIC_API_KEY" }) {
			pb.environment().remove(chave);
		}
		pb.environment().putAll(ambiente);
		return pb.start();
	}

	private static String saida(Process p) throws Exception {
		boolean terminou = p.waitFor(60, TimeUnit.SECONDS);
		if (!terminou) {
			p.destroyForcibly();
		}
		assertThat(terminou).as("o script precisa recusar logo, antes de subir qualquer lado").isTrue();
		return new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
	}

	@Test
	void ca12_41_o_script_tem_a_parte_b_as_portas_e_o_total_de_diferencas() throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		String fonte = Files.readString(SCRIPT);
		assertThat(fonte).contains("127.0.0.1").doesNotContain("0.0.0.0").contains("TOTAL DIFEREN").contains("--parte b");
		var porta = Pattern.compile("127\\.0\\.0\\.1:(\\d{4,5})").matcher(fonte);
		while (porta.find()) {
			assertThat(Integer.parseInt(porta.group(1))).isBetween(19200, 19299);
		}
		for (String esperado : new String[] { "19201", "19202", "19210", "19220" }) {
			assertThat(fonte).as("porta " + esperado).contains(esperado);
		}
	}

	@Test
	void ca12_41_o_ambiente_e_o_roteiro_da_parte_b_estao_no_script() throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		String fonte = Files.readString(SCRIPT);
		for (String trecho : new String[] { "ATENDIMENTO_PROVEDOR", "nuvem", "ANTHROPIC_API_KEY", "sk-sintetica", "ANTHROPIC_BASE_URL",
				"assistente.atendimento.tarefas-de-fundo", "#caso-", "sendPresence", "sendText", "atendimento_pedido", "mensagem_enviada", "atendimento_evento",
				"atendimento_vivo_em", "x-should-retry", "max_tokens", "limite_diario_usd", "max_respostas_hora", "agrupamento_s", "carencia_s",
				"so_fora_do_horario", "humano_primeiro", "ia_primeiro", "sombra", "@lid", "enviando:muitos_turnos", "interrompido" }) {
			assertThat(fonte).as(trecho).contains(trecho);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "EVOLUTION_URL=http://127.0.0.1:18801", "EVOLUTION_URL=http://localhost:19201", "ANTHROPIC_BASE_URL=https://api.anthropic.com",
			"ANTHROPIC_BASE_URL=http://127.0.0.1:19201", "ATENDIMENTO_LLM_URL=http://127.0.0.1:1", "ATENDIMENTO_LLM_AUTH_VALOR=SEGREDO-SENTINELA-12B" })
	void ca12_41_recusa_url_ou_variavel_da_empresa_fora_do_que_e_dela_antes_de_subir_qualquer_lado(String troca) throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		int i = troca.indexOf('=');
		var ambiente = new HashMap<>(CERTAS);
		ambiente.put(troca.substring(0, i), troca.substring(i + 1));
		String texto = saida(rodar(ambiente, Files.createTempDirectory("paridade-b-cwd")));
		assertThat(texto).contains(troca.substring(0, i)).doesNotContain("TOTAL DIFEREN").doesNotContain("SEGREDO-SENTINELA-12B");
	}

	@ParameterizedTest
	@ValueSource(strings = { "EVOLUTION_URL", "ANTHROPIC_BASE_URL" })
	void ca12_41_recusa_variavel_ausente_e_nunca_carrega_o_env(String ausente) throws Exception {
		var cwd = Files.createTempDirectory("paridade-b-env");
		Files.writeString(cwd.resolve(".env"), "X=1\n");
		var ambiente = new HashMap<>(CERTAS);
		ambiente.remove(ausente);
		var p = rodar(ambiente, cwd);
		String texto = saida(p);
		assertThat(p.exitValue()).as(texto).isNotZero();
		assertThat(texto).contains(ausente);
		assertThat(Files.readString(SCRIPT)).doesNotContain("load_dotenv").doesNotContain("dotenv");
	}

	@Test
	void ca12_41_recusa_rodar_com_env_no_diretorio_ou_banco_memoria_db() throws Exception {
		var comEnv = Files.createTempDirectory("paridade-b-dotenv");
		Files.writeString(comEnv.resolve(".env"), "X=1\n");
		var p1 = rodar(new HashMap<>(CERTAS), comEnv);
		String t1 = saida(p1);
		assertThat(p1.exitValue()).as(t1).isNotZero();
		assertThat(t1).contains(".env").doesNotContain("TOTAL DIFEREN");
		var semEnv = Files.createTempDirectory("paridade-b-memoria");
		var ambiente = new HashMap<>(CERTAS);
		ambiente.put("MEMORIA_DB", semEnv.resolve("memoria.db").toString());
		var p2 = rodar(ambiente, semEnv);
		String t2 = saida(p2);
		assertThat(p2.exitValue()).as(t2).isNotZero();
		assertThat(t2).contains("memoria.db");
	}
}
