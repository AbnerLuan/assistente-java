package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;

/** CA09.6 (relógio e validade, com o RelogioDeTeste e o motivo de cada recusa no log) e CA09.13 (expurgo). */
class PasseRelogioEExpurgoTest extends PasseBase {

	private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private String agoraLocal(Duration deslocamento) {
		return LocalDateTime.now(relogio).plus(deslocamento).format(LOCAL);
	}

	private void semear(String jti, String usadoEm) {
		jdbc.sql("INSERT INTO painel_passe_usado (jti, usado_em) VALUES (?, ?)").params(jti, usadoEm).update();
	}

	// --- CA09.6 ---

	@ParameterizedTest
	@CsvSource({ "0,200", "1,200", "59,200", "60,401", "61,401", "3600,401" })
	void ca09_6_relogio_idade_do_passe(long idade, int codigo) {
		// port: test_spec09_passe.py::test_ca09_5_relogio_idade_do_passe
		var r = trocar(passe(Map.of("iat", agoraEpoch() - idade, "exp", agoraEpoch() - idade + 60)));
		assertThat(status(r)).as(texto(r)).isEqualTo(codigo);
		if (codigo == 401) {
			recusado(r);
		}
	}

	@ParameterizedTest
	@CsvSource({ "1,200", "29,200", "30,200", "31,401", "90,401" })
	void ca09_6_relogio_iat_no_futuro(long adiantado, int codigo) {
		// port: test_spec09_passe.py::test_ca09_5_relogio_iat_no_futuro
		long iat = agoraEpoch() + adiantado;
		var r = trocar(passe(Map.of("iat", iat, "exp", iat + 60)));
		assertThat(status(r)).as(texto(r)).isEqualTo(codigo);
		if (codigo == 401) {
			recusado(r);
		}
	}

	@ParameterizedTest
	@CsvSource({ "1,200", "60,200", "61,401", "0,401", "-1,401" })
	void ca09_6_validade_maxima_60s(long validade, int codigo) {
		// port: test_spec09_passe.py::test_ca09_5_validade_maxima_60s
		long agora = agoraEpoch();
		var r = trocar(passe(Map.of("iat", agora, "exp", agora + validade)));
		assertThat(status(r)).as(texto(r)).isEqualTo(codigo);
	}

