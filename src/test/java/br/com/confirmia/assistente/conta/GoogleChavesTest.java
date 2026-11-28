package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;

import br.com.confirmia.assistente.base.teste.BaseDoGoogle;
import br.com.confirmia.assistente.base.teste.GoogleFalso;

/**
 * Spec C, C4, D7: a JWKS do Google com cache (1 hora), rotação (um {@code kid} novo busca de novo, no máximo uma vez por minuto) e o Google fora do ar (a chave em cache segue valendo; sem
 * ela, o login com Google falha sem derrubar nada). Cada teste tem o próprio contexto do Spring (a JWKS em cache é estado do bean).
 */
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class GoogleChavesTest extends BaseDoGoogle {

	private static final String ERRO = "/admin/login#erro=google";

	private boolean entra() {
		var retorno = entrarComGoogle("sub-da-ana", "ana@clinica.com.br");
		return retorno.getResponse().getHeader("Location").startsWith("/admin/conta/google#c=");
	}

	private boolean entraCom(java.security.KeyPair chave, String kid) {
		var inicio = iniciar();
		var claims = GoogleFalso.claims("sub-da-ana", "ana@clinica.com.br", inicio.nonce(), relogio.instant());
		var retorno = retornar(GOOGLE.autorizar(inicio.desafio(), GoogleFalso.assinar(claims, chave, kid)), inicio.state(), inicio.cookie());
		return retorno.getResponse().getHeader("Location").startsWith("/admin/conta/google#c=");
	}

	@Test
	void a_jwks_fica_em_cache_por_uma_hora() {
		assertThat(entra()).isTrue();
		assertThat(entra()).isTrue();
		assertThat(entra()).isTrue();
		assertThat(GOOGLE.acessosAJwks()).isEqualTo(1);
		relogio.avancar(Duration.ofMinutes(59));
		assertThat(entra()).isTrue();
		assertThat(GOOGLE.acessosAJwks()).isEqualTo(1);
		relogio.avancar(Duration.ofMinutes(2));
		assertThat(entra()).isTrue();
		assertThat(GOOGLE.acessosAJwks()).isEqualTo(2);
	}

	@Test
	void uma_chave_nova_do_google_e_buscada_sem_esperar_a_hora_mas_no_maximo_uma_vez_por_minuto() {
		assertThat(entra()).isTrue();
		var nova = GOOGLE.rotacionar("chave-b");
		// dentro do minuto da última busca: a chave nova ainda não foi vista, e a aplicação não martela o Google
		assertThat(entraCom(nova, "chave-b")).isFalse();
		assertThat(GOOGLE.acessosAJwks()).isEqualTo(1);
		relogio.avancar(Duration.ofSeconds(61));
		assertThat(entraCom(nova, "chave-b")).isTrue();
		assertThat(GOOGLE.acessosAJwks()).isEqualTo(2);
		// a chave de antes segue valendo, do cache
		assertThat(entra()).isTrue();
		assertThat(GOOGLE.acessosAJwks()).isEqualTo(2);
		// um kid inventado repetido não busca mais de uma vez por minuto
		var forjada = GoogleFalso.novaChave();
		relogio.avancar(Duration.ofSeconds(61));
		for (int i = 0; i < 5; i++) {
			assertThat(entraCom(forjada, "kid-inventado")).isFalse();
		}
		assertThat(GOOGLE.acessosAJwks()).isEqualTo(3);
	}

	@Test
	void com_a_jwks_fora_a_chave_em_cache_segue_valendo_e_sem_cache_o_login_falha() {
		assertThat(entra()).isTrue();
		GOOGLE.jwksFora(true);
		assertThat(entra()).isTrue();
		assertThat(GOOGLE.acessosAJwks()).isEqualTo(1);
		// cache vencido e o Google fora: nenhuma chave, o login com Google falha sem detalhe
		relogio.avancar(Duration.ofHours(2));
		var retorno = entrarComGoogle("sub-da-ana", "ana@clinica.com.br");
		assertThat(retorno.getResponse().getHeader("Location")).isEqualTo(ERRO);
		assertThat(GOOGLE.acessosAJwks()).isEqualTo(2);
		// o Google volta: depois do minuto de espera, entra de novo
		GOOGLE.jwksFora(false);
		relogio.avancar(Duration.ofMinutes(2));
		assertThat(entra()).isTrue();
	}
}
