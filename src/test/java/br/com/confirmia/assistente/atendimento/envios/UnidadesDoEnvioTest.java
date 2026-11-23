package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unitarios da spec 16 (sem Spring): TelefonesDoEnvio.umTelefone, EnvioEmMassa.duracaoEstimadaS / validarJanela / validarIntervalo,
 * ErroEnvio, SorteioDeTeste e PausaDeTeste. Portados de test_spec26_envio_massa.py (CA26.3, CA26.4).
 */
class UnidadesDoEnvioTest {

	@ParameterizedTest
	@ValueSource(strings = { "(11) 98765-4321", "11987654321", "5511987654321", "+55 11 98765-4321", " 55-11-98765.4321 ",
			"1198765-4321", "+55 (11) 98765 4321" })
	void ca16_3_celular_aceito_em_varios_formatos(String entrada) { // port: test_ca26_3_celular_aceito_em_varios_formatos
		var r = TelefonesDoEnvio.umTelefone(entrada);
		assertThat(r.telefone()).isEqualTo("5511987654321");
		assertThat(r.motivo()).isNull();
	}

	@ParameterizedTest
	@MethodSource("fixos")
	void ca16_3_fixo_aceito_com_8_digitos_comecando_por_2_a_5(String entrada, String esperado) { // port: test_ca26_3_fixo_aceito_...
		assertThat(TelefonesDoEnvio.umTelefone(entrada).telefone()).isEqualTo(esperado);
	}

	static Stream<Arguments> fixos() {
		return Stream.of(Arguments.of("1134567890", "551134567890"), Arguments.of("(11) 3456-7890", "551134567890"),
				Arguments.of("+55 11 2345-6789", "551123456789"), Arguments.of("551154321000", "551154321000"),
				Arguments.of("11 4567-8901", "551145678901"));
	}

	@ParameterizedTest
	@MethodSource("recusados")
	void ca16_3_recusados_com_o_motivo(String entrada, String motivo) { // port: test_ca26_3_recusados_com_o_motivo
		var r = TelefonesDoEnvio.umTelefone(entrada);
		assertThat(r.telefone()).isNull();
		assertThat(r.motivo()).isEqualTo(motivo);
	}

	static Stream<Arguments> recusados() {
		return Stream.of(Arguments.of("abc", "sem_digitos"), Arguments.of("----", "sem_digitos"), Arguments.of("", "sem_digitos"),
				Arguments.of("123", "tamanho_invalido"), Arguments.of("12345678", "tamanho_invalido"),
				Arguments.of("119876543210000", "tamanho_invalido"), Arguments.of("5511987654321999", "tamanho_invalido"),
				Arguments.of("+1 415 555 2671", "numero_invalido"), Arguments.of("441234567890", "fora_do_brasil"),
				Arguments.of("4412345678901", "fora_do_brasil"), Arguments.of("(01) 98765-4321", "ddd_invalido"),
				Arguments.of("(10) 98765-4321", "ddd_invalido"), Arguments.of("5500987654321", "ddd_invalido"),
				Arguments.of("(11) 8765-4321", "numero_invalido"), Arguments.of("(11) 6765-4321", "numero_invalido"),
				Arguments.of("(11) 1765-4321", "numero_invalido"), Arguments.of("11 88765-4321", "numero_invalido"),
				Arguments.of("11 78765-4321", "numero_invalido"), Arguments.of("551187654321", "numero_invalido"));
	}

	@Test
	void ca16_3_tipos_que_nao_sao_texto_dao_sem_digitos() { // port: test_ca26_3_valores_estranhos_nao_quebram_e_o_valor_e_cortado
		for (Object valor : new Object[] { null, 5, List.of("x"), java.util.Map.of("a", 1), true, 5.5 }) {
			var r = TelefonesDoEnvio.umTelefone(valor);
			assertThat(r.telefone()).as(String.valueOf(valor)).isNull();
			assertThat(r.motivo()).isEqualTo("sem_digitos");
		}
	}

