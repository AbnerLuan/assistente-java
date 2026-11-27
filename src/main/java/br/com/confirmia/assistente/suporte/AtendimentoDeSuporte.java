package br.com.confirmia.assistente.suporte;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.erro.Erros;
import br.com.confirmia.assistente.base.erro.Pydantic;
import tools.jackson.databind.JsonNode;

/**
 * O corpo do registro de atendimento do suporte (spec Suporte, S2, D6 e D7; validação no padrão da ADR-005, 422 com {@code loc}, campo extra proibido): {@code em} opcional (padrão
 * agora; hora de parede no fuso da instalação, nunca no futuro nem antes de 31 dias), {@code canal}, {@code minutos} de 1 a 480 e {@code resumo} de 1 a 500 caracteres. O resumo é
 * texto livre e pode ter dado de saúde por descuido: o {@code toString} nunca o mostra, para ele não sair em log por acidente.
 */
record AtendimentoDeSuporte(OffsetDateTime em, String canal, int minutos, String resumo) {

	static final List<String> CANAIS = List.of("whatsapp", "ligacao", "reuniao", "outro");
	static final int MINUTOS_MINIMO = 1;
	static final int MINUTOS_MAXIMO = 480;
	static final int RESUMO_MAXIMO = 500;
	static final Duration ATE_QUANTO_PARA_TRAS = Duration.ofDays(31);
	private static final Set<String> CAMPOS = Set.of("em", "canal", "minutos", "resumo");

	@Override
	public String toString() {
		return "AtendimentoDeSuporte[canal=" + canal + ", minutos=" + minutos + "]";
	}

	static @Nullable AtendimentoDeSuporte ler(JsonNode corpo, Erros erros, Clock relogio) {
		var base = Pydantic.loc("body");
		JsonNode objeto = Pydantic.objeto(erros, base, corpo);
		if (objeto == null) {
			return null;
		}
		int antes = erros.tamanho();
		LocalDateTime agora = LocalDateTime.now(relogio).truncatedTo(ChronoUnit.SECONDS);
		LocalDateTime em = agora;
		JsonNode noEm = objeto.get("em");
		if (noEm != null && !noEm.isNull()) {
			em = instante(erros, Pydantic.loc(base, "em"), noEm, agora);
		}
		String canal = null;
		if (objeto.has("canal")) {
			canal = Pydantic.literal(erros, Pydantic.loc(base, "canal"), objeto.get("canal"), CANAIS);
		}
		else {
			Pydantic.faltando(erros, Pydantic.loc(base, "canal"));
		}
		Long minutos = null;
		if (objeto.has("minutos")) {
			minutos = Pydantic.inteiro(erros, Pydantic.loc(base, "minutos"), objeto.get("minutos"), MINUTOS_MINIMO, MINUTOS_MAXIMO);
		}
		else {
			Pydantic.faltando(erros, Pydantic.loc(base, "minutos"));
		}
		String resumo = null;
		if (objeto.has("resumo")) {
			var loc = Pydantic.loc(base, "resumo");
			if (!Pydantic.surrogateSolto(erros, loc, objeto.get("resumo"))) {
				resumo = Pydantic.texto(erros, loc, objeto.get("resumo"), true, 1, RESUMO_MAXIMO, null);
			}
		}
		else {
			Pydantic.faltando(erros, Pydantic.loc(base, "resumo"));
		}
		Pydantic.extraProibido(erros, base, objeto, CAMPOS);
		if (erros.tamanho() > antes || em == null || canal == null || minutos == null || resumo == null) {
			return null;
		}
		return new AtendimentoDeSuporte(em.atZone(relogio.getZone()).toOffsetDateTime(), canal, minutos.intValue(), resumo);
	}

	private static @Nullable LocalDateTime instante(Erros erros, List<Object> loc, JsonNode no, LocalDateTime agora) {
		if (!no.isString()) {
			erros.adicionar(loc, "Input should be a valid datetime");
			return null;
		}
		LocalDateTime em;
		try {
			em = LocalDateTime.parse(no.asString().strip());
		}
		catch (DateTimeParseException ilegivel) {
			erros.adicionar(loc, "Input should be a valid datetime, invalid datetime separator or format (AAAA-MM-DDTHH:MM:SS)");
			return null;
		}
		if (em.isAfter(agora)) {
			erros.adicionar(loc, "Input should be in the past");
			return null;
		}
		if (em.isBefore(agora.minus(ATE_QUANTO_PARA_TRAS))) {
			erros.adicionar(loc, "Input should be within the last 31 days");
			return null;
		}
		return em;
	}
}
