package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.springframework.test.context.DynamicPropertyRegistry;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;

/**
 * {@link BaseDaEmpresa} no transporte GATEWAY: {@code ATENDIMENTO_LLM_MODO=gateway}, as 6 obrigatórias apontando para o
 * {@link GatewayFalso} (a chave é {@code bytes(range(32))}) e a empresa falsa do v1 NÃO configurada (ATENDIMENTO_LLM_URL fica fora,
 * como manda o gateway.py:183).
 */
public abstract class BaseDoGateway extends BaseDaEmpresa {

	/** O gateway contra o GatewayFalso, com {@code extras} (NOME=valor) sobrescrevendo o padrão. */
	public static void gateway(DynamicPropertyRegistry registro, String... extras) {
		gatewayCom(registro, GatewayFalso.compartilhado().url(), extras);
	}

	public static void gatewayCom(DynamicPropertyRegistry registro, String url, String... extras) {
		var vars = new java.util.LinkedHashMap<String, String>();
		vars.put("ATENDIMENTO_LLM_MODO", "gateway");
		vars.put("ATENDIMENTO_GATEWAY_URL", url);
		vars.put("ATENDIMENTO_GATEWAY_CLIENT_ID", GatewayFalso.CLIENT_ID);
		vars.put("ATENDIMENTO_GATEWAY_CLIENT_SECRET", GatewayFalso.CLIENT_SECRET);
		vars.put("ATENDIMENTO_GATEWAY_CHAVE", GatewayFalso.CHAVE_B64);
		vars.put("ATENDIMENTO_GATEWAY_RETORNO_TOKEN", GatewayFalso.RETORNO_TOKEN);
		vars.put("ATENDIMENTO_URL_PUBLICA", GatewayFalso.URL_PUBLICA);
		for (String e : extras) {
			int i = e.indexOf('=');
			vars.put(e.substring(0, i), e.substring(i + 1));
		}
		vars.forEach((k, v) -> registro.add(AmbienteDeTeste.PREFIXO + k, () -> v));
	}

	/** Uma conversa do módulo semeada (o jid da espera sai dela, gateway.py:856-860) e o pedido v1 dela. */
	protected long conversaDoPedido() {
		return semearConversa(numA, CLI, "Maria", "ia");
	}

	protected CompletableFuture<Resultado> iniciar(Map<String, Object> pedido, long conversaId) {
		return chamarEmSegundoPlano(pedido, conversaId);
	}

	/** Espera o recibo do pedido ser aplicado (a espera tem o mensagemId). */
	protected void esperarRecibo(String idPedido) {
		esperarAte(() -> esperas.mensagemIdDe(idPedido) != null, 15);
	}

	/** Espera o pedido entrar no gateway (a integração chegou) e devolve o idPedido do envelope. */
	protected String esperarIntegracoes(int n) {
		esperarAte(() -> gwFalso.integracoes().size() >= n, 15);
		return String.valueOf(gwFalso.integracoes().get(n - 1).envelope().get("idPedido"));
	}

	/** Chama a empresa real, espera o recibo, entrega o retorno pelo callback e devolve o resultado. */
	protected Resultado chamarComRetorno(Map<String, Object> pedido, Map<String, Object> camposDoRetorno) throws Exception {
		var f = chamarEmSegundoPlano(pedido, 77L);
		String id = (String) pedido.get("pedido_id");
		esperarRecibo(id);
		enviarRetorno(id, camposDoRetorno);
		return esperarResultado(f);
	}

	/** Todas as linhas de todas as tabelas, como um texto só (a varredura da sentinela, CA13.21). */
	protected String tudoDoBanco() {
		var sb = new StringBuilder();
		for (String t : jdbc.sql(
				"SELECT tablename FROM pg_tables WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history' AND has_table_privilege(format('%I.%I', schemaname, tablename), 'SELECT') ORDER BY tablename")
				.query(String.class).list()) {
			sb.append(t).append(':').append(jdbc.sql("SELECT * FROM \"" + t + "\"").query().listOfRows()).append('\n');
		}
		return sb.toString();
	}

	protected int enviarRetorno(String idPedido, Map<String, Object> campos) throws Exception {
		var r = retorno(GatewayFalso.corpoDoRetorno(idPedido, campos));
		assertThat(texto(r)).isEqualTo("{\"ok\":true}");
		return r.getResponse().getStatus();
	}
}
