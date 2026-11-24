package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * CA09.5/CA09.6 (D4): {@code ServicoDePasse.motivoParaRecusar}, um caso por motivo e na ordem da tabela, direto no bean.
 *
 * <p>
 * Interface de produção esperada ({@code sessao.ServicoDePasse}, {@code @Component}, visibilidade de pacote ou pública):
 * {@code String emitir()} (o passe compacto, assinado com {@code Segredos.painelMasterSecret()} lido A CADA chamada) e
 * {@code String motivoParaRecusar(String passe)}: {@code null} se o passe vale aqui (e então o jti fica gravado como usado),
 * senão o motivo EXATO da D4: {@code assinatura ou formato}, {@code iat/exp}, {@code sub}, {@code aud/iss}, {@code jti},
 * {@code vencido}, {@code iat no futuro}, {@code validade}, {@code já usado}.
 */
class MotivoParaRecusarTest extends PasseBase {

	@Autowired
	private ServicoDePasse servico;

	private String motivo(Map<String, Object> mudancas) {
		return servico.motivoParaRecusar(passe(mudancas));
	}

	@Test
	void ca09_6_passe_valido_devolve_null_e_grava_o_jti_e_o_replay_e_ja_usado() {
		String p = passe();
		assertThat(servico.motivoParaRecusar(p)).isNull();
		assertThat(jtiUsados()).containsExactly(claimsDoPasse(p).get("jti").asString());
		assertThat(servico.motivoParaRecusar(p)).isEqualTo("já usado");
		assertThat(jtiUsados()).hasSize(1);
	}

	@Test
	void ca09_6_assinatura_ou_formato() {
		assertThat(servico.motivoParaRecusar("lixo")).isEqualTo("assinatura ou formato");
		assertThat(servico.motivoParaRecusar("")).isEqualTo("assinatura ou formato");
		assertThat(servico.motivoParaRecusar(passeCom(SEGREDO, Map.of()))).isEqualTo("assinatura ou formato");
		assertThat(servico.motivoParaRecusar(registrar(hs256("{\"alg\":\"none\"}", jsonDe(claimsValidas()), null))))
				.isEqualTo("assinatura ou formato");
	}

	@Test
	void ca09_6_iat_exp_booleano_real_texto_e_null() {
		for (String cru : List.of("true", "60.0", "1e2", "\"60\"", "null", "[1]")) {
			assertThat(motivo(Map.of("exp", new Cru(cru)))).as("exp " + cru).isEqualTo("iat/exp");
			assertThat(motivo(Map.of("iat", new Cru(cru)))).as("iat " + cru).isEqualTo("iat/exp");
		}
		assertThat(servico.motivoParaRecusar(registrar(hs256(Map.of("sub", "admin"), MASTER)))).isEqualTo("iat/exp");
	}

	@Test
	void ca09_6_sub_aud_iss_e_jti() {
		assertThat(motivo(Map.of("sub", "root"))).isEqualTo("sub");
		assertThat(motivo(Map.of("sub", new Cru("null")))).isEqualTo("sub");
		assertThat(motivo(Map.of("aud", "ATENDIMENTO"))).isEqualTo("aud/iss");
		assertThat(motivo(Map.of("iss", "PESSOAL"))).isEqualTo("aud/iss");
		assertThat(motivo(Map.of("aud", List.of("PESSOAL")))).isEqualTo("aud/iss");
		assertThat(motivo(Map.of("iss", List.of("ATENDIMENTO")))).isEqualTo("aud/iss");
		for (String jti : List.of("", "a".repeat(15), "a".repeat(65), "aaaaaaaaaaaaaaaa\n", "aaaaaaaaaaaaaaaa/b",
				"ááááááááááááááááá")) {
			assertThat(motivo(Map.of("jti", jti))).as("jti " + jti.length()).isEqualTo("jti");
		}
		assertThat(motivo(Map.of("jti", 12345))).isEqualTo("jti");
		assertThat(motivo(Map.of("jti", "a".repeat(16)))).isNull();
		assertThat(motivo(Map.of("jti", "b".repeat(64)))).isNull();
	}

	@Test
	void ca09_6_vencido_futuro_e_validade() {
		long agora = agoraEpoch();
		assertThat(motivo(Map.of("iat", agora - 60, "exp", agora))).isEqualTo("vencido");
		assertThat(motivo(Map.of("iat", agora - 120, "exp", agora - 60))).isEqualTo("vencido");
		assertThat(motivo(Map.of("iat", agora + 31, "exp", agora + 91))).isEqualTo("iat no futuro");
		assertThat(motivo(Map.of("iat", agora, "exp", agora + 61))).isEqualTo("validade");
		assertThat(motivo(Map.of("iat", agora + 10, "exp", agora + 10))).isEqualTo("validade");
		assertThat(motivo(Map.of("iat", agora, "exp", agora + 365L * 86400))).isEqualTo("validade");
		assertThat(motivo(Map.of("iat", agora + 30, "exp", agora + 90))).isNull();
		assertThat(motivo(Map.of("iat", agora - 59, "exp", agora + 1))).isNull();
	}

