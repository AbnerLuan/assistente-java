package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.LocalDateTime;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA10.6 (D6): Strptime reproduz o datetime.strptime(x, "%Y-%m-%dT%H:%M") do Python 3.13 (conferido no .venv do repo Python):
 * campos de 1 ou 2 dígitos, T sem diferenciar caixa, espaço antes do dia e da hora, dígitos Unicode só onde o regex tem \d
 * (os 4 do ano, o 2º do dia, da hora e do minuto, e hora e minuto de 1 dígito), e as mensagens "does not match format",
 * "unconverted data remains" e "out of range". Interface esperada: {@code public static LocalDateTime Strptime.analisar(String)}.
 */
class StrptimeTest {

	private static final String F = "'%Y-%m-%dT%H:%M'";

	private static String erroDe(String texto) {
		Throwable t = catchThrowable(() -> Strptime.analisar(texto));
		assertThat(t).as("deveria lançar para '" + texto + "'").isInstanceOf(RuntimeException.class);
		return t.getMessage();
	}

	static Stream<Arguments> aceitos() {
		return Stream.of(Arguments.of("2099-01-01T09:00", "2099-01-01T09:00"), Arguments.of("2099-1-1T9:5", "2099-01-01T09:05"),
				Arguments.of("2026-10-12T23:59", "2026-10-12T23:59"), Arguments.of("2099-12-31T00:00", "2099-12-31T00:00"),
				Arguments.of("2096-02-29T10:00", "2096-02-29T10:00"), Arguments.of("2099-01-01t09:00", "2099-01-01T09:00"),
				Arguments.of("2099-01- 1T09:00", "2099-01-01T09:00"), Arguments.of("2099-01-01T 9:05", "2099-01-01T09:05"),
				Arguments.of("٢٠٩٩-01-01T09:00", "2099-01-01T09:00"), Arguments.of("２０９９-01-01T09:00", "2099-01-01T09:00"),
				Arguments.of("𝟚𝟘𝟡𝟡-01-01T09:00", "2099-01-01T09:00"), Arguments.of("२०९९-01-01T09:00", "2099-01-01T09:00"),
				Arguments.of("2099-01-01T09:0٥", "2099-01-01T09:05"), Arguments.of("2099-01-01T1٩:00", "2099-01-01T19:00"),
				Arguments.of("2099-01-2٩T09:00", "2099-01-29T09:00"), Arguments.of("2099-01-01T٩:00", "2099-01-01T09:00"),
				Arguments.of("2099-01-01T09:٥", "2099-01-01T09:05"), Arguments.of("0001-01-01T00:00", "0001-01-01T00:00"),
				Arguments.of("9999-12-31T23:59", "9999-12-31T23:59"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("aceitos")
	void ca10_6_aceita_como_o_strptime(String texto, String esperado) {
		assertThat(Strptime.analisar(texto)).isEqualTo(LocalDateTime.parse(esperado));
	}

	@ParameterizedTest
	@ValueSource(strings = { "ontem", "", " ", "2099-13-01T09:00", "2099-01-32T09:00", "2099-01-01 09:00", "2099-01-01T24:00",
			"99-01-01T09:00", "20990-01-01T09:00", "2099/01/01T09:00", " 2099-01-01T09:00", "2099-01-01T09", "2099-01-01T:00", "T09:00",
			"2099-00-10T09:00", "2099-01-00T09:00", "2099-01-01T09:-1", "٢٠٩٩-٠١-٠١T٠٩:٠٠", "2099-٠١-01T09:00", "2099-01-01T٠٩:00",
			"2099-1-1 T09:00", "2099-01-01 T09:00", "2099-01-01T09: 5", "2099-01-01T9" })
	void ca10_6_nao_casa_com_o_formato(String texto) {
		assertThat(erroDe(texto)).isEqualTo("time data '" + texto + "' does not match format " + F);
	}

	static Stream<Arguments> sobras() {
		return Stream.of(Arguments.of("2099-01-01T09:00:00", ":00"), Arguments.of("2099-01-01T09:00Z", "Z"),
				Arguments.of("2099-01-01T09:60", "0"), Arguments.of("2099-01-01T09:00 ", " "), Arguments.of("2099-01-01T09:5x", "x"),
				Arguments.of("2099-01-01T09:00-03:00", "-03:00"), Arguments.of("2099-01-01T09:00.123", ".123"),
				Arguments.of("2099-01-01T09:00\n", "\n"), Arguments.of("2099-01-01T09:00\r", "\r"),
				Arguments.of("2099-01-01T09:00 ", " "), Arguments.of("２０９９-01-01T09:00x", "x"),
				Arguments.of("2099-01-01T09:٠٠", "٠"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("sobras")
	void ca10_6_sobra_dado_depois_do_formato(String texto, String resto) {
		assertThat(erroDe(texto)).isEqualTo("unconverted data remains: " + resto);
	}

	static Stream<Arguments> foraDoCalendario() {
		return Stream.of(Arguments.of("2099-02-30T09:00", "day is out of range for month"),
				Arguments.of("2100-02-29T10:00", "day is out of range for month"),
				Arguments.of("2099-04-31T09:00", "day is out of range for month"),
				Arguments.of("0000-01-01T00:00", "year 0 is out of range"));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("foraDoCalendario")
	void ca10_6_valor_fora_do_calendario_da_value_error(String texto, String mensagem) {
		assertThat(erroDe(texto)).isEqualTo(mensagem);
	}
}
