package br.com.confirmia.assistente.base.texto;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * As seções guiadas da base de conhecimento do número (spec I, I4, D8). A base continua um texto só ({@code atendimento_config.ia_base}, o que vai no bloco
 * {@code <base_de_conhecimento>}): cada seção é um título {@code ## Nome} seguido do texto, sempre na ordem de {@link Secao}. Texto antes do primeiro título conhecido, ou sob
 * um título que não é de nenhuma seção, fica na seção em que está (o que vem antes de tudo conta como "Outras informações"): nada que a pessoa escreveu se perde ao reler.
 */
public final class SecoesDaBase {

	/** As seções, na ordem em que entram na base; o título é o que a pessoa vê e o que se grava. */
	public enum Secao {
		SERVICOS("Serviços e preços"), PERGUNTAS("Perguntas frequentes"), ENDERECO("Endereço e como chegar"), PAGAMENTO("Formas de pagamento"),
		OUTRAS("Outras informações");

		private final String titulo;

		Secao(String titulo) {
			this.titulo = titulo;
		}

		public String titulo() {
			return titulo;
		}
	}

	/** Os títulos do modelo do nicho (e de antes) que valem como a seção. */
	private static final Map<String, Secao> APELIDOS = Map.of("serviços e preços (a partir de)", Secao.SERVICOS, "endereço e horário", Secao.ENDERECO);
	/** Um texto a escrever, como {@code [A JU ESCREVE]} (o mesmo que a aplicação do modelo recusa): a seção com ele ainda não foi preenchida. */
	private static final Pattern MARCADOR = Pattern.compile("\\[[^\\[\\]]{1,80}\\]");
	private static final Pattern TITULO = Pattern.compile("^##[ \\t]+(.+?)[ \\t]*$");

	private SecoesDaBase() {
	}

	/** As seções do texto da base, todas presentes (vazias quando não há). */
	public static Map<Secao, String> ler(@Nullable String base) {
		var partes = new EnumMap<Secao, StringBuilder>(Secao.class);
		for (Secao s : Secao.values()) {
			partes.put(s, new StringBuilder());
		}
		var vazio = new StringBuilder();
		Secao atual = Secao.OUTRAS;
		if (base != null) {
			for (String linha : base.replace("\r\n", "\n").split("\n", -1)) {
				Secao titulo = tituloDe(linha);
				if (titulo != null) {
					atual = titulo;
					continue;
				}
				partes.getOrDefault(atual, vazio).append(linha).append('\n');
			}
		}
		var saida = new LinkedHashMap<Secao, String>();
		for (Secao s : Secao.values()) {
			saida.put(s, partes.getOrDefault(s, vazio).toString().strip());
		}
		return saida;
	}

	private static @Nullable Secao tituloDe(String linha) {
		var m = TITULO.matcher(linha);
		if (!m.matches()) {
			return null;
		}
		String nome = m.group(1).toLowerCase(Locale.ROOT);
		for (Secao s : Secao.values()) {
			if (s.titulo().toLowerCase(Locale.ROOT).equals(nome)) {
				return s;
			}
		}
		return APELIDOS.get(nome);
	}

	/** O texto da base: as seções não vazias, na ordem, cada uma com o título. */
	public static String compor(Map<Secao, String> secoes) {
		var blocos = new java.util.ArrayList<String>();
		for (Secao s : Secao.values()) {
			String texto = secoes.getOrDefault(s, "").strip();
			if (!texto.isEmpty()) {
				blocos.add("## " + s.titulo() + "\n" + texto);
			}
		}
		return String.join("\n\n", blocos);
	}

	/** Escrita de verdade: não vazia e sem marcador de "a escrever". */
	public static boolean preenchida(@Nullable String texto) {
		return texto != null && !texto.isBlank() && !MARCADOR.matcher(texto).find();
	}

	/** O texto ainda tem um "a escrever" do modelo, como {@code [A JU ESCREVE]}. */
	public static boolean comMarcador(String texto) {
		return MARCADOR.matcher(texto).find();
	}

	/** A seção "Serviços e preços" está preenchida (D7): sem ela a IA não responde. */
	public static boolean temServicos(@Nullable String base) {
		return preenchida(ler(base).get(Secao.SERVICOS));
	}

	/**
	 * As respostas antigas do cadastro nas seções vazias ou com marcador (I4): serviços e perguntas, e o horário em "Outras informações" enquanto não há grade. Nunca troca o que
	 * está escrito; sem nada a acrescentar devolve a base como veio.
	 */
	public static @Nullable String semear(@Nullable String base, @Nullable String servicos, @Nullable String perguntas, @Nullable String horario,
			boolean haGradeDeHorario) {
		var secoes = ler(base);
		boolean mudou = false;
		for (var par : List.of(Map.entry(Secao.SERVICOS, servicos == null ? "" : servicos), Map.entry(Secao.PERGUNTAS, perguntas == null ? "" : perguntas))) {
			if (!par.getValue().isBlank() && !preenchida(secoes.getOrDefault(par.getKey(), ""))) {
				secoes.put(par.getKey(), par.getValue().strip());
				mudou = true;
			}
		}
		if (!haGradeDeHorario && horario != null && !horario.isBlank() && secoes.getOrDefault(Secao.OUTRAS, "").isBlank()) {
			secoes.put(Secao.OUTRAS, "Horário de atendimento: " + horario.strip());
			mudou = true;
		}
		return mudou ? compor(secoes) : base;
	}
}
