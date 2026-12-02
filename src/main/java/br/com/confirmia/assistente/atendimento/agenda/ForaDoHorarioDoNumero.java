package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.ForaDoHorario;
import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.tempo.HorarioSemanal;

/**
 * A regra "fora do horário de atendimento" da agenda (AG8, DG8.3) com o {@code horario_json} e o fuso do número da conversa: o momento fora do horário é feriado (o dia está nos feriados do
 * horário), fim de semana (sábado ou domingo) ou noite (qualquer outro), nessa ordem. Número sem horário configurado (nenhuma faixa em dia nenhum), horário ou fuso inválido: nada conta como fora,
 * porque não se inventa horário. Cada regra devolvida lê as configurações uma vez só (os indicadores consultam muitos momentos).
 */
@Component
@NoPerfilAtendimento
public class ForaDoHorarioDoNumero {

	private record Horario(Map<String, Object> horario, ZoneId fuso) {
	}

	private final ConfigDoAtendimento config;

	ForaDoHorarioDoNumero(ConfigDoAtendimento config) {
		this.config = config;
	}

	/** Uma regra nova para um cálculo: lê as configurações dos números do cliente do contexto na primeira consulta. */
	public ForaDoHorario regra() {
		return new Regra(config);
	}

	private static final class Regra implements ForaDoHorario {

		private final ConfigDoAtendimento config;
		private @Nullable Map<Long, ConfigDoAtendimento.Config> configs;
		private final Map<Long, java.util.Optional<Horario>> preparados = new HashMap<>();

		Regra(ConfigDoAtendimento config) {
			this.config = config;
		}

		@Override
		public @Nullable Categoria categoria(long numeroId, Instant quando) {
			Horario h = preparados.computeIfAbsent(numeroId, this::preparar).orElse(null);
			if (h == null) {
				return null;
			}
			ZonedDateTime local = quando.atZone(h.fuso());
			if (HorarioSemanal.dentro(h.horario(), h.fuso(), local)) {
				return null;
			}
			if (HorarioSemanal.feriadosDe(h.horario()).contains(local.toLocalDate().toString())) {
				return Categoria.FERIADO;
			}
			return local.getDayOfWeek().getValue() >= 6 ? Categoria.FIM_DE_SEMANA : Categoria.NOITE;
		}

		private java.util.Optional<Horario> preparar(long numeroId) {
			if (configs == null) {
				configs = config.configs(null);
			}
			ConfigDoAtendimento.Config c = configs.get(numeroId);
			if (c == null || c.horarioJson() == null || c.horarioJson().isBlank()) {
				return java.util.Optional.empty();
			}
			try {
				Map<String, Object> horario = HorarioSemanal.validarHorario(JsonDoPythonLido.ler(c.horarioJson()));
				ZoneId fuso = HorarioSemanal.fusoDe(c.fuso());
				boolean temFaixa = false;
				for (int d = 0; d < HorarioSemanal.DIAS.size(); d++) {
					temFaixa |= !HorarioSemanal.faixasDoDia(horario, d).isEmpty();
				}
				return fuso == null || !temFaixa ? java.util.Optional.empty() : java.util.Optional.of(new Horario(horario, fuso));
			}
			catch (RuntimeException invalido) {
				return java.util.Optional.empty();
			}
		}
	}
}
