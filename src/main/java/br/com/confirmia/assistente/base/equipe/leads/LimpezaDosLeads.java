package br.com.confirmia.assistente.base.equipe.leads;

import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;

/**
 * A retenção dos leads do site (spec LD, LD5, D8 e P8), no expurgo diário: o lead cuja última atualização tem mais de 12 meses é apagado, em qualquer status ({@code virou_cliente}
 * também: a partir daí os dados vivem no cliente). Roda na camada da equipe, fora de qualquer cliente. A mensagem do log diz só quantos saíram.
 */
@Component
@Order(63)
class LimpezaDosLeads implements ParteDoExpurgo {

	private final LeadsDoSite leads;

	LimpezaDosLeads(LeadsDoSite leads) {
		this.leads = leads;
	}

	@Override
	public Optional<String> expurgar() {
		int apagados = leads.limpar();
		return apagados > 0 ? Optional.of("Expurgo: " + apagados + " lead(s) do site com mais de " + LeadsDoSite.RETENCAO_EM_MESES + " meses apagados")
				: Optional.empty();
	}

	@Override
	public String mensagemDeFalha() {
		return "Falha na limpeza diária dos leads do site";
	}

	@Override
	public boolean daCamada() {
		return true;
	}
}
