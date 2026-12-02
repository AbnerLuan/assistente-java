package br.com.confirmia.assistente.agenda.domain;

import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.Situacao;

/** A máquina de estados do compromisso. Toda transição fora da tabela é {@code transicao_invalida}. */
public final class MaquinaDeEstados {

	public enum Acao {
		APROVAR, CONFIRMAR, REMARCAR, CANCELAR, ATENDIDO, FALTOU, EXPIRAR
	}

	private MaquinaDeEstados() {
	}

	public static Situacao transicao(Situacao de, Acao acao) {
		Situacao para = switch (de) {
			case PENDENTE -> switch (acao) {
				case APROVAR -> Situacao.MARCADO;
				case REMARCAR -> Situacao.PENDENTE;
				case CANCELAR, EXPIRAR -> Situacao.CANCELADO;
				default -> null;
			};
			case MARCADO -> switch (acao) {
				case CONFIRMAR -> Situacao.CONFIRMADO;
				case REMARCAR -> Situacao.MARCADO;
				case CANCELAR -> Situacao.CANCELADO;
				case ATENDIDO -> Situacao.ATENDIDO;
				case FALTOU -> Situacao.FALTOU;
				default -> null;
			};
			case CONFIRMADO -> switch (acao) {
				case REMARCAR -> Situacao.MARCADO;
				case CANCELAR -> Situacao.CANCELADO;
				case ATENDIDO -> Situacao.ATENDIDO;
				case FALTOU -> Situacao.FALTOU;
				default -> null;
			};
			// a correção da equipe: um vira o outro
			case ATENDIDO -> acao == Acao.FALTOU ? Situacao.FALTOU : null;
			case FALTOU -> acao == Acao.ATENDIDO ? Situacao.ATENDIDO : null;
			case CANCELADO -> null;
		};
		if (para == null) {
			throw new ErroDaAgenda("transicao_invalida");
		}
		return para;
	}

	/** Atendido e falta só valem a partir do início, salvo a correção de um pelo outro. */
	public static boolean exigeInicioPassado(Situacao de, Acao acao) {
		return (acao == Acao.ATENDIDO || acao == Acao.FALTOU) && (de == Situacao.MARCADO || de == Situacao.CONFIRMADO);
	}
}
