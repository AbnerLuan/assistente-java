package br.com.confirmia.assistente.atendimento.retomada;

import java.time.ZonedDateTime;
import java.util.Objects;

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
		return Math.floorMod(Objects.hash(conversaId, inicioDaSequencia, tentativa), SORTEIO_MAX_MIN + 1);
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
