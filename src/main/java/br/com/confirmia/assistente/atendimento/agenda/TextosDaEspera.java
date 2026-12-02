package br.com.confirmia.assistente.atendimento.agenda;

/**
 * As mensagens da lista de espera (AG6): a oferta ao contato, a resposta da IA ao entrar e o aviso ao grupo quando a oferta vira marcado. Só serviço, horário, preferência e o nome que a pessoa
 * deu; nunca texto do contato nem observação.
 */
final class TextosDaEspera {

	private TextosDaEspera() {
	}

	/** A oferta ao contato (DG6.4): {@code horario} é o texto da opção, "quinta, 12/12, às 15:00, com Carla" (DG6.4: "Abriu um horário de Corte quinta, 12/12, às 15:00, com Carla. Quer...") (o profissional só com mais de um ativo, DA14). */
	static String oferta(String servico, String horario) {
		return "Abriu um horário de " + servico + " " + horario + ". Quer que eu marque para você?";
	}

	/** A resposta da ferramenta ao entrar na lista (DG6.7); {@code preferencia} vazia: qualquer horário. */
	static String entrou(String servico, String preferencia) {
		String quando = preferencia.isEmpty() ? "" : " " + preferencia;
		return "Coloquei você na lista de espera de " + servico + "; se abrir um horário" + quando + ", te aviso aqui.";
	}

	static String saiu(String servico) {
		return "Tirei você da lista de espera de " + servico + ".";
	}

	/** O aviso ao grupo quando a oferta vira marcado (DG6.9). */
	static String avisoReocupou(String servico, String texto, String nome) {
		return "✅ Lista de espera reocupou: " + servico + " · " + texto + " · " + nome;
	}
}
