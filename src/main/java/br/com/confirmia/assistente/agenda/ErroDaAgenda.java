package br.com.confirmia.assistente.agenda;

import java.util.List;

/**
 * O erro de domínio da agenda: o código (agenda_desligada, nao_encontrado, horario_ocupado, fora_da_oferta, no_passado, transicao_invalida, ...) e, no horário ocupado, as alternativas do motor e (a
 * borda do painel as completa) os compromissos em conflito.
 */
public class ErroDaAgenda extends RuntimeException {

	private final String codigo;
	private final List<Opcao> alternativas;
	private final List<Conflito> conflitos;

	public ErroDaAgenda(String codigo) {
		this(codigo, List.of());
	}

	public ErroDaAgenda(String codigo, List<Opcao> alternativas) {
		this(codigo, alternativas, List.of());
	}

	public ErroDaAgenda(String codigo, List<Opcao> alternativas, List<Conflito> conflitos) {
		super(codigo);
		this.codigo = codigo;
		this.alternativas = List.copyOf(alternativas);
		this.conflitos = List.copyOf(conflitos);
	}

	public String codigo() {
		return codigo;
	}

	public List<Opcao> alternativas() {
		return alternativas;
	}

	public List<Conflito> conflitos() {
		return conflitos;
	}
}
