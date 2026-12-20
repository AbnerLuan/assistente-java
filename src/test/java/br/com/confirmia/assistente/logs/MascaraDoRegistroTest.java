package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import br.com.confirmia.assistente.base.teste.OraculoDa18b.CasoDeMascara;
import br.com.confirmia.assistente.base.teste.OraculoDa18b;
import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * Spec 18b, D6 (CA18.16): a máscara do registro, porte do {@code mascarar_segredos} de {@code py:registro_logs.py} e dos casos CA30.2
 * de {@code py:tests/painel/test_spec30_registro.py}. O oráculo ({@code painel/oraculo-18b.json}) é gerado rodando o Python da extração
 * do commit 2615734.
 *
 * <p>
 * Interface de producao esperada: {@code nucleo/MascaraDoRegistro(Map ambiente, Function tokenDaInstancia, Monotonico)} com
 * {@code mascarar(String)} e {@code recarregarTokens(JdbcClient)}; a recarga de 60 s roda dentro de {@code mascarar}, pelo
 * {@code Monotonico} recebido (nenhuma thread propria, para o teste ser deterministico).
 */
@Timeout(60)
class MascaraDoRegistroTest extends TesteBase {

	private static final Function<String, String> TOKEN = instancia -> "tok-" + instancia + "-abcdef0123456789";

	private MascaraDoRegistro mascara(Map<String, String> ambiente) {
		return new MascaraDoRegistro(ambiente, TOKEN, relogio.monotonico());
	}

	private static Map<String, String> ambiente(String... pares) {
		var m = new LinkedHashMap<String, String>();
		for (int i = 0; i < pares.length; i += 2) {
			m.put(pares[i], pares[i + 1]);
		}
		return m;
	}

	private void numero(String instancia) {
		jdbc.sql("INSERT INTO numero (instancia, apelido, status, principal, ativo, criado_em) VALUES (?, ?, 'conectado', FALSE, TRUE, "
				+ "'2026-10-01T00:00:00')").params(instancia, instancia).update();
	}

	// --- oraculo do Python ---

	static List<CasoDeMascara> casosDoPython() {
		return OraculoDa18b.mascara();
	}

	@ParameterizedTest
	@MethodSource("casosDoPython")
	void ca18_16_saida_igual_a_do_mascarar_segredos_do_python(CasoDeMascara caso) {
		assertThat(mascara(caso.env()).mascarar(caso.texto())).isEqualTo(caso.saida());
	}

	// --- valores ---

	@Test
	void ca18_16_cada_segredo_sintetico_vira_asteriscos_na_linha() {
		var env = ambiente("JWT_SECRET", "jwt-sint-secreto-aaaa1", "WEBHOOK_SECRET", "wh-sint-secreto-bbbb2", "CENTRAL_TOKEN",
				"central-sint-token-cccc3", "ANTHROPIC_API_KEY", "sk-sint-dddd4444", "HC_NUMEROS_URL",
				"https://hc.example.com/ping/eeee5555", "X_API_KEY", "x-api-key-sint-ffff6666");
		String texto = String.join(" | ", env.values());
		String saida = mascara(env).mascarar(texto);
		for (String valor : env.values()) {
			assertThat(saida).doesNotContain(valor);
		}
		assertThat(saida).isEqualTo("*** | *** | *** | *** | *** | ***");
	}

	@Test
	void caa28_a_chave_do_asaas_e_o_token_do_webhook_viram_asteriscos_pelo_valor_e_pelo_cabecalho() {
		var env = ambiente("ASAAS_API_KEY", "$aact_hmlg_chave-sintetica-0001", "ASAAS_WEBHOOK_TOKEN", "token-sintetico-do-webhook-0002");
		String texto = "chave $aact_hmlg_chave-sintetica-0001 e token token-sintetico-do-webhook-0002 | access_token: outra-chave-sintetica-3333 | asaas-access-token=outro-token-4444";
		String saida = mascara(env).mascarar(texto);
		assertThat(saida).doesNotContain("chave-sintetica-0001").doesNotContain("token-sintetico-do-webhook-0002").doesNotContain("outra-chave-sintetica-3333")
				.doesNotContain("outro-token-4444");
		assertThat(MascaraDoRegistro.SUFIXOS_DE_SEGREDO).as("os dois nomes caem nos sufixos").contains("_API_KEY", "_TOKEN");
	}

	@Test
	void ca18_16_segredo_de_7_caracteres_nao_e_trocado_e_de_8_e() {
		assertThat(mascara(ambiente("JWT_SECRET", "1234567")).mascarar("a 1234567 b")).isEqualTo("a 1234567 b");
		assertThat(mascara(ambiente("JWT_SECRET", "12345678")).mascarar("a 12345678 b")).isEqualTo("a *** b");
	}

	@Test
	void ca18_16_segredo_vazio_ou_so_espacos_nao_apaga_o_texto() {
		String texto = "texto  com   espacos";
		assertThat(mascara(ambiente("ADMIN_PASSWORD", "", "CENTRAL_TOKEN", "        ")).mascarar(texto)).isEqualTo(texto);
	}

	@Test
	void ca18_16_segredo_que_contem_outro_sai_inteiro_na_ordem_do_maior_para_o_menor() {
		var env = ambiente("JWT_SECRET", "senha-longa", "ADMIN_PASSWORD", "senha-longa-12345");
		assertThat(mascara(env).mascarar("x senha-longa-12345 y")).isEqualTo("x *** y");
	}

