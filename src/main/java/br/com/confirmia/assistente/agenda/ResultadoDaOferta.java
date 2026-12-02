package br.com.confirmia.assistente.agenda;

import java.util.Optional;

/**
 * O que a tentativa de ofertar uma vaga deu (AG6): a oferta criada, se houve, e se alguém só não recebeu agora ({@code adiada}: os freios seguraram; a vaga volta na próxima volta). Sem oferta e
 * sem adiamento, a vaga foi processada: ninguém serve, ou o horário já não está ao alcance.
 */
public record ResultadoDaOferta(Optional<Oferta> oferta, boolean adiada) {

	public static ResultadoDaOferta nenhuma() {
		return new ResultadoDaOferta(Optional.empty(), false);
	}
}
