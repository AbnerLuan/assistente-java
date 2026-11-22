package br.com.confirmia.assistente.atendimento;

import java.util.Map;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;

/**
 * A implementação real do encaixe {@link EmpresaDoAtendimento} (D2): o endpoint síncrono ou o gateway, conforme ATENDIMENTO_LLM_MODO
 * (provedor.py:61-111). Sem {@code @Primary}: a EmpresaDeTeste das specs 12a/12b prevalece nos testes dessas specs.
 */
@Component
@NoPerfilAtendimento
public class EmpresaDoAtendimentoReal implements EmpresaDoAtendimento {

	private final ConfigDaEmpresa config;
	private final ClienteDoEndpoint endpoint;
	private final ClienteDoGateway gateway;

	EmpresaDoAtendimentoReal(ConfigDaEmpresa config, ClienteDoEndpoint endpoint, ClienteDoGateway gateway) {
		this.config = config;
		this.endpoint = endpoint;
		this.gateway = gateway;
	}

	/** {@code gateway.ativo() or endpoint.configurado()} (provedor.py:72). */
	@Override
	public boolean configurado() {
		return config.gateway() || endpoint.configurado();
	}

	@Override
	public boolean gatewayAtivo() {
		return config.gateway();
	}

	@Override
	public String transporte() {
		return config.gateway() ? ConfigDaEmpresa.GATEWAY : ConfigDaEmpresa.SINCRONO;
	}

	/** Nunca lança, a não ser a interrupção da thread (o cancelamento da D6 da 12b). */
	@Override
	public ContratoDaResposta.Resultado chamar(Map<String, Object> pedido, long conversaId) {
		return config.gateway() ? gateway.chamar(pedido, conversaId) : endpoint.chamar(pedido, conversaId);
	}

	@Override
	public ContratoDaResposta.Resultado chamarComando(Map<String, Object> envelope) {
		return gateway.chamarComando(envelope);
	}
}
