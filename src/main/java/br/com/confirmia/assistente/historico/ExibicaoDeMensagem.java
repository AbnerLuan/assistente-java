package br.com.confirmia.assistente.historico;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * {@code agentes.para_exibicao} e o que ela usa (agentes.py:844-1015, sem as de escrita): como o painel mostra uma
 * mensagem gravada, sem o carimbo (a hora vem de {@code criado_em}), sem o cabeçalho de quem fala em grupo (vira
 * {@code autor}), sem o marcador (vira {@code tipo}) e sem o recuo que protege o histórico em grupo. As specs 12 e 14
 * usam de novo. Categorias Unicode e NFKD vêm do JDK: caractere atribuído depois do Unicode 15.1 pode divergir do Python.
 */
public final class ExibicaoDeMensagem {

	public record Exibicao(String tipo, @Nullable String autor, String texto) {
	}

	public record Blocos(String texto, boolean temImagem) {
	}

	private static final Map<String, String> MARCADORES = new LinkedHashMap<>();
	private static final List<String> DIAS_SEMANA = List.of("segunda-feira", "terça-feira", "quarta-feira", "quinta-feira",
			"sexta-feira", "sábado", "domingo");
	private static final String QUEBRAS = "\n\r\u000b\f\u001c\u001d\u001e\u0085  ";
	/** \d do Python é Unicode (categoria Nd): dígitos arábicos casam no carimbo gravado. */
	private static final Pattern CARIMBO_GRAVADO = Pattern
			.compile("\\[[^\\]\\n]*\\p{Nd}{2}/\\p{Nd}{2}/\\p{Nd}{4} \\p{Nd}{2}:\\p{Nd}{2}\\] ?");
	private static final Pattern CABECALHO_GRAVADO = Pattern.compile("\\(…(?:[0-9]{4}|\\?{4})\\) ([^:\\n]*): ?");
	/** Só o formato exato de carimbo_agora(); a data e a hora ainda são conferidas (strptime). */
	private static final Pattern CARIMBO_DIGITADO = Pattern.compile("\\[(?:" + String.join("|", DIAS_SEMANA)
			+ "), ([0-9]{2})/([0-9]{2})/([0-9]{4}) ([0-9]{2}):([0-9]{2})\\]"
			+ "(?: ?\\(…(?:[0-9]{4}|\\?{4})\\) [^:\\n\\[\\]()]*:)?");

	static {
		MARCADORES.put("imagem", "[imagem]");
		MARCADORES.put("audio", "[áudio]");
		MARCADORES.put("midia", "[mídia]");
	}

	private ExibicaoDeMensagem() {
	}

	/** Conteúdo migrado do histórico antigo pode ser a lista de blocos da API, gravada por json.dumps; só vale o que volta byte a byte. */
	public static Optional<Blocos> textoDosBlocos(String conteudo) {
		if (!conteudo.startsWith("[{")) {
			return Optional.empty();
		}
		Object lido;
		try {
			lido = JsonDoPythonLido.ler(conteudo);
		}
		catch (JsonDoPythonLido.JsonInvalido invalido) {
			return Optional.empty();
		}
		if (!(lido instanceof List<?> blocos) || blocos.isEmpty()) {
			return Optional.empty();
		}
		var textos = new ArrayList<String>();
		boolean imagem = false;
		for (Object b : blocos) {
			if (!(b instanceof Map<?, ?> bloco) || !(bloco.get("type") instanceof String tipo)) {
				return Optional.empty();
			}
			if (tipo.equals("text")) {
				if (!(bloco.get("text") instanceof String texto)) {
					return Optional.empty();
				}
				textos.add(texto);
			}
			else if (tipo.equals("image")) {
				if (!(bloco.get("source") instanceof Map<?, ?>)) {
					return Optional.empty();
				}
				imagem = true;
			}
		}
		String junto = String.join("\n", textos);
		boolean gravado = conteudo.equals(JsonDoPythonLido.dumps(lido, false)) || conteudo.equals(JsonDoPythonLido.dumps(lido, true));
		// texto.encode("utf-8"): surrogate solto não vira texto
		if (!gravado || PythonTexto.temSurrogateSolto(junto)) {
			return Optional.empty();
		}
		return Optional.of(new Blocos(junto, imagem));
	}

