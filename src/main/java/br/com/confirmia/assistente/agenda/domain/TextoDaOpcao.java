package br.com.confirmia.assistente.agenda.domain;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import org.jspecify.annotations.Nullable;

/** O texto da opção (DA14): "quinta, 12/12, às 15:00, com Carla", no fuso da agenda; "com" sem artigo e só quando há mais de um profissional ativo. */
public final class TextoDaOpcao {

	private static final List<String> DIAS = List.of("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo");

	private TextoDaOpcao() {
	}

	public static String de(Instant inicio, ZoneId fuso, @Nullable String nomeDoProfissional, int profissionaisAtivos) {
		ZonedDateTime local = inicio.atZone(fuso);
		String texto = String.format("%s, %02d/%02d, às %02d:%02d", DIAS.get(local.getDayOfWeek().getValue() - 1), local.getDayOfMonth(), local.getMonthValue(),
				local.getHour(),
				local.getMinute());
		return nomeDoProfissional != null && profissionaisAtivos > 1 ? texto + ", com " + nomeDoProfissional : texto;
	}
}
