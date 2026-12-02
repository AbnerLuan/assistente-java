package br.com.confirmia.assistente.agenda;

import java.util.List;
import java.util.Optional;

/**
 * Os dados do atendimento que a agenda padrão copia (DA5). A porta é da agenda e quem a implementa é o {@code atendimento}: a agenda não depende dele.
 * Vale para o cliente do contexto.
 */
public interface DadosIniciaisDaAgenda {

	/** Os ids dos números do cliente. */
	List<Long> numeros();

	/** O horário ({@code horario_json}) do número de menor id que tem horário não vazio. */
	Optional<String> horarioJson();

	/** O fuso desse mesmo número. */
	Optional<String> fuso();

	/** O nome do negócio: o nome de exibição do cliente, senão o nome dele, cortado em 60. */
	String nomeDoNegocio();
}
