package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.concurrent.CancellationException;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.RepositorioDaCobranca;
import br.com.confirmia.assistente.base.tempo.Monotonico;
import tools.jackson.databind.JsonNode;

/**
 * A conciliação diária (spec A, A3, D11 item 6): uma vez por dia, a partir de {@code assistente.cobranca.conciliacao.horario} (06:00, no fuso da instalação), lê no Asaas as
 * cobranças de cada assinatura ligada e não cancelada e aplica como a D10. Cobre webhook perdido, fila pausada e evento {@code falhou}. A falha de uma assinatura não impede as
 * outras. Só com a chave do Asaas ligada.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.cobranca.asaas.ativo", havingValue = "true")
public class ConciliacaoDoAsaas implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(ConciliacaoDoAsaas.class);

	private final ClienteDoAsaas asaas;
	private final RepositorioDaCobranca repositorio;
	private final Cobranca cobranca;
	private final AplicadorDePagamentos aplicador;
	private final CheckoutDoAsaas checkout;
	private final RepositorioDoAsaas repositorioDoAsaas;
	private final Clock relogio;
	private final Monotonico monotonico;
	private final LocalTime horario;
	private final boolean laco;
	private volatile @Nullable LocalDate ultimoDia;
	private volatile @Nullable Thread thread;

	ConciliacaoDoAsaas(ClienteDoAsaas asaas, RepositorioDaCobranca repositorio, Cobranca cobranca, AplicadorDePagamentos aplicador, CheckoutDoAsaas checkout,
			RepositorioDoAsaas repositorioDoAsaas, Clock relogio, Monotonico monotonico,
			@Value("${assistente.cobranca.conciliacao.horario:06:00}") String horario,
			@Value("${assistente.cobranca.conciliacao.tarefas-de-fundo:true}") boolean laco) {
		this.asaas = asaas;
		this.repositorio = repositorio;
		this.cobranca = cobranca;
		this.aplicador = aplicador;
		this.checkout = checkout;
		this.repositorioDoAsaas = repositorioDoAsaas;
		this.relogio = relogio;
		this.monotonico = monotonico;
		this.horario = LocalTime.parse(horario);
		this.laco = laco;
	}

	/** Roda a conciliação se já passou do horário e ainda não rodou hoje. Devolve se rodou. */
	public boolean sePrecisar() {
		LocalDate hoje = LocalDate.now(relogio);
		if (hoje.equals(ultimoDia) || java.time.LocalTime.now(relogio).isBefore(horario)) {
			return false;
		}
		conciliar();
		ultimoDia = hoje;
		return true;
	}

	/** Concilia todas as assinaturas ligadas; devolve quantas falharam. */
	public int conciliar() {
		var ids = ContextoDoCliente.naCamadaDaEquipe(repositorio::ligadasNoAsaas);
		int falhas = 0;
		for (long id : ids) {
			try {
				String asaasId = ContextoDoCliente
						.naCamadaDaEquipe(() -> repositorio.clienteDaAssinatura(id).map(repositorio::fatos).map(f -> f.assinatura().asaasAssinaturaId())
								.orElse(null));
				if (asaasId == null) {
					continue;
				}
				for (JsonNode c : asaas.cobrancasDaAssinatura(asaasId)) {
					var aplicado = cobranca.naTransacao(() -> aplicador.aplicar(c));
					aplicador.depois(aplicado);
				}
			}
			catch (CancellationException desligando) {
				throw desligando;
			}
			catch (RuntimeException erro) {
				falhas++;
				LOG.error("Conciliação do Asaas: falha na assinatura {}", id, PercursoDosClientes.semMensagem(erro));
			}
		}
		// Spec AS: o evento perdido do checkout (liga a assinatura pelo checkoutSession) e as parcelas do anual parcelado
		var comCheckout = ContextoDoCliente.naCamadaDaEquipe(repositorioDoAsaas::comCheckoutPendente);
		for (long id : comCheckout) {
			try {
				checkout.conciliar(id);
			}
			catch (CancellationException desligando) {
				throw desligando;
			}
			catch (RuntimeException erro) {
				falhas++;
				LOG.error("Conciliação do Asaas: falha no checkout da assinatura {}", id, PercursoDosClientes.semMensagem(erro));
			}
		}
		var parceladas = ContextoDoCliente.naCamadaDaEquipe(repositorioDoAsaas::comParcelamento);
		for (long id : parceladas) {
			try {
				var parcelamento = ContextoDoCliente.naCamadaDaEquipe(() -> repositorioDoAsaas.parcelamentoDaAssinatura(id).orElse(null));
				if (parcelamento == null) {
					continue;
				}
				for (JsonNode c : asaas.cobrancasDoParcelamento(parcelamento)) {
					var aplicado = cobranca.naTransacao(() -> aplicador.aplicar(c));
					aplicador.depois(aplicado);
				}
			}
			catch (CancellationException desligando) {
				throw desligando;
			}
			catch (RuntimeException erro) {
				falhas++;
				LOG.error("Conciliação do Asaas: falha no parcelamento da assinatura {}", id, PercursoDosClientes.semMensagem(erro));
			}
		}
		LOG.info("Conciliação do Asaas: {} assinatura(s), {} falha(s)", ids.size() + comCheckout.size() + parceladas.size(), falhas);
		return falhas;
	}

	private void rodar() {
		try {
			while (!Thread.currentThread().isInterrupted()) {
				long proximo = monotonico.nanos() + java.time.Duration.ofMinutes(1).toNanos();
				try {
					sePrecisar();
				}
				catch (CancellationException desligando) {
					return;
				}
				catch (RuntimeException erro) {
					LOG.error("Conciliação do Asaas: falha na volta; tenta na seguinte", PercursoDosClientes.semMensagem(erro));
				}
				while (monotonico.nanos() < proximo) {
					Thread.sleep(100);
				}
			}
		}
		catch (InterruptedException desligando) {
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public void start() {
		if (laco && thread == null) {
			var nova = new Thread(this::rodar, "conciliacao-do-asaas");
			nova.setDaemon(true);
			thread = nova;
			nova.start();
		}
	}

	@Override
	public void stop() {
		Thread atual = thread;
		thread = null;
		if (atual != null) {
			atual.interrupt();
		}
	}

	@Override
	public boolean isRunning() {
		return thread != null;
	}

	@Override
	public int getPhase() {
		return Integer.MAX_VALUE - 1000;
	}
}