	@Test
	void ca18_16_o_ambiente_e_relido_a_cada_chamada() {
		var env = ambiente();
		var m = mascara(env);
		assertThat(m.mascarar("abcdefgh-novo")).isEqualTo("abcdefgh-novo");
		env.put("ADMIN_PASSWORD", "abcdefgh-novo");
		assertThat(m.mascarar("abcdefgh-novo")).isEqualTo("***");
	}

	@Test
	void ca18_16_texto_nulo_ou_vazio_nao_explode() {
		var m = mascara(ambiente("JWT_SECRET", "jwt-sint-secreto-aaaa1"));
		assertThatCode(() -> m.mascarar("")).doesNotThrowAnyException();
		assertThat(m.mascarar("")).isEmpty();
	}

	// --- padroes ---

	@Test
	void ca18_16_authorization_apikey_e_webhook_mantem_o_nome_e_trocam_so_o_valor() {
		var m = mascara(ambiente());
		assertThat(m.mascarar("Authorization: Bearer x")).isEqualTo("Authorization: ***");
		assertThat(m.mascarar("{'apikey': 'x'}")).isEqualTo("{'apikey': '***'}");
		assertThat(m.mascarar("POST /webhook/evolution/i/x HTTP/1.1")).isEqualTo("POST /webhook/evolution/i/*** HTTP/1.1");
	}

	@Test
	void ca18_16_telefone_jid_e_texto_de_mensagem_ficam_como_vieram() {
		String texto = "msg de 5500000000010@s.whatsapp.net (+55 00 90000-0010): 'oi, tudo bem?' lid 100000000000001@lid";
		assertThat(mascara(ambiente("ADMIN_PASSWORD", "senha-sintetica-1")).mascarar(texto)).isEqualTo(texto);
	}

	@Test
	void ca18_16_padroes_nao_levam_tempo_quadratico() {
		var m = mascara(ambiente());
		long inicio = System.nanoTime();
		m.mascarar("Authorization:" + " ".repeat(300_000) + "x");
		m.mascarar("bearer ".repeat(50_000));
		m.mascarar("apikey=".repeat(50_000));
		m.mascarar("/webhook/evolution/" + "a/".repeat(50_000));
		assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(10));
	}

	// --- tokens de webhook dos numeros ---

	@Test
	void ca18_16_token_de_webhook_de_um_numero_e_trocado_por_valor_e_no_caminho() {
		numero("inst-qa-a");
		numero("inst-qa-b");
		var m = mascara(ambiente());
		m.recarregarTokens(jdbc);
		String a = TOKEN.apply("inst-qa-a");
		String b = TOKEN.apply("inst-qa-b");
		String saida = m
				.mascarar("solto " + a + " e " + b + "; POST /webhook/evolution/inst-qa-a/" + a + " e /webhook/evolution/nao-existe/TOKEN-QUALQUER-123");
		assertThat(saida).doesNotContain(a).doesNotContain(b).doesNotContain("TOKEN-QUALQUER-123");
		assertThat(saida).contains("/webhook/evolution/inst-qa-a/***").contains("inst-qa-a");
	}

	@Test
	void ca18_16_numero_novo_tem_o_token_mascarado_em_ate_60_segundos() {
		var m = mascara(ambiente());
		m.recarregarTokens(jdbc);
		numero("inst-qa-tardia");
		String token = TOKEN.apply("inst-qa-tardia");
		assertThat(m.mascarar("x " + token + " y")).as("ainda nao conhecido").contains(token);
		relogio.avancar(Duration.ofSeconds(59));
		assertThat(m.mascarar("x " + token + " y")).as("antes dos 60 s").contains(token);
		relogio.avancar(Duration.ofSeconds(2));
		assertThat(m.mascarar("x " + token + " y")).isEqualTo("x *** y");
	}

	@Test
	void ca18_16_falha_na_recarga_mantem_a_lista_anterior_e_nao_levanta() {
		numero("inst-qa-c");
		var m = mascara(ambiente());
		m.recarregarTokens(jdbc);
		var quebrado = JdbcClient.create(semBanco());
		assertThatCode(() -> m.recarregarTokens(quebrado)).doesNotThrowAnyException();
		assertThat(m.mascarar("x " + TOKEN.apply("inst-qa-c") + " y")).isEqualTo("x *** y");
	}

	@Test
	void ca18_16_recarga_sem_a_tabela_numero_nao_levanta() {
		assertThatCode(() -> mascara(ambiente()).recarregarTokens(JdbcClient.create(semBanco()))).doesNotThrowAnyException();
	}

	/** Um banco que não responde (porta fechada do loopback). */
	private static DriverManagerDataSource semBanco() {
		return new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:1/nao-existe", "u", "p");
	}

	@Test
	void ca18_16_constantes_do_python() {
		assertThat(MascaraDoRegistro.MINIMO_DO_SEGREDO).isEqualTo(8);
		assertThat(MascaraDoRegistro.RECARGA_DOS_TOKENS).isEqualTo(Duration.ofSeconds(60));
		assertThat(MascaraDoRegistro.SUFIXOS_DE_SEGREDO).containsExactly("_SECRET", "_PASSWORD", "_TOKEN", "_API_KEY", "_AUTH_VALOR");
		assertThat(MascaraDoRegistro.VARIAVEIS_SECRETAS).hasSize(16).contains("META_CHAVE_CIFRA", "HC_NUMEROS_URL", "CENTRAL_TOKEN", "JWT_SECRET",
				"RETOMADA_SUPRESSAO_SEGREDO");
	}
}
