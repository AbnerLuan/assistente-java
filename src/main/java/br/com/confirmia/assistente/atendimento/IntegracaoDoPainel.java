package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.nucleo.ErroHttp;
import br.com.confirmia.assistente.nucleo.NoPerfilAtendimento;

/**
 * A integração técnica do painel (spec 17 e 28, rotas.py:910-1031): a situação sem nenhum segredo e o "Testar integração". As respostas
 * saem com a ordem das chaves do {@code dict} do Python (D5).
 */
@Component
@NoPerfilAtendimento
public class IntegracaoDoPainel {

	public static final int LIMITE_ERROS_INTEGRACAO = 20;
	private static final String COLUNAS = "coalesce(concluido_em, iniciado_em) AS em, pedido_id, modo, http_status, duracao_ms, erro";

	private final EscolhaDoProvedor provedor;
	private final ProvedorDoAtendimento concorrencia;
	private final ConfigDaEmpresa config;
	private final ClienteDoEndpoint endpoint;
	private final ClienteDoGateway gateway;
	private final TokenDoGateway token;
	private final EsperasDoGateway esperas;
	private final ControleDoTesteDaEmpresa controle;
	private final ErroParaOPainel erroParaOPainel;
	private final ExplicacaoDoErro explicacao;
	private final PedidoDeTeste pedidoDeTeste;
	private final PrazosDaEmpresa prazos;
	private final JdbcClient jdbc;

	IntegracaoDoPainel(EscolhaDoProvedor provedor, ProvedorDoAtendimento concorrencia, ConfigDaEmpresa config, ClienteDoEndpoint endpoint,
			ClienteDoGateway gateway, TokenDoGateway token, EsperasDoGateway esperas, ControleDoTesteDaEmpresa controle,
			ErroParaOPainel erroParaOPainel, ExplicacaoDoErro explicacao, PedidoDeTeste pedidoDeTeste, PrazosDaEmpresa prazos, JdbcClient jdbc) {
		this.provedor = provedor;
		this.concorrencia = concorrencia;
		this.config = config;
		this.endpoint = endpoint;
		this.gateway = gateway;
		this.token = token;
		this.esperas = esperas;
		this.controle = controle;
		this.erroParaOPainel = erroParaOPainel;
		this.explicacao = explicacao;
		this.pedidoDeTeste = pedidoDeTeste;
		this.prazos = prazos;
		this.jdbc = jdbc;
	}

	private List<Map<String, Object>> erros(String sql) {
		var saida = new ArrayList<Map<String, Object>>();
		for (var linha : jdbc.sql(sql).param(LIMITE_ERROS_INTEGRACAO).query().listOfRows()) {
			var item = new LinkedHashMap<String, Object>();
			for (String coluna : List.of("em", "pedido_id", "modo", "http_status", "duracao_ms")) {
				item.put(coluna, linha.get(coluna));
			}
			item.put("erro", erroParaOPainel.de((String) linha.get("erro")));
			if (linha.containsKey("gateway_status")) {
				item.put("gateway_status", linha.get("gateway_status"));
			}
			saida.add(item);
		}
		return saida;
	}

	private static boolean definido(String valor) {
		return valor != null && !valor.isEmpty();
	}

	/** {@code GET /api/atendimento/integracao}. */
	public Map<String, Object> situacao() {
		var comum = new LinkedHashMap<String, Object>();
		comum.put("provedor", provedor.nuvemAtiva() ? EscolhaDoProvedor.NUVEM : EscolhaDoProvedor.EMPRESA);
		comum.put("configurado", provedor.configurado());
		comum.put("timeout_s", ContratoDaResposta.PRAZO_TOTAL.toSeconds());
		comum.put("concorrencia", concorrencia.concorrencia());
		comum.put("versao_contrato", MontagemDoPedido.VERSAO_CONTRATO);
		if (provedor.nuvemAtiva()) {
			comum.put("url", null);
			comum.put("cabecalho_auth", null);
			comum.put("auth_definida", null);
			comum.put("erros", List.of());
			return comum;
		}
		if (config.gateway()) {
			comum.put("modo_integracao", ConfigDaEmpresa.GATEWAY);
			comum.put("versao_contrato", EnvelopeDoGateway.VERSAO_CONTRATO);
			comum.put("url", config.gatewayUrl() + "/integracao");
			comum.put("auth_url", config.gatewayUrl() + "/auth");
			comum.put("cabecalho_auth", null);
			comum.put("auth_definida", null);
			comum.put("client_id_definido", definido(config.clientId()));
			comum.put("client_secret_definido", definido(config.clientSecret()));
			comum.put("chave_definida", definido(config.chaveB64()));
			comum.put("url_retorno", !definido(config.urlPublica()) ? null : config.urlPublica() + "/gateway/retorno");
			comum.put("token_valido_ate", token.tokenValidoAte());
			comum.put("retornos_descartados", esperas.descartes());
			comum.put("erros", erros("SELECT " + COLUNAS + ", gateway_status FROM atendimento_pedido WHERE coalesce(erro, '') != '' "
					+ "AND provedor = 'empresa' AND transporte = 'gateway' ORDER BY id DESC LIMIT ?"));
			return comum;
		}
		comum.put("url", endpoint.urlPublica());
		comum.put("cabecalho_auth", config.authCabecalho());
		comum.put("auth_definida", definido(config.authValor()));
		comum.put("erros", erros("SELECT " + COLUNAS + " FROM atendimento_pedido WHERE coalesce(erro, '') != '' AND provedor = 'empresa' "
				+ "ORDER BY id DESC LIMIT ?"));
		return comum;
	}

	/** {@code POST /api/atendimento/integracao/testar}. */
	public Map<String, Object> testar() {
		if (provedor.nuvemAtiva()) {
			throw new ErroHttp(409, "Esta instalação não usa o endpoint da empresa");
		}
		if (config.gateway()) {
			controle.iniciar();
			try {
				return gateway.testar(pedidoDeTeste, explicacao);
			}
			finally {
				controle.terminar();
			}
		}
		if (!endpoint.configurado()) {
			throw new ErroHttp(409, "O endpoint da empresa ainda não está configurado no servidor");
		}
		controle.iniciar();
		Resultado resultado;
		try {
			resultado = endpoint.chamar(pedidoDeTeste.deTeste(UUID.randomUUID().toString()), PedidoDeTeste.CONVERSA_DE_TESTE, prazos.teste());
		}
		finally {
			controle.terminar();
		}
		// Montado pelo servidor, sem nada da resposta nem da credencial: não passa pela máscara
		String erro = explicacao.doEndpoint(resultado, prazos.teste());
		var saida = new LinkedHashMap<String, Object>();
		saida.put("ok", erro == null);
		saida.put("http_status", resultado.httpStatus());
		saida.put("duracao_ms", resultado.duracaoMs());
		saida.put("acao", resultado.acao());
		// Vêm da empresa: um endpoint que ecoe os cabeçalhos recebidos mostraria a credencial
		saida.put("mensagens", resultado.mensagens() != null && !resultado.mensagens().isEmpty()
				? resultado.mensagens().stream().map(endpoint::semSegredo).toList() : null);
		saida.put("motivo", resultado.motivo() != null && !resultado.motivo().isEmpty() ? endpoint.semSegredo(resultado.motivo()) : resultado.motivo());
		saida.put("erro", erro);
		return saida;
	}
}
