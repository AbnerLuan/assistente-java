package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.atendimento.EscolhaDoProvedor.ErroConfiguracao;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.rede.UrlDoPython;

/**
 * A leitura e a conferência das variáveis da empresa (D3): {@code endpoint.ler_url} (endpoint.py:48-91) e o {@code ler_config} do
 * gateway (gateway.py:135-196), na ordem do import do Python (URL do v1, concorrência, modo e variáveis do gateway). A mensagem de erro
 * só leva nomes de variável, nunca o valor lido.
 */
public final class LeituraDaConfigDaEmpresa {

	static final String VAR_MODO = "ATENDIMENTO_LLM_MODO";
	static final String VAR_URL = "ATENDIMENTO_GATEWAY_URL";
	static final String VAR_CLIENT_ID = "ATENDIMENTO_GATEWAY_CLIENT_ID";
	static final String VAR_CLIENT_SECRET = "ATENDIMENTO_GATEWAY_CLIENT_SECRET";
	static final String VAR_CHAVE = "ATENDIMENTO_GATEWAY_CHAVE";
	static final String VAR_RETORNO_TOKEN = "ATENDIMENTO_GATEWAY_RETORNO_TOKEN";
	static final String VAR_URL_PUBLICA = "ATENDIMENTO_URL_PUBLICA";
	private static final List<String> OBRIGATORIAS = List.of(VAR_URL, VAR_CLIENT_ID, VAR_CLIENT_SECRET, VAR_CHAVE, VAR_RETORNO_TOKEN,
			VAR_URL_PUBLICA);
	private static final String PREFIXO_GATEWAY = "ATENDIMENTO_GATEWAY_";
	static final int TAMANHO_CHAVE = 32;
	private static final Pattern TOKEN_RETORNO = Pattern.compile("[A-Za-z0-9_-]{32,}");

	private LeituraDaConfigDaEmpresa() {
	}

	/** O {@code urlsplit}: o netloc, o caminho e o que o {@code hostname} e o {@code port} dizem. */
	record Partes(String esquema, String netloc, String caminho, String host, boolean portaValida) {
	}

	/** O {@code urlsplit} do Python 3.13 no que a empresa usa; {@link IllegalArgumentException} onde ele levanta ValueError. */
	static Partes partir(String original) {
		int inicio = 0;
		while (inicio < original.length() && original.charAt(inicio) <= 0x20) {
			inicio++;
		}
		String url = original.substring(inicio).replace("\t", "").replace("\r", "").replace("\n", "");
		String esquema = "";
		int doisPontos = url.indexOf(':');
		if (doisPontos > 0 && ehLetra(url.charAt(0)) && url.substring(0, doisPontos).chars().allMatch(LeituraDaConfigDaEmpresa::doEsquema)) {
			esquema = url.substring(0, doisPontos).toLowerCase(java.util.Locale.ROOT);
			url = url.substring(doisPontos + 1);
		}
		String netloc = "";
		if (url.startsWith("//")) {
			int fim = url.length();
			for (char delimitador : new char[]{'/', '?', '#'}) {
				int pos = url.indexOf(delimitador, 2);
				if (pos >= 0 && pos < fim) {
					fim = pos;
				}
			}
			netloc = url.substring(2, fim);
			url = url.substring(fim);
		}
		int fragmento = url.indexOf('#');
		if (fragmento >= 0) {
			url = url.substring(0, fragmento);
		}
		int consulta = url.indexOf('?');
		if (consulta >= 0) {
			url = url.substring(0, consulta);
		}
		String host;
		boolean portaValida = true;
		try {
			host = UrlDoPython.dividir(original).host();
		}
		catch (IllegalArgumentException erro) {
			if (erro.getMessage() == null || !erro.getMessage().startsWith("Port")) {
				throw erro;
			}
			// o hostname vale mesmo com a porta inválida; só o .port levanta
			portaValida = false;
			String info = netloc.substring(netloc.lastIndexOf('@') + 1);
			int abre = info.indexOf('[');
			String nome;
			if (abre >= 0) {
				String resto = info.substring(abre + 1);
				int fecha = resto.indexOf(']');
				nome = fecha >= 0 ? resto.substring(0, fecha) : resto;
			}
			else {
				int dp = info.indexOf(':');
				nome = dp >= 0 ? info.substring(0, dp) : info;
			}
			host = nome.isEmpty() ? null : nome.toLowerCase(java.util.Locale.ROOT);
		}
		return new Partes(esquema, netloc, url, host, portaValida);
	}

