package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.lang.reflect.Method;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * CA04.3: hash scrypt idêntico ao do Python. Os hashes foram gerados pelo hashlib.scrypt (ver
 * src/test/resources/python/gerar_fixtures.py). Por HTTP (login com o hash gravado direto em painel_usuario) e, por
 * reflexão, no tipo {@code br.com.confirmia.assistente.nucleo.SenhaScrypt}: {@code gerarHash(String)} e
 * {@code confere(String senha, String guardado)}, estáticos ou de instância com construtor sem argumentos. Reflexão para
 * o teste compilar antes de a classe existir.
 */
class HashScryptTest extends BaseDeSessao {

	private static final String SENHA_UNI = "Çãõ-😀-senha-sintética";

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"senha-sintetica-1|scrypt$16384$8$1$AQIDBAUGBwgJCgsMDQ4PEA==$YhHCjuDqrsFWqvK5aBStudLELmXFQGmaTuEiEhOXfpA=",
			"Çãõ-😀-senha-sintética|scrypt$16384$8$1$ZWZnaGlqa2xtbm9wcXJzdA==$dpNAjZPucfsUfbEYN4/fNKfGvWKJX/DwkCyRIyunj+0=",
			"senha-sintetica-1|scrypt$16384$8$1$HyAhIiMkJSYnKCkqKywtLg==$Kf2qPPmkc20bKTNsGx4XUg==",
			"senha-sintetica-1|scrypt$1024$8$1$HyAhIiMkJSYnKCkqKywtLg==$u+IO0xVsX5TBePmmJAgGNHqNui7kj5yUmCRvQPQ960w=",
			"senha-sintetica-1|scrypt$16384$1$2$HyAhIiMkJSYnKCkqKywtLg==$JrTvdDDTmGWGzTNgekqPzY0PJJXFAWjbWX7ofGt4gr8=",
			"senha-sintetica-1|scrypt$2$1$1$HyAhIiMkJSYnKCkqKywtLg==$Hi5mXYw3NllJPHT797tF8gwVCAqoMJs401gOBFGU7vY=",
			"senha-sintetica-1|scrypt$16384$8$1$HyAhIiMkJSYnKCkqKywtLg==$Kf2qPPmkc20bKTNsGx4XUgiZSjCiaRT6ce7NuzEn9peMsVZXLeDjdQjt8E18+9fHMslO24mwPibiQbbrHDD7Pw==" })
	void ca04_3_hash_gerado_pelo_python_confere_no_login_e_errada_nao(String senha, String hash) {
		// parâmetros (N, r, p) e o tamanho do hash vêm de dentro do hash guardado, como no Python
		String login = "py" + Math.abs(hash.hashCode());
		criarComHash(login, hash, 1, 1, 0, Map.of());
		assertThat(status(entrar(login, senha, ip(1)))).isEqualTo(200);
		assertThat(status(entrar(login, senha + "x", ip(2)))).isEqualTo(401);
	}

	@Test
	void ca04_3_hash_gerado_pelo_java_tem_o_formato_do_python_e_sal_aleatorio() {
		var criado1 = criarPelaApi("hash.um", Map.of());
		var criado2 = criarPelaApi("hash.dois", Map.of());
		String h1 = jdbc.sql("SELECT senha_hash FROM painel_usuario WHERE login = 'hash.um'").query(String.class).single();
		String h2 = jdbc.sql("SELECT senha_hash FROM painel_usuario WHERE login = 'hash.dois'").query(String.class).single();
		String formato = "scrypt\\$16384\\$8\\$1\\$[A-Za-z0-9+/]{22}==\\$[A-Za-z0-9+/]{43}=";
		assertThat(h1).matches(formato);
		assertThat(h2).matches(formato);
		assertThat(h1.split("\\$")[4]).isNotEqualTo(h2.split("\\$")[4]);
		assertThat(status(entrar("hash.um", criado1.provisoria()))).isEqualTo(200);
		assertThat(status(entrar("hash.dois", criado1.provisoria(), ip(3)))).isEqualTo(401);
		assertThat(criado2.provisoria()).isNotEqualTo(criado1.provisoria());
	}

	// --- unitário por reflexão (nomes fixados na fase vermelha) ---

	private static Object chamar(String metodo, Object... args) {
		Class<?> tipo;
		try {
			tipo = Class.forName("br.com.confirmia.assistente.nucleo.SenhaScrypt");
		}
		catch (ClassNotFoundException e) {
			return fail("falta br.com.confirmia.assistente.nucleo.SenhaScrypt");
		}
		try {
			Method m = null;
			for (Method c : tipo.getDeclaredMethods()) {
				if (c.getName().equals(metodo) && c.getParameterCount() == args.length) {
					m = c;
				}
			}
			if (m == null) {
				return fail("SenhaScrypt precisa de " + metodo + " com " + args.length + " parâmetro(s)");
			}
			m.setAccessible(true);
			Object instancia = java.lang.reflect.Modifier.isStatic(m.getModifiers()) ? null : alvoDeInstancia(tipo);
			return m.invoke(instancia, args);
		}
		catch (Exception e) {
			return fail("SenhaScrypt." + metodo + " falhou: " + e);
		}
	}

	private static Object alvoDeInstancia(Class<?> tipo) throws Exception {
		var c = tipo.getDeclaredConstructor();
		c.setAccessible(true);
		return c.newInstance();
	}

	@Test
	void ca04_3_unitario_confere_hash_do_python_e_gera_no_mesmo_formato() {
		assertThat(chamar("confere", SENHA, HASH_PY)).isEqualTo(true);
		assertThat(chamar("confere", SENHA + "x", HASH_PY)).isEqualTo(false);
		assertThat(chamar("confere", SENHA_UNI,
				"scrypt$16384$8$1$ZWZnaGlqa2xtbm9wcXJzdA==$dpNAjZPucfsUfbEYN4/fNKfGvWKJX/DwkCyRIyunj+0="))
			.isEqualTo(true);
		String gerado = (String) chamar("gerarHash", SENHA);
		assertThat(gerado).matches("scrypt\\$16384\\$8\\$1\\$[A-Za-z0-9+/]{22}==\\$[A-Za-z0-9+/]{43}=");
		assertThat(chamar("confere", SENHA, gerado)).isEqualTo(true);
		assertThat(gerado).isNotEqualTo(chamar("gerarHash", SENHA));
	}

	@Test
	void ca04_3_unitario_hash_ilegivel_ou_fora_do_razoavel_nunca_confere() {
		for (String ruim : new String[] { "", "x", "scrypt$1", SEM_DADOS.replace("scrypt$16384", "scrypt$3"),
				SEM_DADOS.replace("$8$1$", "$0$1$"), SEM_DADOS.replace("$8$1$", "$17$1$"),
				SEM_DADOS.replace("$8$1$", "$8$5$"), SEM_DADOS.replace("scrypt$16384", "scrypt$131072"),
				HASH_PY.replace("scrypt$", "bcrypt$"), HASH_PY.replace("AQIDBAUGBwgJCgsMDQ4PEA==", "!!!"),
				HASH_PY.replace("AQIDBAUGBwgJCgsMDQ4PEA==", ""), HASH_PY + "$extra",
				HASH_PY.replace("YhHCjuDqrsFWqvK5aBStudLELmXFQGmaTuEiEhOXfpA=", "YhHCjuDqrsFWqvK5aBStug==")
					.replace("16384", "16384") }) {
			assertThat(chamar("confere", SENHA, ruim)).as(ruim).isEqualTo(false);
		}
	}
}
