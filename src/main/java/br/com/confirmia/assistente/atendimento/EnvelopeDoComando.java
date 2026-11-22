package br.com.confirmia.assistente.atendimento;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * O comando do contrato v2 (gateway.py:906-947): só o texto desta mensagem, sem histórico nem conversa. Sem {@code numeroComandos}
 * quando o número não tem telefone gravado e sem {@code nome} quando o WhatsApp não o mandou.
 */
public final class EnvelopeDoComando {

	public static final String ACAO_COMANDO = "RECEBER_COMANDO_COLABORADOR";

	private EnvelopeDoComando() {
	}

	/**
	 * O messageTimestamp da mensagem com o offset do processo; sem ele (ou inválido), agora. O {@code isinstance(x, int)} do Python
	 * exclui o bool, e o ano fora de 1..9999 é o ValueError/OverflowError do {@code fromtimestamp}.
	 */
	static String enviadaEm(Object timestamp, Clock relogio) {
		ZoneId zona = relogio.getZone();
		if (timestamp instanceof Long || timestamp instanceof Integer || timestamp instanceof BigInteger) {
			try {
				long segundos = timestamp instanceof BigInteger b ? b.longValueExact() : ((Number) timestamp).longValue();
				LocalDateTime local = LocalDateTime.ofInstant(Instant.ofEpochSecond(segundos), zona);
				if (local.getYear() >= 1 && local.getYear() <= 9999) {
					return MontagemDoPedido.comOffset(Tempo.formatar(local), zona);
				}
			}
			catch (ArithmeticException | java.time.DateTimeException fora) {
				// cai em "agora"
			}
		}
		return MontagemDoPedido.comOffset(Tempo.agora(relogio), zona);
	}

	/** {@code comando}: a linha do atendimento_comando (id_pedido, remetente, tipo); {@code telefoneDoNumero} do número de comandos. */
	public static Map<String, Object> montar(Map<String, Object> comando, String telefoneDoNumero, String autorNome, String texto,
			Object timestamp, String fuso, Clock relogio) {
		var envelope = new LinkedHashMap<String, Object>();
		envelope.put("versao", EnvelopeDoGateway.VERSAO_CONTRATO);
		envelope.put("acao", ACAO_COMANDO);
		envelope.put("idPedido", comando.get("id_pedido"));
		envelope.put("numeroRemetente", MontagemDoPedido.telefoneParaEmpresa(comando.get("remetente")));
		String telefone = telefoneDoNumero == null ? "" : telefoneDoNumero.replaceAll("[^0-9]", "");
		if (!telefone.isEmpty()) {
			envelope.put("numeroComandos", MontagemDoPedido.telefoneParaEmpresa(telefone));
		}
		if (autorNome != null && !autorNome.isEmpty()) {
			envelope.put("nome", autorNome);
		}
		envelope.put("mensagem", texto);
		envelope.put("tipo", comando.get("tipo"));
		envelope.put("enviadaEm", enviadaEm(timestamp, relogio));
		envelope.put("fuso", fuso);
		return envelope;
	}
}
