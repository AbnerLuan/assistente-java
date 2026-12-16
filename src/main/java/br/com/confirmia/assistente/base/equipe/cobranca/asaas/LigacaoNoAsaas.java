package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.FatosDaCobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.RepositorioDaCobranca;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import tools.jackson.databind.JsonNode;

/**
 * "Ligar a cobrança no Asaas" numa conta que já existe (spec A, A2, D13 e D14): cria ou reaproveita o cliente e a assinatura no Asaas, pelo {@code externalReference}
 * ({@code dr-cliente-<id>}, {@code dr-assinatura-<id>}: o Asaas não tem chave de idempotência, então antes de criar procura o que já existe), grava os ids assim que voltam e lê a primeira
 * cobrança. Uma falha no meio deixa ligado o que já existe, e repetir continua de onde parou. O cartão nunca passa por aqui: a pessoa o digita na fatura do próprio Asaas. As
 * notificações do Asaas ao cliente são só por e-mail. O anual parcelado (spec AS, DAS.4) cria um parcelamento no cartão ({@code POST /payments} com {@code installmentCount}) em vez da
 * assinatura do Asaas. Só com {@code assistente.cobranca.asaas.ativo}.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.cobranca.asaas.ativo", havingValue = "true")
public class LigacaoNoAsaas {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	private final ClienteDoAsaas asaas;
	private final RepositorioDaCobranca repositorio;
	private final RepositorioDoAsaas repositorioDoAsaas;
	private final Cobranca cobranca;
	private final AplicadorDePagamentos aplicador;
	private final BaseDaLigacao base;
	private final Clock relogio;

	LigacaoNoAsaas(ClienteDoAsaas asaas, RepositorioDaCobranca repositorio, RepositorioDoAsaas repositorioDoAsaas, Cobranca cobranca,
			AplicadorDePagamentos aplicador, BaseDaLigacao base, Clock relogio) {
		this.asaas = asaas;
		this.repositorio = repositorio;
		this.repositorioDoAsaas = repositorioDoAsaas;
		this.cobranca = cobranca;
		this.aplicador = aplicador;
		this.base = base;
		this.relogio = relogio;
	}

	public Map<String, Object> ligar(long clienteId, String forma, Cobranca.Quem quem) {
		var inicial = base.ler(clienteId, f -> conferir(f, forma));
		return base.reservada(clienteId, inicial.assinaturaId(), f -> conferir(f, forma),
				lida -> ligarReservada(clienteId, forma, quem, lida, lida.assinaturaId()));
	}

	/** As recusas da ligação: já ligada (a assinatura, ou o parcelamento ainda dentro do período), checkout do cartão em aberto e, no anual parcelado, só cartão e só com o parcelamento no plano. */
	private void conferir(FatosDaCobranca f, String forma) {
		var a = f.assinatura();
		if (a.asaasAssinaturaId() != null) {
			throw new ErroHttp(409, "ja_ligada");
		}
		// Um checkout vigente pode estar sendo pago agora: ligar por aqui também cobraria em dobro (a pessoa espera o link vencer ou conclui o cartão)
		if (repositorio.checkoutVigente(a.id(), OffsetDateTime.now(relogio))) {
			throw new ErroHttp(409, "checkout_em_aberto");
		}
		if (f.parcelado()) {
			if (a.anualParcelas() == null || a.anualParcelaCentavos() == null) {
				throw new ErroHttp(422, "plano_sem_parcelado");
			}
			if (!"cartao".equals(forma)) {
				throw new ErroHttp(422, "parcelado_so_no_cartao");
			}
			// A renovação (DAS.5) só abre na janela do aviso: antes disso o período vigente já está ligado
			LocalDate fim = f.fimDoPeriodoParcelado();
			if (a.parcelamentoId() != null && (fim == null || cobranca.hoje().isBefore(fim.minusDays(Cobranca.DIAS_DO_AVISO_DE_RENOVACAO)))) {
				throw new ErroHttp(409, "ja_ligada");
			}
		}
	}

	private Map<String, Object> ligarReservada(long clienteId, String forma, Cobranca.Quem quem, BaseDaLigacao.Leitura lida, long assinaturaId) {
		try {
			String asaasCliente = base.garantirCliente(clienteId, lida);
			if (lida.fatos().parcelado()) {
				return ligarParcelado(clienteId, quem, lida, assinaturaId, asaasCliente);
			}
			LocalDate primeiro = base.primeiroVencimento(lida.fatos());
			Long valor = lida.fatos().valorDoVencimentoSemCortesia(primeiro);
			if (valor == null) {
				throw new ErroHttp(422, "assinatura_sem_preco");
			}
			String referenciaDaAssinatura = "dr-assinatura-" + assinaturaId;
			JsonNode assinatura = asaas.buscarAssinatura(referenciaDaAssinatura).orElseGet(() -> {
				var corpo = new LinkedHashMap<String, Object>();
				corpo.put("customer", asaasCliente);
				corpo.put("billingType", "cartao".equals(forma) ? "CREDIT_CARD" : "BOLETO");
				corpo.put("value", MapaDoAsaas.decimal(valor));
				corpo.put("nextDueDate", primeiro.toString());
				corpo.put("cycle", "anual".equals(lida.fatos().assinatura().periodicidade()) ? "YEARLY" : "MONTHLY");
				corpo.put("description", "Deu Retorno - " + lida.fatos().assinatura().planoNome());
				corpo.put("externalReference", referenciaDaAssinatura);
				return asaas.criarAssinatura(corpo);
			});
			String asaasAssinatura = BaseDaLigacao.exigirId(assinatura);
			cobranca.naTransacao(() -> {
				repositorio.travar(assinaturaId);
				repositorioDoAsaas.ligarAssinatura(assinaturaId, asaasAssinatura, forma, valor);
				return null;
			});
			aplicarTodas(asaas.cobrancasDaAssinatura(asaasAssinatura));
			var saida = new LinkedHashMap<String, Object>();
			saida.put("asaas_assinatura_id", asaasAssinatura);
			saida.put("link_fatura", linkDaPrimeira(clienteId));
			LOG.info("Cobrança ligada no Asaas: assinatura {} (cliente {}) pelo membro {}", assinaturaId, clienteId, quem.membroId());
			return saida;
		}
		catch (FalhaNoAsaas falha) {
			throw new ErroHttp(502, "asaas_indisponivel");
		}
	}

	/**
	 * O anual parcelado (DAS.4): um parcelamento no cartão ({@code installmentCount} e o total = parcelas x parcela do plano), nunca uma assinatura do Asaas. O 1º vencimento é o mesmo da
	 * ligação comum; na renovação (DAS.5) é o fim do período, ou amanhã se o período já acabou. A criação é idempotente pelo {@code externalReference}
	 * ({@code dr-parcelamento-<assinatura>}, com o vencimento na renovação).
	 */
	private Map<String, Object> ligarParcelado(long clienteId, Cobranca.Quem quem, BaseDaLigacao.Leitura lida, long assinaturaId, String asaasCliente) {
		var fatos = lida.fatos();
		var a = fatos.assinatura();
		LocalDate hoje = cobranca.hoje();
		boolean renovacao = a.parcelamentoId() != null;
		LocalDate vencimento = renovacao ? maior(fatos.fimDoPeriodoParcelado(), hoje.plusDays(1)) : base.primeiroVencimento(fatos);
		int parcelas = Objects.requireNonNull(a.anualParcelas());
		long total = parcelas * Objects.requireNonNull(a.anualParcelaCentavos());
		String referencia = "dr-parcelamento-" + assinaturaId + (renovacao ? "-" + vencimento : "");
		JsonNode primeira = asaas.cobrancaPorReferencia(referencia).orElseGet(() -> {
			var corpo = new LinkedHashMap<String, Object>();
			corpo.put("customer", asaasCliente);
			corpo.put("billingType", "CREDIT_CARD");
			corpo.put("installmentCount", parcelas);
			corpo.put("totalValue", MapaDoAsaas.decimal(total));
			corpo.put("dueDate", vencimento.toString());
			corpo.put("description", "Deu Retorno - " + a.planoNome() + " (anual em " + parcelas + "x)");
			corpo.put("externalReference", referencia);
			return asaas.criarParcelamento(corpo);
		});
		JsonNode doParcelamento = primeira.get("installment");
		if (doParcelamento == null || !doParcelamento.isString() || doParcelamento.asString().isBlank()) {
			throw new FalhaNoAsaas("O Asaas não devolveu o parcelamento", 0, true);
		}
		BaseDaLigacao.exigirId(primeira);
		String parcelamento = doParcelamento.asString();
		cobranca.naTransacao(() -> {
			repositorio.travar(assinaturaId);
			repositorioDoAsaas.guardarParcelamento(assinaturaId, parcelamento);
			return null;
		});
		aplicarTodas(asaas.cobrancasDoParcelamento(parcelamento));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("asaas_assinatura_id", null);
		saida.put("asaas_parcelamento_id", parcelamento);
		saida.put("link_fatura", linkDaPrimeira(clienteId));
		LOG.info("Anual parcelado ligado no Asaas: assinatura {} (cliente {}) pelo membro {}", assinaturaId, clienteId, quem.membroId());
		return saida;
	}

	private static LocalDate maior(@org.jspecify.annotations.Nullable LocalDate a, LocalDate b) {
		return a != null && a.isAfter(b) ? a : b;
	}

	private void aplicarTodas(java.util.List<JsonNode> cobrancas) {
		for (JsonNode c : cobrancas) {
			var aplicado = cobranca.naTransacao(() -> aplicador.aplicar(c));
			aplicador.depois(aplicado);
		}
	}

	private String linkDaPrimeira(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			FatosDaCobranca f = Objects.requireNonNull(repositorio.fatos(clienteId));
			return f.pagamentos().stream().filter(p -> p.linkFatura() != null && ("pendente".equals(p.estado()) || "atrasado".equals(p.estado())))
					.reduce((a, b) -> b).map(FatosDaCobranca.Pagamento::linkFatura).orElse(null);
		});
	}
}
