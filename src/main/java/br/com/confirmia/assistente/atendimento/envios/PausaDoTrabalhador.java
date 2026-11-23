package br.com.confirmia.assistente.atendimento.envios;

import java.time.Duration;

/** O {@code asyncio.sleep(CICLO_S)} do laço do trabalhador: os testes trocam por uma pausa que não dorme. */
public interface PausaDoTrabalhador {

	void esperar(Duration duracao);
}
