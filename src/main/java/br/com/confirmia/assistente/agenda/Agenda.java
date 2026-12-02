package br.com.confirmia.assistente.agenda;

import org.jspecify.annotations.Nullable;

/** Uma agenda e as regras dela (as colunas de {@code agenda}). {@code id} é nulo ao criar. {@code expedienteJson} segue o formato do {@code horario_json}. */
public record Agenda(@Nullable Long id, String nome, String fuso, String expedienteJson, boolean ativa, String modoIa, int antecedenciaMin, int horizonteDias,
		int passoMin,
		int ofertas, int maxFuturosPorContato, int iaAlteraAteHoras, String distribuicao, @Nullable Integer sugerirAposFaltas, int pendenteValidadeMin,
		boolean confirmacaoAtiva, String confirmacaoHora, @Nullable Integer lembreteMinAntes, boolean listaDeEspera, @Nullable String textoConfirmacao,
		@Nullable String textoLembrete, String avisoSemConfirmacaoHora) {

	/** A hora do aviso "sem confirmação" ao grupo, quando a agenda nasce (AG5, DG5.2). */
	public static final String AVISO_SEM_CONFIRMACAO_PADRAO = "08:30";

	/** As 21 primeiras colunas (as da AG1 a AG4) de uma agenda <b>nova</b>: a hora do aviso "sem confirmação" nasce no padrão. Quem copia uma agenda gravada usa o construtor completo ou {@code comX}. */
	public Agenda(@Nullable Long id, String nome, String fuso, String expedienteJson, boolean ativa, String modoIa, int antecedenciaMin, int horizonteDias,
			int passoMin, int ofertas, int maxFuturosPorContato, int iaAlteraAteHoras, String distribuicao, @Nullable Integer sugerirAposFaltas,
			int pendenteValidadeMin, boolean confirmacaoAtiva, String confirmacaoHora, @Nullable Integer lembreteMinAntes, boolean listaDeEspera,
			@Nullable String textoConfirmacao, @Nullable String textoLembrete) {
		this(id, nome, fuso, expedienteJson, ativa, modoIa, antecedenciaMin, horizonteDias, passoMin, ofertas, maxFuturosPorContato, iaAlteraAteHoras,
				distribuicao, sugerirAposFaltas, pendenteValidadeMin, confirmacaoAtiva, confirmacaoHora, lembreteMinAntes, listaDeEspera, textoConfirmacao,
				textoLembrete, AVISO_SEM_CONFIRMACAO_PADRAO);
	}

	/** Os padrões do modelo, com o nome, o fuso e o expediente dados (uma agenda nova nasce desativada). */
	public static Agenda padrao(String nome, String fuso, String expedienteJson) {
		return new Agenda(null, nome, fuso, expedienteJson, false, "marca", 120, 30, 30, 3, 3, 2, "equilibrio", 2, 720, true, "17:00", null, true, null, null,
				AVISO_SEM_CONFIRMACAO_PADRAO);
	}

	public Agenda comId(long novoId) {
		return new Agenda(novoId, nome, fuso, expedienteJson, ativa, modoIa, antecedenciaMin, horizonteDias, passoMin, ofertas, maxFuturosPorContato,
				iaAlteraAteHoras,
				distribuicao, sugerirAposFaltas, pendenteValidadeMin, confirmacaoAtiva, confirmacaoHora, lembreteMinAntes, listaDeEspera, textoConfirmacao,
				textoLembrete, avisoSemConfirmacaoHora);
	}

	public Agenda comAvisoSemConfirmacaoHora(String hora) {
		return new Agenda(id, nome, fuso, expedienteJson, ativa, modoIa, antecedenciaMin, horizonteDias, passoMin, ofertas, maxFuturosPorContato,
				iaAlteraAteHoras,
				distribuicao, sugerirAposFaltas, pendenteValidadeMin, confirmacaoAtiva, confirmacaoHora, lembreteMinAntes, listaDeEspera, textoConfirmacao,
				textoLembrete, hora);
	}

	public Agenda comAtiva(boolean novaAtiva) {
		return new Agenda(id, nome, fuso, expedienteJson, novaAtiva, modoIa, antecedenciaMin, horizonteDias, passoMin, ofertas, maxFuturosPorContato,
				iaAlteraAteHoras, distribuicao,
				sugerirAposFaltas, pendenteValidadeMin, confirmacaoAtiva, confirmacaoHora, lembreteMinAntes, listaDeEspera, textoConfirmacao, textoLembrete,
				avisoSemConfirmacaoHora);
	}

	/** O id de quem já foi gravado (lido do banco ou devolvido por quem gravou). */
	public long idGravado() {
		return java.util.Objects.requireNonNull(id);
	}
}
