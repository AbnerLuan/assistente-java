package br.com.confirmia.assistente.atendimento;

import java.time.Duration;

/** A espera do "digitando" (agendador._dormir, D7): injetável; o padrão dorme de verdade, os testes só registram. */
public interface EsperaDoDigitando {

	void dormir(Duration duracao);
}