	@Test
	void ca16_3_digitos_unicode_nao_viram_telefone() { // port: test_ca26_3_digitos_nao_ascii_nao_viram_telefone (D11: so 0-9 ASCII)
		for (String valor : new String[] { "55١١9٨٧٦٥٤٣٢١", "５５１１９８７６５４３２１", "55119٨٧٦٥٤٣٢١" }) {
			var r = TelefonesDoEnvio.umTelefone(valor);
			assertThat(r.telefone()).as(valor).isNull();
		}
		assertThat(TelefonesDoEnvio.umTelefone("٣").motivo()).isEqualTo("sem_digitos");
	}

	@Test
	void ca16_3_telefone_aceito_so_tem_digitos_ascii() {
		assertThat(TelefonesDoEnvio.umTelefone("(11) 98765-4321").telefone()).matches("[0-9]+");
	}

	@ParameterizedTest
	@MethodSource("duracoes")
	void ca16_3_duracao_estimada_com_arredondamento_bancario(int q, int min, int max, long esperado) { // D12: round() do Python
		assertThat(EnvioEmMassa.duracaoEstimadaS(q, min, max)).isEqualTo(esperado);
	}

	static Stream<Arguments> duracoes() {
		return Stream.of(Arguments.of(1, 30, 41, 36L), Arguments.of(1, 30, 43, 36L), Arguments.of(1, 30, 45, 38L),
				Arguments.of(1, 30, 47, 38L), Arguments.of(2, 40, 60, 100L), Arguments.of(1, 30, 200, 115L), Arguments.of(0, 30, 200, 0L),
				Arguments.of(3, 30, 200, 345L), Arguments.of(500, 30, 3600, 907_500L));
	}

	@ParameterizedTest
	@MethodSource("janelas")
	void ca16_4_janela(String inicio, String fim, boolean ok) { // port: test_ca26_4_janela
		if (ok) {
			EnvioEmMassa.validarJanela(inicio, fim);
		}
		else {
			assertThatThrownBy(() -> EnvioEmMassa.validarJanela(inicio, fim)).isInstanceOfSatisfying(ErroEnvio.class, e -> {
				assertThat(e.codigo()).isEqualTo("janela_invalida");
				assertThat(e.status()).isEqualTo(422);
			});
		}
	}

	static Stream<Arguments> janelas() {
		return Stream.of(Arguments.of("08:00", "20:00", true), Arguments.of("06:00", "22:00", true), Arguments.of("05:59", "20:00", false),
				Arguments.of("08:00", "22:01", false), Arguments.of("08:00", "08:59", false), Arguments.of("08:00", "09:00", true),
				Arguments.of("20:00", "08:00", false), Arguments.of("21:00", "22:00", true), Arguments.of("21:01", "22:00", false),
				Arguments.of("8:00", "20:00", false), Arguments.of("08:00", "24:00", false), Arguments.of("08:60", "20:00", false),
				Arguments.of("08h00", "20:00", false), Arguments.of("", "", false), Arguments.of("08:00", "08:00", false),
				Arguments.of("0800", "2000", false), Arguments.of("٠٨:٠٠", "20:00", false));
	}

	@Test
	void ca16_4_janela_que_nao_e_texto_e_invalida() {
		assertThatThrownBy(() -> EnvioEmMassa.validarJanela(null, "20:00")).isInstanceOf(ErroEnvio.class);
		assertThatThrownBy(() -> EnvioEmMassa.validarJanela("08:00", 5)).isInstanceOf(ErroEnvio.class);
	}

	@ParameterizedTest
	@MethodSource("intervalos")
	void ca16_4_intervalo(int min, int max, boolean ok) { // port: test_ca26_4_intervalo
		if (ok) {
			EnvioEmMassa.validarIntervalo(min, max);
		}
		else {
			assertThatThrownBy(() -> EnvioEmMassa.validarIntervalo(min, max)).isInstanceOfSatisfying(ErroEnvio.class, e -> {
				assertThat(e.codigo()).isEqualTo("intervalo_invalido");
				assertThat(e.status()).isEqualTo(422);
			});
		}
	}

