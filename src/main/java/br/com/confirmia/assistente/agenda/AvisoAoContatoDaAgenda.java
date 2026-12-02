package br.com.confirmia.assistente.agenda;

import org.jspecify.annotations.Nullable;

/** A porta da agenda para avisar o contato pela conversa (DAG3.11): é da agenda e a implementa o atendimento. */
public interface AvisoAoContatoDaAgenda {

	String ENVIADO = "enviado";
	String INCERTO = "incerto";
	String FALHOU = "falhou";

	/** Envia {@code texto} na conversa pelo mesmo caminho do envio manual (lock, {@code mensagem_enviada}, idempotente pela {@code chave}). Devolve {@code enviado}, {@code incerto} ou {@code falhou}; nunca lança por falha de envio. */
	String avisar(long conversaId, String texto, String chave, @Nullable Long usuarioId);
}
