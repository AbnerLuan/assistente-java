package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Os textos da equipe pelo WhatsApp (AG7): a resposta fixa de falha, o aviso de limite e as linhas curtas do que foi feito (DG7.6), montadas pelo servidor a partir do compromisso: o modelo nunca
 * escreve o resultado de uma escrita. Só nome, horário, serviço e profissional; nunca observação nem telefone.
 */
final class TextosDoGrupo {

	static final String FALHA = "Não consegui fazer isso agora. Tente de novo ou use o painel.";
	static final String COMANDO_LONGO = "O pedido ficou grande demais. Escreva um comando mais curto.";
	static final String LIMITE = "Muitos pedidos seguidos; tente daqui a pouco.";
	static final int LINHAS_DO_DIA = 25;

	private static final List<String> SEMANA = List.of("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo");

	private TextosDoGrupo() {
	}

	private static String abreviado(int diaDaSemana) {
		return SEMANA.get(diaDaSemana - 1).substring(0, 3);
	}

	/** "qui 12/12 15:00". */
	static String horario(Instant inicio, ZoneId fuso) {
		ZonedDateTime l = inicio.atZone(fuso);
		return String.format("%s %02d/%02d %02d:%02d", abreviado(l.getDayOfWeek().getValue()), l.getDayOfMonth(), l.getMonthValue(), l.getHour(),
				l.getMinute());
	}

	/** "qui 12/12 15:00" ou, no mesmo dia, "sex 13/12 13:00–18:00"; em dias diferentes, "sex 13/12 13:00 – sáb 14/12 09:00". */
	static String periodo(Instant inicio, Instant fim, ZoneId fuso) {
		ZonedDateTime a = inicio.atZone(fuso);
		ZonedDateTime b = fim.atZone(fuso);
		if (a.toLocalDate().equals(b.toLocalDate())) {
			return horario(inicio, fuso) + "–" + String.format("%02d:%02d", b.getHour(), b.getMinute());
		}
		return horario(inicio, fuso) + " – " + horario(fim, fuso);
	}

	/** "Quinta 12/12". */
	static String dia(java.time.LocalDate data) {
		String nome = SEMANA.get(data.getDayOfWeek().getValue() - 1);
		return Character.toUpperCase(nome.charAt(0)) + nome.substring(1) + String.format(" %02d/%02d", data.getDayOfMonth(), data.getMonthValue());
	}

	/** O trecho comum: {@code Ana · qui 12/12 15:00 · limpeza de pele · Carla} (serviço e profissional só se houver). */
	static String compromisso(String nome, Instant inicio, ZoneId fuso, @Nullable String servico, @Nullable String profissional) {
		var s = new StringBuilder(nome).append(" · ").append(horario(inicio, fuso));
		if (servico != null && !servico.isBlank()) {
			s.append(" · ").append(servico);
		}
		if (profissional != null && !profissional.isBlank()) {
			s.append(" · ").append(profissional);
		}
		return s.toString();
	}

	static String linhaDoBloqueio(String periodo, @Nullable String recurso, int compromissosNoPeriodo) {
		var s = new StringBuilder("🔒 Bloqueado: ").append(periodo).append(" · ").append(recurso == null ? "agenda inteira" : recurso);
		if (compromissosNoPeriodo > 0) {
			s.append(" (").append(compromissosNoPeriodo).append(compromissosNoPeriodo == 1 ? " compromisso" : " compromissos")
					.append(" no período: veja no painel)");
		}
		return s.toString();
	}

	/** O dia: o título e até {@link #LINHAS_DO_DIA} linhas, depois "e mais N". */
	static String listaDoDia(String dia, List<String> linhas) {
		if (linhas.isEmpty()) {
			return "📋 " + dia + ": nada marcado.";
		}
		var s = new StringBuilder("📋 ").append(dia).append(":");
		for (int i = 0; i < Math.min(LINHAS_DO_DIA, linhas.size()); i++) {
			s.append('\n').append(linhas.get(i));
		}
		if (linhas.size() > LINHAS_DO_DIA) {
			s.append("\ne mais ").append(linhas.size() - LINHAS_DO_DIA);
		}
		return s.toString();
	}
}
