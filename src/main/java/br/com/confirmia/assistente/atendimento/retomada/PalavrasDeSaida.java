package br.com.confirmia.assistente.atendimento.retomada;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * "Não quero mais receber" pelas palavras (D4): a mensagem <b>inteira</b> do contato, normalizada (minúsculas, sem acento nem pontuação, espaços
 * únicos) e com até {@link #LIMITE} caracteres, tem de ser uma das frases da lista fechada. A regra da frase inteira evita casar com "não quero
 * preenchimento, quero botox". Um "mais" no fim ("não quero mais") não muda a frase. Falso positivo só perde uma retomada (barato); falso negativo
 * gera denúncia e banimento (caro). Regra pura, sem Spring nem banco.
 */
public final class PalavrasDeSaida {

	/** Mensagem normalizada acima disso nunca é uma frase de saída. */
	static final int LIMITE = 40;
	private static final String VOLTA = "quero receber";
	private static final String SUFIXO_MAIS = " mais";

	private final Set<String> frases;

	public PalavrasDeSaida(List<String> frases) {
		this.frases = frases.stream().map(PalavrasDeSaida::normalizar).collect(Collectors.toUnmodifiableSet());
	}

	/** Minúsculas, sem acento, só letras, dígitos e espaço simples, sem as pontas. */
	static String normalizar(String texto) {
		if (texto == null) {
			return "";
		}
		String semAcento = Normalizer.normalize(texto.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
		return semAcento.replaceAll("[^\\p{L}\\p{N}\\s]", " ").replaceAll("\\s+", " ").trim();
	}

	/** A mensagem inteira é uma frase de saída. */
	public boolean pedeSaida(String texto) {
		String normalizado = normalizar(texto);
		if (normalizado.isEmpty() || normalizado.length() > LIMITE) {
			return false;
		}
		if (frases.contains(normalizado)) {
			return true;
		}
		return normalizado.endsWith(SUFIXO_MAIS) && frases.contains(normalizado.substring(0, normalizado.length() - SUFIXO_MAIS.length()));
	}

	/** "Quero receber": o contato que tinha pedido para sair volta a poder ser retomado (D4). */
	public boolean pedeParaVoltar(String texto) {
		return VOLTA.equals(normalizar(texto));
	}
}
