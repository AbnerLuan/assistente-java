package br.com.confirmia.assistente.central;

import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.central.infra.RepositorioDaCentral;

/** As revisões antigas da Central no expurgo diário (spec 23b, D2); só no PESSOAL, depois dos lembretes. */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
@Order(30)
class ExpurgoDasRevisoesDaCentral implements ParteDoExpurgo {

	private final RepositorioDaCentral central;

	ExpurgoDasRevisoesDaCentral(RepositorioDaCentral central) {
		this.central = central;
	}

	@Override
	public Optional<String> expurgar() {
		int revisoes = central.expurgarRevisoes();
		return revisoes > 0 ? Optional.of("Expurgo: " + revisoes + " revisão(ões) da Central antigas apagadas") : Optional.empty();
	}

	@Override
	public String mensagemDeFalha() {
		return "Falha no expurgo diário das revisões da Central";
	}
}
