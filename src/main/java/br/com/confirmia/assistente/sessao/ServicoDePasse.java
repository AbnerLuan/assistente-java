package br.com.confirmia.assistente.sessao;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.config.Perfil;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.config.Segredos;
import br.com.confirmia.assistente.painel.OutroPainel;
import br.com.confirmia.assistente.sessao.infra.RepositorioDePasses;

/**
 * O passe entre painéis (rotas.py:413-616): emite um JWT HS256 curto e de uso único, assinado com o PAINEL_MASTER_SECRET, e
 * confere o que o outro lado emitiu. O formato é byte a byte o do PyJWT 2.15.1 (D2) e a decodificação segue o
 * {@code jwt.decode} dele (D3). O passe e o segredo nunca vão para log nem banco (só o jti).
 */
@Component
class ServicoDePasse {

	static final int VALIDADE_SEGUNDOS = 60;
	/** A diferença de relógio aceita entre as duas instalações. */
	static final int FOLGA_RELOGIO_SEGUNDOS = 30;
	private static final Pattern JTI_VALIDO = Pattern.compile("[A-Za-z0-9_-]{16,64}");
	private static final String ALFABETO = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
	private static final String CABECALHO = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";
	private static final Base64.Encoder CODIFICADOR = Base64.getUrlEncoder().withoutPadding();
	private static final SecureRandom ALEATORIO = new SecureRandom();

	private final Segredos segredos;
	private final Perfil perfil;
	private final Clock relogio;
	private final RepositorioDePasses passes;

	ServicoDePasse(Segredos segredos, Perfil perfil, Clock relogio, RepositorioDePasses passes) {
		this.segredos = segredos;
		this.perfil = perfil;
		this.relogio = relogio;
		this.passes = passes;
	}

	/** Lido a cada chamada: a configuração pode mudar em execução (e vira 404 se ficar inválida). */
	boolean ligado() {
		return OutroPainel.ligado(segredos.painelMasterSecret(), segredos.painelOutroUrl(), segredos.jwtSecret());
	}

	String perfilDoOutro() {
		return perfil.atendimento() ? Perfil.PESSOAL : Perfil.ATENDIMENTO;
	}

	/** A URL do outro painel sem barras finais, mais o caminho da tela de entrada. */
	String urlDeEntrada(String passe) {
		String url = PythonTexto.strip(segredos.painelOutroUrl());
		int fim = url.length();
		while (fim > 0 && url.charAt(fim - 1) == '/') {
			fim--;
		}
		return url.substring(0, fim) + "/admin/entrar#passe=" + passe;
	}

	String emitir() {
		long iat = relogio.instant().getEpochSecond();
		byte[] sorteio = new byte[16];
		ALEATORIO.nextBytes(sorteio);
		String payload = "{\"sub\":\"admin\",\"iss\":\"" + perfil.nome() + "\",\"aud\":\"" + perfilDoOutro() + "\",\"iat\":" + iat
				+ ",\"exp\":" + (iat + VALIDADE_SEGUNDOS) + ",\"jti\":\"" + CODIFICADOR.encodeToString(sorteio) + "\"}";
		String base = CODIFICADOR.encodeToString(CABECALHO.getBytes(StandardCharsets.US_ASCII)) + "."
				+ CODIFICADOR.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
		byte[] chave = PythonTexto.strip(segredos.painelMasterSecret()).getBytes(StandardCharsets.UTF_8);
		return base + "." + CODIFICADOR.encodeToString(hmac(chave, base));
	}

	/**
	 * Null se o passe vale nesta instalação (e então o jti fica gravado como usado); senão a regra que falhou, só para o log.
	 * As claims são conferidas na ordem de {@code motivo_para_recusar}, com o tipo exato (D4).
	 */
	String motivoParaRecusar(String passe) {
		Optional<Map<String, Object>> decodificado = decodificar(passe, PythonTexto.strip(segredos.painelMasterSecret()));
		if (decodificado.isEmpty()) {
			return "assinatura ou formato";
		}
		Map<String, Object> dados = decodificado.get();
		if (!(dados.get("iat") instanceof BigInteger iat) || !(dados.get("exp") instanceof BigInteger exp)) {
			return "iat/exp";
		}
		if (!"admin".equals(dados.get("sub"))) {
			return "sub";
		}
		if (!perfil.nome().equals(dados.get("aud")) || !perfilDoOutro().equals(dados.get("iss"))) {
			return "aud/iss";
		}
		if (!(dados.get("jti") instanceof String jti) || !JTI_VALIDO.matcher(jti).matches()) {
			return "jti";
		}
		BigInteger agora = BigInteger.valueOf(relogio.instant().getEpochSecond());
		if (exp.compareTo(agora) <= 0) {
			return "vencido";
		}
		if (iat.compareTo(agora.add(BigInteger.valueOf(FOLGA_RELOGIO_SEGUNDOS))) > 0) {
			return "iat no futuro";
		}
		BigInteger validade = exp.subtract(iat);
		if (validade.signum() <= 0 || validade.compareTo(BigInteger.valueOf(VALIDADE_SEGUNDOS)) > 0) {
			return "validade";
		}
		// Por último, com o passe já conferido: passe recusado nunca gasta o jti
		if (!passes.registrarUsado(jti)) {
			return "já usado";
		}
		return null;
	}

