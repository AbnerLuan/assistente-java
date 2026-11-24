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
}
