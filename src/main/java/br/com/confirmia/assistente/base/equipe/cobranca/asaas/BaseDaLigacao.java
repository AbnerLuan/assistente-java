package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cadastral.RepositorioDosDados;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.FatosDaCobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.RepositorioDaCobranca;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import tools.jackson.databind.JsonNode;

/**
 * O que as três formas de ligar a cobrança no Asaas dividem (spec A, A2; spec AS, DAS.2 e DAS.4): ler os fatos e a conta com as pré-condições, reservar a ligação (só uma por vez por assinatura),
 * criar ou reaproveitar o cliente do Asaas pelo {@code externalReference} e calcular o primeiro vencimento. O cartão nunca passa por aqui.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.cobranca.asaas.ativo", havingValue = "true")
class BaseDaLigacao {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final Duration RESERVA = Cobranca.JANELA_DA_LIGACAO;

	/** O que a leitura traz. */
	record Leitura(FatosDaCobranca fatos, RepositorioDoAsaas.Conta conta, @Nullable Map<String, @Nullable String> versao) {

		long assinaturaId() {
			return fatos.assinatura().id();
		}
	}

	private final ClienteDoAsaas asaas;
	private final RepositorioDaCobranca repositorio;
	private final RepositorioDoAsaas repositorioDoAsaas;
	private final Cobranca cobranca;
	private final RepositorioDosDados dados;

	BaseDaLigacao(ClienteDoAsaas asaas, RepositorioDaCobranca repositorio, RepositorioDoAsaas repositorioDoAsaas, Cobranca cobranca,
			RepositorioDosDados dados) {
		this.asaas = asaas;
		this.repositorio = repositorio;
		this.repositorioDoAsaas = repositorioDoAsaas;
		this.cobranca = cobranca;
		this.dados = dados;
	}

	/** Lê os fatos e a conta; {@code conferir} roda sobre os fatos antes de olhar a conta (cada forma de ligar tem as suas recusas). */
	Leitura ler(long clienteId, Consumer<FatosDaCobranca> conferir) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			FatosDaCobranca f = repositorio.fatos(clienteId);
			if (f == null) {
				throw new ErroHttp(404, "O cliente não tem assinatura");
			}
			if ("cancelada".equals(f.assinatura().estado())) {
				throw new ErroHttp(409, "assinatura_cancelada");
			}
			conferir.accept(f);
			var conta = repositorioDoAsaas.conta(clienteId).orElseThrow(() -> new ErroHttp(422, "dados_de_cobranca"));
			if (conta.documento().isBlank() || conta.emailCobranca().isBlank() || conta.razaoSocial().isBlank()) {
				throw new ErroHttp(422, "dados_de_cobranca");
			}
			var vigente = dados.vigente(clienteId);
			return new Leitura(f, conta, vigente == null ? null : vigente.dados());
		});
	}

	/**
	 * Só uma ligação por vez: duas ao mesmo tempo criariam dois clientes e duas cobranças no Asaas. A segunda recebe 409 e nunca faz um segundo POST (a marca vale 2 minutos). A marca sai no
	 * fim, com ou sem erro.
	 */
	<T> T reservada(long clienteId, long assinaturaId, Consumer<FatosDaCobranca> conferir, Function<Leitura, T> corpo) {
		boolean reservada = Boolean.TRUE.equals(cobranca.naTransacao(() -> {
			repositorio.travar(assinaturaId);
			return repositorioDoAsaas.reservarLigacao(assinaturaId, RESERVA);
		}));
		if (!reservada) {
			throw new ErroHttp(409, "ligacao_em_curso");
		}
		try {
			// Relê depois de reservar: a troca de periodicidade é barrada pela marca, mas o que valia antes dela pode ter mudado (periodicidade, valor, ligação)
			return corpo.apply(ler(clienteId, conferir));
		}
		finally {
			try {
				cobranca.naTransacao(() -> {
					repositorioDoAsaas.liberarLigacao(assinaturaId);
					return Boolean.TRUE;
				});
			}
			catch (RuntimeException semLiberar) {
				LOG.warn("A marca de ligação da assinatura {} não foi solta; vence sozinha em 2 minutos", assinaturaId);
			}
		}
	}

	/** O cliente do Asaas e se foi criado agora (com a versão vigente) ou já existia. */
	record Garantido(String id, boolean criadoAgora) {
	}

	/** O cliente da conta no Asaas: o que já está ligado, o que já existe lá pelo {@code dr-cliente-<id>} ou um novo (gravado assim que volta). */
	String garantirCliente(long clienteId, Leitura lida) {
		return garantir(clienteId, lida).id();
	}

	Garantido garantir(long clienteId, Leitura lida) {
		String asaasCliente = lida.conta().asaasClienteId();
		if (asaasCliente != null) {
			return new Garantido(asaasCliente, false);
		}
		String referencia = "dr-cliente-" + clienteId;
		boolean[] criado = {false};
		JsonNode achado = asaas.buscarCliente(referencia).orElseGet(() -> {
			criado[0] = true;
			// O cliente nasce com o que a versão vigente dos dados cadastrais traz (telefone, CEP, número, complemento); sem versão, só o da conta
			var corpo = DadosNoAsaas.corpoDoCliente(lida.conta(), lida.versao());
			corpo.put("externalReference", referencia);
			corpo.put("notificationDisabled", false);
			return asaas.criarCliente(corpo);
		});
		String id = exigirId(achado);
		cobranca.naTransacao(() -> {
			repositorio.travar(lida.assinaturaId());
			repositorioDoAsaas.ligarConta(clienteId, id);
			return null;
		});
		return new Garantido(id, criado[0]);
	}

	/** O primeiro vencimento: o último dia grátis, ou amanhã se o período grátis já acabou. */
	LocalDate primeiroVencimento(FatosDaCobranca fatos) {
		LocalDate hoje = cobranca.hoje();
		LocalDate gratis = fatos.ultimoDiaGratis(hoje);
		return gratis != null && !gratis.isBefore(hoje) ? gratis : hoje.plusDays(1);
	}

	static String exigirId(JsonNode no) {
		JsonNode id = no.get("id");
		if (id == null || !id.isString() || id.asString().isBlank()) {
			throw new FalhaNoAsaas("O Asaas respondeu sem id", 0, true);
		}
		return id.asString();
	}
}