	// --- o jwt.decode do PyJWT 2.15.1 (D3) ---

	/** As claims do passe, na ordem do payload, ou vazio para qualquer falha (todas são "assinatura ou formato"). */
	static Optional<Map<String, Object>> decodificar(String passe, String segredo) {
		try {
			return decodificarOuLancar(passe, segredo);
		}
		catch (RuntimeException qualquerFalha) {
			return Optional.empty();
		}
	}

	private static Optional<Map<String, Object>> decodificarOuLancar(String passe, String segredo) {
		if (segredo == null || segredo.isEmpty()) {
			return Optional.empty();
		}
		// rsplit(".", 1) e depois split(".", 1): um ponto a mais cai no payload e reprova pelo alfabeto
		int ultimo = passe.lastIndexOf('.');
		if (ultimo < 0) {
			return Optional.empty();
		}
		String assinando = passe.substring(0, ultimo);
		String segmentoDaAssinatura = passe.substring(ultimo + 1);
		int primeiro = assinando.indexOf('.');
		if (primeiro < 0) {
			return Optional.empty();
		}
		String segmentoDoCabecalho = assinando.substring(0, primeiro);
		String segmentoDoPayload = assinando.substring(primeiro + 1);

		byte[] cabecalhoBytes = segmento(segmentoDoCabecalho);
		if (cabecalhoBytes == null || !(JsonDoPythonLido.lerBytes(cabecalhoBytes) instanceof Map<?, ?> cabecalho)) {
			return Optional.empty();
		}
		// b64 false é o payload destacado: o decode do Python o recusa sempre (sem detached_payload)
		if (Boolean.FALSE.equals(cabecalho.get("b64"))) {
			return Optional.empty();
		}
		byte[] payloadBytes = segmento(segmentoDoPayload);
		byte[] assinatura = segmento(segmentoDaAssinatura);
		if (payloadBytes == null || assinatura == null || !cabecalhoAceito(cabecalho)) {
			return Optional.empty();
		}
		// Tempo constante, e antes de ler o payload
		byte[] esperada = hmac(segredo.getBytes(StandardCharsets.UTF_8), assinando);
		if (!MessageDigest.isEqual(esperada, assinatura)) {
			return Optional.empty();
		}
		if (!(JsonDoPythonLido.lerBytes(payloadBytes) instanceof Map<?, ?> payload)) {
			return Optional.empty();
		}
		var claims = new LinkedHashMap<String, Object>();
		payload.forEach((chave, valor) -> claims.put((String) chave, valor));
		return Optional.of(claims);
	}

	/** kid texto, crit lista não vazia de textos "b64" presentes no cabeçalho, e alg exatamente HS256. */
	private static boolean cabecalhoAceito(Map<?, ?> cabecalho) {
		if (cabecalho.containsKey("kid") && !(cabecalho.get("kid") instanceof String)) {
			return false;
		}
		if (cabecalho.containsKey("crit")) {
			if (!(cabecalho.get("crit") instanceof List<?> crit) || crit.isEmpty()) {
				return false;
			}
			for (Object extensao : crit) {
				if (!(extensao instanceof String texto) || !texto.equals("b64") || !cabecalho.containsKey(texto)) {
					return false;
				}
			}
		}
		return "HS256".equals(cabecalho.get("alg"));
	}

	/** O {@code _decode_base64url_segment}: até 2 "=" e só em múltiplo de 4, alfabeto url, e recodificar dá o mesmo texto. */
	private static byte[] segmento(String segmento) {
		int fim = segmento.length();
		int padding = 0;
		while (fim > 0 && segmento.charAt(fim - 1) == '=') {
			fim--;
			if (++padding > 2) {
				return null;
			}
		}
		if (padding > 0 && segmento.length() % 4 != 0) {
			return null;
		}
		String limpo = segmento.substring(0, fim);
		if (limpo.length() % 4 == 1) {
			return null;
		}
		for (int i = 0; i < limpo.length(); i++) {
			if (ALFABETO.indexOf(limpo.charAt(i)) < 0) {
				return null;
			}
		}
		byte[] decodificado = Base64.getUrlDecoder().decode(limpo);
		return CODIFICADOR.encodeToString(decodificado).equals(limpo) ? decodificado : null;
	}

	private static byte[] hmac(byte[] chave, String texto) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(chave, "HmacSHA256"));
			return mac.doFinal(texto.getBytes(StandardCharsets.UTF_8));
		}
		catch (GeneralSecurityException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
