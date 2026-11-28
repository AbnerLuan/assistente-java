package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.AvisosDaCobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.RepositorioDaCobranca;

/**
 * O tratamento de um evento da caixa (spec A, A3, D10 e D11 itens 4 e 7): o evento é só o <b>aviso</b>. Lê a cobrança agora pela API do Asaas, aplica o que ele diz (nunca o valor do
 * corpo do webhook, que some ao tratar) e marca o evento {@code tratado} <b>na mesma transação</b>; o que o Asaas não conhece mais ({@code 404}) vira cobrança {@code cancelado}.
 * Cobrança de cliente que não conhecemos: {@code ignorado}. Falha (Asaas fora, erro): o evento fica {@code recebido} e o reprocesso trata de novo; na última tentativa vira
 * {@code falhou} com {@code ERROR} só com ids e aviso à equipe.
 */
@Component
@NoPerfilAtendimento
public class TratamentoDoEvento {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	private final RepositorioDoAsaas repositorio;
	private final RepositorioDaCobranca cobrancas;
	private final ObjectProvider<ClienteDoAsaas> asaas;
	private final AplicadorDePagamentos aplicador;
	private final Cobranca cobranca;
	private final AvisosDaCobranca avisos;
	private final ConfigDoAsaas config;

	TratamentoDoEvento(RepositorioDoAsaas repositorio, RepositorioDaCobranca cobrancas, ObjectProvider<ClienteDoAsaas> asaas, AplicadorDePagamentos aplicador,
			Cobranca cobranca,
			AvisosDaCobranca avisos, ConfigDoAsaas config) {
		this.repositorio = repositorio;
		this.cobrancas = cobrancas;
		this.asaas = asaas;
		this.aplicador = aplicador;
		this.cobranca = cobranca;
		this.avisos = avisos;
		this.config = config;
	}

	/** Trata o evento já tomado por quem chama; nunca lança (a falha fica gravada no estado do evento). Devolve se terminou (tratado ou ignorado). */
	public boolean executar(RepositorioDoAsaas.Evento evento) {
		try {
			tratar(evento);
			return true;
		}
		catch (RuntimeException falha) {
			if (evento.tentativas() >= config.tentativas()) {
				boolean fechou = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.fechar(evento.id(), "falhou"));
				if (fechou) {
					LOG.error("Evento {} do Asaas falhou depois de {} tentativas ({})", evento.asaasEventoId(), evento.tentativas(),
							falha.getClass().getSimpleName());
					avisos.aEquipe("evento-falhou:" + evento.id(), "Deu Retorno: evento do Asaas falhou", "Evento do Asaas falhou",
							"O evento " + evento.asaasEventoId() + " (cobrança " + evento.asaasCobrancaId() + ") falhou depois de " + evento.tentativas()
									+ " tentativas. A conciliação diária refaz a leitura; confira a fila do webhook no painel do Asaas.");
				}
			}
			else {
				LOG.warn("Evento {} do Asaas não foi tratado na tentativa {} ({}); o reprocesso tenta de novo", evento.asaasEventoId(), evento.tentativas(),
						falha.getClass().getSimpleName());
			}
			return false;
		}
	}

	private void tratar(RepositorioDoAsaas.Evento evento) {
		String cobrancaId = evento.asaasCobrancaId();
		if (cobrancaId == null) {
			ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.fechar(evento.id(), "ignorado"));
			return;
		}
		ClienteDoAsaas cliente = asaas.getIfAvailable();
		if (cliente == null) {
			throw new IllegalStateException("O Asaas não está ligado: o evento fica para depois");
		}
		var fresca = cliente.cobranca(cobrancaId);
		var aplicado = cobranca.naTransacao(() -> {
			if (fresca.isPresent()) {
				var resultado = aplicador.aplicar(fresca.get());
				repositorio.fechar(evento.id(), resultado.ignorado() ? "ignorado" : "tratado");
				return resultado;
			}
			// O Asaas não conhece mais a cobrança: o que temos dela vira cancelado e a assinatura se recalcula
			var assinatura = repositorio.assinaturaDaCobranca(cobrancaId);
			if (assinatura.isEmpty()) {
				repositorio.fechar(evento.id(), "ignorado");
				return new AplicadorDePagamentos.Aplicado(null, null, null);
			}
			cobrancas.travar(assinatura.get());
			repositorio.marcarCancelada(cobrancaId);
			var mudanca = cobranca.recalcular(assinatura.get(), "asaas", null, "cobrança " + cobrancaId + " removida no Asaas");
			repositorio.fechar(evento.id(), "tratado");
			return new AplicadorDePagamentos.Aplicado(mudanca, null, null);
		});
		aplicador.depois(aplicado);
	}
}
