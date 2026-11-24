package br.com.confirmia.assistente.base.banco.migracao;

/** Os tipos do schema do PostgreSQL (V1) que o migrador sabe converter; outro tipo no destino é erro, nunca um palpite. */
enum TipoDaColuna {
	TEXTO, INTEIRO, BOOLEANO, REAL, INSTANTE, JSON;

	/** O {@code data_type} do {@code information_schema.columns}. */
	static TipoDaColuna doPostgres(String dataType, String tabela, String coluna) {
		return switch (dataType) {
			case "text" -> TEXTO;
			case "bigint" -> INTEIRO;
			case "boolean" -> BOOLEANO;
			case "double precision" -> REAL;
			case "timestamp with time zone" -> INSTANTE;
			case "jsonb" -> JSON;
			default -> throw new ErroDeMigracao("Tipo " + dataType + " do destino não é convertido pelo migrador (" + tabela + "." + coluna + ")");
		};
	}
}