	static Stream<Arguments> intervalos() {
		return Stream.of(Arguments.of(30, 200, true), Arguments.of(30, 40, true), Arguments.of(30, 39, false), Arguments.of(29, 200, false),
				Arguments.of(30, 3600, true), Arguments.of(30, 3601, false), Arguments.of(3590, 3600, true), Arguments.of(3591, 3600, false),
				Arguments.of(100, 100, false), Arguments.of(200, 30, false), Arguments.of(0, 100, false), Arguments.of(-30, 100, false),
				Arguments.of(60, 70, true), Arguments.of(3600, 3600, false), Arguments.of(30, Integer.MAX_VALUE, false),
				Arguments.of(Integer.MIN_VALUE, 100, false));
	}

	@Test
	void ca16_4_intervalo_que_nao_e_inteiro_e_invalido() { // port: test_ca26_4_intervalo_com_tipo_errado_422 (a unidade; a rota da 422 int_type)
		for (Object ruim : new Object[] { "30", 30.5, null, true, List.of(30) }) {
			assertThatThrownBy(() -> EnvioEmMassa.validarIntervalo(ruim, 200)).as(String.valueOf(ruim)).isInstanceOf(ErroEnvio.class);
			assertThatThrownBy(() -> EnvioEmMassa.validarIntervalo(30, ruim)).as(String.valueOf(ruim)).isInstanceOf(ErroEnvio.class);
		}
	}

	@Test
	void ca16_8_sorteio_de_teste_porta_a_classe_aleatorio_do_python() {
		var s = new SorteioDeTeste();
		assertThat(s.randint(0, 40)).isZero();
		assertThat(s.randint(40, 90)).isEqualTo(40);
		s.intervalo = 77;
		s.zero = 17;
		assertThat(s.randint(0, 30)).isEqualTo(17);
		assertThat(s.randint(40, 90)).isEqualTo(77);
		assertThat(s.chamadas).extracting(SorteioDeTeste.Chamada::a, SorteioDeTeste.Chamada::b).containsExactly(
				org.assertj.core.groups.Tuple.tuple(0, 40), org.assertj.core.groups.Tuple.tuple(40, 90),
				org.assertj.core.groups.Tuple.tuple(0, 30), org.assertj.core.groups.Tuple.tuple(40, 90));
	}

	@Test
	void ca16_8_pausa_de_teste_nao_dorme_conta_as_voltas_e_interrompe_a_thread() {
		var p = new PausaDeTeste();
		p.paraDepoisDe = 2;
		long antes = System.nanoTime();
		p.esperar(Duration.ofSeconds(5));
		assertThat(Thread.currentThread().isInterrupted()).isFalse();
		p.esperar(Duration.ofSeconds(5));
		assertThat(Thread.interrupted()).as("a segunda volta interrompe a thread (limpa a flag aqui)").isTrue();
		assertThat(p.voltas.get()).isEqualTo(2);
		assertThat(p.pedidas).containsExactly(Duration.ofSeconds(5), Duration.ofSeconds(5));
		assertThat(System.nanoTime() - antes).as("sem dormir").isLessThan(Duration.ofSeconds(2).toNanos());
	}

	@Test
	void ca16_22_pagina_de_erro_do_envio_traz_so_o_codigo() { // port: test_spec15_textos (o detail dinamico e.codigo conferido como codigo fixo)
		var e = new ErroEnvio("lote_nao_encontrado", 404);
		assertThat(e.codigo()).isEqualTo("lote_nao_encontrado");
		assertThat(e.status()).isEqualTo(404);
		assertThat(e.getMessage()).isEqualTo("lote_nao_encontrado");
	}

	@Test
	void ca16_8_sorteio_seguro_e_inclusivo_nos_dois_extremos_e_nunca_sai_da_faixa() {
		var s = new SorteioSeguro();
		assertThat(s.randint(5, 5)).isEqualTo(5);
		assertThat(s.randint(0, 0)).isZero();
		boolean viuMinimo = false;
		boolean viuMaximo = false;
		for (int i = 0; i < 2000; i++) {
			int v = s.randint(30, 33);
			assertThat(v).isBetween(30, 33);
			viuMinimo |= v == 30;
			viuMaximo |= v == 33;
		}
		assertThat(viuMinimo && viuMaximo).as("[a, b] inclusivo").isTrue();
	}
}
