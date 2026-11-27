package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.Segredos;

/**
 * O HMAC que guarda o IP e o e-mail em {@code equipe.tentativa} (spec C, C2, D16): a chave é derivada do {@code JWT_SECRET} (uma chave só para esta finalidade, não o segredo em si).
 * Quem lê a tabela não recupera o IP nem o e-mail; duas instâncias com o mesmo segredo chegam à mesma chave e somam.
 */
@Component
class HmacDeTaxa {

	private final byte[] chave;

	HmacDeTaxa(Segredos segredos) {
		this.chave = derivar(segredos.jwtSecret());
	}

	String de(String valor) {
		return HexFormat.of().formatHex(hmac(chave, valor));
	}

	private static byte[] derivar(String segredo) {
		return hmac(segredo.getBytes(StandardCharsets.UTF_8), "assistente.conta.taxa.v1");
	}

	private static byte[] hmac(byte[] chave, String texto) {
		try {
			var mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(chave, "HmacSHA256"));
			return mac.doFinal(texto.getBytes(StandardCharsets.UTF_8));
		}
		catch (java.security.GeneralSecurityException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
