package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.time.LocalDate;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.DoAsaas;
import br.com.confirmia.assistente.base.equipe.cobranca.FatosDaCobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.RepositorioDaCobranca;

/**
 * O que o Asaas cobra acompanha o que o cálculo diz (spec A, D6 e D15b): confere duas coisas e corrige só o que diverge. (1) A cobrança já gerada e ainda {@code pendente} (não
 * vencida): o valor esperado é o do vencimento dela (versão do preço e condições vigentes <b>naquela data</b>); diferente do valor no Asaas, atualiza o {@code value} da cobrança.
 * (2) A assinatura (os ciclos ainda não gerados): o valor esperado é o do próximo vencimento ainda não gerado; diferente do gravado, atualiza o {@code value} dela
 * <b>sem</b> mexer nas pendentes ({@code updatePendingPayments: false}). Cobrança paga ou vencida nunca é tocada. Falha: {@code valor_no_asaas_pendente = true} e a régua repete; o
 * {@code value} sai sempre do cálculo, então repetir é idempotente. Também cancela no Asaas a assinatura já cancelada aqui. É o {@link DoAsaas} da cobrança.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.cobranca.asaas.ativo", havingValue = "true")
public class AtualizacaoDoValorNoAsaas implements DoAsaas {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	private final ClienteDoAsaas asaas;
	private final RepositorioDaCobranca repositorio;
	private final RepositorioDoAsaas repositorioDoAsaas;
	private final Cobranca cobranca;

	AtualizacaoDoValorNoAsaas(ClienteDoAsaas asaas, RepositorioDaCobranca repositorio, RepositorioDoAsaas repositorioDoAsaas, Cobranca cobranca) {
		this.asaas = asaas;
		this.repositorio = repositorio;
		this.repositorioDoAsaas = repositorioDoAsaas;
		this.cobranca = cobranca;
	}

	@Override
	public void cancelarPendente(long assinaturaId) {
		cancelarDuplicada(assinaturaId);
		var asaasId = ContextoDoCliente.naCamadaDaEquipe(() -> repositorioDoAsaas.cancelamentoPendente(assinaturaId));
		if (asaasId.isEmpty()) {
			return;
		}
		try {
			asaas.cancelarAssinatura(asaasId.get());
			cobranca.naTransacao(() -> {
				repositorioDoAsaas.cancelamentoNoAsaasFeito(assinaturaId);
				return null;
			});
			LOG.info("Assinatura {} cancelada também no Asaas", assinaturaId);
		}
		catch (FalhaNoAsaas falha) {
			LOG.warn("O cancelamento no Asaas da assinatura {} falhou ({}); a régua repete", assinaturaId, falha.getMessage());
		}
	}

	/** A assinatura que um checkout nosso criou no Asaas em duplicidade (a cobrança já estava ligada a outra): cancelada lá, repetida pela régua até dar certo. */
	private void cancelarDuplicada(long assinaturaId) {
		var duplicada = ContextoDoCliente.naCamadaDaEquipe(() -> repositorioDoAsaas.duplicadaACancelar(assinaturaId));
		if (duplicada.isEmpty()) {
			return;
		}
		try {
			asaas.cancelarAssinatura(duplicada.get());
			cobranca.naTransacao(() -> {
				repositorioDoAsaas.duplicadaCancelada(assinaturaId);
				return null;
			});
			LOG.info("Assinatura {}: a assinatura em duplicidade do checkout foi cancelada no Asaas", assinaturaId);
		}
		catch (FalhaNoAsaas falha) {
			LOG.warn("O cancelamento no Asaas da assinatura em duplicidade do checkout (assinatura {}) falhou ({}); a régua repete", assinaturaId,
					falha.getMessage());
		}
	}

	@Override
	public void conferirValor(long assinaturaId) {
		FatosDaCobranca f = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.clienteDaAssinatura(assinaturaId).map(repositorio::fatos).orElse(null));
		if (f == null || f.assinatura().id() != assinaturaId || "cancelada".equals(f.assinatura().estado()) || f.assinatura().asaasAssinaturaId() == null) {
			return;
		}
		LocalDate hoje = cobranca.hoje();
		String asaasAssinatura = f.assinatura().asaasAssinaturaId();
		boolean falhou = false;
		LocalDate ultimoGerado = null;
		for (var p : f.pagamentos()) {
			if (!asaasAssinatura.equals(p.asaasAssinaturaId()) || "cancelado".equals(p.estado())) {
				continue;
			}
			if (ultimoGerado == null || p.vencimento().isAfter(ultimoGerado)) {
				ultimoGerado = p.vencimento();
			}
			if (!"pendente".equals(p.estado()) || p.vencimento().isBefore(hoje) || p.asaasCobrancaId() == null) {
				continue;
			}
			Long esperado = f.valorDoVencimento(p.vencimento());
			if (esperado == null || esperado <= 0 || esperado == p.valorCentavos()) {
				continue;
			}
			try {
				asaas.atualizarValorDaCobranca(p.asaasCobrancaId(), esperado);
				long pagamento = p.id();
				cobranca.naTransacao(() -> {
					repositorioDoAsaas.valorDaCobranca(pagamento, esperado);
					return null;
				});
			}
			catch (FalhaNoAsaas falha) {
				falhou = true;
				LOG.warn("A correção do valor da cobrança {} da assinatura {} falhou ({})", p.id(), assinaturaId, falha.getMessage());
			}
		}
		LocalDate proximo = ultimoGerado == null ? f.proximoVencimento(hoje)
				: "anual".equals(f.assinatura().periodicidade()) ? ultimoGerado.plusYears(1) : ultimoGerado.plusMonths(1);
		Long esperado = f.valorDoVencimento(proximo);
		if (esperado != null && esperado > 0 && !esperado.equals(f.assinatura().valorNoAsaasCentavos())) {
			try {
				asaas.atualizarValorDaAssinatura(asaasAssinatura, esperado);
				cobranca.naTransacao(() -> {
					repositorioDoAsaas.valorNoAsaas(assinaturaId, esperado, false);
					return null;
				});
			}
			catch (FalhaNoAsaas falha) {
				falhou = true;
				LOG.warn("A correção do valor da assinatura {} no Asaas falhou ({})", assinaturaId, falha.getMessage());
			}
		}
		boolean marca = falhou;
		cobranca.naTransacao(() -> {
			repositorioDoAsaas.valorNoAsaas(assinaturaId, null, marca);
			return null;
		});
	}
}
