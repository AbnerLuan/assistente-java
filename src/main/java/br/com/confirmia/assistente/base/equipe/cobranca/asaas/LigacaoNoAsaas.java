package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.FatosDaCobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.RepositorioDaCobranca;
import br.com.confirmia.assistente.base.equipe.cadastral.RepositorioDosDados;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import tools.jackson.databind.JsonNode;

/**
 * "Ligar a cobrança no Asaas" numa conta que já existe (spec A, A2, D13 e D14): cria ou reaproveita o cliente e a assinatura no Asaas, pelo {@code externalReference}
 * ({@code dr-cliente-<id>}, {@code dr-assinatura-<id>}: o Asaas não tem chave de idempotência, então antes de criar procura o que já existe), grava os ids assim que voltam e lê a primeira
 * cobrança. Uma falha no meio deixa ligado o que já existe, e repetir continua de onde parou. O cartão nunca passa por aqui: a pessoa o digita na fatura do próprio Asaas. As
 * notificações do Asaas ao cliente são só por e-mail. Só com {@code assistente.cobranca.asaas.ativo}.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.cobranca.asaas.ativo", havingValue = "true")
public class LigacaoNoAsaas {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");
	private static final java.time.Duration RESERVA = java.time.Duration.ofMinutes(2);

	private final ClienteDoAsaas asaas;
	private final RepositorioDaCobranca repositorio;
	private final RepositorioDoAsaas repositorioDoAsaas;
	private final Cobranca cobranca;
	private final AplicadorDePagamentos aplicador;
	private final RepositorioDosDados dados;

	LigacaoNoAsaas(ClienteDoAsaas asaas, RepositorioDaCobranca repositorio, RepositorioDoAsaas repositorioDoAsaas, Cobranca cobranca,
			AplicadorDePagamentos aplicador, RepositorioDosDados dados) {
		this.dados = dados;
		this.asaas = asaas;
		this.repositorio = repositorio;
		this.repositorioDoAsaas = repositorioDoAsaas;
		this.cobranca = cobranca;
		this.aplicador = aplicador;
	}

	/** O que a leitura da ligação traz. */
	private record Leitura(FatosDaCobranca fatos, RepositorioDoAsaas.Conta conta, @Nullable Map<String, @Nullable String> versao) {
	}

	public Map<String, Object> ligar(long clienteId, String forma, Cobranca.Quem quem) {
		Leitura lida = ContextoDoCliente.naCamadaDaEquipe(() -> {
			FatosDaCobranca f = repositorio.fatos(clienteId);
			if (f == null) {
				throw new ErroHttp(404, "O cliente não tem assinatura");
			}
			if ("cancelada".equals(f.assinatura().estado())) {
				throw new ErroHttp(409, "assinatura_cancelada");
			}
			if (f.assinatura().asaasAssinaturaId() != null) {
				throw new ErroHttp(409, "ja_ligada");
			}
			var conta = repositorioDoAsaas.conta(clienteId).orElseThrow(() -> new ErroHttp(422, "dados_de_cobranca"));
			if (conta.documento().isBlank() || conta.emailCobranca().isBlank() || conta.razaoSocial().isBlank()) {
				throw new ErroHttp(422, "dados_de_cobranca");
			}
			var vigente = dados.vigente(clienteId);
			return new Leitura(f, conta, vigente == null ? null : vigente.dados());
		});
		long assinaturaId = lida.fatos().assinatura().id();
		// Só uma ligação por vez: duas ao mesmo tempo criariam dois clientes e duas assinaturas no Asaas. A segunda recebe 409 e nunca faz um segundo POST (a marca vale 2 minutos)
		boolean reservada = Boolean.TRUE.equals(cobranca.naTransacao(() -> {
			repositorio.travar(assinaturaId);
			return repositorioDoAsaas.reservarLigacao(assinaturaId, RESERVA);
		}));
		if (!reservada) {
			throw new ErroHttp(409, "ligacao_em_curso");
		}
		try {
			return ligarReservada(clienteId, forma, quem, lida, assinaturaId);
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

	private Map<String, Object> ligarReservada(long clienteId, String forma, Cobranca.Quem quem, Leitura lida, long assinaturaId) {
		try {
			String asaasCliente = lida.conta().asaasClienteId();
			if (asaasCliente == null) {
				String referencia = "dr-cliente-" + clienteId;
				JsonNode achado = asaas.buscarCliente(referencia).orElseGet(() -> {
					// O cliente nasce com o que a versão vigente dos dados cadastrais traz (telefone, CEP, número, complemento); sem versão, só o da conta
					var corpo = DadosNoAsaas.corpoDoCliente(lida.conta(), lida.versao());
					corpo.put("externalReference", referencia);
					corpo.put("notificationDisabled", false);
					return asaas.criarCliente(corpo);
				});
				asaasCliente = exigirId(achado);
				String gravado = asaasCliente;
				cobranca.naTransacao(() -> {
					repositorio.travar(assinaturaId);
					repositorioDoAsaas.ligarConta(clienteId, gravado);
					return null;
				});
			}
			LocalDate hoje = cobranca.hoje();
			LocalDate gratis = lida.fatos().ultimoDiaGratis(hoje);
			LocalDate primeiro = gratis != null && !gratis.isBefore(hoje) ? gratis : hoje.plusDays(1);
			Long valor = lida.fatos().valorDoVencimentoSemCortesia(primeiro);
			if (valor == null) {
				throw new ErroHttp(422, "assinatura_sem_preco");
			}
			String referenciaDaAssinatura = "dr-assinatura-" + assinaturaId;
			String clienteNoAsaas = asaasCliente;
			JsonNode assinatura = asaas.buscarAssinatura(referenciaDaAssinatura).orElseGet(() -> {
				var corpo = new LinkedHashMap<String, Object>();
				corpo.put("customer", clienteNoAsaas);
				corpo.put("billingType", "cartao".equals(forma) ? "CREDIT_CARD" : "BOLETO");
				corpo.put("value", MapaDoAsaas.decimal(valor));
				corpo.put("nextDueDate", primeiro.toString());
				corpo.put("cycle", "anual".equals(lida.fatos().assinatura().periodicidade()) ? "YEARLY" : "MONTHLY");
				corpo.put("description", "Deu Retorno - " + lida.fatos().assinatura().planoNome());
				corpo.put("externalReference", referenciaDaAssinatura);
				return asaas.criarAssinatura(corpo);
			});
			String asaasAssinatura = exigirId(assinatura);
			cobranca.naTransacao(() -> {
				repositorio.travar(assinaturaId);
				repositorioDoAsaas.ligarAssinatura(assinaturaId, asaasAssinatura, forma, valor);
				return null;
			});
			var cobrancas = asaas.cobrancasDaAssinatura(asaasAssinatura);
			for (JsonNode c : cobrancas) {
				var aplicado = cobranca.naTransacao(() -> aplicador.aplicar(c));
				aplicador.depois(aplicado);
			}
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

	private static String exigirId(JsonNode no) {
		JsonNode id = no.get("id");
		if (id == null || !id.isString() || id.asString().isBlank()) {
			throw new FalhaNoAsaas("O Asaas respondeu sem id", 0, true);
		}
		return id.asString();
	}

	private String linkDaPrimeira(long clienteId) {
		return ContextoDoCliente.naCamadaDaEquipe(() -> {
			FatosDaCobranca f = Objects.requireNonNull(repositorio.fatos(clienteId));
			return f.pagamentos().stream().filter(p -> p.linkFatura() != null && ("pendente".equals(p.estado()) || "atrasado".equals(p.estado())))
					.reduce((a, b) -> b).map(FatosDaCobranca.Pagamento::linkFatura).orElse(null);
		});
	}
}
