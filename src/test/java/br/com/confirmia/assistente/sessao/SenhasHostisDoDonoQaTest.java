package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Normalizer;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import br.com.confirmia.assistente.base.seguranca.SenhaScrypt;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F4a: a senha do dono que funcionava antes da F4a (comparada byte a byte com a ADMIN_PASSWORD) continua funcionando depois, para qualquer texto hostil, e
 * nenhuma variante (normalização Unicode, espaço, caixa, NUL) entra por engano. O dono entra de hoje pelo formulário só com a senha; o hash dele está no banco.
 */
class SenhasHostisDoDonoQaTest extends BaseDaEquipe {

	private static final AtomicInteger IPS = new AtomicInteger(1);

	static Stream<String> senhas() {
		String nfc = "Caf\u00e9-Senha-Composta-01";
		String nfd = Normalizer.normalize(nfc, Normalizer.Form.NFD);
		return Stream.of(nfc, nfd, "\uD83D\uDD10senha-com-emoji-\uD83D\uDE00-01", "  espacos no come\u00e7o e no fim  ", "aspas\"duplas'simples`crase`",
				"$HOME$(id)${X}\\n\\t\\\\", "x".repeat(200), "senha-com-crlf\r", "senha-com-crlf\r\n", "tab\tno-meio\t", "\u00a0nbsp-no-comeco-01",
				"\u0130stanbul-turco-01", "\u212a-kelvin-01", "\u00df-eszett-01", "\u0645\u0631\u062d\u0628\u0627-senha-arabe-01", "\u202eRLO-senha-01",
				"a;b|c&d>e<f*g?h[i]j{k}l(m)n~o#p%q^r!s=t,u+v@w:x/y-z_0123456789", "\\u0041", "'; DROP TABLE equipe.membro; --");
	}

	private String ip() {
		return ip(IPS.updateAndGet(n -> n % 250 + 1));
	}

	@ParameterizedTest
	@MethodSource("senhas")
	void ca04_1_senha_hostil_do_dono_entra_pelo_formulario_de_sempre_e_so_ela(String senha) {
		if (senha.codePointCount(0, senha.length()) > 128) {
			// o dono entra como qualquer membro (spec X): nenhuma senha passa de 128 caracteres (a regra do login da equipe)
			return;
		}
		PostgresDeTeste.semearODonoComSenha(senha);
		var certa = entrarComoDono(senha, ip());
		assertThat(status(certa)).as("a senha exata entra").isEqualTo(200);
		assertThat(claims(tokenDe(certa)).get("sub").asString()).isEqualTo("e:1");
		assertThat(status(obter("/api/eu", tokenDe(certa)))).isEqualTo(200);

		Set<String> variantes = new LinkedHashSet<>();
		variantes.add(Normalizer.normalize(senha, Normalizer.Form.NFC));
		variantes.add(Normalizer.normalize(senha, Normalizer.Form.NFD));
		variantes.add(senha + " ");
		variantes.add(" " + senha);
		variantes.add(senha.strip());
		variantes.add(senha.toLowerCase());
		variantes.add(senha.toUpperCase());
		variantes.add(senha + "\0");
		variantes.add(senha.replace("\r", ""));
		variantes.add(senha.substring(0, senha.length() - 1));
		variantes.remove(senha);
		int erradas = 0;
		for (String variante : variantes) {
			// o bloqueio por login (5 falhas) vale para qualquer IP: cada variante numa janela nova
			relogio.avancar(java.time.Duration.ofMinutes(5));
			var r = entrarComoDono(variante, ip());
			assertThat(status(r)).as("variante '%s' de '%s' não pode entrar", escapar(variante), escapar(senha)).isEqualTo(401);
			assertThat(detalhe(r)).isEqualTo(ERRO_LOGIN);
			erradas++;
		}
		assertThat(erradas).isPositive();
	}

	@ParameterizedTest
	@MethodSource("senhas")
	void ca04_1_com_o_login_do_dono_a_senha_hostil_ate_128_caracteres_tambem_entra(String senha) {
		if (senha.codePointCount(0, senha.length()) > 128) {
			return;
		}
		PostgresDeTeste.semearODonoComSenha(senha);
		assertThat(status(entrar("dono", senha, ip()))).isEqualTo(200);
		assertThat(status(entrar(" DONO ", senha, ip()))).isEqualTo(200);
	}

	@org.junit.jupiter.api.Test
	void ca04_1_json_com_escape_unicode_e_com_utf8_cru_dao_a_mesma_senha() {
		String emoji = "\uD83D\uDD10senha-com-emoji-\uD83D\uDE00-01";
		PostgresDeTeste.semearODonoComSenha(emoji);
		var escapado = json("POST", "/api/auth/login", null, "{\"usuario\": \"dono\", \"senha\": \"\\ud83d\\udd10senha-com-emoji-\\ud83d\\ude00-01\"}");
		assertThat(status(escapado)).isEqualTo(200);
		var cru = json("POST", "/api/auth/login", null, "{\"usuario\": \"dono\", \"senha\": \"" + emoji + "\"}");
		assertThat(status(cru)).isEqualTo(200);
	}

	@org.junit.jupiter.api.Test
	void ca04_1_o_hash_gravado_nunca_contem_a_senha_e_cada_semente_tem_sal_proprio() {
		String senha = "senha-sintetica-para-o-sal-0001";
		String h1 = SenhaScrypt.gerarHash(senha);
		String h2 = SenhaScrypt.gerarHash(senha);
		assertThat(h1).isNotEqualTo(h2).doesNotContain(senha);
		assertThat(SenhaScrypt.confere(senha, h1)).isTrue();
		assertThat(SenhaScrypt.confere(senha, h2)).isTrue();
	}

	private static String escapar(String s) {
		var b = new StringBuilder();
		s.codePoints().forEach(c -> b.append(c < 0x20 || c > 0x7e ? String.format("<U+%x>", c) : String.valueOf((char) c)));
		return b.toString();
	}
}
