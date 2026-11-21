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
 * CA13.24: scripts/paridade/paridade_gateway.py --parte a existe, usa só a faixa 19300-19399 (Evolution falsa 19301, empresa falsa v1 19302,
 * gateway falso HTTPS 19303, Python 19310, Java 19320), imprime TOTAL DIFERENÇAS e recusa, antes de subir qualquer lado, URLs fora de 127.0.0.1
 * e dessas portas, ANTHROPIC_* no ambiente, .env e memoria.db* / banco dentro dos repos. O "TOTAL DIFERENÇAS: 0" é medido na verificação ponta a ponta.
 * (A spec não fixa o nome do script nem das variáveis recusadas além das listadas; ver as decisões do QA.)
 */
@Timeout(240)
class ParidadeParteATest {

	private static final Path SCRIPT = Path.of("scripts/paridade/paridade_gateway.py");
	private static final Map<String, String> CERTAS = Map.of("EVOLUTION_URL", "http://127.0.0.1:19301", "ATENDIMENTO_LLM_URL", "http://127.0.0.1:19302/base",
			"ATENDIMENTO_GATEWAY_URL", "https://127.0.0.1:19303/api");

	private static Process rodar(Map<String, String> ambiente, Path cwd) throws Exception {
		var comando = new ArrayList<String>();
		comando.add(new File("C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe").exists() ? "C:/Git/pessoal/assistente-py/.venv/Scripts/python.exe" : "python");
		comando.add(SCRIPT.toAbsolutePath().toString());
		comando.add("--parte");
		comando.add("a");
		var pb = new ProcessBuilder(comando).directory(cwd.toFile()).redirectErrorStream(true);
		for (String k : new String[] { "EVOLUTION_URL", "ATENDIMENTO_LLM_URL", "ATENDIMENTO_GATEWAY_URL", "ANTHROPIC_API_KEY", "ANTHROPIC_BASE_URL", "MEMORIA_DB" }) {
			pb.environment().remove(k);
		}
		pb.environment().putAll(ambiente);
		return pb.start();
	}

	private static String saida(Process p) throws Exception {
		boolean fim = p.waitFor(60, TimeUnit.SECONDS);
		if (!fim) {
			p.destroyForcibly();
		}
		assertThat(fim).as("o script precisa recusar logo, antes de subir qualquer lado").isTrue();
		return new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
	}

	@Test
	void ca13_24_o_script_tem_a_parte_a_as_portas_da_faixa_e_o_total_de_diferencas() throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		String fonte = Files.readString(SCRIPT);
		assertThat(fonte).contains("127.0.0.1").doesNotContain("0.0.0.0").contains("TOTAL DIFEREN").contains("--parte a").doesNotContain("load_dotenv");
		var porta = Pattern.compile("127\\.0\\.0\\.1:(\\d{4,5})").matcher(fonte);
		while (porta.find()) {
			assertThat(Integer.parseInt(porta.group(1))).isBetween(19300, 19399);
		}
		for (String p : new String[] { "19301", "19302", "19303", "19310", "19320" }) {
			assertThat(fonte).as("porta " + p).contains(p);
		}
		for (String t : new String[] { "empresa_falsa.py", "ATENDIMENTO_LLM_AUTH_VALOR", "#caso-", "Idempotency-Key", "x-client-id", "/gateway/retorno", "SSL_CERT_FILE",
				"javax.net.ssl", "atendimento_pedido", "mensagem_enviada", "Endpoint da empresa", "Gateway da empresa", "sentinela" }) {
			assertThat(fonte).as(t).contains(t);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "EVOLUTION_URL=http://127.0.0.1:18801", "EVOLUTION_URL=http://localhost:19301", "ATENDIMENTO_LLM_URL=http://127.0.0.1:19399/x",
			"ATENDIMENTO_LLM_URL=https://ia.empresa.invalid", "ATENDIMENTO_GATEWAY_URL=https://gw.empresa.invalid/x", "ATENDIMENTO_GATEWAY_URL=https://127.0.0.1:19302/x",
			"ANTHROPIC_API_KEY=sk-sintetica", "ANTHROPIC_BASE_URL=http://127.0.0.1:19301" })
	void ca13_24_recusa_ambiente_fora_do_que_e_dela_antes_de_subir_qualquer_lado(String troca) throws Exception {
		assertThat(Files.exists(SCRIPT)).isTrue();
		int i = troca.indexOf('=');
		var amb = new HashMap<>(CERTAS);
		amb.put(troca.substring(0, i), troca.substring(i + 1));
		var p = rodar(amb, Files.createTempDirectory("paridade-a-cwd"));
		String t = saida(p);
		assertThat(p.exitValue()).as(t).isNotZero();
		assertThat(t).contains(troca.substring(0, i)).doesNotContain("TOTAL DIFEREN").doesNotContain("sk-sintetica");
	}

	@Test
	void ca13_24_recusa_env_no_diretorio_e_banco_memoria_db() throws Exception {
		var comEnv = Files.createTempDirectory("paridade-a-env");
		Files.writeString(comEnv.resolve(".env"), "X=1\n");
		var p1 = rodar(new HashMap<>(CERTAS), comEnv);
		String t1 = saida(p1);
		assertThat(p1.exitValue()).as(t1).isNotZero();
		assertThat(t1).contains(".env").doesNotContain("TOTAL DIFEREN");
		var d = Files.createTempDirectory("paridade-a-db");
		var amb = new HashMap<>(CERTAS);
		amb.put("MEMORIA_DB", d.resolve("memoria.db").toString());
		var p2 = rodar(amb, d);
		String t2 = saida(p2);
		assertThat(p2.exitValue()).as(t2).isNotZero();
		assertThat(t2).contains("memoria.db");
	}
}
