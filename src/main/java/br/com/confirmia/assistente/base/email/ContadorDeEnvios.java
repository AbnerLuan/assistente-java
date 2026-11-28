package br.com.confirmia.assistente.base.email;

import java.time.Instant;

/** A contagem dos e-mails enviados, no banco (duas instâncias da aplicação somam). Quem implementa é a camada da equipe ({@code base/equipe/provisionamento}). */
public interface ContadorDeEnvios {

	/** Quantos e-mails saíram desde o instante. */
	long enviadosDesde(Instant desde);

	/** Conta um e-mail enviado. */
	void registrarEnvio();

	/** Marca o aviso do período ({@code dia:2026-11-27}, {@code mes:2026-11}); verdadeiro só na primeira vez. */
	boolean marcarAviso(String periodo);
}
