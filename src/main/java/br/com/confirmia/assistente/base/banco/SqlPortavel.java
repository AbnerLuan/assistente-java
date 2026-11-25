package br.com.confirmia.assistente.base.banco;

/**
 * Trechos de SQL que o SQLite e o PostgreSQL executam com o mesmo resultado e o mesmo tipo Java (F1b, D3).
 */
public final class SqlPortavel {

	private SqlPortavel() {
	}

	/**
	 * Para buscar sem diferenciar maiúsculas nem acentos ("sao paulo" acha "São Paulo"): a função {@code sem_acento} do SQLite era NFKD +
	 * casefold; aqui é {@code unaccent(lower(x))} (extensão {@code unaccent}, criada pelo script do servidor). Aplique aos dois lados do
	 * {@code LIKE}; diferenças com o ICU só em casos raros (ß, ligaduras).
	 */
	public static String semAcento(String expressao) {
		return "unaccent(lower(" + expressao + "))";
	}

	/**
	 * O padrão "contém" do {@code LIKE ... ESCAPE '\'} para o termo que vem em {@code marcador} (um {@code ?}), sem acento nem caixa: normaliza
	 * (como o NFKD do {@code sem_acento} fazia, até {@code ％} vira {@code %}) e SÓ ENTÃO escapa a barra, o {@code %} e o {@code _}, para o
	 * que a normalização produzir também valer como texto e nunca como curinga. O termo vai cru no parâmetro.
	 */
	public static String contemSemAcento(String marcador) {
		return "'%' || replace(replace(replace(" + semAcento(marcador) + ", '\\', '\\\\'), '%', '\\%'), '_', '\\_') || '%'";
	}

	/**
	 * O {@code total(x)} do SQLite: soma real, {@code 0.0} quando não há linha nem valor não nulo. Com {@code sum} puro a soma de
	 * inteiros sairia inteira ({@code 12} em vez de {@code 12.0}), e a soma de reais mudaria o último dígito: o {@code total()} soma com
	 * compensação (Kahan-Babuska-Neumaier) e o {@code sum} do PostgreSQL na ordem. A agregação {@code soma_real} (V3 do Flyway) repete a conta
	 * do SQLite e devolve {@code double precision} (0 sem linha).
	 */
	public static String somaReal(String expressao) {
		return "soma_real(" + expressao + ")";
	}
}