	/** O marcador que a lista mostra para o tipo ({@code [imagem]}, {@code [áudio]}, {@code [mídia]}), ou null. */
	public static @Nullable String marcadorDe(String tipo) {
		return MARCADORES.get(tipo);
	}

	public static boolean comecaPorMarcador(String texto) {
		return MARCADORES.values().stream().anyMatch(m -> marcadorNoInicio(texto, m));
	}

	private static boolean marcadorNoInicio(String texto, String marcador) {
		return texto.startsWith(marcador)
				&& (texto.length() == marcador.length() || texto.charAt(marcador.length()) == ' ' || texto.charAt(marcador.length()) == '\n');
	}

	public static Exibicao paraExibicao(String conteudo, String papel, boolean grupo, boolean migrada) {
		String tipo = "texto";
		@Nullable
		String autor = null;
		String texto = conteudo;
		Optional<Blocos> blocos = migrada || papel.equals("user") ? textoDosBlocos(conteudo) : Optional.empty();
		if (blocos.isPresent()) {
			texto = blocos.get().texto();
			tipo = blocos.get().temImagem() ? "imagem" : tipo;
		}
		if (papel.equals("user")) {
			Matcher carimbo = CARIMBO_GRAVADO.matcher(texto);
			if (carimbo.lookingAt()) {
				texto = texto.substring(carimbo.end());
			}
			// Em conversa individual não há cabeçalho: um "(…1234) Nome:" digitado é texto
			Matcher cabecalho = CABECALHO_GRAVADO.matcher(texto);
			if (grupo && cabecalho.lookingAt()) {
				String nome = PythonTexto.strip(cabecalho.group(1));
				autor = nome.isEmpty() ? null : nome;
				texto = texto.substring(cabecalho.end());
			}
		}
		if (papel.equals("user") || papel.equals("atendente")) {
			String marcado = null;
			for (var marcador : MARCADORES.entrySet()) {
				if (marcadorNoInicio(texto, marcador.getValue())) {
					tipo = marcador.getKey();
					marcado = desescaparDigitado(semEspacosNoInicio(texto.substring(marcador.getValue().length())), false);
					break;
				}
			}
			texto = marcado != null ? marcado : desescaparDigitado(texto, true);
		}
		if (grupo) {
			String[] linhas = texto.split("\n", -1);
			for (int k = 0; k < linhas.length; k++) {
				linhas[k] = linhas[k].startsWith("  ") ? linhas[k].substring(2) : linhas[k];
			}
			texto = String.join("\n", linhas);
		}
		return new Exibicao(tipo, autor, texto);
	}

	private static String semEspacosNoInicio(String texto) {
		int k = 0;
		while (k < texto.length() && texto.charAt(k) == ' ') {
			k++;
		}
		return texto.substring(k);
	}

	/**
	 * {@code escapar_digitado} (agentes.py:918-921): toda linha digitada que começa por "\\" ou por um sinal de abrir ganha uma "\\"
	 * a mais antes desse primeiro caractere visível. {@code primeira=false}: legenda ou transcrição gravada depois do marcador,
	 * cuja 1ª linha já começa por ele; as outras ficariam na margem em conversa individual.
	 */
	public static String escaparDigitado(String texto, boolean primeira) {
		var saida = new StringBuilder(texto.length() + 16);
		int inicio = 0;
		int numero = 0;
		for (int k = 0; k <= texto.length(); k++) {
			if (k == texto.length() || QUEBRAS.indexOf(texto.charAt(k)) >= 0) {
				String linha = texto.substring(inicio, k);
				saida.append(numero > 0 || primeira ? escaparLinha(linha) : linha);
				if (k < texto.length()) {
					saida.append(texto.charAt(k));
				}
				inicio = k + 1;
				numero++;
			}
		}
		return saida.toString();
	}

