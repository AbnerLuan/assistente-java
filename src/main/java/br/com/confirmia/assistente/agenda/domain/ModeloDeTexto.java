package br.com.confirmia.assistente.agenda.domain;

import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

/**
 * O modelo de texto da confirmação e do lembrete que o cliente edita (AG5, DG5.11): de 1 a 300 caracteres depois de aparar, com {@code {dia}} e {@code {hora}} obrigatórias e só as chaves
 * {@code {nome}}, {@code {servico}}, {@code {dia}}, {@code {hora}}, {@code {profissional}} e {@code {negocio}}. Chave desconhecida ou aberta é erro em português, com o texto da mensagem
 * no campo; nenhum valor do contato passa por aqui. A montagem troca cada chave pelo valor e arruma o espaço que uma chave vazia deixa.
 */
public final class ModeloDeTexto {

	public static final int MAXIMO = 300;
	public static final List<String> CHAVES = List.of("nome", "servico", "dia", "hora", "profissional", "negocio");

	/** O texto aparado e, se não serve, a mensagem do campo. */
	public record Conferido(String texto, @Nullable String erro) {
	}

	private ModeloDeTexto() {
	}

	public static Conferido conferir(String bruto) {
		String texto = bruto.strip();
		int tamanho = texto.codePointCount(0, texto.length());
		if (tamanho < 1 || tamanho > MAXIMO) {
			return new Conferido(texto, "informe de 1 a " + MAXIMO + " caracteres, ou deixe em branco");
		}
		boolean temDia = false;
		boolean temHora = false;
		int i = 0;
		while (i < texto.length()) {
			char c = texto.charAt(i);
			if (c == '}') {
				return new Conferido(texto, "tem uma chave } sem abrir: use {nome}, {servico}, {dia}, {hora}, {profissional} ou {negocio}");
			}
			if (c != '{') {
				i++;
				continue;
			}
			int fecha = texto.indexOf('}', i);
			int abreOutra = texto.indexOf('{', i + 1);
			if (fecha < 0 || (abreOutra >= 0 && abreOutra < fecha)) {
				return new Conferido(texto, "tem uma chave { sem fechar: feche com }");
			}
			String chave = texto.substring(i + 1, fecha);
			if (!CHAVES.contains(chave)) {
				return new Conferido(texto, "a chave {" + chave + "} não existe: use {nome}, {servico}, {dia}, {hora}, {profissional} ou {negocio}");
			}
			temDia |= chave.equals("dia");
			temHora |= chave.equals("hora");
			i = fecha + 1;
		}
		if (!temDia || !temHora) {
			return new Conferido(texto, "o texto precisa ter {dia} e {hora}");
		}
		return new Conferido(texto, null);
	}

	/** Troca cada chave pelo valor (ausente vale vazio) e tira o espaço que sobra antes de pontuação ou em dobro. O modelo já foi conferido. */
	public static String montar(String modelo, Map<String, String> valores) {
		var saida = new StringBuilder();
		int i = 0;
		while (i < modelo.length()) {
			char c = modelo.charAt(i);
			int fecha = c == '{' ? modelo.indexOf('}', i) : -1;
			if (fecha > i) {
				saida.append(valores.getOrDefault(modelo.substring(i + 1, fecha), ""));
				i = fecha + 1;
			}
			else {
				saida.append(c);
				i++;
			}
		}
		return arrumar(saida.toString());
	}

	/** O espaço em dobro e o espaço antes de vírgula, ponto, exclamação e interrogação (o que uma chave vazia deixa). */
	public static String arrumar(String texto) {
		return texto.replaceAll("[ \t]{2,}", " ").replaceAll(" +([,.!?;:])", "$1").strip();
	}
}
