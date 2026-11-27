package br.com.confirmia.assistente.atendimento.retomada;

import java.time.ZonedDateTime;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import org.jspecify.annotations.Nullable;

/**
 * Quando uma tentativa da retomada sai (D3), pura. O vencimento é a última mensagem da clínica mais {@code apos_dias} dias (dias de calendário no fuso
 * do número). O sorteio de 0 a 30 min é <b>derivado</b> da conversa, da sequência e da tentativa, não sorteado a cada volta: o laço roda a cada 60 s
 * e o instante tem de ser o mesmo em todas elas, sem guardar nada em memória.
 * <ul>
 * <li>Vence dentro da janela: sai no vencimento mais o sorteio; se o sorteio passa do fim da janela, na próxima abertura.</li>
 * <li>Vence fora da janela (ou em dia fechado, domingo, feriado): na próxima abertura mais o sorteio.</li>
 * </ul>
 */
public final class AgendaDaRetomada {

	/** O sorteio vai de 0 a este valor, em minutos, inclusive. */
	public static final int SORTEIO_MAX_MIN = 30;

	private AgendaDaRetomada() {
	}

	/** Os minutos do sorteio da tentativa: estável para a mesma conversa, sequência e tentativa. */
	public static int sorteioEmMinutos(long conversaId, String inicioDaSequencia, int tentativa) {
		byte[] resumo;
		try {
			resumo = MessageDigest.getInstance("SHA-256").digest((conversaId + "|" + inicioDaSequencia + "|" + tentativa).getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ausente) {
			throw new IllegalStateException(ausente);
		}
		// Os 8 primeiros bytes, sem sinal, mod 31: cada entrada pesa igual (o Objects.hash multiplicava a conversa por 31^2 e a anulava no mod 31)
		long mistura = 0;
		for (int i = 0; i < 8; i++) {
			mistura = (mistura << 8) | (resumo[i] & 0xFF);
		}
		return (int) Long.remainderUnsigned(mistura, SORTEIO_MAX_MIN + 1);
	}

	/** O instante em que a tentativa pode sair, ou nulo se a janela nunca abre. */
	public static @Nullable ZonedDateTime instante(ZonedDateTime vencimento, int sorteioMin, JanelaDaRetomada janela) {
		if (janela.aberta(vencimento)) {
			ZonedDateTime candidato = vencimento.plusMinutes(sorteioMin);
			return janela.aberta(candidato) ? candidato : janela.aPartirDe(candidato);
		}
		ZonedDateTime abertura = janela.aPartirDe(vencimento);
		return abertura == null ? null : abertura.plusMinutes(sorteioMin);
	}
}
