package br.com.confirmia.assistente.nucleo;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.Semaphore;

import org.bouncycastle.crypto.generators.SCrypt;

/**
 * O hash de senha dos usuários do painel (rotas.py:278-319), idêntico ao do Python: scrypt N=2^14, r=8, p=1, sal de 16
 * bytes e hash de 32, no formato {@code scrypt$N$r$p$sal$hash} (base64). Os parâmetros vão dentro do hash guardado, então
 * um hash do Python confere aqui e vice-versa. A conferência é em tempo constante e um hash ilegível ou com parâmetros
 * fora do razoável nunca confere (e não gasta memória sem limite).
 */
public final class SenhaScrypt {

	static final int N = 1 << 14;
	static final int R = 8;
	static final int P = 1;
	static final int TAMANHO_SAL = 16;
	static final int TAMANHO_HASH = 32;

	private static final SecureRandom ALEATORIO = new SecureRandom();
	/**
	 * Cada scrypt usa ~16 MiB: o Python limita pelas threads do executor (to_thread); aqui um semáforo faz o mesmo, para
	 * muitos logins ao mesmo tempo não esgotarem a memória.
	 */
	private static final Semaphore CONCORRENCIA = new Semaphore(Math.min(32, Runtime.getRuntime().availableProcessors() + 4));

	private SenhaScrypt() {
	}

	/** O hash que o login confere quando o usuário não existe: o tempo de resposta não revela quem existe. */
	private static final class HashFalso {
		static final String VALOR = gerarHash(UUID.randomUUID() + "-" + ALEATORIO.nextLong());
	}

	public static String hashFalso() {
		return HashFalso.VALOR;
	}

	public static String gerarHash(String senha) {
		byte[] sal = new byte[TAMANHO_SAL];
		ALEATORIO.nextBytes(sal);
		byte[] calculado = scrypt(senha, sal, N, R, P, TAMANHO_HASH);
		var base64 = Base64.getEncoder();
		return "scrypt$" + N + "$" + R + "$" + P + "$" + base64.encodeToString(sal) + "$" + base64.encodeToString(calculado);
	}

	public static boolean confere(String senha, String guardado) {
		if (guardado == null) {
			return false;
		}
		String[] partes = guardado.split("\\$", -1);
		if (partes.length != 6 || !partes[0].equals("scrypt")) {
			return false;
		}
		int n;
		int r;
		int p;
		byte[] sal;
		byte[] esperado;
		try {
			n = inteiro(partes[1]);
			r = inteiro(partes[2]);
			p = inteiro(partes[3]);
			sal = base64Estrito(partes[4]);
			esperado = base64Estrito(partes[5]);
		}
		catch (IllegalArgumentException erro) {
			return false;
		}
		if (n < 2 || n > (1 << 16) || (n & (n - 1)) != 0 || r < 1 || r > 16 || p < 1 || p > 4) {
			return false;
		}
		if (sal.length == 0 || esperado.length < 16 || esperado.length > 64) {
			return false;
		}
		byte[] calculado;
		try {
			calculado = scrypt(senha, sal, n, r, p, esperado.length);
		}
		catch (IllegalArgumentException combinacaoInvalida) {
			// N pequeno demais para o r (o OpenSSL do Python também recusa): nunca confere
			return false;
		}
		return MessageDigest.isEqual(calculado, esperado);
	}

	private static int inteiro(String texto) {
		if (!texto.matches("[0-9]{1,9}")) {
			throw new IllegalArgumentException("inteiro");
		}
		return Integer.parseInt(texto);
	}

	/** Como o b64decode(validate=True): só o alfabeto padrão e o preenchimento certo. */
	private static byte[] base64Estrito(String texto) {
		if (texto.length() % 4 != 0) {
			throw new IllegalArgumentException("preenchimento");
		}
		return Base64.getDecoder().decode(texto);
	}

	private static byte[] scrypt(String senha, byte[] sal, int n, int r, int p, int tamanho) {
		CONCORRENCIA.acquireUninterruptibly();
		try {
			return SCrypt.generate(bytesDaSenha(senha), sal, n, r, p, tamanho);
		}
		finally {
			CONCORRENCIA.release();
		}
	}

	/**
	 * O {@code encode("utf-8", "surrogatepass")} do Python: um surrogate solto (válido no JSON) vira os 3 bytes dele, em vez
	 * de "?" do encoder padrão do Java. Um par válido vira o ponto de código, como lá.
	 */
	public static byte[] bytesDaSenha(String senha) {
		var saida = new ByteArrayOutputStream(senha.length() * 3);
		for (int i = 0; i < senha.length(); i++) {
			char c = senha.charAt(i);
			if (Character.isHighSurrogate(c) && i + 1 < senha.length() && Character.isLowSurrogate(senha.charAt(i + 1))) {
				saida.writeBytes(new String(new char[] { c, senha.charAt(++i) }).getBytes(StandardCharsets.UTF_8));
			}
			else if (Character.isSurrogate(c)) {
				saida.write(0xE0 | (c >> 12));
				saida.write(0x80 | ((c >> 6) & 0x3F));
				saida.write(0x80 | (c & 0x3F));
			}
			else if (c < 0x80) {
				saida.write(c);
			}
			else {
				saida.writeBytes(String.valueOf(c).getBytes(StandardCharsets.UTF_8));
			}
		}
		return saida.toByteArray();
	}
}
