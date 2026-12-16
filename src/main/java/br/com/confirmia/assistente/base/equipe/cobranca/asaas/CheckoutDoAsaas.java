package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.AvisosDaCobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.DoAsaas;
import br.com.confirmia.assistente.base.equipe.cobranca.FatosDaCobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.RepositorioDaCobranca;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import tools.jackson.databind.JsonNode;

/**
 * O cartão no teste pelo checkout recorrente do Asaas (spec AS, DAS.2 e DAS.3): a terceira forma de ligar a cobrança no Asaas, só para o mensal. {@link #gerar} cria (ou reaproveita) o
 * cliente da conta e o checkout {@code RECURRENT} com {@code customer} (o do Asaas, nunca {@code customerData}), o 1º vencimento e o valor da ligação comum; guarda o id, o link e a validade na
 * assinatura. O cartão é digitado na página do Asaas, que não cobra no ato (a 1ª cobrança nasce {@code PENDING} no vencimento). A ligação acontece quando o Asaas cria a assinatura do
 * checkout ({@code SUBSCRIPTION_CREATED} com o {@code checkoutSession} guardado, ou a conciliação diária se o evento se perdeu; vale o checkout atual ou qualquer anterior): {@link #ligarPelaAssinatura} lê a assinatura no Asaas, grava o id,
 * a forma, o valor e o cartão confirmado e aplica as cobranças dela. Idempotente. Só com {@code assistente.cobranca.asaas.ativo}.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.cobranca.asaas.ativo", havingValue = "true")
public class CheckoutDoAsaas {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final int MINUTOS_DE_VALIDADE = 1440;
	private static final int LIMITE_DO_NOME_DO_ITEM = 30;

	/** O link do checkout e até quando vale. */
	public record Link(String link, OffsetDateTime expiraEm) {
	}

	private final ClienteDoAsaas asaas;
	private final RepositorioDaCobranca repositorio;
	private final RepositorioDoAsaas repositorioDoAsaas;
	private final Cobranca cobranca;
	private final AplicadorDePagamentos aplicador;
	private final BaseDaLigacao base;
	private final AvisosDaCobranca avisos;
	private final DoAsaas doAsaas;
	private final DadosNoAsaas dadosNoAsaas;
	private final Clock relogio;
	private final String retorno;

	CheckoutDoAsaas(ClienteDoAsaas asaas, RepositorioDaCobranca repositorio, RepositorioDoAsaas repositorioDoAsaas, Cobranca cobranca,
			AplicadorDePagamentos aplicador,
			BaseDaLigacao base, AvisosDaCobranca avisos, DoAsaas doAsaas, DadosNoAsaas dadosNoAsaas, Clock relogio,
			@Value("${assistente.conta.endereco-publico:https://app.deuretorno.com.br}") String endereco) {
		this.asaas = asaas;
		this.repositorio = repositorio;
		this.repositorioDoAsaas = repositorioDoAsaas;
		this.cobranca = cobranca;
		this.aplicador = aplicador;
		this.base = base;
		this.avisos = avisos;
		this.doAsaas = doAsaas;
		this.dadosNoAsaas = dadosNoAsaas;
		this.relogio = relogio;
		this.retorno = endereco.strip().replaceAll("/+$", "") + "/plano";
	}

	/** O link para cadastrar o cartão: o mesmo enquanto vale, outro depois que vence (DAS.3). Erros: 404 sem assinatura, 409 {@code assinatura_cancelada}/{@code nao_e_mensal}/{@code ja_ligada}, 422 {@code dados_de_cobranca}/{@code telefone_obrigatorio}. */
	public Link gerar(long clienteId) {
		var inicial = base.ler(clienteId, CheckoutDoAsaas::conferir);
		telefoneDoResponsavel(inicial);
		long assinaturaId = inicial.assinaturaId();
		var vigente = vigente(assinaturaId);
		if (vigente.isPresent()) {
			return vigente.get();
		}
		conciliarOAnterior(assinaturaId);
		return base.reservada(clienteId, assinaturaId, CheckoutDoAsaas::conferir, lida -> {
			// Outro pedido pode ter gravado o link entre a checagem e a reserva: devolve o mesmo (a marca sai ao fim) em vez de criar um segundo checkout
			var jaGerado = vigente(assinaturaId);
			return jaGerado.isPresent() ? jaGerado.get() : criar(clienteId, lida, assinaturaId);
		});
	}

	/** DAS3.1: o Asaas recusa o checkout do cartão sem o celular do cliente; sem ele (ou com menos de 10 dígitos) nada vai ao Asaas. */
	private static String telefoneDoResponsavel(BaseDaLigacao.Leitura lida) {
		String telefone = DadosNoAsaas.telefoneValido(lida.versao());
		if (telefone == null) {
			throw new ErroHttp(422, "telefone_obrigatorio");
		}
		return telefone;
	}

	private java.util.Optional<Link> vigente(long assinaturaId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> repositorioDoAsaas.checkout(assinaturaId))
				.filter(c -> c.expiraEm().isAfter(OffsetDateTime.now(relogio)))
				.map(c -> new Link(c.link(), c.expiraEm()));
	}

	/**
	 * Antes de um link novo (o anterior venceu): se o cliente pagou o anterior e o evento se perdeu, a assinatura do Asaas já existe; liga a dele e recusa o link novo
	 * ({@code ja_ligada}), em vez de gerar outro e deixar o pagamento do antigo sem dono.
	 */
	private void conciliarOAnterior(long assinaturaId) {
		boolean havia = ContextoDoCliente.naCamadaDaEquipe(() -> repositorioDoAsaas.checkout(assinaturaId)).isPresent();
		if (!havia) {
			return;
		}
		try {
			if (conciliar(assinaturaId)) {
				throw new ErroHttp(409, "ja_ligada");
			}
		}
		catch (FalhaNoAsaas falha) {
			throw new ErroHttp(502, "asaas_indisponivel");
		}
	}

	/**
	 * O mesmo de {@link #gerar} para o pedido do próprio cliente: a camada da equipe não se abre dentro da sessão do cliente, então o trabalho roda numa thread virtual sem o contexto do
	 * pedido (como a atualização do cliente no Asaas) e o pedido espera o resultado. O {@code clienteId} vem da sessão, nunca do corpo.
	 */
	public Link gerarParaOCliente(long clienteId) {
		var tarefa = new java.util.concurrent.FutureTask<Link>(() -> gerar(clienteId));
		Thread.ofVirtual().name("checkout-do-asaas-" + clienteId).start(tarefa);
		try {
			return tarefa.get(60, java.util.concurrent.TimeUnit.SECONDS);
		}
		catch (InterruptedException interrompido) {
			Thread.currentThread().interrupt();
			throw new ErroHttp(502, "asaas_indisponivel");
		}
		catch (java.util.concurrent.TimeoutException demorou) {
			tarefa.cancel(true);
			throw new ErroHttp(502, "asaas_indisponivel");
		}
		catch (java.util.concurrent.ExecutionException falhou) {
			if (falhou.getCause() instanceof RuntimeException erro) {
				throw erro;
			}
			throw new IllegalStateException("A geração do link do cartão falhou", falhou.getCause());
		}
	}

	private static void conferir(FatosDaCobranca f) {
		var a = f.assinatura();
		if (!"mensal".equals(a.periodicidade())) {
			throw new ErroHttp(409, "nao_e_mensal");
		}
		if (a.asaasAssinaturaId() != null) {
			throw new ErroHttp(409, "ja_ligada");
		}
	}

	/** O Asaas recusa {@code items[].name} com mais de 30 caracteres (400 invalid_object): só o nome do plano, cortado em 30 pontos de código (nunca no meio de um caractere). */
	static String nomeDoItem(String planoNome) {
		if (planoNome.codePointCount(0, planoNome.length()) <= LIMITE_DO_NOME_DO_ITEM) {
			return planoNome;
		}
		return planoNome.substring(0, planoNome.offsetByCodePoints(0, LIMITE_DO_NOME_DO_ITEM));
	}

	private Link criar(long clienteId, BaseDaLigacao.Leitura lida, long assinaturaId) {
		try {
			String telefone = telefoneDoResponsavel(lida);
			var garantido = base.garantir(clienteId, lida);
			String asaasCliente = garantido.id();
			if (!garantido.criadoAgora()) {
				// DAS3.2: o cliente que já existia pode ter nascido sem celular; falha aqui = 502 e nenhum checkout
				dadosNoAsaas.enviarTelefone(asaasCliente, telefone);
			}
			var primeiro = base.primeiroVencimento(lida.fatos());
			Long valor = lida.fatos().valorDoVencimentoSemCortesia(primeiro);
			if (valor == null) {
				throw new ErroHttp(422, "assinatura_sem_preco");
			}
			var corpo = new LinkedHashMap<String, Object>();
			corpo.put("billingTypes", List.of("CREDIT_CARD"));
			corpo.put("chargeTypes", List.of("RECURRENT"));
			corpo.put("minutesToExpire", MINUTOS_DE_VALIDADE);
			corpo.put("externalReference", "dr-checkout-" + assinaturaId);
			corpo.put("callback", Map.of("successUrl", retorno, "cancelUrl", retorno, "expiredUrl", retorno));
			corpo.put("customer", asaasCliente);
			corpo.put("items",
					List.of(Map.of("name", nomeDoItem(lida.fatos().assinatura().planoNome()), "description", "Deu Retorno - assinatura mensal", "quantity", 1,
							"value",
							MapaDoAsaas.decimal(valor))));
			corpo.put("subscription", Map.of("cycle", "MONTHLY", "nextDueDate", primeiro.toString()));
			OffsetDateTime expira = OffsetDateTime.now(relogio).plusMinutes(MINUTOS_DE_VALIDADE);
			JsonNode checkout = asaas.criarCheckout(corpo);
			String id = BaseDaLigacao.exigirId(checkout);
			JsonNode link = checkout.get("link");
			if (link == null || !link.isString() || !link.asString().startsWith("https://")) {
				throw new FalhaNoAsaas("O Asaas respondeu o checkout sem link", 0, true);
			}
			cobranca.naTransacao(() -> {
				repositorio.travar(assinaturaId);
				repositorioDoAsaas.guardarCheckout(assinaturaId, id, link.asString(), expira);
				return null;
			});
			LOG.info("Checkout do cartão gerado no Asaas: assinatura {} (cliente {})", assinaturaId, clienteId);
			return new Link(link.asString(), expira);
		}
		catch (FalhaNoAsaas falha) {
			throw new ErroHttp(502, "asaas_indisponivel");
		}
	}

	/**
	 * Liga a assinatura que o Asaas criou a partir do checkout (DAS.2), lida agora no Asaas (a fonte da verdade): o {@code checkoutSession} dela tem de ser o guardado em alguma assinatura
	 * nossa. Devolve se era de um checkout nosso ({@code false}: ignorada). Repetir (o mesmo evento, ou a conciliação depois do evento) não muda nada. Lança {@link FalhaNoAsaas} se o Asaas
	 * falhar, para o evento ser tentado de novo.
	 */
	public boolean ligarPelaAssinatura(String asaasAssinaturaId) {
		return aplicarAssinatura(asaas.assinatura(asaasAssinaturaId));
	}

	private boolean aplicarAssinatura(JsonNode sub) {
		String id = texto(sub, "id");
		String sessao = texto(sub, "checkoutSession");
		if (id == null || sessao == null) {
			return false;
		}
		Long alvo = ContextoDoCliente.naCamadaDaEquipe(() -> repositorioDoAsaas.assinaturaDoCheckout(sessao).orElse(null));
		if (alvo == null) {
			return false;
		}
		long assinaturaId = alvo;
		boolean cancelada = Boolean.parseBoolean(texto(sub, "deleted")) || "INACTIVE".equals(texto(sub, "status"));
		var aplicado = cobranca.naTransacao(() -> {
			repositorio.travar(assinaturaId);
			var jaLigada = repositorioDoAsaas.idNoAsaas(assinaturaId);
			if (jaLigada.isPresent()) {
				if (jaLigada.get().equals(id)) {
					return Ligacao.JA_LIGADA;
				}
				// A cobrança já está ligada a OUTRA assinatura do Asaas: esta, criada pelo checkout, cobraria em dobro. Fica marcada para ser cancelada no Asaas
				repositorioDoAsaas.marcarDuplicada(assinaturaId, id);
				return Ligacao.DUPLICADA;
			}
			long valor;
			try {
				valor = MapaDoAsaas.centavos(sub.get("value"));
			}
			catch (IllegalArgumentException semValor) {
				throw new IllegalStateException("A assinatura " + id + " do Asaas veio sem valor válido");
			}
			repositorioDoAsaas.ligarAssinatura(assinaturaId, id, "cartao", valor);
			repositorioDoAsaas.confirmarCartao(assinaturaId);
			var fatos = repositorio.fatos(repositorio.clienteDaAssinatura(assinaturaId).orElseThrow());
			if (cancelada || (fatos != null && ("cancelada".equals(fatos.assinatura().estado()) || fatos.assinatura().cancelarEm() != null))) {
				// A assinatura daqui já foi cancelada (ou agendada para o fim do período, ou o Asaas a removeu): fica ligada para o cancelamento no Asaas ser feito pela régua
				repositorioDoAsaas.marcarCancelamentoNoAsaasPendente(assinaturaId);
			}
			return Ligacao.LIGADA;
		});
		if (aplicado == Ligacao.DUPLICADA) {
			descartarDuplicada(assinaturaId, id);
			return true;
		}
		// Mesmo se já ligada: reaplicar as cobranças é idempotente (sem mudança, nada é recalculado) e cobre a leitura que falhou na primeira vez
		for (JsonNode c : asaas.cobrancasDaAssinatura(id)) {
			var resultado = cobranca.naTransacao(() -> aplicador.aplicar(c));
			aplicador.depois(resultado);
		}
		if (aplicado == Ligacao.LIGADA) {
			LOG.info("Cobrança ligada pelo checkout: assinatura {} ligada à do Asaas", assinaturaId);
		}
		return true;
	}

	private enum Ligacao {
		LIGADA, JA_LIGADA, DUPLICADA
	}

	/** Cancela no Asaas a assinatura do checkout em duplicidade (a marca fica se falhar e a régua repete), sem aplicar as cobranças dela, e avisa a equipe. */
	private void descartarDuplicada(long assinaturaId, String asaasAssinaturaId) {
		LOG.warn("O checkout da assinatura {} gerou a assinatura {} no Asaas, mas a cobrança já está ligada a outra; a do checkout será cancelada",
				assinaturaId, asaasAssinaturaId);
		doAsaas.cancelarPendente(assinaturaId);
		long cliente = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.clienteDaAssinatura(assinaturaId).orElse(0L));
		avisos.aEquipe("checkout-duplicado:" + asaasAssinaturaId, "Deu Retorno: assinatura em duplicidade no Asaas (cliente " + cliente + ")",
				"Assinatura em duplicidade no Asaas",
				"A assinatura " + assinaturaId + " (cliente " + cliente + ") já estava ligada a outra assinatura do Asaas quando o checkout criou a "
						+ asaasAssinaturaId
						+ ". A do checkout foi cancelada no Asaas (a régua repete se falhou) e as cobranças dela não foram aplicadas. Confira no Asaas se o cliente não pagou nada nela.");
	}

	/** A conciliação diária (DAS.2): para a assinatura com checkout pendente, procura entre as assinaturas do cliente no Asaas a que tem o {@code checkoutSession} guardado e a liga. */
	public boolean conciliar(long assinaturaId) {
		var pedido = ContextoDoCliente.naCamadaDaEquipe(() -> {
			var checkouts = repositorioDoAsaas.checkoutsDaAssinatura(assinaturaId);
			var cliente = repositorio.clienteDaAssinatura(assinaturaId).flatMap(repositorioDoAsaas::conta).map(RepositorioDoAsaas.Conta::asaasClienteId);
			return checkouts.isEmpty() || cliente.isEmpty() ? null : Map.entry(checkouts, cliente.get());
		});
		if (pedido == null) {
			return false;
		}
		for (JsonNode sub : asaas.assinaturasDoCliente(pedido.getValue())) {
			String sessao = texto(sub, "checkoutSession");
			if (sessao != null && pedido.getKey().contains(sessao)) {
				return aplicarAssinatura(sub);
			}
		}
		return false;
	}

	private static @Nullable String texto(JsonNode no, String campo) {
		JsonNode v = no.get(campo);
		return v == null || v.isNull() || !v.isValueNode() ? null : v.asString();
	}
}
