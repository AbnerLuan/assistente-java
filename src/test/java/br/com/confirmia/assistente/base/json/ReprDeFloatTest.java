package br.com.confirmia.assistente.base.json;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;

/**
 * D7 da spec 06: {@code ReprDeFloat.repr(double)} escreve o {@code repr} de {@code float} do Python (garantia 1: contrato
 * idêntico): dígitos mais curtos que voltam ao mesmo valor, notação científica abaixo de {@code 1e-4} ou a partir de
 * {@code 1e16}, e expoente com sinal e pelo menos dois dígitos. O Jackson escreveria {@code 5.0E-4} e {@code 1.0E300}. Os
 * valores esperados foram conferidos rodando o {@code repr} do Python 3.13. Interface: {@code public static String
 * repr(double)} (finito; NaN e infinito não saem em resposta).
 */
class ReprDeFloatTest {

	static Stream<Arguments> casos() {
		return Stream.of(Arguments.of(0.0, "0.0"), Arguments.of(-0.0, "-0.0"), Arguments.of(2.0, "2.0"),
				Arguments.of(0.1 + 0.2, "0.30000000000000004"), Arguments.of(0.0005, "0.0005"), Arguments.of(1e-05, "1e-05"),
				Arguments.of(1e16, "1e+16"), Arguments.of(1234567890123456.0, "1234567890123456.0"),
				Arguments.of(1e300, "1e+300"), Arguments.of(5e-324, "5e-324"), Arguments.of(1e15, "1000000000000000.0"),
				Arguments.of(9999999999999998.0, "9999999999999998.0"), Arguments.of(1e22, "1e+22"),
				Arguments.of(0.0001, "0.0001"), Arguments.of(0.00009999, "9.999e-05"),
				Arguments.of(123456789012345680.0, "1.2345678901234568e+17"),
				Arguments.of(Double.MAX_VALUE, "1.7976931348623157e+308"), Arguments.of(100.0, "100.0"),
				Arguments.of(12345.678, "12345.678"), Arguments.of(-1.5, "-1.5"), Arguments.of(2.5e-5, "2.5e-05"),
				Arguments.of(1.5e300, "1.5e+300"), Arguments.of(Double.MIN_NORMAL, "2.2250738585072014e-308"),
				Arguments.of(0.1, "0.1"), Arguments.of(1.0 / 3, "0.3333333333333333"), Arguments.of(1e-9, "1e-09"),
				Arguments.of(0.5, "0.5"), Arguments.of(4.35, "4.35"), Arguments.of(1e21, "1e+21"),
				Arguments.of(123456789.123456789, "123456789.12345679"), Arguments.of(9007199254740993.0, "9007199254740992.0"),
				Arguments.of(0.00012, "0.00012"), Arguments.of(3e-5, "3e-05"), Arguments.of(1e100, "1e+100"),
				Arguments.of(-1e-05, "-1e-05"), Arguments.of(-1e16, "-1e+16"), Arguments.of(1.0, "1.0"),
				Arguments.of(10.0, "10.0"), Arguments.of(1e2, "100.0"), Arguments.of(2.0E-3, "0.002"));
	}

	@ParameterizedTest(name = "{0} -> {1}")
	@MethodSource("casos")
	void d7_repr_de_float_do_python(double valor, String esperado) {
		assertThat(ReprDeFloat.repr(valor)).isEqualTo(esperado);
	}

	@Test
	void d7_o_texto_sempre_volta_ao_mesmo_valor_e_nunca_usa_E_maiusculo_nem_expoente_sem_sinal() {
		var rng = new Random(2026);
		for (int i = 0; i < 20_000; i++) {
			double v = Double.longBitsToDouble(rng.nextLong());
			if (Double.isNaN(v) || Double.isInfinite(v)) {
				continue;
			}
			String s = ReprDeFloat.repr(v);
			assertThat(Double.parseDouble(s)).as(s).isEqualTo(v);
			assertThat(s).doesNotContain("E");
			if (s.contains("e")) {
				assertThat(s).matches("-?[0-9](\\.[0-9]+)?e[+-][0-9]{2,3}");
			}
			else {
				assertThat(s).matches("-?[0-9]+\\.[0-9]+");
			}
		}
	}

	@Test
	void d7_a_fronteira_da_notacao_cientifica_e_1e_minus_4_e_1e16() {
		assertThat(ReprDeFloat.repr(0.0001)).isEqualTo("0.0001");
		assertThat(ReprDeFloat.repr(Math.nextDown(0.0001))).contains("e-05");
		assertThat(ReprDeFloat.repr(Math.nextDown(1e16))).doesNotContain("e");
		assertThat(ReprDeFloat.repr(1e16)).isEqualTo("1e+16");
	}
}
