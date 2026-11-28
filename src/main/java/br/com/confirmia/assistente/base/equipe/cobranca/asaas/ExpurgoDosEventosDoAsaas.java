package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;

/**
 * O expurgo diário da caixa do Asaas (spec A, A3, D11 item 8): apaga os eventos com mais de {@code assistente.cobranca.expurgo-eventos-dias} (30) dias. É tabela técnica: nunca toca
 * em {@code equipe.pagamento} nem em {@code equipe.evento_da_assinatura}, que são histórico de cobrança.
 */
@Component
@NoPerfilAtendimento
@Order(62)
public class ExpurgoDosEventosDoAsaas implements ParteDoExpurgo {

	private final RepositorioDoAsaas repositorio;
	private final int dias;

	ExpurgoDosEventosDoAsaas(RepositorioDoAsaas repositorio, @Value("${assistente.cobranca.expurgo-eventos-dias:30}") int dias) {
		this.repositorio = repositorio;
		this.dias = dias;
	}

	@Override
	public Optional<String> expurgar() {
		int apagados = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.expurgar(dias));
		return apagados > 0 ? Optional.of("Expurgo: " + apagados + " evento(s) do webhook do Asaas com mais de " + dias + " dias apagados") : Optional.empty();
	}

	@Override
	public String mensagemDeFalha() {
		return "Falha no expurgo diário dos eventos do webhook do Asaas";
	}

	@Override
	public boolean daCamada() {
		return true;
	}
}
