package br.com.confirmia.assistente.agenda;

import java.util.Optional;

/** A porta da agenda para o contato de uma conversa (DAG3.7): é da agenda e a implementa o atendimento, para a agenda não depender dele. */
public interface ContatosParaAAgenda {

	/** O nome e o telefone da conversa; vazio se a conversa não existe (ou é de outro cliente: o RLS a esconde) ou não é individual. */
	Optional<ContatoDaConversa> daConversa(long conversaId);

	/**
	 * A conversa individual do telefone num dos números da agenda (com ou sem o nono dígito); sem ela, abre uma no primeiro número ativo (a lista de espera do painel por nome e telefone, DG6.8).
	 * Vazio se a agenda não tem número.
	 */
	Optional<Long> conversaDoTelefone(long agendaId, String nome, String telefone);
}
