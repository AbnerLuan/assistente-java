package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.AvisosDaCobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;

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
	private final ObjectProvider<ClienteDoAsaas> asaas;
	private final AplicadorDePagamentos aplicador;
	private final Cobranca cobranca;
	private final AvisosDaCobranca avisos;
	private final ConfigDoAsaas config;
	private final ObjectProvider<CheckoutDoAsaas> checkouts;

	TratamentoDoEvento(RepositorioDoAsaas repositorio, ObjectProvider<ClienteDoAsaas> asaas, AplicadorDePagamentos aplicador,
			Cobranca cobranca,
			AvisosDaCobranca avisos, ConfigDoAsaas config, ObjectProvider<CheckoutDoAsaas> checkouts) {
		this.checkouts = checkouts;
		this.repositorio = repositorio;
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
		if (CaixaDoAsaas.ASSINATURA_CRIADA.equals(evento.tipo())) {
			// Spec AS, DAS.2: a assinatura criada pelo checkout (o id dela está na coluna do objeto); de checkout que não é nosso, o evento é ignorado
			CheckoutDoAsaas checkout = checkouts.getIfAvailable();
			if (checkout == null) {
				throw new IllegalStateException("O Asaas não está ligado: o evento fica para depois");
			}
			boolean nosso = checkout.ligarPelaAssinatura(cobrancaId);
			ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.fechar(evento.id(), nosso ? "tratado" : "ignorado"));
			return;
		}
		// Um 404 aqui é falha do evento (nova tentativa), nunca "cobrança removida": a removida vem com deleted: true e o aplicador a marca cancelada
		var fresca = cliente.cobranca(cobrancaId);
		var aplicado = cobranca.naTransacao(() -> {
			var resultado = aplicador.aplicar(fresca);
			repositorio.fechar(evento.id(), resultado.ignorado() ? "ignorado" : "tratado");
			return resultado;
		});
		aplicador.depois(aplicado);
	}
}
