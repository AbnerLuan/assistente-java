package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.atendimento.assistente.ArgumentosDaFerramenta.ArgumentoInvalido;

/**
 * Unitário (sem Spring) do ArgumentosDaFerramenta (CA17.21, D8, D12): cada texto de erro do Python (at.py:199-246), as datas (fuso,
 * data só, AAAAMMDD, AAAA-Www, estouro do datetime) e o str.isdigit do Python no final do telefone. O relógio é fixo na sexta
 * 16/10/2026 14:30 em America/Sao_Paulo (-03:00, sem horário de verão desde 2019).
 */
class ArgumentosDaFerramentaTest {

	private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
	private static final Clock RELOGIO = Clock.fixed(Instant.parse("2026-10-16T17:30:00Z"), SP);
	private static final String ISO = " precisa ser uma data ISO (2026-11-01 ou 2026-11-01T14:00:00)";

	private static Map<String, Object> m(Object... kv) {
		var r = new HashMap<String, Object>();
		for (int i = 0; i < kv.length; i += 2) {
			r.put((String) kv[i], kv[i + 1]);
		}
		return r;
	}

	private static LocalDateTime instante(String texto, boolean fimDoDia) {
		return ArgumentosDaFerramenta.instante(texto, "ate", fimDoDia, SP);
	}

	// ---------- inteiro e texto ----------

	@Test
	void ca17_21_inteiro_recusa_bool_real_e_texto_e_confere_os_limites() {
		assertThat(ArgumentosDaFerramenta.inteiro(m(), "limite", 1, 100, 50L)).isEqualTo(50L);
		assertThat(ArgumentosDaFerramenta.inteiro(m(), "numero_id", 1, 100, null)).isNull();
		assertThat(ArgumentosDaFerramenta.inteiro(m("limite", 7), "limite", 1, 100, 50L)).isEqualTo(7L);
		assertThat(ArgumentosDaFerramenta.inteiro(m("limite", 7L), "limite", 1, 100, 50L)).isEqualTo(7L);
		for (Object ruim : new Object[]{true, false, 1.5, 2.0, "10", List.of(1)}) {
			assertThatThrownBy(() -> ArgumentosDaFerramenta.inteiro(m("limite", ruim), "limite", 1, 100, 50L)).isInstanceOf(ArgumentoInvalido.class)
					.hasMessage("limite precisa ser um número inteiro");
		}
		for (Object fora : new Object[]{0, 101, -5, BigInteger.TEN.pow(30), BigInteger.TWO.pow(70)}) {
			assertThatThrownBy(() -> ArgumentosDaFerramenta.inteiro(m("limite", fora), "limite", 1, 100, 50L)).isInstanceOf(ArgumentoInvalido.class)
					.hasMessage("limite precisa estar entre 1 e 100");
		}
	}

	@Test
	void ca17_21_inteiro_com_valor_nulo_devolve_nulo_e_nao_o_padrao() {
		var args = new HashMap<String, Object>();
		args.put("limite", null);
		assertThat(ArgumentosDaFerramenta.inteiro(args, "limite", 1, 100, 50L)).as("args.get(nome, padrao) devolve None quando a chave existe").isNull();
	}

	@Test
	void ca17_21_texto_vazio_ou_nulo_e_nulo_e_o_limite_conta_pontos_de_codigo() {
		assertThat(ArgumentosDaFerramenta.texto(m(), "busca", 200)).isNull();
		assertThat(ArgumentosDaFerramenta.texto(m("busca", ""), "busca", 200)).isNull();
		assertThat(ArgumentosDaFerramenta.texto(m("busca", "x".repeat(200)), "busca", 200)).hasSize(200);
		String emoji = new String(Character.toChars(0x1F600));
		assertThat(ArgumentosDaFerramenta.texto(m("busca", emoji.repeat(200)), "busca", 200)).isNotNull();
		assertThatThrownBy(() -> ArgumentosDaFerramenta.texto(m("busca", emoji.repeat(201)), "busca", 200)).isInstanceOf(ArgumentoInvalido.class)
				.hasMessage("busca passa de 200 caracteres");
		for (Object ruim : new Object[]{5, List.of("a"), Map.of("a", 1), true}) {
			assertThatThrownBy(() -> ArgumentosDaFerramenta.texto(m("busca", ruim), "busca", 200)).isInstanceOf(ArgumentoInvalido.class)
					.hasMessage("busca precisa ser um texto");
		}
	}

	// ---------- datas (D12) ----------

	@Test
	void ca17_21_data_com_fuso_converte_para_a_zona_do_clock_e_tira_o_fuso() {
		assertThat(instante("2026-10-16T12:00:00+00:00", false)).isEqualTo(LocalDateTime.of(2026, 10, 16, 9, 0));
		assertThat(instante("2026-10-16T12:00:00-03:00", true)).isEqualTo(LocalDateTime.of(2026, 10, 16, 12, 0));
		assertThat(instante("2026-10-16T12:00:00Z", true)).as("com fuso, o dia a mais não vale").isEqualTo(LocalDateTime.of(2026, 10, 16, 9, 0));
	}

