package br.com.confirmia.assistente.logs;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.jdbc.core.simple.JdbcClient;

import br.com.confirmia.assistente.base.tempo.Monotonico;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * O mascarar_segredos do Python (registro_logs.py:45-104, spec 18b D6): troca por {@code ***} o valor dos segredos do ambiente, os
 * tokens de webhook dos números e o valor dos cabeçalhos Authorization, apikey e Bearer. Telefone, jid e texto de mensagem ficam como
 * vieram. No {@code nucleo} para a assistente técnica (spec 17) reusar.
 */
public class MascaraDoRegistro {

	public static final List<String> VARIAVEIS_SECRETAS = List.of("WEBHOOK_SECRET", "EVOLUTION_KEY", "AUTHENTICATION_API_KEY",
			"ANTHROPIC_API_KEY", "ADMIN_PASSWORD", "JWT_SECRET", "PAINEL_MASTER_SECRET", "CENTRAL_TOKEN",
			"ATENDIMENTO_LLM_AUTH_VALOR", "ATENDIMENTO_GATEWAY_CLIENT_SECRET", "ATENDIMENTO_GATEWAY_CHAVE",
			"ATENDIMENTO_GATEWAY_RETORNO_TOKEN", "POSTGRES_PASSWORD", "HC_NUMEROS_URL", "RETOMADA_SUPRESSAO_SEGREDO");
	// ASAAS_API_KEY e ASAAS_WEBHOOK_TOKEN (spec A) caem nos sufixos _API_KEY e _TOKEN abaixo: não precisam de nome aqui (a lista acima é a do Python)
	public static final List<String> SUFIXOS_DE_SEGREDO = List.of("_SECRET", "_PASSWORD", "_TOKEN", "_API_KEY", "_AUTH_VALOR");
	/** Só troca por valor o que tem pelo menos isto: um segredo curto casaria com texto comum. */
	public static final int MINIMO_DO_SEGREDO = 8;
	public static final Duration RECARGA_DOS_TOKENS = Duration.ofSeconds(60);

	private static final String MASCARA = "***";
	private static final String VALOR = "[^\\s,;\"'}\\]]+";
	// Unicode como o re do Python: \s, \b e o (?i) das letras. O nome fica (grupo 1) e só o valor é trocado
	private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS;
	private static final List<Pattern> PADROES = List.of(
			Pattern.compile("(\\bauthorization[\"']?\\s*[:=]\\s*[\"']?)(?:(?:bearer|basic)\\s+)?" + VALOR, FLAGS),
			Pattern.compile("(\\bapikey[\"']?\\s*[:=]\\s*[\"']?)" + VALOR, FLAGS),
			// Spec A (A2, A3): o cabeçalho da chave do Asaas e o do token do webhook dele
			Pattern.compile("(\\b(?:asaas-access-token|access_token)[\"']?\\s*[:=]\\s*[\"']?)" + VALOR, FLAGS),
			Pattern.compile("(\\bbearer\\s+)" + VALOR, FLAGS),
			Pattern.compile("(/webhook/evolution/[^/?#\\s]+/)[^/?#\\s\"']+"));

	private final Map<String, String> ambiente;
	private final Function<String, String> tokenDaInstancia;
	private final Monotonico monotonico;
	private volatile List<String> tokensDosNumeros = List.of();
	private volatile JdbcClient ultimoBanco;
	private volatile long proximaRecarga;

	/**
	 * @param ambiente lido a cada chamada de {@link #mascarar} (em produção, System.getenv())
	 * @param tokenDaInstancia o token HMAC do webhook de uma instância
	 * @param monotonico o relógio da recarga de 60 s dos tokens dos números
	 */
	public MascaraDoRegistro(Map<String, String> ambiente, Function<String, String> tokenDaInstancia, Monotonico monotonico) {
		this.ambiente = ambiente;
		this.tokenDaInstancia = tokenDaInstancia;
		this.monotonico = monotonico;
	}

	/** Os valores de segredo que valem agora, do maior para o menor (um que contém outro sai inteiro). */
	public List<String> segredosPorValor() {
		var valores = new HashSet<String>();
		for (String nome : VARIAVEIS_SECRETAS) {
			valores.add(ambiente.getOrDefault(nome, ""));
		}
		for (var variavel : ambiente.entrySet()) {
			String nome = variavel.getKey().toUpperCase(Locale.ROOT);
			if (variavel.getValue() != null && SUFIXOS_DE_SEGREDO.stream().anyMatch(nome::endsWith)) {
				valores.add(variavel.getValue());
			}
		}
		// O código usa vários destes valores com strip: espaço ou CR no .env não pode furar a troca
		Set<String> comStrip = new HashSet<>(valores);
		valores.forEach(v -> comStrip.add(PythonTexto.strip(v)));
		comStrip.addAll(tokensDosNumeros);
		var lista = new ArrayList<>(comStrip.stream().filter(v -> PythonTexto.tamanho(v) >= MINIMO_DO_SEGREDO).toList());
		lista.sort(Comparator.comparingInt(PythonTexto::tamanho).reversed());
		return lista;
	}

	public String mascarar(String texto) {
		recarregarSeVenceu();
		for (String valor : segredosPorValor()) {
			if (texto.contains(valor)) {
				texto = texto.replace(valor, MASCARA);
			}
		}
		for (Pattern padrao : PADROES) {
			texto = padrao.matcher(texto).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + MASCARA));
		}
		return texto;
	}

	/** A recarga de 60 s roda aqui dentro, sem thread própria: quem loga paga a consulta, e só uma thread por vez. */
	private void recarregarSeVenceu() {
		JdbcClient banco = ultimoBanco;
		if (banco != null && monotonico.nanos() >= proximaRecarga) {
			synchronized (this) {
				if (monotonico.nanos() >= proximaRecarga) {
					recarregarTokens(banco);
				}
			}
		}
	}

	/**
	 * Recarrega os tokens de webhook dos números de <b>todos</b> os clientes, pela função {@code instancias_do_webhook()} da V7 ({@code SECURITY DEFINER}:
	 * a tabela {@code numero} só mostra o cliente da conexão); um token de outro cliente num log seria segredo exposto (garantia 4, spec F3 D5). Falha
	 * mantém a lista anterior.
	 */
	public void recarregarTokens(JdbcClient jdbc) {
		ultimoBanco = jdbc;
		proximaRecarga = monotonico.nanos() + RECARGA_DOS_TOKENS.toNanos();
		try {
			var instancias = jdbc.sql("SELECT instancias_do_webhook()").query(String.class).list();
			tokensDosNumeros = instancias.stream().filter(i -> i != null && !i.isEmpty()).map(tokenDaInstancia).toList();
		}
		catch (RuntimeException tabelaSemMigrar) {
			// a próxima recarga tenta de novo
		}
	}
}
