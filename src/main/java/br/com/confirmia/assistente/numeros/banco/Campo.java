package br.com.confirmia.assistente.numeros.banco;

/** Campo de PATCH: ausente (não mexe), ou enviado com valor, inclusive null. */
public record Campo<T>(boolean enviado, T valor) {

	private static final Campo<?> AUSENTE = new Campo<>(false, null);

	@SuppressWarnings("unchecked")
	public static <T> Campo<T> ausente() {
		return (Campo<T>) AUSENTE;
	}

	public static <T> Campo<T> de(T valor) {
		return new Campo<>(true, valor);
	}
}
