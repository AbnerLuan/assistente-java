package br.com.confirmia.assistente.base.banco.migracao;

/**
 * A migração do SQLite para o PostgreSQL não pôde seguir. A mensagem diz tabela, linha (rowid, que nas tabelas com {@code id} é o próprio
 * id) e coluna, nunca o conteúdo da linha: ela vai para o terminal e para o log de quem roda o migrador.
 */
public final class ErroDeMigracao extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public ErroDeMigracao(String mensagem) {
		super(mensagem);
	}

	public ErroDeMigracao(String mensagem, Throwable causa) {
		super(mensagem, causa);
	}
}
