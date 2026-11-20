package br.com.confirmia.assistente.nucleo;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * D6 da spec 06: o leitor de número real estrito do {@code Pydantic}, o {@code StrictFloat} com {@code ge=0} e
 * {@code allow_inf_nan=False} do {@code limite_diario_usd}. Inteiro e real JSON passam; texto, bool, lista, objeto e nulo
 * dão {@code float_type} {@code Input should be a valid number}; negativo dá {@code greater_than_equal} {@code Input
 * should be greater than or equal to 0}; NaN, Infinity, -Infinity (e os que estouram o double, 1e400) dão
 * {@code finite_number} {@code Input should be a finite number}; {@code -0.0} passa como no Python. Valores conferidos
 * contra o pydantic do {@code .venv} do Python.
 *
 * <p>
 * Interface esperada: {@code public static Double Pydantic.realEstrito(Erros erros, List<Object> loc, JsonNode no, Double
 * minimo)}: devolve o valor ou, se inválido, registra o erro em {@link Erros} e devolve null ({@code minimo} null = sem
 * limite).
 */
class PydanticRealEstritoTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final List<Object> LOC = Pydantic.loc("body", "limite_diario_usd");

	private record Leitura(Double valor, List<ErroDeCampo> erros) {
	}

	private static Leitura ler(JsonNode no, Double minimo) {
		var erros = new Erros();
		Double valor = Pydantic.realEstrito(erros, LOC, no, minimo);
		List<ErroDeCampo> lista = List.of();
		try {
			erros.lancarSeHouver();
		}
		catch (ErroDeValidacao e) {
			lista = e.erros();
		}
		return new Leitura(valor, lista);
	}

	private static JsonNode no(Object valor) {
		return JSON.valueToTree(valor);
	}

	static Stream<Arguments> validos() {
		return Stream.of(Arguments.of(0, 0.0), Arguments.of(0.0, 0.0), Arguments.of(0.5, 0.5), Arguments.of(2, 2.0),
				Arguments.of(1e-9, 1e-9), Arguments.of(1e300, 1e300), Arguments.of(7L, 7.0),
				Arguments.of(new BigInteger("123456789012345678901234567890"), 1.2345678901234568e+29),
				Arguments.of(Double.MIN_VALUE, Double.MIN_VALUE), Arguments.of(Double.MAX_VALUE, Double.MAX_VALUE));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("validos")
	void d6_inteiro_e_real_passam_e_viram_double(Object bruto, double esperado) {
		var l = ler(no(bruto), 0.0);
		assertThat(l.erros()).isEmpty();
		assertThat(l.valor()).isEqualTo(esperado);
	}

	@Test
	void d6_menos_zero_passa_como_no_python() {
		var l = ler(no(-0.0), 0.0);
		assertThat(l.erros()).isEmpty();
		assertThat(l.valor()).isNotNull();
		assertThat(l.valor() == 0.0).isTrue();
	}

	static Stream<Object> naoNumeros() {
		return Stream.of("1.5", "abc", "", true, false, List.of(), java.util.Map.of(), List.of(1), java.util.Map.of("a", 1));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("naoNumeros")
	void d6_texto_bool_lista_e_objeto_dao_float_type(Object bruto) {
		var l = ler(no(bruto), 0.0);
		assertThat(l.valor()).isNull();
		assertThat(l.erros()).hasSize(1);
		var e = l.erros().getFirst();
		assertThat(e.tipo()).isEqualTo("float_type");
		assertThat(e.msg()).isEqualTo("Input should be a valid number");
		assertThat(e.loc()).isEqualTo(LOC);
	}

	@Test
	void d6_nulo_nao_e_numero_no_leitor_o_chamador_trata_o_null_do_campo_opcional() {
		var l = ler(no(null), 0.0);
		assertThat(l.valor()).isNull();
		assertThat(l.erros()).hasSize(1);
		assertThat(l.erros().getFirst().tipo()).isEqualTo("float_type");
	}

	@Test
	void d6_ausente_tambem_e_float_type() {
		var l = ler(null, 0.0);
		assertThat(l.valor()).isNull();
		assertThat(l.erros()).hasSize(1);
		assertThat(l.erros().getFirst().tipo()).isEqualTo("float_type");
	}

	static Stream<Arguments> negativos() {
		return Stream.of(Arguments.of(-1), Arguments.of(-0.0001), Arguments.of(-1e-300), Arguments.of(-1e300),
				Arguments.of(-5L), Arguments.of(new BigInteger("-123456789012345678901234567890")));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("negativos")
	void d6_negativo_da_greater_than_equal_com_a_mensagem_do_zero(Object bruto) {
		var l = ler(no(bruto), 0.0);
		assertThat(l.valor()).isNull();
		assertThat(l.erros()).hasSize(1);
		var e = l.erros().getFirst();
		assertThat(e.tipo()).isEqualTo("greater_than_equal");
		assertThat(e.msg()).isEqualTo("Input should be greater than or equal to 0");
		assertThat(e.loc()).isEqualTo(LOC);
	}

	static Stream<Double> naoFinitos() {
		return Stream.of(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("naoFinitos")
	void d6_nan_e_infinito_dao_finite_number(double bruto) {
		var l = ler(no(bruto), 0.0);
		assertThat(l.valor()).isNull();
		assertThat(l.erros()).hasSize(1);
		var e = l.erros().getFirst();
		assertThat(e.tipo()).isEqualTo("finite_number");
		assertThat(e.msg()).isEqualTo("Input should be a finite number");
		assertThat(e.loc()).isEqualTo(LOC);
	}

	@Test
	void d6_o_que_estoura_o_double_dos_dois_sinais_tambem_da_finite_number() {
		// 1e400 e -1e400 chegam do texto JSON como real que não cabe no double
		var grande = new tools.jackson.databind.node.DecimalNode(new java.math.BigDecimal("1e400"));
		var pequeno = new tools.jackson.databind.node.DecimalNode(new java.math.BigDecimal("-1e400"));
		for (JsonNode n : new JsonNode[] { grande, pequeno }) {
			var l = ler(n, 0.0);
			assertThat(l.valor()).isNull();
			assertThat(l.erros()).hasSize(1);
			assertThat(l.erros().getFirst().tipo()).isEqualTo("finite_number");
		}
	}

	@Test
	void d6_sem_minimo_o_negativo_passa() {
		var l = ler(no(-3.5), null);
		assertThat(l.erros()).isEmpty();
		assertThat(l.valor()).isEqualTo(-3.5);
	}

	@Test
	void d6_um_so_erro_por_campo_nan_nao_gera_tambem_o_de_minimo() {
		assertThat(ler(no(Double.NEGATIVE_INFINITY), 0.0).erros()).hasSize(1);
		assertThat(ler(no(Double.NaN), 0.0).erros()).hasSize(1);
	}

	@Test
	void d6_a_entrada_do_erro_e_o_valor_enviado() {
		var l = ler(no("1.5"), 0.0);
		assertThat(l.erros().getFirst().entrada()).isNotNull();
		assertThat(String.valueOf(l.erros().getFirst().entrada())).contains("1.5");
	}
}
