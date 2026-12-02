package br.com.confirmia.assistente.agenda;

/**
 * A porta da sugestão de serviços (spec AG2, DAG2.11): o texto da base e o cliente do modelo são do atendimento, e a agenda não depende dele; o atendimento a implementa. Nunca grava serviço.
 * Falhas: {@link ErroDaAgenda} com {@code sugestao_limite} (5 por hora) ou {@code sugestao_indisponivel} (falha ou prazo do modelo).
 */
public interface SugestaoDeServicos {

	ResultadoDaSugestao sugerir();
}
