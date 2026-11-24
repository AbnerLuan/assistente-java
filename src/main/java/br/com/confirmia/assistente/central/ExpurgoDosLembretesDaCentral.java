package br.com.confirmia.assistente.central;

import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.central.infra.RepositorioDaCentral;

/** Os lembretes antigos da Central no expurgo diário (spec 23b, D2); só no PESSOAL, como o {@link RepositorioDaCentral}. */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
@Order(20)
class ExpurgoDosLembretesDaCentral implements ParteDoExpurgo {

	private final RepositorioDaCentral central;

	ExpurgoDosLembretesDaCentral(RepositorioDaCentral central) {
		this.central = central;
	}

	@Override
	public Optional<String> expurgar() {
		int lembretes = central.expurgarLembretes();
		return lembretes > 0 ? Optional.of("Expurgo: " + lembretes + " lembrete(s) da Central antigos apagados") : Optional.empty();
	}

	@Override
	public String mensagemDeFalha() {
		return "Falha no expurgo diário dos lembretes da Central";
	}
}
