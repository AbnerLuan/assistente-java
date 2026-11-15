package br.com.confirmia.assistente.numeros.evolution;

/** Toda falha da Evolution; a API a devolve como 502 com {@link #codigo()} (evolution_admin.ErroEvolution). */
public class ErroEvolution extends RuntimeException {

	public static final String INDISPONIVEL = "evolution_indisponivel";
	public static final String LICENCA = "evolution_licenca";
	public static final String INSTANCIA_INEXISTENTE = "instancia_inexistente_na_evolution";

	private final String codigo;

	public ErroEvolution() {
		this(INDISPONIVEL);
	}

	protected ErroEvolution(String codigo) {
		// Sem causa nem stack: o corpo da Evolution (QR, hash, apikey) nunca pode chegar a log ou resposta
		super(codigo, null, false, false);
		this.codigo = codigo;
	}

	public String codigo() {
		return codigo;
	}

	/** A 2.4 recusa tudo até a licença ser ativada no Manager. */
	public static class Licenca extends ErroEvolution {
		public Licenca() {
			super(LICENCA);
		}
	}

	/** O número está no bot, mas a instância sumiu da Evolution. */
	public static class InstanciaInexistente extends ErroEvolution {
		public InstanciaInexistente() {
			super(INSTANCIA_INEXISTENTE);
		}
	}
}
