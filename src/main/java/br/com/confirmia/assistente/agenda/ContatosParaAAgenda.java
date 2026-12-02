package br.com.confirmia.assistente.agenda;

import java.util.Optional;

/** A porta da agenda para o contato de uma conversa (DAG3.7): é da agenda e a implementa o atendimento, para a agenda não depender dele. */
public interface ContatosParaAAgenda {

	/** O nome e o telefone da conversa; vazio se a conversa não existe (ou é de outro cliente: o RLS a esconde) ou não é individual. */
	Optional<ContatoDaConversa> daConversa(long conversaId);
}