	private static boolean ehLetra(char c) {
		return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
	}

	private static boolean doEsquema(int c) {
		return ehLetra((char) c) || (c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.';
	}

	/** {@code endpoint.ler_url}: a base sem a barra final; "" = não configurado; aceita null. */
	public static String lerUrl(String bruto) {
		String valor = PythonTexto.strip(bruto == null ? "" : bruto);
		if (valor.isEmpty()) {
			return "";
		}
		Partes partes;
		String host;
		try {
			partes = partir(valor);
			host = partes.host();
		}
		catch (IllegalArgumentException invalida) {
			partes = null;
			host = null;
		}
		String minusculo = valor.toLowerCase(java.util.Locale.ROOT);
		if (!(minusculo.startsWith("https://") || minusculo.startsWith("http://")) || host == null || host.isEmpty()) {
			throw new ErroConfiguracao("ATENDIMENTO_LLM_URL precisa começar com https:// ou http:// e ter o endereço do endpoint da empresa "
					+ "(ou ficar vazia, com o endpoint desligado)");
		}
		if (!partes.portaValida() || contar(partes.netloc(), '@') > 1 || partes.caminho().indexOf('@') >= 0) {
			throw new ErroConfiguracao("ATENDIMENTO_LLM_URL tem '@' sem codificar depois do host ou mais de um '@' antes dele, caractere "
					+ "reservado sem codificar no usuário ou na senha, ou uma porta inválida: '@' só pode separar a credencial do host; "
					+ "codifique com % o '@' que fizer parte do endereço ou da credencial (vira %40) e, no usuário e na senha, também "
					+ "'/' (%2F), '?' (%3F) e '#' (%23)");
		}
		if (valor.indexOf('?') >= 0 || valor.indexOf('#') >= 0) {
			throw new ErroConfiguracao("ATENDIMENTO_LLM_URL deve ser só a base do endpoint (esquema, host, porta opcional e caminho), sem "
					+ "'?' nem '#': a credencial vai em ATENDIMENTO_LLM_AUTH_CABECALHO e ATENDIMENTO_LLM_AUTH_VALOR (se o '?', o '#' ou "
					+ "um '@' depois deles for da credencial embutida, codifique com %: %3F, %23 e %40)");
		}
		int fim = valor.length();
		while (fim > 0 && valor.charAt(fim - 1) == '/') {
			fim--;
		}
		return valor.substring(0, fim);
	}

	private static int contar(String texto, char c) {
		return (int) texto.chars().filter(x -> x == c).count();
	}

	/** O host para o log ("-" sem URL, "?" se ilegível); nunca levanta. */
	public static String host(String urlBase) {
		if (urlBase == null || urlBase.isEmpty()) {
			return "-";
		}
		try {
			String host = partir(urlBase).host();
			return host == null || host.isEmpty() ? "?" : host;
		}
		catch (IllegalArgumentException ilegivel) {
			return "?";
		}
	}

	private static String valor(Map<String, String> ambiente, String nome) {
		String v = ambiente.get(nome);
		return PythonTexto.strip(v == null ? "" : v);
	}

	private static ErroConfiguracao erro(String texto) {
		return new ErroConfiguracao(texto);
	}

	/** Ordem da D3: ATENDIMENTO_LLM_URL, CONCORRENCIA, MODO e ATENDIMENTO_GATEWAY_*. */
	public static ConfigDaEmpresa ler(Map<String, String> ambiente) {
		String urlLlm = lerUrl(ambiente.get("ATENDIMENTO_LLM_URL"));
		String cabecalho = valor(ambiente, "ATENDIMENTO_LLM_AUTH_CABECALHO");
		String authValor = valor(ambiente, "ATENDIMENTO_LLM_AUTH_VALOR");
		int concorrencia = ProvedorDoAtendimento.lerConcorrencia(ambiente.get("ATENDIMENTO_LLM_CONCORRENCIA"),
				"gateway".equals(valor(ambiente, VAR_MODO)));
		String modo = valor(ambiente, VAR_MODO);
		modo = modo.isEmpty() ? ConfigDaEmpresa.SINCRONO : modo;
		if (!ConfigDaEmpresa.SINCRONO.equals(modo) && !ConfigDaEmpresa.GATEWAY.equals(modo)) {
			throw erro(VAR_MODO + " precisa ser sincrono ou gateway (ou ficar vazia, que é sincrono)");
		}
		String cab = cabecalho.isEmpty() ? "Authorization" : cabecalho;
		if (ConfigDaEmpresa.SINCRONO.equals(modo)) {
			var sobrando = new ArrayList<String>();
			for (String nome : ambiente.keySet()) {
				if (nome.startsWith(PREFIXO_GATEWAY) && !valor(ambiente, nome).isEmpty()) {
					sobrando.add(nome);
				}
			}
			if (!sobrando.isEmpty()) {
				Collections.sort(sobrando);
				throw erro(String.join(", ", sobrando) + " só vale(m) com " + VAR_MODO + "=gateway: apague ou ligue o modo gateway");
			}
			return new ConfigDaEmpresa(modo, urlLlm, cab, authValor, concorrencia, "", "", "", new byte[0], "", "", "");
		}
		if ("nuvem".equals(valor(ambiente, "ATENDIMENTO_PROVEDOR"))) {
			throw erro(VAR_MODO + "=gateway é do provedor empresa: não combina com ATENDIMENTO_PROVEDOR=nuvem");
		}
		var doV1 = new ArrayList<String>();
		for (String nome : List.of("ATENDIMENTO_LLM_URL", "ATENDIMENTO_LLM_AUTH_VALOR")) {
			if (!valor(ambiente, nome).isEmpty()) {
				doV1.add(nome);
			}
		}
		if (!doV1.isEmpty()) {
			throw erro(VAR_MODO + "=gateway não usa " + String.join(" nem ", doV1) + ": apague do .env do atendimento");
		}
		var faltando = new ArrayList<String>();
		for (String nome : OBRIGATORIAS) {
			if (valor(ambiente, nome).isEmpty()) {
				faltando.add(nome);
			}
		}
		if (!faltando.isEmpty()) {
			throw erro(VAR_MODO + "=gateway precisa de " + String.join(", ", faltando));
		}
		String url = lerEndereco(valor(ambiente, VAR_URL), VAR_URL, true);
		String urlPublica = lerEndereco(valor(ambiente, VAR_URL_PUBLICA), VAR_URL_PUBLICA, false);
		String chaveB64 = valor(ambiente, VAR_CHAVE);
		byte[] chave = lerChave(chaveB64);
		String token = valor(ambiente, VAR_RETORNO_TOKEN);
		if (!TOKEN_RETORNO.matcher(token).matches()) {
			throw erro(VAR_RETORNO_TOKEN + " precisa ter 32 caracteres ou mais, só letras, dígitos, '_' e '-'");
		}
		if (token.equals(valor(ambiente, "WEBHOOK_SECRET")) || token.equals(valor(ambiente, VAR_CLIENT_SECRET))) {
			throw erro(VAR_RETORNO_TOKEN + " precisa ser diferente do WEBHOOK_SECRET e do " + VAR_CLIENT_SECRET);
		}
		return new ConfigDaEmpresa(modo, "", cab, "", concorrencia, url, valor(ambiente, VAR_CLIENT_ID), valor(ambiente, VAR_CLIENT_SECRET),
				chave, chaveB64, token, urlPublica);
	}

	/** https://, com host, sem credencial, query, fragmento nem espaço; sem caminho se {@code comCaminho} é false. Sem a barra final. */
	private static String lerEndereco(String valor, String nome, boolean comCaminho) {
		boolean valida;
		try {
			Partes p = partir(valor);
			valida = p.portaValida() && "https".equals(p.esquema()) && p.host() != null && !p.host().isEmpty() && valor.indexOf('@') < 0
					&& valor.indexOf('?') < 0 && valor.indexOf('#') < 0 && valor.codePoints().noneMatch(c -> PythonTexto.espaco(c) || c < 32)
					&& (comCaminho || p.caminho().isEmpty() || "/".equals(p.caminho()));
		}
		catch (IllegalArgumentException invalida) {
			valida = false;
		}
		if (!valida) {
			String regra = comCaminho ? "a base do gateway (esquema, host e caminho)" : "só o endereço, sem caminho";
			throw erro(nome + " precisa começar com https://, ter o host e ser " + regra + ", sem usuário, senha, '?' nem '#'");
		}
		int fim = valor.length();
		while (fim > 0 && valor.charAt(fim - 1) == '/') {
			fim--;
		}
		return valor.substring(0, fim);
	}

	private static byte[] lerChave(String valor) {
		byte[] chave = CifraDoGateway.base64Estrito(valor);
		if (chave == null || chave.length != TAMANHO_CHAVE) {
			throw erro(VAR_CHAVE + " precisa ser o Base64 padrão de exatamente " + TAMANHO_CHAVE + " bytes");
		}
		return chave;
	}
}
