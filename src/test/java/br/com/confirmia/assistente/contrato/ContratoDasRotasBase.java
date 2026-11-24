package br.com.confirmia.assistente.contrato;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import br.com.confirmia.assistente.base.teste.TesteBase;

/**
 * Spec 20, CA20.3: as rotas que o Spring registra no perfil (contexto do {@link TesteBase}; nenhum {@code @Profile} muda
 * rotas) são exatamente as de {@code docs/contrato/openapi-<perfil>.json}. Mudou uma rota (a mais, a menos, outro método) sem mudar o arquivo, reprova com a lista das diferenças. Os corpos e parâmetros de cada
 * rota são cobertos pelos testes de contrato de cada módulo, que leem o mesmo arquivo.
 */
abstract class ContratoDasRotasBase extends TesteBase {

	/** Do Spring, fora do contrato da aplicação: o tratamento de erro padrão do Boot. */
	private static final Set<String> DO_FRAMEWORK = Set.of("/error");

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping mapeamento;

	abstract String perfil();

	private Set<String> doJava() {
		var rotas = new TreeSet<String>();
		for (RequestMappingInfo info : mapeamento.getHandlerMethods().keySet()) {
			Set<RequestMethod> metodos = info.getMethodsCondition().getMethods();
			for (String caminho : info.getPatternValues()) {
				if (DO_FRAMEWORK.contains(caminho)) {
					continue;
				}
				// Sem método declarado, a rota atende todos (no contrato: as 8 operações do OpenAPI)
				(metodos.isEmpty() ? Set.of(RequestMethod.values()) : metodos).forEach(m -> rotas.add(m.name() + " " + caminho));
			}
		}
		return rotas;
	}

	private Set<String> doContrato() throws Exception {
		var rotas = new TreeSet<String>();
		var paths = JSON.readTree(Files.readString(Path.of("docs/contrato/openapi-" + perfil() + ".json"))).get("paths");
		for (String caminho : paths.propertyNames()) {
			for (String metodo : paths.get(caminho).propertyNames()) {
				rotas.add(metodo.toUpperCase(Locale.ROOT) + " " + caminho);
			}
		}
		return rotas;
	}

	@Test
	void ca20_3_as_rotas_do_java_sao_as_do_contrato() throws Exception {
		assertThat(ComparadorDeRotas.diferencas(doJava(), doContrato()))
				.as("rotas do perfil %s diferentes de docs/contrato/openapi-%s.json", perfil(), perfil())
				.isEmpty();
	}
}
