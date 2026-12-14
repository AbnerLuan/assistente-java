package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.BaseDoGoogle;
import br.com.confirmia.assistente.base.teste.GoogleFalso;

/**
 * Spec C, C4, D7, CAC.21 e CAC.22: o fluxo de código do Google (state, nonce e PKCE; cookie que prende o fluxo ao navegador; id_token conferido pela JWKS) contra o servidor OIDC falso no
 * loopback. Cada falha redireciona para {@code /admin/login#erro=google} sem sessão e sem detalhe, e o código de troca nunca leva token na URL.
 */
@ExtendWith(OutputCaptureExtension.class)
class GoogleFluxoTest extends BaseDoGoogle {

	private static final String ERRO = "/admin/login#erro=google";

	@Test
	void cac24_ligada_com_credenciais_a_config_diz_google_verdadeiro() {
		var config = corpo(obter("/api/conta/config", null));
		assertThat(config.get("google").asBoolean()).isTrue();
		assertThat(config.propertyNames()).containsExactly("cadastro_aberto", "google", "email", "empresa");
	}

	@Test
	void cac21_o_inicio_vai_ao_google_com_pkce_state_e_nonce_e_prende_o_fluxo_no_cookie() {
		var inicio = iniciar();
		assertThat(status(inicio.resposta())).isEqualTo(302);
		var p = inicio.parametros();
		assertThat(inicio.resposta().getResponse().getHeader("Location")).startsWith(GOOGLE.urlBase() + "/auth?");
		assertThat(p).containsEntry("response_type", "code").containsEntry("client_id", GoogleFalso.CLIENT_ID).containsEntry("scope", "openid email profile")
				.containsEntry("code_challenge_method", "S256");
		assertThat(p.get("redirect_uri")).endsWith("/api/conta/google/retorno");
		assertThat(p.get("state")).hasSize(43);
		assertThat(p.get("nonce")).hasSize(43).isNotEqualTo(p.get("state"));
		assertThat(p.get("code_challenge")).hasSize(43);
		// o segredo do cliente nunca vai na URL do navegador
		assertThat(inicio.resposta().getResponse().getHeader("Location")).doesNotContain(GoogleFalso.CLIENT_SECRET);
		// o cookie: __Host-, HttpOnly, Secure, SameSite=Lax, Path=/, sem Domain, 10 minutos
		String cabecalho = inicio.resposta().getResponse().getHeaders("Set-Cookie").stream().filter(h -> h.startsWith(COOKIE + "=")).findFirst().orElseThrow();
		assertThat(cabecalho).contains("Max-Age=600").contains("Path=/").contains("Secure").contains("HttpOnly").contains("SameSite=Lax")
				.doesNotContain("Domain");
		assertThat(inicio.resposta().getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		// o cookie não é aleatório sem assinatura: o state do cookie é o da URL, e dois inícios nunca repetem
		assertThat(iniciar().state()).isNotEqualTo(inicio.state());
	}

	@Test
	void cac21_o_fluxo_completo_leva_o_codigo_no_fragmento_e_a_troca_devolve_a_sessao_do_usuario_ligado_ao_sub(CapturedOutput saida) {
		var conta = contaPorEmail("ana@clinica.com.br");
		ligarGoogle(conta, "sub-da-ana");
		var inicio = iniciar();
		String code = GOOGLE.autorizarCom(inicio.desafio(), "sub-da-ana", "outro-email@clinica.com.br", inicio.nonce(), relogio.instant(), c -> {
		});
		var retorno = retornar(code, inicio.state(), inicio.cookie());

		assertThat(status(retorno)).isEqualTo(302);
		String local = retorno.getResponse().getHeader("Location");
		// o código está no fragmento (não chega ao Caddy nem ao log), nunca na query, e nenhum token de sessão vai em URL
		assertThat(local).startsWith("/admin/conta/google#c=").doesNotContain("?").doesNotContain("token");
		String codigo = codigoDeTroca(retorno);
		assertThat(codigo).hasSize(43);
		assertThat(retorno.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		// o uso do cookie é único no navegador: o retorno o apaga
		assertThat(retorno.getResponse().getHeaders("Set-Cookie")).anyMatch(h -> h.startsWith(COOKIE + "=;") && h.contains("Max-Age=0"));
		// o servidor falou com o endpoint de token com o segredo, o verificador PKCE (que casa com o desafio) e o mesmo retorno
		assertThat(GOOGLE.pedidosDeToken()).hasSize(1);
		var pedido = GOOGLE.pedidosDeToken().getFirst();
		assertThat(pedido).containsEntry("client_secret", GoogleFalso.CLIENT_SECRET).containsEntry("client_id", GoogleFalso.CLIENT_ID)
				.containsEntry("grant_type", "authorization_code");
		assertThat(GoogleFalso.s256(pedido.get("code_verifier"))).isEqualTo(inicio.desafio());
		// só o hash do código fica no banco
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE hash = ?", codigo)).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE tipo = 'google' AND cadastro_id IS NOT NULL AND length(hash) = 64"))
				.isEqualTo(1L);

		var troca = trocar(codigo);
		assertThat(status(troca)).as(texto(troca)).isEqualTo(200);
		assertThat(troca.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(corpo(troca).propertyNames()).containsExactly("token", "expira_em");
		String sessao = corpo(troca).get("token").asString();
		assertThat(corpo(obter("/api/eu", sessao)).get("id").asLong()).isEqualTo(conta.usuarioId());
		// não nasceu cliente nenhum, nem identidade a mais
		assertThat(clientesPendentes()).isEqualTo(1);
		assertThat(identidadesDoGoogle(conta)).isEqualTo(1L);
		// o pré-cadastro da troca sai depois de usado
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro WHERE google_sub IS NOT NULL")).isZero();

		// nada de segredo, código, state, nonce ou token no log
		assertThat(saida.getAll()).doesNotContain(GoogleFalso.CLIENT_SECRET).doesNotContain(codigo).doesNotContain(code).doesNotContain(inicio.state())
				.doesNotContain(inicio.nonce()).doesNotContain(inicio.cookie()).doesNotContain(sessao).doesNotContain(pedido.get("code_verifier"));
	}

	@Test
	void cac21_o_codigo_de_troca_nao_vale_duas_vezes_nem_depois_de_60_segundos() {
		var conta = contaPorEmail("ana@clinica.com.br");
		ligarGoogle(conta, "sub-da-ana");
		String codigo = codigoDeTroca(entrarComGoogle("sub-da-ana", "ana@clinica.com.br"));
		assertThat(status(trocar(codigo))).isEqualTo(200);
		var repetido = trocar(codigo);
		assertThat(status(repetido)).isEqualTo(410);
		assertThat(detalhe(repetido)).isEqualTo("codigo_invalido");

		String vencido = codigoDeTroca(entrarComGoogle("sub-da-ana", "ana@clinica.com.br"));
		relogio.avancar(Duration.ofSeconds(61));
		assertThat(status(trocar(vencido))).isEqualTo(410);
		// dentro dos 60 s ainda vale
		String novo = codigoDeTroca(entrarComGoogle("sub-da-ana", "ana@clinica.com.br"));
		relogio.avancar(Duration.ofSeconds(59));
		assertThat(status(trocar(novo))).isEqualTo(200);
		// código inventado ou fora da forma
		assertThat(status(trocar("A".repeat(43)))).isEqualTo(410);
		assertThat(status(trocar("curto"))).isEqualTo(410);
	}

	// --- CAC.22: cada falha volta ao login sem detalhe ---

	private void exigirErroSemSessao(MvcResult retorno) {
		assertThat(status(retorno)).isEqualTo(302);
		assertThat(retorno.getResponse().getHeader("Location")).isEqualTo(ERRO);
		assertThat(retorno.getResponse().getHeaders("Set-Cookie")).anyMatch(h -> h.startsWith(COOKIE + "=;") && h.contains("Max-Age=0"));
		// nada de sessão, de código de troca nem de pré-cadastro, e nenhum cliente novo
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE tipo = 'google' AND cadastro_id IS NOT NULL")).isZero();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.cadastro WHERE google_sub IS NOT NULL")).isZero();
		assertThat(clientesPendentes()).isZero();
	}

	private void falhaComClaims(Consumer<Map<String, Object>> ajuste) {
		exigirErroSemSessao(entrarComGoogle("sub-x", "x@clinica.com.br", ajuste));
	}

	@Test
	void cac22_state_diferente_do_do_cookie_e_cookie_ausente_ou_adulterado() {
		var inicio = iniciar();
		String code = GOOGLE.autorizarCom(inicio.desafio(), "sub-x", "x@clinica.com.br", inicio.nonce(), relogio.instant(), c -> {
		});
		exigirErroSemSessao(retornar(code, "state-de-outro-fluxo", inicio.cookie()));
		exigirErroSemSessao(retornar(code, inicio.state(), null));
		// assinatura trocada e corpo trocado
		String valor = inicio.cookie();
		int ponto = valor.indexOf('.');
		String assinatura = valor.substring(ponto + 1);
		String forjada = valor.substring(0, ponto + 1) + (assinatura.charAt(0) == 'A' ? 'B' : 'A') + assinatura.substring(1);
		exigirErroSemSessao(retornar(code, inicio.state(), forjada));
		var outro = iniciar();
		exigirErroSemSessao(retornar(code, inicio.state(), outro.cookie().substring(0, outro.cookie().indexOf('.') + 1) + assinatura));
		exigirErroSemSessao(retornar(code, inicio.state(), "lixo"));
		exigirErroSemSessao(retornar(code, inicio.state(), ""));
		// o cookie de OUTRO navegador não casa com o state desta URL
		exigirErroSemSessao(retornar(code, inicio.state(), outro.cookie()));
		// sem code (o Google respondeu error=access_denied)
		exigirErroSemSessao(retornar(null, inicio.state(), inicio.cookie()));
		// nenhuma delas chegou a trocar o código no endpoint de token
		assertThat(GOOGLE.pedidosDeToken()).isEmpty();
	}

	@Test
	void cac22_cookie_vencido_depois_de_10_minutos() {
		var inicio = iniciar();
		String code = GOOGLE.autorizarCom(inicio.desafio(), "sub-x", "x@clinica.com.br", inicio.nonce(), relogio.instant(), c -> {
		});
		relogio.avancar(Duration.ofMinutes(10).plusSeconds(1));
		exigirErroSemSessao(retornar(code, inicio.state(), inicio.cookie()));
	}

	@Test
	void cac22_o_mesmo_state_nao_vale_duas_vezes() {
		var conta = contaPorEmail("ana@clinica.com.br");
		ligarGoogle(conta, "sub-da-ana");
		var inicio = iniciar();
		String code = GOOGLE.autorizarCom(inicio.desafio(), "sub-da-ana", "ana@clinica.com.br", inicio.nonce(), relogio.instant(), c -> {
		});
		assertThat(status(retornar(code, inicio.state(), inicio.cookie()))).isEqualTo(302);
		// repetir o retorno (a URL e o cookie guardados) com outro code válido do Google: o state já foi usado
		String outroCode = GOOGLE.autorizarCom(inicio.desafio(), "sub-da-ana", "ana@clinica.com.br", inicio.nonce(), relogio.instant(), c -> {
		});
		var repetido = retornar(outroCode, inicio.state(), inicio.cookie());
		assertThat(repetido.getResponse().getHeader("Location")).isEqualTo(ERRO);
		// o state fica marcado no banco só como hash
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE tipo = 'google' AND cadastro_id IS NULL AND usado_em IS NOT NULL"))
				.isEqualTo(1L);
	}

	@Test
	void cac22_nonce_errado() {
		falhaComClaims(c -> c.put("nonce", "nonce-de-outro-fluxo"));
		falhaComClaims(c -> c.remove("nonce"));
	}

	@Test
	void cac22_aud_de_outro_cliente_e_iss_errado() {
		falhaComClaims(c -> c.put("aud", "cliente-de-outra-aplicacao"));
		falhaComClaims(c -> c.remove("aud"));
		// várias audiências sem o azp nosso
		falhaComClaims(c -> {
			c.put("aud", List.of(GoogleFalso.CLIENT_ID, "outro"));
			c.put("azp", "outro");
		});
		falhaComClaims(c -> c.put("iss", "https://accounts.google.com.evil.example"));
		falhaComClaims(c -> c.put("iss", "https://login.example.test"));
		falhaComClaims(c -> c.remove("iss"));
	}

	@Test
	void cac22_id_token_vencido_ou_com_iat_fora_da_janela() {
		var agora = relogio.instant();
		falhaComClaims(c -> c.put("exp", java.util.Date.from(agora.minusSeconds(3600))));
		falhaComClaims(c -> c.remove("exp"));
		falhaComClaims(c -> c.put("iat", java.util.Date.from(agora.plusSeconds(3600))));
		falhaComClaims(c -> {
			c.put("iat", java.util.Date.from(agora.minusSeconds(7200)));
			c.put("exp", java.util.Date.from(agora.plusSeconds(3600)));
		});
		falhaComClaims(c -> c.remove("iat"));
	}

	@Test
	void cac22_email_verified_falso_ausente_ou_diferente_de_verdadeiro() {
		falhaComClaims(c -> c.put("email_verified", false));
		falhaComClaims(c -> c.put("email_verified", "false"));
		falhaComClaims(c -> c.put("email_verified", "yes"));
		falhaComClaims(c -> c.put("email_verified", 1));
		falhaComClaims(c -> c.remove("email_verified"));
		falhaComClaims(c -> c.remove("sub"));
		falhaComClaims(c -> c.remove("email"));
	}

	@Test
	void cac22_assinado_com_outra_chave_sem_assinatura_ou_com_hs256() {
		var inicio = iniciar();
		var claims = GoogleFalso.claims("sub-x", "x@clinica.com.br", inicio.nonce(), relogio.instant());
		// outra chave RSA, com o kid da JWKS
		String code = GOOGLE.autorizar(inicio.desafio(), GoogleFalso.assinar(claims, GoogleFalso.novaChave(), GoogleFalso.KID));
		exigirErroSemSessao(retornar(code, inicio.state(), inicio.cookie()));
		// alg: none
		var segundo = iniciar();
		var claims2 = GoogleFalso.claims("sub-x", "x@clinica.com.br", segundo.nonce(), relogio.instant());
		exigirErroSemSessao(retornar(GOOGLE.autorizar(segundo.desafio(), GoogleFalso.semAssinatura(claims2)), segundo.state(), segundo.cookie()));
		// a confusão de algoritmo: HS256 com a chave pública como segredo
		var terceiro = iniciar();
		var claims3 = GoogleFalso.claims("sub-x", "x@clinica.com.br", terceiro.nonce(), relogio.instant());
		exigirErroSemSessao(retornar(GOOGLE.autorizar(terceiro.desafio(), GOOGLE.comHs256(claims3)), terceiro.state(), terceiro.cookie()));
		// kid que a JWKS não tem
		var quarto = iniciar();
		var claims4 = GoogleFalso.claims("sub-x", "x@clinica.com.br", quarto.nonce(), relogio.instant());
		exigirErroSemSessao(retornar(GOOGLE.autorizar(quarto.desafio(), GoogleFalso.assinar(claims4, GoogleFalso.novaChave(), "kid-que-nao-existe")),
				quarto.state(), quarto.cookie()));
	}

	@Test
	void cac22_o_google_recusa_o_code_ou_o_endpoint_de_token_esta_fora() {
		var inicio = iniciar();
		// o code é de um fluxo com outro desafio PKCE: o endpoint de token recusa
		String code = GOOGLE.autorizarCom("desafio-de-outro-fluxo", "sub-x", "x@clinica.com.br", inicio.nonce(), relogio.instant(), c -> {
		});
		exigirErroSemSessao(retornar(code, inicio.state(), inicio.cookie()));
		// um code que o Google nunca emitiu
		var segundo = iniciar();
		exigirErroSemSessao(retornar("code-inventado", segundo.state(), segundo.cookie()));
		// o endpoint de token fora do ar
		var terceiro = iniciar();
		String valido = GOOGLE.autorizarCom(terceiro.desafio(), "sub-x", "x@clinica.com.br", terceiro.nonce(), relogio.instant(), c -> {
		});
		GOOGLE.tokenFora(true);
		exigirErroSemSessao(retornar(valido, terceiro.state(), terceiro.cookie()));
	}

	@Test
	void cac22_aud_em_lista_com_o_azp_nosso_vale() {
		var conta = contaPorEmail("ana@clinica.com.br");
		ligarGoogle(conta, "sub-da-ana");
		var retorno = entrarComGoogle("sub-da-ana", "ana@clinica.com.br", c -> c.put("aud", List.of(GoogleFalso.CLIENT_ID, "outro")));
		assertThat(retorno.getResponse().getHeader("Location")).startsWith("/admin/conta/google#c=");
	}

	@Test
	void cac22_o_limite_de_10_por_ip_por_minuto_vale_no_retorno() {
		var inicio = iniciar();
		for (int i = 0; i < 10; i++) {
			assertThat(status(retornarDeIp("x", "y", inicio.cookie(), "198.51.100.77"))).isEqualTo(302);
		}
		// numa navegação nunca se responde JSON: o limite também volta ao login com o erro genérico
		var estourou = retornarDeIp("x", "y", inicio.cookie(), "198.51.100.77");
		assertThat(status(estourou)).isEqualTo(302);
		assertThat(estourou.getResponse().getHeader("Location")).isEqualTo(ERRO);
		// outro IP não é afetado
		assertThat(status(retornarDeIp("x", "y", inicio.cookie(), "198.51.100.78"))).isEqualTo(302);
		// um fluxo válido do IP limitado também volta com erro; do outro IP, abre a troca
		var valido = iniciar();
		String code = GOOGLE.autorizarCom(valido.desafio(), "sub-x", "x@clinica.com.br", valido.nonce(), relogio.instant(), c -> {
		});
		assertThat(retornarDeIp(code, valido.state(), valido.cookie(), "198.51.100.77").getResponse().getHeader("Location")).isEqualTo(ERRO);
		var outroValido = iniciar();
		String code2 = GOOGLE.autorizarCom(outroValido.desafio(), "sub-x", "x@clinica.com.br", outroValido.nonce(), relogio.instant(), c -> {
		});
		assertThat(retornarDeIp(code2, outroValido.state(), outroValido.cookie(), "198.51.100.78").getResponse().getHeader("Location"))
				.startsWith("/admin/conta/google#c=");
		// o IP não fica em claro em equipe.tentativa
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.tentativa WHERE chave LIKE '%198.51.100%'")).isZero();
	}
}