	private static String escaparLinha(String linha) {
		int i = primeiroVisivel(linha, true);
		return i < 0 || !pedeBarra(linha.codePointAt(i)) ? linha : linha.substring(0, i) + "\\" + linha.substring(i);
	}

	/** {@code primeira=false}: legenda ou transcrição gravada depois do marcador, cuja 1ª linha já começa por ele. */
	public static String desescaparDigitado(String texto, boolean primeira) {
		var saida = new StringBuilder(texto.length());
		int inicio = 0;
		int numero = 0;
		for (int k = 0; k <= texto.length(); k++) {
			if (k == texto.length() || QUEBRAS.indexOf(texto.charAt(k)) >= 0) {
				String linha = texto.substring(inicio, k);
				saida.append(numero > 0 || primeira ? desescaparLinha(linha) : linha);
				if (k < texto.length()) {
					saida.append(texto.charAt(k));
				}
				inicio = k + 1;
				numero++;
			}
		}
		return saida.toString();
	}

	/**
	 * Linha não escapada nunca começa por "\" seguida de um sinal que pede barra: tirar essa barra devolve exatamente o
	 * digitado. Os invisíveis entre as duas aceitam a barra gravada pela versão anterior; "\oi" continua "\oi".
	 */
	private static String desescaparLinha(String linha) {
		int i = primeiroVisivel(linha, true);
		if (i < 0 || linha.charAt(i) != '\\') {
			return linha;
		}
		String resto = linha.substring(i + 1);
		int j = primeiroVisivel(resto, false);
		return j >= 0 && pedeBarra(resto.codePointAt(j)) ? linha.substring(0, i) + resto : linha;
	}

	/** Categorias Cc, Cf, Mn, Me, Zs, Zl e Zp (e os preenchimentos invisíveis do WhatsApp) não contam como visíveis. */
	private static boolean ignoradoNoInicio(int c) {
		int tipo = Character.getType(c);
		return tipo == Character.CONTROL || tipo == Character.FORMAT || tipo == Character.NON_SPACING_MARK
				|| tipo == Character.ENCLOSING_MARK || tipo == Character.SPACE_SEPARATOR || tipo == Character.LINE_SEPARATOR
				|| tipo == Character.PARAGRAPH_SEPARATOR || Jids.PREENCHIMENTOS_INVISIVEIS.indexOf(c) >= 0;
	}

	private static int primeiroVisivel(String linha, boolean depoisDeCarimbo) {
		int i = 0;
		while (i < linha.length()) {
			int c = linha.codePointAt(i);
			if (ignoradoNoInicio(c)) {
				i += Character.charCount(c);
				continue;
			}
			int fim = depoisDeCarimbo ? fimDoCarimboDigitado(linha, i) : -1;
			if (fim < 0) {
				return i;
			}
			i = fim;
		}
		return -1;
	}

	/** O fim do carimbo digitado em {@code i}, ou -1 se não há um com data e hora válidas. */
	private static int fimDoCarimboDigitado(String linha, int i) {
		if (linha.charAt(i) != '[') {
			return -1;
		}
		Matcher m = CARIMBO_DIGITADO.matcher(linha).region(i, linha.length());
		if (!m.lookingAt()) {
			return -1;
		}
		int ano = Integer.parseInt(m.group(3));
		int mes = Integer.parseInt(m.group(2));
		int hora = Integer.parseInt(m.group(4));
		int minuto = Integer.parseInt(m.group(5));
		try {
			LocalDate.of(ano, mes, Integer.parseInt(m.group(1)));
		}
		catch (DateTimeException invalida) {
			return -1;
		}
		return ano >= 1 && hora < 24 && minuto < 60 ? m.end() : -1;
	}

	private static boolean pedeBarra(int c) {
		String decomposto = Normalizer.normalize(new String(Character.toChars(c)), Normalizer.Form.NFKD);
		int primeiro = decomposto.codePointAt(0);
		return primeiro == '\\' || Character.getType(primeiro) == Character.START_PUNCTUATION;
	}
}
