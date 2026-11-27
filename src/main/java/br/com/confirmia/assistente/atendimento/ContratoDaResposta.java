package br.com.confirmia.assistente.atendimento;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * O que a decisão do provedor precisa cumprir (endpoint.py:118-130 e 238-339): {@link Resultado}, {@link #validar}, {@link #motivo}
 * e {@link #textoGravavel}. Serve ao endpoint da empresa (spec 13) e à IA na nuvem. Nada do corpo recebido vai para o log.
 */
public final class ContratoDaResposta {

	private static final Logger log = LoggerFactory.getLogger(ContratoDaResposta.class);

	public static final List<String> ACOES = List.of("responder", "nao_responder", "transferir");
	public static final int MAX_MENSAGENS = 3;
	public static final int LIMITE_TEXTO = 10000;
	public static final int LIMITE_MOTIVO = 200;
	public static final String SEM_MOTIVO = "(sem motivo)";
	/** endpoint.PRAZO_TOTAL_S (300 s). O prazo efetivo da chamada vem de assistente.atendimento.prazo-total. */
	public static final Duration PRAZO_TOTAL = Duration.ofSeconds(300);
	/** O {@code _QUEBRAS} do Python: CR, LF, VT, FF, U+001C a U+001E, NEL, U+2028 e U+2029, em sequência. */
	private static final Pattern QUEBRAS = Pattern.compile("[\\r\\n\\u000b\\u000c\\u001c\\u001d\\u001e\\u0085\\u2028\\u2029]+");

	/** endpoint.Resultado. Imutável; os {@code com*} devolvem cópia. */
	public record Resultado(String acao, List<String> mensagens, String motivo, String mensagemCliente, String erro,
			Integer httpStatus, Integer duracaoMs, String detalhe, String transporte, String gatewayMensagemId,
			String gatewayStatus, String aceitoEm, String retornoEm, boolean silenciosa, boolean semInteresse,
			@Nullable ProximoPasso proximoPasso) {

		/** Sem o {@code sem_interesse} de {@code decidir} (VR, D4): o contrato de sempre. */
		public Resultado(String acao, List<String> mensagens, String motivo, String mensagemCliente, String erro, Integer httpStatus,
				Integer duracaoMs, String detalhe, String transporte, String gatewayMensagemId, String gatewayStatus, String aceitoEm,
				String retornoEm, boolean silenciosa) {
			this(acao, mensagens, motivo, mensagemCliente, erro, httpStatus, duracaoMs, detalhe, transporte, gatewayMensagemId, gatewayStatus,
					aceitoEm, retornoEm, silenciosa, false);
		}

		/** Sem o {@code proximo_passo} de {@code decidir} (VP, D13): o contrato de antes da fatia. */
		public Resultado(String acao, List<String> mensagens, String motivo, String mensagemCliente, String erro, Integer httpStatus,
				Integer duracaoMs, String detalhe, String transporte, String gatewayMensagemId, String gatewayStatus, String aceitoEm,
				String retornoEm, boolean silenciosa, boolean semInteresse) {
			this(acao, mensagens, motivo, mensagemCliente, erro, httpStatus, duracaoMs, detalhe, transporte, gatewayMensagemId, gatewayStatus,
					aceitoEm, retornoEm, silenciosa, semInteresse, null);
		}

		private static Resultado vazio() {
			return new Resultado(null, null, null, null, null, null, null, null, null, null, null, null, null, false);
		}

		public static Resultado comErro(String erro) {
			return new Resultado(null, null, null, null, erro, null, null, null, null, null, null, null, null, false);
		}

		/** Transferir sem mensagem ao cliente (recibo NAO_ASSOCIADO / FALHA_CADASTRO do gateway): o desvio de resultado.silenciosa. */
		public static Resultado silenciosa(String motivo) {
			return new Resultado("transferir", null, motivo, null, null, null, null, null, null, null, null, null, null, true);
		}

		private static Resultado comDetalhe(String erro, String detalhe) {
			return new Resultado(null, null, null, null, erro, null, null, detalhe, null, null, null, null, null, false);
		}

		public Resultado comHttp(int status) {
			return new Resultado(acao, mensagens, motivo, mensagemCliente, erro, status, duracaoMs, detalhe, transporte,
					gatewayMensagemId, gatewayStatus, aceitoEm, retornoEm, silenciosa, semInteresse, proximoPasso);
		}

		public Resultado comDuracao(int ms) {
			return new Resultado(acao, mensagens, motivo, mensagemCliente, erro, httpStatus, ms, detalhe, transporte,
					gatewayMensagemId, gatewayStatus, aceitoEm, retornoEm, silenciosa, semInteresse, proximoPasso);
		}

		public Resultado comSemInteresse() {
			return new Resultado(acao, mensagens, motivo, mensagemCliente, erro, httpStatus, duracaoMs, detalhe, transporte,
					gatewayMensagemId, gatewayStatus, aceitoEm, retornoEm, silenciosa, true, proximoPasso);
		}

		public Resultado comProximoPasso(@Nullable ProximoPasso resumo) {
			return new Resultado(acao, mensagens, motivo, mensagemCliente, erro, httpStatus, duracaoMs, detalhe, transporte,
					gatewayMensagemId, gatewayStatus, aceitoEm, retornoEm, silenciosa, semInteresse, resumo);
		}
	}

	private ContratoDaResposta() {
	}

	/** endpoint._texto_gravavel: false para surrogate solto (o SQLite do Python recusa gravar). */
	public static boolean textoGravavel(String valor) {
		return !PythonTexto.temSurrogateSolto(valor);
	}

	/** endpoint._motivo: sem texto válido, o {@link #SEM_MOTIVO}; quebras viram espaço; no máximo {@link #LIMITE_MOTIVO} caracteres. */
	public static String motivo(Object valor) {
		if (!(valor instanceof String texto) || !textoGravavel(texto)) {
			return SEM_MOTIVO;
		}
		String limpo = PythonTexto.strip(QUEBRAS.matcher(texto).replaceAll(" "));
		if (limpo.isEmpty()) {
			return SEM_MOTIVO;
		}
		return PythonTexto.tamanho(limpo) <= LIMITE_MOTIVO ? limpo : limpo.substring(0, limpo.offsetByCodePoints(0, LIMITE_MOTIVO));
	}

	/** O corpo HTTP 200 conferido pelo contrato (o {@code json.loads} dos bytes). Nunca lança. */
	public static Resultado validar(byte[] dados, String pedidoId) {
		Object corpo;
		try {
			corpo = JsonDoPythonLido.lerBytes(dados);
		}
		catch (RuntimeException | StackOverflowError invalido) {
			return Resultado.comDetalhe("json_invalido", "a resposta não é um JSON válido");
		}
		return conferir(corpo, pedidoId, false);
	}

	/** O mesmo, com o corpo já como objeto (a decisão da IA na nuvem). */
	public static Resultado validar(Map<String, Object> dados, String pedidoId) {
		return conferir(dados, pedidoId, false);
	}

	/**
	 * O mesmo, com o campo {@code proximo_passo} de {@code decidir} (VP, D13) reconhecido: só com {@code transferir}, com os três textos
	 * (o motivo passa a ser {@link ProximoPasso#MOTIVO}, seja qual for o texto livre que a IA mandou); em qualquer outro caso o campo deixa a resposta
	 * fora do contrato.
	 */
	public static Resultado validarComProximoPasso(Map<String, Object> dados, String pedidoId) {
		return conferir(dados, pedidoId, true);
	}

	private static Resultado conferir(Object lido, String pedidoId, boolean comProximoPasso) {
		if (!(lido instanceof Map<?, ?> corpo)) {
			return Resultado.comDetalhe("json_invalido", "a resposta é um JSON, mas não é um objeto");
		}
		if (pedidoId == null || !pedidoId.equals(corpo.get("pedido_id"))) {
			return Resultado.comDetalhe("pedido_id_diferente",
					"o campo pedido_id da resposta não é o mesmo do pedido (ou está faltando)");
		}
		Object acao = corpo.get("acao");
		if (!(acao instanceof String nome) || !ACOES.contains(nome)) {
			return Resultado.comDetalhe("fora_do_contrato",
					"o campo acao precisa ser " + String.join(", ", ACOES) + " (veio outro valor ou está faltando)");
		}
		String motivo = motivo(corpo.get("motivo"));
		ProximoPasso resumo = null;
		Object bruto = comProximoPasso ? corpo.get(ProximoPasso.CAMPO) : null;
		if (bruto != null) {
			resumo = "transferir".equals(nome) ? ProximoPasso.ler(bruto) : null;
			if (resumo == null) {
				return resumoInvalido();
			}
			// O motivo é do código: a IA escreve texto livre em motivo (as regras mandam), e o texto dela não vai a lugar nenhum
			motivo = ProximoPasso.MOTIVO;
		}
		if ("responder".equals(nome)) {
			return responder(corpo.get("mensagens"));
		}
		String mensagemCliente = null;
		if ("transferir".equals(nome)) {
			Object mensagem = corpo.get("mensagem_cliente");
			if (mensagem instanceof String texto && !PythonTexto.strip(texto).isEmpty() && textoGravavel(texto)) {
				if (PythonTexto.tamanho(texto) > LIMITE_TEXTO) {
					log.warn("Endpoint da empresa: mensagem_cliente do pedido {} com {} caracteres, ignorada", pedidoId,
							PythonTexto.tamanho(texto));
				}
				else {
					mensagemCliente = PythonTexto.strip(texto);
				}
			}
		}
		var resultado = new Resultado(nome, null, motivo, mensagemCliente, null, null, null, null, null, null, null, null, null, false);
		return resumo != null ? resultado.comProximoPasso(resumo) : resultado;
	}

	/** Fora do contrato: o {@code proximo_passo} de uma ação ou motivo que não o aceita, ou com campo faltando, vazio ou acima do limite. */
	private static Resultado resumoInvalido() {
		return Resultado.comDetalhe("fora_do_contrato", "o campo " + ProximoPasso.CAMPO
				+ " só vale em transferir, com nome, procedimento e preferencia_horario de até " + ProximoPasso.LIMITE_CAMPO + " caracteres");
	}

	private static Resultado responder(Object lista) {
		if (!(lista instanceof List<?> mensagens)) {
			return Resultado.comDetalhe("fora_do_contrato", "o campo mensagens precisa ser uma lista de textos");
		}
		if (mensagens.isEmpty() || mensagens.size() > MAX_MENSAGENS) {
			return Resultado.comDetalhe("fora_do_contrato", "o campo mensagens tem " + mensagens.size()
					+ " itens; o mínimo é 1 e o máximo é " + MAX_MENSAGENS);
		}
		var aparadas = new ArrayList<String>();
		int posicao = 0;
		for (Object m : mensagens) {
			posicao++;
			if (!(m instanceof String texto) || PythonTexto.strip(texto).isEmpty()) {
				return Resultado.comDetalhe("fora_do_contrato", "a mensagem " + posicao + " não é um texto ou está vazia");
			}
			if (PythonTexto.tamanho(texto) > LIMITE_TEXTO) {
				return Resultado.comDetalhe("fora_do_contrato", "a mensagem " + posicao + " tem " + PythonTexto.tamanho(texto)
						+ " caracteres; o máximo é " + LIMITE_TEXTO);
			}
			if (!textoGravavel(texto)) {
				return Resultado.comDetalhe("fora_do_contrato", "a mensagem " + posicao + " tem caractere inválido");
			}
			aparadas.add(PythonTexto.strip(texto));
		}
		return new Resultado("responder", List.copyOf(aparadas), null, null, null, null, null, null, null, null, null, null, null,
				false);
	}
}
