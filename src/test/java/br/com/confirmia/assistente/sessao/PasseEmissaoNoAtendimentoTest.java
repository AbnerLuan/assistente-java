package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** CA09.1 no ATENDIMENTO: iss e aud se invertem e a URL é a do PESSOAL. */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class PasseEmissaoNoAtendimentoTest extends PasseBase {

	@Test
	void ca09_1_no_atendimento_iss_e_aud_se_invertem() {
		// port: test_spec09_passe.py::test_ca09_1_no_atendimento_iss_e_aud_se_invertem
		var r = emitirComo(tokenDoDono());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		String url = corpo(r).get("url").asString();
		assertThat(url).startsWith(URL_PESSOAL + "/admin/entrar#passe=");
		String p = registrar(url.split("#passe=", 2)[1]);
		assertThat(claimsDoPasse(p).get("iss").asString()).isEqualTo("ATENDIMENTO");
		assertThat(claimsDoPasse(p).get("aud").asString()).isEqualTo("PESSOAL");
		assertThat(claimsDoPasse(p).get("exp").asLong() - claimsDoPasse(p).get("iat").asLong()).isEqualTo(60);
		assertThat(assinaturaConfere(p, MASTER)).isTrue();
	}

	@Test
	void ca09_1_no_atendimento_a_sessao_do_pessoal_nao_emite() {
		var pessoal = hs256(mapa("sub", "admin", "iat", agoraEpoch(), "exp", agoraEpoch() + 3600), JWT_ATENDIMENTO);
		assertThat(status(emitirComo(pessoal))).isEqualTo(401);
	}
}
