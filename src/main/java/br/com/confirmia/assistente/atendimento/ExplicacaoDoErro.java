package br.com.confirmia.assistente.atendimento;

import java.time.Duration;
import java.util.Map;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O erro em português do teste do painel (endpoint.py:398-422 e gateway.py:979-1002). O texto é montado pelo servidor: nunca traz o corpo
 * da resposta, a URL nem o valor de uma credencial (só o NOME do cabeçalho), e por isso não passa pela máscara.
 */
@Component
@NoPerfilAtendimento
public class ExplicacaoDoErro {

	private final ConfigDaEmpresa config;
	private final PrazosDaEmpresa prazos;

	ExplicacaoDoErro(ConfigDaEmpresa config, PrazosDaEmpresa prazos) {
		this.config = config;
		this.prazos = prazos;
	}

	/** O {@code {prazo_s:g}} do Python: 30 vira "30", 0.5 vira "0.5". */
	static String g(Duration prazo) {
		double segundos = prazo.toNanos() / 1e9;
		if (segundos == Math.rint(segundos) && segundos < 1e6) {
			return Long.toString((long) segundos);
		}
		String texto = String.format(java.util.Locale.ROOT, "%.6g", segundos);
		if (texto.contains(".") && !texto.contains("e")) {
			texto = texto.replaceAll("0+$", "").replaceAll("\\.$", "");
		}
		return texto;
	}

	/** {@code endpoint.explicar}: null sem erro. */
	public String doEndpoint(Resultado resultado, Duration prazo) {
		String codigo = resultado.erro();
		Integer status = resultado.httpStatus();
		if (codigo == null) {
			return null;
		}
		return switch (codigo) {
			case "conexao" -> "não foi possível conectar ao endpoint (conexão recusada, endereço que não responde ou certificado inválido)";
			case "timeout" -> "o endpoint não respondeu em " + g(prazo) + " segundos";
			case "http_4xx" -> status != null && (status == 401 || status == 403)
					? "o endpoint respondeu HTTP " + status + ": a credencial foi recusada; confira o valor do cabeçalho "
							+ config.authCabecalho() + " no servidor"
					: "o endpoint respondeu HTTP " + status + ": recusou o pedido";
			case "http_5xx" -> "o endpoint respondeu HTTP " + status + ": erro no servidor da empresa";
			case "http_inesperado" -> "o endpoint respondeu HTTP " + status + "; o contrato espera 200 (redirecionamento não é seguido)";
			case "resposta_grande" -> "a resposta passou de " + ClienteDoEndpoint.LIMITE_CORPO / 1024 + " KB";
			case "json_invalido", "pedido_id_diferente", "fora_do_contrato" ->
				resultado.detalhe() != null && !resultado.detalhe().isEmpty() ? resultado.detalhe() : "a resposta está fora do contrato";
			default -> "falha inesperada ao chamar o endpoint";
		};
	}

	private static final Map<String, String> FIXOS = Map.of(
			"auth_conexao",
			"não foi possível conectar ao gateway para o login (conexão recusada, endereço que não responde, IP não liberado ou certificado inválido)",
			"auth_fora_do_contrato", "a resposta do login está fora do contrato (token ou segundosParaExpiracao)",
			"conexao", "não foi possível conectar ao gateway (conexão recusada, endereço que não responde, IP não liberado ou certificado inválido)",
			"cifra_invalida", "o recibo não decifra com a chave AES configurada",
			"recibo_invalido", "o recibo está fora do contrato (status, mensagemId ou idPedido)");

	/** {@code gateway.explicar}: null sem código. */
	public String doGateway(String codigo, Integer status, Duration prazo) {
		if (codigo == null) {
			return null;
		}
		String fixo = FIXOS.get(codigo);
		if (fixo != null) {
			return fixo;
		}
		return switch (codigo) {
			case "auth_4xx" -> "o login no gateway foi recusado (HTTP " + status + "): confira o client id e o client secret no servidor";
			case "auth_5xx" -> "o login no gateway respondeu HTTP " + status + ": erro no servidor da empresa";
			case "auth_timeout" -> "o login no gateway não respondeu em " + g(prazos.auth()) + " segundos";
			case "timeout" -> "o gateway não respondeu em " + g(prazo) + " segundos";
			case "http_4xx" -> "o gateway respondeu HTTP " + status + ": recusou o pedido";
			case "http_5xx" -> "o gateway respondeu HTTP " + status + ": erro no servidor da empresa";
			case "http_inesperado" -> "o gateway respondeu HTTP " + status + "; o contrato espera 200 (redirecionamento não é seguido)";
			case "resposta_grande" -> "a resposta passou de " + ClienteDoEndpoint.LIMITE_CORPO / 1024 + " KB";
			default -> "falha inesperada ao chamar o gateway";
		};
	}
}
