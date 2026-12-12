package br.com.confirmia.assistente.conta;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * A medição do cadastro (spec medicao-do-cadastro, D1 e D2): o Umami (sem cookies) e o pixel da Meta (só com consentimento), cada um desligado por padrão e só ligado com a chave
 * e os dados completos e válidos (URL do script em https, id do site em formato de UUID, id do pixel só com dígitos). Nada aqui é segredo: o navegador precisa dos três valores para
 * carregar as ferramentas. Desligada, {@link #paraATela()} devolve vazio e a resposta de {@code GET /api/conta/config} não ganha a chave {@code medicao}.
 */
@Component
public class ConfigDaMedicao {

	private static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
	private static final Pattern DIGITOS = Pattern.compile("\\d{5,20}");

	private final @Nullable String umamiUrl;
	private final @Nullable String umamiSite;
	private final @Nullable String pixel;

	ConfigDaMedicao(@Value("${assistente.medicao.umami.ativo:false}") boolean umamiAtivo,
			@Value("${assistente.medicao.umami.script-src:}") String umamiScriptUrl,
			@Value("${assistente.medicao.umami.website-id:}") String umamiWebsiteId,
			@Value("${assistente.medicao.meta-pixel.ativo:false}") boolean pixelAtivo,
			@Value("${assistente.medicao.meta-pixel.id:}") String pixelId) {
		var url = umamiScriptUrl.strip();
		var site = umamiWebsiteId.strip();
		this.umamiUrl = umamiAtivo && https(url) && UUID.matcher(site).matches() ? url : null;
		this.umamiSite = this.umamiUrl == null ? null : site;
		this.pixel = pixelAtivo && DIGITOS.matcher(pixelId.strip()).matches() ? pixelId.strip() : null;
	}

	private static boolean https(String url) {
		try {
			var uri = URI.create(url);
			return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
		}
		catch (IllegalArgumentException e) {
			return false;
		}
	}

	/** O bloco {@code medicao} da config pública; {@code null} quando as duas ferramentas estão desligadas. */
	@Nullable
	Map<String, Object> paraATela() {
		if (umamiUrl == null && pixel == null) {
			return null;
		}
		var saida = new LinkedHashMap<String, Object>();
		var url = umamiUrl;
		var site = umamiSite;
		if (url != null && site != null) {
			saida.put("umami", Map.of("script_url", url, "website_id", site));
		}
		var id = pixel;
		if (id != null) {
			saida.put("meta_pixel", Map.of("id", id));
		}
		return saida;
	}
}
