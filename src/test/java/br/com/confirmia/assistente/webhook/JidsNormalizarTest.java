package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * D3 da spec 06: {@code normalizar_jid} ({@code rotas.py:1072-1078}) num lugar comum às conversas e aos admins,
 * {@code Jids.normalizar}: {@code strip} do Python (tira NBSP e espaço ideográfico), só dígitos viram
 * {@code <dígitos>@s.whatsapp.net}, o resultado tem de passar no {@link Jids#valido} e o erro é o 422 com a mensagem do
 * Python. Valores conferidos rodando o Python. Interface esperada: {@code public static String Jids.normalizar(String)},
 * que lança {@link ErroHttp} 422 com {@code detail} {@code jid deve ser só dígitos, <número>@s.whatsapp.net ou
 * <id>@g.us}.
 */
class JidsNormalizarTest {

	private static final String MSG = "jid deve ser só dígitos, <número>@s.whatsapp.net ou <id>@g.us";

	static Stream<Arguments> validos() {
		return Stream.of(Arguments.of("5521977770000", "5521977770000@s.whatsapp.net"),
				Arguments.of(" 5521977770000 ", "5521977770000@s.whatsapp.net"),
				Arguments.of(" 5521977770000　", "5521977770000@s.whatsapp.net"),
				Arguments.of("5521977770000\n", "5521977770000@s.whatsapp.net"),
				Arguments.of("\t5521977770000\r\n", "5521977770000@s.whatsapp.net"),
				Arguments.of("5521977770000@s.whatsapp.net ", "5521977770000@s.whatsapp.net"),
				Arguments.of("55@s.whatsapp.net", "55@s.whatsapp.net"), Arguments.of("5511-123@g.us", "5511-123@g.us"),
				Arguments.of("120363000000000001@g.us", "120363000000000001@g.us"),
				Arguments.of(" 120363000000000001@g.us ", "120363000000000001@g.us"));
	}

	@ParameterizedTest(name = "[{0}]")
	@MethodSource("validos")
	void d3_normaliza_como_o_python(String bruto, String esperado) {
		assertThat(Jids.normalizar(bruto)).isEqualTo(esperado);
	}

	@ParameterizedTest(name = "[{0}]")
	@ValueSource(strings = {"", "   ", "abc", "@s.whatsapp.net", "@g.us", "status@broadcast", "123@lid", "abc@s.whatsapp.net",
			"123@s.whatsapp.net@g.us x", "５５２１", "٥٥٢١", "1203630000000000011@G.US", "+5511900000001", "5511 900000001",
			"5521977770000@s.whatsapp.net@s.whatsapp.net", "5511-123@s.whatsapp.net", "-5511@g.us", "5511-@g.us"})
	void d3_invalido_da_422_com_a_mensagem_do_python(String bruto) {
		assertThatThrownBy(() -> Jids.normalizar(bruto)).isInstanceOfSatisfying(ErroHttp.class, e -> {
			assertThat(e.status()).isEqualTo(422);
			assertThat(e.getMessage()).isEqualTo(MSG);
		});
	}

	@ParameterizedTest(name = "[{0}]")
	@ValueSource(strings = {"5521977770000", "5511-123@g.us", "5521977770000@s.whatsapp.net"})
	void d3_o_resultado_sempre_passa_no_valido(String bruto) {
		assertThat(Jids.valido(Jids.normalizar(bruto))).isTrue();
	}

	@ParameterizedTest(name = "[{0}]")
	@ValueSource(strings = {"5521977770000", " 5521977770000@s.whatsapp.net ", "5511-123@g.us"})
	void d3_e_idempotente(String bruto) {
		String uma = Jids.normalizar(bruto);
		assertThat(Jids.normalizar(uma)).isEqualTo(uma);
	}

	@org.junit.jupiter.api.Test
	void d3_null_nao_e_aceito_nem_vira_texto() {
		assertThatThrownBy(() -> Jids.normalizar(null)).isInstanceOf(RuntimeException.class);
	}
}
