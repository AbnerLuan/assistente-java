package br.com.confirmia.assistente.central;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA11a.3 (D10, central.py:172-180): o jid do dono da Central, a regra pura de {@code _jid_do_dono}. É função pura
 * ({@code ConfigDaCentral.jidDoDono(centralNumeroJaComStrip, meuJid)}) para os 23 valores inválidos do Python não pedirem 23
 * contextos do Spring. Os contextos de verdade (vazio, definido, inválido, só espaço) estão nos testes de integração.
 *
 * <p>
 * Interface de produção esperada: {@code public static String ConfigDaCentral.jidDoDono(String centralNumero, String meuJid)};
 * o número chega com o {@code strip()} do Python já feito; vazio vale o {@code meuJid}; fora de 10 a 15 dígitos ASCII depois de
 * tirar {@code [\s+()-]} (com {@code \s} Unicode), devolve null.
 */
class ConfigDaCentralTest {

	private static final String MEU_JID = "5500000000001@s.whatsapp.net";
	private static final String NUM_CENTRAL = "+55 11 97507-0239";
	private static final String JID_CENTRAL = "5511975070239@s.whatsapp.net";

	// port: test_cn_formatos_aceitos_derivam_o_mesmo_jid
	@ParameterizedTest
	@ValueSource(strings = { "5511975070239", "+5511975070239", "+55 (11) 97507-0239", "55-11-97507-0239", "+55 11 97507-0239",
			"55\t11\t975070239", "(55)(11)975070239", "55 11 975070239",
			// o espaco do Python (str) inclui os separadores 0x1c a 0x1f, o 0x85 e os espacos Unicode; o do Java nao inclui 0x1c a 0x1f
			"55\u001c11\u001f975070239", "55\u202f11\u2003975070239", "55\u30001197507\u00850239", "55\u001e11975070239\u001d",
			"\u00a0+5511975070239\u00a0" })
	void ca11a_3_formatos_aceitos_derivam_o_mesmo_jid(String valor) {
		assertThat(ConfigDaCentral.jidDoDono(valor, MEU_JID)).isEqualTo(JID_CENTRAL);
	}

	// port: test_cn_limites_de_10_e_15_digitos_valem
	@ParameterizedTest
	@ValueSource(ints = { 10, 15 })
	void ca11a_3_limites_de_10_e_15_digitos_valem(int digitos) {
		String numero = "551197507023912".substring(0, digitos);
		assertThat(ConfigDaCentral.jidDoDono(numero, MEU_JID)).isEqualTo(numero + "@s.whatsapp.net");
	}

	// port: test_cn_invalido_recusa_tudo_inclusive_meu_jid, test_cn_reload_invalido_bloqueia, test_cn_reload_sequencia_nao_deixa_valor_antigo
	@ParameterizedTest
	@MethodSource("invalidos")
	void ca11a_3_valor_invalido_nao_deriva_jid_nem_cai_para_o_meu_jid(String valor) {
		assertThat(ConfigDaCentral.jidDoDono(valor, MEU_JID)).as("CENTRAL_NUMERO=%s", valor).isNull();
	}

	static Stream<Arguments> invalidos() {
		return Stream.of("abc", "123", "1234567890123456", "+55 11 97507-0239 012", "123456789",
				"５５１１９７５０７０２３９",
				"٥٥١١٩٧٥٠٧٠٢٣٩", "55119750702३९",
				"55 11 9750 7023 9x", "+", "++", "()-", "55.11.97507.0239", "55/11/975070239", "5511975070239\u0000",
				"5511975070239@s.whatsapp.net", "5511975070239@lid", "120363000000000077@g.us", "5511975070239,5511999990000",
				"5511975070239 OR 1=1", "-5511975070239e0", "0x5511975070239", "1234567890123456789012345", "5511975070239x",
				"²³¹⁴⁵⁶⁷⁸⁹⁰", "1e10000000000",
				// nao sao espaco para o Python: o numero fica invalido
				"55\u200b11975070239", "55\ufeff11975070239", "55\u180e11975070239")
			.map(Arguments::of);
	}

	// port: test_cn_reload_vazia_ou_so_espaco_volta_para_meu_jid (o strip e do ConfigDaCentral; aqui o valor ja vem vazio)
	@Test
	void ca11a_3_vazio_vale_o_meu_jid() {
		assertThat(ConfigDaCentral.jidDoDono("", MEU_JID)).isEqualTo(MEU_JID);
	}

	@Test
	void ca11a_3_vazio_sem_meu_jid_bloqueia_tudo() {
		assertThat(ConfigDaCentral.jidDoDono("", null)).isNull();
	}

	// port: test_cn_definida_igual_a_meu_numero_continua_aceitando
	@Test
	void ca11a_3_definido_igual_ao_meu_numero_continua_aceitando() {
		assertThat(ConfigDaCentral.jidDoDono("+5500000000001", MEU_JID)).isEqualTo(MEU_JID);
	}

	// port: test_cn_reload_sequencia_nao_deixa_valor_antigo
	@Test
	void ca11a_3_sequencia_de_valores_nao_deixa_resto_do_anterior() {
		assertThat(ConfigDaCentral.jidDoDono(NUM_CENTRAL, MEU_JID)).isEqualTo(JID_CENTRAL);
		assertThat(ConfigDaCentral.jidDoDono("abc", MEU_JID)).isNull();
		assertThat(ConfigDaCentral.jidDoDono("", MEU_JID)).isEqualTo(MEU_JID);
		assertThat(ConfigDaCentral.jidDoDono("5511988887777", MEU_JID)).isEqualTo("5511988887777@s.whatsapp.net");
	}
}
