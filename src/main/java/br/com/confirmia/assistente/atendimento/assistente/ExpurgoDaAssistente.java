package br.com.confirmia.assistente.atendimento.assistente;

import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;

/** O histórico da assistente técnica no expurgo diário (spec 23b, D2); só no ATENDIMENTO, como a {@link AssistenteTecnica}. */
@Component
@NoPerfilAtendimento
@Order(50)
class ExpurgoDaAssistente implements ParteDoExpurgo {

	private final AssistenteTecnica assistente;

	ExpurgoDaAssistente(AssistenteTecnica assistente) {
		this.assistente = assistente;
	}

	@Override
	public Optional<String> expurgar() {
		int perguntas = assistente.expurgar();
		return perguntas > 0 ? Optional.of("Expurgo: " + perguntas + " mensagem(ns) da assistente técnica antigas apagadas")
				: Optional.empty();
	}

	@Override
	public String mensagemDeFalha() {
		return "Falha no expurgo diário da assistente técnica";
	}
}
