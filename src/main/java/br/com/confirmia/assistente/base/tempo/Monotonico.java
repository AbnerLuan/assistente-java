package br.com.confirmia.assistente.base.tempo;

/**
 * O relogio.monotonico() do Python (D5 da spec 07): nanossegundos que nunca voltam, para as janelas da conexão. A hora
 * do calendário continua vindo do {@link java.time.Clock}. Nos testes, um relógio de teste anda junto com o Clock.
 */
public interface Monotonico {

	long nanos();
}
