package br.com.confirmia.assistente.atendimento;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Base dos testes da spec 13b: a empresa real da 13a (síncrono ou gateway, conforme o {@code @DynamicPropertySource} da subclasse) mais
 * as duas rotas do painel, com a sessão pelo token de teste. Dado sintético: telefones 5500000000NNN.
 */
public abstract class BaseDaIntegracao extends BaseDoGateway {

	public static final String ROTA = "/api/atendimento/integracao";
	public static final String ROTA_TESTAR = "/api/atendimento/integracao/testar";

	@Autowired
	protected ControleDoTesteDaEmpresa controle;
	@Autowired
	protected IntegracaoDoPainel painel;

	@BeforeEach
	void zerarOControle() {
		controle.zerar();
	}

	protected String comFuncao(String login, String nivel) {
		return tokenDoUsuario(criarUsuario(login, Map.of("atendimento_integracao", nivel)));
	}

	protected MvcResult lerSituacao(String token) {
		return chamar(pedido(ROTA, token));
	}

	protected MvcResult testar(String token) {
		var b = MockMvcRequestBuilders.post(ROTA_TESTAR);
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		return chamar(b);
	}

	/** Um pedido com erro em atendimento_pedido, o mais novo por último (id crescente). */
	protected void semearErro(long conversaIgnorada, String pedidoId, String provedor, String transporte, String erro, Integer http, Integer duracao,
			String gatewayStatus, String iniciadoEm, String concluidoEm) {
		// o índice único parcial deixa um pedido aberto por conversa: cada erro nasce na sua
		long conversaId = semearConversa(numA, "55001" + String.format("%08d", Math.abs(pedidoId.hashCode()) % 100000000) + SUFIXO, "Cliente", "ia");
		jdbc.sql("INSERT INTO atendimento_pedido (pedido_id, conversa_id, modo, iniciado_em, concluido_em, duracao_ms, http_status, erro, provedor, "
				+ "transporte, gateway_status) VALUES (?, ?, 'real', ?, ?, ?, ?, ?, ?, ?, ?)")
			.params(pedidoId, conversaId, iniciadoEm, concluidoEm, duracao, http, erro, provedor, transporte, gatewayStatus).update();
	}

	protected int pedidosGravados() {
		return contar("atendimento_pedido", "");
	}
}
