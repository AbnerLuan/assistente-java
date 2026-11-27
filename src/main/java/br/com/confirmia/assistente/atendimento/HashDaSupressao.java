package br.com.confirmia.assistente.atendimento;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O valor do jid na lista de supressão da retomada depois da exclusão por titular (LGPD, VR): {@code hmac1:<hex>} de HMAC-SHA256(chave do cliente, jid), com a
 * chave do cliente = HMAC-SHA256(segredo da instalação, {@code "supressao:" + id do cliente}). O SHA-256 puro que valia antes ({@code sha256:}) se reverte por força
 * bruta (telefone é espaço pequeno); com o segredo, quem lê só o banco não reverte. O formato antigo continua reconhecido como "suprimido" (só leitura).
 * Com a retomada ligada, o segredo (>= 32 bytes) é obrigatório e a subida cai sem ele; o valor nunca vai para log, resposta ou mensagem de erro.
 */
@Component
@NoPerfilAtendimento
public class HashDaSupressao {

	public static final String PREFIXO = "hmac1:";
	/** O formato de antes do HMAC, só reconhecido. */
	public static final String PREFIXO_ANTIGO = "sha256:";
	public static final int SEGREDO_MINIMO_BYTES = 32;
	private static final String ALGORITMO = "HmacSHA256";

	private final byte[] segredo;

	HashDaSupressao(@Value("${assistente.retomada.ativo:false}") boolean retomadaAtiva,
			@Value("${assistente.retomada.supressao.segredo:}") String segredo) {
		byte[] bytes = segredo == null ? new byte[0] : segredo.strip().getBytes(StandardCharsets.UTF_8);
		if (retomadaAtiva && bytes.length < SEGREDO_MINIMO_BYTES) {
			throw new IllegalStateException("RETOMADA_SUPRESSAO_SEGREDO é obrigatório com a retomada ligada e precisa ter pelo menos " + SEGREDO_MINIMO_BYTES
					+ " bytes (hoje " + (bytes.length == 0 ? "ausente" : "curto demais") + ")");
		}
		this.segredo = bytes;
	}

	/** Para quem monta sem o Spring (testes): as mesmas regras. */
	public static HashDaSupressao com(boolean retomadaAtiva, String segredo) {
		return new HashDaSupressao(retomadaAtiva, segredo);
	}

	/** Se há segredo (com a retomada desligada ele pode faltar). */
	public boolean temSegredo() {
		return segredo.length > 0;
	}

	/** O valor gravado na exclusão por titular: {@code hmac1:} com segredo; sem ele, o {@code sha256:} de antes (a exclusão nunca falha). */
	public String valorParaGravar(long tenantId, String jid) {
		return temSegredo() ? valor(tenantId, jid) : valorAntigo(jid);
	}

	/** O valor gravado para o jid do cliente (tenant); sem o segredo não há HMAC. */
	public String valor(long tenantId, String jid) {
		if (!temSegredo()) {
			throw new IllegalStateException("RETOMADA_SUPRESSAO_SEGREDO ausente: não há como gerar o valor da lista de supressão");
		}
		byte[] chave = hmac(segredo, ("supressao:" + tenantId).getBytes(StandardCharsets.UTF_8));
		return PREFIXO + HexFormat.of().formatHex(hmac(chave, jid.getBytes(StandardCharsets.UTF_8)));
	}

	/** O formato de antes: {@code sha256:<hex>} do jid. */
	public static String valorAntigo(String jid) {
		try {
			return PREFIXO_ANTIGO + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jid.getBytes(StandardCharsets.UTF_8)));
		}
		catch (GeneralSecurityException ausente) {
			throw new IllegalStateException(ausente);
		}
	}

	/** As formas pelas quais o jid pode estar na lista: em claro, antiga e HMAC (esta só com o segredo). */
	public List<String> formas(long tenantId, String jid) {
		return segredo.length == 0 ? List.of(jid, valorAntigo(jid)) : List.of(jid, valorAntigo(jid), valor(tenantId, jid));
	}

	/** Se o jid está na lista (valores como gravados): comparação em tempo constante. */
	public boolean suprimido(long tenantId, String jid, java.util.Set<String> gravados) {
		return formas(tenantId, jid).stream().anyMatch(gravados::contains);
	}

	private static byte[] hmac(byte[] chave, byte[] dados) {
		try {
			Mac mac = Mac.getInstance(ALGORITMO);
			mac.init(new SecretKeySpec(chave, ALGORITMO));
			return mac.doFinal(dados);
		}
		catch (GeneralSecurityException falha) {
			throw new IllegalStateException("HMAC-SHA256 indisponível", falha);
		}
	}
}
