package br.com.confirmia.assistente.agentes;

import java.math.BigInteger;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.conversas.RepositorioDeConversas;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/** Os comandos no WhatsApp (agentes.comando e executar_comando, agentes.py:746-795): LIMPAR, ANOTAR, MEMORIA e ESQUECER. */
@Component
public class ComandosDoWhatsapp {

	private static final int LIMITE_DE_DIGITOS = 4300;

	private final RepositorioDeConversas conversas;

	ComandosDoWhatsapp(RepositorioDeConversas conversas) {
		this.conversas = conversas;
	}

	/** Separa "ANOTAR que eu..." em ("ANOTAR", "que eu..."), tolerando pontuação de áudio. */
	static String[] comando(String texto) {
		String limpo = PythonTexto.strip(texto);
		if (limpo.isEmpty()) {
			return new String[]{"", ""};
		}
		int fim = 0;
		while (fim < limpo.length() && !PythonTexto.espaco(limpo.charAt(fim))) {
			fim++;
		}
		String primeira = limpo.substring(0, fim);
		String resto = PythonTexto.strip(limpo.substring(fim));
		return new String[]{aparar(primeira, ".,:;!?").toUpperCase(Locale.ROOT), resto};
	}

	private static String aparar(String texto, String caracteres) {
		int ini = 0;
		int fim = texto.length();
		while (ini < fim && caracteres.indexOf(texto.charAt(ini)) >= 0) {
			ini++;
		}
		while (fim > ini && caracteres.indexOf(texto.charAt(fim - 1)) >= 0) {
			fim--;
		}
		return texto.substring(ini, fim);
	}

	/** O texto é (ou parece) um comando de memória: LIMPAR, ANOTAR, MEMORIA ou ESQUECER. A suspensão não o grava como fala do usuário (spec F4, D14). */
	public static boolean pareceComando(String texto) {
		String[] partes = comando(texto);
		String nome = partes[0];
		return nome.equals("ANOTAR") || nome.equals("ESQUECER") || nome.equals("MEMORIA") || nome.equals("MEMÓRIA")
				|| (nome.equals("LIMPAR") && partes[1].isEmpty());
	}

	/** A resposta do comando, ou null se o texto não é um comando. */
	public String executar(long conversaId, String texto) {
		String[] partes = comando(texto);
		String nome = partes[0];
		String argumento = partes[1];

		if (nome.equals("LIMPAR") && argumento.isEmpty()) {
			conversas.limparContexto(conversaId);
			return "Histórico limpo. Começando do zero.";
		}

		if (nome.equals("ANOTAR")) {
			if (argumento.isEmpty()) {
				return "Uso: ANOTAR <o que devo guardar>";
			}
			conversas.adicionarFato(conversaId, argumento);
			return "Anotado como fato " + conversas.fatos(conversaId).size() + ".";
		}

		if (nome.equals("MEMORIA") || nome.equals("MEMÓRIA")) {
			List<Map<String, Object>> fatos = conversas.fatos(conversaId);
			if (fatos.isEmpty()) {
				return "Ainda não guardei nenhum fato.";
			}
			return "Fatos guardados:\n" + IntStream.range(0, fatos.size())
					.mapToObj(i -> (i + 1) + ". " + fatos.get(i).get("texto"))
					.collect(Collectors.joining("\n"));
		}

		if (nome.equals("ESQUECER")) {
			// ESQUECER <n>, com n como aparece no MEMORIA
			List<Map<String, Object>> fatos = conversas.fatos(conversaId);
			if (fatos.isEmpty()) {
				return "Não há fatos guardados para esquecer.";
			}
			BigInteger n = numeroDoArgumento(aparar(argumento, ".,;!? "));
			if (n.signum() < 1 || n.compareTo(BigInteger.valueOf(fatos.size())) > 0) {
				return "Uso: ESQUECER <número de 1 a " + fatos.size() + ">. Mande MEMORIA para ver a lista.";
			}
			Map<String, Object> fato = fatos.get(n.intValue() - 1);
			conversas.apagarFato(conversaId, ((Number) fato.get("id")).longValue());
			return "Esqueci: " + fato.get("texto");
		}
		return null;
	}

	/**
	 * {@code int(argumento) if argumento.isdecimal() else 0}: dígito decimal de qualquer escrita (categoria Nd), e o
	 * {@code int()} que recusa mais de 4.300 dígitos vira 0.
	 */
	private static BigInteger numeroDoArgumento(String argumento) {
		if (argumento.isEmpty() || !argumento.codePoints().allMatch(Character::isDigit)) {
			return BigInteger.ZERO;
		}
		if (PythonTexto.tamanho(argumento) > LIMITE_DE_DIGITOS) {
			return BigInteger.ZERO;
		}
		var digitos = new StringBuilder();
		argumento.codePoints().forEach(c -> digitos.append(Character.digit(c, 10)));
		return new BigInteger(digitos.toString());
	}
}
