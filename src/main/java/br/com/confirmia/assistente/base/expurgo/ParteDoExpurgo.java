package br.com.confirmia.assistente.base.expurgo;

import java.util.Optional;

/**
 * Uma parte do expurgo diário (spec 23b, D2): cada módulo registra a sua como bean, e o {@code nucleo.ExpurgoDiario} chama todas na
 * ordem do {@code @Order}. O laço faz o try de cada parte e o log: a mensagem de sucesso (INFO) e a de falha (ERROR) são as da parte.
 */
public interface ParteDoExpurgo {

	/** Apaga o que venceu e devolve a mensagem INFO já formatada, ou vazio quando não há o que registrar. */
	Optional<String> expurgar();

	/** A mensagem de ERROR se {@link #expurgar()} lançar. */
	String mensagemDeFalha();

	/**
	 * {@code true} para a parte que só mexe em tabela global (sem a coluna do cliente, como {@code log_servidor}): roda uma vez por ciclo, fora de
	 * qualquer cliente. As outras rodam em cada cliente, inclusive suspenso e encerrado (spec F3, D9).
	 */
	default boolean global() {
		return false;
	}

	/**
	 * {@code true} para a parte que apaga dado da camada da equipe (spec C, C2, D19): roda uma vez por ciclo, <b>sem nenhum contexto ligado</b> (ela mesma abre a camada). Não vale
	 * dentro do {@link #global()}, que liga o contexto global.
	 */
	default boolean daCamada() {
		return false;
	}
}
