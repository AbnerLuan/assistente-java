package br.com.confirmia.assistente.logs;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * CAF3.11 (spec F3, F3a, D5), garantia 4: a recarga dos tokens de webhook que o gravador de logs mascara lê as instâncias de <b>todos</b> os clientes
 * pela função {@code instancias_do_webhook()}; o número de B (que o RLS esconde do cliente da conexão) tem o token mascarado como o de A. O resto da
 * máscara (padrões, ambiente) é do {@code MascaraDoRegistroTest}.
 */
@Timeout(60)
class MascaraEntreClientesTest extends TesteBase {

	private static final Function<String, String> TOKEN = instancia -> "tok-" + instancia + "-abcdef0123456789";

	@BeforeEach
	void semearOsNumeros() {
		jdbc.sql("INSERT INTO numero (instancia, apelido, status, principal, ativo, criado_em) VALUES ('inst-do-a', 'A', 'conectado', FALSE, TRUE, "
				+ "'2026-10-01T00:00:00')").update();
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2, "INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (901, 'inst-do-b', 'B', false, true, "
				+ "'conectado', now())");
	}

	private MascaraDoRegistro mascara() {
		return new MascaraDoRegistro(Map.of(), TOKEN, relogio.monotonico());
	}

	@Test
	void caf3_11_o_token_do_numero_de_b_e_mascarado_como_o_de_a() {
		assertThat(jdbc.sql("SELECT count(*) FROM numero WHERE instancia = 'inst-do-b'").query(Long.class).single()).as("o RLS esconde o número de B").isZero();
		var m = mascara();
		m.recarregarTokens(jdbc);
		String a = TOKEN.apply("inst-do-a");
		String b = TOKEN.apply("inst-do-b");
		String saida = m.mascarar("A " + a + " B " + b + " POST /webhook/evolution/inst-do-b/" + b);
		assertThat(saida).doesNotContain(a).doesNotContain(b);
		assertThat(saida).contains("/webhook/evolution/inst-do-b/***");
	}

	@Test
	void caf3_11_o_numero_de_outro_cliente_criado_depois_entra_na_proxima_recarga() {
		var m = mascara();
		m.recarregarTokens(jdbc);
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (902, "
				+ "'inst-tardia-do-b', 'B2', false, true, 'conectado', now())");
		String token = TOKEN.apply("inst-tardia-do-b");
		assertThat(m.mascarar("x " + token + " y")).as("ainda não conhecido").contains(token);
		relogio.avancar(Duration.ofSeconds(61));
		assertThat(m.mascarar("x " + token + " y")).isEqualTo("x *** y");
	}
}