	@Test
	void ca09_6_passe_que_vence_entre_emitir_e_trocar_nao_gasta_o_jti() {
		// port: test_spec09_passe.py::test_ca09_5_passe_que_vence_entre_emitir_e_trocar
		String p = passe(Map.of("iat", agoraEpoch(), "exp", agoraEpoch() + 60));
		relogio.avancar(Duration.ofSeconds(61));
		recusado(trocar(p));
		assertThat(jtiUsados()).isEmpty();
		relogio.definir(relogio.instant().minusSeconds(61).atZone(relogio.getZone()).toLocalDateTime());
		aceito(trocar(p));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			lixo|assinatura ou formato
			EXP_TEXTO|iat/exp
			SUB|sub
			AUD|aud/iss
			ISS|aud/iss
			JTI|jti
			VENCIDO|vencido
			FUTURO|iat no futuro
			VALIDADE|validade
			REPLAY|já usado
			""")
	void ca09_6_cada_recusa_vai_para_o_log_com_o_motivo_da_d4(String caso, String motivo, CapturedOutput saida) {
		long agora = agoraEpoch();
		String valor = switch (caso) {
			case "lixo" -> "lixo";
			case "EXP_TEXTO" -> registrar(hs256(claimsComCru("exp", "\"" + (agora + 60) + "\""), MASTER));
			case "SUB" -> passe(Map.of("sub", "root"));
			case "AUD" -> passe(Map.of("aud", "ATENDIMENTO"));
			case "ISS" -> passe(Map.of("iss", "PESSOAL"));
			case "JTI" -> passe(Map.of("jti", "curto"));
			case "VENCIDO" -> passe(Map.of("iat", agora - 120, "exp", agora - 60));
			case "FUTURO" -> passe(Map.of("iat", agora + 31, "exp", agora + 91));
			case "VALIDADE" -> passe(Map.of("exp", agora + 61));
			case "REPLAY" -> {
				String usado = passe();
				aceito(trocar(usado));
				yield usado;
			}
			default -> throw new IllegalArgumentException(caso);
		};
		recusado(trocar(valor));
		assertThat(saida.getAll()).contains("Passe do outro painel recusado (" + motivo + ")");
		// um caso por motivo: nenhum outro motivo aparece
		for (String outro : new String[] { "assinatura ou formato", "iat/exp", "sub", "aud/iss", "jti", "vencido",
				"iat no futuro", "validade", "já usado" }) {
			if (!outro.equals(motivo)) {
				assertThat(saida.getAll()).doesNotContain("recusado (" + outro + ")");
			}
		}
	}

	private Map<String, Object> claimsComCru(String chave, String cru) {
		var m = claimsValidas();
		m.put(chave, new Cru(cru));
		return m;
	}

	@Test
	void ca09_6_a_ordem_dos_motivos_e_a_da_d4() {
		// tudo errado ao mesmo tempo: vale o primeiro da tabela
		long agora = agoraEpoch();
		var claims = claimsValidas();
		claims.put("iat", new Cru("1.5"));
		claims.put("sub", "root");
		claims.put("aud", "x");
		claims.put("jti", "y");
		recusado(trocar(registrar(hs256(claims, MASTER))));
		var semIat = claimsValidas();
		semIat.put("sub", "root");
		semIat.put("jti", "y");
		semIat.put("iat", agora - 500);
		semIat.put("exp", agora - 400);
		recusado(trocar(registrar(hs256(semIat, MASTER)), ip(2)));
	}

	@Test
	void ca09_6_sucesso_vai_para_o_log_com_o_perfil_de_origem(CapturedOutput saida) {
		aceito(trocar(passe()));
		assertThat(saida.getAll()).contains("Sessão aberta pelo passe do painel ATENDIMENTO");
		assertThat(saida.getAll()).doesNotContain("recusado");
	}

	// --- CA09.13 ---

	@Test
	void ca09_13_expurgo_apaga_so_os_de_mais_de_um_dia_inclusive_no_trocar_recusado() {
		// port: test_spec09_passe.py::test_expurgo_apaga_so_os_de_mais_de_um_dia
		semear("JtiVelhoVelhoVelho01", agoraLocal(Duration.ofDays(-1).minusMinutes(1)));
		semear("JtiRecenteRecente001", agoraLocal(Duration.ofHours(-23)));
		recusado(trocar("lixo"));
		assertThat(jtiUsados()).containsExactly("JtiRecenteRecente001");
	}

	@Test
	void ca09_13_pelo_relogio_com_23h59_nao_expurga_e_com_24h01_expurga_um() {
		// port: banco/test_relogio.py::test_expurgo_do_passe_usado_segue_o_relogio
		semear("jti-velho-00000001", agoraLocal(Duration.ZERO));
		relogio.avancar(Duration.ofHours(23).plusMinutes(59));
		semear("jti-novo-000000001", agoraLocal(Duration.ZERO));
		recusado(trocar("lixo"));
		assertThat(jtiUsados()).containsExactly("jti-novo-000000001", "jti-velho-00000001");
		relogio.avancar(Duration.ofMinutes(2));
		recusado(trocar("lixo", ip(2)));
		assertThat(jtiUsados()).containsExactly("jti-novo-000000001");
	}

	@Test
	void ca09_13_jti_recente_sobrevive_ao_expurgo_e_continua_recusado() {
		// port: test_spec09_passe.py::test_jti_usado_recente_nao_e_expurgado_e_continua_recusado
		String p = passe();
		aceito(trocar(p));
		recusado(trocar("lixo"));
		recusado(trocar(p, ip(2)));
		assertThat(jtiUsados()).hasSize(1);
	}

	@Test
	void ca09_13_422_e_429_nao_expurgam() {
		semear("JtiVelhoVelhoVelho01", agoraLocal(Duration.ofDays(-2)));
		// 422: corpo inválido
		assertThat(status(trocarCru("{}".getBytes()))).isEqualTo(422);
		assertThat(status(trocarCru(new byte[5000]))).isEqualTo(422);
		assertThat(jtiUsados()).containsExactly("JtiVelhoVelhoVelho01");
		// 429: bloqueia o IP com 5 falhas (cada uma expurga, então semeia de novo antes do 429)
		for (int i = 0; i < 5; i++) {
			recusado(trocar("lixo", ip(7)));
		}
		semear("JtiVelhoVelhoVelho02", agoraLocal(Duration.ofDays(-2)));
		assertThat(status(trocar("lixo", ip(7)))).isEqualTo(429);
		assertThat(jtiUsados()).containsExactly("JtiVelhoVelhoVelho02");
	}

	@Test
	void ca09_13_404_nao_expurga() {
		semear("JtiVelhoVelhoVelho01", agoraLocal(Duration.ofDays(-2)));
		desligar();
		assertThat(status(trocar("lixo"))).isEqualTo(404);
		assertThat(jtiUsados()).containsExactly("JtiVelhoVelhoVelho01");
	}
}
