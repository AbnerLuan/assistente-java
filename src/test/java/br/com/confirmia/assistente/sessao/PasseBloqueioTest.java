package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

/** CA09.9: o bloqueio compartilhado com o login (spec 04, D5), em série; a concorrência está em PasseConcorrenciaTest. */
class PasseBloqueioTest extends PasseBase {

	private void esperaBloqueado(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(429);
		assertThat(corpo(r).toString()).isEqualTo("{\"detail\":\"" + MSG_BLOQUEIO + "\"}");
		long espera = Long.parseLong(r.getResponse().getHeader("Retry-After"));
		assertThat(espera).isBetween(1L, 61L);
	}

	@Test
	void ca09_9_sexta_falha_no_minuto_429_e_o_login_do_dono_tambem() {
		// port: test_spec09_passe.py::test_ca09_6_sexta_falha_no_minuto_429
		for (int i = 0; i < LIMITE; i++) {
			recusado(trocar(passe(Map.of("aud", "ATENDIMENTO"))));
		}
		esperaBloqueado(trocar(passe()));
		assertThat(status(entrarComoDono(adminPassword))).isEqualTo(429);
	}

	@Test
	void ca09_9_bloqueado_o_passe_valido_da_429_nao_e_gasto_e_vale_depois_de_liberar() {
		// port: test_spec09_passe.py::test_ca09_6_bloqueado_nao_consome_o_passe
		for (int i = 0; i < LIMITE; i++) {
			recusado(trocar("lixo"));
		}
		// O Python limpa a tabela de falhas (o passe usa o relógio real); aqui o relógio é um só, então o passe nasce com o
		// iat 30 s adiantado (o máximo aceito) e ainda vale depois dos 61 s que liberam o bloqueio
		long agora = agoraEpoch();
		String p = passe(java.util.Map.of("iat", agora + 30, "exp", agora + 90));
		esperaBloqueado(trocar(p));
		assertThat(jtiUsados()).isEmpty();
		relogio.avancar(Duration.ofSeconds(61));
		aceito(trocar(p));
	}

	@Test
	void ca09_9_tres_senhas_erradas_mais_dois_passes_ruins_bloqueiam() {
		// port: test_spec09_passe.py::test_ca09_6_falhas_do_login_e_do_trocar_somam
		for (int i = 0; i < 3; i++) {
			assertThat(status(entrarComoDono("errada"))).isEqualTo(401);
		}
		for (int i = 0; i < 2; i++) {
			recusado(trocar("lixo"));
		}
		assertThat(status(trocar(passe()))).isEqualTo(429);
	}

	@ParameterizedTest
	@ValueSource(strings = {"replay", "vencido", "forjado", "aud"})
	void ca09_9_cada_tipo_de_recusa_conta(String motivo) {
		// port: test_spec09_passe.py::test_ca09_6_cada_tipo_de_recusa_conta
		String usado = passe();
		aceito(trocar(usado));
		for (int i = 0; i < LIMITE; i++) {
			String valor = switch (motivo) {
				case "replay" -> usado;
				case "vencido" -> passe(Map.of("iat", agoraEpoch() - 120, "exp", agoraEpoch() - 60));
				case "forjado" -> passeCom(SEGREDO, Map.of());
				default -> passe(Map.of("aud", "ATENDIMENTO"));
			};
			recusado(trocar(valor));
		}
		assertThat(status(trocar(passe()))).isEqualTo(429);
	}

	@Test
	void ca09_9_bloqueado_um_corpo_de_10mb_da_429_sem_ser_lido() {
		// port: test_spec09_passe.py::test_ca09_6_corpo_malformado_429_quando_bloqueado
		for (int i = 0; i < LIMITE; i++) {
			recusado(trocar("lixo"));
		}
		byte[] enorme = new byte[10 * 1024 * 1024];
		java.util.Arrays.fill(enorme, (byte) 'a');
		esperaBloqueado(trocarCru(enorme, "application/json", String.valueOf(enorme.length), null));
		esperaBloqueado(trocarCru(enorme));
	}

	@Test
	void ca09_9_vinte_falhas_de_vinte_ips_bloqueiam_um_21o_ip() {
		// port: test_spec09_passe.py::test_ca09_6_bloqueio_global_somando_ips
		for (int i = 1; i <= LIMITE_GLOBAL; i++) {
			recusado(trocar("lixo", "10.0.0." + i));
		}
		esperaBloqueado(trocar(passe(), "10.9.9.9"));
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_9_dez_sucessos_seguidos_nao_deixam_falha_contada() {
		// port: test_spec09_passe.py::test_ca09_6_sucesso_nao_conta_como_falha
		for (int i = 0; i < 10; i++) {
			aceito(trocar(passe()));
		}
		for (int i = 0; i < LIMITE; i++) {
			recusado(trocar("lixo"));
		}
		assertThat(status(trocar("lixo"))).isEqualTo(429);
	}

	@Test
	void ca09_9_cinco_falhas_de_um_ip_nao_bloqueiam_outro_ip() {
		for (int i = 0; i < LIMITE; i++) {
			recusado(trocar("lixo", "10.1.1.1"));
		}
		esperaBloqueado(trocar("lixo", "10.1.1.1"));
		aceito(trocar(passe(), "10.1.1.2"));
	}

	@Test
	void ca09_9_o_bloqueio_acaba_depois_de_um_minuto() {
		for (int i = 0; i < LIMITE; i++) {
			recusado(trocar("lixo"));
		}
		assertThat(status(trocar(passe()))).isEqualTo(429);
		relogio.avancar(Duration.ofSeconds(61));
		aceito(trocar(passe()));
	}

	@Test
	void ca09_9_422_nao_conta_como_falha() {
		for (int i = 0; i < 12; i++) {
			assertThat(status(trocarCru("{}".getBytes()))).isEqualTo(422);
			assertThat(status(trocarCru("x".getBytes(), "application/json", "²", null))).isEqualTo(422);
			assertThat(status(trocarCru(new byte[5000]))).isEqualTo(422);
		}
		aceito(trocar(passe()));
	}

	@Test
	void ca09_9_o_ip_do_pedido_e_o_do_socket_nao_o_de_um_cabecalho_forjado() {
		// X-Forwarded-For não tira ninguém do bloqueio (a pendência do forward-headers é da spec 04)
		for (int i = 0; i < LIMITE; i++) {
			var r = chamar(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(URL_TROCAR)
					.header("X-Forwarded-For", "9.9.9." + i)
					.contentType("application/json")
					.content(paraJson(mapa("passe", "lixo"))));
			recusado(r);
		}
		var r = chamar(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(URL_TROCAR)
				.header("X-Forwarded-For", "9.9.9.200")
				.contentType("application/json")
				.content(paraJson(mapa("passe", "lixo"))));
		assertThat(status(r)).isEqualTo(429);
	}
}
