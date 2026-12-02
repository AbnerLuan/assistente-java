package br.com.confirmia.assistente.atendimento.agenda;

/**
 * As mensagens padrão da agenda (AG4): ao contato quando a equipe aprova, na recuperação depois de uma queda e no aviso ao grupo. Só dados do compromisso (serviço, horário e o nome
 * que o contato deu ao marcar); nunca texto do contato nem observação (CAG4.12).
 */
final class TextosDaAgenda {

	private TextosDaAgenda() {
	}

	static String confirmado(String servico, String texto) {
		return "Confirmado: " + servico + ", " + texto + ". Até lá!";
	}

	static String marcado(String texto) {
		return "Marcado: " + texto + ".";
	}

	static String remarcado(String texto) {
		return "Remarcado para " + texto + ".";
	}

	static String cancelado(String texto) {
		return "Cancelado o horário de " + texto + ".";
	}

	static String reservado(String texto) {
		return "Reservei " + texto + "; a equipe confirma e te aviso.";
	}

	static String avisoMarcado(String servico, String texto, String nome) {
		return "📅 Marcado pela IA: " + servico + " · " + texto + " · " + nome;
	}

	static String avisoRemarcado(String servico, String antes, String depois, String nome) {
		return "🔁 Remarcado pela IA: " + servico + " · de " + antes + " para " + depois + " · " + nome;
	}

	static String avisoCancelado(String servico, String texto, String nome) {
		return "❌ Cancelado pela IA: " + servico + " · " + texto + " · " + nome;
	}

	static String avisoAguardando(String servico, String texto, String nome) {
		return "⏳ Aguardando aprovação: " + servico + " · " + texto + " · " + nome + " (aprove no painel)";
	}

	static String avisoVenceu(String servico, String texto, String nome) {
		return "⌛ Venceu sem aprovação: " + servico + " · " + texto + " · " + nome;
	}
}
