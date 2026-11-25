package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import br.com.confirmia.assistente.AssistenteApplication;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** Sobe um contexto à parte (profile test, loopback, sem tarefas de fundo) com propriedades dadas, para os testes de subida. */
final class SubidaDoAtendimento {

	private static final AtomicInteger SEQ = new AtomicInteger();

	private SubidaDoAtendimento() {
	}

	static ConfigurableApplicationContext subir(String perfil, String... propriedades) {
		var args = new ArrayList<String>(
				List.of("--spring.datasource.url=" + PostgresDeTeste.migrado().url(), "--spring.main.banner-mode=off", "--server.port=0",
						"--assistente.lembretes.tarefas-de-fundo=false", "--assistente.evolution-url=http://127.0.0.1:1",
						"--assistente.perfil=" + perfil, "--assistente.evolution-instance=" + ("ATENDIMENTO".equals(perfil) ? "atend-teste" : "teste"),
						"--assistente.atendimento.tarefas-de-fundo=false", "--assistente.anthropic-api-key="));
		// Argumento repetido o Spring junta com vírgula: o que o teste passa substitui o padrão de mesmo nome.
		for (String p : propriedades) {
			String chave = p.contains("=") ? p.substring(0, p.indexOf('=') + 1) : p;
			args.removeIf(a -> a.startsWith(chave));
			args.add(p);
		}
		return new SpringApplicationBuilder(AssistenteApplication.class).profiles("test").web(WebApplicationType.SERVLET)
				.run(args.toArray(new String[0]));
	}

	/** Todas as mensagens da pilha de causas, numa string só. */
	static String pilha(Throwable t) {
		var sb = new StringBuilder();
		for (Throwable c = t; c != null; c = c.getCause()) {
			sb.append(c.getClass().getSimpleName()).append(": ").append(c.getMessage()).append('\n');
		}
		return sb.toString();
	}
}
