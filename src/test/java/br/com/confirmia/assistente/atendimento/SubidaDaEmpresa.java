package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import br.com.confirmia.assistente.AssistenteApplication;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Sobe um contexto à parte (profile test, loopback, sem tarefas de fundo) com as "variáveis de ambiente" da empresa dadas (D4:
 * {@code teste.ambiente.NOME}), para os testes de subida da 13a. Nenhum valor passa por System.getenv.
 */
final class SubidaDaEmpresa {

	private static final AtomicInteger SEQ = new AtomicInteger();

	private SubidaDaEmpresa() {
	}

	static ConfigurableApplicationContext subir(String perfil, Map<String, String> ambiente, String... propriedades) {
		var args = new ArrayList<String>(List.of("--spring.datasource.url=" + PostgresDeTeste.migrado().url(),
				"--spring.main.banner-mode=off", "--server.port=0", "--assistente.lembretes.tarefas-de-fundo=false",
				"--assistente.evolution-url=http://127.0.0.1:1", "--assistente.perfil=" + perfil,
				"--assistente.evolution-instance=" + ("ATENDIMENTO".equals(perfil) ? "atend-teste" : "teste"),
				"--assistente.atendimento.tarefas-de-fundo=false", "--assistente.anthropic-api-key="));
		ambiente.forEach((k, v) -> args.add("--" + AmbienteDeTeste.PREFIXO + k + "=" + v));
		for (String p : propriedades) {
			String chave = p.contains("=") ? p.substring(0, p.indexOf('=') + 1) : p;
			args.removeIf(a -> a.startsWith(chave));
			args.add(p);
		}
		return new SpringApplicationBuilder(AssistenteApplication.class, BaseDaEmpresa.Duplos13a.class).profiles("test").web(WebApplicationType.SERVLET)
				.run(args.toArray(new String[0]));
	}
}
