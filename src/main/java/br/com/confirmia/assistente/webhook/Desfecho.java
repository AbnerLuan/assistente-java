package br.com.confirmia.assistente.webhook;

/** Como o tratamento de um evento terminou: quem o executa marca a caixa de entrada com isto (spec F3, F3c, D16). */
enum Desfecho {

	/** Terminou, inclusive quando decidiu ignorar o evento (eco, outro número, conversa não cadastrada, repetido). */
	TRATADO,
	/** Lançou exceção: o evento fica para o reprocesso, até esgotar as tentativas. */
	FALHOU
}
