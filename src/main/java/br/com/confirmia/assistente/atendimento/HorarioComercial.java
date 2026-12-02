package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.tempo.HorarioSemanal;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Horário comercial por número (horario.py): {@code atendimento_config.horario_json} e {@code fuso}. O contrato com a empresa e o
 * modo so_fora_do_horario usam o mesmo cálculo.
 *
 * <pre>
 * {"seg": [["08:00", "12:00"], ["13:30", "18:00"]], ..., "dom": [], "feriados": ["2026-12-25"]}
 * </pre>
 *
 * {@code {}} = sempre fora do horário. Dia ausente = sem faixas. A faixa inclui o início e exclui o fim. O "agora" vem do
 * {@link Clock}, convertido para o fuso do número (D10). O fuso vale se passa no regex do Python e está em
 * {@link ZoneId#getAvailableZoneIds()} com a grafia exata (divergência aceita: nomes que só o tzdata do Python conhece).
 */
@Component
@NoPerfilAtendimento
public class HorarioComercial {

	/** Os dias da semana na ordem de {@code datetime.weekday()} (segunda = 0). */
	public static final List<String> DIAS = HorarioSemanal.DIAS;
	private static final Logger log = LoggerFactory.getLogger(HorarioComercial.class);

	/** O ValueError do horario.py. */
	public static class HorarioInvalido extends HorarioSemanal.HorarioInvalido {

		public HorarioInvalido(String mensagem) {
			super(mensagem);
		}
	}

	private final Clock relogio;

	HorarioComercial(Clock relogio) {
		this.relogio = relogio;
	}

	/** O horário normalizado (faixas em ordem, dias na ordem da semana e feriados sem repetição), ou HorarioInvalido. */
	public Map<String, Object> validarHorario(Object horario) {
		try {
			return HorarioSemanal.validarHorario(horario);
		}
		catch (HorarioSemanal.HorarioInvalido invalido) {
			throw new HorarioInvalido(Objects.requireNonNullElse(invalido.getMessage(), ""));
		}
	}

	public String validarFuso(Object fuso) {
		try {
			return HorarioSemanal.validarFuso(fuso);
		}
		catch (HorarioSemanal.HorarioInvalido invalido) {
			throw new HorarioInvalido(Objects.requireNonNullElse(invalido.getMessage(), ""));
		}
	}

	private static @Nullable ZoneId fusoDe(String fuso) {
		return HorarioSemanal.fusoDe(fuso);
	}

	/** O instante do Clock no fuso do número ({@code agora_utc().astimezone(ZoneInfo(fuso))}); null se o fuso é desconhecido. */
	private @Nullable ZonedDateTime agoraNoFuso(String fuso) {
		ZoneId zona = fusoDe(fuso);
		return zona == null ? null : ZonedDateTime.now(relogio).withZoneSameInstant(zona);
	}

	public boolean dentroAgora(ConfigDoAtendimento.Config config) {
		ZonedDateTime quando = agoraNoFuso(config.fuso());
		if (quando == null) {
			log.warn("Atendimento: fuso inválido na config do número {}: fora do horário", config.numeroId());
			return false;
		}
		return dentroDoHorario(config, quando);
	}

	/** {@code quando} em qualquer fuso: é convertido para o do número. Horário gravado inválido conta como fora, com log. */
	public boolean dentroDoHorario(ConfigDoAtendimento.Config config, ZonedDateTime quando) {
		return verificador(config).test(quando);
	}

	/**
	 * A conferência de dentroDoHorario com o horário e o fuso lidos uma vez só, para quem confere muitos momentos do mesmo
	 * número (os indicadores, spec 14).
	 */
	public Predicate<ZonedDateTime> verificador(ConfigDoAtendimento.Config config) {
		Map<String, Object> horario;
		try {
			String json = config.horarioJson();
			horario = validarHorario(JsonDoPythonLido.ler(json == null || json.isEmpty() ? "{}" : json));
		}
		catch (RuntimeException invalido) {
			avisarInvalido(config);
			return quando -> false;
		}
		ZoneId fuso = fusoDe(config.fuso());
		return quando -> {
			if (fuso == null) {
				avisarInvalido(config);
				return false;
			}
			return HorarioSemanal.dentro(horario, fuso, quando);
		};
	}

	private static void avisarInvalido(ConfigDoAtendimento.Config config) {
		log.warn("Atendimento: horário ou fuso inválido na config do número {}: fora do horário", config.numeroId());
	}
}
