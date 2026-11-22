package br.com.confirmia.assistente.atendimento;

import java.time.Duration;

/** A espera de 5 s antes da nova tentativa do ConnectError (D5): em produção dorme; os testes só registram a duração pedida. */
public interface EsperaDaNovaTentativa {

	void esperar(Duration duracao) throws InterruptedException;
}
