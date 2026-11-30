package br.com.confirmia.assistente.logs;

import java.math.BigInteger;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;

/**
 * Os parâmetros de GET /api/logs com os limites do contrato do Python. Valor ruim é 422 sem eco do valor.
 * Como no FastAPI, parâmetro repetido vale o último e parâmetro desconhecido é ignorado.
 */
public record ParametrosDeLogs(String nivel, String origem, String busca, String desde, String ate, Long antesDe,
		int limite, boolean auto, @Nullable Long clienteId) {

	/** Os parâmetros de consulta que a rota lê (o teste de contrato confere com o OpenAPI do Python). */
	static final List<String> NOMES = List.of("nivel", "origem", "busca", "desde", "ate", "antes_de", "limite", "auto");
	static final Pattern ORIGEM = Pattern.compile("[A-Za-z0-9_.\\-]+");
	static final long MAIOR_INTEGER_SQLITE = Long.MAX_VALUE;
	private static final List<String> NIVEIS = List.of("INFO", "WARNING", "ERROR");
	private static final Set<String> VERDADEIROS = Set.of("1", "on", "t", "true", "y", "yes");
	private static final Set<String> FALSOS = Set.of("0", "off", "f", "false", "n", "no");
	private static final Pattern INTEIRO = Pattern.compile("[+-]?[0-9]+");

	/** Os mesmos parâmetros restritos a um cliente (o da sessão de acesso, ou o {id} da rota da equipe); nulo = sem restrição. */
	ParametrosDeLogs comCliente(@Nullable Long cliente) {
		return new ParametrosDeLogs(nivel, origem, busca, desde, ate, antesDe, limite, auto, cliente);
	}

	static ParametrosDeLogs de(HttpServletRequest request) {
		String nivel = ultimo(request, "nivel");
		if (nivel == null) {
			nivel = "INFO";
		}
		if (!NIVEIS.contains(nivel)) {
			throw invalido();
		}
		String origem = ultimo(request, "origem");
		if (origem != null && (tamanho(origem) > 200 || !ORIGEM.matcher(origem).matches())) {
			throw invalido();
		}
		String busca = ultimo(request, "busca");
		if (busca != null && tamanho(busca) > 200) {
			throw invalido();
		}
		String desde = ultimo(request, "desde");
		String ate = ultimo(request, "ate");
		if ((desde != null && tamanho(desde) > 40) || (ate != null && tamanho(ate) > 40)) {
			throw invalido();
		}
		String antesBruto = ultimo(request, "antes_de");
		Long antesDe = antesBruto == null ? null : inteiro(antesBruto, 1, MAIOR_INTEGER_SQLITE);
		String limiteBruto = ultimo(request, "limite");
		int limite = limiteBruto == null ? 200 : (int) inteiro(limiteBruto, 1, 500);
		String autoBruto = ultimo(request, "auto");
		boolean auto = false;
		if (autoBruto != null) {
			String chave = autoBruto.strip().toLowerCase();
			if (VERDADEIROS.contains(chave)) {
				auto = true;
			}
			else if (!FALSOS.contains(chave)) {
				throw invalido();
			}
		}
		// O cliente nunca vem do pedido (CAF2.19): quem decide é o controlador, pelo cliente do contexto ou pelo {id} da rota da equipe
		return new ParametrosDeLogs(nivel, origem, busca, desde, ate, antesDe, limite, auto, null);
	}

	private static String ultimo(HttpServletRequest request, String nome) {
		String[] valores = request.getParameterValues(nome);
		return valores == null || valores.length == 0 ? null : valores[valores.length - 1];
	}

	// Em caracteres (pontos de código), como o len() do Python
	private static int tamanho(String texto) {
		return texto.codePointCount(0, texto.length());
	}

	private static long inteiro(String bruto, long minimo, long maximo) {
		String texto = bruto.strip();
		if (!INTEIRO.matcher(texto).matches()) {
			throw invalido();
		}
		BigInteger valor = new BigInteger(texto);
		if (valor.compareTo(BigInteger.valueOf(minimo)) < 0 || valor.compareTo(BigInteger.valueOf(maximo)) > 0) {
			throw invalido();
		}
		return valor.longValue();
	}

	private static ErroHttp invalido() {
		return new ErroHttp(422, "parametro_invalido");
	}
}
