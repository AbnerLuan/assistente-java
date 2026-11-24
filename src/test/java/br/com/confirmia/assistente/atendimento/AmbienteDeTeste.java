package br.com.confirmia.assistente.atendimento;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;

import br.com.confirmia.assistente.base.config.AmbienteDoProcesso;

/**
 * O {@link AmbienteDoProcesso} dos testes da 13a (D4): um mapa, no lugar do {@code System.getenv()}. Cada variável do "processo" é uma
 * propriedade {@code teste.ambiente.<NOME>} (por classe, via @TestPropertySource/@DynamicPropertySource, para o cache de contexto
 * do Spring separar as configurações). Vazio quando nada é declarado.
 */
public final class AmbienteDeTeste implements AmbienteDoProcesso {

	public static final String PREFIXO = "teste.ambiente.";
	private final ConfigurableEnvironment env;

	public AmbienteDeTeste(ConfigurableEnvironment env) {
		this.env = env;
	}

	@Override
	public Map<String, String> variaveis() {
		var mapa = new LinkedHashMap<String, String>();
		for (var fonte : env.getPropertySources()) {
			if (fonte instanceof EnumerablePropertySource<?> e) {
				for (String nome : e.getPropertyNames()) {
					if (nome.startsWith(PREFIXO)) {
						Object v = e.getProperty(nome);
						mapa.putIfAbsent(nome.substring(PREFIXO.length()), v == null ? "" : v.toString());
					}
				}
			}
		}
		return mapa;
	}
}
