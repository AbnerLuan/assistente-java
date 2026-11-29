package br.com.confirmia.assistente.base.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** CA24.6: só os dígitos ASCII, igual às três cópias de antes (laço de {@code c >= '0' && c <= '9'} e {@code replaceAll("[^0-9]", "")}). */
class TelefonesTest {

	/** A cópia antiga de BancoDoWebhook e OrigemDaMensagem (nulo vira vazio). */
	private static String copiaComRegex(String texto) {
		return texto == null ? "" : texto.replaceAll("[^0-9]", "");
	}

	/** A cópia antiga do CanalEvolution (laço por char). */
	private static String copiaComLaco(String texto) {
		var saida = new StringBuilder();
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (c >= '0' && c <= '9') {
				saida.append(c);
			}
		}
		return saida.toString();
	}

	@Test
	void ca24_6_vazio_e_nulo_viram_vazio() {
		assertThat(Telefones.soDigitos("")).isEmpty();
		assertThat(Telefones.soDigitos(null)).isEmpty();
		assertThat(Telefones.soDigitos("   ")).isEmpty();
		assertThat(Telefones.soDigitos("abc")).isEmpty();
	}

	@Test
	void ca24_6_so_digitos_passa_igual() {
		assertThat(Telefones.soDigitos("5511999990000")).isEqualTo("5511999990000");
		assertThat(Telefones.soDigitos("0")).isEqualTo("0");
		assertThat(Telefones.soDigitos("0012")).isEqualTo("0012");
	}

	@Test
	void ca24_6_formatacao_sai() {
		assertThat(Telefones.soDigitos("+55 (11) 99999-0000")).isEqualTo("5511999990000");
		assertThat(Telefones.soDigitos("+55")).isEqualTo("55");
		assertThat(Telefones.soDigitos(" 55 11\t99999\n0000 ")).isEqualTo("5511999990000");
		assertThat(Telefones.soDigitos("55-11-99999-0000")).isEqualTo("5511999990000");
		assertThat(Telefones.soDigitos("(11)")).isEqualTo("11");
		assertThat(Telefones.soDigitos("5511999990000@s.whatsapp.net")).isEqualTo("5511999990000");
	}

	@Test
	void ca24_6_digito_unicode_nao_passa() {
		assertThat(Telefones.soDigitos("٠١٢٣")).isEmpty(); // árabe-índicos
		assertThat(Telefones.soDigitos("１２３")).isEmpty(); // largura total
		assertThat(Telefones.soDigitos("१२३")).isEmpty(); // devanágari
		assertThat(Telefones.soDigitos("55１１99")).isEqualTo("5599");
		assertThat(Telefones.soDigitos("5𝟙5")).isEqualTo("55"); // 𝟙 matemático (par substituto)
		assertThat(Telefones.soDigitos("5🙂5")).isEqualTo("55");
		assertThat(Telefones.soDigitos("²³¹")).isEmpty();
	}

	@Test
	void ca24_6_enorme() {
		String grande = "1-".repeat(100_000);
		assertThat(Telefones.soDigitos(grande)).isEqualTo("1".repeat(100_000));
	}

	@Test
	void ca24_6_mesmo_resultado_das_tres_copias_antigas() {
		var amostras = List.of("", " ", "5511999990000", "+55 (11) 99999-0000", "55-11", "٠١٢", "１２３", "a1b2c3",
				"5𝟙5", "5🙂5", "0", "00", "\u00001\u007F", "12​34", "1 2", "x".repeat(50) + "9");
		for (String s : amostras) {
			assertThat(Telefones.soDigitos(s)).as(s).isEqualTo(copiaComRegex(s)).isEqualTo(copiaComLaco(s));
		}
		assertThat(Telefones.soDigitos(null)).isEqualTo(copiaComRegex(null));
	}

	@Test
	void cau2_5_celular_normaliza_para_55_mais_11_digitos() {
		assertThat(Telefones.celular("(11) 91234-5678")).isEqualTo("5511912345678");
		assertThat(Telefones.celular("11912345678")).isEqualTo("5511912345678");
		assertThat(Telefones.celular("+55 (44) 99876-5432")).isEqualTo("5544998765432");
		assertThat(Telefones.celular("5544998765432")).isEqualTo("5544998765432");
	}

	@Test
	void cau2_5_celular_recusa_ddd_inexistente_sem_o_9_tamanho_errado_e_repetido() {
		for (String ruim : List.of("(10) 91234-5678", "(20) 91234-5678", "(23) 91234-5678", "(90) 91234-5678", "(11) 81234-5678", "(11) 1234-5678",
				"1191234567",
				"119123456789", "(44) 99999-9999", "(11) 99999-9999", "551191234567", "", "abc", "11 91234-567a", "٤٤٩٩٨٧٦٥٤٣٢")) {
			assertThat(Telefones.celular(ruim)).as(ruim).isNull();
		}
	}

	@Test
	void cau2_5_ddds_da_anatel() {
		assertThat(Telefones.dddValido("11")).isTrue();
		assertThat(Telefones.dddValido("99")).isTrue();
		assertThat(Telefones.dddValido("10")).isFalse();
		assertThat(Telefones.dddValido("20")).isFalse();
		assertThat(Telefones.dddValido("36")).isFalse();
		assertThat(Telefones.dddValido("52")).isFalse();
		assertThat(Telefones.dddValido("72")).isFalse();
		assertThat(Telefones.dddValido("76")).isFalse();
		assertThat(Telefones.dddValido("78")).isFalse();
		assertThat(Telefones.dddValido("90")).isFalse();
	}

	@Test
	void d8_normalizar_e_a_regra_do_envio_em_massa() {
		assertThat(Telefones.normalizar("(11) 98765-4321").telefone()).isEqualTo("5511987654321");
		assertThat(Telefones.normalizar("5511987654321").telefone()).isEqualTo("5511987654321");
		assertThat(Telefones.normalizar("٣").motivo()).isEqualTo("sem_digitos");
		assertThat(Telefones.normalizar(12).motivo()).isEqualTo("sem_digitos");
		assertThat(Telefones.normalizar("4411987654321").motivo()).isEqualTo("fora_do_brasil");
		assertThat(Telefones.normalizar("123").motivo()).isEqualTo("tamanho_invalido");
		assertThat(Telefones.normalizar("0811987654321").motivo()).isEqualTo("fora_do_brasil");
		assertThat(Telefones.normalizar("1081987654").motivo()).isEqualTo("ddd_invalido");
	}
}
