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
 * CA12.21 (D17), o que se prova sem subir os dois lados: o script scripts/paridade/paridade_atendimento.py --parte a existe, só
 * usa as portas 19200-19299 no loopback, recusa rodar com EVOLUTION_URL ou ANTHROPIC_BASE_URL fora de 127.0.0.1:19201 e :19202,
 * com ATENDIMENTO_LLM_URL ou ATENDIMENTO_LLM_AUTH_VALOR no ambiente, com .env no diretório e com banco memoria.db*, e nunca lê o
 * .env. O "TOTAL DIFERENÇAS: 0" é medido na verificação ponta a ponta (a 12a o grava na seção do poc-medicao.md).
 */
@Timeout(240)
class ParidadeDoAtendimentoTest {

	private static final Path SCRIPT = Path.of("scripts/paridade/paridade_atendimento.py");
	private static final Map<String, String> CERTAS = Map.of("EVOLUTION_URL", "http://127.0.0.1:19201", "ANTHROPIC_BASE_URL", "http://127.0.0.1:19202");

	private static Process rodar(Map<String, String> ambiente, Path cwd, String... extra) throws Exception {
		var comando = new ArrayList<String>();
		comando.add(new File("C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe").exists() ? "C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe" : "python");
		comando.add(SCRIPT.toAbsolutePath().toString());
		comando.add("--parte");
		comando.add("a");
		comando.addAll(java.util.List.of(extra));
		var pb = new ProcessBuilder(comando).directory(cwd.toFile()).redirectErrorStream(true);
		for (String chave : new String[] { "EVOLUTION_URL", "ANTHROPIC_BASE_URL", "ATENDIMENTO_LLM_URL", "ATENDIMENTO_LLM_AUTH_VALOR", "MEMORIA_DB" }) {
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
	void ca12_21_o_script_existe_so_escuta_no_loopback_e_so_nas_portas_19200_a_19299() throws Exception {
		assertThat(Files.exists(SCRIPT)).as("scripts/paridade/paridade_atendimento.py").isTrue();
		String fonte = Files.readString(SCRIPT);
		assertThat(fonte).contains("127.0.0.1").doesNotContain("0.0.0.0").contains("--parte");
		var porta = Pattern.compile("127\\.0\\.0\\.1:(\\d{4,5})").matcher(fonte);
		while (porta.find()) {
			assertThat(Integer.parseInt(porta.group(1))).isBetween(19200, 19299);
		}
		for (String esperado : new String[] { "19201", "19202", "19210", "19220" }) {
			assertThat(fonte).as("porta " + esperado).contains(esperado);
		}
		assertThat(fonte).contains("TOTAL DIFEREN");
	}

	@ParameterizedTest
	@ValueSource(strings = { "EVOLUTION_URL=http://127.0.0.1:18801", "EVOLUTION_URL=https://exemplo.invalid", "EVOLUTION_URL=http://localhost:19201",
			"EVOLUTION_URL=http://127.0.0.1:19201/", "ANTHROPIC_BASE_URL=https://api.anthropic.com", "ANTHROPIC_BASE_URL=http://127.0.0.1:19201",
			"ANTHROPIC_BASE_URL=http://localhost:19202", "ANTHROPIC_BASE_URL=http://127.0.0.1:19202.exemplo.invalid" })
	void ca12_21_recusa_url_diferente_da_dela_antes_de_subir_qualquer_lado(String troca) throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		int i = troca.indexOf('=');
		var ambiente = new HashMap<>(CERTAS);
		ambiente.put(troca.substring(0, i), troca.substring(i + 1));
		var p = rodar(ambiente, Files.createTempDirectory("paridade-atend-cwd"));
		String texto = saida(p);
		assertThat(p.exitValue()).as(texto).isNotZero();
		assertThat(texto).contains(troca.substring(0, i)).doesNotContain("TOTAL DIFEREN");
	}

	@ParameterizedTest
	@ValueSource(strings = { "EVOLUTION_URL", "ANTHROPIC_BASE_URL" })
	void ca12_21_recusa_variavel_ausente_e_nunca_carrega_o_env(String ausente) throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		var cwd = Files.createTempDirectory("paridade-atend-env");
		Files.writeString(cwd.resolve(".env"), CERTAS.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue() + "\n").reduce("", String::concat));
		var ambiente = new HashMap<>(CERTAS);
		ambiente.remove(ausente);
		var p = rodar(ambiente, cwd);
		String texto = saida(p);
		assertThat(p.exitValue()).as(texto).isNotZero();
		assertThat(texto).contains(ausente);
		String fonte = Files.readString(SCRIPT);
		assertThat(fonte).doesNotContain("load_dotenv").doesNotContain("dotenv");
	}

	@ParameterizedTest
	@ValueSource(strings = { "ATENDIMENTO_LLM_URL=http://127.0.0.1:1", "ATENDIMENTO_LLM_AUTH_VALOR=SEGREDO-SENTINELA-12A" })
	void ca12_21_recusa_rodar_com_a_variavel_da_empresa_no_ambiente_sem_citar_o_valor(String troca) throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		int i = troca.indexOf('=');
		var ambiente = new HashMap<>(CERTAS);
		ambiente.put(troca.substring(0, i), troca.substring(i + 1));
		var p = rodar(ambiente, Files.createTempDirectory("paridade-atend-llm"));
		String texto = saida(p);
		assertThat(p.exitValue()).as(texto).isNotZero();
		assertThat(texto).contains(troca.substring(0, i)).doesNotContain(troca.substring(i + 1)).doesNotContain("TOTAL DIFEREN");
	}

	@Test
	void ca12_21_recusa_rodar_com_env_no_diretorio_ou_banco_memoria_db() throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		var comEnv = Files.createTempDirectory("paridade-atend-dotenv");
		Files.writeString(comEnv.resolve(".env"), "X=1\n");
		var p1 = rodar(new HashMap<>(CERTAS), comEnv);
		String t1 = saida(p1);
		assertThat(p1.exitValue()).as(t1).isNotZero();
		assertThat(t1).contains(".env");
		var semEnv = Files.createTempDirectory("paridade-atend-memoria");
		var ambiente = new HashMap<>(CERTAS);
		ambiente.put("MEMORIA_DB", semEnv.resolve("memoria.db").toString());
		var p2 = rodar(ambiente, semEnv);
		String t2 = saida(p2);
		assertThat(p2.exitValue()).as(t2).isNotZero();
		assertThat(t2).contains("memoria.db");
	}
}