	@Test
	void ca17_21_ate_so_com_data_ganha_um_dia_ate_10_caracteres_depois_do_strip() {
		assertThat(instante("2026-10-16", true)).isEqualTo(LocalDateTime.of(2026, 10, 17, 0, 0));
		assertThat(instante("  2026-10-16  ", true)).isEqualTo(LocalDateTime.of(2026, 10, 17, 0, 0));
		assertThat(instante("20261016", true)).as("AAAAMMDD").isEqualTo(LocalDateTime.of(2026, 10, 17, 0, 0));
		assertThat(instante("2026-W42", true)).as("AAAA-Www: segunda 12/10, mais um dia").isEqualTo(LocalDateTime.of(2026, 10, 13, 0, 0));
		assertThat(instante("2026-10-16T00:00", true)).isEqualTo(LocalDateTime.of(2026, 10, 16, 0, 0));
		assertThat(instante("2026-10-16", false)).as("desde não ganha").isEqualTo(LocalDateTime.of(2026, 10, 16, 0, 0));
	}

	@Test
	void ca17_21_data_invalida_da_o_texto_do_python() {
		for (String ruim : List.of("ontem", "99999-01-01", "2026-13-01", "", "2026-10-16 25:00")) {
			assertThatThrownBy(() -> instante(ruim, true)).as(ruim).isInstanceOf(ArgumentoInvalido.class).hasMessage("ate" + ISO);
		}
	}

	@Test
	void ca17_21_periodo_padrao_sao_as_24_h_ate_agora_em_milissegundos() {
		var p = ArgumentosDaFerramenta.periodo(m(), RELOGIO);
		assertThat(p.desde()).isEqualTo("2026-10-15T14:30:00.000");
		assertThat(p.ate()).isEqualTo("2026-10-16T14:30:00.000");
	}

	@Test
	void ca17_21_periodo_valida_a_ordem_e_o_maximo_de_7_dias_na_ordem_do_python() {
		assertThatThrownBy(() -> ArgumentosDaFerramenta.periodo(m("desde", "2026-10-16T15:00:00", "ate", "2026-10-16T14:00:00"), RELOGIO))
				.isInstanceOf(ArgumentoInvalido.class).hasMessage("desde é depois de ate");
		assertThatThrownBy(() -> ArgumentosDaFerramenta.periodo(m("desde", "2026-10-08T14:29:00", "ate", "2026-10-16T14:30:00"), RELOGIO))
				.isInstanceOf(ArgumentoInvalido.class).hasMessage("o período pode ter no máximo 7 dias");
		assertThat(ArgumentosDaFerramenta.periodo(m("desde", "2026-10-09T14:30:00", "ate", "2026-10-16T14:30:00"), RELOGIO).desde())
				.as("exatamente 7 dias passa").isEqualTo("2026-10-09T14:30:00.000");
		assertThatThrownBy(() -> ArgumentosDaFerramenta.periodo(m("ate", "ontem", "desde", "x".repeat(41)), RELOGIO)).as("ate é lido antes de desde")
				.isInstanceOf(ArgumentoInvalido.class).hasMessage("desde passa de 40 caracteres");
	}

	@Test
	void ca17_21_estouro_do_datetime_nao_e_argumento_invalido() {
		// 9999-12-31 mais um dia e 0001-01-01T00:00 menos 24 h saem de 0001-9999: o OverflowError do Python, que vira o erro genérico
		assertThatThrownBy(() -> ArgumentosDaFerramenta.periodo(m("ate", "9999-12-31"), RELOGIO)).isNotInstanceOf(ArgumentoInvalido.class)
				.isInstanceOf(RuntimeException.class);
		assertThatThrownBy(() -> ArgumentosDaFerramenta.periodo(m("ate", "0001-01-01T00:00"), RELOGIO)).isNotInstanceOf(ArgumentoInvalido.class)
				.isInstanceOf(RuntimeException.class);
	}

	// ---------- isdigit do Python ----------

	@Test
	void ca17_21_final_do_telefone_usa_o_isdigit_do_python_e_nao_o_d() {
		assertThat(ArgumentosDaFerramenta.finalDoTelefone("5542999990001@s.whatsapp.net")).isEqualTo("...0001");
		assertThat(ArgumentosDaFerramenta.finalDoTelefone("+55 (42) 99999-0001")).isEqualTo("...0001");
		assertThat(ArgumentosDaFerramenta.finalDoTelefone("123")).isEqualTo("...123");
		assertThat(ArgumentosDaFerramenta.finalDoTelefone(null)).isNull();
		assertThat(ArgumentosDaFerramenta.finalDoTelefone("")).isNull();
		assertThat(ArgumentosDaFerramenta.finalDoTelefone("sem digitos")).isNull();
		// ² (U+00B2) é isdigit() no Python (não é \d); ٣ (U+0663) é dígito Unicode
		assertThat(ArgumentosDaFerramenta.finalDoTelefone("tel 12\u00b2")).isEqualTo("...12\u00b2");
		assertThat(ArgumentosDaFerramenta.finalDoTelefone("55\u0663\u0664")).isEqualTo("...55\u0663\u0664");
		assertThat(ArgumentosDaFerramenta.finalDoTelefone("\u00b2")).isEqualTo("...\u00b2");
	}
}