	@Test
	void ca09_6_inteiro_fora_de_long_recusa_sem_estourar() {
		String enorme = "9".repeat(40);
		String motivo1 = servico.motivoParaRecusar(registrar(hs256(withCru("exp", enorme), MASTER)));
		String motivo2 = servico.motivoParaRecusar(registrar(hs256(withCru("iat", "-" + enorme), MASTER)));
		String motivo3 = servico.motivoParaRecusar(registrar(hs256(withCru("iat", enorme), MASTER)));
		assertThat(List.of(motivo1, motivo2, motivo3)).doesNotContainNull().allMatch(m -> !m.equals("iat/exp"));
		assertThat(jtiUsados()).isEmpty();
	}

	private Map<String, Object> withCru(String chave, String cru) {
		var m = claimsValidas();
		m.put(chave, new Cru(cru));
		return m;
	}

	@Test
	void ca09_6_ordem_dos_motivos_vale_o_primeiro_da_tabela() {
		long agora = agoraEpoch();
		// tudo errado: iat/exp vem antes de sub
		var tudo = claimsValidas();
		tudo.put("iat", new Cru("1.5"));
		tudo.put("sub", "root");
		tudo.put("aud", "x");
		tudo.put("jti", "y");
		assertThat(servico.motivoParaRecusar(registrar(hs256(tudo, MASTER)))).isEqualTo("iat/exp");
		// sub antes de aud/iss
		assertThat(motivo(Map.of("sub", "root", "aud", "x", "jti", "y"))).isEqualTo("sub");
		// aud/iss antes de jti
		assertThat(motivo(Map.of("aud", "x", "jti", "y", "iat", agora - 500, "exp", agora - 400))).isEqualTo("aud/iss");
		// jti antes de vencido
		assertThat(motivo(Map.of("jti", "y", "iat", agora - 500, "exp", agora - 400))).isEqualTo("jti");
		// vencido antes de iat no futuro e de validade
		assertThat(motivo(Map.of("iat", agora + 500, "exp", agora - 1))).isEqualTo("vencido");
		// iat no futuro antes de validade
		assertThat(motivo(Map.of("iat", agora + 100, "exp", agora + 300))).isEqualTo("iat no futuro");
		// "já usado" é o último: um passe com outra regra quebrada nunca gasta o jti
		assertThat(jtiUsados()).isEmpty();
	}

	@Test
	void ca09_6_o_agora_e_lido_uma_vez_e_em_segundos_inteiros_do_clock() {
		long agora = agoraEpoch();
		// exp == agora recusa; exp == agora + 1 vale
		assertThat(motivo(Map.of("iat", agora - 59, "exp", agora))).isEqualTo("vencido");
		assertThat(motivo(Map.of("iat", agora - 59, "exp", agora + 1))).isNull();
	}

	@Test
	void ca09_1_emitir_devolve_passe_que_o_proprio_destino_do_outro_perfil_aceitaria() {
		String p = registrar(servico.emitir());
		var claims = claimsDoPasse(p);
		assertThat(p.split("\\.")[0]).isEqualTo(CABECALHO_PYJWT);
		assertThat(claims.get("sub").asString()).isEqualTo("admin");
		assertThat(claims.get("iss").asString()).isEqualTo(perfil());
		assertThat(claims.get("aud").asString()).isEqualTo(outroPerfil());
		assertThat(claims.get("iat").asLong()).isEqualTo(agoraEpoch());
		assertThat(claims.get("exp").asLong()).isEqualTo(agoraEpoch() + 60);
		assertThat(Base64.getUrlDecoder().decode(claims.get("jti").asString())).hasSize(16);
		assertThat(assinaturaConfere(p, MASTER)).isTrue();
		// no próprio perfil não vale (aud é o outro)
		assertThat(servico.motivoParaRecusar(p)).isEqualTo("aud/iss");
	}

	@Test
	void ca09_1_emitir_le_a_configuracao_a_cada_chamada() {
		String antes = registrar(servico.emitir());
		assertThat(assinaturaConfere(antes, MASTER)).isTrue();
		String novo = "outro-segredo-mestre-com-mais-de-32-bytes-abcdef";
		configurar(novo, URL_ATENDIMENTO);
		String depois = registrar(servico.emitir());
		assertThat(assinaturaConfere(depois, novo)).isTrue();
		assertThat(assinaturaConfere(depois, MASTER)).isFalse();
	}
}
