package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.RepositorioDaCobranca;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import tools.jackson.databind.JsonNode;

/**
 * "Sincronizar" um cliente (spec A, A2, D14): lê no Asaas as cobranças dele (as da assinatura e as avulsas) e aplica cada uma como a D10; é a conciliação de um cliente só, para a
 * equipe usar na hora. Cobrança de cliente que não conhecemos é ignorada. Só com {@code assistente.cobranca.asaas.ativo}.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.cobranca.asaas.ativo", havingValue = "true")
public class SincronizacaoDoAsaas {

	private final ClienteDoAsaas asaas;
	private final RepositorioDaCobranca repositorio;
	private final RepositorioDoAsaas repositorioDoAsaas;
	private final Cobranca cobranca;
	private final AplicadorDePagamentos aplicador;

	SincronizacaoDoAsaas(ClienteDoAsaas asaas, RepositorioDaCobranca repositorio, RepositorioDoAsaas repositorioDoAsaas, Cobranca cobranca,
			AplicadorDePagamentos aplicador) {
		this.asaas = asaas;
		this.repositorio = repositorio;
		this.repositorioDoAsaas = repositorioDoAsaas;
		this.cobranca = cobranca;
		this.aplicador = aplicador;
	}

	public Map<String, Object> sincronizar(long clienteId) {
		String asaasCliente = ContextoDoCliente.naCamadaDaEquipe(() -> {
			if (repositorio.fatos(clienteId) == null) {
				throw new ErroHttp(404, "O cliente não tem assinatura");
			}
			return repositorioDoAsaas.conta(clienteId).map(RepositorioDoAsaas.Conta::asaasClienteId).orElseThrow(() -> new ErroHttp(409, "nao_ligada"));
		});
		int aplicadas = 0;
		try {
			for (JsonNode c : asaas.cobrancasDoCliente(asaasCliente)) {
				var aplicado = cobranca.naTransacao(() -> aplicador.aplicar(c));
				aplicador.depois(aplicado);
				if (!aplicado.ignorado()) {
					aplicadas++;
				}
			}
		}
		catch (FalhaNoAsaas falha) {
			throw new ErroHttp(502, "asaas_indisponivel");
		}
		var fatos = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.fatos(clienteId));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("pagamentos", aplicadas);
		saida.put("estado", fatos == null ? null : fatos.assinatura().estado());
		return saida;
	}
}
